package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.followUp

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.configuration.dynamicDataSet.ConditionalLogic
import org.piramalswasthya.sakhi.configuration.dynamicDataSet.FieldValidation
import org.piramalswasthya.sakhi.configuration.dynamicDataSet.FormField
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSchemaDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormFieldDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FieldValidationDto
import org.piramalswasthya.sakhi.model.dynamicEntity.OptionItem
import org.piramalswasthya.sakhi.model.ReferalCache
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.NcdFollowUpRules
import org.piramalswasthya.sakhi.model.TBSuspectedCache
import org.piramalswasthya.sakhi.model.dynamicEntity.OptionItemParser
import org.piramalswasthya.sakhi.model.dynamicEntity.NCDReferalFormResponseJsonEntity
import org.piramalswasthya.sakhi.model.dynamicEntity.TBReferralFollowUpEntity
import org.piramalswasthya.sakhi.model.dynamicEntity.GCReferralFollowUpEntity
import org.piramalswasthya.sakhi.model.monthKey
import org.piramalswasthya.sakhi.model.toApiDate
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.TBRepo
import org.piramalswasthya.sakhi.repositories.dynamicRepo.NCDFollowUpFormRepository
import org.piramalswasthya.sakhi.repositories.dynamicRepo.TBReferralFollowUpRepository
import org.piramalswasthya.sakhi.repositories.dynamicRepo.GCReferralFollowUpRepository
import org.piramalswasthya.sakhi.ui.home_activity.disease_control.general_checkup.form.GeneralCheckupFormViewModel
import org.piramalswasthya.sakhi.utils.Log
import org.piramalswasthya.sakhi.utils.dynamicFormConstants.FormConstants
import org.piramalswasthya.sakhi.work.dynamicWoker.NCDFollowUpSyncWorker
import org.piramalswasthya.sakhi.work.WorkerUtils
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject

@HiltViewModel
class NCDReferalFormViewModel @Inject constructor(
    private val repository: NCDFollowUpFormRepository,
    private val tbReferralFollowUpRepository: TBReferralFollowUpRepository,
    private val gcReferralFollowUpRepository: GCReferralFollowUpRepository,
    private val tbRepo: TBRepo,
    private val benRepo: BenRepo,
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _schema = MutableStateFlow<FormSchemaDto?>(null)
    val schema: StateFlow<FormSchemaDto?> = _schema
    private val _visitHistory = MutableStateFlow<List<NCDReferalFormResponseJsonEntity>>(emptyList())
    val visitHistory: StateFlow<List<NCDReferalFormResponseJsonEntity>> = _visitHistory
    private val _tbVisitHistory = MutableStateFlow<List<TBReferralFollowUpEntity>>(emptyList())
    private val _gcVisitHistory = MutableStateFlow<List<GCReferralFollowUpEntity>>(emptyList())

    var referReason = NCDReferalFormFragmentArgs.fromSavedStateHandle(savedStateHandle).referReason
    var referredDate = NCDReferalFormFragmentArgs.fromSavedStateHandle(savedStateHandle).referredDate
    private val referralType = NCDReferalFormFragmentArgs.fromSavedStateHandle(savedStateHandle).referralType
    var visitNo = 1
    var followUpNo = 0
    var isFollowUpMode = false
    var isViewMode = NCDReferalFormFragmentArgs.fromSavedStateHandle(savedStateHandle).isViewMode
    var isTbFormAlreadyFilled = false
    private var isTreatmentSavedInDb = false
    private val formId = FormConstants.CDTF_001

    private val formIdforTb = FormConstants.Tb_Referral_Follow_Up

     val isTbForm: Boolean
        get() = referralType.equals("TB", ignoreCase = true) ||
                referReason.equals("TB Screening Form", ignoreCase = true) ||
                referReason.equals("TB Suspected", ignoreCase = true) ||
                referReason.equals("Presumptive TB Case", ignoreCase = true)

    /** General Check-up referral; the reason prefix covers a referral whose type came back empty from the server. */
    val isGcForm: Boolean
        get() = referralType == GeneralCheckupFormViewModel.REFERRAL_TYPE ||
                referReason.startsWith(GeneralCheckupFormViewModel.REASON_PREFIX)

    /** TB and General Check-up follow-ups: one dated entry per follow-up, no visit numbering. */
    val isReferralFollowUpForm: Boolean get() = isTbForm || isGcForm

    private val activeFormId get() = when {
        isGcForm -> FormConstants.GC_REFERRAL_FOLLOW_UP
        isTbForm -> formIdforTb
        else -> formId
    }


    private suspend fun loadVisitHistoryInternal(benId: Long) {
        _visitHistory.value = repository.getAllVisitsByBeneficiary(benId, activeFormId)
    }
    private fun resolveNextVisitNumbers() {
        val list = _visitHistory.value
        if (list.isEmpty()) {
            visitNo = 1
            followUpNo = 0
            isFollowUpMode = false
            return
        }

        val last = list.maxWithOrNull(compareBy<NCDReferalFormResponseJsonEntity> { it.visitNo }
            .thenBy { it.followUpNo })!!

        visitNo = last.visitNo
        followUpNo = last.followUpNo + 1
        if (followUpNo > 6) {
            visitNo++
            followUpNo = 0
        }
        isFollowUpMode = followUpNo > 0
    }

    private fun resolveTreatmentSavedFlag() {
        isTreatmentSavedInDb = _visitHistory.value.any { it.followUpNo == 0 && !it.treatmentStartDate.isNullOrBlank() }
    }

    private fun getLastMainVisit(): NCDReferalFormResponseJsonEntity? {
        val lastMain = _visitHistory.value.filter { it.followUpNo == 0 }.maxByOrNull { it.visitNo }
        return lastMain
    }

    private fun getLastFollowUp(): NCDReferalFormResponseJsonEntity? {
        val lastFollow = _visitHistory.value.filter { it.followUpNo >= 1 }.maxByOrNull { it.followUpNo }
        return lastFollow
    }

    private fun getNextFollowUpMinDate(): String {

        val lastMain = getLastMainVisit() ?: return ""
        val lastFollowUp = getLastFollowUp()

        val treatmentDate = parseDbDate(lastMain.treatmentStartDate) ?: return ""

        val cal = Calendar.getInstance()
        val todayCal = Calendar.getInstance()

        if (lastFollowUp != null && lastFollowUp.visitNo == visitNo) {
            val lastFollowUpDate = parseDbDate(lastFollowUp.followUpDate) ?: treatmentDate
            cal.time = lastFollowUpDate

        } else {
            cal.time = treatmentDate
        }
        cal.add(Calendar.MONTH, 1)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val isFutureMonth =
            cal.get(Calendar.YEAR) > todayCal.get(Calendar.YEAR) ||
                    (cal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
                            cal.get(Calendar.MONTH) > todayCal.get(Calendar.MONTH))

        if (isFutureMonth) {

            cal.time = todayCal.time
            cal.set(Calendar.DAY_OF_MONTH, 1)
        }

        val nextDate =
            SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(cal.time)

        return nextDate
    }


    private fun parseDbDate(dateStr: String?): Date? {
        if (dateStr.isNullOrBlank()) return null
        return try { SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).parse(dateStr) } catch (_: Exception) { null }
    }

    private fun parseUiDate(dateStr: String?): Date? {
        if (dateStr.isNullOrBlank()) return null
        return try { SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).parse(dateStr) } catch (_: Exception) { null }
    }



    private fun formatDateForSave(input: String?): String {
        val date = parseUiDate(input) ?: return ""
        return SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(date)
    }

    fun loadFormSchema(benId: Long) {
        viewModelScope.launch {
            if (isGcForm) {
                _gcVisitHistory.value = loadGcFollowUp(benId)
            } else if (isTbForm) {
                _tbVisitHistory.value = tbReferralFollowUpRepository.getVisits(benId)
            } else {
                loadVisitHistoryInternal(benId)
//                resolveNextVisitNumbers()
//                resolveTreatmentSavedFlag()
                // FLW-1281: visits are counted per referral; the wire numbers are worked out on save
                prepareNcd(benId)
            }

            val schemaDto = repository.getSavedSchema(activeFormId)?.let { FormSchemaDto.fromJson(it.schemaJson) }
                ?: repository.getFormSchema(activeFormId) ?: return@launch

            if (isReferralFollowUpForm) {
                Log.e("isComing","TbForm")

                schemaDto.sections.forEach { section ->
                    section.fields.forEach { field ->
                        when (field.fieldId) {

                            "referred_on_date" -> {
                                field.value = getReferredDateForUi()
                                field.isEditable = false
                                field.visible = false
                            }
                            "follow_up_date" -> {
                                field.isEditable = !isViewMode
                            }
                            else -> field.isEditable = !isViewMode
                        }
                    }
                }

                val lastFieldsJson = if (isGcForm) {
                    _gcVisitHistory.value.maxByOrNull { it.followUpDate }?.fieldsJson
                } else {
                    _tbVisitHistory.value.maxByOrNull { it.followUpDate }?.fieldsJson
                }
                isTbFormAlreadyFilled = lastFieldsJson != null
                lastFieldsJson?.let { fieldsJson ->
                    val savedFields = JSONObject(fieldsJson)
                    schemaDto.sections.forEach { section ->
                        section.fields.forEach { field ->
                            if (savedFields.has(field.fieldId)) {
                                val savedValue = savedFields.opt(field.fieldId)
                                field.value = when {
                                    savedValue == JSONObject.NULL -> null
                                    savedValue is org.json.JSONArray -> (0 until savedValue.length()).map { index ->
                                        savedValue.opt(index).takeUnless { it == JSONObject.NULL }
                                    }
                                    else -> savedValue
                                }
                                if (field.fieldId == "referred_on_date" || field.fieldId == "follow_up_date") {
                                    field.value = formatTbDateForUi(field.value?.toString()) ?: field.value
                                }
                            }
                            if (field.fieldId == "referred_on_date") {
                                field.value = getReferredDateForUi()
                            }
                            field.isEditable = !isViewMode && !isTbFormAlreadyFilled
                        }
                    }
                }

            }
            // FLW-1281: NCD form set up by buildNcdSchema (flat Visit-n per referral, Normal / Cancer rules)
//            else {
//                schemaDto.sections.forEach { section ->
//                    section.fields.forEach { field ->
//                        when (field.fieldId) {
//                            "visit_label" -> {
//                                field.value = "Visit-$visitNo"
//                                field.isEditable = false
//                                field.visible = true
//                            }
//                            "follow_up_no" -> field.value = followUpNo.toString()
//                            "follow_up_date" -> {
//                                field.visible = isFollowUpMode && isTreatmentSavedInDb
//                                field.isEditable = field.visible && !isViewMode
//                                if (isFollowUpMode && isTreatmentSavedInDb) {
//                                    val lastFollowUp = getLastFollowUp()
//                                    val lastFollowUpStr = lastFollowUp?.followUpDate ?: getLastMainVisit()?.treatmentStartDate ?: "null"
//                                    val nextFollowUp = getNextFollowUpMinDate()
////                                field.value = nextFollowUp
//                                    field.value = null
//                                }
//                            }
//                            else -> {
//                                field.visible = true
//                                field.isEditable = !isViewMode
//                            }
//                        }
//                    }
//                }

//                if (isFollowUpMode) {
//                    getLastMainVisit()?.let { visit ->
//                        val storedFields = JSONObject(visit.formDataJson).optJSONObject("fields") ?: JSONObject()
//                        schemaDto.sections.forEach { section ->
//                            section.fields.forEach { field ->
//                                when (field.fieldId) {
//                                    "diagnosis" -> {
//                                        val diagValue = storedFields.opt("diagnosis")
//                                        field.value = when (diagValue) {
//                                            is org.json.JSONArray -> (0 until diagValue.length()).map { diagValue.getString(it) }
//                                            is String -> diagValue.split(",").map { it.trim() }
//                                            else -> emptyList<String>()
//                                        }
//                                        field.isEditable = false
//                                    }
//                                    "treatment_start_date" -> {
//                                        field.value = storedFields.optString(field.fieldId)
//                                        field.isEditable = false
//                                    }
//                                }
//                            }
//                        }
//                    }
//                }
//            }

            if (isGcForm) applyGcConditionalVisibility(schemaDto.sections.flatMap { it.fields })

//            _schema.value = schemaDto
            _schema.value = if (isNcdForm) buildNcdSchema(schemaDto) else schemaDto
        }
    }

    /* ---------------- FLW-1281: NCD referral follow-up ---------------- */

    /** NCD follow-up record shown read-only (VIEW in the visits sheet); -1 for a new visit. */
    val followUpRecordId: Int = NCDReferalFormFragmentArgs.fromSavedStateHandle(savedStateHandle).followUpRecordId

    /** CBAC NCD referral follow-up (CDTF_001); TB and General Check-up use the referral follow-up form. */
    val isNcdForm: Boolean get() = !isReferralFollowUpForm

    /** Localized labels for the NCD form, set by the fragment (the cached server schema may be in another language). */
    data class NcdText(
        val statusLabel: String,
        val statusOptionLabels: Map<String, String>,
        val cancerTypeLabel: String,
        val cancerTypeOptionLabels: Map<String, String>,
        val ncdCardLabel: String
    )

    var ncdText: NcdText? = null

    data class NcdError(val fieldId: String, val resId: Int, val formatArgs: List<Any> = emptyList())

    private var ncdReferralKey: Pair<String, Int> = referReason to monthKey(referredDate)
    private var ncdVisits: List<NCDReferalFormResponseJsonEntity> = emptyList()
    private var ncdViewRecord: NCDReferalFormResponseJsonEntity? = null

    /** Treatment start date (dd-MM-yyyy) carried forward from an earlier visit of this referral. */
    private var ncdCarriedTreatmentDate: String? = null

    /** Follow-up date (dd-MM-yyyy) of the previous visit of this referral: a new visit can't be earlier. */
    private var ncdPreviousFollowUpDate: String? = null

    /** FLW-1281 QA: the beneficiary's gender decides the Type of cancer options. */
    private var ncdBenGender: Gender? = null

    /** A saved visit is opened: everything read-only, no submit. */
    val isNcdReadOnly: Boolean get() = isViewMode || ncdViewRecord != null

    private suspend fun prepareNcd(benId: Long) {
        val allRecords = _visitHistory.value
        val ncdReferrals = repository.getReferralsOfBen(benId)
            .filter { NcdFollowUpRules.isNcdReferral(it, context) }
        val referral = ncdReferrals.firstOrNull { NcdFollowUpRules.referralKeyOf(it) == ncdReferralKey }
            ?: ReferalCache(
                benId = benId,
                referralReason = referReason,
                revisitDate = referredDate,
                syncState = SyncState.SYNCED
            )
        ncdReferralKey = NcdFollowUpRules.referralKeyOf(referral)
        ncdVisits = NcdFollowUpRules.visitsOf(
            referral,
            allRecords,
            ncdReferrals.ifEmpty { listOf(referral) }
        )
        ncdViewRecord = followUpRecordId.takeIf { it > 0 }?.let { id ->
            allRecords.firstOrNull { it.id == id } ?: repository.getFormResponseById(id)
        }
        val viewIndex = ncdViewRecord?.let { record -> ncdVisits.indexOfFirst { it.id == record.id } } ?: -1
        visitNo = when {
            ncdViewRecord == null -> ncdVisits.size + 1
            viewIndex >= 0 -> viewIndex + 1
            else -> 1
        }
        val earlierVisits = if (ncdViewRecord != null) ncdVisits.take(viewIndex.coerceAtLeast(0)) else ncdVisits
        ncdCarriedTreatmentDate = earlierVisits.firstNotNullOfOrNull { dbDateToUi(it.treatmentStartDate) }
        ncdPreviousFollowUpDate = earlierVisits.mapNotNull { parseDbDateStrict(it.followUpDate) }
            .maxOrNull()?.let { uiDateFormat().format(it) }
        ncdBenGender = benRepo.getBenFromId(benId)?.gender
    }

    private fun uiDateFormat() = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)

    private fun dbDateToUi(value: String?): String? = parseDbDateStrict(value)?.let { uiDateFormat().format(it) }

    /** A saved date in either format as dd-MM-yyyy. */
    private fun anyDateToUi(value: String?): String? =
        parseUiDateStrict(value)?.let { uiDateFormat().format(it) } ?: dbDateToUi(value)

    /** Status values of a field value: a JSON array, a collection or a comma-separated string. */
    private fun statusList(value: Any?): List<String> = when (value) {
        is org.json.JSONArray -> (0 until value.length()).mapNotNull { value.optString(it).takeIf { s -> s.isNotBlank() } }
        is Collection<*> -> value.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
        is String -> value.split(",").map { it.trim() }.filter { it.isNotBlank() }
        else -> emptyList()
    }.distinct()

    /** Statuses carried to the next visit; older values ("Hypertension" etc.) are mapped to the current options. */
    private fun prefillStatus(record: NCDReferalFormResponseJsonEntity): List<String> {
        val saved = statusList(NcdFollowUpRules.fieldValue(record, NcdFollowUpRules.FIELD_STATUS))
            .ifEmpty { NcdFollowUpRules.statusValues(record) }
        return saved.mapNotNull { value ->
            NcdFollowUpRules.STATUS_VALUES.firstOrNull { it.equals(value, ignoreCase = true) }
                ?: when {
                    value.contains("hypertension", ignoreCase = true) || value.equals("HTN", ignoreCase = true) -> NcdFollowUpRules.STATUS_HTN
                    value.contains("diabetes", ignoreCase = true) || value.equals("DM", ignoreCase = true) -> NcdFollowUpRules.STATUS_DM
                    value.contains("cancer", ignoreCase = true) -> NcdFollowUpRules.STATUS_CANCER
                    else -> null
                }
        }.filter { it != NcdFollowUpRules.STATUS_NORMAL }.distinct()
    }

    /** Earliest follow-up date: the treatment start date, or the previous visit's follow-up date if later. */
//    private fun followUpMinDate(treatmentDate: String?): String? =
//        listOfNotNull(parseUiDateStrict(treatmentDate), parseUiDateStrict(ncdPreviousFollowUpDate))
//            .maxOrNull()?.let { uiDateFormat().format(it) }
    // FLW-1281 QA: a later visit can't share the previous visit's date - it starts the day after it
    private fun followUpMinDate(treatmentDate: String?): String? =
        listOfNotNull(parseUiDateStrict(treatmentDate), dayAfter(parseUiDateStrict(ncdPreviousFollowUpDate)))
            .maxOrNull()?.let { uiDateFormat().format(it) }

    private fun dayAfter(date: Date?): Date? =
        date?.let { Calendar.getInstance().apply { time = it; add(Calendar.DAY_OF_MONTH, 1) }.time }

    private fun buildNcdSchema(dto: FormSchemaDto): FormSchemaDto {
        val viewRecord = ncdViewRecord
        val readOnly = isNcdReadOnly
        val saved: JSONObject? = viewRecord?.let {
            runCatching { JSONObject(it.formDataJson).optJSONObject("fields") }.getOrNull()
        }
        fun savedValue(fieldId: String): Any? = saved?.opt(fieldId)?.takeUnless { it == JSONObject.NULL }
        val lastVisit = if (viewRecord == null) ncdVisits.lastOrNull() else null

        val sections = dto.sections.map { section ->
            val fields = mutableListOf<FormFieldDto>()
            section.fields.forEach { field ->
                when {
                    field.fieldId == NcdFollowUpRules.FIELD_VISIT_LABEL ->
                        fields += field.copy(value = "Visit-$visitNo", isEditable = false, visible = true)

                    // internal: the wire follow-up number, worked out on save
                    field.fieldId == NcdFollowUpRules.FIELD_FOLLOW_UP_NO ->
                        fields += field.copy(visible = false, isEditable = false)

                    field.fieldId == NcdFollowUpRules.FIELD_STATUS -> {
                        val status = when {
                            viewRecord != null -> statusList(savedValue(field.fieldId))
                                .ifEmpty { NcdFollowUpRules.statusValues(viewRecord) }
                            lastVisit != null -> prefillStatus(lastVisit)
                            else -> emptyList()
                        }
                        // values saved before FLW-1281 that are not options any more are still shown when viewing
                        val extraOptions = status.filter { it !in NcdFollowUpRules.STATUS_VALUES }
                        fields += field.copy(
                            label = "Follow up status",
                            required = true,
                            options = (NcdFollowUpRules.STATUS_VALUES + extraOptions).map { OptionItem(label = it, value = it) },
                            value = status,
                            isEditable = !readOnly,
                            visible = true
                        )
//                        val cancerType = if (viewRecord != null) savedValue(NcdFollowUpRules.FIELD_CANCER_TYPE)?.toString()
//                        else lastVisit?.let { NcdFollowUpRules.fieldValue(it, NcdFollowUpRules.FIELD_CANCER_TYPE)?.toString() }
                        // FLW-1281 QA: options by gender; a carried type that isn't offered any more is dropped,
                        // a saved one is still shown when viewing
                        val cancerTypes = NcdFollowUpRules.cancerTypesFor(ncdBenGender)
                        val cancerType = if (viewRecord != null) savedValue(NcdFollowUpRules.FIELD_CANCER_TYPE)?.toString()
                        else lastVisit?.let { NcdFollowUpRules.fieldValue(it, NcdFollowUpRules.FIELD_CANCER_TYPE)?.toString() }
                            ?.takeIf { it in cancerTypes }
                        val cancerOptions = cancerTypes + listOfNotNull(
                            cancerType?.takeIf { it.isNotBlank() && it !in cancerTypes }
                        )
                        fields += FormFieldDto(
                            fieldId = NcdFollowUpRules.FIELD_CANCER_TYPE,
                            label = "Type of cancer",
                            type = "dropdown",
//                            options = NcdFollowUpRules.CANCER_TYPE_VALUES.map { OptionItem(label = it, value = it) },
                            options = cancerOptions.map { OptionItem(label = it, value = it) },
                            required = true,
                            value = cancerType?.takeIf { it.isNotBlank() },
                            isEditable = !readOnly
                        )
                    }

                    field.fieldId == NcdFollowUpRules.FIELD_TREATMENT_DATE -> {
                        val carried = ncdCarriedTreatmentDate
                        val value = if (viewRecord != null) {
                            anyDateToUi(savedValue(field.fieldId)?.toString()) ?: dbDateToUi(viewRecord.treatmentStartDate)
                        } else carried
                        fields += field.copy(
                            required = true,
                            value = value,
                            isEditable = !readOnly && carried == null,
                            // a carried date is read-only and may be older than this referral: not re-validated
                            validation = (field.validation ?: FieldValidationDto()).copy(
                                minDate = if (carried == null) getReferredDateForUi() else null,
                                maxDate = "today"
                            )
                        )
                    }

                    field.fieldId == NcdFollowUpRules.FIELD_FOLLOW_UP_DATE -> {
                        val value = if (viewRecord != null) {
                            anyDateToUi(savedValue(field.fieldId)?.toString()) ?: dbDateToUi(viewRecord.followUpDate)
                        } else null
                        fields += field.copy(
                            required = true,
                            value = value,
                            visible = true,
                            isEditable = !readOnly,
                            validation = (field.validation ?: FieldValidationDto()).copy(maxDate = "today")
                        )
                    }

                    // NCD Card upload: same field id and storage key, label set in getVisibleFields
                    field.type == "image" -> fields += field.copy(
                        label = "NCD Card",
                        value = if (viewRecord != null) savedValue(field.fieldId) else field.value,
                        isEditable = !readOnly
                    )

                    else -> fields += field.copy(
                        value = if (viewRecord != null) savedValue(field.fieldId) else field.value,
                        isEditable = !readOnly
                    )
                }
            }
            section.copy(fields = fields)
        }
        return applyNcdRules(dto.copy(sections = sections))
    }

    /**
     * Normal clears and hides everything else; Cancer shows Type of cancer; the follow-up date
     * can't be before the treatment start date (or the previous visit's follow-up date).
     */
    private fun applyNcdRules(dto: FormSchemaDto): FormSchemaDto {
        val allFields = dto.sections.flatMap { it.fields }
        val status = statusList(allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_STATUS }?.value)
        val isNormal = NcdFollowUpRules.STATUS_NORMAL in status
        val showCancerType = !isNormal && NcdFollowUpRules.STATUS_CANCER in status
        val treatmentField = allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_TREATMENT_DATE }
        val treatmentValue = when {
            isNormal -> null
            else -> treatmentField?.value?.toString()?.takeIf { it.isNotBlank() } ?: ncdCarriedTreatmentDate
        }
        return dto.copy(sections = dto.sections.map { section ->
            section.copy(fields = section.fields.map { field ->
                when (field.fieldId) {
                    NcdFollowUpRules.FIELD_STATUS ->
                        field.copy(value = if (isNormal) listOf(NcdFollowUpRules.STATUS_NORMAL) else status)
                    NcdFollowUpRules.FIELD_CANCER_TYPE ->
                        field.copy(visible = showCancerType, value = if (showCancerType) field.value else null)
                    NcdFollowUpRules.FIELD_TREATMENT_DATE ->
                        field.copy(visible = !isNormal, value = treatmentValue)
                    NcdFollowUpRules.FIELD_FOLLOW_UP_DATE -> field.copy(
                        visible = !isNormal,
                        value = if (isNormal) null else field.value,
                        validation = (field.validation ?: FieldValidationDto()).copy(
                            minDate = followUpMinDate(treatmentValue),
                            maxDate = "today"
                        )
                    )
                    else -> field
                }
            })
        })
    }

    /** NCD checks on submit, shown under each field (on top of the required-field checks). */
    fun getNcdErrors(): List<NcdError> {
        if (!isNcdForm || isNcdReadOnly) return emptyList()
        val allFields = _schema.value?.sections?.flatMap { it.fields } ?: return emptyList()
        val errors = mutableListOf<NcdError>()
        val now = Date()

        allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_STATUS }?.let { field ->
            if (statusList(field.value).isEmpty()) {
                errors += NcdError(field.fieldId, R.string.ncd_select_follow_up_status)
            }
        }
        allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_CANCER_TYPE && it.visible }?.let { field ->
            if (field.value?.toString().isNullOrBlank()) {
                errors += NcdError(field.fieldId, R.string.ncd_select_cancer_type)
            }
        }
        val treatmentField = allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_TREATMENT_DATE && it.visible }
        if (treatmentField != null && treatmentField.isEditable) {
            val minDate = parseUiDateStrict(getReferredDateForUi())
            val date = parseUiDateStrict(treatmentField.value?.toString())
            if (date == null || (minDate != null && date.before(minDate)) || date.after(now)) {
                errors += NcdError(
                    treatmentField.fieldId,
                    R.string.ncd_select_date_between,
                    listOf(getReferredDateForUi().orEmpty())
                )
            }
        }
        allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_FOLLOW_UP_DATE && it.visible }?.let { field ->
            val minText = followUpMinDate(treatmentField?.value?.toString())
            val minDate = parseUiDateStrict(minText)
            val date = parseUiDateStrict(field.value?.toString())
//            if (date == null || (minDate != null && date.before(minDate)) || date.after(now)) {
//                errors += NcdError(
//                    field.fieldId,
//                    R.string.ncd_select_date_between,
//                    listOf(minText ?: getReferredDateForUi().orEmpty())
//                )
//            }
            if (date == null || (minDate != null && date.before(minDate)) || date.after(now)) {
                // FLW-1281 QA: previous visit was today - no date is valid yet, say when the next one can be
                val resId = if (minDate != null && minDate.after(now)) R.string.ncd_next_visit_from
                else R.string.ncd_select_date_between
                errors += NcdError(
                    field.fieldId,
                    resId,
                    listOf(minText ?: getReferredDateForUi().orEmpty())
                )
            }
        }
        return errors
    }

    /**
     * Saves one visit of this referral. The record keeps the server's numbering (k-th record of the
     * beneficiary as visitNo = k / 7 + 1, followUpNo = k % 7) because the incentives depend on it.
     */
    private suspend fun saveNcdFollowUp(schema: FormSchemaDto, benId: Long, hhId: Long) {
        val allFields = schema.sections.flatMap { it.fields }
        val status = statusList(allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_STATUS }?.value)
            .sortedBy { value -> NcdFollowUpRules.STATUS_VALUES.indexOf(value).let { if (it < 0) Int.MAX_VALUE else it } }
        val isNormal = NcdFollowUpRules.STATUS_NORMAL in status

        val records = repository.getAllVisitsByBeneficiary(benId, activeFormId)
        val (wireVisitNo, wireFollowUpNo) = NcdFollowUpRules.wireNumbers(NcdFollowUpRules.nextIndex(records))

        val fieldsMap = allFields.filter { it.visible }.associate { field ->
            field.fieldId to when (field.fieldId) {
                NcdFollowUpRules.FIELD_VISIT_LABEL -> "Visit-$visitNo"
                NcdFollowUpRules.FIELD_STATUS -> status
                else -> field.value
            }
        }.toMutableMap()
        fieldsMap[NcdFollowUpRules.FIELD_FOLLOW_UP_NO] = wireFollowUpNo.toString()
        fieldsMap[NcdFollowUpRules.KEY_REFERRAL_REASON] = ncdReferralKey.first
        fieldsMap[NcdFollowUpRules.KEY_REFERRAL_MONTH] = ncdReferralKey.second
        fieldsMap[NcdFollowUpRules.KEY_SAVED_AT] = System.currentTimeMillis()

        val treatmentDate = if (isNormal) null
        else allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_TREATMENT_DATE }?.value?.toString()
        val followUpDate = if (isNormal) null
        else allFields.firstOrNull { it.fieldId == NcdFollowUpRules.FIELD_FOLLOW_UP_DATE }?.value?.toString()

        val wrappedJson = JSONObject().apply {
            put("visitNo", wireVisitNo)
            put("followUpNo", wireFollowUpNo)
            put("fields", JSONObject(fieldsMap as Map<*, *>))
        }

        repository.saveVisitOrFollowUp(
            benId = benId,
            hhId = hhId,
            visitNo = wireVisitNo,
            followUpNo = wireFollowUpNo,
            treatmentStartDate = formatDateForSave(treatmentDate),
            followUpDate = formatDateForSave(followUpDate).ifBlank { null },
            diagnosisList = status,
            formId = activeFormId,
            formJson = wrappedJson.toString(),
            version = schema.version
        )

        loadVisitHistoryInternal(benId)
        NCDFollowUpSyncWorker.enqueue(context)
    }

    private fun ncdLabel(field: FormFieldDto): String {
        val text = ncdText
        if (!isNcdForm || text == null) return field.label
        return when {
            field.fieldId == NcdFollowUpRules.FIELD_STATUS -> text.statusLabel
            field.fieldId == NcdFollowUpRules.FIELD_CANCER_TYPE -> text.cancerTypeLabel
            field.type == "image" -> text.ncdCardLabel
            else -> field.label
        }
    }

    private fun ncdOptions(field: FormFieldDto): List<OptionItem>? {
        val text = ncdText
        if (!isNcdForm || text == null) return null
        val labels = when (field.fieldId) {
            NcdFollowUpRules.FIELD_STATUS -> text.statusOptionLabels
            NcdFollowUpRules.FIELD_CANCER_TYPE -> text.cancerTypeOptionLabels
            else -> return null
        }
        return OptionItemParser.parse(field.options)?.map { option ->
            option.copy(label = labels[option.value] ?: option.label)
        }
    }

    /** GC follow-up: show a field only when its `conditional.dependsOn` field holds `expectedValue` (e.g. referred_to). */
    private fun applyGcConditionalVisibility(allFields: List<FormFieldDto>) {
        allFields.forEach { field ->
            val cond = field.conditional ?: return@forEach
            if (cond.dependsOn.isNullOrBlank()) return@forEach
            val dependsOnValue = allFields.find { it.fieldId == cond.dependsOn }?.value?.toString()
            field.visible = dependsOnValue.equals(cond.expectedValue, ignoreCase = true)
        }
    }


    fun updateFieldValue(fieldId: String, value: Any?) {
        val current = _schema.value ?: return

        val updatedSections = current.sections.map { section ->
            section.copy(
                fields = section.fields.map { field ->
                    if (field.fieldId == fieldId) field.copy(value = value, errorMessage = null)
                    else field
                }
            )
        }

        if (isGcForm) applyGcConditionalVisibility(updatedSections.flatMap { it.fields })

//        _schema.value = current.copy(sections = updatedSections)
        // FLW-1281: Normal / Cancer visibility and the follow-up date bounds follow every change
        _schema.value = current.copy(sections = updatedSections).let { if (isNcdForm) applyNcdRules(it) else it }
    }


    suspend fun saveFormResponses(benId: Long, hhId: Long) {
        val schema = _schema.value ?: return
        if (isGcForm) {
            saveGcFollowUp(schema, benId, hhId)
            return
        }
        if (isReferralFollowUpForm) {
            val fieldsMap = schema.sections.flatMap { it.fields }
                .filter { it.visible }
                .associate { it.fieldId to normalizeTbFieldValue(it.fieldId, it.value) }
                .toMutableMap()
            val referredOnDate = normalizeTbFieldValue(
                "referred_on_date",
                getReferredDateForUi()
            )?.toString().orEmpty()
            fieldsMap["referred_on_date"] = referredOnDate
            val followUpDate = fieldsMap["follow_up_date"]?.toString().orEmpty()
            if (followUpDate.isBlank()) return
            tbReferralFollowUpRepository.save(
                TBReferralFollowUpEntity(
                    benId = benId,
                    houseHoldId = hhId,
                    referredOnDate = referredOnDate,
                    followUpDate = followUpDate,
                    followUpStatus = fieldsMap["follow_up_status"]?.toString(),
                    fieldsJson = JSONObject(fieldsMap).toString()
                )
            )
            updateTbBeneficiaryStatus(benId, fieldsMap["follow_up_status"]?.toString())
            _tbVisitHistory.value = tbReferralFollowUpRepository.getVisits(benId)
            WorkerUtils.triggerAmritPushWorker(context)
            return
        }

        // FLW-1281: NCD follow-up saved per referral; the old Visit/Follow-up save below is kept for reference
        if (isNcdForm) {
            saveNcdFollowUp(schema, benId, hhId)
            return
        }

        resolveNextVisitNumbers()

        val fieldsMap = schema.sections.flatMap { it.fields }.associate { field ->
            val value = if (field.fieldId == "visit_label") "Visit-$visitNo" else field.value
            field.fieldId to value
        }

        val wrappedJson = JSONObject().apply {
            put("visitNo", visitNo)
            put("followUpNo", followUpNo)
            put("fields", JSONObject(fieldsMap))
        }

        val diagnosisList: List<String> = try {
            when (val diag = fieldsMap["diagnosis"]) {
                is Iterable<*> -> diag.filterNotNull().map { it.toString() }
                is String -> diag.split(",").map { it.trim() }
                is Map<*, *> -> diag.values.map { it.toString() }
                else -> emptyList()
            }
        } catch (e: Exception) { emptyList() }

        repository.saveVisitOrFollowUp(
            benId = benId,
            hhId = hhId,
            visitNo = visitNo,
            followUpNo = followUpNo,
            treatmentStartDate = formatDateForSave(fieldsMap["treatment_start_date"]?.toString()),
            followUpDate = if (isFollowUpMode && isTreatmentSavedInDb)
                formatDateForSave(fieldsMap["follow_up_date"]?.toString()) else null,
            diagnosisList = diagnosisList,
            formId = activeFormId,
            formJson = wrappedJson.toString(),
            version = schema.version
        )

        loadVisitHistoryInternal(benId)
        NCDFollowUpSyncWorker.enqueue(context)

    }

    /**
     * General Check-up follow-up: the server record holds only the form's own fields
     * (follow_up_date, followup_status, referred_to), with dates as yyyy-MM-dd.
     */
    private suspend fun saveGcFollowUp(schema: FormSchemaDto, benId: Long, hhId: Long) {
        val fieldsMap = schema.sections.flatMap { it.fields }
            .filter { it.visible }
            .associate { field ->
                field.fieldId to if (field.fieldId == GCReferralFollowUpRepository.FIELD_FOLLOW_UP_DATE) {
                    parseUiDate(field.value?.toString())?.let { toApiDate(it.time) } ?: field.value
                } else {
                    field.value
                }
            }
        val followUpDate = fieldsMap[GCReferralFollowUpRepository.FIELD_FOLLOW_UP_DATE]?.toString().orEmpty()
        if (followUpDate.isBlank()) return
        gcReferralFollowUpRepository.save(
            GCReferralFollowUpEntity(
                benId = benId,
                houseHoldId = hhId,
                referredOnDate = referredDate.takeIf { it > 0L }?.let { toApiDate(it) }.orEmpty(),
                followUpDate = followUpDate,
                followUpStatus = fieldsMap[GCReferralFollowUpRepository.FIELD_STATUS]?.toString(),
                fieldsJson = JSONObject(fieldsMap).toString(),
                referralReason = referReason,
                referralMonth = monthKey(referredDate)
            )
        )
        _gcVisitHistory.value = loadGcFollowUp(benId)
        WorkerUtils.triggerAmritPushWorker(context)
    }

    /** Only this card's referral: Cold and Fever referrals of one beneficiary each get their own follow-up. */
    private suspend fun loadGcFollowUp(benId: Long): List<GCReferralFollowUpEntity> = listOfNotNull(
        gcReferralFollowUpRepository.getForReferral(benId, referReason, monthKey(referredDate))
    )

    private suspend fun updateTbBeneficiaryStatus(benId: Long, selectedStatus: String?) {
        val status = selectedStatus.orEmpty().trim().uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9]+"), "_").trim('_')
        val isConfirmed = status.contains("DOTS") || status.contains("CONFIRMED")
        val isTptRecommendation = status.contains("TPT")
        val isNoTptRequired = status.contains("NO_TPT") || status.contains("NOT_REQUIRED")
        if (!isConfirmed && !isTptRecommendation && !isNoTptRequired) return

        val beneficiary = benRepo.getBenFromId(benId) ?: return
        val suspectedCase = tbRepo.getTBSuspected(benId)
            ?: if (isConfirmed) TBSuspectedCache(benId = beneficiary.beneficiaryId) else null
        suspectedCase?.let { suspected ->
            suspected.isConfirmed = isConfirmed
            suspected.isTBConfirmed = isConfirmed
            suspected.syncState = SyncState.UNSYNCED
            tbRepo.saveTBSuspected(suspected)
        }

        beneficiary.suspectedTb = "Yes"
        beneficiary.confirmedTb = if (isConfirmed) "Yes" else "No"
        if (beneficiary.processed != "N") beneficiary.processed = "U"
        beneficiary.syncState = SyncState.UNSYNCED
        benRepo.updateRecord(beneficiary)
    }

    private fun normalizeTbFieldValue(fieldId: String, value: Any?): Any? {
        if (value !is String || (fieldId != "referred_on_date" && fieldId != "follow_up_date")) return value
        val date = listOf("dd-MM-yyyy", "yyyy-MM-dd", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
            .firstNotNullOfOrNull { pattern ->
                try {
                    SimpleDateFormat(pattern, Locale.ENGLISH).apply { isLenient = false }.parse(value)
                } catch (_: Exception) { null }
            } ?: return value
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH).format(date)
    }

    private fun formatTbDateForUi(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val date = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd", "dd-MM-yyyy")
            .firstNotNullOfOrNull { pattern ->
                try {
                    SimpleDateFormat(pattern, Locale.ENGLISH).apply { isLenient = false }.parse(value)
                } catch (_: Exception) { null }
            } ?: return null
        return SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(date)
    }

    private fun getReferredDateForUi(): String? =
        referredDate.takeIf { it > 0L }?.let {
            SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(Date(it))
        }
    fun getVisibleFields(): List<FormField> {
        return _schema.value?.sections?.flatMap { section ->
            section.fields.filter { it.visible }.map { field ->

                val validation = field.validation?.let {
                    FieldValidation(
                        min = it.min,
                        max = it.max,
                        minDate = if (isReferralFollowUpForm && field.fieldId == "follow_up_date") {
                            getReferredDateForUi() ?: it.minDate
                        } else {
                            it.minDate
                        },
                        maxDate = it.maxDate,
                        maxLength = it.maxLength,
                        regex = it.regex,
                        errorMessage = it.errorMessage,
                        decimalPlaces = it.decimalPlaces,
                        maxSizeMB = it.maxSizeMB,
                        afterField = it.afterField,
                        beforeField = it.beforeField
                    )
                } ?: if (isReferralFollowUpForm && field.fieldId == "follow_up_date") {
                    FieldValidation(minDate = getReferredDateForUi())
                } else null

                FormField(
                    fieldId = field.fieldId,
//                    label = field.label,
                    label = ncdLabel(field),
                    type = field.type,
//                    options = OptionItemParser.parse(field.options),
                    options = ncdOptions(field) ?: OptionItemParser.parse(field.options),
                    isRequired = field.required,
                    placeholder = field.placeholder,
                    validation = validation,
                    visible = field.visible,
                    conditional = field.conditional
                        ?.takeIf { !it.dependsOn.isNullOrBlank() && !it.expectedValue.isNullOrBlank() }
                        ?.let { ConditionalLogic(it.dependsOn.orEmpty(), it.expectedValue.orEmpty()) },
//                    value = if (field.fieldId == "visit_label") field.value ?: "Visit-$visitNo" else field.value,
                    value = if (field.fieldId == "visit_label") {
                        "Visit-$visitNo"
                    } else {
                        field.value
                    },
                    isEditable = field.isEditable,
                    errorMessage = field.errorMessage
                )
            }
        } ?: emptyList()
    }

    fun enableFormEditing() {
        isViewMode = false
        val currentSchema = _schema.value ?: return
        currentSchema.sections.forEach { section ->
            section.fields.forEach { field ->
                field.isEditable = when {
                    isReferralFollowUpForm -> field.fieldId != "referred_on_date"
                    field.fieldId == "visit_label" -> false
                    field.fieldId == "follow_up_date" -> field.visible
                    isFollowUpMode && field.fieldId in setOf("diagnosis", "treatment_start_date") -> false
                    else -> true
                }
            }
        }
    }

    private fun parseUiDateStrict(dateStr: String?): Date? {
        if (dateStr.isNullOrBlank()) return null
        return try {
            SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).apply { isLenient = false }.parse(dateStr)
        } catch (e: Exception) {
            Log.d("FollowUpCheck", "Failed to parse UI date: $dateStr, ${e.message}")
            null
        }
    }
    private fun parseDbDateStrict(dateStr: String?): Date? {
        if (dateStr.isNullOrBlank()) return null
        return try {
            SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).apply { isLenient = false }.parse(dateStr)
        } catch (e: Exception) {
            null
        }
    }

    data class FollowUpDateError(val resId: Int, val formatArgs: List<Any> = emptyList(), val scrollIndex: Int = 0)

    fun getFollowUpDateErrorFromUI(): FollowUpDateError? {
        if (isReferralFollowUpForm) return null
        val fields = getVisibleFields()
        val followUpField = fields.firstOrNull { it.fieldId == "follow_up_date" } ?: return null
        val followUpDateStr = followUpField.value as? String
        val followUpDate = parseUiDateStrict(followUpDateStr)
            ?: return FollowUpDateError(R.string.follow_up_date_required_or_invalid)


        val lastMain = getLastMainVisit() ?: return FollowUpDateError(R.string.main_visit_not_found, scrollIndex = -1)
        val treatmentDate = parseDbDateStrict(lastMain.treatmentStartDate)
            ?: return FollowUpDateError(R.string.invalid_treatment_date_in_db, scrollIndex = -1)
        val currentVisitFollowUps = _visitHistory.value
            .filter { it.visitNo == visitNo && it.followUpNo >= 1 }
            .sortedBy { it.followUpNo }

        if (currentVisitFollowUps.isEmpty()) {
            if (!followUpDate.after(treatmentDate)) {
                return FollowUpDateError(R.string.follow_up_must_be_after_treatment, listOf(lastMain.treatmentStartDate ?: ""))
            }
        } else {
            val lastFollowUp = currentVisitFollowUps.last()
            val lastFollowCal = Calendar.getInstance().apply { time = parseDbDateStrict(lastFollowUp.followUpDate) ?: treatmentDate }

            val expectedMonth = (lastFollowCal.get(Calendar.MONTH) + 1) % 12
            val expectedYear = if (lastFollowCal.get(Calendar.MONTH) == Calendar.DECEMBER) lastFollowCal.get(Calendar.YEAR) + 1 else lastFollowCal.get(Calendar.YEAR)

            val followCal = Calendar.getInstance().apply { time = followUpDate }
            if (followCal.get(Calendar.MONTH) != expectedMonth || followCal.get(Calendar.YEAR) != expectedYear) {
                return FollowUpDateError(R.string.follow_up_must_be_next_month)
            }
        }

        val today = Calendar.getInstance()
        val followCal = Calendar.getInstance().apply { time = followUpDate }
        val isFutureMonth = followCal.get(Calendar.YEAR) > today.get(Calendar.YEAR) ||
                (followCal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                        followCal.get(Calendar.MONTH) > today.get(Calendar.MONTH))
        if (isFutureMonth) return FollowUpDateError(R.string.follow_up_cannot_be_future_month)

        return null
    }
}
