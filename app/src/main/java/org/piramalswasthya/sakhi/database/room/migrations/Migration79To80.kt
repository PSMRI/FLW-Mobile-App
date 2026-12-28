package org.piramalswasthya.sakhi.database.room.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * DPDP consent (FLW-1263 / 1264 / 1265): tables for the downloaded consent configuration and
 * notices, and for consents captured on the device with their purpose decisions and evidence.
 * New tables only, so existing data is untouched.
 */
object Migration79To80 : Migration(79, 80) {

    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `CONSENT_CONFIG` (" +
                    "`context` TEXT NOT NULL, " +
                    "`projectId` INTEGER NOT NULL, " +
                    "`version` INTEGER NOT NULL, " +
                    "`configJson` TEXT NOT NULL, " +
                    "`fetchedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`context`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `CONSENT_NOTICE` (" +
                    "`context` TEXT NOT NULL, " +
                    "`languageCode` TEXT NOT NULL, " +
                    "`languageName` TEXT NOT NULL, " +
                    "`projectId` INTEGER NOT NULL, " +
                    "`noticeVersionId` INTEGER NOT NULL, " +
                    "`body` TEXT NOT NULL, " +
                    "`textHash` TEXT NOT NULL, " +
                    "`dataItems` TEXT, " +
                    "`retention` TEXT, " +
                    "`recipients` TEXT, " +
                    "`withdrawalInfo` TEXT, " +
                    "`grievanceInfo` TEXT, " +
                    "`declaration` TEXT, " +
                    "`representativeDeclaration` TEXT, " +
                    "`purposesJson` TEXT NOT NULL, " +
                    "`grievanceJson` TEXT, " +
                    "`fetchedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`context`, `languageCode`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `CONSENT_RECORD` (" +
                    "`consentLocalId` TEXT NOT NULL, " +
                    "`beneficiaryId` INTEGER, " +
                    "`benRegId` INTEGER, " +
                    "`context` TEXT NOT NULL, " +
                    "`eventType` TEXT NOT NULL, " +
                    "`consentingParty` TEXT NOT NULL, " +
                    "`projectId` INTEGER NOT NULL, " +
                    "`configVersion` INTEGER NOT NULL, " +
                    "`noticeVersionId` INTEGER NOT NULL, " +
                    "`languageCode` TEXT NOT NULL, " +
                    "`textHash` TEXT NOT NULL, " +
                    "`mode` TEXT NOT NULL, " +
                    "`declarationText` TEXT NOT NULL, " +
                    "`declarationWording` TEXT NOT NULL, " +
                    "`workerConfirmed` INTEGER NOT NULL, " +
                    "`representativeName` TEXT, " +
                    "`representativeRelationship` TEXT, " +
                    "`capturedBy` INTEGER NOT NULL, " +
                    "`capturedAt` INTEGER NOT NULL, " +
                    "`syncState` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`consentLocalId`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_CONSENT_RECORD_beneficiaryId` " +
                    "ON `CONSENT_RECORD` (`beneficiaryId`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `CONSENT_PURPOSE_DECISION` (" +
                    "`consentLocalId` TEXT NOT NULL, " +
                    "`purposeCode` TEXT NOT NULL, " +
                    "`decision` TEXT NOT NULL, " +
                    "`isMandatory` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`consentLocalId`, `purposeCode`), " +
                    "FOREIGN KEY(`consentLocalId`) REFERENCES `CONSENT_RECORD`(`consentLocalId`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `CONSENT_EVIDENCE` (" +
                    "`evidenceLocalId` TEXT NOT NULL, " +
                    "`consentLocalId` TEXT NOT NULL, " +
                    "`type` TEXT NOT NULL, " +
                    "`filePath` TEXT NOT NULL, " +
                    "`mimeType` TEXT NOT NULL, " +
                    "`sha256` TEXT NOT NULL, " +
                    "`sizeBytes` INTEGER NOT NULL, " +
                    "`durationSec` INTEGER, " +
                    "`idempotencyKey` TEXT NOT NULL, " +
                    "`serverEvidenceId` TEXT, " +
                    "`syncState` INTEGER NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`evidenceLocalId`), " +
                    "FOREIGN KEY(`consentLocalId`) REFERENCES `CONSENT_RECORD`(`consentLocalId`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_CONSENT_EVIDENCE_consentLocalId` " +
                    "ON `CONSENT_EVIDENCE` (`consentLocalId`)"
        )
    }
}
