package org.piramalswasthya.sakhi.database.room.migrations

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

class Migration80To81Test {

    private val executed = mutableListOf<String>()

    private fun cursorOf(names: List<String>): Cursor {
        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.getColumnIndexOrThrow("name") } returns 1
        every { cursor.moveToNext() } returnsMany (names.map { true } + false)
        if (names.isNotEmpty()) every { cursor.getString(1) } returnsMany names
        return cursor
    }

    private fun database(recordColumns: List<String>, evidenceColumns: List<String>): SupportSQLiteDatabase {
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        val recordCursor = cursorOf(recordColumns)
        val evidenceCursor = cursorOf(evidenceColumns)
        every { db.query("PRAGMA table_info(`CONSENT_RECORD`)") } returns recordCursor
        every { db.query("PRAGMA table_info(`CONSENT_EVIDENCE`)") } returns evidenceCursor
        every { db.execSQL(any()) } answers { executed += firstArg<String>(); Unit }
        return db
    }

    @Test
    fun versions_are80To81() {
        assertEquals(80, Migration80To81.startVersion)
        assertEquals(81, Migration80To81.endVersion)
    }

    @Test
    fun migrate_onAnOldDatabase_addsEveryColumnAndCreatesTheNewTables() {
        val db = database(listOf("consentLocalId", "beneficiaryId"), listOf("evidenceLocalId"))

        Migration80To81.migrate(db)

        assertEquals(10, executed.count { it.startsWith("ALTER TABLE `CONSENT_RECORD`") })
        assertEquals(4, executed.count { it.startsWith("ALTER TABLE `CONSENT_EVIDENCE`") })
        assertEquals(1, executed.count { it.contains("CREATE TABLE IF NOT EXISTS `CONSENT_PURPOSE_STATUS`") })
        assertEquals(1, executed.count { it.contains("CREATE TABLE IF NOT EXISTS `CONSENT_EVENT`") })
        assertEquals(1, executed.count { it.contains("CREATE TABLE IF NOT EXISTS `CONSENT_PENDING_ACTION`") })
        assertEquals(2, executed.count { it.startsWith("CREATE INDEX IF NOT EXISTS") })
        assertEquals(
            1,
            executed.count { it == "ALTER TABLE `CONSENT_RECORD` ADD COLUMN `notifyBySms` INTEGER NOT NULL DEFAULT 0" }
        )
        assertEquals(
            1,
            executed.count { it == "ALTER TABLE `CONSENT_EVIDENCE` ADD COLUMN `uploadFailed` INTEGER NOT NULL DEFAULT 0" }
        )
    }

    @Test
    fun migrate_whenColumnsAlreadyExist_onlyCreatesTheTables() {
        val db = database(
            listOf(
                "witnessName", "witnessRelationship", "guardianType", "guardianPhone", "guardianVerification",
                "notifyBySms", "serverConsentId", "syncErrorCode", "syncErrorMessage", "syncErrorPurposeCode",
            ),
            listOf("uploadedAt", "uploadFailed", "uploadErrorCode", "uploadErrorMessage"),
        )

        Migration80To81.migrate(db)

        assertEquals(0, executed.count { it.startsWith("ALTER TABLE") })
        assertEquals(5, executed.size)
        verify { db.query("PRAGMA table_info(`CONSENT_RECORD`)") }
        verify { db.query("PRAGMA table_info(`CONSENT_EVIDENCE`)") }
    }

    @Test
    fun migrate_withEmptyTables_addsEveryColumn() {
        val db = database(emptyList(), emptyList())

        Migration80To81.migrate(db)

        assertEquals(14, executed.count { it.startsWith("ALTER TABLE") })
    }
}
