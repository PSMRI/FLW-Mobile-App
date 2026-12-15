package org.piramalswasthya.sakhi.database.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentEvidenceCache
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentPendingActionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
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

    /**
     * Beneficiaries with a consent: captured on this phone, or known to the server (getAll). After a
     * reinstall the phone has no captured consents, only what getAll downloaded by benRegId.
     */
    @Query(
        "SELECT beneficiaryId FROM CONSENT_RECORD WHERE beneficiaryId IS NOT NULL " +
                "UNION SELECT b.beneficiaryId FROM BENEFICIARY b WHERE b.benRegId > 0 AND (" +
                "b.benRegId IN (SELECT benRegId FROM CONSENT_PURPOSE_STATUS) " +
                "OR b.benRegId IN (SELECT benRegId FROM CONSENT_EVENT))"
    )
    fun observeBeneficiaryIdsWithConsent(): Flow<List<Long>>

    /** getAll's current status per purpose for a beneficiary, found through its benRegId. */
    @Query(
        "SELECT CONSENT_PURPOSE_STATUS.* FROM CONSENT_PURPOSE_STATUS " +
                "INNER JOIN BENEFICIARY ON BENEFICIARY.benRegId = CONSENT_PURPOSE_STATUS.benRegId " +
                "WHERE BENEFICIARY.beneficiaryId = :beneficiaryId AND BENEFICIARY.benRegId > 0"
    )
    fun observePurposeStatusForBeneficiary(beneficiaryId: Long): Flow<List<ConsentPurposeStatusCache>>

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

    /* ---------- Upload (evidence API, then saveAll) ---------- */

    /**
     * Gives a benRegId to consents of beneficiaries that already have one. Consent taken for an
     * existing beneficiary (All Beneficiary, module screens) is saved without it, and only a new
     * beneficiary's registration sync fills it in. Returns the number of consents updated.
     */
    @Query(
        "UPDATE CONSENT_RECORD SET benRegId = (SELECT b.benRegId FROM BENEFICIARY b " +
                "WHERE b.beneficiaryId = CONSENT_RECORD.beneficiaryId) " +
                "WHERE (benRegId IS NULL OR benRegId <= 0) AND beneficiaryId IS NOT NULL " +
                "AND EXISTS (SELECT 1 FROM BENEFICIARY b " +
                "WHERE b.beneficiaryId = CONSENT_RECORD.beneficiaryId AND b.benRegId > 0)"
    )
    suspend fun fillMissingBenRegIds(): Int

    /**
     * Consents ready to send that [capturedBy] (the signed-in worker) recorded: beneficiary synced,
     * not yet saved, not rejected, no clip refused for good (only permanent failures set
     * uploadFailed; a clip that failed for now stays eligible). Oldest first. Some logouts keep the
     * database, so another worker's consents may be on the phone; they stay queued until that
     * worker signs in again.
     */
    @Query(
        "SELECT * FROM CONSENT_RECORD WHERE capturedBy = :capturedBy AND benRegId IS NOT NULL " +
                "AND benRegId > 0 AND syncState != :synced AND syncErrorCode IS NULL " +
                "AND NOT EXISTS (SELECT 1 FROM CONSENT_EVIDENCE " +
                "WHERE CONSENT_EVIDENCE.consentLocalId = CONSENT_RECORD.consentLocalId " +
                "AND CONSENT_EVIDENCE.uploadFailed = 1) " +
                "ORDER BY capturedAt"
    )
    suspend fun getRecordsToUpload(capturedBy: Int, synced: SyncState = SyncState.SYNCED): List<ConsentRecordCache>

    @Query("SELECT * FROM CONSENT_PURPOSE_DECISION WHERE consentLocalId = :consentLocalId")
    suspend fun getDecisions(consentLocalId: String): List<ConsentPurposeDecisionCache>

    @Query("SELECT * FROM CONSENT_EVIDENCE WHERE consentLocalId = :consentLocalId")
    suspend fun getEvidence(consentLocalId: String): List<ConsentEvidenceCache>

    @Query(
        "UPDATE CONSENT_EVIDENCE SET serverEvidenceId = :serverEvidenceId, uploadedAt = :uploadedAt, " +
                "uploadFailed = 0, uploadErrorCode = NULL, uploadErrorMessage = NULL " +
                "WHERE evidenceLocalId = :evidenceLocalId"
    )
    suspend fun markEvidenceUploaded(evidenceLocalId: String, serverEvidenceId: String, uploadedAt: Long)

    @Query(
        "UPDATE CONSENT_EVIDENCE SET uploadFailed = 1, uploadErrorCode = :code, uploadErrorMessage = :message " +
                "WHERE evidenceLocalId = :evidenceLocalId"
    )
    suspend fun markEvidenceFailed(evidenceLocalId: String, code: String?, message: String?)

    /** Forgets an upload the server has (or will have) deleted, so the file is uploaded again. */
    @Query(
        "UPDATE CONSENT_EVIDENCE SET serverEvidenceId = NULL, uploadedAt = NULL, idempotencyKey = :newIdempotencyKey " +
                "WHERE evidenceLocalId = :evidenceLocalId"
    )
    suspend fun resetEvidenceUpload(evidenceLocalId: String, newIdempotencyKey: String)

    @Query(
        "UPDATE CONSENT_RECORD SET syncState = :synced, serverConsentId = :serverConsentId, " +
                "syncErrorCode = NULL, syncErrorMessage = NULL, syncErrorPurposeCode = NULL " +
                "WHERE consentLocalId = :consentLocalId"
    )
    suspend fun markRecordSynced(consentLocalId: String, serverConsentId: String?, synced: SyncState = SyncState.SYNCED)

    @Query("UPDATE CONSENT_EVIDENCE SET syncState = :synced WHERE consentLocalId = :consentLocalId")
    suspend fun markEvidenceSynced(consentLocalId: String, synced: SyncState = SyncState.SYNCED)

    @Transaction
    suspend fun markSaved(consentLocalId: String, serverConsentId: String?) {
        markRecordSynced(consentLocalId, serverConsentId)
        markEvidenceSynced(consentLocalId)
    }

    @Query(
        "UPDATE CONSENT_RECORD SET syncErrorCode = :code, syncErrorMessage = :message, " +
                "syncErrorPurposeCode = :purposeCode WHERE consentLocalId = :consentLocalId"
    )
    suspend fun markRejected(consentLocalId: String, code: String, message: String?, purposeCode: String?)

    /** The beneficiary's mobile number, for the Consent ID SMS. */
    @Query("SELECT contactNumber FROM BENEFICIARY WHERE beneficiaryId = :beneficiaryId LIMIT 1")
    suspend fun getBeneficiaryMobile(beneficiaryId: Long): Long?

    /* ---------- Download (getAll) ---------- */

    /** Project of the cached consent configuration, if any. */
    @Query("SELECT projectId FROM CONSENT_CONFIG WHERE context = :context LIMIT 1")
    suspend fun getConfigProjectId(context: String): Int?

    /** Current status per purpose downloaded by getAll, for the versions sent with a change. */
    @Query("SELECT * FROM CONSENT_PURPOSE_STATUS WHERE benRegId = :benRegId")
    suspend fun getPurposeStatus(benRegId: Long): List<ConsentPurposeStatusCache>

    /** Consent events getAll downloaded for a beneficiary, found through its benRegId. */
    @Query(
        "SELECT e.* FROM CONSENT_EVENT e INNER JOIN BENEFICIARY b ON b.benRegId = e.benRegId " +
                "WHERE b.beneficiaryId = :beneficiaryId AND b.benRegId > 0"
    )
    fun observeServerEvents(beneficiaryId: Long): Flow<List<ConsentEventCache>>

    @Query(
        "SELECT s.* FROM CONSENT_PURPOSE_STATUS s INNER JOIN BENEFICIARY b ON b.benRegId = s.benRegId " +
                "WHERE b.beneficiaryId = :beneficiaryId AND b.benRegId > 0"
    )
    suspend fun getServerStatus(beneficiaryId: Long): List<ConsentPurposeStatusCache>

    @Query(
        "SELECT e.* FROM CONSENT_EVENT e INNER JOIN BENEFICIARY b ON b.benRegId = e.benRegId " +
                "WHERE b.beneficiaryId = :beneficiaryId AND b.benRegId > 0"
    )
    suspend fun getServerEvents(beneficiaryId: Long): List<ConsentEventCache>

    /** The beneficiary's server registration id; null or 0 until it is synced. */
    @Query("SELECT benRegId FROM BENEFICIARY WHERE beneficiaryId = :beneficiaryId LIMIT 1")
    suspend fun getBenRegId(beneficiaryId: Long): Long?

    @Query("DELETE FROM CONSENT_PURPOSE_STATUS WHERE benRegId = :benRegId")
    suspend fun deletePurposeStatus(benRegId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPurposeStatus(status: List<ConsentPurposeStatusCache>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvents(events: List<ConsentEventCache>)

    @Query("DELETE FROM CONSENT_PENDING_ACTION WHERE benRegId = :benRegId")
    suspend fun deletePendingActions(benRegId: Long)

    @Insert
    suspend fun insertPendingActions(actions: List<ConsentPendingActionCache>)

    /**
     * Stores getAll's answer for one beneficiary: the current status and pending actions replace
     * what is stored; events are added (an event already stored is refreshed).
     */
    @Transaction
    suspend fun applyServerStatus(
        benRegId: Long,
        status: List<ConsentPurposeStatusCache>,
        events: List<ConsentEventCache>,
        pendingActions: List<ConsentPendingActionCache>,
    ) {
        deletePurposeStatus(benRegId)
        if (status.isNotEmpty()) upsertPurposeStatus(status)
        if (events.isNotEmpty()) upsertEvents(events)
        deletePendingActions(benRegId)
        if (pendingActions.isNotEmpty()) insertPendingActions(pendingActions)
    }
}
