package org.piramalswasthya.sakhi.database.room.migrations

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Play Store 2.13 (DB v75) -> 2.14 (DB v79) update, run on a real SQLite database.
 *
 * The 2.14 update crashed in [Migration76To77] with "error in view BEN_BASIC_CACHE: no such table:
 * main.TB_SUSPECTED": the TB_SUSPECTED rebuild renamed a table while the view still pointed at the
 * dropped one. The older migration tests mocked SupportSQLiteDatabase, or used a real database
 * without the view, so they could not see it.
 *
 * 2.13's v75 is built here from the exported 73.json plus the 73 -> 74 and 74 -> 75 General Check-up
 * migrations (the same SQL release-2.13 shipped), with every table, index and view Room creates.
 */
class Migration213To214PathTest {

    @Test
    fun `TB_SUSPECTED rebuild keeps rows and the BEN_BASIC_CACHE view working`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { connection ->
            connection.exec("CREATE TABLE BENEFICIARY (beneficiaryId INTEGER PRIMARY KEY NOT NULL)")
            connection.exec(
                "CREATE TABLE TB_SUSPECTED (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "benId INTEGER NOT NULL, visitDate INTEGER NOT NULL, visitLabel TEXT, " +
                        "typeOfTBCase TEXT, reasonForSuspicion TEXT, hasSymptoms INTEGER NOT NULL, " +
                        "isSputumCollected INTEGER, sputumSubmittedAt TEXT, nikshayId TEXT, " +
                        "sputumTestResult TEXT, isChestXRayDone INTEGER, chestXRayResult TEXT, " +
                        "referralFacility TEXT, isTBConfirmed INTEGER, isDRTBConfirmed INTEGER, " +
                        "recommendedForTpt INTEGER, isConfirmed INTEGER NOT NULL, referred INTEGER, " +
                        "followUps TEXT, syncState INTEGER NOT NULL)"
            )
            connection.exec(
                "CREATE VIEW `BEN_BASIC_CACHE` AS SELECT b.beneficiaryId as benId, " +
                        "IFNULL(tbsp.benId IS NOT NULL, 0) as tbspFilled, tbsp.syncState as tbspSyncState " +
                        "FROM BENEFICIARY b LEFT OUTER JOIN TB_SUSPECTED tbsp ON b.beneficiaryId = tbsp.benId"
            )
            connection.exec("INSERT INTO BENEFICIARY (beneficiaryId) VALUES (19)")
            connection.exec(
                "INSERT INTO TB_SUSPECTED (benId, visitDate, hasSymptoms, recommendedForTpt, isConfirmed, syncState) " +
                        "VALUES (19, 1700000000000, 1, 1, 0, 2)"
            )

            connection.inTransaction { Migration76To77.migrate(jdbcDb(connection)) }

            assertEquals(listOf("BEN_BASIC_CACHE"), connection.names("view"))
            assertEquals(
                listOf(listOf("19", "1", "2")),
                connection.rows("SELECT benId, tbspFilled, tbspSyncState FROM BEN_BASIC_CACHE")
            )
            assertEquals(
                listOf(listOf("1")),
                connection.rows("SELECT isRecommendedForTpt FROM TB_SUSPECTED WHERE benId = 19")
            )
        }
    }

    @Test
    fun `update from the 2_13 database v75 reaches the exact v79 schema`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { connection ->
            createFromSchema(connection, schema(73))
            val db = jdbcDb(connection)
            // 2.13 ran 73 -> 75 when it was installed.
            connection.inTransaction {
                migration(73).migrate(db)
                migration(74).migrate(db)
            }
            connection.exec(
                "INSERT INTO TB_SUSPECTED (benId, visitDate, hasSymptoms, isConfirmed, syncState) " +
                        "VALUES (7, 1700000000000, 1, 0, 0)"
            )

            // The 2.14 update: Room runs every step in one transaction.
            connection.inTransaction { (75..78).forEach { migration(it).migrate(db) } }

            assertMatchesSchema(connection, schema(79))
            assertEquals(listOf(listOf("7")), connection.rows("SELECT benId FROM TB_SUSPECTED"))
            // The view must still be usable after the rebuild.
            connection.rows("SELECT COUNT(*) FROM BEN_BASIC_CACHE")
        }
    }

    // ---------------------------------------------------------------- schema helpers

    private fun migration(from: Int) =
        ALL_MIGRATIONS.single { it.startVersion == from && it.endVersion == from + 1 }

    private fun schema(version: Int): JsonObject {
        val path = "schemas/org.piramalswasthya.sakhi.database.room.InAppDb/$version.json"
        val file = listOf(File(path), File("app/$path")).first { it.exists() }
        return JsonParser.parseString(file.readText()).asJsonObject.getAsJsonObject("database")
    }

    private fun createFromSchema(connection: Connection, schema: JsonObject) {
        schema.getAsJsonArray("entities").map { it.asJsonObject }.forEach { entity ->
            val table = entity["tableName"].asString
            connection.exec(entity["createSql"].asString.replace("\${TABLE_NAME}", table))
            entity.getAsJsonArray("indices")?.forEach { index ->
                connection.exec(index.asJsonObject["createSql"].asString.replace("\${TABLE_NAME}", table))
            }
        }
        schema.getAsJsonArray("views")?.map { it.asJsonObject }?.forEach { view ->
            connection.exec(view["createSql"].asString.replace("\${VIEW_NAME}", view["viewName"].asString))
        }
    }

    /** Table columns, indices and views compared the way Room's validation sees them. */
    private fun assertMatchesSchema(connection: Connection, schema: JsonObject) {
        val entities = schema.getAsJsonArray("entities").map { it.asJsonObject }
        val expectedTables = entities.map { it["tableName"].asString }.sorted()
        val actualTables = connection.names("table")
            .filterNot { it.startsWith("sqlite_") || it == "room_master_table" || it == "android_metadata" }
        assertEquals("tables", expectedTables, actualTables)

        entities.forEach { entity ->
            val table = entity["tableName"].asString
            val pk = entity.getAsJsonObject("primaryKey").getAsJsonArray("columnNames").map { it.asString }.toSet()
            val expectedColumns = entity.getAsJsonArray("fields").map { it.asJsonObject }.map { field ->
                val name = field["columnName"].asString
                listOf(name, field["affinity"].asString, field["notNull"].asBoolean.toString(), (name in pk).toString())
            }.sortedBy { it[0] }
            val actualColumns = connection.rows("PRAGMA table_info(`$table`)", "name", "type", "notnull", "pk")
                .map { (name, type, notNull, isPk) ->
                    listOf(name, type.uppercase(), (notNull == "1").toString(), (isPk != "0").toString())
                }.sortedBy { it[0] }
            assertEquals("columns of $table", expectedColumns, actualColumns)

            val expectedIndices = entity.getAsJsonArray("indices")?.map { it.asJsonObject["name"].asString }
                .orEmpty().sorted()
            val actualIndices = connection.rows("PRAGMA index_list(`$table`)", "name").map { it[0] }
                .filterNot { it.startsWith("sqlite_autoindex") }.sorted()
            assertEquals("indices of $table", expectedIndices, actualIndices)
        }

        val expectedViews = schema.getAsJsonArray("views")?.map { it.asJsonObject["viewName"].asString }
            .orEmpty().sorted()
        assertEquals("views", expectedViews, connection.names("view"))
    }

    // ---------------------------------------------------------------- JDBC helpers

    private fun Connection.exec(sql: String) {
        createStatement().use { it.execute(sql) }
    }

    private fun Connection.inTransaction(block: () -> Unit) {
        exec("BEGIN")
        try {
            block()
            exec("COMMIT")
        } catch (e: Throwable) {
            exec("ROLLBACK")
            throw e
        }
    }

    private fun Connection.names(type: String): List<String> =
        rows("SELECT name FROM sqlite_master WHERE type = '$type' ORDER BY name").map { it[0] }

    /** Rows as strings; [columns] picks columns by name, otherwise every column in order. */
    private fun Connection.rows(sql: String, vararg columns: String): List<List<String>> =
        createStatement().use { statement ->
            statement.executeQuery(sql).use { result ->
                val count = result.metaData.columnCount
                buildList {
                    while (result.next()) {
                        add(
                            if (columns.isEmpty()) (1..count).map { result.getString(it).orEmpty() }
                            else columns.map { result.getString(it).orEmpty() }
                        )
                    }
                }
            }
        }

    /** A SupportSQLiteDatabase whose execSQL / query run on [connection]. */
    private fun jdbcDb(connection: Connection): SupportSQLiteDatabase {
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        every { db.execSQL(any<String>()) } answers { connection.exec(firstArg()) }
        every { db.query(any<String>()) } answers { resultCursor(connection, firstArg()) }
        every { db.query(any<String>(), any<Array<Any?>>()) } answers {
            val args = secondArg<Array<Any?>>()
            val sql = args.fold(firstArg<String>()) { acc, arg -> acc.replaceFirst("?", "'$arg'") }
            resultCursor(connection, sql)
        }
        return db
    }

    private fun resultCursor(connection: Connection, sql: String): Cursor {
        val (names, rows) = connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { result ->
                val count = result.metaData.columnCount
                val names = (1..count).map { result.metaData.getColumnLabel(it) }
                val rows = buildList { while (result.next()) add((1..count).map { result.getString(it) }) }
                names to rows
            }
        }
        val cursor = mockk<Cursor>(relaxed = true)
        var index = -1
        every { cursor.count } returns rows.size
        every { cursor.moveToNext() } answers { index += 1; index < rows.size }
        every { cursor.moveToFirst() } answers { index = 0; rows.isNotEmpty() }
        every { cursor.getColumnIndexOrThrow(any()) } answers { names.indexOf(firstArg<String>()) }
        every { cursor.getColumnIndex(any()) } answers { names.indexOf(firstArg<String>()) }
        every { cursor.getString(any()) } answers { rows[index][firstArg<Int>()] }
        every { cursor.getInt(any()) } answers { rows[index][firstArg<Int>()]?.toInt() ?: 0 }
        every { cursor.getLong(any()) } answers { rows[index][firstArg<Int>()]?.toLong() ?: 0L }
        every { cursor.isNull(any()) } answers { rows[index][firstArg<Int>()] == null }
        return cursor
    }
}
