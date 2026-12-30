package org.piramalswasthya.sakhi.repositories

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.BenDao
import org.piramalswasthya.sakhi.database.room.dao.HouseholdDao
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.model.HouseholdMembers
import org.piramalswasthya.sakhi.model.HouseholdMigrationLog
import org.piramalswasthya.sakhi.model.MigrationStatus
import org.piramalswasthya.sakhi.model.MigrationStatusResolver
import javax.inject.Inject

class HouseholdRepo @Inject constructor(
    private val dao: HouseholdDao,
    private val benDao: BenDao
) {
    suspend fun getDraftRecord(): HouseholdCache? {
        return withContext(Dispatchers.IO) {
            dao.getDraftHousehold()
        }
    }


    suspend fun getRecord(hhId: Long): HouseholdCache? {
        return withContext(Dispatchers.IO) {
            dao.getHousehold(hhId)
        }
    }

    suspend fun getAllHouseholds(villageId: Int): List<HouseholdCache> = withContext(Dispatchers.IO) {
        dao.getAllHouseholds(villageId).first()
    }

    suspend fun persistRecord(householdCache: HouseholdCache?, isFinal: Boolean = false) {
        withContext(Dispatchers.IO) {
            householdCache?.let {
                if (dao.getHousehold(it.householdId) == null)
                    dao.upsert(it)
                else
                    dao.update(it)
            }
        }
    }

    suspend fun substituteHouseholdIdForDraft(it: HouseholdCache) {
        dao.substituteHouseholdId(0, it.householdId)
        it.isDraft = false
    }

    suspend fun getAllBenOfHousehold(householdId: Long): List<BenRegCache> {
        return withContext(Dispatchers.IO) {
            benDao.getAllBenForHousehold(householdId)
        }
    }

    suspend fun deleteHouseholdDraft() {
        withContext(Dispatchers.IO) {
            dao.deleteDraftHousehold()
        }
    }

    suspend fun updateHousehold(household: HouseholdCache) {
        withContext(Dispatchers.IO) {
            dao.update(household)
        }
    }

    suspend fun updateHouseholdToSync(householdId: Long) {
        withContext(Dispatchers.IO) {
            dao.updateHouseholdToSync(householdId = householdId,"U",2)
        }
    }

    // ---------------- FLW-1250 Migrant Household ----------------

    suspend fun getRegisteredMemberCount(hhId: Long): Int = withContext(Dispatchers.IO) {
        dao.getRegisteredMemberCount(hhId)
    }

    /** Why [adding] members cannot be added to [hhId] right now, or null when they can. */
    suspend fun getAddMemberBlock(hhId: Long, adding: Int = 1): HouseholdMembers.AddMemberBlock? =
        withContext(Dispatchers.IO) {
            if (hhId == 0L) return@withContext null
            val household = dao.getHousehold(hhId) ?: return@withContext null
            HouseholdMembers.addMemberBlock(
                hhId,
                dao.getRegisteredMemberCount(hhId),
                household.totalFamilyMembers,
                household.isMigrant,
                household.migrationStatus,
                adding
            )
        }

    suspend fun getHouseholdsAcceptingMembers(villageId: Int): List<HouseholdCache> =
        withContext(Dispatchers.IO) { dao.getHouseholdsAcceptingMembers(villageId) }

    suspend fun logMigrationChange(
        hhId: Long, oldStatus: String?, newStatus: String?, statusDate: Long, userName: String
    ) {
        withContext(Dispatchers.IO) {
            dao.insertMigrationLog(
                HouseholdMigrationLog(
                    householdId = hhId,
                    oldStatus = oldStatus,
                    newStatus = newStatus,
                    statusDate = statusDate,
                    changedBy = userName,
                    changedAt = System.currentTimeMillis()
                )
            )
        }
    }

    /**
     * Switches a migrant household between Migrant In and Migrant Out from the household card.
     * The household is marked for sync, the change is logged, and the household's
     * beneficiaries are flagged so the household goes out with the existing ben push
     * (a household without members is pushed on its own). Returns false when nothing changed.
     */
    suspend fun changeMigrationStatus(
        hhId: Long, newStatus: String, statusDate: Long, userName: String
    ): Boolean = withContext(Dispatchers.IO) {
        val household = dao.getHousehold(hhId) ?: return@withContext false
        if (!household.isMigrant || household.migrationStatus == newStatus) return@withContext false
        val oldStatus = household.migrationStatus
        val date = if (newStatus == MigrationStatus.OUT)
            MigrationStatusResolver.movingOutDate(statusDate, household.createdTimeStamp) else statusDate
        household.migrationStatus = newStatus
        household.migrationStatusDate = date
        if (household.processed != "N") {
            household.processed = "U"
            household.serverUpdatedStatus = 2
        }
        household.updatedTimeStamp = System.currentTimeMillis()
        household.updatedBy = userName
        dao.update(household)
        logMigrationChange(hhId, oldStatus, newStatus, date, userName)
        benDao.updateBenToSync(hhId, SyncState.UNSYNCED, "U", 2)
        true
    }

}
