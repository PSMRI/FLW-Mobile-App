package org.piramalswasthya.sakhi.database.room.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * DPDP consent sync (FLW-1263):
 * - CONSENT_RECORD: witness and guardian details, the SMS choice, and the saveAll outcome
 *   (server Consent ID, or the reason a row was rejected).
 * - CONSENT_EVIDENCE: upload time and a permanent upload failure with its reason.
 * - New tables for what getAll returns: purpose status, server events and pending actions.
 * Columns are added only when missing, so the migration can run on any v80 database.
 */
object Migration80To81 : Migration(80, 81) {

    override fun migrate(db: SupportSQLiteDatabase) {
        val recordColumns = columns(db, "CONSENT_RECORD")
        listOf(
            "witnessName" to "TEXT",
            "witnessRelationship" to "TEXT",
            "guardianType" to "TEXT",
            "guardianPhone" to "TEXT",
            "guardianVerification" to "TEXT",
            "notifyBySms" to "INTEGER NOT NULL DEFAULT 0",
            "serverConsentId" to "TEXT",
            "syncErrorCode" to "TEXT",
            "syncErrorMessage" to "TEXT",
            "syncErrorPurposeCode" to "TEXT",
        ).forEach { (name, type) ->
            if (name !in recordColumns) db.execSQL("ALTER TABLE `CONSENT_RECORD` ADD COLUMN `$name` $type")
        }

        val evidenceColumns = columns(db, "CONSENT_EVIDENCE")
        listOf(
            "uploadedAt" to "INTEGER",
            "uploadFailed" to "INTEGER NOT NULL DEFAULT 0",
            "uploadErrorCode" to "TEXT",
            "uploadErrorMessage" to "TEXT",
        ).forEach { (name, type) ->
            if (name !in evidenceColumns) db.execSQL("ALTER TABLE `CONSENT_EVIDENCE` ADD COLUMN `$name` $type")
        }

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `CONSENT_PURPOSE_STATUS` (" +
                    "`benRegId` INTEGER NOT NULL, " +
                    "`purposeCode` TEXT NOT NULL, " +
                    "`name` TEXT, " +
                    "`isMandatory` INTEGER NOT NULL, " +
                    "`isWithdrawable` INTEGER NOT NULL, " +
                    "`status` TEXT NOT NULL, " +
                    "`validUntil` TEXT, " +
                    "`versionNo` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`benRegId`, `purposeCode`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `CONSENT_EVENT` (" +
                    "`consentId` TEXT NOT NULL, " +
                    "`benRegId` INTEGER NOT NULL, " +
                    "`eventType` TEXT NOT NULL, " +
                    "`consentingParty` TEXT, " +
                    "`noticeVersionId` INTEGER, " +
                    "`languageCode` TEXT, " +
                    "`mode` TEXT, " +
                    "`capturedBy` INTEGER, " +
                    "`capturedAt` TEXT, " +
                    "`serviceLine` TEXT, " +
                    "`purposesJson` TEXT NOT NULL, " +
                    "`withdrawalReason` TEXT, " +
                    "PRIMARY KEY(`consentId`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_CONSENT_EVENT_benRegId` ON `CONSENT_EVENT` (`benRegId`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `CONSENT_PENDING_ACTION` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`benRegId` INTEGER NOT NULL, " +
                    "`reason` TEXT NOT NULL, " +
                    "`purposeCodesJson` TEXT NOT NULL, " +
                    "`dueSince` TEXT)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_CONSENT_PENDING_ACTION_benRegId` " +
                    "ON `CONSENT_PENDING_ACTION` (`benRegId`)"
        )
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): Set<String> {
        val names = mutableSetOf<String>()
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) names += cursor.getString(nameIndex)
        }
        return names
    }
}
