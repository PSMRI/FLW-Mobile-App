package org.piramalswasthya.sakhi.database.room.dao

import androidx.lifecycle.LiveData
import androidx.paging.PagingSource
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.helpers.Konstants
import org.piramalswasthya.sakhi.model.*

@Dao
interface BenDao {

    @Query("SELECT beneficiaryId FROM BENEFICIARY WHERE benRegId = :benRegId LIMIT 1")
    suspend fun getBeneficiaryIdByRegId(benRegId: Long): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(vararg ben: BenRegCache)

    @Update
    suspend fun updateBen(ben: BenRegCache)

    /**
     * Monthly Recap (READ-ONLY): counts beneficiaries (family members) the current
     * ASHA registered in the window [startInclusive, endExclusive). Ownership is
     * `ashaId = :userId` (local saves set the logged-in userId; downloaded rows
     * preserve the original owner's ashaId). Drafts excluded; deactivated-later
     * beneficiaries are intentionally still counted (the achievement is "registered
     * this month"). `beneficiaryId` is the PRIMARY KEY and the temp id is migrated
     * in place on sync, so each registration is exactly one row. Returns an
     * aggregate only.
     */
    @Query(
        "SELECT COUNT(*) FROM BENEFICIARY " +
                "WHERE ashaId = :userId AND isDraft = 0 " +
                "AND regDate >= :startInclusive AND regDate < :endExclusive"
    )
    suspend fun countCurrentAshaRegistrations(
        userId: Int,
        startInclusive: Long,
        endExclusive: Long,
    ): Int

    @Query("UPDATE  BENEFICIARY SET syncState = :unsynced ,processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId")
    suspend fun updateBenToSync(
        householdId: Long,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query("UPDATE  BENEFICIARY SET isSpouseAdded = 1 , syncState = :unsynced ,processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND familyHeadRelationPosition = 19")
    suspend fun updateHofSpouseAdded(
        householdId: Long,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET isChildrenAdded = 1 , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND beneficiaryId = :benId"
    )
    suspend fun updateBeneficiaryChildrenAdded(
        householdId: Long,
        benId: Long,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET fatherName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND fatherName = :parentName AND (familyHeadRelationPosition = 9 OR familyHeadRelationPosition = 10)"
    )
    suspend fun updateFatherInChildren(
        benName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET motherName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND motherName = :parentName AND (familyHeadRelationPosition = 9 OR familyHeadRelationPosition = 10)"
    )
    suspend fun updateMotherInChildren(
        benName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET gen_spouseName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE gen_maritalStatusId = 2 AND householdId = :householdId AND gen_spouseName = :spouseName AND (familyHeadRelationPosition = 5 OR familyHeadRelationPosition = 6)"
    )
    suspend fun updateSpouseOfHoF(
        benName: String,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET gen_marriageDate = :marriageDate , gen_ageAtMarriage = :ageAtMarriage, syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND gen_spouseName = :spouseName"
    )
    suspend fun updateMarriageAgeOfWife(
        marriageDate: Long,
        ageAtMarriage: Int,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET gen_marriageDate = :marriageDate , gen_ageAtMarriage = :ageAtMarriage, syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND gen_spouseName = :spouseName"
    )
    suspend fun updateMarriageAgeOfHusband(
        marriageDate: Long,
        ageAtMarriage: Int,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET gen_spouseName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE gen_maritalStatusId = 2 AND householdId = :householdId AND gen_spouseName = :spouseName"
    )
    suspend fun updateSpouse(
        benName: String,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET fatherName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND fatherName = :parentName"
    )
    suspend fun updateFather(
        benName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET motherName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND motherName = :parentName"
    )
    suspend fun updateMother(
        benName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET firstName = :babyName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND motherName = :parentName AND age < 1"
    )
    suspend fun updateBabyName(
        babyName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET lastName = :lastName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE gen_maritalStatusId = 2 AND householdId = :householdId AND gen_spouseName = :spouseName"
    )
    suspend fun updateSpouseLastName(
        lastName: String,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET lastName = :lastName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND fatherName = :parentName"
    )
    suspend fun updateChildrenLastName(
        lastName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query("UPDATE  BENEFICIARY SET isSpouseAdded = 1 , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND beneficiaryId = :benId")
    suspend fun updateBeneficiarySpouseAdded(householdId: Long,benId: Long, unsynced: SyncState,  proccess: String,
                                             updateStatus: Int)

    @Query("SELECT * FROM BENEFICIARY WHERE isDraft = 1 and householdId =:hhId LIMIT 1")
    suspend fun getDraftBenKidForHousehold(hhId: Long): BenRegCache?

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND isDeactivate = 0" + BenListOrder.LIFO)
    fun getAllBen(selectedVillage: Int): Flow<List<BenBasicCache>>

    /** FLW-1250: [getAllBen] without Migrant Out households, for the NCD and General Check-up lists. */
    @Query("SELECT * FROM BEN_DUE_CACHE where villageId = :selectedVillage AND isDeactivate = 0" + BenListOrder.LIFO)
    fun getAllBenForDueList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("""
        SELECT * FROM BEN_BASIC_CACHE
        WHERE villageId = :selectedVillage
        AND isDeactivate = 0
        AND (:source = 0
            OR (:source = 1 AND abhaId IS NOT NULL)
            OR (:source = 2 AND rchId IS NOT NULL AND rchId != '')
            OR (:source = 3 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 30 AND isDeath = 0)
            OR (:source = 4 AND gender = 'Female' AND isDeath = 0
                AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49
                AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2))
            OR (:source = 5 AND hhId = 0)
        )
        AND (:filterType = 0
            OR (:filterType = 1 AND abhaId IS NOT NULL)
            OR (:filterType = 2 AND abhaId IS NULL)
            OR (:filterType = 3 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 40 AND isDeath = 0 OR isDeath IS NULL OR isDeath = 'undefined')
            OR (:filterType = 4 AND gender = 'Female' AND isDeath = 0
                AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49
                AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2))
        )
        AND (:query = '' OR
            benName LIKE '%' || :query || '%'
            OR benSurname LIKE '%' || :query || '%'
            OR CAST(mobileNo AS TEXT) LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR REPLACE(IFNULL(abhaId, ''), '-', '') LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR IFNULL(familyHeadName, '') LIKE '%' || :query || '%'
            OR IFNULL(spouseName, '') LIKE '%' || :query || '%'
            OR IFNULL(fatherName, '') LIKE '%' || :query || '%'
            OR CAST(benId AS TEXT) LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR CAST(hhId AS TEXT) LIKE '%' || :query || '%'
            OR IFNULL(rchId, '') LIKE '%' || REPLACE(:query, ' ', '') || '%'
        )
    """ + BenListOrder.LIFO)
    fun searchBen(selectedVillage: Int, source: Int, filterType: Int, query: String): Flow<List<BenBasicCache>>

    @Query("""
        SELECT * FROM BEN_BASIC_CACHE
        WHERE villageId = :selectedVillage
        AND isDeactivate = 0
        AND (:source = 0
            OR (:source = 1 AND abhaId IS NOT NULL)
            OR (:source = 2 AND rchId IS NOT NULL AND rchId != '')
            OR (:source = 3 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 30 AND isDeath = 0)
            OR (:source = 4 AND gender = 'Female' AND isDeath = 0
                AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49
                AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2))
            OR (:source = 5 AND hhId = 0)
        )
        AND (:filterType = 0
            OR (:filterType = 1 AND abhaId IS NOT NULL)
            OR (:filterType = 2 AND abhaId IS NULL)
            OR (:filterType = 3 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 40 AND isDeath = 0 OR isDeath IS NULL OR isDeath = 'undefined')
            OR (:filterType = 4 AND gender = 'Female' AND isDeath = 0
                AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49
                AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2))
        )
        AND (:query = '' OR
            LOWER(REPLACE(benName || ' ' || IFNULL(benSurname, ''), ' ', '')) 
            LIKE '%' || LOWER(REPLACE(:query, ' ', '')) || '%' 
            OR LOWER(REPLACE(benName, ' ', '')) LIKE '%' || LOWER(REPLACE(:query, ' ', '')) || '%'
            OR LOWER(REPLACE(benSurname, ' ', '')) LIKE '%' || LOWER(REPLACE(:query, ' ', '')) || '%'
            OR CAST(mobileNo AS TEXT) LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR REPLACE(IFNULL(abhaId, ''), '-', '') LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR LOWER(REPLACE(IFNULL(familyHeadName, ''), ' ', '')) LIKE '%' || LOWER(REPLACE(:query, ' ', '')) || '%'
            OR LOWER(REPLACE(IFNULL(spouseName, ''), ' ', '')) LIKE '%' || LOWER(REPLACE(:query, ' ', '')) || '%'
            OR LOWER(REPLACE(IFNULL(fatherName, ''), ' ', '')) LIKE '%' || LOWER(REPLACE(:query, ' ', '')) || '%'
            OR CAST(benId AS TEXT) LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR CAST(hhId AS TEXT) LIKE '%' || :query || '%'
            OR IFNULL(rchId, '') LIKE '%' || REPLACE(:query, ' ', '') || '%'
        )
        ORDER BY CASE
            WHEN isDeath = 0 THEN 0
            WHEN isDeath = 1 THEN 1
            ELSE 2
        END
    """ + BenListOrder.LIFO_AFTER_ALIVE)
    fun searchBenPaged(selectedVillage: Int, source: Int, filterType: Int, query: String): PagingSource<Int, BenBasicCache>

    @Query("""
        SELECT * FROM BEN_BASIC_CACHE
        WHERE villageId = :selectedVillage
        AND isDeactivate = 0
        AND (:source = 0
            OR (:source = 1 AND abhaId IS NOT NULL)
            OR (:source = 2 AND rchId IS NOT NULL AND rchId != '')
            OR (:source = 3 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 30 AND isDeath = 0)
            OR (:source = 4 AND gender = 'Female' AND isDeath = 0
                AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49
                AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2))
            OR (:source = 5 AND hhId = 0)
        )
        AND (:filterType = 0
            OR (:filterType = 1 AND abhaId IS NOT NULL)
            OR (:filterType = 2 AND abhaId IS NULL)
            OR (:filterType = 3 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 40 AND isDeath = 0 OR isDeath IS NULL OR isDeath = 'undefined')
            OR (:filterType = 4 AND gender = 'Female' AND isDeath = 0
                AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49
                AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2))
        )
        AND (:query = '' OR
            benName LIKE '%' || :query || '%'
            OR benSurname LIKE '%' || :query || '%'
            OR CAST(mobileNo AS TEXT) LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR REPLACE(IFNULL(abhaId, ''), '-', '') LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR IFNULL(familyHeadName, '') LIKE '%' || :query || '%'
            OR IFNULL(spouseName, '') LIKE '%' || :query || '%'
            OR IFNULL(fatherName, '') LIKE '%' || :query || '%'
            OR CAST(benId AS TEXT) LIKE '%' || REPLACE(:query, ' ', '') || '%'
            OR CAST(hhId AS TEXT) LIKE '%' || :query || '%'
            OR IFNULL(rchId, '') LIKE '%' || REPLACE(:query, ' ', '') || '%'
        )
       ORDER BY CASE
    WHEN isDeath = 0 AND isDeactivate = 0 THEN 0
    WHEN isDeath = 1 AND isDeactivate = 0 THEN 1
    WHEN isDeactivate = 1 THEN 2
    ELSE 4
    END ASC
    """ + BenListOrder.LIFO_AFTER_ALIVE)
    suspend fun searchBenOnce(selectedVillage: Int, source: Int, filterType: Int, query: String): List<BenBasicCache>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND abhaId IS NOT NULL AND isDeactivate = 0" + BenListOrder.LIFO)
    fun getAllBenWithAbha(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND abhaId IS NULL and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllBenWithoutAbha(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND rchId IS NOT NULL AND rchId != '' AND isDeactivate = 0" + BenListOrder.LIFO)
    fun getAllBenWithRch(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND  isDeactivate = 0 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 30 AND isDeath = 0" + BenListOrder.LIFO)
    fun getAllBenAboveThirty(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE villageId = :selectedVillage AND isDeactivate=0 AND gender = 'Female' AND isDeath = 0 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49 AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2)" + BenListOrder.LIFO)
    fun getAllBenWARA(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage and gender = :gender and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllBenGender(selectedVillage: Int, gender: String): Flow<List<BenBasicCache>>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE where villageId = :selectedVillage and gender = :gender and isDeactivate=0")
    fun getAllBenGenderCount(selectedVillage: Int, gender: String): Flow<Int>

    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE where villageId = :selectedVillage and hhId = :hhId" + BenListOrder.LIFO)
    fun getAllTbScreeningBen(selectedVillage: Int,hhId: Long): Flow<List<BenWithTbScreeningCache>>


    @Transaction
    @Query(
                "SELECT DISTINCT ben.*, CASE WHEN BENEFICIARY.householdId = 0 " +
                "AND TRIM(COALESCE(BENEFICIARY.livingPlace, '')) IN ('Prison', 'कारागार', 'কারাগার', 'কাৰাগাৰ') " +
                "THEN 1 ELSE 0 END AS isPrisonResident FROM BEN_DUE_CACHE ben " +
                "LEFT JOIN TB_SCREENING ON ben.benId = TB_SCREENING.benId " +
                "LEFT JOIN ncd_referal_all_visit referral ON ben.benId = referral.benId " +
                "LEFT JOIN BENEFICIARY ON BENEFICIARY.beneficiaryId = ben.benId " +
                "WHERE ben.villageId = :selectedVillage " +
                "AND ben.isDeactivate = 0 AND ben.isDeath = 0 " +
                "AND (" +
                "(TB_SCREENING.keyPopulationRiskFactors IS NOT NULL " +
                "AND TB_SCREENING.keyPopulationRiskFactors != '' " +
                "AND TB_SCREENING.keyPopulationRiskFactors != '[]') " +
                "OR EXISTS (SELECT 1 FROM CBAC WHERE CBAC.benId = ben.benId " +
                "AND (CBAC.cbac_smoke_posi IN (2, 3) " +
                "OR CBAC.cbac_alcohol_posi = 2 " +
                "OR CBAC.cbac_fuel_used_posi BETWEEN 1 AND 5 " +
                "OR CBAC.cbac_occupational_exposure_posi = 3)) " +
                "OR ben.reproductiveStatusId IN (2, 3) " +
                "OR (ben.dob IS NOT NULL AND " +
                "CAST((strftime('%s','now') - ben.dob/1000)/60/60/24/365 AS INTEGER) > 60) " +
                "OR LOWER(COALESCE(referral.diagnosisCodes, '')) LIKE '%hypertension%' " +
                "OR LOWER(COALESCE(referral.diagnosisCodes, '')) LIKE '%diabetes%' " +
                "OR (BENEFICIARY.householdId = 0 " +
                "AND TRIM(COALESCE(BENEFICIARY.livingPlace, '')) IN ('Prison', 'कारागार', 'কারাগার', 'কাৰাগাৰ'))" +
                ") " + BenListOrder.LIFO_BEN
    )
    fun getAllTbScreenedRiskFactorBen(selectedVillage: Int): Flow<List<BenWithTbScreeningCache>>

    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE where villageId = :selectedVillage   and isDeactivate=0 and isDeath=0")
    fun getAllScreeningBen(selectedVillage: Int): Flow<List<BenWithTbScreeningCache>>


    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE where villageId = :selectedVillage and hhId = :hhId  and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllMalariaScreeningBen(selectedVillage: Int,hhId: Long): Flow<List<BenWithMalariaScreeningCache>>

    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE where villageId = :selectedVillage and hhId = :hhId and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllAESScreeningBen(selectedVillage: Int,hhId: Long): Flow<List<BenWithAESScreeningCache>>

    @Transaction
    @Query("SELECT * FROM IRS_ROUND where householdId = :hhId")
    fun getAllIRSRoundBen(hhId: Long): Flow<List<IRSRoundScreening>>

    @Transaction
    @Query("SELECT * FROM IRS_ROUND WHERE householdId = :hhId ORDER BY rounds DESC LIMIT 1")
    fun getLastIRSRoundBen(hhId: Long): Flow<IRSRoundScreening?>
    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE where villageId = :selectedVillage and hhId = :hhId and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllKALAZARScreeningBen(selectedVillage: Int,hhId: Long): Flow<List<BenWithKALAZARScreeningCache>>

    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE where villageId = :selectedVillage and hhId = :hhId and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllLeprosyScreeningBen(selectedVillage: Int,hhId: Long): Flow<List<BenWithLeprosyScreeningCache>>


    @Transaction
    @Query("""
    SELECT b.*, l.leprosySymptomsPosition 
    FROM BEN_DUE_CACHE b 
    INNER JOIN LEPROSY_SCREENING l ON b.benId = l.benId 
    WHERE b.villageId = :selectedVillage
    AND b.isDeactivate=0
    AND l.leprosySymptomsPosition = :symptomsPosition
    AND l.isConfirmed = 0 
""" + BenListOrder.LIFO_B)
    fun getLeprosyScreeningBenBySymptoms(selectedVillage: Int,  symptomsPosition: Int): Flow<List<BenWithLeprosyScreeningCache>>

    @Query("""
    SELECT COUNT(*) 
    FROM BEN_DUE_CACHE b 
    INNER JOIN LEPROSY_SCREENING l ON b.benId = l.benId 
    WHERE b.villageId = :selectedVillage 
    AND b.isDeactivate=0
    AND l.leprosySymptomsPosition = :symptomsPosition
    AND l.isConfirmed = 0
""")
    fun getLeprosyScreeningBenCountBySymptoms(selectedVillage: Int, symptomsPosition: Int): Flow<Int>

    @Transaction
    @Query("""
    SELECT b.*, l.isConfirmed
    FROM BEN_DUE_CACHE b
    INNER JOIN LEPROSY_SCREENING l ON b.benId = l.benId
    WHERE b.villageId = :selectedVillage
    AND b.isDeactivate=0
      AND l.isConfirmed = 1
""" + BenListOrder.LIFO_B)
    fun getConfirmedLeprosyCases(
        selectedVillage: Int
    ): Flow<List<BenWithLeprosyScreeningCache>>

    @Query("""
    SELECT COUNT(*)
    FROM BEN_DUE_CACHE b
    INNER JOIN LEPROSY_SCREENING l ON b.benId = l.benId
    WHERE b.villageId = :selectedVillage
    AND  isDeactivate=0
    AND l.isConfirmed = 1
""")
    fun getConfirmedLeprosyCaseCount(
        selectedVillage: Int
    ): Flow<Int>

    @Transaction
    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE benId = :benId and isDeactivate=0")
    suspend fun getBenWithLeprosyScreeningAndFollowUps(benId: Long): BenWithLeprosyScreeningCache?
    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE where villageId = :selectedVillage and hhId = :hhId and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllFilariaScreeningBen(selectedVillage: Int,hhId: Long): Flow<List<BenWithFilariaScreeningCache>>


    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE where villageId = :selectedVillage and isDeactivate=0")
    fun getAllBenCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE WHERE villageId = :selectedVillage AND hhId = 0 AND isDeactivate = 0")
    fun getNonHouseholdBenCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND isDeactivate=0 AND abhaId IS NOT NULL")
    fun getAllBenWithAbhaCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND isDeactivate=0 AND abhaId IS NOT NULL AND isNewAbha = 0")
    fun getAllBenWithOldAbhaCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND isDeactivate=0 AND abhaId IS NOT NULL AND isNewAbha = 1")
    fun getAllBenWithNewAbhaCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND isDeactivate=0 AND rchId IS NOT NULL AND rchId != ''")
    fun getAllBenWithRchCount(selectedVillage: Int): Flow<Int>

    @Query("""
        SELECT parent.beneficiaryId as benId, COUNT(child.beneficiaryId) as childCount
        FROM BENEFICIARY parent
        LEFT JOIN BENEFICIARY child
            ON child.householdId = parent.householdId
            AND child.beneficiaryId != parent.beneficiaryId
            AND (parent.firstName IS NULL OR parent.firstName = '' OR child.motherName LIKE parent.firstName || '%')
        WHERE parent.isDraft = 0
            AND parent.loc_village_id = :selectedVillage
            AND parent.isDeactivate = 0
        GROUP BY parent.beneficiaryId
    """)
    fun getChildCountsForAllBen(selectedVillage: Int): Flow<List<BenChildCount>>

    @Query("""
        SELECT COUNT(child.beneficiaryId)
        FROM BENEFICIARY parent
        LEFT JOIN BENEFICIARY child
            ON child.householdId = parent.householdId
            AND child.beneficiaryId != parent.beneficiaryId
            AND (parent.firstName IS NULL OR parent.firstName = '' OR child.motherName LIKE parent.firstName || '%')
        WHERE parent.beneficiaryId = :benId
            AND parent.isDraft = 0
            AND parent.isDeactivate = 0
    """)
    suspend fun getChildCountForBen(benId: Long): Int

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE hhId = :hhId" + BenListOrder.LIFO)
    fun getAllBasicBenForHousehold(hhId: Long): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BENEFICIARY WHERE householdId = :hhId")
    suspend fun getAllBenForHousehold(hhId: Long): List<BenRegCache>

    @Query("SELECT * FROM BENEFICIARY WHERE householdId = :hhId AND beneficiaryId != :selectedbenIdFromArgs AND (:firstName IS NULL OR :firstName = '' OR motherName LIKE :firstName || '%') order by age desc")
    suspend fun getChildBenForHousehold(hhId: Long, selectedbenIdFromArgs: Long, firstName: String?): List<BenRegCache>

    @Query("""
    SELECT COUNT(*) FROM BENEFICIARY
    WHERE householdId = :hhId
    AND beneficiaryId != :selectedbenIdFromArgs
    AND age < 15
    AND (:firstName IS NULL OR :firstName = '' OR motherName LIKE :firstName || '%')
    """)
    suspend fun getBelow15Count(
        hhId: Long,
        selectedbenIdFromArgs: Long,
        firstName: String?
    ): Int

    @Query("""
    SELECT COUNT(*) FROM BENEFICIARY
    WHERE householdId = :hhId
    AND beneficiaryId != :selectedbenIdFromArgs
    AND age >= 15
    AND (:firstName IS NULL OR :firstName = '' OR motherName LIKE :firstName || '%')
    """)
    suspend fun get15aboveCount(
        hhId: Long,
        selectedbenIdFromArgs: Long,
        firstName: String?
    ): Int

    @Query("SELECT * FROM BENEFICIARY WHERE beneficiaryId =:benId AND householdId = :hhId LIMIT 1")
    suspend fun getBen(hhId: Long, benId: Long): BenRegCache?

    @Query("SELECT * FROM BENEFICIARY WHERE beneficiaryId =:benId LIMIT 1")
    suspend fun getBen(benId: Long): BenRegCache?

    @Query("SELECT EXISTS(SELECT 1 FROM BENEFICIARY WHERE beneficiaryId = :benId AND isDeath = 1)")
    suspend fun isBenDead(benId: Long): Boolean


    @Query("UPDATE BENEFICIARY SET syncState = :syncState WHERE beneficiaryId =:benId AND householdId = :hhId")
    suspend fun setSyncState(hhId: Long, benId: Long, syncState: SyncState)

    @Query("DELETE FROM BENEFICIARY WHERE householdId = :hhId and isKid = :kid")
    suspend fun deleteBen(hhId: Long, kid: Boolean)

    @Query("UPDATE BENEFICIARY SET beneficiaryId = :newId, benRegId = :benRegId WHERE householdId = :hhId AND beneficiaryId =:oldId")
    suspend fun substituteBenId(hhId: Long, oldId: Long, newId: Long, benRegId: Long)

    @Query("UPDATE BENEFICIARY SET serverUpdatedStatus = 1 , beneficiaryId = :newId , benRegId =:newBenRegId ,processed = 'U', userImage = :imageUri  WHERE householdId = :hhId AND beneficiaryId =:oldId")
    suspend fun updateToFinalBenId(hhId: Long, oldId: Long, newId: Long, imageUri: String? = null,newBenRegId:Long)

    /** Moves the DPDP consent captured at registration from the temporary id to the server id. */
    @Query("UPDATE CONSENT_RECORD SET beneficiaryId = :newId, benRegId = :newBenRegId WHERE beneficiaryId = :oldId")
    suspend fun updateConsentBeneficiaryId(oldId: Long, newId: Long, newBenRegId: Long)

    /**
     * Re-keys the beneficiary and its consent in one transaction. Done separately, a failure in
     * between would leave the consent on the temporary id; the beneficiary is not sent again, so
     * the consent would never get its benRegId and never be uploaded.
     */
    @Transaction
    suspend fun updateToFinalBenIdWithConsent(
        hhId: Long, oldId: Long, newId: Long, imageUri: String?, newBenRegId: Long
    ) {
        updateToFinalBenId(hhId = hhId, oldId = oldId, newId = newId, imageUri = imageUri, newBenRegId = newBenRegId)
        updateConsentBeneficiaryId(oldId = oldId, newId = newId, newBenRegId = newBenRegId)
    }

    @Query("SELECT * FROM BENEFICIARY WHERE isDraft = 0 AND processed = 'N' AND syncState =:unsynced ")
    suspend fun getAllUnprocessedBen(unsynced: SyncState = SyncState.UNSYNCED): List<BenRegCache>

    @Query("SELECT * FROM BENEFICIARY WHERE isDraft = 0 AND (processed = 'N' OR processed = 'U') AND syncState =:unsynced and beneficiaryId < 0")
    suspend fun getAllUnsyncedBen(unsynced: SyncState = SyncState.UNSYNCED): List<BenRegCache>

    @Query("SELECT COUNT(*) FROM BENEFICIARY WHERE isDraft = 0 AND (processed = 'N' OR processed = 'U') AND syncState =0")
    fun getUnProcessedRecordCount(): Flow<Int>


    @Query("SELECT COUNT(*) FROM BENEFICIARY WHERE isDraft = 0 AND (processed = 'N' OR processed = 'U') AND syncState =0")
    fun getAllUnProcessedRecordCount(): Flow<Int>

//    @Query("SELECT * FROM BENEFICIARY WHERE isDraft = 0 AND processed = 'U' AND syncState =:unsynced AND isConsent = 1")
    @Query("SELECT * FROM BENEFICIARY WHERE isDraft = 0 AND processed = 'U' AND syncState =:unsynced")
    suspend fun getAllBenForSyncWithServer(unsynced: SyncState = SyncState.UNSYNCED): List<BenRegCache>

    @Query("UPDATE BENEFICIARY SET processed = 'P' , syncState = 2 WHERE beneficiaryId in (:benId)")
    suspend fun benSyncedWithServer(vararg benId: Long)

    @Query("UPDATE BENEFICIARY SET processed = 'U' , syncState = 0 WHERE beneficiaryId in (:benId)")
    suspend fun benSyncWithServerFailed(vararg benId: Long)

    @Query("SELECT beneficiaryId FROM BENEFICIARY WHERE beneficiaryId IN (:list)")
    fun getAllBeneficiaryFromList(list: List<Long>): LiveData<List<Long>>

    @Query("SELECT beneficiaryId FROM BENEFICIARY WHERE beneficiaryId IN (:list)")
    suspend fun getExistingBenIds(list: List<Long>): List<Long>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min and :max and reproductiveStatusId = 1  and villageId=:selectedVillage" + BenListOrder.LIFO)
    fun getAllEligibleCoupleList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForEligibleCouple, max: Int = Konstants.maxAgeForEligibleCouple
    ): Flow<List<BenBasicCache>>


/*
    @Transaction
    @Query("""
SELECT b.*
FROM BEN_DUE_CACHE b
JOIN eligible_couple_reg r
    ON b.benId = r.benId
LEFT JOIN pregnancy_anc a
    ON b.benId = a.benId
LEFT JOIN eligible_couple_tracking ect
    ON b.benId = ect.benId
WHERE CAST((strftime('%s','now') - b.dob/1000)/60/60/24/365 AS INTEGER)
      BETWEEN :min AND :max
AND b.reproductiveStatusId = 1
AND b.isDeactivate = 0
AND b.villageId = :selectedVillage
AND (b.isDeath = 0 OR b.isDeath IS NULL OR b.isDeath = 'undefined')
AND IFNULL(r.lmpDate, 0) != 0
AND (
    ect.methodOfContraception IS NULL
    OR ect.methodOfContraception != 'FEMALE STERILIZATION'
)
GROUP BY b.benId
""")
    fun getAllEligibleTrackingList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForEligibleCouple,
        max: Int = Konstants.maxAgeForEligibleCouple
    ): Flow<List<BenWithEcTrackingCache>>*/

//    @Query("SELECT b.benId as ecBenId,b.*, r.noOfLiveChildren as numChildren , t.* FROM BEN_DUE_CACHE b join eligible_couple_reg r on b.benId=r.benId left outer join eligible_couple_tracking t on t.benId=b.benId WHERE CAST((strftime('%s','now') - b.dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min and :max and b.reproductiveStatusId = 1 and  b.villageId=:selectedVillage group by b.benId")
    @Transaction
//    @Query("SELECT b.* FROM BEN_DUE_CACHE b join eligible_couple_reg r on b.benId=r.benId  LEFT JOIN pregnancy_anc a ON b.benId = a.benId WHERE CAST((strftime('%s','now') - b.dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min and :max and b.reproductiveStatusId = 1 and  b.villageId=:selectedVillage and isDeath = 0 or isDeath is NULL group by b.benId")
    @Query("SELECT b.* FROM BEN_DUE_CACHE b JOIN eligible_couple_reg r ON b.benId = r.benId LEFT JOIN pregnancy_anc a ON b.benId = a.benId WHERE CAST((strftime('%s','now') - b.dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min AND :max AND b.reproductiveStatusId = 1 AND  b.isDeactivate = 0 AND b.villageId = :selectedVillage AND (b.isDeath = 0 OR b.isDeath IS NULL OR b.isDeath = 'undefined') AND IFNULL(r.lmpDate, 0) != 0 GROUP BY b.benId" + BenListOrder.LIFO_B)
    fun getAllEligibleTrackingList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForEligibleCouple, max: Int = Konstants.maxAgeForEligibleCouple
    ): Flow<List<BenWithEcTrackingCache>>

    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE WHERE CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min and :max and reproductiveStatusId = 1 and  villageId=:selectedVillage and isDeactivate = 0  and (isDeath = 0 or isDeath is NULL or isDeath = 'undefined') group by benId" + BenListOrder.LIFO)
    fun getAllEligibleRegistrationList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForEligibleCouple, max: Int = Konstants.maxAgeForEligibleCouple
    ): Flow<List<BenWithECRCache>>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE WHERE CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min and :max and reproductiveStatusId = 1 and villageId=:selectedVillage")
    fun getAllEligibleCoupleListCount(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForEligibleCouple, max: Int = Konstants.maxAgeForEligibleCouple
    ): Flow<Int>

    @Transaction
    @Query("SELECT ben.* FROM BEN_DUE_CACHE ben left outer join pregnancy_register  pr on pr.benId = ben.benId  WHERE reproductiveStatusId = 2 and isDeactivate =0 and isDeath = 0 and (pr.benId is null or pr.active = 1) and villageId=:selectedVillage and not exists (select 1 from PREGNANCY_REGISTER expired where expired.benId = ben.benId and expired.active = 1 and (strftime('%s','now') * 1000) > (expired.lmpDate + :pregnancyExpiryMillis))")
    fun getAllPregnancyWomenList(
        selectedVillage: Int,
        pregnancyExpiryMillis: Long
    ): Flow<List<BenWithPwrCache>>

    @Transaction
    @Query("SELECT ben.* FROM BEN_DUE_CACHE ben left outer join pregnancy_register  pr on pr.benId = ben.benId  WHERE reproductiveStatusId = 2 and isDeactivate =0  and (pr.benId is null or pr.active = 1) and villageId=:selectedVillage and ben.rchId is not null and ben.rchId != '' and not exists (select 1 from PREGNANCY_REGISTER expired where expired.benId = ben.benId and expired.active = 1 and (strftime('%s','now') * 1000) > (expired.lmpDate + :pregnancyExpiryMillis))")
    fun getAllPregnancyWomenWithRchList(
        selectedVillage: Int,
        pregnancyExpiryMillis: Long
    ): Flow<List<BenWithPwrCache>>

    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE WHERE reproductiveStatusId = 2 and isDeactivate=0 and isDeath =0 and villageId=:selectedVillage" + BenListOrder.LIFO)
    fun getAllPregnancyWomenForHRList(selectedVillage: Int): Flow<List<BenWithHRPACache>>

    @Transaction
    @Query("SELECT count(*) FROM BEN_DUE_CACHE WHERE reproductiveStatusId = 2 and isDeactivate=0 and isDeath =0 and villageId=:selectedVillage")
    fun getAllPregnancyWomenForHRListCount(selectedVillage: Int): Flow<Int>


    @Query("""
        SELECT COUNT(*) FROM BEN_DUE_CACHE ben
        WHERE reproductiveStatusId = 2 and isDeactivate = 0 and isDeath =0 and villageId = :selectedVillage
        and not exists (
            select 1 from PREGNANCY_REGISTER expired
            where expired.benId = ben.benId and expired.active = 1
            and (strftime('%s','now') * 1000) > (expired.lmpDate + :pregnancyExpiryMillis)
        )
    """)
    fun getAllPregnancyWomenListCount(
        selectedVillage: Int,
        pregnancyExpiryMillis: Long
    ): Flow<Int>

    @Query("""
        SELECT ben.* FROM BEN_DUE_CACHE ben
        inner join pregnancy_register pwr on pwr.benId = ben.benId
        left outer join pregnancy_anc anc on ben.benId = anc.benId
            and anc.pregnantWomanDelivered = 1 and anc.isActive = 1
        left outer join DELIVERY_OUTCOME delout on delout.benId = ben.benId
            and delout.isActive = 1 and delout.dateOfDelivery is not null
            and delout.dateOfDelivery >= pwr.lmpDate
        WHERE ben.isDeactivate = 0 and pwr.active = 1 and villageId = :selectedVillage
        and ((ben.reproductiveStatusId = 3 and anc.benId is not null) or delout.benId is not null)
        group by ben.benId order by max(anc.updatedDate) desc
    """)
    fun getAllDeliveredWomenList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("""
        SELECT count(distinct(ben.benId)) FROM BEN_DUE_CACHE ben
        inner join pregnancy_register pwr on pwr.benId = ben.benId
        left outer join pregnancy_anc anc on ben.benId = anc.benId
            and anc.pregnantWomanDelivered = 1 and anc.isActive = 1
        left outer join DELIVERY_OUTCOME delout on delout.benId = ben.benId
            and delout.isActive = 1 and delout.dateOfDelivery is not null
            and delout.dateOfDelivery >= pwr.lmpDate
        WHERE ben.isDeactivate = 0 and pwr.active = 1 and villageId = :selectedVillage
        and ((ben.reproductiveStatusId = 3 and anc.benId is not null) or delout.benId is not null)
    """)
    fun getAllDeliveredWomenListCount(selectedVillage: Int): Flow<Int>

    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE WHERE reproductiveStatusId = 1 and  isDeactivate=0 and isDeath =0  and gender = 'FEMALE' and villageId=:selectedVillage" + BenListOrder.LIFO)
    fun getAllNonPregnancyWomenList(selectedVillage: Int): Flow<List<BenWithHRNPACache>>

    @Query("SELECT COUNT(*) FROM BEN_DUE_CACHE WHERE reproductiveStatusId = 1 and gender = 'FEMALE' and isDeactivate=0 and isDeath=0 and villageId=:selectedVillage")
    fun getAllNonPregnancyWomenListCount(selectedVillage: Int): Flow<Int>

    @Transaction
    @Query("SELECT ben.* FROM BEN_DUE_CACHE ben inner join delivery_outcome do on do.benId = ben.benId where do.isActive = 1 and ben.isDeactivate=0 and villageId=:selectedVillage" + BenListOrder.LIFO_BEN)
    fun getListForInfantRegister(selectedVillage: Int): Flow<List<BenWithDoAndIrCache>>

    @Query(""" SELECT SUM(do.liveBirth)
    FROM delivery_outcome do
    INNER JOIN BEN_DUE_CACHE ben ON do.benId = ben.benId
    WHERE do.isActive = 1 AND do.liveBirth > 0 AND ben.isDeactivate=0 AND ben.villageId = :selectedVillage """)
    fun getInfantRegisterCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT * FROM BEN_BASIC_CACHE  WHERE pwHrp = 1 and villageId=:selectedVillage and  isDeactivate=0 and isDeath=0 " + BenListOrder.LIFO)
    fun getAllWomenListForPmsma(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE WHERE pwHrp = 1 and isDeactivate=0 and isDeath=0 and villageId=:selectedVillage")
    fun getAllWomenListForPmsmaCount(selectedVillage: Int): Flow<Int>

    @Transaction
    @Query("SELECT ben.*  from BEN_DUE_CACHE  ben inner join pregnancy_register pwr on pwr.benId = ben.benId where pwr.active = 1 and ben.reproductiveStatusId=2 and ben.isDeactivate=0 and isDeath =0 and (strftime('%s','now') * 1000) <= (pwr.lmpDate + :pregnancyExpiryMillis) and not exists (select 1 from DELIVERY_OUTCOME delout where delout.benId = ben.benId and delout.isActive = 1 and delout.dateOfDelivery is not null and delout.dateOfDelivery >= pwr.lmpDate) and ben.villageId=:selectedVillage group by ben.benId")
    fun getAllRegisteredPregnancyWomenList(
        selectedVillage: Int,
        pregnancyExpiryMillis: Long
    ): Flow<List<BenWithAncVisitCache>>

    @Query("""
    UPDATE BENEFICIARY
    SET gen_reproductiveStatusId = 1
    WHERE gen_reproductiveStatusId = 2
    AND beneficiaryId IN (
        SELECT benId
        FROM PREGNANCY_REGISTER
        WHERE active = 1
        AND (:currentTime >
            (lmpDate + :expiryMillis))
    )
""")
    suspend fun moveExpiredPregnantWomenToECT(
        currentTime: Long,
        expiryMillis: Long
    )
    @Transaction
    @Query("""
    SELECT ben.*  
    FROM BEN_DUE_CACHE ben
    INNER JOIN pregnancy_register pwr ON pwr.benId = ben.benId
    WHERE pwr.active = 1 
      AND ben.reproductiveStatusId = 2  
      AND  ben.isDeactivate=0 
      AND ben.villageId = :selectedVillage
        AND (ben.isDeath = 0 OR ben.isDeath IS NULL OR ben.isDeath = 'undefined')
      AND (ben.benId IN (SELECT benId FROM PMSMA WHERE highriskSymbols = 1)
           OR ben.benId IN (SELECT benId FROM PREGNANCY_ANC WHERE anyHighRisk = 1))
    GROUP BY ben.benId
""" + BenListOrder.LIFO_BEN)
    fun getAllHighRiskPregnancyWomenList(selectedVillage: Int): Flow<List<BenWithAncVisitCache>>



    @Transaction
    @Query("""
    SELECT * 
    FROM BEN_DUE_CACHE 
    WHERE reproductiveStatusId = 2 AND isDeactivate = 0
      AND villageId = :selectedVillage
""" + BenListOrder.LIFO)
    fun getAllRegisteredPmsmaWomenList(selectedVillage: Int): Flow<List<BenWithAncVisitCache>>


    @Transaction
    @Query("SELECT ben.*  from BEN_DUE_CACHE  ben inner join pregnancy_anc pwr on pwr.benId = ben.benId where pwr.isAborted = 1 and ben.isDeactivate = 0 and ben.villageId=:selectedVillage group by ben.benId" + BenListOrder.LIFO_BEN)
    fun getAllAbortionWomenList(selectedVillage: Int): Flow<List<BenWithAncVisitCache>>

    @Query("""
    SELECT * FROM BEN_BASIC_CACHE 
    WHERE 
        CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 15
        AND isDeath = 1
        and isDeactivate=0 
        AND (reasonOfDeath IS NULL OR reasonOfDeath != 'Maternal Death')
        AND isMdsr = 0
        AND villageId = :selectedVillage
""" + BenListOrder.LIFO)
    fun getAllGeneralDeathsList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("""
    SELECT * FROM BEN_BASIC_CACHE 
    WHERE 
        gender = 'FEMALE'
        AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 15 AND 49
        AND isDeath = 1
        AND  isDeactivate=0 
        AND (reasonOfDeath IS NULL OR reasonOfDeath != 'Maternal Death')
        AND isMdsr = 0
        AND villageId = :selectedVillage
     """ + BenListOrder.LIFO)
    fun getAllNonMaternalDeathsList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("""
    SELECT COUNT(*) FROM BEN_BASIC_CACHE 
    WHERE 
        CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 15
        AND isDeath = 1
        AND isDeactivate=0
        AND (reasonOfDeath IS NULL OR reasonOfDeath != 'Maternal Death')
        AND isMdsr = 0
        AND villageId = :selectedVillage

""")
    fun getAllGeneralDeathsCount(selectedVillage: Int): Flow<Int>

    @Query("""
    SELECT COUNT(*) FROM BEN_BASIC_CACHE 
    WHERE 
        gender = 'FEMALE'
        AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 15 AND 49
        AND isDeath = 1
        AND isDeactivate=0
        AND (reasonOfDeath IS NULL OR reasonOfDeath != 'Maternal Death')
        AND isMdsr = 0
        AND villageId = :selectedVillage
""")
    fun getAllNonMaternalDeathsCount(selectedVillage: Int): Flow<Int>
    @Query("""
        SELECT count(distinct(ben.benId)) FROM BEN_DUE_CACHE ben
        inner join pregnancy_register pwr on pwr.benId = ben.benId
        where pwr.active = 1 and ben.reproductiveStatusId=2
        and isDeactivate=0 and isDeath = 0 and  ben.villageId=:selectedVillage
        and (strftime('%s','now') * 1000) <= (pwr.lmpDate + :pregnancyExpiryMillis)
        and not exists (
            SELECT 1 FROM DELIVERY_OUTCOME delout
            WHERE delout.benId = ben.benId AND delout.isActive = 1
            AND delout.dateOfDelivery IS NOT NULL
            AND delout.dateOfDelivery >= pwr.lmpDate
        )
        AND ben.benId NOT IN (SELECT benId FROM PREGNANCY_ANC WHERE maternalDeath = 1)
    """)
    fun getAllRegisteredPregnancyWomenListCount(
        selectedVillage: Int,
        pregnancyExpiryMillis: Long
    ): Flow<Int>

    @Query("SELECT count(distinct(ben.benId)) FROM BEN_DUE_CACHE  ben inner join pregnancy_anc pwr on pwr.benId = ben.benId where pwr.isAborted = 1 and pwr.abortionDate is not null and ben.villageId=:selectedVillage and isDeactivate=0")
    fun getAllAbortionWomenListCount(selectedVillage: Int): Flow<Int>

    @Query("""
    SELECT COUNT(DISTINCT ben.benId)
    FROM BEN_DUE_CACHE ben
    INNER JOIN pregnancy_register pwr ON pwr.benId = ben.benId
    WHERE pwr.active = 1
      AND ben.reproductiveStatusId = 2
      AND ben.isDeactivate = 0
      AND ben.villageId = :selectedVillage
      AND (ben.isDeath = 0 OR ben.isDeath IS NULL OR ben.isDeath = 'undefined')
      AND (ben.benId IN (SELECT benId FROM PMSMA WHERE highriskSymbols = 1)
           OR ben.benId IN (SELECT benId FROM PREGNANCY_ANC WHERE anyHighRisk = 1))
      AND ben.benId NOT IN (SELECT benId FROM PREGNANCY_ANC WHERE maternalDeath = 1)
""")
    fun getHighRiskWomenCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT count(distinct(ben.benId)) FROM BEN_BASIC_CACHE  ben inner join pregnancy_anc pwr on pwr.benId = ben.benId where pwr.isActive = 1 and (pwr.ancDate + :nonFollowUpDuration) <= :currentTime and pwr.ancDate > (:currentTime - :year) and ben.reproductiveStatusId = 2 and ben.villageId = :selectedVillage")
    fun getAllRegisteredPregnancyWomenNonFollowUpListCount(
        selectedVillage: Int,
        nonFollowUpDuration: Long = Konstants.nonFollowUpDuration,
        year: Long = Konstants.minMillisBwtweenCbacFiling,
        currentTime: Long = System.currentTimeMillis()
    ): Flow<Int>

    @Query("SELECT * FROM BEN_BASIC_CACHE where  CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER)  >= :min and villageId=:selectedVillage" + BenListOrder.LIFO)
    fun getAllNCDList(
        selectedVillage: Int, min: Int = Konstants.minAgeForNcd
    ): Flow<List<BenBasicCache>>


    @Query("SELECT b.* FROM BEN_BASIC_CACHE b LEFT OUTER JOIN CBAC c ON b.benId=c.benId where CAST((strftime('%s','now') - b.dob/1000)/60/60/24/365 AS INTEGER)  >= :min and c.benId IS NULL and b.villageId=:selectedVillage" + BenListOrder.LIFO_B)
    fun getAllNCDEligibleList(
        selectedVillage: Int, min: Int = Konstants.minAgeForNcd
    ): Flow<List<BenBasicCache>>

    @Query("SELECT b.* FROM BEN_BASIC_CACHE b INNER JOIN CBAC c on b.benId==c.benId WHERE c.total_score >= 4 and b.villageId=:selectedVillage" + BenListOrder.LIFO_B)
    fun getAllNCDPriorityList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT b.* FROM BEN_BASIC_CACHE b INNER JOIN CBAC c on b.benId==c.benId WHERE c.total_score < 4 and b.villageId=:selectedVillage" + BenListOrder.LIFO_B)
    fun getAllNCDNonEligibleList(selectedVillage: Int): Flow<List<BenBasicCache>>

    // have to add those as well who we are adding to menopause entries manually from app
    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE reproductiveStatusId = 5 and  isDeactivate=0  and villageId=:selectedVillage" + BenListOrder.LIFO)
    fun getAllMenopauseStageList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE gender = :female and CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min and :max and villageId=:selectedVillage and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllReproductiveAgeList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForReproductiveAge,
        max: Int = Konstants.maxAgeForReproductiveAge,
        female: Gender = Gender.FEMALE
    ): Flow<List<BenBasicCache>>

    @Transaction
    //@Query("SELECT ben.* FROM BEN_DUE_CACHE ben left outer join delivery_outcome del on ben.benId = del.benId left outer join pnc_visit pnc on pnc.benId = ben.benId WHERE reproductiveStatusId = 3 and (pnc.isActive is null or pnc.isActive == 1) and CAST((strftime('%s','now') - del.dateOfDelivery/1000)/60/60/24 AS INTEGER) BETWEEN :minPncDate and :maxPncDate and  villageId=:selectedVillage group by ben.benId")
    //@Query("SELECT ben.* FROM BEN_DUE_CACHE ben LEFT OUTER JOIN delivery_outcome del ON ben.benId = del.benId LEFT OUTER JOIN pnc_visit pnc ON pnc.benId = ben.benId WHERE reproductiveStatusId = 3 AND (pnc.isActive IS NULL OR pnc.isActive == 1) AND ( del.dateOfDelivery IS NULL OR CAST((strftime('%s','now') - COALESCE(del.dateOfDelivery, 0)/1000)/60/60/24 AS INTEGER) BETWEEN :minPncDate AND :maxPncDate) AND (:selectedVillage IS NULL OR villageId = :selectedVillage) GROUP BY ben.benId")

    @Query("SELECT ben.* FROM BEN_DUE_CACHE ben LEFT OUTER JOIN delivery_outcome del ON ben.benId = del.benId LEFT OUTER JOIN pnc_visit pnc ON pnc.benId = ben.benId WHERE reproductiveStatusId = 3 AND (pnc.isActive IS NULL OR pnc.isActive = 1) AND (ben.isDeath IS NULL OR ben.isDeath = 0 OR ben.isDeath = 'undefined') AND ben.isDeactivate = 0 AND (:selectedVillage IS NULL OR villageId = :selectedVillage) GROUP BY ben.benId" + BenListOrder.LIFO_BEN)
    fun getAllPNCMotherList(
        selectedVillage: Int
    ): Flow<List<BenWithDoAndPncCache>>

    @Query("SELECT * FROM BEN_DUE_CACHE WHERE CAST(((strftime('%s','now') - dob/1000)/60/60/24) AS INTEGER) <= :max and villageId=:selectedVillage and isDeactivate=0" + BenListOrder.LIFO)
    fun getAllInfantList(
        selectedVillage: Int, max: Int = Konstants.maxAgeForInfant
    ): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE benId = :benId LIMIT 1")
    suspend fun getBenById(benId: Long): BenBasicCache?

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE CAST(((strftime('%s','now') - dob/1000)/60/60/24) AS INTEGER) <= :max and villageId=:selectedVillage and rchId is not null and rchId != ''" + BenListOrder.LIFO)
    fun getAllInfantWithRchList(
        selectedVillage: Int, max: Int = Konstants.maxAgeForInfant
    ): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_DUE_CACHE WHERE  CAST(((strftime('%s','now') - dob/1000)/60/60/24) AS INTEGER) BETWEEN :min and :max and villageId=:selectedVillage and isDeactivate =0" + BenListOrder.LIFO)
    fun getAllChildList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForChild,
        max: Int = Konstants.maxAgeForChild
    ): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE  CAST(((strftime('%s','now') - dob/1000)/60/60/24) AS INTEGER) BETWEEN :min and :max and villageId=:selectedVillage and rchId is not null and rchId != ''" + BenListOrder.LIFO)
    fun getAllChildWithRchList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForChild,
        max: Int = Konstants.maxAgeForChild
    ): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_DUE_CACHE WHERE  CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min and :max and villageId=:selectedVillage and isDeactivate = 0" + BenListOrder.LIFO)
    fun getAllAdolescentList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForAdolescent,
        max: Int = Konstants.maxAgeForAdolescentlist
    ): Flow<List<BenWithAdolescentCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE (isKid = 1 or reproductiveStatusId in (2, 3)) and villageId=:selectedVillage and  isDeactivate=0 " + BenListOrder.LIFO)
    fun getAllImmunizationDueList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE hrpStatus = 1 and villageId=:selectedVillage and  isDeactivate=0 and isDeath=0" + BenListOrder.LIFO)
    fun getAllHrpCasesList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE reproductiveStatusId = 4 and hhId = :hhId" + BenListOrder.LIFO)
    suspend fun getAllPNCMotherListFromHousehold(hhId: Long): List<BenBasicCache>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) <= :max and villageId=:selectedVillage AND isDeath = 1 and  isDeactivate=0 " + BenListOrder.LIFO)
    fun getAllCDRList(
        selectedVillage: Int, max: Int = Konstants.maxAgeForCdr
    ): Flow<List<BenBasicCache>>

    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE WHERE CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) <= :max and villageId=:selectedVillage AND isDeath = 1 and isDeactivate=0" )
    fun getAllCDRListCount(
        selectedVillage: Int, max: Int = Konstants.maxAgeForCdr
    ): Flow<Int>


    @Transaction
    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE reproductiveStatusId in (2, 3, 4) and isMdsr = 1 and villageId=:selectedVillage and isDeactivate=0 and isDeath = 1 " + BenListOrder.LIFO)
    fun getAllMDSRList(selectedVillage: Int): Flow<List<BenWithAncDoPncCache>>
    @Transaction
    @Query("SELECT COUNT(*) FROM BEN_BASIC_CACHE WHERE reproductiveStatusId in (2, 3, 4) and isMdsr = 1 and villageId=:selectedVillage and isDeactivate=0 and isdeath = 1")
    fun getAllMDSRCount(selectedVillage: Int): Flow<Int>
    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE  CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER)<=:max and villageId=:selectedVillage" + BenListOrder.LIFO)
    fun getAllChildrenImmunizationList(
        selectedVillage: Int, max: Int = Konstants.maxAgeForAdolescentlist
    ): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE reproductiveStatusId = 4 and villageId=:selectedVillage and  isDeactivate=0 " + BenListOrder.LIFO)
    fun getAllMotherImmunizationList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("select ben.* from BEN_DUE_CACHE ben inner join  pregnancy_register pwr on ben.benId = pwr.benId left  outer join pregnancy_anc pwa on ben.benId = pwa.benId where ben.villageId = :villageId and ben.isDeactivate=0  and isDeath =0 and (pwr.isHrp =1 or pwa.hrpConfirmed = 1)" + BenListOrder.LIFO_BEN)
    fun getHrpCases(villageId: Int): Flow<List<BenBasicCache>>

    @Query("select * from BEN_BASIC_CACHE b inner join tb_screening t on  b.benId = t.benId where villageId = :villageId and tbsnFilled = 1 and (t.bloodInSputum =1 or t.coughMoreThan2Weeks = 1 or feverMoreThan2Weeks = 1 or nightSweats = 1 or lossOfWeight = 1 or historyOfTb = 1)" + BenListOrder.LIFO_B)
    fun getScreeningList(villageId: Int): Flow<List<BenBasicCache>>

    @Transaction
    @Query("""
        SELECT b.* FROM BEN_DUE_CACHE b
        LEFT JOIN tb_screening t ON b.benId = t.benId
        LEFT JOIN TB_SUSPECTED ts ON b.benId = ts.benId
        WHERE b.villageId = :villageId AND b.isDeactivate = 0
          AND (
            (t.benId IS NOT NULL AND b.tbsnFilled = 1
             AND (t.bloodInSputum = 1 OR t.coughMoreThan2Weeks = 1 OR t.feverMoreThan2Weeks = 1
                  OR t.nightSweats = 1 OR t.lossOfWeight = 1 OR t.historyOfTb = 1)
             AND (ts.benId IS NULL
                  OR (ts.isTBConfirmed IS NULL AND ts.isRecommendedForTpt IS NULL)))
          )
        """ + BenListOrder.LIFO_B)
    fun getTbScreeningList(villageId: Int): Flow<List<BenWithTbSuspectedCache>>

    @Transaction
    @Query("select b.* from BEN_DUE_CACHE b inner join TB_SUSPECTED t on b.benID = t.benId and t.isConfirmed =1 where villageId = :villageId and isDeactivate=0" + BenListOrder.LIFO_B)
    fun getTbConfirmedList(villageId: Int): Flow<List<BenWithTbSuspectedCache>>


    @Transaction
    @Query("select b.*, t.slideTestName As slideTestName from BEN_DUE_CACHE b inner join malaria_screening t on  b.benId = t.benId where villageId = :villageId and  isDeactivate=0 and t.caseStatus = 'Confirmed' " + BenListOrder.LIFO_B)
    fun getMalariaConfirmedCasesList(villageId: Int): Flow<List<BenWithMalariaConfirmedCache>>

    @Transaction
    @Query("SELECT * FROM BEN_DUE_CACHE b where CAST((strftime('%s','now') - b.dob/1000)/60/60/24/365 AS INTEGER)  >= :min and b.reproductiveStatusId!=2 and b.isDeactivate=0 and b.isDeath = 0 and b.villageId=:selectedVillage group by b.benId" + BenListOrder.LIFO_B)
    fun getBenWithCbac(
        selectedVillage: Int, min: Int = Konstants.minAgeForNcd
    ): Flow<List<BenWithCbacCache>>



    @Transaction
    @Query("""
    SELECT  r.*, b.*
   FROM BEN_DUE_CACHE b
   INNER JOIN NCD_REFER r ON b.benId = r.benId
   WHERE b.villageId = :selectedVillage
     AND b.isDeactivate = 0
""" + BenListOrder.LIFO_B)
    fun getBenWithReferredCbac(
        selectedVillage: Int
    ): Flow<List<BenWithCbacAndReferalCache>>


    @Query("""
  SELECT COUNT(b.benId)
    FROM BEN_BASIC_CACHE b
    INNER JOIN NCD_REFER r ON b.benId = r.benId
      AND b.villageId = :selectedVillage
      AND b.isDeactivate=0
""")
     fun getReferredBenCount(
        selectedVillage: Int
    ): Flow<Int>

    @Query("""
  SELECT COUNT(b.benId)
    FROM BEN_DUE_CACHE b
    INNER JOIN NCD_REFER r ON b.benId = r.benId
      AND b.villageId = :selectedVillage
      AND r.type IN ('MATERNAL', 'GENERAL_CHECKUP')
       AND b.villageId = :selectedVillage
       AND isDeactivate=0
""")
    fun getReferredHWCBenCount(
        selectedVillage: Int,
    ): Flow<Int>

    @Query("""
    SELECT  r.*, b.*
    FROM BEN_DUE_CACHE b
    INNER JOIN NCD_REFER r ON b.benId = r.benId
      AND b.villageId = :selectedVillage
      AND b.isDeactivate=0
      AND r.type IN ('MATERNAL', 'GENERAL_CHECKUP')
""" + BenListOrder.LIFO_B)
    fun getReferredHWCBenList(
        selectedVillage: Int,
    ):  Flow<List<BenWithCbacAndReferalCache>>


    @Query("SELECT COUNT(*) FROM BEN_DUE_CACHE b where CAST((strftime('%s','now') - b.dob/1000)/60/60/24/365 AS INTEGER)  >= :min and b.reproductiveStatusId!=2 and isDeactivate=0 and b.isDeath = 0 and b.villageId=:selectedVillage")
    fun getBenWithCbacCount(
        selectedVillage: Int, min: Int = Konstants.minAgeForNcd
    ): Flow<Int>

    @Query("select min(beneficiaryId) from beneficiary")
    suspend fun getMinBenId(): Long?


    @Transaction
    @Query("select * from BEN_DUE_CACHE where villageId = :villageId and reproductiveStatusId = 2 and isDeactivate = 0 and isDeath =0 and gender = 'FEMALE' and benId in (select benId from HRP_PREGNANT_ASSESS where isHighRisk = 1)" + BenListOrder.LIFO)
    fun getAllHRPTrackingPregList(villageId: Int): Flow<List<BenWithHRPTrackingCache>>

    @Transaction
    @Query("select * from BEN_BASIC_CACHE where benId = :benId;")
    fun getHRPTrackingPregForBen(benId: Long): BenWithHRPTrackingCache

    @Query("select count(*) from BEN_DUE_CACHE where villageId = :villageId and reproductiveStatusId = 2 and isDeactivate=0 and isDeath =0 and gender = 'FEMALE' and benId in (select benId from HRP_PREGNANT_ASSESS where isHighRisk = 1);")
    fun getAllHRPTrackingPregListCount(villageId: Int): Flow<Int>

    @Query("select count(*) from BEN_DUE_CACHE where villageId = :villageId and reproductiveStatusId = 2 and isDeactivate=0 and isDeath =0 and gender = 'FEMALE' and benId in (select benId from PREGNANCY_ANC where isActive = 1 and hrpConfirmed = 1 and hrpConfirmedBy is not null and trim(hrpConfirmedBy) != '');")
    fun getAllHRPConfirmedPregListCount(villageId: Int): Flow<Int>

    @Transaction
    @Query("select * from BEN_DUE_CACHE where villageId = :villageId and reproductiveStatusId = 1 and  isDeactivate=0 and isDeath =0 and gender = 'FEMALE' and benId in (select benId from HRP_NON_PREGNANT_ASSESS where isHighRisk = 1)" + BenListOrder.LIFO)
    fun getAllHRPTrackingNonPregList(villageId: Int): Flow<List<BenWithHRNPTrackingCache>>

    @Query("select count(*) from BEN_DUE_CACHE where villageId = :villageId and reproductiveStatusId = 1 and isDeactivate=0  and isDeath =0 and gender = 'FEMALE' and benId in (select benId from HRP_NON_PREGNANT_ASSESS where isHighRisk = 1);")
    fun getAllHRPTrackingNonPregListCount(villageId: Int): Flow<Int>

    @Query(
        """
        SELECT count(*) FROM INFANT_REG inf
        JOIN ben_basic_cache ben ON ben.benId = inf.motherBenId
        JOIN delivery_outcome do ON do.benId = inf.motherBenId AND do.isActive = 1
        WHERE inf.isActive = 1
        AND ben.isDeactivate = 0
        AND inf.weight < :lowWeightLimit
        AND ben.villageId = :villageId
        AND do.dateOfDelivery IS NOT NULL
        AND (strftime('%s','now') * 1000) - do.dateOfDelivery <= :maxAgeMillis
        """
    )
    fun getLowWeightBabiesCount(
        villageId: Int,
        lowWeightLimit: Double = Konstants.babyLowWeight,
        maxAgeMillis: Long = Konstants.maxAgeForLowWeightInfantRegisterDays * 24 * 60 * 60 * 1000
    ): Flow<Int>

    @Transaction
    @Query(
        """
        SELECT DISTINCT ben.* FROM BEN_DUE_CACHE ben
        JOIN INFANT_REG inf ON ben.benId = inf.motherBenId
        JOIN delivery_outcome do ON do.benId = inf.motherBenId AND do.isActive = 1
        WHERE inf.isActive = 1
        AND ben.isDeactivate = 0
        AND inf.weight < :lowWeightLimit
        AND ben.villageId = :villageId
        AND do.dateOfDelivery IS NOT NULL
        AND (strftime('%s','now') * 1000) - do.dateOfDelivery <= :maxAgeMillis
        """ + BenListOrder.LIFO_BEN)
    fun getListForLowWeightInfantRegister(
        villageId: Int,
        lowWeightLimit: Double = Konstants.babyLowWeight,
        maxAgeMillis: Long = Konstants.maxAgeForLowWeightInfantRegisterDays * 24 * 60 * 60 * 1000
    ): Flow<List<BenWithDoAndIrCache>>

    // Pregnancy Death
    @Query("SELECT COUNT(*) FROM PREGNANCY_ANC WHERE benId = :benId AND deathDate IS NOT NULL AND isAborted = 0")
    suspend fun checkPregnancyDeath(benId: Long): Boolean


    // Abortion Death
    @Query("SELECT COUNT(*) FROM PREGNANCY_ANC WHERE benId = :benId AND deathDate IS NOT NULL AND isAborted = 1")
    suspend fun checkAbortionDeath(benId: Long): Boolean

    // Delivery Outcome
    @Query("SELECT COUNT(*) FROM DELIVERY_OUTCOME WHERE benId = :benId AND dateOfDeath IS NOT NULL")
    suspend fun checkDeliveryDeath(benId: Long): Boolean

    // PNC
    @Query("SELECT COUNT(*) FROM PNC_VISIT WHERE benId = :benId AND deathDate IS NOT NULL")
    suspend fun checkPncDeath(benId: Long): Boolean

    @Query("""
    SELECT EXISTS(
        SELECT 1 FROM PNC_VISIT
        WHERE benId = :benId
        AND deathDate IS NOT NULL
        AND causeOfDeath = :cause
    )
""")
    suspend fun isDeathByCause(benId: Long, cause: String): Boolean

    @Query("""
    SELECT EXISTS(
        SELECT 1 FROM PREGNANCY_ANC
        WHERE benId = :benId
        AND deathDate IS NOT NULL
        AND maternalDeathProbableCause = :cause
    )
""")
    suspend fun isDeathByCauseAnc(benId: Long,cause: String): Boolean

    @Query("UPDATE BENEFICIARY SET syncState = 0 WHERE syncState = 1")
    suspend fun resetSyncingToUnsynced()
}
