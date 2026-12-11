package org.piramalswasthya.sakhi.configuration

import android.content.Context
import android.net.Uri
import org.piramalswasthya.sakhi.BuildConfig
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.helpers.Konstants
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.helpers.getWeeksOfPregnancy
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.FormElement
import org.piramalswasthya.sakhi.model.InputType
import org.piramalswasthya.sakhi.model.InputType.DROPDOWN
import org.piramalswasthya.sakhi.model.InputType.EDIT_TEXT
import org.piramalswasthya.sakhi.model.PregnantWomanAncCache
import org.piramalswasthya.sakhi.model.PregnantWomanRegistrationCache
import org.piramalswasthya.sakhi.utils.Log
import java.util.concurrent.TimeUnit
import kotlin.math.min

class PregnantWomanAncVisitDataset(
    context: Context, currentLanguage: Languages
) : Dataset(context, currentLanguage) {

    private var lastAncVisitDate: Long = 0L
    // FLW-1254 QA: set when a legacy visit is restored with anyHighRisk = 1 but HRP not confirmed
    private var legacyAnyHighRisk = false

    private lateinit var regis: PregnantWomanRegistrationCache

    private val ancDate = FormElement(
        id = 1,
        inputType = InputType.DATE_PICKER,
        title = resources.getString(R.string.anc_date),
        required = true,
        hasDependants = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_anc_date,
        showDrawable = true
    )
    private val placeOfAnc = FormElement(
        id = 45,
        inputType = InputType.DROPDOWN,
        title = resources.getString(R.string.place_of_anc),
        arrayId = R.array.place_of_anc_array,
        entries = resources.getStringArray(R.array.place_of_anc_array),
        required = true,
        hasDependants = true,
    )

    private val weekOfPregnancy = FormElement(
        id = 2,
        inputType = InputType.TEXT_VIEW_PAIR,
        title = resources.getString(R.string.weeks_of_pregnancy),
        required = false,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
        secondaryTitle = resources.getString(R.string.days_of_pregnancy),
    )

    private val ancVisit = FormElement(
        id = 3,
        inputType = InputType.DROPDOWN,
        title = resources.getString(R.string.anc_period),
        required = true,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val isAborted = FormElement(
        id = 4,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.abortion_if_any),
        arrayId = R.array.anc_confirmation_array1,
        entries = resources.getStringArray(R.array.anc_confirmation_array1),
        required = false,
        hasDependants = true,
    )
    private val abortionType = FormElement(
        id = 5,
        inputType = InputType.DROPDOWN,
        title = resources.getString(R.string.abortion_type),
        arrayId = R.array.anc_abortion_type_array,
        entries = resources.getStringArray(R.array.anc_abortion_type_array),
        required = true,
        hasDependants = true,
    )



    private val placeOfDeath = FormElement(
        id = 42,
        inputType = DROPDOWN,
        title = resources.getString(R.string.place_of_death),
        arrayId = R.array.death_place_array,
        entries = resources.getStringArray(R.array.death_place_array),
        required = true,
    )
    private val otherPlaceOfDeath = FormElement(
        id = 43,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.other_place_of_death),
        required = true,
        hasDependants = true,
    )


    private val abortionFacility = FormElement(
        id = 6,
        inputType = InputType.DROPDOWN,
        title = resources.getString(R.string.facility_place_of_abortion),
        arrayId = R.array.abortion_place_array,
        entries = resources.getStringArray(R.array.abortion_place_array),
        required = true,
        hasDependants = true,
    )
    private val abortionDate = FormElement(
        id = 7,
        inputType = InputType.DATE_PICKER,
        title = resources.getString(R.string.abortion_date),
        required = true,
        max = System.currentTimeMillis(),
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )

    private val weight = FormElement(
        id = 8,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.weight_of_pw_kg),
        arrayId = -1,
        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_NORMAL,
        etMaxLength = 3,
        required = false,
        min = 30,
        max = 200,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_pw_weight,
    )
    private val bp = FormElement(
        id = 9,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.bp_of_pw),
//        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_NORMAL,
        etMaxLength = 7,
        required = true,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_blood_pressure,
    )
//    private val bpDiastolic = FormElement(
//        id = 10,
//        inputType = InputType.EDIT_TEXT,
//        title = "BP of PW (mm Hg) – Diastolic",
//        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_NORMAL,
//        etMaxLength = 3,
//        required = false,
//        min = 30,
//        max = 200
//    )
//    private val bpSystolicReq = FormElement(
//        id = 119,
//        inputType = InputType.EDIT_TEXT,
//        title = "BP of PW (mm Hg) – Systolic",
//        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_NORMAL,
//        etMaxLength = 3,
//        required = true,
//        min = 50,
//        max = 300
//    )
//    private val bpDiastolicReq = FormElement(
//        id = 120,
//        inputType = InputType.EDIT_TEXT,
//        title = "BP of PW (mm Hg) – Diastolic",
//        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_NORMAL,
//        etMaxLength = 3,
//        required = true,
//        min = 30,
//        max = 200
//    )

    private val pulseRate = FormElement(
        id = 11,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.pulse_rate_bpm),
        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL,
        etMaxLength = 3,
        minDecimal = 40.0,
        maxDecimal = 200.0,
        required = false,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_pulse_rate,
    )


    private val hb = FormElement(
        id = 12,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.hb_gm_dl),
        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL,
        etMaxLength = 4,
        minDecimal = 2.0,
        maxDecimal = 15.0,
        required = true,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_blood_test,
    )

    private val fundalHeight = FormElement(
        id = 13,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.fundal_height_uterus),
        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_NORMAL,
        etMaxLength = 2,
        min = 1,
        max = 99,
        required = false,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_fundal_height,
    )
    private val urineAlbumin = FormElement(
        id = 14,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.urine_albumin),
        arrayId = R.array.anc_urine_albumin_array,
        entries = resources.getStringArray(R.array.anc_urine_albumin_array),
        required = false,
        showDrawable = true
    )
    private val randomBloodSugarTest = FormElement(
        id = 15,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.random_blood_sugar_test),
        arrayId = R.array.anc_random_blood_sugar_test_array,
        entries = resources.getStringArray(R.array.anc_random_blood_sugar_test_array),
        required = false,
        showDrawable = true
    )
    private val dateOfTTOrTd1 = FormElement(
        id = 16,
        inputType = InputType.DATE_PICKER,
        title = resources.getString(R.string.date_td_tt_1st_dose),
        required = false,
        hasDependants = true,
        max = System.currentTimeMillis(),
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val dateOfTTOrTd2 = FormElement(
        id = 17,
        inputType = InputType.DATE_PICKER,
        title = resources.getString(R.string.date_td_tt_2nd_dose),
        required = false,
        max = System.currentTimeMillis(),
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val dateOfTTOrTdBooster = FormElement(
        id = 18,
        inputType = InputType.DATE_PICKER,
        title = resources.getString(R.string.date_td_tt_booster_dose),
        required = false,
        hasDependants = true,

        max = System.currentTimeMillis(),
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val numFolicAcidTabGiven = FormElement(
        id = 19,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.no_of_folic_acid_tabs),
        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_NORMAL,
        etMaxLength = 2,
        required = false,
        min = 0,
        max = 60,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_tablets,
    )
    private val numIfaAcidTabGiven = FormElement(
        id = 20,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.no_of_ifa_tabs),
        etInputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_NORMAL,
        etMaxLength = 3,
        required = false,
        min = 0,
        max = 400,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_tablets,
    )
    private val anyHighRisk = FormElement(
        id = 21,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.any_high_risk_conditions),
        arrayId = R.array.anc_confirmation_array1,
        entries = resources.getStringArray(R.array.anc_confirmation_array1),
        required = false,
        hasDependants = true
    )
    private val highRiskCondition = FormElement(
        id = 22, inputType = InputType.DROPDOWN, title = resources.getString(R.string.high_risk_conditions),
        arrayId = R.array.anc_high_risk_array,
        entries = resources.getStringArray(R.array.anc_high_risk_array),
        required = false, hasDependants = true,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val otherHighRiskCondition = FormElement(
        id = 23,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.any_other_high_risk_conditions),
        required = true,
        showDrawable = true,
        etInputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val highRiskReferralFacility = FormElement(
        id = 24,
        inputType = InputType.DROPDOWN,
        title = resources.getString(R.string.referral_facility),
        arrayId = R.array.anc_referral_facility_array,
        entries = resources.getStringArray(R.array.anc_referral_facility_array),
        required = false,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_referral,
    )
    private val hrpConfirm = FormElement(
        id = 25, inputType = InputType.RADIO, title = resources.getString(R.string.is_hrp_confirmed),
        arrayId = R.array.anc_confirmation_array1,
        entries = resources.getStringArray(R.array.anc_confirmation_array1),
        required = false, hasDependants = true
    )
    private val hrpConfirmedBy = FormElement(
        id = 26,
        inputType = InputType.DROPDOWN,
        title = resources.getString(R.string.who_identified_hrp),
        arrayId = R.array.anc_confirmed_by_array,
        entries = resources.getStringArray(R.array.anc_confirmed_by_array),
        required = true,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val maternalDeath = FormElement(
        id = 27, inputType = InputType.RADIO,
        title = resources.getString(R.string.is_pw_currently_alive),
        arrayId = R.array.anc_alive_array,
        entries = resources.getStringArray(R.array.anc_alive_array),
        required = false, hasDependants = true
    )
    private val maternalDeathProbableCause = FormElement(
        id = 28,
        inputType = InputType.DROPDOWN,
        title = resources.getString(R.string.probable_cause_of_death),
        arrayId = R.array.anc_death_cause_array,
        entries = resources.getStringArray(R.array.anc_death_cause_array),
        required = true,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val otherMaternalDeathProbableCause = FormElement(
        id = 29,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.other_death_cause),
        required = true,
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )
    private val maternalDateOfDeath = FormElement(
        id = 30,
        inputType = InputType.DATE_PICKER,
        title = resources.getString(R.string.death_date),
        required = true,
        max = System.currentTimeMillis(),
        showDrawable = true,
        backgroundDrawable = R.drawable.ic_bg_circular,
        iconDrawableRes = R.drawable.ic_bmi,
    )

    private val deliveryDone = FormElement(
        id = 31,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.has_pw_delivered),
        arrayId = R.array.anc_confirmation_array,
        entries = resources.getStringArray(R.array.anc_confirmation_array),
        required = false,
    )

    private val headLine = FormElement(
        id = 34,
        inputType = InputType.HEADLINE,
        title = resources.getString(R.string.mcp_cards),
        headingLine = false,
        required = false,
    )
    private val fileUploadFront = FormElement(
        id = 31,
        inputType = InputType.FILE_UPLOAD,
        title = resources.getString(R.string.front_side),
        required = false,
    )

    private val fileUploadBack = FormElement(
        id = 32,
        inputType = InputType.FILE_UPLOAD,
        title = resources.getString(R.string.back_side),
        required = false,
    )

    private var toggleBp = false

    fun resetBpToggle() {
        toggleBp = false
    }

    fun triggerBpToggle() = toggleBp

    fun getIndexOfMCPCardFrontPath() = getIndexById(fileUploadFront.id)
    fun getIndexOfMCPCardBackPath() = getIndexById(fileUploadBack.id)
    suspend fun setUpPage(
        visitNumber: Int,
        ben: BenRegCache?,
        regis: PregnantWomanRegistrationCache,
        lastAnc: PregnantWomanAncCache?,
        isFromPmsma: Boolean,
        saved: PregnantWomanAncCache?,
    ) {
        this.regis = regis
        val list = mutableListOf(
            ancDate,
            maternalDeath,
            placeOfAnc,
            weekOfPregnancy,
            ancVisit,
//            isAborted,

            weight,
            bp,
//            pulseRate,
            hb,
//            fundalHeight,
//            urineAlbumin,
//            randomBloodSugarTest,
            dateOfTTOrTd1,
            dateOfTTOrTd2,
            dateOfTTOrTdBooster,
            numFolicAcidTabGiven,
            numIfaAcidTabGiven,
            // FLW-1254: "Any high risk conditions?" removed; High Risk Conditions nested under "Is HRP Confirmed?"
//            anyHighRisk,
//            highRiskReferralFacility,
//            hrpConfirm,
            hrpConfirm,
            highRiskReferralFacility,
            headLine,
            fileUploadFront,
            fileUploadBack,

            )

        if (BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)) {
            list.remove(fileUploadFront)
            list.remove(fileUploadBack)
            list.remove(headLine)
        }
        if (BuildConfig.FLAVOR.contains("xushrukha", ignoreCase = true)) {
            bp.required=true
            hb.required=true
        }
        else{
            bp.required=false
            hb.required=false
        }

        if (isFromPmsma) {
            placeOfAnc.value = placeOfAnc.entries?.get(3)
            placeOfAnc.inputType = InputType.TEXT_VIEW
            placeOfAnc.required = true
            placeOfAnc.isEnabled=false
        }

        abortionDate.min = regis.lmpDate + TimeUnit.DAYS.toMillis(5 * 7 + 1)
        dateOfTTOrTd1.min = abortionDate.min
        dateOfTTOrTdBooster.min = abortionDate.min
        abortionDate.max =
            minOf(System.currentTimeMillis(), regis.lmpDate + TimeUnit.DAYS.toMillis(21 * 7))
        dateOfTTOrTd1.max = abortionDate.max
        dateOfTTOrTd2.max = abortionDate.max
        dateOfTTOrTdBooster.max = abortionDate.max
        if (lastAnc == null)
            list.remove(dateOfTTOrTd2)
        setUpTdX()
        ben?.let {
            ancDate.min =
                regis.lmpDate + TimeUnit.DAYS.toMillis(7 * Konstants.minAnc1Week.toLong())
            ancVisit.entries = arrayOf("1", "2", "3", "4", "5", "6", "7", "8","9")
            lastAnc?.let { last ->
                ancDate.min = last.ancDate + TimeUnit.DAYS.toMillis(4 * 7)
                ancVisit.entries = arrayOf(2, 3, 4, 5, 6, 7, 8,9).filter {
                    it > last.visitNumber
                }.map { it.toString() }.toTypedArray()

                lastAncVisitDate = last.ancDate
            }
//            ancDate.max =
//                minOf(getEddFromLmp(regis.lmpDate), System.currentTimeMillis())

            /*This change is done to test working as per Madhava*/
            ancDate.max =
                minOf(getANCMaxFromLmp(regis.lmpDate), System.currentTimeMillis())

//          ancDate.value = getDateFromLong(ancDate.max!!)
            maternalDateOfDeath.min =
                maxOf(regis.lmpDate, lastAncVisitDate) + TimeUnit.DAYS.toMillis(1)
            maternalDateOfDeath.max =
                minOf(getEddFromLmp(regis.lmpDate), System.currentTimeMillis())

            isAborted.value = resources.getStringArray(R.array.yes_no)[1]
            maternalDeath.value = resources.getStringArray(R.array.yes_no)[0]

        }

//        ancDate.value = getDateFromLong(System.currentTimeMillis())
        if (saved == null) {
            weekOfPregnancy.value = ancDate.value?.let {
                val long = getLongFromDate(it)
                val weeks = getWeeksOfPregnancy(long, regis.lmpDate)
                if (weeks >= Konstants.minWeekToShowDelivered) {
                    list.add(list.indexOf(maternalDeath) + 1,deliveryDone)

                }
                if (weeks <= 12) {
                    list.remove(fundalHeight)
                    list.remove(numIfaAcidTabGiven)
                } else {
                    list.remove(numFolicAcidTabGiven)
                }
                weeks.toString()
            }
            weekOfPregnancy.secondaryValue =
                weekOfPregnancy.value?.toIntOrNull()?.let { (it * 7).toString() }
        }

        ancVisit.value = visitNumber.toString()

        saved?.let { savedAnc ->
            placeOfAnc.value = getLocalValueInArray(placeOfAnc.arrayId, savedAnc.placeOfAnc)
            val woP = getWeeksOfPregnancy(savedAnc.ancDate, regis.lmpDate)
            if (woP <= 12) {
                list.remove(fundalHeight)
                list.remove(numIfaAcidTabGiven)
            } else {
                list.remove(numFolicAcidTabGiven)
            }
            if (woP >= Konstants.minWeekToShowDelivered) {
                if (!list.contains(deliveryDone)) list.add(list.indexOf(maternalDeath) + 1,deliveryDone)
            }
            ancDate.value = getDateFromLong(savedAnc.ancDate)
            weekOfPregnancy.value = woP.toString()
            weekOfPregnancy.secondaryValue = (woP * 7).toString()
            fileUploadFront.value = savedAnc.frontFilePath
            fileUploadBack.value = savedAnc.backFilePath
            isAborted.value =
                if (savedAnc.isAborted) isAborted.entries!!.last() else isAborted.entries!!.first()
            if (savedAnc.isAborted) {
                abortionType.value =
                    getLocalValueInArray(abortionType.arrayId, savedAnc.abortionType)
                abortionFacility.value =
                    getLocalValueInArray(abortionFacility.arrayId, saved.abortionFacility)
                abortionDate.value = savedAnc.abortionDate?.let { getDateFromLong(it) }
                list.addAll(
                    list.indexOf(isAborted) + 1,
                    listOf(abortionType, abortionFacility, abortionDate)
                )
            }
            weight.value = savedAnc.weight?.toString()
            bp.value =
                if (savedAnc.bpSystolic == null || savedAnc.bpDiastolic == null) null else "${savedAnc.bpSystolic}/${savedAnc.bpDiastolic}"
//            bpDiastolic.value = savedAnc.bpDiastolic?.toString()
            pulseRate.value = savedAnc.pulseRate
            hb.value = savedAnc.hb?.toString()
            fundalHeight.value = savedAnc.fundalHeight?.toString()
            urineAlbumin.value = getLocalValueInArray(urineAlbumin.arrayId, saved.urineAlbumin)
            randomBloodSugarTest.value =
                getLocalValueInArray(randomBloodSugarTest.arrayId, saved.randomBloodSugarTest)
            dateOfTTOrTd1.value = regis.tt1?.let { getDateFromLong(it) }
            dateOfTTOrTd2.value = regis.tt2?.let { getDateFromLong(it) }
            dateOfTTOrTdBooster.value = regis.ttBooster?.let { getDateFromLong(it) }
            numFolicAcidTabGiven.value = savedAnc.numFolicAcidTabGiven.toString()
            numIfaAcidTabGiven.value = savedAnc.numIfaAcidTabGiven.toString()
            // FLW-1254: "Any high risk conditions?" removed; High Risk Conditions now restored under "Is HRP Confirmed?"
//            savedAnc.anyHighRisk?.let {
//                anyHighRisk.value =
//                    if (it) anyHighRisk.entries!!.last() else anyHighRisk.entries!!.first()
//                if (it) {
//                    highRiskCondition.value =
//                        getLocalValueInArray(highRiskCondition.arrayId, saved.highRisk)
//                    list.add(list.indexOf(anyHighRisk) + 1, highRiskCondition)
//                    if (highRiskCondition.value == highRiskCondition.entries!!.last()) {
//                        otherHighRiskCondition.value = savedAnc.otherHighRisk
//                        list.add(list.indexOf(highRiskCondition) + 1, otherHighRiskCondition)
//                    }
//                }
//            }

//            highRiskReferralFacility.value =
//                getLocalValueInArray(highRiskReferralFacility.arrayId, saved.referralFacility)
            // FLW-1254: map referral values saved with the old option list to the revised BRD list
            highRiskReferralFacility.value =
                getLocalValueInArray(
                    highRiskReferralFacility.arrayId,
                    mapLegacyReferralFacility(saved.referralFacility)
                )
            hrpConfirm.value =
                savedAnc.hrpConfirmed?.let { if (it) hrpConfirm.entries!!.last() else hrpConfirm.entries!!.first() }
            if (savedAnc.hrpConfirmed == true) {
                hrpConfirmedBy.value =
                    getLocalValueInArray(hrpConfirmedBy.arrayId, saved.hrpConfirmedBy)
                list.add(list.indexOf(hrpConfirm) + 1, hrpConfirmedBy)
                // FLW-1254: High Risk Conditions nested under "Is HRP Confirmed?" = Yes
                highRiskCondition.value =
                    getLocalValueInArray(highRiskCondition.arrayId, saved.highRisk)
                list.add(list.indexOf(hrpConfirmedBy) + 1, highRiskCondition)
                if (highRiskCondition.value == highRiskCondition.entries!!.last()) {
                    otherHighRiskCondition.value = savedAnc.otherHighRisk
                    list.add(list.indexOf(highRiskCondition) + 1, otherHighRiskCondition)
                }
            } else if (savedAnc.anyHighRisk == true && !saved.highRisk.isNullOrEmpty() && list.contains(hrpConfirm)) {
                // FLW-1254: legacy visit saved with old "Any high risk conditions? = Yes" but HRP not confirmed.
                // Such women stay on the HRP list (anyHighRisk = 1), so show the recorded condition read-only.
                legacyAnyHighRisk = true
                highRiskCondition.value =
                    getLocalValueInArray(highRiskCondition.arrayId, saved.highRisk)
                list.add(list.indexOf(hrpConfirm) + 1, highRiskCondition)
                if (highRiskCondition.value == highRiskCondition.entries!!.last()) {
                    otherHighRiskCondition.value = savedAnc.otherHighRisk
                    list.add(list.indexOf(highRiskCondition) + 1, otherHighRiskCondition)
                }
            }
            savedAnc.maternalDeath?.let {
                maternalDeath.value = if (it) maternalDeath.entries!!.last() else maternalDeath.entries!!.first()
                if (it) {
                    maternalDeathProbableCause.value =
                        getLocalValueInArray(
                            maternalDeathProbableCause.arrayId,
                            saved.maternalDeathProbableCause
                        )
                    maternalDateOfDeath.value =
                        savedAnc.deathDate?.let { it1 -> getDateFromLong(it1) }
                    list.addAll(
                        list.indexOf(maternalDeath) + 1,
                        listOf(maternalDeathProbableCause, maternalDateOfDeath)
                    )
                    placeOfDeath.entries?.indexOf(savedAnc.placeOfDeath)?.takeIf { it >= 0 }?.let { index ->
                        if (index == 8) {
                            list.add(list.indexOf(placeOfDeath) + 1, otherPlaceOfDeath)
                        }
                    }
                }
            }
            deliveryDone.value =
                if (savedAnc.pregnantWomanDelivered == true) deliveryDone.entries!!.first() else deliveryDone.entries!!.last()
        }
        setUpPage(list)

    }

    private fun setUpTdX() {
        val tt1 = regis.tt1?.takeIf { it != 0L }
        val tt2 = regis.tt2?.takeIf { it != 0L }
        val ttBooster = regis.ttBooster?.takeIf { it != 0L }
        if (ttBooster != null) {
            dateOfTTOrTdBooster.value = getDateFromLong(ttBooster)
            dateOfTTOrTd1.inputType = InputType.TEXT_VIEW
            dateOfTTOrTd2.inputType = InputType.TEXT_VIEW
            dateOfTTOrTdBooster.inputType = InputType.TEXT_VIEW
        } else if (tt1 == null) {
            dateOfTTOrTd2.inputType = InputType.TEXT_VIEW
        } else {
            dateOfTTOrTd1.value = getDateFromLong(tt1)
            dateOfTTOrTdBooster.inputType = InputType.TEXT_VIEW
            dateOfTTOrTd1.inputType = InputType.TEXT_VIEW
            if (tt2 == null) {
                dateOfTTOrTd2.min = tt1 + TimeUnit.DAYS.toMillis(28)
                dateOfTTOrTd2.max = min(System.currentTimeMillis(), getEddFromLmp(regis.lmpDate))
            } else {
                dateOfTTOrTd2.value = getDateFromLong(tt2)
                dateOfTTOrTd2.inputType = InputType.TEXT_VIEW
            }
        }
    }


    override suspend fun handleListOnValueChanged(formId: Int, index: Int): Int {
        return when (formId) {
            ancDate.id -> {
                ancDate.value?.let {
                    val long = getLongFromDate(it)
                    val weeks = getWeeksOfPregnancy(long, regis.lmpDate)
                    val listChanged = if (weeks >= Konstants.minWeekToShowDelivered) {
                        triggerDependants(
                            source = maternalDeath,
                            addItems = listOf(deliveryDone),
                            removeItems = emptyList(),
                        )
                    } else {
                        triggerDependants(
                            source = maternalDeath,
                            addItems = emptyList(),
                            removeItems = listOf(deliveryDone),
                        )
                    }

                    if (weeks > 24) {
                        triggerDependants(
                            source = ancDate,
                            removeItems = listOf(isAborted,abortionDate,abortionType,abortionFacility),
                            addItems = emptyList()
                        )
                    } else {
                        triggerDependants(
                            source = ancDate,
                            addItems = listOf(isAborted),
                            removeItems = emptyList()
                        )
                    }

                    weekOfPregnancy.value = weeks.toString()
                    weekOfPregnancy.secondaryValue = (weeks * 7).toString()
                    val calcVisitNumber = when (weeks) {
                        in Konstants.minAnc1Week..Konstants.maxAnc1Week -> 1
                        in Konstants.minAnc2Week..Konstants.maxAnc2Week -> 2
                        in Konstants.minAnc3Week..Konstants.maxAnc3Week -> 3
                        in Konstants.minAnc4Week..Konstants.maxAnc4Week -> 4
                        else -> 0
                    }
                    if (isAborted.value != isAborted.entries!!.last() &&
                        maternalDeath.value != maternalDeath.entries!!.last()
                    ) {
                        ancVisit.value = calcVisitNumber.toString()

                        val listChanged2 = if (weeks <= 12) {
                            triggerDependants(
                                source = ancDate,
                                addItems = listOf(numFolicAcidTabGiven),
                                removeItems = listOf(fundalHeight, numIfaAcidTabGiven),
                                position = getIndexById(dateOfTTOrTdBooster.id) + 1
                            )
                        } else {
                            triggerDependants(
                                source = ancDate,
                                removeItems = listOf(numFolicAcidTabGiven),
                                addItems = listOf(fundalHeight),
                                position = getIndexById(hb.id) + 1
                            )
                            triggerDependants(
                                source = ancDate,
                                removeItems = listOf(),
                                addItems = listOf(numIfaAcidTabGiven),
                                position = getIndexById(dateOfTTOrTdBooster.id) + 1
                            )
                        }

                        return if (listChanged >= 0 || listChanged2 >= 0)
                            1
                        else
                            -1
                    }
                    return listChanged

                }
                -1
            }

            ancVisit.id -> {
                if (ancVisit.value == "1")
                    triggerDependants(
                        source = ancVisit,
                        addItems = listOf(numFolicAcidTabGiven),
                        removeItems = listOf(fundalHeight, numIfaAcidTabGiven),
                        position = getIndexById(dateOfTTOrTdBooster.id) + 1
                    )
                else {
                    triggerDependants(
                        source = ancVisit,
                        removeItems = listOf(numFolicAcidTabGiven),
                        addItems = listOf(fundalHeight),
                        position = getIndexById(hb.id) + 1
                    )
                    triggerDependants(
                        source = ancVisit,
                        removeItems = listOf(),
                        addItems = listOf(numIfaAcidTabGiven),
                        position = getIndexById(dateOfTTOrTdBooster.id) + 1
                    )

                }
            }

            isAborted.id -> {
                val commonAddItems = listOf(
                    weight,
                    bp,
//                    pulseRate,
                    hb,
//                    fundalHeight,
//                    urineAlbumin,
//                    randomBloodSugarTest,
                    dateOfTTOrTd1,
                    dateOfTTOrTd2,
                    dateOfTTOrTdBooster,
                    numFolicAcidTabGiven,
                    numIfaAcidTabGiven,
//                    anyHighRisk,
//                    highRiskReferralFacility,
//                    hrpConfirm
                    // FLW-1254: "Any high risk conditions?" removed; visible HRP sub-fields move with
                    // hrpConfirm so they stay nested under it (and are cleared when the block is hidden)
                    hrpConfirm,
                    *hrpNestedVisibleItems(),
                    highRiskReferralFacility
                )

                val isAbortedYes = isAborted.value == isAborted.entries!!.last()
                val isMaternalDeathYes = maternalDeath.value == maternalDeath.entries!!.last()
                val abortionFields = listOf(abortionType, abortionFacility, abortionDate)

                if (isAbortedYes) {
                    triggerDependants(
                        source = maternalDeath,
                        addItems = abortionFields,
                        removeItems = commonAddItems + deliveryDone + placeOfAnc,
                        position = getIndexById(isAborted.id).coerceAtLeast(0) + 1 // safe
                    )
                } else if (isMaternalDeathYes) {
                    triggerDependants(
                        source = ancVisit,
                        addItems = emptyList(),
                        removeItems = abortionFields + commonAddItems + deliveryDone + placeOfAnc,
                        position = -1
                    )
                } else {
                    val week = weekOfPregnancy.value?.toIntOrNull()

                    val addItems = if (week != null && week >= Konstants.minWeekToShowDelivered) {
                        listOf(deliveryDone) + commonAddItems + placeOfAnc
                    } else {
                        commonAddItems + placeOfAnc
                    }

                    val removeItems = abortionFields +
                            if (week == null || week < Konstants.minWeekToShowDelivered) listOf(deliveryDone) else emptyList()

                    triggerDependants(
                        source = ancVisit,
                        addItems = addItems,
                        removeItems = removeItems,
                        position = -1
                    )
                }
            }


            dateOfTTOrTd1.id -> {
                if (dateOfTTOrTd1.value == null)
                    dateOfTTOrTdBooster.inputType = InputType.DATE_PICKER
                else
                    dateOfTTOrTdBooster.inputType = InputType.TEXT_VIEW
                -1
            }

            dateOfTTOrTdBooster.id -> {
                if (dateOfTTOrTdBooster.value == null) {
                    dateOfTTOrTd1.inputType = InputType.DATE_PICKER
                } else {
                    dateOfTTOrTd1.inputType = InputType.TEXT_VIEW
                }

                -1
            }

            bp.id -> validateForBp(bp)

            weight.id -> validateIntMinMax(weight)

            fundalHeight.id -> validateIntMinMax(fundalHeight)

            pulseRate.id -> validateIntMinMax(pulseRate)

            hb.id -> {
                validateDoubleUpto1DecimalPlaces(hb)
                if (hb.errorText == null) validateDoubleMinMax(hb)
                -1
            }

            numFolicAcidTabGiven.id -> validateIntMinMax(numFolicAcidTabGiven)
            numIfaAcidTabGiven.id -> validateIntMinMax(numIfaAcidTabGiven)
            // FLW-1254: "Any high risk conditions?" removed; logic moved to hrpConfirm handler
//            anyHighRisk.id -> triggerDependants(
//                source = anyHighRisk,
//                passedIndex = index,
//                triggerIndex = 1,
//                target = highRiskCondition,
//                targetSideEffect = listOf(otherHighRiskCondition)
//            ).also {
//                hb.value?.takeIf { it.isNotEmpty() && hb.errorText == null }?.toDouble()?.let {
//                    if (it < 7)
//                        highRiskCondition.value = highRiskCondition.entries!![5]
//                }
//                bp.value?.takeIf { it.isNotEmpty() && hb.errorText == null }?.let {
//                    try {
//                        val sys = it.substringBefore("/").toInt()
//                        val dia = it.substringAfter("/").toInt()
//                        if (sys > 140 || dia > 90) {
//                            highRiskCondition.value = highRiskCondition.entries!![1]
//                        }
//                    }catch (e: NumberFormatException){
//                        Log.w("ANC_VISIT_FORM", "Invalid Number $e")
//                    }
//                }
//                if (highRiskCondition.value == null)
//                    highRiskCondition.value = highRiskCondition.entries!!.first()
//            }

            highRiskCondition.id -> triggerDependants(
                source = highRiskCondition,
                passedIndex = index,
                triggerIndex = highRiskCondition.entries!!.lastIndex,
                target = otherHighRiskCondition,
            )

            otherHighRiskCondition.id -> {
                validateEmptyOnEditText(otherHighRiskCondition)
                validateEditTextWithTextNonNumericHindiEnabled(otherHighRiskCondition)
            }

//            hrpConfirm.id -> triggerDependants(
//                source = hrpConfirm,
//                passedIndex = index,
//                triggerIndex = 1,
//                target = hrpConfirmedBy,
//            )
            // FLW-1254: High Risk Conditions nested under "Is HRP Confirmed?"
            hrpConfirm.id -> {
                // FLW-1254 QA: a legacy visit already shows High Risk Conditions (without "Who identified");
                // take it out first so the Yes branch re-adds it once instead of duplicating it.
                if (index == 1 && !list.contains(hrpConfirmedBy)) {
                    list.remove(highRiskCondition)
                    list.remove(otherHighRiskCondition)
                }
                triggerDependants(
                    source = hrpConfirm,
                    passedIndex = index,
                    triggerIndex = 1,
                    target = listOf(hrpConfirmedBy, highRiskCondition),
                    targetSideEffect = listOf(otherHighRiskCondition)
                ).also {
                    if (index == 1) {
                        hb.value?.takeIf { it.isNotEmpty() && hb.errorText == null }?.toDouble()?.let {
                            if (it < 7)
                                highRiskCondition.value = highRiskCondition.entries!![5]
                        }
                        bp.value?.takeIf { it.isNotEmpty() && bp.errorText == null }?.let {
                            try {
                                val sys = it.substringBefore("/").toInt()
                                val dia = it.substringAfter("/").toInt()
//                            if (sys > 140 || dia > 90) {
                                // FLW-1254: BRD - HIGH BP is Systolic >= 140 and/or Diastolic >= 90
                                if (sys >= 140 || dia >= 90) {
                                    highRiskCondition.value = highRiskCondition.entries!![1]
                                }
                            } catch (e: NumberFormatException) {
                                Log.w("ANC_VISIT_FORM", "Invalid Number $e")
                            }
                        }
                        if (highRiskCondition.value == null)
                            highRiskCondition.value = highRiskCondition.entries!!.first()
                        // FLW-1254 QA: legacy "OTHER" condition keeps its text box after re-adding
                        if (highRiskCondition.value == highRiskCondition.entries!!.last() && !list.contains(otherHighRiskCondition))
                            list.add(list.indexOf(highRiskCondition) + 1, otherHighRiskCondition)
                    }
                }
            }

            placeOfDeath.id -> {
                val index = placeOfDeath.entries?.indexOf(placeOfDeath.value).takeIf { it!! >= 0 }
                    ?: return -1
                val triggerIndex = 8
                return triggerDependants(
                    source = placeOfDeath,
                    passedIndex = index,
                    triggerIndex = triggerIndex,
                    target = otherPlaceOfDeath
                )
            }

            maternalDeath.id -> {
                val commonAddItems = listOf(
                    weight,
                    bp,
//                    pulseRate,
                    hb,
//                    fundalHeight,
//                    urineAlbumin,
//                    randomBloodSugarTest,
                    dateOfTTOrTd1,
                    dateOfTTOrTd2,
                    dateOfTTOrTdBooster,
                    numFolicAcidTabGiven,
                    numIfaAcidTabGiven,
//                    anyHighRisk,
//                    highRiskReferralFacility,
//                    hrpConfirm,
                    // FLW-1254: "Any high risk conditions?" removed; visible HRP sub-fields move with
                    // hrpConfirm so they stay nested under it (and are cleared when the block is hidden)
                    hrpConfirm,
                    *hrpNestedVisibleItems(),
                    highRiskReferralFacility,

                    )

                val maternalDeathFields = listOf(
                    maternalDeathProbableCause,
                    maternalDateOfDeath,
                    placeOfDeath
                )

                val week = weekOfPregnancy.value?.toIntOrNull()

                val isMaternalDeathYes = maternalDeath.value == maternalDeath.entries!!.last()
                val isAbortedYes = isAborted.value == isAborted.entries!!.last()

                if (isMaternalDeathYes) {
                    triggerDependants(
                        source = maternalDeath,
                        addItems = maternalDeathFields,
                        removeItems = commonAddItems + deliveryDone,
                        position = getIndexById(maternalDeath.id).coerceAtLeast(0) + 1
                    )
                } else if (isAbortedYes) {
                    triggerDependants(
                        source = maternalDeath,
                        addItems = emptyList(),
                        removeItems = maternalDeathFields + commonAddItems + deliveryDone + otherPlaceOfDeath  ,
                        position = -1
                    )
                } else {
                    val addItems = if (week != null && week >= Konstants.minWeekToShowDelivered) {
                        listOf(deliveryDone) + commonAddItems   // deliveryDone first
                    } else {
                        commonAddItems
                    }

                    val removeItems = maternalDeathFields +
                            if (week == null || week < Konstants.minWeekToShowDelivered) listOf(deliveryDone) else emptyList()

                    triggerDependants(
                        source = ancVisit,
                        addItems = addItems,
                        removeItems = removeItems,
                        position = -1
                    )
                }
            }


            else -> -1
        }

    }

    fun getIndexOfTd1() = getIndexById(dateOfTTOrTd1.id)
    fun getIndexOfTd2() = getIndexById(dateOfTTOrTd2.id)
    fun getIndexOfTdBooster() = getIndexById(dateOfTTOrTdBooster.id)


    override fun mapValues(cacheModel: FormDataModel, pageNumber: Int) {
        (cacheModel as PregnantWomanAncCache).let { cache ->
            cache.placeOfDeath = getEnglishValueInArray(placeOfDeath.arrayId, placeOfDeath.value)
            cache.placeOfDeathId = placeOfDeath.entries?.indexOf(placeOfDeath.value ?: "")
                ?.takeIf { it != -1 }

            cache.placeOfAnc = getEnglishValueInArray(placeOfAnc.arrayId, placeOfAnc.value)
            cache.placeOfAncId = placeOfAnc.entries?.indexOf(placeOfAnc.value ?: "")
                ?.takeIf { it != -1 }
            cache.otherPlaceOfDeath = otherPlaceOfDeath.value
            cache.lmpDate = regis.lmpDate
            cache.visitNumber = ancVisit.value!!.toInt()
            cache.ancDate = getLongFromDate(ancDate.value)
            cache.isAborted = isAborted.value == isAborted.entries!!.last()
            cache.abortionType = getEnglishValueInArray(abortionType.arrayId, abortionType.value)
            cache.abortionTypeId = abortionType.getPosition()
            cache.abortionFacility = getEnglishValueInArray(abortionFacility.arrayId, abortionFacility.value)
            cache.abortionFacilityId = abortionFacility.getPosition()
            cache.abortionDate = abortionDate.value?.let { getLongFromDate(it) }
            cache.weight = weight.value?.toInt()
            cache.bpSystolic = bp.value?.takeIf { it.isNotEmpty() }?.substringBefore("/")?.toInt()
            cache.bpDiastolic = bp.value?.takeIf { it.isNotEmpty() }?.substringAfter("/")?.toInt()
            cache.pulseRate = pulseRate.value?.takeIf { it.isNotEmpty() }
            cache.hb = hb.value?.toDouble()
            cache.fundalHeight = fundalHeight.value?.toInt()
            cache.urineAlbumin = getEnglishValueInArray(urineAlbumin.arrayId, urineAlbumin.value)
            cache.urineAlbuminId = urineAlbumin.getPosition()
            cache.randomBloodSugarTest = getEnglishValueInArray(randomBloodSugarTest.arrayId, randomBloodSugarTest.value)
            cache.randomBloodSugarTestId = randomBloodSugarTest.getPosition()
            updateRegistrationForTdX()
            cache.numFolicAcidTabGiven = numFolicAcidTabGiven.value?.toInt() ?: 0
            cache.numIfaAcidTabGiven = numIfaAcidTabGiven.value?.toInt() ?: 0
//            anyHighRisk.value?.let {
//                cache.anyHighRisk = it == anyHighRisk.entries!!.last()
//            }
            // FLW-1254: question removed; anyHighRisk still drives the HRP list / PMSMA / sync, so mirror "Is HRP Confirmed?"
            hrpConfirm.value?.let {
//                cache.anyHighRisk = it == hrpConfirm.entries!!.last()
                // FLW-1254 QA: a legacy high-risk visit (old "Any high risk = Yes", HRP not confirmed) must stay
                // on the HRP list when re-saved, as long as its High Risk Condition is still shown.
                cache.anyHighRisk = it == hrpConfirm.entries!!.last() ||
                        (legacyAnyHighRisk && list.contains(highRiskCondition))
            }
            cache.highRisk = getEnglishValueInArray(highRiskCondition.arrayId, highRiskCondition.value)
            cache.highRiskId = highRiskCondition.getPosition()
            cache.otherHighRisk = otherHighRiskCondition.value
            cache.referralFacility = getEnglishValueInArray(highRiskReferralFacility.arrayId, highRiskReferralFacility.value)
            cache.referralFacilityId = highRiskReferralFacility.getPosition()
            cache.hrpConfirmed = hrpConfirm.value?.let { it == hrpConfirm.entries!!.last() }
            cache.hrpConfirmedBy = getEnglishValueInArray(hrpConfirmedBy.arrayId, hrpConfirmedBy.value)
            cache.hrpConfirmedById = hrpConfirmedBy.getPosition()
            cache.maternalDeath = maternalDeath.value == maternalDeath.entries!!.last()
            cache.maternalDeathProbableCause = getEnglishValueInArray(maternalDeathProbableCause.arrayId, maternalDeathProbableCause.value)
            cache.maternalDeathProbableCauseId = maternalDeathProbableCause.getPosition()
            cache.otherMaternalDeathProbableCause = otherMaternalDeathProbableCause.value
            cache.deathDate = maternalDateOfDeath.value?.let { getLongFromDate(it) }
            deliveryDone.value?.let {
                cache.pregnantWomanDelivered = it == deliveryDone.entries!!.first()
            }
            cache.frontFilePath = fileUploadFront.value.toString()
            cache.backFilePath = fileUploadBack.value.toString()
        }
    }

    // FLW-1254: fields nested under "Is HRP Confirmed?" that are currently shown, in display order
    private fun hrpNestedVisibleItems(): Array<FormElement> =
        listOf(hrpConfirmedBy, highRiskCondition, otherHighRiskCondition)
            .filter { getIndexById(it.id) != -1 }
            .toTypedArray()

    // FLW-1254: referral options revised per BRD; map values saved with the old list
    private fun mapLegacyReferralFacility(saved: String?): String? = when (saved) {
        "Primary Health Centre" -> "PHC"
        "Community Health Centre" -> "CHC"
        else -> saved
    }

    private fun updateRegistrationForTdX() {
        if (dateOfTTOrTd1.value.isNullOrBlank() && dateOfTTOrTd2.value.isNullOrBlank() && dateOfTTOrTdBooster.value.isNullOrBlank())
            return
        else {
            val td1 = if (dateOfTTOrTd1.inputType == InputType.DATE_PICKER) getLongFromDate(
                dateOfTTOrTd1.value
            ) else null
            val td2 = if (dateOfTTOrTd2.inputType == InputType.DATE_PICKER) getLongFromDate(
                dateOfTTOrTd2.value
            ) else null
            val tdBooster =
                if (dateOfTTOrTdBooster.inputType == InputType.DATE_PICKER) getLongFromDate(
                    dateOfTTOrTdBooster.value
                ) else null
            if (td1 == null && td2 == null && tdBooster == null)
                return
        }
        regis.tt1 = dateOfTTOrTd1.value?.let { getLongFromDate(it) }
        regis.tt2 = dateOfTTOrTd2.value?.let { getLongFromDate(it) }
        regis.ttBooster = dateOfTTOrTdBooster.value?.let { getLongFromDate(it) }
        regis.updatedDate = System.currentTimeMillis()
        if (regis.processed != "N") regis.processed = "U"
        regis.syncState = SyncState.UNSYNCED
    }

    fun getWeeksOfPregnancy(): Int = getIndexById(weekOfPregnancy.id)


    fun updateBenRecordToDelivered(it: BenRegCache) {
        it.genDetails?.apply {
            reproductiveStatus =
                englishResources.getStringArray(R.array.nbr_reproductive_status_array2)[2]
            reproductiveStatusId = 3
        }
        if (it.processed != "N") it.processed = "U"
        it.syncState = SyncState.UNSYNCED
    }

    fun updateBenRecordToEligibleCouple(it: BenRegCache) {
        it.genDetails?.apply {
            reproductiveStatus =
                englishResources.getStringArray(R.array.nbr_reproductive_status_array2)[0]
            reproductiveStatusId = 1
        }
        if (it.processed != "N") it.processed = "U"
        it.syncState = SyncState.UNSYNCED
    }


    fun setImageUriToFormElement(lastImageFormId: Int, dpUri: Uri) {
        if (lastImageFormId == 31) {
            fileUploadFront.value = dpUri.toString()
            fileUploadFront.errorText = null

        } else {
            fileUploadBack.value = dpUri.toString()
            fileUploadBack.errorText = null

        }

    }
}