package org.piramalswasthya.sakhi.repositories

import android.content.Context
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentConfigDto
import org.piramalswasthya.sakhi.model.ConsentConfigRequest
import org.piramalswasthya.sakhi.model.ConsentConfigResponseData
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.model.ConsentAccessReason
import org.piramalswasthya.sakhi.model.ConsentAccessResult
import org.piramalswasthya.sakhi.model.ConsentDeclarationWording
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentEvidenceCache
import org.piramalswasthya.sakhi.model.ConsentEvidenceType
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentNoticeDto
import org.piramalswasthya.sakhi.model.ConsentNoticeLanguageDto
import org.piramalswasthya.sakhi.model.ConsentNoticePurposeDto
import org.piramalswasthya.sakhi.model.ConsentParty
import org.piramalswasthya.sakhi.model.ConsentPurpose
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentRecordWithDecisions
import org.piramalswasthya.sakhi.network.AmritApiService
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject

/**
 * DPDP consent: downloads the consent notices (config, languages, one notice per language) into
 * the local cache, and saves consents captured on the device.
 */
class ConsentRepo @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val consentDao: ConsentDao,
    private val api: AmritApiService,
    private val pref: PreferenceDao,
    private val database: InAppDb,
    private val evidenceFileEncryptor: EvidenceFileEncryptor,
) {

    sealed class DownloadResult {
        /** Config and notices were downloaded and cached. */
        object Success : DownloadResult()

        /** Network or server failure; the existing cache is kept. */
        data class Failed(val reason: String) : DownloadResult()
    }

    private val gson = Gson()

    fun observeBeneficiaryIdsWithConsent(): Flow<List<Long>> = consentDao.observeBeneficiaryIdsWithConsent()

    /** Consent events downloaded by getAll. */
    fun observeServerEvents(beneficiaryId: Long): Flow<List<ConsentEventCache>> =
        consentDao.observeServerEvents(beneficiaryId)

    fun observeConsentHistory(beneficiaryId: Long): Flow<List<ConsentRecordWithDecisions>> =
        consentDao.observeConsentHistory(beneficiaryId)

    /** Status per purpose downloaded by getAll (what the server knows, by anyone). */
    fun observeServerPurposeStatus(beneficiaryId: Long): Flow<List<ConsentPurposeStatusCache>> =
        consentDao.observePurposeStatusForBeneficiary(beneficiaryId)

    /** Checks the locally saved Treatment decision used by beneficiary-care modules. */
    suspend fun checkTreatmentConsent(beneficiaryId: Long): ConsentAccessResult = withContext(Dispatchers.IO) {
        val history = consentDao.getConsentHistory(beneficiaryId)
            .filter { it.record.context == ConsentContext.REGISTRATION }
            .sortedByDescending { it.record.capturedAt }
        if (history.isEmpty()) return@withContext serverTreatmentConsent(beneficiaryId)

        // Registration is the primary capture point. If the active notice no longer exposes a
        // resolvable Treatment purpose code, reuse this beneficiary's accepted local capture
        // instead of prompting again from every module.
        val hasAcceptedRegistrationConsent = history.any { event ->
            event.record.eventType == "NEW" && event.record.workerConfirmed &&
                event.decisions.any {
                    it.decision.equals("GRANT", ignoreCase = true) ||
                        it.decision.equals("GRANTED", ignoreCase = true)
                }
        }

        val notices = consentDao.getNotices(ConsentContext.REGISTRATION)
        val treatmentCodes = notices.flatMap(::noticePurposes)
            .filter { purpose ->
                purpose.name?.trim()?.contains("treatment", ignoreCase = true) == true ||
                    purpose.purposeCode?.contains("TREAT", ignoreCase = true) == true
            }
            .mapNotNull { it.purposeCode }
            .toSet()
        val purposeCode = treatmentCodes.firstOrNull()
            ?: history.asSequence().flatMap { it.decisions.asSequence() }
                .firstOrNull { it.purposeCode.equals("TREATMENT", ignoreCase = true) }
                ?.purposeCode
            ?: return@withContext noLocalTreatmentDecision(beneficiaryId, hasAcceptedRegistrationConsent)

        val latest = history.firstNotNullOfOrNull { event ->
            event.decisions.firstOrNull { it.purposeCode.equals(purposeCode, ignoreCase = true) }
                ?.let { it to event.record }
        } ?: return@withContext noLocalTreatmentDecision(beneficiaryId, hasAcceptedRegistrationConsent)
        val (decision, record) = latest

        if (decision.decision.equals("WITHDRAWN", ignoreCase = true)) {
            return@withContext ConsentAccessResult(false, ConsentAccessReason.WITHDRAWN)
        }
        if (decision.decision.equals("DENY", ignoreCase = true) || decision.decision.equals("DENIED", ignoreCase = true)) {
            return@withContext ConsentAccessResult(false, ConsentAccessReason.DENIED)
        }
        if (!decision.decision.equals("GRANT", ignoreCase = true) && !decision.decision.equals("GRANTED", ignoreCase = true)) {
            return@withContext ConsentAccessResult(false, ConsentAccessReason.NOT_FOUND)
        }

        val latestNotice = notices
            .filter { notice ->
                notice.languageCode == record.languageCode &&
                    noticePurposes(notice).any { it.purposeCode.equals(purposeCode, ignoreCase = true) }
            }
            .maxByOrNull { it.fetchedAt }
        if (latestNotice != null && record.noticeVersionId != latestNotice.noticeVersionId) {
            return@withContext ConsentAccessResult(false, ConsentAccessReason.RECONSENT_REQUIRED)
        }

        val validityDays = latestNotice?.let { notice ->
            noticePurposes(notice).firstOrNull { it.purposeCode.equals(purposeCode, ignoreCase = true) }?.validityDays
        }
        if (validityDays != null && validityDays > 0) {
            val expiresAt = record.capturedAt + java.util.concurrent.TimeUnit.DAYS.toMillis(validityDays.toLong())
            if (System.currentTimeMillis() >= expiresAt) {
                return@withContext ConsentAccessResult(false, ConsentAccessReason.EXPIRED)
            }
        }
        ConsentAccessResult(allowed = true)
    }

    /**
     * The phone has consents for the beneficiary but none decides Treatment, e.g. only a
     * preference change made after a reinstall. An accepted registration consent here still
     * counts; otherwise the downloaded server status decides.
     */
    private suspend fun noLocalTreatmentDecision(beneficiaryId: Long, hasAcceptedRegistrationConsent: Boolean) =
        if (hasAcceptedRegistrationConsent) ConsentAccessResult(allowed = true)
        else serverTreatmentConsent(beneficiaryId)

    private suspend fun serverTreatmentConsent(beneficiaryId: Long): ConsentAccessResult {
        val notFound = ConsentAccessResult(false, ConsentAccessReason.NOT_FOUND)
        val benRegId = consentDao.getBenRegId(beneficiaryId)?.takeIf { it > 0 } ?: return notFound
        val treatmentCodes = consentDao.getNotices(ConsentContext.REGISTRATION)
            .flatMap(::noticePurposes)
            .filter { purpose ->
                purpose.name?.trim()?.contains("treatment", ignoreCase = true) == true ||
                    purpose.purposeCode?.contains("TREAT", ignoreCase = true) == true
            }
            .mapNotNull { it.purposeCode }
            .toSet()
        val status = consentDao.getPurposeStatus(benRegId).firstOrNull { status ->
            status.purposeCode in treatmentCodes ||
                status.name?.trim()?.contains("treatment", ignoreCase = true) == true
        } ?: return notFound
        return when (status.status.uppercase()) {
            "GRANTED" -> ConsentAccessResult(allowed = true)
            "WITHDRAWN" -> ConsentAccessResult(false, ConsentAccessReason.WITHDRAWN)
            "DENIED" -> ConsentAccessResult(false, ConsentAccessReason.DENIED)
            "EXPIRED" -> ConsentAccessResult(false, ConsentAccessReason.EXPIRED)
            "RECONSENT_REQUIRED" -> ConsentAccessResult(false, ConsentAccessReason.RECONSENT_REQUIRED)
            else -> notFound
        }
    }

    /** Appends a local preference event. Only the selected purpose gets a new decision. */
    suspend fun turnOffPurposeLocally(beneficiaryId: Long, purposeCode: String): Int =
        withContext(Dispatchers.IO) {
            val latest = latestDecisions(beneficiaryId)[purposeCode] ?: return@withContext 0
            if (!ConsentStatusMerge.isGranted(latest.decision) || latest.isMandatory) return@withContext 0
            savePreferenceEvent(
                beneficiaryId = beneficiaryId,
                changes = listOf(latest to "DENY"),
                eventType = "PREFERENCE_CHANGE"
            )
        }

    /** Appends one local withdrawal event for a single optional, withdrawable purpose. */
    suspend fun withdrawPurposeLocally(beneficiaryId: Long, purposeCode: String): Int =
        withContext(Dispatchers.IO) {
            val latest = latestDecisions(beneficiaryId)[purposeCode] ?: return@withContext 0
            if (!ConsentStatusMerge.isGranted(latest.decision) || latest.isMandatory) return@withContext 0
            if (purposeCode !in withdrawablePurposeCodes() && !latest.isWithdrawable) return@withContext 0
            savePreferenceEvent(
                beneficiaryId = beneficiaryId,
                changes = listOf(latest to "WITHDRAWN"),
                eventType = "WITHDRAWAL"
            )
        }

    /** Appends one history event; records for the other purposes are not rewritten. */
    suspend fun withdrawAllLocally(beneficiaryId: Long): Int = withContext(Dispatchers.IO) {
        val withdrawableCodes = withdrawablePurposeCodes()
        val changes = latestDecisions(beneficiaryId).values
            .filter { decision ->
                (decision.purposeCode in withdrawableCodes || decision.isWithdrawable) &&
                    !decision.isMandatory && ConsentStatusMerge.isGranted(decision.decision)
            }
            .map { decision -> decision to "WITHDRAWN" }
        if (changes.isEmpty()) return@withContext 0
        savePreferenceEvent(beneficiaryId, changes, eventType = "WITHDRAWAL")
    }

    /**
     * Latest decision per purpose, from this phone's records and getAll's download, so a consent
     * known only to the server (after a reinstall, or taken elsewhere) can be changed too.
     */
    private suspend fun latestDecisions(beneficiaryId: Long): Map<String, MergedPurposeDecision> =
        ConsentStatusMerge.latest(
            consentDao.getConsentHistory(beneficiaryId),
            consentDao.getServerStatus(beneficiaryId),
            consentDao.getServerEvents(beneficiaryId),
        )

    private suspend fun withdrawablePurposeCodes(): Set<String> = consentDao
        .getNotices(ConsentContext.REGISTRATION)
        .flatMap(::noticePurposes)
        .filter { it.isWithdrawable == true && it.isMandatory != true }
        .mapNotNull { it.purposeCode }
        .toSet()

    private suspend fun savePreferenceEvent(
        beneficiaryId: Long,
        changes: List<Pair<MergedPurposeDecision, String>>,
        eventType: String,
    ): Int {
        if (changes.isEmpty()) return 0
        val user = pref.getLoggedInUser() ?: error("No logged-in user")
        val baseRecord = consentDao.getConsentHistory(beneficiaryId)
            .maxByOrNull { it.record.capturedAt }?.record
            ?: downloadedBaseRecord(beneficiaryId, user.userId)
            ?: return 0
        val capturedAt = maxOf(System.currentTimeMillis(), baseRecord.capturedAt + 1)
        val id = UUID.randomUUID().toString()
        val record = baseRecord.copy(
            consentLocalId = id,
            eventType = eventType,
            mode = "PREFERENCE_CENTER",
            declarationText = "Beneficiary consent preference changed in the local preference centre.",
            workerConfirmed = false,
            capturedBy = user.userId,
            capturedAt = capturedAt,
            syncState = SyncState.UNSYNCED,
            serverConsentId = null,
            syncErrorCode = null,
            syncErrorMessage = null,
            syncErrorPurposeCode = null,
        )
        val decisions = changes.map { (oldDecision, newValue) ->
            ConsentPurposeDecisionCache(
                consentLocalId = id,
                purposeCode = oldDecision.purposeCode,
                decision = newValue,
                isMandatory = oldDecision.isMandatory,
            )
        }
        consentDao.saveConsent(record, decisions, evidence = null)
        return decisions.size
    }

    /**
     * A record to base a change on when the consent is known only from getAll (nothing was
     * captured on this phone). saveAll sends a turn-off or withdrawal with just the benRegId,
     * time and purposes, so the notice fields are filled from what was downloaded, as far as
     * known. Null when the beneficiary has no benRegId yet.
     */
    private suspend fun downloadedBaseRecord(beneficiaryId: Long, userId: Int): ConsentRecordCache? {
        val benRegId = consentDao.getBenRegId(beneficiaryId)?.takeIf { it > 0 } ?: return null
        val lastEvent = consentDao.getServerEvents(beneficiaryId)
            .maxByOrNull { ConsentStatusMerge.parseIsoUtc(it.capturedAt) }
        val notice = consentDao.getNotices(ConsentContext.REGISTRATION).let { notices ->
            notices.firstOrNull { it.languageCode == lastEvent?.languageCode } ?: notices.firstOrNull()
        }
        return ConsentRecordCache(
            consentLocalId = "",
            beneficiaryId = beneficiaryId,
            benRegId = benRegId,
            context = ConsentContext.REGISTRATION,
            eventType = "",
            consentingParty = lastEvent?.consentingParty ?: ConsentParty.SELF,
            projectId = notice?.projectId ?: 0,
            configVersion = 0,
            noticeVersionId = lastEvent?.noticeVersionId ?: notice?.noticeVersionId ?: 0L,
            languageCode = lastEvent?.languageCode ?: notice?.languageCode ?: "",
            textHash = notice?.textHash.orEmpty(),
            mode = "PREFERENCE_CENTER",
            declarationText = "",
            declarationWording = ConsentDeclarationWording.PATIENT,
            workerConfirmed = false,
            representativeName = null,
            representativeRelationship = null,
            capturedBy = userId,
            capturedAt = 0L,
            syncState = SyncState.UNSYNCED,
        )
    }

    /* ---------------------------------------------------------------------------------------- */
    /* Download                                                                                  */
    /* ---------------------------------------------------------------------------------------- */

    suspend fun downloadNotices(
        consentContext: String = ConsentContext.REGISTRATION
    ): DownloadResult = withContext(Dispatchers.IO) {
        val user = pref.getLoggedInUser() ?: return@withContext DownloadResult.Failed("No logged-in user")
        val location = pref.getLocationRecord()

        // 1. Configuration. Its outcome never stops the download: when it gives no usable
        //    project/config (any error, or 200 without data), the notices are fetched without a
        //    projectId (the server then serves its central notice) and a default config is used.
        val config = fetchConfigOrNull(consentContext, user, location)
            ?: defaultConfig(consentContext)
        val projectId: Int? = config.projectId.takeIf { it > 0 }
        val configDto = parseConfig(config)
        val configLanguages = configDto.languages.orEmpty().toSet()

        // 2. Languages that have an active notice
        val languagesResponse = api.getConsentNoticeLanguages(consentContext, projectId)
        val languagesBody = languagesResponse.body()?.string()
        if (!languagesResponse.isSuccessful || languagesBody == null) {
            return@withContext DownloadResult.Failed("Notice languages: HTTP ${languagesResponse.code()}")
        }
        val languagesData = JsonParser.parseString(languagesBody).asJsonObject.get("data")
        val languages: List<ConsentNoticeLanguageDto> =
            if (languagesData != null && languagesData.isJsonArray) gson.fromJson(
                languagesData, object : TypeToken<List<ConsentNoticeLanguageDto>>() {}.type
            ) else emptyList()
        val wanted = languages.filter {
            !it.languageCode.isNullOrBlank() &&
                    (configLanguages.isEmpty() || it.languageCode in configLanguages)
        }

        // 3. The active notice of every language
        val notices = mutableListOf<ConsentNoticeCache>()
        for (language in wanted) {
            val code = language.languageCode!!
            val noticeResponse = api.getActiveConsentNotice(consentContext, code, projectId)
            if (noticeResponse.code() == 404) {
                Timber.w("Consent notice: none published for $code")
                continue
            }
            val noticeBody = noticeResponse.body()?.string()
            if (!noticeResponse.isSuccessful || noticeBody == null) {
                return@withContext DownloadResult.Failed("Notice $code: HTTP ${noticeResponse.code()}")
            }
            val noticeData = JsonParser.parseString(noticeBody).asJsonObject.get("data")
                ?.takeIf { it.isJsonObject } ?: continue
            val dto = gson.fromJson(noticeData, ConsentNoticeDto::class.java)
            val cache = dto.toCache(consentContext, code, language.languageName ?: code, projectId ?: 0)
            if (cache == null) {
                Timber.w("Consent notice: incomplete notice for $code, skipped")
                continue
            }
            // A notice without the text of a mandatory purpose cannot be used to take consent.
            val missing = missingMandatoryPurposes(cache, configDto)
            if (missing.isNotEmpty()) {
                Timber.w("Consent notice: $code has no text for mandatory purposes $missing, skipped")
                continue
            }
            notices += cache
        }

        consentDao.replaceContext(consentContext, config, notices)
        Timber.d("Consent notices cached: project=$projectId, languages=${notices.map { it.languageCode }}")
        DownloadResult.Success
    }

    /** Calls fetchConsentConfig; returns null on any failure or when it gives no project/config. */
    private suspend fun fetchConfigOrNull(
        consentContext: String,
        user: org.piramalswasthya.sakhi.model.User,
        location: org.piramalswasthya.sakhi.model.LocationRecord?
    ): ConsentConfigCache? = try {
        val response = api.fetchConsentConfig(
            ConsentConfigRequest(
                stateId = location?.state?.id ?: user.state.id,
                districtId = location?.district?.id ?: user.district.id,
                blockId = location?.block?.id ?: user.block.id,
                serviceProviderId = user.serviceProviderId.takeIf { it > 0 },
                context = consentContext
            )
        )
        val body = response.body()?.string()
        val data = body?.takeIf { response.isSuccessful }
            ?.let { JsonParser.parseString(it).asJsonObject.get("data") }
            ?.takeIf { it.isJsonObject }
            ?.let { gson.fromJson(it, ConsentConfigResponseData::class.java) }
        val projectId = data?.projectId
        val configJson = data?.config
        if (projectId == null || configJson == null) {
            Timber.w("Consent config: no project/config in response (HTTP ${response.code()}); using defaults")
            null
        } else ConsentConfigCache(
            context = consentContext,
            projectId = projectId,
            version = data?.version ?: 0,
            configJson = configJson.toString(),
            fetchedAt = System.currentTimeMillis()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "Consent config: request failed; using defaults")
        null
    }

    /**
     * Used when fetchConsentConfig gives nothing: all FLW methods (self-read first), no purpose or
     * language filter, so every purpose and language of the downloaded notices is shown.
     * projectId 0 means "no project".
     */
    private fun defaultConfig(consentContext: String) = ConsentConfigCache(
        context = consentContext,
        projectId = 0,
        version = 0,
        configJson = """{"enabled":true,"mandatory":true,"modes":[""" +
                """{"mode":"SELF_READ","rank":1},{"mode":"READ_ALOUD","rank":2},{"mode":"WITNESSED","rank":3}],""" +
                """"defaultMode":"SELF_READ","purposes":[],"languages":[]}""",
        fetchedAt = System.currentTimeMillis()
    )

    private fun ConsentNoticeDto.toCache(
        consentContext: String,
        languageCode: String,
        languageName: String,
        projectId: Int
    ): ConsentNoticeCache? {
        return ConsentNoticeCache(
            context = consentContext,
            languageCode = languageCode,
            languageName = languageName,
            projectId = projectId,
            noticeVersionId = noticeVersionId ?: return null,
            body = body?.takeIf { it.isNotBlank() } ?: return null,
            textHash = textHash?.takeIf { it.isNotBlank() } ?: return null,
            dataItems = dataItems,
            retention = retention,
            recipients = recipients,
            withdrawalInfo = withdrawalInfo,
            grievanceInfo = grievanceInfo,
            declaration = declaration,
            representativeDeclaration = representativeDeclaration,
            purposesJson = (purposes ?: com.google.gson.JsonArray()).toString(),
            grievanceJson = grievance?.toString(),
            fetchedAt = System.currentTimeMillis()
        )
    }

    /* ---------------------------------------------------------------------------------------- */
    /* Cached content for the consent screen                                                     */
    /* ---------------------------------------------------------------------------------------- */

    fun observeConfig(consentContext: String = ConsentContext.REGISTRATION): Flow<ConsentConfigCache?> =
        consentDao.observeConfig(consentContext)

    fun observeNotices(consentContext: String = ConsentContext.REGISTRATION): Flow<List<ConsentNoticeCache>> =
        consentDao.observeNotices(consentContext)

    fun parseConfig(config: ConsentConfigCache): ConsentConfigDto =
        gson.fromJson(config.configJson, ConsentConfigDto::class.java)

    /** Consent methods offered on mobile, in config rank order. OTP is never offered. */
    fun modesFor(config: ConsentConfigDto): List<String> =
        config.modes.orEmpty()
            .filter { it.mode in ConsentMode.SUPPORTED }
            .sortedBy { it.rank ?: Int.MAX_VALUE }
            .mapNotNull { it.mode }
            .distinct()

    /**
     * Purposes to show: the notice's purposes (which carry the name and description), limited to
     * and ordered by the config's shown purposes. Mandatory purposes come first. A config purpose
     * the notice has no text for cannot be shown and is left out.
     */
    fun purposesFor(notice: ConsentNoticeCache, config: ConsentConfigDto): List<ConsentPurpose> {
        val noticePurposes = noticePurposes(notice)
        val configPurposes = config.purposes.orEmpty().filter { !it.purposeCode.isNullOrBlank() }
            .associateBy { it.purposeCode!! }
        return noticePurposes
            .filter { !it.purposeCode.isNullOrBlank() && !it.name.isNullOrBlank() }
            .filter { configPurposes.isEmpty() || configPurposes[it.purposeCode]?.shown == true }
            .map { p ->
                val rule = configPurposes[p.purposeCode]
                ConsentPurpose(
                    purposeCode = p.purposeCode!!,
                    name = p.name!!,
                    description = p.description,
                    isMandatory = rule?.isMandatory ?: p.isMandatory ?: false
                ) to (rule?.rank ?: Int.MAX_VALUE)
            }
            .sortedWith(compareBy({ !it.first.isMandatory }, { it.second }))
            .map { it.first }
    }

    /** Purpose codes the config shows as mandatory but [notice] has no name for. */
    private fun missingMandatoryPurposes(notice: ConsentNoticeCache, config: ConsentConfigDto): List<String> {
        val named = noticePurposes(notice)
            .filter { !it.purposeCode.isNullOrBlank() && !it.name.isNullOrBlank() }
            .mapNotNull { it.purposeCode }
            .toSet()
        return config.purposes.orEmpty()
            .filter { it.shown == true && it.isMandatory == true && !it.purposeCode.isNullOrBlank() }
            .mapNotNull { it.purposeCode }
            .filter { it !in named }
    }

    private fun noticePurposes(notice: ConsentNoticeCache): List<ConsentNoticePurposeDto> =
        gson.fromJson<List<ConsentNoticePurposeDto>>(
            notice.purposesJson, object : TypeToken<List<ConsentNoticePurposeDto>>() {}.type
        ) ?: emptyList()

    /* ---------------------------------------------------------------------------------------- */
    /* Capture                                                                                   */
    /* ---------------------------------------------------------------------------------------- */

    /** A temporary file for a new voice clip; moved into evidence storage when consent is saved. */
    fun newRecordingFile(): File {
        val dir = File(appContext.cacheDir, "consent_recordings").apply { mkdirs() }
        return File(dir, "rec_${UUID.randomUUID()}.m4a")
    }

    fun clearStaleRecordings() {
        File(appContext.cacheDir, "consent_recordings").listFiles()?.forEach { it.delete() }
    }

    fun openEvidence(evidence: ConsentEvidenceCache) =
        evidenceFileEncryptor.openDecrypted(File(evidence.filePath))

    data class Capture(
        val beneficiaryId: Long? = null,
        val notice: ConsentNoticeCache,
        val config: ConsentConfigCache,
        val mode: String,
        val purposes: List<ConsentPurpose>,
        val grantedPurposeCodes: Set<String>,
        val declarationText: String,
        val isRepresentative: Boolean,
        val workerConfirmed: Boolean,
        val representativeName: String?,
        val representativeRelationship: String?,
        val guardianType: String?,
        val guardianPhone: String?,
        val guardianVerification: String?,
        val witnessName: String?,
        val witnessRelationship: String?,
        val notifyBySms: Boolean,
        val recording: File?,
        val recordingDurationSec: Int?,
    )

    /** Saves the consent locally and returns its local id. */
    suspend fun saveConsent(capture: Capture): String = withContext(Dispatchers.IO) {
        val user = pref.getLoggedInUser() ?: error("No logged-in user")
        val consentLocalId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        val record = ConsentRecordCache(
            consentLocalId = consentLocalId,
            beneficiaryId = capture.beneficiaryId,
            benRegId = null,
            context = capture.notice.context,
            eventType = "NEW",
            consentingParty = if (capture.isRepresentative) ConsentParty.GUARDIAN else ConsentParty.SELF,
            projectId = capture.config.projectId,
            configVersion = capture.config.version,
            noticeVersionId = capture.notice.noticeVersionId,
            languageCode = capture.notice.languageCode,
            textHash = capture.notice.textHash,
            mode = capture.mode,
            declarationText = capture.declarationText,
            declarationWording = if (capture.isRepresentative) ConsentDeclarationWording.REPRESENTATIVE
            else ConsentDeclarationWording.PATIENT,
            workerConfirmed = capture.workerConfirmed,
            representativeName = capture.representativeName,
            representativeRelationship = capture.representativeRelationship,
            capturedBy = user.userId,
            capturedAt = now,
            syncState = SyncState.UNSYNCED,
            witnessName = capture.witnessName,
            witnessRelationship = capture.witnessRelationship,
            guardianType = capture.guardianType,
            guardianPhone = capture.guardianPhone,
            guardianVerification = capture.guardianVerification,
            notifyBySms = capture.notifyBySms,
        )
        val decisions = capture.purposes.map {
            ConsentPurposeDecisionCache(
                consentLocalId = consentLocalId,
                purposeCode = it.purposeCode,
                decision = if (it.purposeCode in capture.grantedPurposeCodes) "GRANT" else "DENY",
                isMandatory = it.isMandatory
            )
        }

        val recording = capture.recording
        val evidenceLocalId = UUID.randomUUID().toString()
        // The evidence copy is kept only once the consent is committed; the original recording
        // is removed only then too, so a failed save can be retried with the same clip.
        val target = recording?.let {
            File(File(appContext.filesDir, "consent_evidence").apply { mkdirs() }, "$evidenceLocalId.m4a.enc")
        }
        try {
            val evidence = if (recording != null && target != null) {
                val plainSha256 = sha256(recording)
                val plainSize = recording.length()
                evidenceFileEncryptor.encrypt(recording, target)
                ConsentEvidenceCache(
                    evidenceLocalId = evidenceLocalId,
                    consentLocalId = consentLocalId,
                    type = ConsentEvidenceType.VOICE_CLIP,
                    filePath = target.absolutePath,
                    mimeType = "audio/mp4",
                    sha256 = plainSha256,
                    sizeBytes = plainSize,
                    durationSec = capture.recordingDurationSec,
                    idempotencyKey = UUID.randomUUID().toString(),
                    serverEvidenceId = null,
                    syncState = SyncState.UNSYNCED,
                    createdAt = now
                )
            } else null
            consentDao.saveConsent(record, decisions, evidence)
        } catch (e: Throwable) {
            target?.delete()
            throw e
        }
        recording?.delete()
        consentLocalId
    }

    /** Links a captured consent to the beneficiary once the registration form is saved. */
    suspend fun linkToBeneficiary(consentLocalId: String, beneficiaryId: Long) =
        withContext(Dispatchers.IO) { consentDao.linkToBeneficiary(consentLocalId, beneficiaryId) }

    /**
     * Saves the beneficiary with [saveBeneficiary] and links the consent to it in one transaction,
     * so sync never picks up the new beneficiary before its consent is linked.
     */
    suspend fun saveBeneficiaryWithConsent(
        consentLocalId: String,
        beneficiaryId: Long,
        saveBeneficiary: suspend () -> Unit
    ) = database.withTransaction {
        saveBeneficiary()
        consentDao.linkToBeneficiary(consentLocalId, beneficiaryId)
    }

    suspend fun saveBeneficiariesWithConsent(
        consentLocalId: String,
        saveBeneficiaries: suspend () -> List<Long>
    ) = database.withTransaction {
        val beneficiaryIds = saveBeneficiaries()
        val first = beneficiaryIds.firstOrNull() ?: return@withTransaction
        consentDao.linkToBeneficiary(consentLocalId, first)
        val record = consentDao.getRecord(consentLocalId) ?: return@withTransaction
        val decisions = consentDao.getDecisions(consentLocalId)
        beneficiaryIds.drop(1).forEach { beneficiaryId ->
            val copyId = UUID.randomUUID().toString()
            consentDao.saveConsent(
                record.copy(consentLocalId = copyId, beneficiaryId = beneficiaryId),
                decisions.map { it.copy(consentLocalId = copyId) },
                null
            )
        }
    }

    /** Follows a beneficiary's temporary id to its server id after the beneficiary is synced. */
    suspend fun onBeneficiaryIdChanged(oldBenId: Long, newBenId: Long, benRegId: Long) =
        consentDao.updateBeneficiaryId(oldBenId, newBenId, benRegId)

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
}
