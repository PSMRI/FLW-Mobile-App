package org.piramalswasthya.sakhi.model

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
    val representativeName: String?,
    val representativeRelationship: String?,
    val capturedBy: Int,
    val capturedAt: Long,
    val syncState: SyncState,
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
