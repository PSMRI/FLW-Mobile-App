package org.piramalswasthya.sakhi.database.room.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.piramalswasthya.sakhi.database.room.migrations.MigrationHelpers.columnExists

// TB Suspected: rebuild with isRecommendedForTpt (from release-2.14, originally numbered 74 -> 75).
object Migration76To77 : Migration(76, 77) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val tptSource = when {
            columnExists(db, "TB_SUSPECTED", "recommendedForTpt") -> "`recommendedForTpt`"
            columnExists(db, "TB_SUSPECTED", "isRecommendedForTpt") -> "`isRecommendedForTpt`"
            else -> "NULL"
        }
        // Views that read TB_SUSPECTED (BEN_BASIC_CACHE). With a view still pointing at the dropped
        // table, the RENAME below fails: "error in view BEN_BASIC_CACHE: no such table:
        // main.TB_SUSPECTED" (2.13 -> 2.14 update crash). Drop them first and recreate each one
        // afterwards from its own stored SQL, so the view stays exactly as it was.
        val dependentViews = viewsReading(db, "TB_SUSPECTED")
        dependentViews.forEach { (name, _) -> db.execSQL("DROP VIEW IF EXISTS `$name`") }
        db.execSQL("DROP TABLE IF EXISTS `TB_SUSPECTED_new`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `TB_SUSPECTED_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `benId` INTEGER NOT NULL,
                `visitDate` INTEGER NOT NULL,
                `visitLabel` TEXT,
                `typeOfTBCase` TEXT,
                `reasonForSuspicion` TEXT,
                `hasSymptoms` INTEGER NOT NULL,
                `isSputumCollected` INTEGER,
                `sputumSubmittedAt` TEXT,
                `nikshayId` TEXT,
                `sputumTestResult` TEXT,
                `isChestXRayDone` INTEGER,
                `chestXRayResult` TEXT,
                `referralFacility` TEXT,
                `isTBConfirmed` INTEGER,
                `isDRTBConfirmed` INTEGER,
                `isRecommendedForTpt` INTEGER,
                `isConfirmed` INTEGER NOT NULL,
                `referred` INTEGER,
                `followUps` TEXT,
                `syncState` INTEGER NOT NULL,
                FOREIGN KEY(`benId`) REFERENCES `BENEFICIARY`(`beneficiaryId`)
                    ON UPDATE CASCADE ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `TB_SUSPECTED_new` (
                `id`, `benId`, `visitDate`, `visitLabel`, `typeOfTBCase`, `reasonForSuspicion`,
                `hasSymptoms`, `isSputumCollected`, `sputumSubmittedAt`, `nikshayId`,
                `sputumTestResult`, `isChestXRayDone`, `chestXRayResult`, `referralFacility`,
                `isTBConfirmed`, `isDRTBConfirmed`, `isRecommendedForTpt`, `isConfirmed`,
                `referred`, `followUps`, `syncState`
            )
            SELECT
                `id`, `benId`, `visitDate`, `visitLabel`, `typeOfTBCase`, `reasonForSuspicion`,
                `hasSymptoms`, `isSputumCollected`, `sputumSubmittedAt`, `nikshayId`,
                `sputumTestResult`, `isChestXRayDone`, `chestXRayResult`, `referralFacility`,
                `isTBConfirmed`, `isDRTBConfirmed`, $tptSource, `isConfirmed`,
                `referred`, `followUps`, `syncState`
            FROM `TB_SUSPECTED`
            """.trimIndent()
        )
        db.execSQL("DROP TABLE `TB_SUSPECTED`")
        db.execSQL("ALTER TABLE `TB_SUSPECTED_new` RENAME TO `TB_SUSPECTED`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `ind_tbs` ON `TB_SUSPECTED` (`benId`)")
        dependentViews.forEach { (_, createSql) -> db.execSQL(createSql) }
    }

    /** Name and CREATE VIEW statement of every view whose SQL mentions [table]. */
    private fun viewsReading(db: SupportSQLiteDatabase, table: String): List<Pair<String, String>> {
        val views = mutableListOf<Pair<String, String>>()
        db.query(
            "SELECT name, sql FROM sqlite_master WHERE type = 'view' AND sql LIKE '%$table%'"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sql = cursor.getString(1) ?: continue
                views.add(cursor.getString(0) to sql)
            }
        }
        return views
    }
}
