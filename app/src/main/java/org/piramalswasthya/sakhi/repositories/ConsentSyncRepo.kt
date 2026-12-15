package org.piramalswasthya.sakhi.repositories

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentEvidenceCache
import org.piramalswasthya.sakhi.model.ConsentGetAllBeneficiary
import org.piramalswasthya.sakhi.model.ConsentGetAllRequest
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.ConsentParty
import org.piramalswasthya.sakhi.model.ConsentPendingActionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentSyncBody
import org.piramalswasthya.sakhi.model.ConsentSyncDeclaration
import org.piramalswasthya.sakhi.model.ConsentSyncDecision
import org.piramalswasthya.sakhi.model.ConsentSyncGuardian
import org.piramalswasthya.sakhi.model.ConsentSyncNotify
import org.piramalswasthya.sakhi.model.ConsentSyncPreference
import org.piramalswasthya.sakhi.model.ConsentSyncProof
import org.piramalswasthya.sakhi.model.ConsentSyncResult
import org.piramalswasthya.sakhi.model.ConsentSyncRow
import org.piramalswasthya.sakhi.model.ConsentSyncWithdrawal
import org.piramalswasthya.sakhi.network.AmritApiService
import retrofit2.Response
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * DPDP consent sync (FLW-1263):
 * - [pushConsents]: uploads each consent's voice clip (API 6), then sends the consents (API 20).
 * - [pullConsentStatus]: downloads consent changes for the ASHA's beneficiaries (API 21).
 *
 * A consent is sent only after its beneficiary has a server id (benRegId). A consent whose clip
 * the server refused for good is held and never sent (the dashboard shows it as failed).
 *
 * Clips are stored encrypted ([EvidenceFileEncryptor]). For upload each one is decrypted into a
 * temporary file in the app's cache, checked against its stored sha256 and deleted right after.
 */
class ConsentSyncRepo @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val consentDao: ConsentDao,
    private val api: AmritApiService,
    private val pref: PreferenceDao,
    private val userRepo: UserRepo,
    private val evidenceFileEncryptor: EvidenceFileEncryptor,
) {

    enum class Outcome {
        /** Everything that could be sent was sent (held or rejected rows stay as they are). */
        DONE,

        /** A temporary problem (network, server, login); run again later. */
        RETRY,

        /** The server refused the whole call; running again would not help. */
        FAILED,
    }

    private val gson = Gson()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /* ---------------------------------------------------------------------------------------- */
    /* Upload                                                                                    */
    /* ---------------------------------------------------------------------------------------- */

    suspend fun pushConsents(): Outcome = withContext(Dispatchers.IO) {
        val user = pref.getLoggedInUser() ?: run {
            Timber.w("Consent push: no logged-in user")
            return@withContext Outcome.FAILED
        }
        clearStaleUploads()
        val linked = consentDao.fillMissingBenRegIds()
        if (linked > 0) Timber.d("Consent push: benRegId filled in for $linked consents")
        // Only the signed-in worker's consents: the calls below carry that worker's session.
        val records = consentDao.getRecordsToUpload(user.userId)
        Timber.d("Consent push: ${records.size} consents to send")
        if (records.isEmpty()) return@withContext Outcome.DONE

        var outcome = Outcome.DONE
        val rows = mutableListOf<ConsentSyncRow>()
        for (record in records) {
            when (val evidence = uploadEvidence(record)) {
                is EvidenceResult.Ready -> rows += buildRow(record, evidence.evidenceIds)
                EvidenceResult.Held -> Unit
                EvidenceResult.Retry -> outcome = Outcome.RETRY
                EvidenceResult.Unauthorized -> return@withContext Outcome.RETRY
            }
        }

        conflictedWithEvidence.clear()
        for (batch in rows.chunked(MAX_ROWS)) {
            outcome = worst(outcome, saveAll(batch))
            if (outcome == Outcome.RETRY && lastCallUnauthorized) return@withContext outcome
        }

        // Rows refused with STATE_CONFLICT that carry a clip: the server may have deleted the
        // clip. Upload it again under a new key and resend the row once, with the same localId.
        val resend = mutableListOf<ConsentSyncRow>()
        for (row in conflictedWithEvidence.toList()) {
            val evidence = consentDao.getEvidence(row.localId)
            evidence.forEach { consentDao.resetEvidenceUpload(it.evidenceLocalId, UUID.randomUUID().toString()) }
            val record = consentDao.getRecord(row.localId) ?: continue
            when (val result = uploadEvidence(record)) {
                is EvidenceResult.Ready -> resend += buildRow(record, result.evidenceIds)
                EvidenceResult.Held -> Unit
                EvidenceResult.Retry, EvidenceResult.Unauthorized -> {
                    // Not resent this run: keep the row unrejected so the next run tries again.
                    outcome = Outcome.RETRY
                }
            }
        }
        conflictedWithEvidence.clear()
        for (batch in resend.chunked(MAX_ROWS)) {
            outcome = worst(outcome, saveAll(batch, isConflictRetry = true))
        }
        outcome
    }

    /** Rows saveAll refused with STATE_CONFLICT that have evidence; retried once per run. */
    private val conflictedWithEvidence = mutableListOf<ConsentSyncRow>()

    private sealed class EvidenceResult {
        data class Ready(val evidenceIds: List<String>) : EvidenceResult()

        /** A clip failed for good: the consent is not sent. */
        object Held : EvidenceResult()

        /** A clip could not be uploaded now: the consent waits for the next run. */
        object Retry : EvidenceResult()

        /** Login is no longer valid even after a refresh: stop this run. */
        object Unauthorized : EvidenceResult()
    }

    /** Uploads the clips of [record] that the server does not have (or will soon delete). */
    private suspend fun uploadEvidence(record: ConsentRecordCache): EvidenceResult {
        val evidence = consentDao.getEvidence(record.consentLocalId)
        if (evidence.any { it.uploadFailed }) return EvidenceResult.Held

        val ids = mutableListOf<String>()
        for (item in evidence) {
            var current = item
            val uploadedAt = current.uploadedAt
            if (current.serverEvidenceId != null && uploadedAt != null &&
                System.currentTimeMillis() - uploadedAt > EVIDENCE_REUPLOAD_AFTER_MS
            ) {
                // The server deletes an upload no consent used within 24 hours: send it again.
                val newKey = UUID.randomUUID().toString()
                consentDao.resetEvidenceUpload(current.evidenceLocalId, newKey)
                current = current.copy(serverEvidenceId = null, uploadedAt = null, idempotencyKey = newKey)
            }
            val existing = current.serverEvidenceId
            if (existing != null) {
                ids += existing
                continue
            }
            when (val result = uploadOne(current)) {
                is UploadResult.Uploaded -> ids += result.evidenceId
                is UploadResult.Permanent -> {
                    Timber.e("Consent evidence ${current.evidenceLocalId} refused: ${result.code} ${result.message}")
                    consentDao.markEvidenceFailed(current.evidenceLocalId, result.code, result.message)
                    return EvidenceResult.Held
                }
                UploadResult.Temporary -> return EvidenceResult.Retry
                UploadResult.Unauthorized -> return EvidenceResult.Unauthorized
            }
        }
        return EvidenceResult.Ready(ids)
    }

    private sealed class UploadResult {
        data class Uploaded(val evidenceId: String) : UploadResult()
        data class Permanent(val code: String, val message: String?) : UploadResult()
        object Temporary : UploadResult()
        object Unauthorized : UploadResult()
    }

    /**
     * Decrypts the stored clip into a temporary file, checks it against the sha256 taken when it
     * was recorded and uploads the original audio. The temporary file is always deleted.
     */
    private suspend fun uploadOne(evidence: ConsentEvidenceCache): UploadResult {
        val stored = File(evidence.filePath)
        if (!stored.isFile || stored.length() == 0L) {
            return UploadResult.Permanent("FILE_MISSING", "The recording is no longer on the phone")
        }
        val plain = File(uploadDir(), "${evidence.evidenceLocalId}_${UUID.randomUUID()}.m4a")
        try {
            if (!decrypt(stored, plain)) {
                return UploadResult.Permanent("FILE_UNREADABLE", "The recording on the phone could not be read")
            }
            if (sha256(plain) != evidence.sha256) {
                return UploadResult.Permanent("FILE_CHANGED", "The recording on the phone has changed")
            }
            return send(evidence, plain)
        } finally {
            plain.delete()
        }
    }

    /**
     * Writes the decrypted clip to [target]. Returns false when the stored file cannot be decrypted
     * (unknown format, damaged file, key no longer on the phone): that will not get better. A failure
     * to write [target] (for example a full disk) is thrown as IOException, so the run is retried.
     */
    private fun decrypt(source: File, target: File): Boolean {
        val input = try {
            evidenceFileEncryptor.openDecrypted(source)
        } catch (e: Exception) {
            Timber.e(e, "Consent evidence: cannot open ${source.name}")
            return false
        }
        input.use { decrypted ->
            target.outputStream().use { out ->
                val buffer = ByteArray(8192)
                while (true) {
                    val read = try {
                        decrypted.read(buffer)
                    } catch (e: IOException) {
                        // Includes the GCM tag check at the end of the file.
                        Timber.e(e, "Consent evidence: cannot decrypt ${source.name}")
                        return false
                    }
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
            }
        }
        return true
    }

    private suspend fun send(evidence: ConsentEvidenceCache, file: File, isHashRetry: Boolean = false): UploadResult {
        val response = callWithAuth { auth ->
            api.uploadConsentEvidence(
                authorization = auth,
                idempotencyKey = evidence.idempotencyKey,
                file = MultipartBody.Part.createFormData(
                    "file", "${evidence.evidenceLocalId}.m4a", file.asRequestBody(evidence.mimeType.toMediaType())
                ),
                type = evidence.type.toRequestBody(TEXT),
                sha256 = evidence.sha256.toRequestBody(TEXT),
                durationSec = evidence.durationSec?.toString()?.toRequestBody(TEXT),
            )
        } ?: return UploadResult.Unauthorized

        val code = response.code()
        val envelope = response.envelope()
        if (response.isSuccessful) {
            val evidenceId = envelope?.data()?.takeIf { it.isJsonObject }
                ?.asJsonObject?.get("evidenceId")?.takeIf { it.isJsonPrimitive }?.asString
            if (evidenceId.isNullOrBlank()) {
                Timber.e("Consent evidence upload: HTTP $code without evidenceId")
                return UploadResult.Temporary
            }
            consentDao.markEvidenceUploaded(evidence.evidenceLocalId, evidenceId, System.currentTimeMillis())
            return UploadResult.Uploaded(evidenceId)
        }
        Timber.e("Consent evidence upload: HTTP $code ${envelope?.errorCode()} traceId=${envelope?.traceId()}")
        // The bytes did not match sha256 (the file was checked just before): try once more, then
        // the file is treated as damaged.
        if (code == 422 && !isHashRetry) return send(evidence, file, isHashRetry = true)
        // 408, 429 and 5xx are worth retrying with the same key; any other 4xx (400, 403, 409,
        // 413, 415, a second 422) means this file will never be accepted.
        return if (code in 400..499 && code != 408 && code != 429) {
            UploadResult.Permanent(envelope?.errorCode() ?: "HTTP_$code", envelope?.message())
        } else UploadResult.Temporary
    }

    private fun uploadDir(): File = File(appContext.cacheDir, UPLOAD_DIR).apply { mkdirs() }

    /** Removes decrypted copies left by a run that was stopped mid-upload. */
    private fun clearStaleUploads() {
        val cutoff = System.currentTimeMillis() - STALE_UPLOAD_AFTER_MS
        File(appContext.cacheDir, UPLOAD_DIR).listFiles()
            ?.filter { it.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }

    /** Set when the last call got 401 even after a token refresh. */
    private var lastCallUnauthorized = false

    /** Sends [rows] with saveAll and stores each row's result. A 413 splits the batch. */
    private suspend fun saveAll(rows: List<ConsentSyncRow>, isConflictRetry: Boolean = false): Outcome {
        lastCallUnauthorized = false
        val body = gson.toJson(rows).toRequestBody(jsonType)
        val response = callWithAuth { auth -> api.saveAllConsents(auth, body) }
            ?: return Outcome.RETRY.also { lastCallUnauthorized = true }
        val code = response.code()
        val envelope = response.envelope()

        if (code == 413 && rows.size > 1) {
            val half = rows.size / 2
            return worst(
                saveAll(rows.subList(0, half), isConflictRetry),
                saveAll(rows.subList(half, rows.size), isConflictRetry)
            )
        }
        if (!response.isSuccessful) {
            Timber.e("Consent saveAll: HTTP $code ${envelope?.errorCode()} traceId=${envelope?.traceId()}")
            return if (code >= 500 || code == 408 || code == 429) Outcome.RETRY else Outcome.FAILED
        }

        val data = envelope?.data()?.takeIf { it.isJsonArray }
        val results: List<ConsentSyncResult> = data?.let {
            gson.fromJson(it, object : TypeToken<List<ConsentSyncResult>>() {}.type)
        } ?: emptyList()
        val byLocalId = results.filter { it.localId != null }.associateBy { it.localId }

        var outcome = Outcome.DONE
        rows.forEachIndexed { index, row ->
            // Results come in the order sent; localId is preferred when present.
            val result = byLocalId[row.localId] ?: results.getOrNull(index)?.takeIf { it.localId == null }
            when (result?.status) {
                STATUS_SAVED, STATUS_DUPLICATE -> consentDao.markSaved(row.localId, result.consentId)
                STATUS_REJECTED -> {
                    val errorCode = result.errorCode ?: "REJECTED"
                    if (errorCode == ERROR_INTERNAL) {
                        // A server fault for this row: send it again later with the same localId.
                        outcome = Outcome.RETRY
                    } else if (errorCode == ERROR_STATE_CONFLICT && !isConflictRetry &&
                        row.consent?.evidenceIds?.isNotEmpty() == true
                    ) {
                        Timber.w("Consent ${row.localId}: STATE_CONFLICT, uploading the clip again")
                        conflictedWithEvidence += row
                    } else {
                        Timber.w("Consent ${row.localId} rejected: $errorCode ${result.message}")
                        consentDao.markRejected(row.localId, errorCode, result.message, result.purposeCode)
                    }
                }
                else -> {
                    Timber.e("Consent saveAll: no result for ${row.localId}")
                    outcome = Outcome.RETRY
                }
            }
        }
        return outcome
    }

    private suspend fun buildRow(record: ConsentRecordCache, evidenceIds: List<String>): ConsentSyncRow {
        when (record.eventType) {
            EVENT_PREFERENCE_CHANGE, EVENT_WITHDRAWAL -> return buildChangeRow(record)
        }
        val decisions = consentDao.getDecisions(record.consentLocalId)
            .map { ConsentSyncDecision(it.purposeCode, it.decision) }
        val anyGrant = decisions.any { it.decision == DECISION_GRANT }
        val witnessed = record.mode == ConsentMode.WITNESSED
        val guardian = record.consentingParty == ConsentParty.GUARDIAN
        val phone = if (record.notifyBySms) {
            record.beneficiaryId?.let { consentDao.getBeneficiaryMobile(it) }
                ?.toString()?.takeIf { PHONE_REGEX.matches(it) }
                .also { if (it == null) Timber.w("Consent ${record.consentLocalId}: no valid mobile for SMS") }
        } else null

        return ConsentSyncRow(
            localId = record.consentLocalId,
            type = ROW_CONSENT,
            consent = ConsentSyncBody(
                beneficiaryRegId = record.benRegId!!,
                eventType = record.eventType,
                consentingParty = record.consentingParty,
                noticeVersionId = record.noticeVersionId,
                languageCode = record.languageCode,
                textHash = record.textHash,
                mode = record.mode,
                deviceId = deviceId(),
                capturedAt = isoUtc(record.capturedAt),
                decisions = decisions,
                evidenceIds = evidenceIds,
                proof = ConsentSyncProof(
                    workerConfirmed = record.workerConfirmed.takeIf { !witnessed },
                    witnessName = record.witnessName.takeIf { witnessed },
                    witnessRelationship = record.witnessRelationship.takeIf { witnessed },
                ),
                guardian = if (guardian) ConsentSyncGuardian(
                    guardianType = record.guardianType.orEmpty(),
                    name = record.representativeName.orEmpty(),
                    relationship = record.representativeRelationship.orEmpty(),
                    phone = record.guardianPhone.orEmpty(),
                    verification = record.guardianVerification.orEmpty(),
                    witnessName = record.witnessName.orEmpty(),
                ) else null,
                declaration = ConsentSyncDeclaration(
                    text = record.declarationText,
                    languageCode = record.languageCode,
                    noticeVersionId = record.noticeVersionId,
                    wording = record.declarationWording,
                ).takeIf { anyGrant },
                notify = phone?.let { ConsentSyncNotify(phone = it) },
                // Optional; the backend asked us to leave them out for now.
                providerServiceMapId = null,
                facilityId = null,
                projectId = record.projectId.takeIf { it > 0 },
                configVersion = record.configVersion.takeIf { it > 0 },
            )
        )
    }

    /**
     * A preference change (purposes turned off) or a withdrawal recorded in the preference centre.
     * saveAll takes these as their own row types, not as a consent: a CONSENT row only accepts
     * eventType NEW, UPDATE or RENEWAL and a capture mode, so the server cannot read them.
     */
    private suspend fun buildChangeRow(record: ConsentRecordCache): ConsentSyncRow {
        val benRegId = record.benRegId!!
        val decisions = consentDao.getDecisions(record.consentLocalId)
        val downloaded = consentDao.getPurposeStatus(benRegId).associate { it.purposeCode to it.versionNo }
        return if (record.eventType == EVENT_WITHDRAWAL) {
            val codes = decisions.filter { it.decision == DECISION_WITHDRAWN }.map { it.purposeCode }.distinct()
            ConsentSyncRow(
                localId = record.consentLocalId,
                type = ROW_WITHDRAWAL,
                beneficiaryRegId = benRegId,
                capturedAt = isoUtc(record.capturedAt),
                withdrawal = ConsentSyncWithdrawal(
                    purposeCodes = codes,
                    versions = codes.mapNotNull { code -> downloaded[code]?.let { code to it } }.toMap(),
                    deviceId = deviceId(),
                ),
            )
        } else {
            val codes = decisions.filter { it.decision == DECISION_DENY }.map { it.purposeCode }.distinct()
            ConsentSyncRow(
                localId = record.consentLocalId,
                type = ROW_PREFERENCE,
                beneficiaryRegId = benRegId,
                capturedAt = isoUtc(record.capturedAt),
                preference = ConsentSyncPreference(
                    purposeCodes = codes,
                    decision = DECISION_DENY,
                    // Must name exactly these codes; the server applies its offline conflict rule
                    // rather than checking the numbers, so 0 stands in for one never downloaded.
                    versions = codes.associateWith { downloaded[it] ?: 0 },
                    deviceId = deviceId(),
                ),
            )
        }
    }

    /* ---------------------------------------------------------------------------------------- */
    /* Download                                                                                  */
    /* ---------------------------------------------------------------------------------------- */

    /**
     * Downloads consent changes since the last successful call and stores, per beneficiary, the
     * current purpose status, the server's events and the pending actions.
     */
    suspend fun pullConsentStatus(projectId: Int? = null): Outcome = withContext(Dispatchers.IO) {
        // The push-chain run and the standalone run can overlap: one getAll at a time, so an older
        // answer cannot overwrite a newer one or move the checkpoint back.
        pullMutex.withLock {
            val user = pref.getLoggedInUser() ?: run {
                Timber.w("Consent getAll: no logged-in user")
                return@withContext Outcome.FAILED
            }
            val fromDate = pref.getConsentPullToDate(user.userId) ?: FIRST_PULL_FROM_DATE
            val toDate = System.currentTimeMillis()
            Timber.d("Consent getAll: ashaId=${user.userId} fromDate=$fromDate toDate=$toDate projectId=$projectId")
            val body = gson.toJson(
                ConsentGetAllRequest(
                    ashaId = user.userId, fromDate = fromDate, toDate = toDate,
                    projectId = projectId?.takeIf { it > 0 }
                )
            ).toRequestBody(jsonType)

            val response = callWithAuth { auth -> api.getAllConsents(auth, body) }
                ?: return@withContext Outcome.RETRY
            val code = response.code()
            val envelope = response.envelope()
            if (!response.isSuccessful) {
                Timber.e("Consent getAll: HTTP $code ${envelope?.errorCode()} traceId=${envelope?.traceId()}")
                return@withContext if (code >= 500 || code == 408 || code == 429) Outcome.RETRY else Outcome.FAILED
            }
            // Never apply a snapshot older than one already applied (e.g. the clock was set back).
            val applied = pref.getConsentPullToDate(user.userId)
            if (applied != null && toDate <= applied) {
                Timber.w("Consent getAll: toDate=$toDate is not after applied $applied, answer skipped")
                return@withContext Outcome.DONE
            }
            // An unreadable answer is not "no changes": keep the checkpoint and try again later.
            val data = envelope?.data()?.takeIf { it.isJsonArray } ?: run {
                Timber.e("Consent getAll: HTTP $code without a data array, will retry")
                return@withContext Outcome.RETRY
            }
            val beneficiaries: List<ConsentGetAllBeneficiary> =
                gson.fromJson(data, object : TypeToken<List<ConsentGetAllBeneficiary>>() {}.type)

            for (ben in beneficiaries) {
                val benRegId = ben.beneficiaryRegId?.takeIf { it > 0 } ?: continue
                val status = ben.current.orEmpty().mapNotNull { p ->
                    ConsentPurposeStatusCache(
                        benRegId = benRegId,
                        purposeCode = p.purposeCode ?: return@mapNotNull null,
                        name = p.name,
                        isMandatory = p.isMandatory ?: false,
                        isWithdrawable = p.isWithdrawable ?: false,
                        status = p.status ?: return@mapNotNull null,
                        validUntil = p.validUntil,
                        versionNo = p.versionNo ?: 0,
                    )
                }
                val events = ben.events.orEmpty().mapNotNull { e ->
                    ConsentEventCache(
                        consentId = e.consentId ?: return@mapNotNull null,
                        benRegId = benRegId,
                        eventType = e.eventType ?: return@mapNotNull null,
                        consentingParty = e.consentingParty,
                        noticeVersionId = e.noticeVersionId,
                        languageCode = e.languageCode,
                        mode = e.mode,
                        capturedBy = e.capturedBy,
                        capturedAt = e.capturedAt,
                        serviceLine = e.serviceLine,
                        purposesJson = (e.purposes ?: com.google.gson.JsonArray()).toString(),
                        withdrawalReason = e.withdrawalReason,
                    )
                }
                val actions = ben.pendingActions.orEmpty().mapNotNull { a ->
                    ConsentPendingActionCache(
                        benRegId = benRegId,
                        reason = a.reason ?: return@mapNotNull null,
                        purposeCodesJson = gson.toJson(a.purposeCodes.orEmpty()),
                        dueSince = a.dueSince,
                    )
                }
                consentDao.applyServerStatus(benRegId, status, events, actions)
            }
            pref.setConsentPullToDate(user.userId, toDate)
            Timber.d("Consent getAll: ${beneficiaries.size} beneficiaries updated")
            Outcome.DONE
        }
    }

    /* ---------------------------------------------------------------------------------------- */
    /* Helpers                                                                                   */
    /* ---------------------------------------------------------------------------------------- */

    /**
     * Runs [call] with the AMRIT session key; on 401 refreshes the login once and tries again.
     * Returns null when the call is still unauthorized.
     */
    private suspend fun callWithAuth(
        call: suspend (authorization: String) -> Response<ResponseBody>
    ): Response<ResponseBody>? {
        val first = call(pref.getAmritToken().orEmpty())
        if (first.code() != 401) return first
        first.errorBody()?.close()
        val user = pref.getLoggedInUser() ?: return null
        val refreshed = try {
            userRepo.refreshTokenTmc(user.userName, user.password)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Consent sync: token refresh failed")
            false
        }
        if (!refreshed) return null
        val second = call(pref.getAmritToken().orEmpty())
        if (second.code() == 401) {
            second.errorBody()?.close()
            Timber.e("Consent sync: still unauthorized after token refresh")
            return null
        }
        return second
    }

    /** The common response body: { success, statusCode, message, data, error, traceId }. */
    private class Envelope(private val json: JsonElement?) {
        private val obj = json?.takeIf { it.isJsonObject }?.asJsonObject
        fun data(): JsonElement? = obj?.get("data")?.takeIf { !it.isJsonNull }
        fun message(): String? = obj?.get("message")?.takeIf { it.isJsonPrimitive }?.asString
        fun traceId(): String? = obj?.get("traceId")?.takeIf { it.isJsonPrimitive }?.asString
        fun errorCode(): String? = obj?.get("error")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("code")?.takeIf { it.isJsonPrimitive }?.asString
    }

    private fun Response<ResponseBody>.envelope(): Envelope? {
        val text = try {
            (if (isSuccessful) body() else errorBody())?.use { it.string() }
        } catch (e: Exception) {
            null
        } ?: return null
        return try {
            Envelope(JsonParser.parseString(text))
        } catch (e: Exception) {
            Timber.e("Consent sync: unreadable response (HTTP ${code()})")
            null
        }
    }

    private fun worst(a: Outcome, b: Outcome): Outcome = when {
        a == Outcome.RETRY || b == Outcome.RETRY -> Outcome.RETRY
        a == Outcome.FAILED || b == Outcome.FAILED -> Outcome.FAILED
        else -> Outcome.DONE
    }

    @SuppressLint("HardwareIds")
    private fun deviceId(): String {
        val id = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        return id?.takeIf { DEVICE_ID_REGEX.matches(it) } ?: "flw-unknown"
    }

    private fun isoUtc(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(millis))

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** Shared by all instances: the repo is not a singleton. */
        private val pullMutex = Mutex()
        private const val MAX_ROWS = 100
        private const val ROW_CONSENT = "CONSENT"
        private const val ROW_PREFERENCE = "PREFERENCE"
        private const val ROW_WITHDRAWAL = "WITHDRAWAL"
        /** eventType of the local records the preference centre saves. */
        private const val EVENT_PREFERENCE_CHANGE = "PREFERENCE_CHANGE"
        private const val EVENT_WITHDRAWAL = "WITHDRAWAL"
        private const val DECISION_GRANT = "GRANT"
        private const val DECISION_DENY = "DENY"
        private const val DECISION_WITHDRAWN = "WITHDRAWN"
        private const val STATUS_SAVED = "SAVED"
        private const val STATUS_DUPLICATE = "DUPLICATE"
        private const val STATUS_REJECTED = "REJECTED"
        private const val ERROR_INTERNAL = "INTERNAL_ERROR"
        private const val ERROR_STATE_CONFLICT = "STATE_CONFLICT"
        private val TEXT = "text/plain".toMediaType()
        private val PHONE_REGEX = Regex("^\\d{10}$")
        private val DEVICE_ID_REGEX = Regex("^[A-Za-z0-9_.:-]{1,100}$")

        /** Re-upload a clip an hour before the server's 24-hour expiry of unused uploads. */
        private val EVIDENCE_REUPLOAD_AFTER_MS = TimeUnit.HOURS.toMillis(23)

        /** Decrypted copies of clips, kept only while they are uploaded. */
        private const val UPLOAD_DIR = "consent_upload"

        /** A decrypted copy older than this was left by a stopped run (another run may be uploading). */
        private val STALE_UPLOAD_AFTER_MS = TimeUnit.HOURS.toMillis(1)

        /** First getAll on a device: a date before the first consent could be recorded (2026-01-01 UTC). */
        private const val FIRST_PULL_FROM_DATE = 1767225600000L
    }
}
