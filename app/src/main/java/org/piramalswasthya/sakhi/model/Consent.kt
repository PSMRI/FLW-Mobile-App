package org.piramalswasthya.sakhi.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Embedded
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.squareup.moshi.JsonClass
import org.piramalswasthya.sakhi.database.room.SyncState

/**
 * DPDP consent (FLW-1263 / 1264 / 1265).
 *
 * Notice content is downloaded from the consent APIs (config, languages, active notice per
 * language) and cached here so the consent screen works offline. Captured consents are saved
 * locally as one event row, one decision row per purpose and at most one evidence row.
 */

object ConsentContext {
    const val REGISTRATION = "REGISTRATION"
}

/** Result of checking one beneficiary purpose against consent events stored on this device. */
data class ConsentAccessResult(
    val allowed: Boolean,
    val reason: String? = null,
)

object ConsentAccessReason {
    const val NOT_FOUND = "CONSENT_NOT_FOUND"
    const val DENIED = "CONSENT_DENIED"
    const val WITHDRAWN = "CONSENT_WITHDRAWN"
    const val EXPIRED = "CONSENT_EXPIRED"
    const val RECONSENT_REQUIRED = "RECONSENT_REQUIRED"
    const val GUARDIAN_REQUIRED = "GUARDIAN_REQUIRED"
}

object ConsentMode {
    const val SELF_READ = "SELF_READ"
    const val READ_ALOUD = "READ_ALOUD"
    const val WITNESSED = "WITNESSED"

    /** Modes the FLW app offers. OTP is never offered on mobile; signature/thumb comes later. */
    val SUPPORTED = listOf(SELF_READ, READ_ALOUD, WITNESSED)

    /** Modes that need a voice clip as evidence. */
    val NEEDS_VOICE_CLIP = setOf(SELF_READ, READ_ALOUD)
}

object ConsentEvidenceType {
    const val VOICE_CLIP = "VOICE_CLIP"
}

object ConsentParty {
    const val SELF = "SELF"
    const val GUARDIAN = "GUARDIAN"
}

object ConsentDeclarationWording {
    const val PATIENT = "PATIENT"
    const val REPRESENTATIVE = "REPRESENTATIVE"
}

object ConsentGuardianType {
    const val PARENT = "PARENT"
    const val DISABILITY_GUARDIAN = "DISABILITY_GUARDIAN"
}

object ConsentGuardianVerification {
    const val ID_SIGHTED = "ID_SIGHTED"
    const val UNVERIFIED = "UNVERIFIED"
}

/** The consent configuration for one context, as returned by fetchConsentConfig. */
@Entity(tableName = "CONSENT_CONFIG")
data class ConsentConfigCache(
    @PrimaryKey
    val context: String,
    val projectId: Int,
    val version: Int,
    /** The `config` object of the response, kept as JSON. */
    val configJson: String,
    val fetchedAt: Long,
)

/** The active notice of one language, cached for offline use. */
@Entity(tableName = "CONSENT_NOTICE", primaryKeys = ["context", "languageCode"])
data class ConsentNoticeCache(
    val context: String,
    val languageCode: String,
    val languageName: String,
    val projectId: Int,
    val noticeVersionId: Long,
    val body: String,
    val textHash: String,
    val dataItems: String?,
    val retention: String?,
    val recipients: String?,
    val withdrawalInfo: String?,
    val grievanceInfo: String?,
    val declaration: String?,
    val representativeDeclaration: String?,
    /** The notice's `purposes` array, kept as JSON. */
    val purposesJson: String,
    /** The notice's `grievance` object, kept as JSON (null when not published). */
    val grievanceJson: String?,
    val fetchedAt: Long,
)

/** One captured consent event. */
@Entity(
    tableName = "CONSENT_RECORD",
    indices = [Index("beneficiaryId")]
)
data class ConsentRecordCache(
    /** Random UUID generated on the device. */
    @PrimaryKey
    val consentLocalId: String,
    /** Local beneficiary id; null until the registration form is saved. Re-keyed after ben sync. */
    val beneficiaryId: Long?,
    /** Server beneficiary registration id, set when the beneficiary is synced. */
    val benRegId: Long?,
    val context: String,
    val eventType: String,
    /** SELF or GUARDIAN. */
    val consentingParty: String,
    val projectId: Int,
    val configVersion: Int,
    val noticeVersionId: Long,
    val languageCode: String,
    val textHash: String,
    val mode: String,
    /** The exact declaration text that was shown. */
    val declarationText: String,
    /** PATIENT or REPRESENTATIVE. */
    val declarationWording: String,
    val workerConfirmed: Boolean,
    /** Guardian's name (GUARDIAN only). */
    val representativeName: String?,
    /** Guardian's relationship to the beneficiary (GUARDIAN only). */
    val representativeRelationship: String?,
    val capturedBy: Int,
    val capturedAt: Long,
    val syncState: SyncState,
    /* Added in v81 (consent sync). */
    /** Witness of a WITNESSED consent. */
    val witnessName: String? = null,
    val witnessRelationship: String? = null,
    /** PARENT or DISABILITY_GUARDIAN (GUARDIAN only). */
    val guardianType: String? = null,
    val guardianPhone: String? = null,
    /** ID_SIGHTED or UNVERIFIED (GUARDIAN only). */
    val guardianVerification: String? = null,
    /** The health worker chose to send the Consent ID to the beneficiary by SMS. */
    @ColumnInfo(defaultValue = "0")
    val notifyBySms: Boolean = false,
    /** Consent ID returned by saveAll (SAVED or DUPLICATE). */
    val serverConsentId: String? = null,
    /** Set when saveAll rejected the row; the row is not sent again until fixed. */
    val syncErrorCode: String? = null,
    val syncErrorMessage: String? = null,
    val syncErrorPurposeCode: String? = null,
)

/** The decision for one purpose of a consent event. */
@Entity(
    tableName = "CONSENT_PURPOSE_DECISION",
    primaryKeys = ["consentLocalId", "purposeCode"],
    foreignKeys = [ForeignKey(
        entity = ConsentRecordCache::class,
        parentColumns = ["consentLocalId"],
        childColumns = ["consentLocalId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class ConsentPurposeDecisionCache(
    val consentLocalId: String,
    val purposeCode: String,
    /** GRANT or DENY. */
    val decision: String,
    val isMandatory: Boolean,
)

data class ConsentRecordWithDecisions(
    @Embedded val record: ConsentRecordCache,
    @Relation(
        parentColumn = "consentLocalId",
        entityColumn = "consentLocalId"
    )
    val decisions: List<ConsentPurposeDecisionCache>
)

/** The evidence file of a consent event (exactly one per consent when the mode needs it). */
@Entity(
    tableName = "CONSENT_EVIDENCE",
    foreignKeys = [ForeignKey(
        entity = ConsentRecordCache::class,
        parentColumns = ["consentLocalId"],
        childColumns = ["consentLocalId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("consentLocalId")]
)
data class ConsentEvidenceCache(
    /** Random UUID generated on the device. */
    @PrimaryKey
    val evidenceLocalId: String,
    val consentLocalId: String,
    val type: String,
    val filePath: String,
    val mimeType: String,
    val sha256: String,
    val sizeBytes: Long,
    val durationSec: Int?,
    /** Sent as Idempotency-Key on upload; the same key is reused on every retry. */
    val idempotencyKey: String,
    /** Evidence id returned by the server after upload. */
    val serverEvidenceId: String?,
    val syncState: SyncState,
    val createdAt: Long,
    /* Added in v81 (consent sync). */
    /** When the upload succeeded; the server deletes evidence no consent uses within 24 hours. */
    val uploadedAt: Long? = null,
    /** The upload was refused for good (bad file, too large...); the consent is held. */
    @ColumnInfo(defaultValue = "0")
    val uploadFailed: Boolean = false,
    val uploadErrorCode: String? = null,
    val uploadErrorMessage: String? = null,
)

/* ---------- Downloaded by getAll: consent status of the ASHA's beneficiaries ---------- */

/** Current status of one purpose for a beneficiary, as getAll's `current`. */
@Entity(tableName = "CONSENT_PURPOSE_STATUS", primaryKeys = ["benRegId", "purposeCode"])
data class ConsentPurposeStatusCache(
    val benRegId: Long,
    val purposeCode: String,
    val name: String?,
    val isMandatory: Boolean,
    val isWithdrawable: Boolean,
    /** GRANTED, DENIED, WITHDRAWN, EXPIRED, RECONSENT_REQUIRED or SUPERSEDED. */
    val status: String,
    /** ISO-8601 UTC, as sent by the server. */
    val validUntil: String?,
    val versionNo: Int,
)

/** A consent event recorded on the server (by anyone), as getAll's `events`. */
@Entity(tableName = "CONSENT_EVENT", indices = [Index("benRegId")])
data class ConsentEventCache(
    @PrimaryKey
    val consentId: String,
    val benRegId: Long,
    val eventType: String,
    val consentingParty: String?,
    val noticeVersionId: Long?,
    val languageCode: String?,
    val mode: String?,
    val capturedBy: Int?,
    /** ISO-8601 UTC, as sent by the server. */
    val capturedAt: String?,
    val serviceLine: String?,
    /** The event's `purposes` array, kept as JSON. */
    val purposesJson: String,
    val withdrawalReason: String?,
)

/** Consent still needed for a beneficiary, as getAll's `pendingActions`. */
@Entity(tableName = "CONSENT_PENDING_ACTION", indices = [Index("benRegId")])
data class ConsentPendingActionCache(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val benRegId: Long,
    /** CONSENT_MISSING, LEGACY, RECONSENT_REQUIRED or GUARDIAN_TO_SELF. */
    val reason: String,
    /** The action's `purposeCodes` array, kept as JSON. */
    val purposeCodesJson: String,
    val dueSince: String?,
)

/* ---------- Network ---------- */

/** Body of fetchConsentConfig. serviceLine / serviceLineId are fixed for FLW. */
@JsonClass(generateAdapter = true)
data class ConsentConfigRequest(
    val serviceLine: String = "FLW",
    val serviceLineId: Int = 11,
    val stateId: Int,
    val districtId: Int,
    val blockId: Int,
    val serviceProviderId: Int?,
    val context: String,
)

data class ConsentConfigResponseData(
    val projectId: Int?,
    val version: Int?,
    val context: String?,
    val config: com.google.gson.JsonObject?,
)

data class ConsentNoticeLanguageDto(
    val languageCode: String?,
    val languageName: String?,
)

data class ConsentNoticeDto(
    val noticeVersionId: Long?,
    val languageCode: String?,
    val context: String?,
    val body: String?,
    val textHash: String?,
    val dataItems: String?,
    val retention: String?,
    val recipients: String?,
    val withdrawalInfo: String?,
    val grievanceInfo: String?,
    val purposes: com.google.gson.JsonArray?,
    val declaration: String?,
    val representativeDeclaration: String?,
    val grievance: com.google.gson.JsonObject?,
)

/* ---------- Parsed shapes of the cached JSON ---------- */

data class ConsentConfigModeDto(
    val mode: String?,
    val rank: Int?,
)

data class ConsentConfigPurposeDto(
    val purposeCode: String?,
    val shown: Boolean?,
    val rank: Int?,
    val isMandatory: Boolean?,
)

data class ConsentConfigDto(
    val enabled: Boolean?,
    val mandatory: Boolean?,
    val modes: List<ConsentConfigModeDto>?,
    val defaultMode: String?,
    val purposes: List<ConsentConfigPurposeDto>?,
    val languages: List<String>?,
)

data class ConsentNoticePurposeDto(
    val purposeCode: String?,
    val name: String?,
    val description: String?,
    val isMandatory: Boolean?,
    val isWithdrawable: Boolean?,
    val validityDays: Int?,
)

data class ConsentGrievanceDto(
    val officerName: String?,
    val phone: String?,
    val email: String?,
    val address: String?,
    val officeHours: String?,
)

/** A purpose as shown on the consent screen: notice text merged with config rules. */
data class ConsentPurpose(
    val purposeCode: String,
    val name: String,
    val description: String?,
    val isMandatory: Boolean,
)

/* ---------- Consent sync (API 6 evidence, API 20 saveAll, API 21 getAll) ---------- */

/** One row of saveAll. Serialised with Gson, so null fields are left out. */
data class ConsentSyncRow(
    val localId: String,
    val type: String,
    val consent: ConsentSyncBody? = null,
    /** Only for PREFERENCE: turning purposes off. */
    val preference: ConsentSyncPreference? = null,
    /** Only for WITHDRAWAL. */
    val withdrawal: ConsentSyncWithdrawal? = null,
    /** Required for PREFERENCE and WITHDRAWAL (a consent carries its own). */
    val beneficiaryRegId: Long? = null,
    /** ISO-8601 UTC device time of the action. Required for PREFERENCE and WITHDRAWAL. */
    val capturedAt: String? = null,
)

/** Body of a PREFERENCE row: purposes turned off. */
data class ConsentSyncPreference(
    val purposeCodes: List<String>,
    /** DENY only; turning a purpose back on is a new consent. */
    val decision: String,
    /** Exactly the codes in [purposeCodes], each with the versionNo last downloaded. */
    val versions: Map<String, Int>,
    val deviceId: String?,
)

/** Body of a WITHDRAWAL row. */
data class ConsentSyncWithdrawal(
    val purposeCodes: List<String>,
    /** Last downloaded versions; may be empty. */
    val versions: Map<String, Int>,
    val reason: String? = null,
    val deviceId: String?,
)

data class ConsentSyncBody(
    val beneficiaryRegId: Long,
    val eventType: String,
    val consentingParty: String,
    val noticeVersionId: Long,
    val languageCode: String,
    val textHash: String,
    val channel: String = "FACILITY",
    val mode: String,
    val deviceId: String,
    val capturedAt: String,
    val decisions: List<ConsentSyncDecision>,
    val evidenceIds: List<String>,
    val proof: ConsentSyncProof,
    val guardian: ConsentSyncGuardian?,
    /** Absent on a full decline (no GRANT). */
    val declaration: ConsentSyncDeclaration?,
    val notify: ConsentSyncNotify?,
    val providerServiceMapId: Int?,
    val facilityId: Int?,
    val projectId: Int?,
    val configVersion: Int?,
)

data class ConsentSyncDecision(val purposeCode: String, val decision: String)

data class ConsentSyncProof(
    val workerConfirmed: Boolean?,
    val witnessName: String?,
    val witnessRelationship: String?,
)

data class ConsentSyncGuardian(
    val guardianType: String,
    val name: String,
    val relationship: String,
    val phone: String,
    val verification: String,
    val witnessName: String?,
)

data class ConsentSyncDeclaration(
    val text: String,
    val languageCode: String,
    val noticeVersionId: Long,
    val wording: String,
)

data class ConsentSyncNotify(val channel: String = "SMS", val phone: String)

/** One entry of saveAll's `data`. */
data class ConsentSyncResult(
    val localId: String?,
    /** SAVED, DUPLICATE or REJECTED. */
    val status: String?,
    val consentId: String?,
    val errorCode: String?,
    val message: String?,
    val purposeCode: String?,
)

/** Body of getAll. */
data class ConsentGetAllRequest(
    val ashaId: Int,
    val fromDate: Long,
    val toDate: Long,
    val projectId: Int?,
)

/** One beneficiary of getAll's `data`. */
data class ConsentGetAllBeneficiary(
    val beneficiaryRegId: Long?,
    val current: List<ConsentGetAllPurpose>?,
    val events: List<ConsentGetAllEvent>?,
    val pendingActions: List<ConsentGetAllPendingAction>?,
)

data class ConsentGetAllPurpose(
    val purposeCode: String?,
    val name: String?,
    val isMandatory: Boolean?,
    val isWithdrawable: Boolean?,
    val status: String?,
    val validUntil: String?,
    val versionNo: Int?,
)

data class ConsentGetAllEvent(
    val consentId: String?,
    val eventType: String?,
    val consentingParty: String?,
    val noticeVersionId: Long?,
    val languageCode: String?,
    val mode: String?,
    val capturedBy: Int?,
    val capturedAt: String?,
    val serviceLine: String?,
    val purposes: com.google.gson.JsonArray?,
    val withdrawalReason: String?,
)

data class ConsentGetAllPendingAction(
    val reason: String?,
    val purposeCodes: List<String>?,
    val dueSince: String?,
)
