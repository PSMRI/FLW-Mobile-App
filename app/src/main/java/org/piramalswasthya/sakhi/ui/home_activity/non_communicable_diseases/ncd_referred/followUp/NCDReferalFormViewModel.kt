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
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.utils.HelperUtil.getLocalizedResources
import org.piramalswasthya.sakhi.configuration.dynamicDataSet.ConditionalLogic
import org.piramalswasthya.sakhi.configuration.dynamicDataSet.FieldValidation
import org.piramalswasthya.sakhi.configuration.dynamicDataSet.FormField
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSchemaDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormFieldDto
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
        get() = referReason.equals("TB Screening Form", ignoreCase = true) ||
                referReason.equals("TB Suspected", ignoreCase = true) ||
                Languages.entries.any { language ->
                    val resources = getLocalizedResources(context, language)
                    listOf(
                        R.string.tb_suspected_form,
                        R.string.suspected_tb_case,
                        R.string.tb_screening_form
                    ).any { reasonId ->
                        referReason.equals(resources.getString(reasonId), ignoreCase = true)
                    }
                }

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
                resolveNextVisitNumbers()
                resolveTreatmentSavedFlag()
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

            } else {
                schemaDto.sections.forEach { section ->
                    section.fields.forEach { field ->
                        when (field.fieldId) {
                            "visit_label" -> {
                                field.value = "Visit-$visitNo"
                                field.isEditable = false
                                field.visible = true
                            }
                            "follow_up_no" -> field.value = followUpNo.toString()
                            "follow_up_date" -> {
                                field.visible = isFollowUpMode && isTreatmentSavedInDb
                                field.isEditable = field.visible && !isViewMode
                                if (isFollowUpMode && isTreatmentSavedInDb) {
                                    val lastFollowUp = getLastFollowUp()
                                    val lastFollowUpStr = lastFollowUp?.followUpDate ?: getLastMainVisit()?.treatmentStartDate ?: "null"
                                    val nextFollowUp = getNextFollowUpMinDate()
//                                field.value = nextFollowUp
                                    field.value = null
                                }
                            }
                            else -> {
                                field.visible = true
                                field.isEditable = !isViewMode
                            }
                        }
                    }
                }

                if (isFollowUpMode) {
                    getLastMainVisit()?.let { visit ->
                        val storedFields = JSONObject(visit.formDataJson).optJSONObject("fields") ?: JSONObject()
                        schemaDto.sections.forEach { section ->
                            section.fields.forEach { field ->
                                when (field.fieldId) {
                                    "diagnosis" -> {
                                        val diagValue = storedFields.opt("diagnosis")
                                        field.value = when (diagValue) {
                                            is org.json.JSONArray -> (0 until diagValue.length()).map { diagValue.getString(it) }
                                            is String -> diagValue.split(",").map { it.trim() }
                                            else -> emptyList<String>()
                                        }
                                        field.isEditable = false
                                    }
                                    "treatment_start_date" -> {
                                        field.value = storedFields.optString(field.fieldId)
                                        field.isEditable = false
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isGcForm) applyGcConditionalVisibility(schemaDto.sections.flatMap { it.fields })

            _schema.value = schemaDto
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

        _schema.value = current.copy(sections = updatedSections)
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
                    label = field.label,
                    type = field.type,
                    options = OptionItemParser.parse(field.options),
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
