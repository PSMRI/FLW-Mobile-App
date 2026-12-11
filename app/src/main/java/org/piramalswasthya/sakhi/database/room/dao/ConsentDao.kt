package org.piramalswasthya.sakhi.database.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentEvidenceCache
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentRecordWithDecisions

@Dao
interface ConsentDao {

    /* ---------- Downloaded configuration and notices ---------- */

    @Query("SELECT * FROM CONSENT_CONFIG WHERE context = :context LIMIT 1")
    fun observeConfig(context: String): Flow<ConsentConfigCache?>

    @Query("SELECT * FROM CONSENT_NOTICE WHERE context = :context ORDER BY languageName")
    fun observeNotices(context: String): Flow<List<ConsentNoticeCache>>

    @Query("SELECT * FROM CONSENT_NOTICE WHERE context = :context ORDER BY languageName")
    suspend fun getNotices(context: String): List<ConsentNoticeCache>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: ConsentConfigCache)

    @Query("DELETE FROM CONSENT_CONFIG WHERE context = :context")
    suspend fun deleteConfig(context: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotices(notices: List<ConsentNoticeCache>)

    @Query("DELETE FROM CONSENT_NOTICE WHERE context = :context")
    suspend fun deleteNotices(context: String)

    /** Replaces everything cached for a context in one transaction. */
    @Transaction
    suspend fun replaceContext(
        context: String,
        config: ConsentConfigCache?,
        notices: List<ConsentNoticeCache>
    ) {
        deleteConfig(context)
        deleteNotices(context)
        config?.let { upsertConfig(it) }
        if (notices.isNotEmpty()) upsertNotices(notices)
    }

    /* ---------- Captured consents ---------- */

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRecord(record: ConsentRecordCache)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDecisions(decisions: List<ConsentPurposeDecisionCache>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEvidence(evidence: ConsentEvidenceCache)

    /** Saves a consent event with its decisions and evidence in one transaction. */
    @Transaction
    suspend fun saveConsent(
        record: ConsentRecordCache,
        decisions: List<ConsentPurposeDecisionCache>,
        evidence: ConsentEvidenceCache?
    ) {
        insertRecord(record)
        insertDecisions(decisions)
        evidence?.let { insertEvidence(it) }
    }

    @Query("SELECT * FROM CONSENT_RECORD WHERE consentLocalId = :consentLocalId LIMIT 1")
    suspend fun getRecord(consentLocalId: String): ConsentRecordCache?

    @Query("SELECT DISTINCT beneficiaryId FROM CONSENT_RECORD WHERE beneficiaryId IS NOT NULL")
    fun observeBeneficiaryIdsWithConsent(): Flow<List<Long>>

    @Transaction
    @Query("SELECT * FROM CONSENT_RECORD WHERE beneficiaryId = :beneficiaryId ORDER BY capturedAt DESC")
    fun observeConsentHistory(beneficiaryId: Long): Flow<List<ConsentRecordWithDecisions>>

    @Transaction
    @Query("SELECT * FROM CONSENT_RECORD WHERE beneficiaryId = :beneficiaryId ORDER BY capturedAt DESC")
    suspend fun getConsentHistory(beneficiaryId: Long): List<ConsentRecordWithDecisions>

    @Query("UPDATE CONSENT_RECORD SET beneficiaryId = :beneficiaryId WHERE consentLocalId = :consentLocalId")
    suspend fun linkToBeneficiary(consentLocalId: String, beneficiaryId: Long)

    /** Called when a beneficiary's temporary id is swapped for the server id after sync. */
    @Query("UPDATE CONSENT_RECORD SET beneficiaryId = :newBenId, benRegId = :benRegId WHERE beneficiaryId = :oldBenId")
    suspend fun updateBeneficiaryId(oldBenId: Long, newBenId: Long, benRegId: Long)
}
