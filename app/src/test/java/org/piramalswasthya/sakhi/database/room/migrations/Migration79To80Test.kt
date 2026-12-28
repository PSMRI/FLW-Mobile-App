package org.piramalswasthya.sakhi.database.room.migrations

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.every
import io.mockk.mockk
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * FLW-1250: runs Migration79To80 on a real SQLite database built from the exported v79
 * schema, then compares the result with the exported v80 schema. That is the same check
 * Room's open-time validation does, so a mismatch here would be a crash on update.
 */
class Migration79To80Test {

    private lateinit var connection: Connection
    private lateinit var db: SupportSQLiteDatabase

    private fun schema(version: Int): JSONObject {
        val name = "org.piramalswasthya.sakhi.database.room.InAppDb/$version.json"
        val file = listOf(File("schemas/$name"), File("app/schemas/$name")).first { it.exists() }
        return JSONObject(file.readText()).getJSONObject("database")
    }

    private fun exec(sql: String) = connection.createStatement().use { it.execute(sql) }

    private fun queryRows(sql: String): List<Map<String, Any?>> =
        connection.createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                val meta = rs.metaData
                buildList {
                    while (rs.next()) add((1..meta.columnCount).associate { meta.getColumnLabel(it) to rs.getObject(it) })
                }
            }
        }

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        val v79 = schema(79)
        val entities = v79.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            exec(e.getString("createSql").replace("\${TABLE_NAME}", table))
            e.optJSONArray("indices")?.let { idx ->
                for (j in 0 until idx.length()) exec(idx.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val views = v79.getJSONArray("views")
        for (i in 0 until views.length()) {
            val v = views.getJSONObject(i)
            exec(v.getString("createSql").replace("\${VIEW_NAME}", v.getString("viewName")))
        }

        db = mockk(relaxed = true)
        every { db.execSQL(any<String>()) } answers { exec(firstArg()); Unit }
        every { db.query(any<String>()) } answers {
            val names = queryRows(firstArg<String>()).map { it["name"] as String }
            namesCursor(names)
        }
    }

    @After
    fun tearDown() = connection.close()

    /** Inserts a row and fills every NOT NULL column without a default with 0. */
    private fun insert(table: String, values: Map<String, Any?>) {
        val required = queryRows("PRAGMA table_info('$table')")
            .filter { it["notnull"] == 1 && it["dflt_value"] == null && it["pk"] == 0 }
            .map { it["name"] as String }
        val row = LinkedHashMap<String, Any?>()
        required.forEach { row[it] = 0 }
        row.putAll(values)
        val cols = row.keys.joinToString { "`$it`" }
        val marks = row.keys.joinToString { "?" }
        connection.prepareStatement("INSERT INTO `$table` ($cols) VALUES ($marks)").use { ps ->
            row.values.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
            ps.executeUpdate()
        }
    }

    private fun household(id: Long, village: Int = 7) =
        insert("HOUSEHOLD", mapOf("householdId" to id, "ashaId" to 1, "processed" to "P", "loc_village_id" to village,
            "loc_country_name" to "", "loc_state_name" to "", "loc_district_name" to "", "loc_block_name" to "", "loc_village_name" to ""))

    private fun ben(id: Long, hhId: Long) =
        insert("BENEFICIARY", mapOf("beneficiaryId" to id, "householdId" to hhId, "isDraft" to 0, "gender" to "FEMALE",
            "loc_country_name" to "", "loc_state_name" to "", "loc_district_name" to "", "loc_block_name" to "", "loc_village_name" to ""))

    private fun totalOf(hhId: Long) =
        (queryRows("SELECT totalFamilyMembers FROM HOUSEHOLD WHERE householdId = $hhId").single()["totalFamilyMembers"] as Number).toInt()

    @Test
    fun `version numbers`() {
        assertEquals(79, Migration79To80.startVersion)
        assertEquals(80, Migration79To80.endVersion)
    }

    @Test
    fun `existing households get total equal to registered members with a minimum of 1`() {
        household(0); household(11); household(12)
        ben(101, 11); ben(102, 11); ben(103, 11)
        ben(104, 0)

        Migration79To80.migrate(db)

        assertEquals(3, totalOf(11))     // 3 registered -> 3/3
        assertEquals(1, totalOf(12))     // no members yet -> 0/1
        assertEquals(0, totalOf(0))      // non-household parent row untouched
        val hh = queryRows("SELECT isMigrant, migrationStatus, migrationStatusDate FROM HOUSEHOLD WHERE householdId = 11").single()
        assertEquals(0, (hh["isMigrant"] as Number).toInt())
        assertNull(hh["migrationStatus"])
        assertNull(hh["migrationStatusDate"])
    }

    @Test
    fun `resulting schema matches the exported v80 schema exactly`() {
        Migration79To80.migrate(db)
        val v80 = schema(80)

        // Views: Room validates the stored SQL text, so it has to be identical.
        val views = v80.getJSONArray("views")
        for (i in 0 until views.length()) {
            val v = views.getJSONObject(i)
            val name = v.getString("viewName")
            val stored = queryRows("SELECT sql FROM sqlite_master WHERE type = 'view' AND name = '$name'").single()["sql"]
            assertEquals("view $name", v.getString("createSql").replace("\${VIEW_NAME}", name), stored)
        }

        // Tables touched by this migration: same columns, types, nullability and defaults.
        val entities = v80.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            if (table != "HOUSEHOLD" && table != "HOUSEHOLD_MIGRATION_LOG") continue
            val actual = queryRows("PRAGMA table_info('$table')").associateBy { it["name"] as String }
            val fields = e.getJSONArray("fields")
            assertEquals(table, fields.length(), actual.size)
            for (j in 0 until fields.length()) {
                val f = fields.getJSONObject(j)
                val col = actual[f.getString("columnName")] ?: error("missing $table.${f.getString("columnName")}")
                assertEquals("$table.${f.getString("columnName")} type", f.getString("affinity"), col["type"])
                assertEquals("$table.${f.getString("columnName")} notnull", if (f.getBoolean("notNull")) 1 else 0, col["notnull"])
                if (f.has("defaultValue")) assertEquals(f.getString("defaultValue"), col["dflt_value"])
            }
        }
        assertTrue(
            queryRows("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'index_HOUSEHOLD_MIGRATION_LOG_householdId'").isNotEmpty()
        )
    }

    @Test
    fun `due view hides only members of Migrant Out households`() {
        household(0); household(21); household(22); household(23)
        ben(201, 21); ben(202, 22); ben(203, 23); ben(204, 0)
        Migration79To80.migrate(db)

        exec("UPDATE HOUSEHOLD SET isMigrant = 1, migrationStatus = 'Migrant Out' WHERE householdId = 21")
        exec("UPDATE HOUSEHOLD SET isMigrant = 1, migrationStatus = 'Migrant In' WHERE householdId = 22")

        val all = queryRows("SELECT benId, hhIsMigrant, hhMigrantOut FROM BEN_BASIC_CACHE").associateBy { (it["benId"] as Number).toLong() }
        assertEquals(setOf(201L, 202L, 203L, 204L), all.keys)
        assertEquals(1, (all.getValue(201)["hhMigrantOut"] as Number).toInt())
        assertEquals(1, (all.getValue(202)["hhIsMigrant"] as Number).toInt())
        assertEquals(0, (all.getValue(202)["hhMigrantOut"] as Number).toInt())

        val due = queryRows("SELECT benId FROM BEN_DUE_CACHE").map { (it["benId"] as Number).toLong() }.toSet()
        assertEquals(setOf(202L, 203L, 204L), due)
    }

    @Test
    fun `running twice does not fail and adds no duplicate columns`() {
        Migration79To80.migrate(db)
        Migration79To80.migrate(db)
        val cols = queryRows("PRAGMA table_info('HOUSEHOLD')").map { it["name"] }
        assertEquals(1, cols.count { it == "totalFamilyMembers" })
        assertFalse(cols.isEmpty())
    }

    private fun namesCursor(names: List<String>): Cursor {
        val cursor = mockk<Cursor>(relaxed = true)
        var index = -1
        every { cursor.moveToNext() } answers { index += 1; index < names.size }
        every { cursor.getColumnIndexOrThrow("name") } returns 0
        every { cursor.getString(0) } answers { names[index] }
        return cursor
    }
}
