package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred

import android.content.Context
import org.json.JSONObject
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.model.BenWithCbacAndReferalCache
import org.piramalswasthya.sakhi.model.BenWithCbacReferDomain
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.model.ReferalCache
import org.piramalswasthya.sakhi.model.dynamicEntity.NCDReferalFormResponseJsonEntity
import org.piramalswasthya.sakhi.model.monthKey
import org.piramalswasthya.sakhi.utils.HelperUtil
import org.piramalswasthya.sakhi.utils.dynamicFormConstants.FormConstants

/**
 * FLW-1281: rules of the NCD referral follow-up (form CDTF_001).
 *
 * - The server pays ASHA incentives on `followUpNo == 0` and `followUpNo == 6` of a beneficiary's
 *   records, so the k-th record of a beneficiary is still sent as visitNo = k / 7 + 1,
 *   followUpNo = k % 7 (the old "Visit + 6 follow-ups" pattern). The UI shows "Visit-n" per referral.
 * - A record is linked to its referral by the referral's reason + month, kept inside formDataJson
 *   (the server stores and returns it as is). Records saved before FLW-1281 have no link; they
 *   belong to the beneficiary's oldest NCD referral.
 * - A referral is closed once one of its records has the follow up status Normal.
 */
object NcdFollowUpRules {

    const val FORM_ID = FormConstants.CDTF_001

    const val FIELD_VISIT_LABEL = "visit_label"
    const val FIELD_FOLLOW_UP_NO = "follow_up_no"
    const val FIELD_STATUS = "diagnosis"
    const val FIELD_CANCER_TYPE = "cancer_type"
    const val FIELD_TREATMENT_DATE = "treatment_start_date"
    const val FIELD_FOLLOW_UP_DATE = "follow_up_date"

    /** Kept inside formDataJson.fields; not form fields. */
    const val KEY_REFERRAL_REASON = "referral_reason"
    const val KEY_REFERRAL_MONTH = "referral_month"
    const val KEY_SAVED_AT = "visit_saved_at"

    /** Stored (English) values; the server incentive and the TB comorbidity check match these. */
    const val STATUS_HTN = "Hypertension (BP)"
    const val STATUS_DM = "Diabetes (DM)"
    const val STATUS_CANCER = "Cancer"
    const val STATUS_OTHER = "Other"
    const val STATUS_NORMAL = "Normal"
    val STATUS_VALUES = listOf(STATUS_HTN, STATUS_DM, STATUS_CANCER, STATUS_OTHER, STATUS_NORMAL)

    val CANCER_TYPE_VALUES = listOf("Oral", "Cervical", "Breast", "Other")

    /** FLW-1281 QA: female-only cancer types (as in the CBAC, which asks about these for women only). */
    private val FEMALE_ONLY_CANCER_TYPES = setOf("Cervical", "Breast")

    /** Type of cancer options for the beneficiary: a man sees Oral and Other; anyone else sees all four. */
    fun cancerTypesFor(gender: Gender?): List<String> =
        if (gender == Gender.MALE) CANCER_TYPE_VALUES.filterNot { it in FEMALE_ONLY_CANCER_TYPES }
        else CANCER_TYPE_VALUES

    private const val RECORDS_PER_WIRE_VISIT = 7

    /** visitNo / followUpNo sent to the server for the [index]-th (0-based) record of a beneficiary. */
    fun wireNumbers(index: Int): Pair<Int, Int> =
        (index / RECORDS_PER_WIRE_VISIT + 1) to (index % RECORDS_PER_WIRE_VISIT)

    /** Next free record index of a beneficiary: after the highest wire number already used. */
    fun nextIndex(allRecordsOfBen: List<NCDReferalFormResponseJsonEntity>): Int =
        allRecordsOfBen.maxOfOrNull { (it.visitNo - 1) * RECORDS_PER_WIRE_VISIT + it.followUpNo + 1 } ?: 0

    fun statusValues(record: NCDReferalFormResponseJsonEntity): List<String> =
        record.diagnosisCodes.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun isNormal(record: NCDReferalFormResponseJsonEntity): Boolean =
        statusValues(record).any { it.equals(STATUS_NORMAL, ignoreCase = true) }

    private fun fieldsOf(record: NCDReferalFormResponseJsonEntity): JSONObject? =
        runCatching { JSONObject(record.formDataJson).optJSONObject("fields") }.getOrNull()

    /** (reason, yyyyMM) of the referral a record was saved for, or null for records saved before FLW-1281. */
    fun referralKeyOf(record: NCDReferalFormResponseJsonEntity): Pair<String, Int>? {
        val fields = fieldsOf(record) ?: return null
        val reason = fields.optString(KEY_REFERRAL_REASON).takeIf { it.isNotBlank() } ?: return null
        val month = fields.optInt(KEY_REFERRAL_MONTH, 0).takeIf { it > 0 } ?: return null
        return reason to month
    }

    fun referralKeyOf(referral: ReferalCache): Pair<String, Int> =
        referral.referralReason.orEmpty() to monthKey(referral.revisitDate)

    /** Save time of a record (epoch ms) when it was saved on or after FLW-1281. */
    fun savedAtOf(record: NCDReferalFormResponseJsonEntity): Long? =
        fieldsOf(record)?.optLong(KEY_SAVED_AT, 0L)?.takeIf { it > 0L }

    fun fieldValue(record: NCDReferalFormResponseJsonEntity, fieldId: String): Any? =
        fieldsOf(record)?.opt(fieldId)?.takeUnless { it == JSONObject.NULL }

    /** The referral that owns records saved before FLW-1281: the oldest NCD referral of the beneficiary. */
    fun legacyOwner(ncdReferralsOfBen: List<ReferalCache>): ReferalCache? =
        ncdReferralsOfBen.minWithOrNull(compareBy<ReferalCache> { it.revisitDate }.thenBy { it.id })

    /**
     * Records of [referral], oldest first.
     * [allRecordsOfBen]: every CDTF_001 record of the beneficiary.
     * [ncdReferralsOfBen]: every NCD referral of the beneficiary (to find the owner of old records).
     */
    fun visitsOf(
        referral: ReferalCache,
        allRecordsOfBen: List<NCDReferalFormResponseJsonEntity>,
        ncdReferralsOfBen: List<ReferalCache>
    ): List<NCDReferalFormResponseJsonEntity> {
        val key = referralKeyOf(referral)
        val ownsLegacy = legacyOwner(ncdReferralsOfBen).let { owner ->
            owner == null || referralKeyOf(owner) == key
        }
        return allRecordsOfBen
            .filter { it.formId == FORM_ID }
            .filter { record ->
                val recordKey = referralKeyOf(record)
                if (recordKey == null) ownsLegacy else recordKey == key
            }
            .sortedWith(compareBy({ it.visitNo }, { it.followUpNo }))
    }

    fun isClosed(visitsOfReferral: List<NCDReferalFormResponseJsonEntity>): Boolean =
        visitsOfReferral.any { isNormal(it) }

    /**
     * NCD referral (CBAC NCD, COPD or Cancer). The server does not return the type, so a downloaded
     * referral is recognised by its reason, which is stored in the language the ASHA used.
     */
    fun isNcdReferral(referral: ReferalCache, context: Context): Boolean {
        val type = referral.type
        if (!type.isNullOrBlank()) return type.equals("NCD", ignoreCase = true)
        val reason = referral.referralReason?.trim() ?: return false
        return ncdReasons(context).any { it.equals(reason, ignoreCase = true) }
    }

    /**
     * Domain rows of the referred list with the NCD state filled in: for each NCD referral, its own
     * visits and whether it is closed. Uses all rows of the list, so old records find their owner.
     */
    fun toDomainWithNcdState(
        list: List<BenWithCbacAndReferalCache>,
        context: Context
    ): List<BenWithCbacReferDomain> {
        // per row, not keyed by referral id (rows not yet saved all have id 0)
        val isNcd = list.map { isNcdReferral(it.referral, context) }
        val ncdReferralsByBen = list.filterIndexed { index, _ -> isNcd[index] }
            .groupBy({ it.referral.benId }, { it.referral })
        return list.mapIndexed { index, cache ->
            val domain = cache.asDomainModel()
            if (!isNcd[index]) domain
            else {
                val visits = visitsOf(
                    cache.referral,
                    cache.ncdFollowUpForms,
                    ncdReferralsByBen[cache.referral.benId].orEmpty()
                )
                domain.copy(isNcdReferral = true, ncdVisits = visits, isNcdClosed = isClosed(visits))
            }
        }
    }

    /**
     * NCD Priority List: true when every NCD referral made since the latest CBAC (same day or later)
     * is closed as Normal. A CBAC whose referral was not made keeps the beneficiary on the list.
     */
    fun isClosedSinceCbac(ncdReferralsOfBen: List<BenWithCbacReferDomain>, latestCbacDate: Long): Boolean {
        val dayStart = java.util.Calendar.getInstance().apply {
            timeInMillis = latestCbacDate
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val sinceCbac = ncdReferralsOfBen.filter { it.isNcdReferral && it.referalCac.revisitDate >= dayStart }
        return sinceCbac.isNotEmpty() && sinceCbac.all { it.isNcdClosed }
    }

    @Volatile
    private var cachedNcdReasons: Set<String>? = null

    fun ncdReasons(context: Context): Set<String> = cachedNcdReasons ?: Languages.entries.flatMap { language ->
        val res = HelperUtil.getLocalizedResources(context, language)
//        listOf(R.string.tb_suspected_ncd_case, R.string.suspected_copd_case, R.string.suspected_c_case)
        // FLW-1281 QA: CBAC saves COPD referrals with tb_suspected_copd_case, whose hi/as/bn text differs from suspected_copd_case
        listOf(R.string.tb_suspected_ncd_case, R.string.suspected_copd_case, R.string.tb_suspected_copd_case, R.string.suspected_c_case)
            .map { res.getString(it).trim() }
    }.filter { it.isNotEmpty() }.toSet().also { if (it.isNotEmpty()) cachedNcdReasons = it }
}
