package org.piramalswasthya.sakhi.database.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.model.HouseholdBasicCache
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.model.HouseholdMigrationLog
import org.piramalswasthya.sakhi.model.MigrationStatus

@Dao
interface HouseholdDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(vararg household: HouseholdCache)

    @Update
    suspend fun update(household: HouseholdCache)

    /**
     * Monthly Recap (READ-ONLY): counts households the current ASHA registered in
     * the window [startInclusive, endExclusive). Ownership is `ashaId = :userId`
     * (local saves set the logged-in userId; downloaded rows preserve the original
     * owner's ashaId). Drafts excluded. `householdId` is the PRIMARY KEY, so each
     * registration is one row (COUNT counts it once); rows with a null/0
     * createdTimeStamp fall outside the range and are excluded. Returns an
     * aggregate only.
     */
    @Query(
        "SELECT COUNT(*) FROM HOUSEHOLD " +
                "WHERE ashaId = :userId AND isDraft = 0 " +
                "AND createdTimeStamp >= :startInclusive AND createdTimeStamp < :endExclusive"
    )
    suspend fun countCurrentAshaRegistrations(
        userId: Int,
        startInclusive: Long,
        endExclusive: Long,
    ): Int

    @Query("UPDATE HOUSEHOLD SET processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId")
    suspend fun updateHouseholdToSync(
        householdId: Long,
        proccess: String,
        updateStatus: Int
    )

    // Household ID 0 is the shared parent row for non-household beneficiaries,
    // not a resumable household-registration draft.
    @Query("SELECT * FROM HOUSEHOLD WHERE isDraft = 1 AND householdId != 0 LIMIT 1")
    suspend fun getDraftHousehold(): HouseholdCache?

    @Query("SELECT * FROM HOUSEHOLD WHERE isDraft = 0 and loc_village_Id = :selectedVillage ORDER BY MAX(IFNULL(updatedTimeStamp, 0), IFNULL(createdTimeStamp, 0)) DESC, householdId DESC")
    fun getAllHouseholds(selectedVillage: Int): Flow<List<HouseholdCache>>

    @Query("SELECT h.*, count(b.householdId) as numMembers FROM HOUSEHOLD as h left outer join BENEFICIARY b on b.householdId = h.householdId WHERE h.isDraft = 0 and h.loc_village_Id = :selectedVillage group by h.householdId ORDER BY MAX(IFNULL(h.updatedTimeStamp, 0), IFNULL(h.createdTimeStamp, 0)) DESC, h.householdId DESC")
    fun getAllHouseholdWithNumMembers(selectedVillage: Int): Flow<List<HouseholdBasicCache>>

    @Query("SELECT h.*, count(b.householdId) as numMembers FROM HOUSEHOLD as h left outer join BENEFICIARY b on b.householdId = h.householdId WHERE h.isDraft = 0 and h.loc_village_Id = :selectedVillage AND h.registrationType = 'Yes' group by h.householdId ORDER BY MAX(IFNULL(h.updatedTimeStamp, 0), IFNULL(h.createdTimeStamp, 0)) DESC, h.householdId DESC")
    fun getAllHouseholdForAshaFamilyMembers(selectedVillage: Int): Flow<List<HouseholdBasicCache>>

    @Query("SELECT COUNT(*) FROM HOUSEHOLD WHERE isDraft = 0 and loc_village_Id = :selectedVillage and isDeactivate =0")
    fun getAllHouseholdsCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT * FROM HOUSEHOLD WHERE householdId =:hhId LIMIT 1")
    suspend fun getHousehold(hhId: Long): HouseholdCache?

    // Never delete the household-0 placeholder: BENEFICIARY references it with
    // ON DELETE CASCADE, and all non-household beneficiaries use that parent.
    @Query("DELETE FROM HOUSEHOLD WHERE isDraft = 1 AND householdId != 0")
    suspend fun deleteDraftHousehold()

    @Query("UPDATE HOUSEHOLD SET processed = 'P' WHERE householdId in(:hhId)")
    suspend fun householdSyncedWithServer(vararg hhId: Long)

    // ID 0 is shared by every non-household beneficiary. Updating its primary
    // key would cascade those beneficiaries into a newly registered household.
    @Query("UPDATE HOUSEHOLD SET householdId = :newId WHERE householdId = :oldId AND householdId != 0")
    suspend fun substituteHouseholdId(oldId: Long, newId: Long)

    @Query("SELECT * FROM household WHERE isDraft = 0 AND processed = 'N'")
    suspend fun getAllUnprocessedHousehold(): List<HouseholdCache>

    // ---------------- FLW-1250 Migrant Household ----------------

    /** Registered members of a household. This is the same count as `numMembers` on the household card. */
    @Query("SELECT COUNT(*) FROM BENEFICIARY WHERE householdId = :hhId")
    suspend fun getRegisteredMemberCount(hhId: Long): Int

    /** Active (Migrant In) migrant households. Deactivated households are left out. */
    @Query("SELECT h.*, count(b.householdId) as numMembers FROM HOUSEHOLD as h left outer join BENEFICIARY b on b.householdId = h.householdId WHERE h.isDraft = 0 and h.loc_village_Id = :selectedVillage AND h.isDeactivate = 0 AND h.isMigrant = 1 AND IFNULL(h.migrationStatus, '') != '$MIGRANT_OUT' group by h.householdId ORDER BY MAX(IFNULL(h.updatedTimeStamp, 0), IFNULL(h.createdTimeStamp, 0)) DESC, h.householdId DESC")
    fun getMigrantInHouseholdsWithNumMembers(selectedVillage: Int): Flow<List<HouseholdBasicCache>>

    /** Migrated Out households. Deactivated households are left out. */
    @Query("SELECT h.*, count(b.householdId) as numMembers FROM HOUSEHOLD as h left outer join BENEFICIARY b on b.householdId = h.householdId WHERE h.isDraft = 0 and h.loc_village_Id = :selectedVillage AND h.isDeactivate = 0 AND h.isMigrant = 1 AND h.migrationStatus = '$MIGRANT_OUT' group by h.householdId ORDER BY IFNULL(h.migrationStatusDate, 0) DESC, h.householdId DESC")
    fun getMigrantOutHouseholdsWithNumMembers(selectedVillage: Int): Flow<List<HouseholdBasicCache>>

    @Query("SELECT COUNT(*) FROM HOUSEHOLD WHERE isDraft = 0 AND loc_village_Id = :selectedVillage AND isDeactivate = 0 AND isMigrant = 1 AND IFNULL(migrationStatus, '') != '$MIGRANT_OUT'")
    fun getMigrantInHouseholdsCount(selectedVillage: Int): Flow<Int>

    /** Households a non-household beneficiary can be linked to: not Migrant Out and not full. */
    @Query("SELECT * FROM HOUSEHOLD h WHERE h.isDraft = 0 and h.loc_village_Id = :selectedVillage AND NOT (h.isMigrant = 1 AND IFNULL(h.migrationStatus, '') = '$MIGRANT_OUT') AND (h.totalFamilyMembers <= 0 OR (SELECT COUNT(*) FROM BENEFICIARY b WHERE b.householdId = h.householdId) < h.totalFamilyMembers) ORDER BY MAX(IFNULL(h.updatedTimeStamp, 0), IFNULL(h.createdTimeStamp, 0)) DESC, h.householdId DESC")
    suspend fun getHouseholdsAcceptingMembers(selectedVillage: Int): List<HouseholdCache>

    /**
     * Keeps "registered <= total" true. Raises totalFamilyMembers to the registered count
     * (minimum 1). This covers households from older app versions and from servers that do
     * not send the field, and members that came in by sync. It never lowers a total.
     */
    @Query("UPDATE HOUSEHOLD SET totalFamilyMembers = MAX(1, (SELECT COUNT(*) FROM BENEFICIARY b WHERE b.householdId = HOUSEHOLD.householdId)) WHERE householdId != 0 AND totalFamilyMembers < MAX(1, (SELECT COUNT(*) FROM BENEFICIARY b WHERE b.householdId = HOUSEHOLD.householdId))")
    suspend fun raiseTotalsToRegisteredCount()

    /**
     * Unsynced migrant households that have no beneficiary to carry them in the ben push,
     * plus households with unsynced status-change logs. They are pushed on their own.
     */
    @Query("SELECT h.* FROM HOUSEHOLD h WHERE h.householdId != 0 AND h.isDraft = 0 AND h.processed IN ('N', 'U') AND NOT EXISTS (SELECT 1 FROM BENEFICIARY b WHERE b.householdId = h.householdId) AND (h.isMigrant = 1 OR EXISTS (SELECT 1 FROM HOUSEHOLD_MIGRATION_LOG l WHERE l.householdId = h.householdId AND l.syncState = 0))")
    suspend fun getMemberlessMigrantHouseholdsToPush(): List<HouseholdCache>

    // HOUSEHOLD_MIGRATION_LOG: history of a household's migration status changes

    @Insert
    suspend fun insertMigrationLog(log: HouseholdMigrationLog): Long

    /** All status changes of a household, oldest first. */
    @Query("SELECT * FROM HOUSEHOLD_MIGRATION_LOG WHERE householdId = :hhId ORDER BY changedAt, id")
    suspend fun getMigrationLog(hhId: Long): List<HouseholdMigrationLog>

    @Query("UPDATE HOUSEHOLD_MIGRATION_LOG SET syncState = 2 WHERE id IN (:ids)")
    suspend fun markMigrationLogSynced(ids: List<Long>)

    /**
     * Takes the migrant fields from the server for a household that has no unsynced local
     * change (processed = 'P'), so a local edit is never overwritten. A server total of 0
     * means "not sent" and keeps the local total.
     */
    @Query("UPDATE HOUSEHOLD SET isMigrant = :isMigrant, migrationStatus = :migrationStatus, migrationStatusDate = :migrationStatusDate, totalFamilyMembers = CASE WHEN :totalFamilyMembers > 0 THEN :totalFamilyMembers ELSE totalFamilyMembers END WHERE householdId = :hhId AND processed = 'P'")
    suspend fun updateMigrationFromServer(
        hhId: Long,
        totalFamilyMembers: Int,
        isMigrant: Boolean,
        migrationStatus: String?,
        migrationStatusDate: Long?
    )

    companion object {
        const val MIGRANT_OUT = MigrationStatus.OUT
    }
}
