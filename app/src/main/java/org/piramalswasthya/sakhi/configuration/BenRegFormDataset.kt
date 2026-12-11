package org.piramalswasthya.sakhi.configuration

import android.content.Context
import android.net.Uri
import android.text.InputType
import timber.log.Timber
import android.util.Log
import android.util.Range
import android.widget.LinearLayout
import org.piramalswasthya.sakhi.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.helpers.Konstants
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.helpers.setToStartOfTheDay
import org.piramalswasthya.sakhi.model.AgeUnit
import org.piramalswasthya.sakhi.model.BenBasicCache.Companion.getAgeFromDob
import org.piramalswasthya.sakhi.model.BenBasicCache.Companion.getYearsFromDate
import org.piramalswasthya.sakhi.model.BenHealthIdDetails
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.BenStatus
import org.piramalswasthya.sakhi.model.FamilyMember
import org.piramalswasthya.sakhi.model.FormElement
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.model.Gender.FEMALE
import org.piramalswasthya.sakhi.model.Gender.MALE
import org.piramalswasthya.sakhi.model.Gender.TRANSGENDER
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.model.InputType.CHECKBOXES
import org.piramalswasthya.sakhi.model.InputType.DATE_PICKER
import org.piramalswasthya.sakhi.model.InputType.DROPDOWN
import org.piramalswasthya.sakhi.model.InputType.EDIT_TEXT
import org.piramalswasthya.sakhi.model.InputType.FILE_UPLOAD
import org.piramalswasthya.sakhi.model.InputType.IMAGE_VIEW
import org.piramalswasthya.sakhi.model.InputType.RADIO
import org.piramalswasthya.sakhi.model.InputType.TEXT_VIEW
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.new_ben_registration.ben_form.NewBenRegViewModel.Companion.isOtpVerified
import java.lang.IllegalStateException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class BenRegFormDataset(var context: Context, language: Languages) : Dataset(context, language) {


    companion object {
        fun calculateMaxSonAge(
            parentYears: Int,
            parentMonths: Int,
            marriageYears: Int,
            marriageMonths: Int
        ): Pair<Int, Int> {
            val parentTotalMonths = parentYears * 12 + parentMonths
            val bufferTotalMonths = marriageYears * 12 + marriageMonths

            val diffMonths = (parentTotalMonths - bufferTotalMonths).coerceAtLeast(0)

            val years = diffMonths / 12
            val months = diffMonths % 12

            return Pair(years, months)
        }

        fun isRelationAgeEligible(
            relationPosition: Int,
            memberAge: Int,
            hofAge: Int,
            spouseAge: Int? = null,
            hofAgeAtMarriage: Int = 0,
            spouseAgeAtMarriage: Int? = null,
        ): Boolean {
            if (memberAge < 0 || hofAge < 0) return true
            return when (relationPosition) {
                1, 2, 11, 12, 13, 14 ->
                    memberAge >= hofAge + Konstants.minAgeForGenBen

                // FLW-1289: a stepchild (23 Stepson / 24 Stepdaughter) was born before the
                // current marriage, so only the older of HoF / spouse has to be 15+ years older.
                23, 24 -> {
                    val maxParentAge = spouseAge?.let { maxOf(hofAge, it) } ?: hofAge
                    memberAge + Konstants.minAgeForGenBen <= maxParentAge
                }

                // FLW-1289: 25 Step-grandson / 26 Step-granddaughter follow the Grand Son / Grand Daughter rule.
                7, 8, 9, 10, 15, 16, 17, 18, 25, 26 -> {
                    if (relationPosition == 9 || relationPosition == 10) {
                        val minParentAge = spouseAge?.let { minOf(hofAge, it) } ?: hofAge
                        val minAgeAtMarriage = spouseAgeAtMarriage?.let {
                            minOf(hofAgeAtMarriage, it)
                        } ?: hofAgeAtMarriage
                        val (maxYears, maxMonths) = calculateMaxSonAge(
                            minParentAge,
                            0,
                            minAgeAtMarriage,
                            7
                        )
                        memberAge * 12 <= maxYears * 12 + maxMonths
                    } else {
                        memberAge + Konstants.minAgeForGenBen <= hofAge
                    }
                }

                else -> true
            }
        }


        private fun getCurrentDateString(): String {
            val calendar = Calendar.getInstance()
            val mdFormat = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            return mdFormat.format(calendar.time)
        }

        private fun getMinDobMillis(): Long {
            val cal = Calendar.getInstance()
            cal.add(Calendar.YEAR, -1 * Konstants.maxAgeForGenBen)
            return cal.timeInMillis
        }


        private fun getHoFMinDobMillis(): Long {
            val cal = Calendar.getInstance()
            cal.add(Calendar.YEAR, -1 * Konstants.maxAgeForGenBen)
            return cal.timeInMillis
        }

        private fun getHofMaxDobMillis(): Long {
            val cal = Calendar.getInstance()
            cal.add(Calendar.YEAR, -1 * Konstants.minAgeForGenBen)
            return cal.timeInMillis
        }

//        private fun getAgeStringFromDob(dob: Long): String {
//            val cal = Calendar.getInstance()
//            cal.timeInMillis = dob
//            val ageUnitDTO = org.piramalswasthya.sakhi.model.AgeUnitDTO(0, 0, 0)
//            org.piramalswasthya.sakhi.utils.HelperUtil.updateAgeDTO(ageUnitDTO, cal)
//            return org.piramalswasthya.sakhi.utils.HelperUtil.getAgeStrFromAgeUnit(context,ageUnitDTO)
//        }
    }

    private var familyHeadPhoneNo: String? = null
    private var timeStampDateOfMarriageFromSpouse: Long? = null
    private var savedMarriageDateOnEdit: Long? = null
    private var isHoF: Boolean = false
    private var isNonHouseholdMode: Boolean = false
    private var isAddSppouse: Int = 0

    private var isAddSpouse: Boolean = false

    private var hof: BenRegCache? = null
    private var benIfDataExist: BenRegCache? = null

    private var prefilledAbhaId: String? = null
    private var prefilledFamilyId: String? = null

    private var minAgeYear: Int = 0
    private var maxAgeYear: Int = Konstants.maxAgeForGenBen

    //////////////////////////////////First Page////////////////////////////////////

    private val pic = FormElement(
        id = 1,
        inputType = IMAGE_VIEW,
        title = resources.getString(R.string.nbr_image),
        subtitle = resources.getString(R.string.nbr_image_sub),
        arrayId = -1,
        required = false
    )

    private val dateOfReg = FormElement(
        id = 2,
        inputType = DATE_PICKER,
        title = resources.getString(R.string.nbr_dor),
        arrayId = -1,
        required = true,
        min = getMinDateOfReg(),
        max = System.currentTimeMillis()
    )

    private val abhaIdCheck = FormElement(
        id = 9100,
        inputType = RADIO,
        title = resources.getString(R.string.abha_id_check_question),
        arrayId = -1,
        entries = resources.getStringArray(R.array.yes_no),
        required = false,
        hasDependants = true,
    )

    private val abhaIdInput = FormElement(
        id = 9101,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.enter_abha_id_ayushman_card_number),
        arrayId = -1,
        required = false,
        etMaxLength = 30,
    )

    private val abhaSubmitBtn = FormElement(
        id = 9102,
        inputType = org.piramalswasthya.sakhi.model.InputType.BUTTON,
        title = resources.getString(R.string.btn_submit),
        required = false,
        isEnabled = true,
    )

    fun getAbhaSubmitBtnId(): Int = abhaSubmitBtn.id

    fun getAbhaCardInput(): String? = abhaIdInput.value?.trim()

    private fun validateAbhaOrAyushmanIdOnEditText(formElement: FormElement): Int {
        val input = formElement.value?.trim().orEmpty()
        val normalizedInput = input.replace("-", "")

        val abhaPattern = Regex("^[0-9]{14}$")
        val ayushmanPattern = Regex("^[A-Za-z0-9]{9,14}$")

        formElement.errorText = when {
            input.isEmpty() -> resources.getString(R.string.form_input_empty_error)
            normalizedInput.matches(abhaPattern) || input.matches(ayushmanPattern) -> null
            else -> resources.getString(R.string.abha_ayushman_invalid_format)
        }

        return -1
    }

    private val firstName = FormElement(
        id = 3,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_nb_first_name),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )
    private val lastName = FormElement(
        id = 4,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_nb_last_name),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS,
    )
    private val agePopup = FormElement(
        id = 115,
        inputType = org.piramalswasthya.sakhi.model.InputType.AGE_PICKER,
        title = resources.getString(R.string.nbr_age),
        subtitle = resources.getString(R.string.nbr_dob),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,
        hasDependants = true,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL
    )
    private val dobReadOnly = FormElement(
        id = 116,
        inputType = TEXT_VIEW,
        title = resources.getString(R.string.nbr_dob),
        required = false,
    )

    val gender = FormElement(
        id = 9,
        inputType = RADIO,
        title = resources.getString(R.string.nbr_gender),
        arrayId = -1,
        entries = resources.getStringArray(R.array.nbr_gender_array),
        required = true,
        hasDependants = true,
    )

    private val maritalStatusMale = resources.getStringArray(R.array.nbr_marital_status_male_array)

    private val maritalStatusFemale =
        resources.getStringArray(R.array.nbr_marital_status_female_array)
    private val maritalStatus = FormElement(
        id = 1008,
        inputType = DROPDOWN,
        title = resources.getString(R.string.marital_status),
        arrayId = R.array.nbr_marital_status_male_array,
        entries = maritalStatusMale,
        required = true,
        hasDependants = true,
    )
    private val husbandName = FormElement(
        id = 1009,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.husband_s_name),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,

        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )
    private val wifeName = FormElement(
        id = 1010,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.wife_s_name),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,

        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )
    private val spouseName = FormElement(
        id = 1011,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.spouse_s_name),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )
    var ageAtMarriage = FormElement(
        id = 1012,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.age_at_marriagee),
        etMaxLength = 2,
        arrayId = -1,
        required = true,
        hasDependants = true,

        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        min = Konstants.minAgeForMarriage.toLong(),
        max = Konstants.maxAgeForGenBen.toLong()
    )
    private val dateOfMarriage = FormElement(
        id = 1013,
        inputType = DATE_PICKER,
        title = resources.getString(R.string.date_of_marriage),
        arrayId = -1,
        required = true,
        max = System.currentTimeMillis(),
        min = getMinDobMillis(),
        hasDependants = true,
    )
    private val fatherName = FormElement(
        id = 10,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_father_name),
        arrayId = -1,
        required = false,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )
    private val motherName = FormElement(
        id = 11,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_mother_name),
        arrayId = -1,
        required = false,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )

    val mobileNoOfRelation = FormElement(
        id = 12,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_mobile_number_of),
        arrayId = R.array.nbr_mobile_no_relation_array,
        entries = resources.getStringArray(R.array.nbr_mobile_no_relation_array),
        required = true,
        hasDependants = true,
    )
    private val otherMobileNoOfRelation = FormElement(
        id = 13,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.other_mobile_number_of_kid),
        arrayId = -1,
        required = true
    )
    private val contactNumber = FormElement(
        id = 14,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nrb_contact_number),
        arrayId = -1,
        required = true,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        isMobileNumber = true,
        etMaxLength = 10,
        max = 9999999999,
        min = 6000000000
    )
    private val livingPlace = FormElement(
        id = 10014,
        inputType = TEXT_VIEW,
        title = resources.getString(R.string.place_of_current_living),
        arrayId = -1,
        required = false
    )
    private val institutionName = FormElement(
        id = 10015,
        inputType = TEXT_VIEW,
        title = resources.getString(R.string.name_of_institution),
        arrayId = -1,
        required = false
    )


    private val relationToHeadListDefault =
        resources.getStringArray(R.array.nbr_relationship_to_head_src).toMutableList().apply {
            resources.getStringArray(R.array.nbr_relationship_to_head)
                .filterNot { contains(it) }
                .forEach(::add)
        }.toTypedArray()

    // FLW-1289: "Other" is the last item of _src (position 21). It is no longer the last item of
    // relationToHeadListDefault (Brother in Law and the step relations come after it), so the
    // "Other relation" text box must be matched by this label, not by lastIndex.
    private val otherRelationLabel =
        resources.getStringArray(R.array.nbr_relationship_to_head_src).last()

    private val relationToHeadListMale =
        resources.getStringArray(R.array.nbr_relationship_to_head_male)

    private val relationToHeadListFemale =
        resources.getStringArray(R.array.nbr_relationship_to_head_female)

    private val relationToHead = FormElement(
        id = 15,
        inputType = TEXT_VIEW,
        title = resources.getString(R.string.nbr_rel_to_head),
        arrayId = R.array.nbr_relationship_to_head_src,
        entries = relationToHeadListDefault,
        required = true,
//        hasDependants = true,
    )
    private val otherRelationToHead = FormElement(
        id = 16,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_rel_to_head_other),
        arrayId = -1,
        required = true,
        allCaps = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )
    private val community = FormElement(
        id = 17,
        inputType = DROPDOWN,
        title = resources.getString(R.string.community),
        arrayId = R.array.community_array,
        entries = resources.getStringArray(R.array.community_array),
        required = true
    )
    val religion = FormElement(
        id = 18,
        inputType = DROPDOWN,
        title = resources.getString(R.string.religion),
        arrayId = R.array.religion_array,
        entries = resources.getStringArray(R.array.religion_array),
        required = true,
        hasDependants = true
    )
    private val otherReligion = FormElement(
        id = 19,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_religion_other),
        arrayId = -1,
        required = true,
        allCaps = true
    )

    private val childRegisteredAtAwc = FormElement(
        id = 20,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_awc),
        arrayId = R.array.yes_no,
        entries = resources.getStringArray(R.array.yes_no),
        required = true
    )

    private val childRegisteredAtSchool = FormElement(
        id = 21,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_reg_school),
        arrayId = R.array.yes_no,
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )


    private val typeOfSchool = FormElement(
        id = 22,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_type_school),
        arrayId = R.array.school_type_array,
        entries = resources.getStringArray(R.array.school_type_array),
        required = true
    )



    val rchId = FormElement(
        id = 23,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_rch_id),
        arrayId = -1,
        required = false,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        isMobileNumber = true,
        etMaxLength = 12,
        max = 999999999999,
        min = 100000000000

    )


    private val hasAadharNo = FormElement(
        id = 1024,
        inputType = RADIO,
        title = resources.getString(R.string.has_aadhaar_number),
        arrayId = R.array.yes_no,
        entries = resources.getStringArray(R.array.yes_no),
        required = false,
        hasDependants = true
    )

    private val aadharNo = FormElement(
        id = 1025,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.enter_aadhaar_number_ben),
        arrayId = -1,
        required = true,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        isMobileNumber = true,
        etMaxLength = 12,
        max = 999999999999L,
        min = 100000000000L
    )

    private val reproductiveStatus = FormElement(
        id = 1028,
        inputType = TEXT_VIEW,
        title = resources.getString(R.string.reproductive_status),
        arrayId = R.array.nbr_reproductive_status_array2,
        entries = resources.getStringArray(R.array.nbr_reproductive_status_array2),
        required = true,
        hasDependants = false,
//        isEnabled = false
    )
    private val birthCertificateNumber = FormElement(
        id = 1029,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.birth_certificate_number),
        arrayId = -1,
        required = false,
    )

    private val sendOtpBtn = FormElement(
        id = 42,
        inputType = org.piramalswasthya.sakhi.model.InputType.BUTTON,
        title = resources.getString(R.string.send_otp),
        required = false,
        isEnabled = true,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        isMobileNumber = false,
    )

    private val otpField = FormElement(
        id = 43,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.enter_otp),
        arrayId = -1,
        required = false,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        isMobileNumber = false,
        etMaxLength = 6,
        max = 9999999999,
        min = 6000000000
    )
    private val tempraryContactNo = FormElement(
        id = 44,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.contact_number),
        arrayId = -1,
        required = false,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        isMobileNumber = true,
        etMaxLength = 10,
        max = 9999999999,
        min = 6000000000
    )

    private val tempraryContactNoBelongsto = FormElement(
        id = 45,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_mobile_number_of),
        arrayId = R.array.temp_mobile_no_relation_array,
        entries = resources.getStringArray(R.array.temp_mobile_no_relation_array),
        required = false,
        hasDependants = true,
    )

    private val headLine = FormElement(
        id = 45,
        inputType = org.piramalswasthya.sakhi.model.InputType.HEADLINE,
        title = resources.getString(R.string.cr_birth_cert_uploads),
        headingLine = false,
        required = false,
    )
    private val fileUploadFront = FormElement(
        id = 46,
        inputType = FILE_UPLOAD,
        title = resources.getString(R.string.front_side),
        required = false,
    )
    private val fileUploadBack = FormElement(
        id = 47,
        inputType = FILE_UPLOAD,
        title = resources.getString(R.string.back_side),
        required = false,
    )

    private val haveChildren = FormElement(
        id = 48,
        inputType = RADIO,
        title = resources.getString(R.string.childrens),
        arrayId = -1,
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true,
    )
    fun getIndexOfBirthCertificateFrontPath() = getIndexById(fileUploadFront.id)
    fun getIndexOfBirthCertificateBackPath() = getIndexById(fileUploadBack.id)

    private val _isAddingChildren = MutableStateFlow(false)
    val isAddingChildren = _isAddingChildren.asStateFlow()

    fun setIsAddingChildren(value: Boolean) {
        _isAddingChildren.value = value
    }

    val firstPage by lazy {
        listOf(
            pic,
            dateOfReg,
            firstName,
            lastName,
            agePopup,
            gender,
            fatherName,
            motherName,
            relationToHead,
            mobileNoOfRelation,
            community,
            religion,
            rchId,
        )
    }

    suspend fun setFirstPageToRead(
        ben: BenRegCache?,
        familyHeadPhoneNo: Long?,
        isNonHousehold: Boolean = false
    ) {
        isNonHouseholdMode = isNonHousehold

        val list = mutableListOf(
            pic,
            dateOfReg,
            firstName,
            lastName,
            agePopup,
            gender,
            fatherName,
            motherName,
            contactNumber,
        )

        if (!isNonHousehold) {
            list.add(6, maritalStatus)
            list.add(9, relationToHead)
            list.add(10, mobileNoOfRelation)
        } else {
            livingPlace.value = ben?.otherLivingPlace ?: ben?.livingPlace
            list.add(livingPlace)
            ben?.institutionName?.takeIf { it.isNotBlank() }?.let {
                institutionName.value = it
                list.add(institutionName)
            }
        }

        list.addAll(listOf(community, religion, rchId))

        this.familyHeadPhoneNo = familyHeadPhoneNo?.toString()

        ben?.takeIf { !it.isDraft }?.let { saved ->

            if (ben.isDeath) {
                initializeDeathFields(list, saved, list.indexOf(lastName))
            }

            pic.value = saved.userImage
            dateOfReg.value = getDateFromLong(saved.regDate)
            firstName.value = saved.firstName
            lastName.value = saved.lastName
            agePopup.value = getDateFromLong(saved.dob)
            fileUploadFront.value = saved?.kidDetails?.birthCertificateFileFrontView
            fileUploadBack.value = saved?.kidDetails?.birthCertificateFileBackView
            gender.value = gender.getStringFromPosition(saved.genderId)
//            gender.inputType = TEXT_VIEW

            fatherName.value = saved.fatherName
            saved.fatherName?.takeIf { it.isNotEmpty() }?.let { fatherName.inputType = TEXT_VIEW }

            motherName.value = saved.motherName
            saved.motherName?.takeIf { it.isNotEmpty() }?.let { motherName.inputType = TEXT_VIEW }

            if (saved.isSpouseAdded || saved.isChildrenAdded || saved.doYouHavechildren) {
                // Allow editing
                maritalStatus.inputType = DROPDOWN
            }
            saved.genDetails?.spouseName?.let {
                when (saved.genderId) {
                    1 -> {
                        wifeName.value = it
                        if (it.isNotEmpty()) wifeName.inputType = TEXT_VIEW
                    }

                    2 -> {
                        husbandName.value = it
                        if (it.isNotEmpty()) husbandName.inputType = TEXT_VIEW
                    }

                    3 -> {
                        spouseName.value = it
                        if (it.isNotEmpty()) spouseName.inputType = TEXT_VIEW
                    }
                }
            }

            maritalStatus.entries = when (saved.gender) {
                MALE -> maritalStatusMale
                FEMALE -> maritalStatusFemale
                else -> maritalStatusMale
            }
            maritalStatus.arrayId = when (saved.gender) {
                MALE -> R.array.nbr_marital_status_male_array
                FEMALE -> R.array.nbr_marital_status_female_array
                else -> R.array.nbr_marital_status_male_array
            }
            maritalStatus.value =
                saved.genDetails?.maritalStatusId?.let { maritalStatus.getStringFromPosition(it) }

            ageAtMarriage.value = calculateAgeAtMarriage(saved.dob, saved.genDetails?.marriageDate)?.toString()
            dateOfMarriage.value = getDateFromLong(saved.genDetails?.marriageDate ?: 0)
            savedMarriageDateOnEdit = saved.genDetails?.marriageDate?.takeIf { it > 0L }

            mobileNoOfRelation.value =
                mobileNoOfRelation.getStringFromPosition(saved.mobileNoOfRelationId)
            otherMobileNoOfRelation.value = saved.mobileOthers
            contactNumber.value = saved.contactNumber.toString()

            val relationIndex = (saved.familyHeadRelationPosition - 1).coerceIn(
                0,
                relationToHeadListDefault.lastIndex
            )
            relationToHead.value = relationToHeadListDefault.getOrNull(relationIndex)

            otherRelationToHead.value = saved.familyHeadRelationOther
            community.value = community.getStringFromPosition(saved.communityId)
            religion.value = religion.getStringFromPosition(saved.religionId)
            otherReligion.value = saved.religionOthers

            childRegisteredAtAwc.value = childRegisteredAtAwc.getStringFromPosition(
                saved.kidDetails?.childRegisteredSchoolId ?: 0
            )
            childRegisteredAtSchool.value = childRegisteredAtSchool.getStringFromPosition(
                saved.kidDetails?.childRegisteredSchoolId ?: 0
            )
            typeOfSchool.value =
                typeOfSchool.getStringFromPosition(saved.kidDetails?.typeOfSchoolId ?: 0)
            rchId.value = saved.rchId

            if (isNonHouseholdMode) {
                institutionName.value = saved.institutionName
            }


            reproductiveStatus.value = getReadModeReproductiveStatus(saved)

            // Restore haveChildren value for married females
            val maritalStatusIdForChildren = saved.genDetails?.maritalStatusId
            if (saved.genderId == 2 && maritalStatusIdForChildren != null && maritalStatusIdForChildren >= 2) {
                haveChildren.value = if (saved.doYouHavechildren) haveChildren.entries?.get(0) else haveChildren.entries?.get(1)
                _isAddingChildren.value = saved.doYouHavechildren
            }
        }

        val maritalIndex = list.indexOf(maritalStatus)
        if (!maritalStatus.value.isNullOrEmpty() && maritalStatus.entries != null && gender.value != null && maritalIndex >= 0 && maritalStatus.value == maritalStatus.getStringFromPosition(2)) {
            val genderField = when (gender.value) {
                gender.entries!![0] -> wifeName
                gender.entries!![1] -> husbandName
                gender.entries!![2] -> spouseName
                else -> null
            }
            genderField?.let {
                list.add(maritalIndex + 3, it)
                list.add(maritalIndex + 4, ageAtMarriage)
                // Add haveChildren for females (gender.entries!![1])
                if (gender.value == gender.entries!![1]) {
                    list.add(maritalIndex + 5, haveChildren)
                }
            }
        } else {
            listOf(
                husbandName,
                wifeName,
                spouseName,
                ageAtMarriage
            ).forEach { list.remove(it) }
        }

        if (maritalStatus.entries != null && maritalStatus.value == maritalStatus.entries!![1] && gender.value == gender.entries!![1]) {
            fatherName.required = false
            motherName.required = false
        }

        // Divorced: wife / spouse name stay optional; husband name is mandatory (FLW-1199).
        if (maritalStatus.entries != null && maritalStatus.value == maritalStatus.entries!![2]) {
            wifeName.required = false
            spouseName.required = false
        }

        ageAtMarriage.value?.takeIf {
            it.isNotEmpty() && it == getAgeFromDob(getLongFromDate(agePopup.value)).toString()
        }?.let {
            if (!list.contains(dateOfMarriage)) {
                val ageIndex = list.indexOf(ageAtMarriage)
                if (ageIndex >= 0) list.add(ageIndex + 1, dateOfMarriage)
            }
        }

        val mobileIndex = list.indexOf(mobileNoOfRelation)
        if (mobileNoOfRelation.entries != null && mobileNoOfRelation.value == mobileNoOfRelation.entries!!.last() && mobileIndex >= 0) {
            list.add(mobileIndex + 1, otherMobileNoOfRelation)
        }

        val relationHeadIndex = list.indexOf(relationToHead)
        if (relationToHead.entries != null && relationToHead.value == otherRelationLabel && relationHeadIndex >= 0) {
            list.add(relationHeadIndex + 1, otherRelationToHead)
        }

        val religionIndex = list.indexOf(religion)
        if (religion.entries != null && religion.value == religion.entries!![7] && religionIndex >= 0) {
            list.add(religionIndex + 1, otherReligion)
        }

        val dob = agePopup.value?.takeIf { it.isNotEmpty() }?.let { getLongFromDate(it) }
        val rchIndex = list.indexOf(rchId)
        if (dob != null && getAgeFromDob(dob) in 4..14 && rchIndex >= 0) {
            list.add(rchIndex, childRegisteredAtSchool)
        }

        val schoolIndex = list.indexOf(childRegisteredAtSchool)
        if (childRegisteredAtSchool.entries != null && childRegisteredAtSchool.value == childRegisteredAtSchool.entries?.first() && schoolIndex >= 0) {
            list.add(schoolIndex + 1, typeOfSchool)
        }


        birthCertificateNumber.value = ben?.kidDetails?.birthCertificateNumber
        placeOfBirth.value =
            ben?.kidDetails?.birthPlaceId?.let { placeOfBirth.getStringFromPosition(it) }

        if (hasThirdPage()) list.add(reproductiveStatus)

        if (isKid()) {
            listOf(
                maritalStatus,
                husbandName,
                wifeName,
                spouseName,
                ageAtMarriage,
                dateOfMarriage,
                reproductiveStatus
            ).forEach { list.remove(it) }
            list.addAll(
                listOf(
                    birthCertificateNumber,
                    placeOfBirth,
                    headLine,
                    fileUploadFront,
                    fileUploadBack
                )
            )
        }

        if (!isKid() && !hasThirdPage()) {
            list.remove(rchId)
        }

        if (isNonHouseholdMode && institutionName.value?.isNotBlank() == true && !list.contains(institutionName)) {
            list.add(list.indexOf(livingPlace) + 1, institutionName)
        }

        setUpPage(list)
    }

    private fun calculateMarriageDate(marriageAge: Int, dob: Long): Long {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = dob
        calendar.add(Calendar.YEAR, marriageAge)
        return calendar.timeInMillis
    }

    private fun calculateAgeAtMarriage(dob: Long, marriageDate: Long?): Int? {
        if (marriageDate == null || marriageDate <= 0L) return null
        val doB = Calendar.getInstance()
        doB.timeInMillis = dob
        val marriageDatE = Calendar.getInstance()
        marriageDatE.timeInMillis = marriageDate
        var ageAtMarriage = marriageDatE.get(Calendar.YEAR) - doB.get(Calendar.YEAR)
        if (marriageDatE.get(Calendar.DAY_OF_YEAR) < doB.get(Calendar.DAY_OF_YEAR)) {
            ageAtMarriage--
        }
        Log.d("marriage age", ageAtMarriage.toString())
        return  ageAtMarriage.takeIf { it >= Konstants.minAgeForMarriage }
    }


    private val isMitaninVariant = BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)

    suspend fun setPageForHof(
        ben: BenRegCache?,
        household: HouseholdCache,
        abhaMember: FamilyMember? = null,
        isNonHousehold: Boolean = false,
        nonHouseholdLivingPlace: String? = null,
        nonHouseholdInstitutionName: String? = null,
        nonHouseholdOtherLivingPlace: String? = null
    ) {
        isNonHouseholdMode = isNonHousehold
        val list = mutableListOf(
            pic,
            dateOfReg,
            firstName,
            lastName,
        )
        // ABHA/Ayushman lookup is captured during household registration for the Head of Family,
        // so the abhaIdCheck/abhaIdInput/abhaSubmitBtn are intentionally hidden here for the HoF.
        // Kept commented in case it needs to be re-enabled later.
//        if (isMitaninVariant && ben == null) {
//            list.add(list.indexOf(dateOfReg), abhaIdCheck)
//        }
        if (!isMitaninVariant && !isNonHousehold) {
            list.addAll(listOf(tempraryContactNo, tempraryContactNoBelongsto, sendOtpBtn))
        }
        list.addAll(listOf(agePopup, gender))
        if (!isNonHousehold) list.add(maritalStatus)
        list.addAll(listOf(fatherName, motherName, contactNumber))
        if (isNonHousehold) {
            livingPlace.value = nonHouseholdOtherLivingPlace ?: nonHouseholdLivingPlace
            list.add(livingPlace)
            nonHouseholdInstitutionName?.takeIf { it.isNotBlank() }?.let {
                institutionName.value = it
                list.add(institutionName)
            }
        }
        list.addAll(listOf(community, religion, rchId))
        this.familyHeadPhoneNo = household.family?.familyHeadPhoneNo?.toString()
        this.benIfDataExist = ben
        // The shared dependency handler can add maritalStatus again when age or
        // gender changes. Mark it as a read-only/hidden dependency for the
        // non-household variant so those updates cannot reinsert it.
        maritalStatus.inputType = if (isNonHousehold) TEXT_VIEW else DROPDOWN
        if (!isMitaninVariant) {
            tempraryContactNoBelongsto.value =
                tempraryContactNoBelongsto.getStringFromPosition(1)
            tempraryContactNo.value = familyHeadPhoneNo
        }
        this.isHoF = true
        if (dateOfReg.value == null)
            dateOfReg.value = getCurrentDateString()
        contactNumber.value = familyHeadPhoneNo
//        household.family?.let {
//            firstName.value = it.familyHeadName?.also {
//                firstName.inputType = TEXT_VIEW
//            }
//
//            lastName.value = it.familyName?.also {
//                lastName.inputType = TEXT_VIEW
//            }
//
//            contactNumber.value = it.familyHeadPhoneNo?.toString()?.also {
//                contactNumber.inputType = TEXT_VIEW
//            }
//        }
        household.family?.let {
            firstName.value = it.familyHeadName

            lastName.value = it.familyName

            contactNumber.value = it.familyHeadPhoneNo?.toString()
        }

        agePopup.min = getHoFMinDobMillis()
        agePopup.max = getHofMaxDobMillis()
        ben?.takeIf { !it.isDraft }?.let { saved ->
            list.add(list.indexOf(lastName) + 1, beneficiaryStatus)
            if (saved.isDeath) {
                list.add(list.indexOf(beneficiaryStatus) + 1, dateOfDeath)
                list.add(list.indexOf(dateOfDeath) + 1, timeOfDeath)
                list.add(list.indexOf(timeOfDeath) + 1, reasonOfDeath)
                list.add(list.indexOf(reasonOfDeath) + 1, placeOfDeath)
                placeOfDeath.entries?.indexOf(saved.placeOfDeath)?.takeIf { it >= 0 }
                    ?.let { index ->
                        if (index == 8) {
                            list.add(list.indexOf(placeOfDeath) + 1, otherPlaceOfDeath)
                        }
                    }


            }

            beneficiaryStatus.value = when (saved.isDeath) {
                true -> BenStatus.Death.name
                false -> BenStatus.Alive.name
                null -> null
            }
            dateOfDeath.value = saved.dateOfDeath
            timeOfDeath.value = saved.timeOfDeath
            reasonOfDeath.value = saved.reasonOfDeath
            placeOfDeath.value = saved.placeOfDeath
            otherPlaceOfDeath.value = saved.otherPlaceOfDeath



            pic.value = saved.userImage
            dateOfReg.value = getDateFromLong(saved.regDate)
            firstName.value = saved.firstName
            lastName.value = saved.lastName
            // For Mitanin, name of an already-registered beneficiary must not be editable.
            if (isMitaninVariant) {
                firstName.inputType = TEXT_VIEW
                lastName.inputType = TEXT_VIEW
            }
            agePopup.value = getDateFromLong(saved.dob)
            gender.value = gender.getStringFromPosition(saved.genderId)
            if (ben.isSpouseAdded || ben.isChildrenAdded || ben.doYouHavechildren || !ben.genDetails?.spouseName.isNullOrEmpty()) {
                gender.inputType = TEXT_VIEW
                agePopup.inputType = org.piramalswasthya.sakhi.model.InputType.AGE_PICKER
                maritalStatus.inputType = DROPDOWN
            }
            fatherName.value = saved.fatherName
            fileUploadFront.value = saved.kidDetails?.birthCertificateFileFrontView
            fileUploadBack.value = saved.kidDetails?.birthCertificateFileBackView
            saved.fatherName?.let {
                if (it.isNotEmpty()) fatherName.inputType = TEXT_VIEW
            }
            motherName.value = saved.motherName
            saved.motherName?.let {
                if (it.isNotEmpty()) motherName.inputType = TEXT_VIEW
            }
            saved.genDetails?.spouseName?.let {
                when (saved.genderId) {
                    1 -> wifeName.value = it
                    2 -> husbandName.value = it
                    3 -> spouseName.value = it
                }
            }
            maritalStatus.entries = when (saved.gender) {
                MALE -> maritalStatusMale
                FEMALE -> maritalStatusFemale
                else -> maritalStatusMale
            }
            maritalStatus.arrayId = when (saved.gender) {
                MALE -> R.array.nbr_marital_status_male_array
                FEMALE -> R.array.nbr_marital_status_female_array
                else -> R.array.nbr_marital_status_male_array
            }
            maritalStatus.value =
                maritalStatus.getStringFromPosition(saved.genDetails?.maritalStatusId ?: 0)
            reproductiveStatus.value = saved.genDetails?.reproductiveStatus?.let { eng ->
                listOf(
                    R.array.nbr_reproductive_status_array1,
                    R.array.nbr_reproductive_status_array2,
                    R.array.nbr_reproductive_status_array3,
                    R.array.nbr_reproductive_status_array4,
                    R.array.nbr_reproductive_status_array5
                ).firstNotNullOfOrNull { getLocalValueInArray(it, eng) } ?: eng
            }
            ageAtMarriage.value = calculateAgeAtMarriage(saved.dob, saved.genDetails?.marriageDate)?.toString()
            ageAtMarriage.max = getAgeFromDob(saved.dob).toLong()
            dateOfMarriage.value = getDateFromLong(
                saved.genDetails?.marriageDate ?: 0
            )
            val maritalIndex = list.indexOf(maritalStatus)
            if (maritalStatus.value == maritalStatus.entries!![1]) {
                val genderField = when (gender.value) {
                    gender.entries!![0] -> wifeName
                    gender.entries!![1] -> husbandName
                    gender.entries!![2] -> spouseName
                    else -> null
                }
                if (genderField != null) {
                    list.add(maritalIndex + 1, genderField)
                    list.add(maritalIndex + 2, ageAtMarriage)
                } else {
                    list.add(maritalIndex + 1, ageAtMarriage)
                }
            }
            mobileNoOfRelation.value =
                mobileNoOfRelation.getStringFromPosition(saved.mobileNoOfRelationId)
            if (!isMitaninVariant) {
                tempraryContactNoBelongsto.value =
                    tempraryContactNoBelongsto.getStringFromPosition(saved.tempMobileNoOfRelationId)
                tempraryContactNoBelongsto.inputType = TEXT_VIEW
                tempraryContactNo.value = saved.contactNumber.toString()
            }
            otherMobileNoOfRelation.value = saved.mobileOthers
            contactNumber.value = saved.contactNumber.toString()
            relationToHead.value = relationToHeadListDefault[saved.familyHeadRelationPosition - 1]
            otherRelationToHead.value = saved.familyHeadRelationOther
            community.value = community.getStringFromPosition(saved.communityId)
            religion.value = religion.getStringFromPosition(saved.religionId)
            otherReligion.value = saved.religionOthers
            childRegisteredAtAwc.value = childRegisteredAtAwc.getStringFromPosition(
                saved.kidDetails?.childRegisteredSchoolId ?: 0
            )
            childRegisteredAtSchool.value = childRegisteredAtSchool.getStringFromPosition(
                saved.kidDetails?.childRegisteredSchoolId ?: 0
            )
            typeOfSchool.value =
                typeOfSchool.getStringFromPosition(saved.kidDetails?.typeOfSchoolId ?: 0)
            rchId.value = saved.rchId

            if (isNonHousehold) {
                institutionName.value = saved.institutionName
            }

        }

        // HoF auto-fill from ABHA/Ayushman details captured during household registration.
        // Values are set directly here — before setUpPage(list) emits — so the first render already
        // shows them (avoids the list-diff staleness a post-build prefill would hit), and the
        // age/gender-dependent page structure below is computed from the prefilled values.
        abhaMember?.let { member ->
            member.name?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }?.let { fullName ->
                val parts = fullName.split(" ")
                if (parts.size >= 2) {
                    firstName.value = parts.dropLast(1).joinToString(" ")
                    lastName.value = parts.last()
                    lastName.isEnabled = false
                } else {
                    firstName.value = fullName
                }
                firstName.isEnabled = false
                firstName.errorText = null
                lastName.errorText = null
            }
            (parseAyushmanDobToFormDate(member.dob) ?: approxFormDateFromAge(member.age))?.let { dobStr ->
                agePopup.value = dobStr
            }
            mapAyushmanGenderToIndex(member.gender)?.let { idx ->
                gender.entries?.getOrNull(idx)?.let { gender.value = it }
                if (idx == 1) {
                    maritalStatus.entries = maritalStatusFemale
                    maritalStatus.arrayId = R.array.nbr_marital_status_female_array
                } else {
                    maritalStatus.entries = maritalStatusMale
                    maritalStatus.arrayId = R.array.nbr_marital_status_male_array
                }
            }
            sanitizeAyushmanMobile(member.mobileNo)?.let { contactNumber.value = it }
            prefilledAbhaId = member.abhId?.trim()?.takeIf { it.isNotEmpty() }
            prefilledFamilyId = member.familyId?.trim()?.takeIf { it.isNotEmpty() }
        }

        if (mobileNoOfRelation.value == mobileNoOfRelation.entries!!.last()) {
            list.add(list.indexOf(mobileNoOfRelation) + 1, otherMobileNoOfRelation)
        }
        if (religion.value == religion.entries!![7]) {
            list.add(list.indexOf(religion) + 1, otherReligion)
        }
        if ((getAgeFromDob(getLongFromDate(agePopup.value))) in 4..14) {
            list.add((list.indexOf(rchId)), childRegisteredAtSchool)
        }
        if (childRegisteredAtSchool.value == childRegisteredAtSchool.entries?.first()) list.add(
            list.indexOf(
                childRegisteredAtSchool
            ) + 1, typeOfSchool
        )


        if (!isKid() and !hasThirdPage()) {
            list.remove(rchId)
        }
        if (isNonHousehold && institutionName.value?.isNotBlank() == true && !list.contains(institutionName)) {
            list.add(list.indexOf(livingPlace) + 1, institutionName)
        }
        if (hasThirdPage()) {
            updateReproductiveOptionsBasedOnAgeGender(formId = reproductiveStatus.id)
            if (!list.contains(reproductiveStatus)) list.add(reproductiveStatus)
        }
        ben?.takeIf { !it.isDraft && it.isDeath }?.let {
            applyDeathLockState(list, isDeath = true)
        }
        setUpPage(list)
    }

    suspend fun setPageForFamilyMember(
        ben: BenRegCache?,
        household: HouseholdCache,
        hoF: BenRegCache?,
        benGender: Gender,
        relationToHeadId: Int,
        hoFSpouse: List<BenRegCache> = emptyList(),
        selectedben: BenRegCache?,
        isAddspouse: Int,
    ) {
        val list = mutableListOf(
            pic,
            dateOfReg,
            firstName,
            lastName,
        )
        if (isMitaninVariant && ben == null) {
            list.add(list.indexOf(dateOfReg), abhaIdCheck)
        }
        if (!isMitaninVariant) {
            list.addAll(listOf(tempraryContactNo, tempraryContactNoBelongsto, sendOtpBtn))
        }
        list.addAll(listOf(
            agePopup,
            gender,
            maritalStatus,
            fatherName,
            motherName,
            relationToHead,
            mobileNoOfRelation,
            contactNumber,
            community,
            religion,
            rchId
        ))
        this.familyHeadPhoneNo = household.family?.familyHeadPhoneNo?.toString()
        this.isAddSppouse = isAddspouse
        if (!isMitaninVariant) {
            tempraryContactNoBelongsto.value =
                tempraryContactNoBelongsto.getStringFromPosition(1)
        }
        this.hof = hoF
        this.benIfDataExist = ben
        if (ben == null) {
            dateOfReg.value = getCurrentDateString()
//            ageUnit.value = ageUnit.entries!!.last()
            mobileNoOfRelation.value = mobileNoOfRelation.entries!![4]
            contactNumber.value = familyHeadPhoneNo
            if (!isMitaninVariant) {
                tempraryContactNo.value = familyHeadPhoneNo
            }
            community.value = hoF?.communityId?.let { community.getStringFromPosition(it) }
            religion.value = hoF?.religionId?.let { religion.getStringFromPosition(it) }
            gender.value = when (benGender) {
                MALE -> gender.entries!!.first()
                FEMALE -> gender.entries!![1]
                TRANSGENDER -> gender.entries!!.last()
            }
            maritalStatus.entries = when (benGender) {
                MALE -> maritalStatusMale
                FEMALE -> maritalStatusFemale
                TRANSGENDER -> maritalStatusMale
            }
            maritalStatus.arrayId = when (benGender) {
                MALE -> R.array.nbr_marital_status_male_array
                FEMALE -> R.array.nbr_marital_status_female_array
                TRANSGENDER -> R.array.nbr_marital_status_male_array
            }
//            gender.inputType = TEXT_VIEW
            relationToHead.value = relationToHeadListDefault.getOrNull(relationToHeadId)
            if (relationToHead.value == otherRelationLabel) {
                list.add(list.indexOf(relationToHead) + 1, otherRelationToHead)
            }
            list.remove(reproductiveStatus)
        }
        agePopup.min = getMinDobMillis()
        agePopup.max = System.currentTimeMillis()
        if (isAddspouse == 1) {
            isAddSpouse = true
            gender.inputType = TEXT_VIEW
            maritalStatus.inputType = DROPDOWN
            reproductiveStatus.inputType = DROPDOWN
        }
        if (relationToHeadId == 4 || relationToHeadId == 5) hoF?.let {
            isAddSpouse = true
//            agePopup.inputType = TEXT_VIEW
            gender.inputType = TEXT_VIEW
            maritalStatus.inputType = DROPDOWN
            reproductiveStatus.inputType = DROPDOWN
            setUpForSpouse(it, hoFSpouse,list)
        }
        if (relationToHeadId == 9 ||  relationToHeadId == 19 || relationToHeadId == 13 ||
            relationToHeadId == 11 || relationToHeadId == 17 || relationToHeadId == 2 ||
            relationToHeadId == 18 || relationToHeadId == 14 ||
            relationToHeadId == 10 || relationToHeadId == 12 || relationToHeadId == 16 ||
            relationToHeadId == 21) hoF?.let {
            setUpPageforOthers(it,hoFSpouse,selectedben,list)
        }
        if (relationToHeadId == 8 || relationToHeadId == 9) hoF?.let {
            setUpForChild(it, hoFSpouse.firstOrNull())
        }
        if (relationToHeadId == 0 || relationToHeadId == 1) hoF?.let {
            setUpForParents(it, benGender)
        }




        ben?.takeIf { !it.isDraft }?.let { saved ->
            list.add(list.indexOf(lastName) + 1, beneficiaryStatus)

            if (saved.isDeath) {
                list.add(list.indexOf(beneficiaryStatus) + 1, dateOfDeath)
                list.add(list.indexOf(dateOfDeath) + 1, timeOfDeath)
                list.add(list.indexOf(timeOfDeath) + 1, reasonOfDeath)
                list.add(list.indexOf(reasonOfDeath) + 1, placeOfDeath)
                placeOfDeath.entries?.indexOf(saved.placeOfDeath)?.takeIf { it >= 0 }
                    ?.let { index ->
                        if (index == 8) {
                            list.add(list.indexOf(placeOfDeath) + 1, otherPlaceOfDeath)
                        }
                    }
            }

            beneficiaryStatus.value = when (saved.isDeath) {
                true -> BenStatus.Death.name
                false -> BenStatus.Alive.name
                null -> null
            }
            dateOfDeath.value = saved.dateOfDeath
            timeOfDeath.value = saved.timeOfDeath
            reasonOfDeath.value = saved.reasonOfDeath
            placeOfDeath.value = saved.placeOfDeath
            otherPlaceOfDeath.value = saved.otherPlaceOfDeath

            try {
                handleForAgeDob(formId = agePopup.id)
            } catch(e: Exception) {
                e.printStackTrace()
            }
            pic.value = saved.userImage
            dateOfReg.value = getDateFromLong(saved.regDate)
            firstName.value = saved.firstName
            lastName.value = saved.lastName
            if (saved.isKid && lastName.value.isNullOrBlank()) lastName.value = hoF?.lastName
            // For Mitanin, name of an already-registered beneficiary must not be editable.
            if (isMitaninVariant) {
                firstName.inputType = TEXT_VIEW
                if (!lastName.value.isNullOrBlank()) lastName.inputType = TEXT_VIEW
            }
            agePopup.value = getDateFromLong(saved.dob)
            ageAtMarriage.max = getAgeFromDob(saved.dob).toLong()
            gender.value = gender.getStringFromPosition(saved.genderId)
            if (ben.isSpouseAdded || ben.isChildrenAdded || ben.doYouHavechildren || !ben.genDetails?.spouseName.isNullOrEmpty()) {
                gender.inputType = TEXT_VIEW   // keep locked
                agePopup.inputType = org.piramalswasthya.sakhi.model.InputType.AGE_PICKER
                maritalStatus.inputType = DROPDOWN
            }
            fatherName.value = saved.fatherName
            fileUploadFront.value = saved.kidDetails?.birthCertificateFileFrontView
            fileUploadBack.value = saved.kidDetails?.birthCertificateFileBackView
            saved.fatherName?.let {
                if (it.isNotEmpty()) fatherName.inputType = TEXT_VIEW
            }
            motherName.value = saved.motherName
            saved.motherName?.let {
                if (it.isNotEmpty()) motherName.inputType = TEXT_VIEW
            }
            saved.genDetails?.spouseName?.let {
                when (saved.genderId) {
                    1 -> wifeName.value = it
                    2 -> husbandName.value = it
                    3 -> spouseName.value = it
                }
            }
            maritalStatus.value =
                maritalStatus.getStringFromPosition(saved.genDetails?.maritalStatusId ?: 0)
            ageAtMarriage.value = calculateAgeAtMarriage(saved.dob, saved.genDetails?.marriageDate)?.toString()
            dateOfMarriage.value = getDateFromLong(
                saved.genDetails?.marriageDate ?: 0
            )
            val maritalIndex = list.indexOf(maritalStatus)
            if (maritalStatus.value == maritalStatus.entries!![1]) {
                list.add(maritalIndex + 1, ageAtMarriage)
            }
            mobileNoOfRelation.value =
                mobileNoOfRelation.getStringFromPosition(saved.mobileNoOfRelationId)
            if (!isMitaninVariant) {
                tempraryContactNoBelongsto.value =
                    tempraryContactNoBelongsto.getStringFromPosition(saved.tempMobileNoOfRelationId)
                // tempraryContactNoBelongsto.isEnabled = false
                tempraryContactNoBelongsto.inputType = TEXT_VIEW
                tempraryContactNo.value = saved.contactNumber.toString()
            }
            otherMobileNoOfRelation.value = saved.mobileOthers
            contactNumber.value = saved.contactNumber.toString()
//            relationToHead.entries = relationToHeadListDefault
            relationToHead.value = relationToHeadListDefault.getOrNull(relationToHeadId)
            if (relationToHead.value == otherRelationLabel) {
                list.add(list.indexOf(relationToHead) + 1, otherRelationToHead)
            }
            otherRelationToHead.value = saved.familyHeadRelationOther
            community.value = community.getStringFromPosition(saved.communityId)
            religion.value = religion.getStringFromPosition(saved.religionId)
            otherReligion.value = saved.religionOthers
            childRegisteredAtAwc.value = childRegisteredAtAwc.getStringFromPosition(
                saved.kidDetails?.childRegisteredSchoolId ?: 0
            )
            childRegisteredAtSchool.value = childRegisteredAtSchool.getStringFromPosition(
                saved.kidDetails?.childRegisteredSchoolId ?: 0
            )
            typeOfSchool.value =
                typeOfSchool.getStringFromPosition(saved.kidDetails?.typeOfSchoolId ?: 0)
            rchId.value = saved.rchId

            // Restore haveChildren value for married females
            val maritalStatusId = saved.genDetails?.maritalStatusId
            if (saved.genderId == 2 && maritalStatusId != null && maritalStatusId >= 2) {
                haveChildren.value = if (saved.doYouHavechildren) haveChildren.entries?.get(0) else haveChildren.entries?.get(1)
                _isAddingChildren.value = saved.doYouHavechildren
            }

            relationToHead.entries = when (saved.gender) {
                MALE -> relationToHeadListMale
                FEMALE -> relationToHeadListFemale
                TRANSGENDER -> relationToHeadListDefault
                null -> null
            }
            relationToHead.arrayId = when (saved.gender) {
                MALE -> R.array.nbr_relationship_to_head_male
                FEMALE -> R.array.nbr_relationship_to_head_female
                TRANSGENDER -> R.array.nbr_relationship_to_head
                null -> -1
            }
        }

        if (maritalStatus.value != null && maritalStatus.value != maritalStatus.entries!![0] && gender.value != null) {
            list.add(
                list.indexOf(maritalStatus) + 3, when (gender.value) {
                    gender.entries!![0] -> wifeName
                    gender.entries!![1] -> husbandName
                    gender.entries!![2] -> spouseName
                    else -> throw IllegalStateException("Gender unspecified with non empty marital status value!")
                }
            )
            // Add haveChildren for females if not already in list
            if (gender.value == gender.entries!![1] && !list.contains(haveChildren)) {
                val ageAtMarriageIndex = list.indexOf(ageAtMarriage)
                if (ageAtMarriageIndex >= 0) {
                    list.add(ageAtMarriageIndex + 1, haveChildren)
                }
            }

        }

        if (maritalStatus.value == maritalStatus.entries!![1] && gender.value == gender.entries!![1]) {
            fatherName.required = false
            motherName.required = false

        }
        // Divorced: wife / spouse name stay optional; husband name is mandatory (FLW-1199).
        if (maritalStatus.value == maritalStatus.entries!![2]) {
            wifeName.required = false
            spouseName.required = false

        }
        ageAtMarriage.value?.takeIf {
            it.isNotEmpty() && it == (getAgeFromDob(
                getLongFromDate(agePopup.value)
            )).toString()
        }?.let {
            if (!list.contains(dateOfMarriage))
                list.add(list.indexOf(ageAtMarriage) + 1, dateOfMarriage)
        }
        if (mobileNoOfRelation.value == mobileNoOfRelation.entries!!.last()) {
            list.add(list.indexOf(mobileNoOfRelation) + 1, otherMobileNoOfRelation)
        }
        if (religion.value == religion.entries!![7]) {
            list.add(list.indexOf(religion) + 1, otherReligion)
        }
        if ((getAgeFromDob(getLongFromDate(agePopup.value))) in 4..14) {
            list.add((list.indexOf(rchId)), childRegisteredAtSchool)
        }
        if (childRegisteredAtSchool.value == childRegisteredAtSchool.entries?.first()) list.add(
            list.indexOf(
                childRegisteredAtSchool
            ) + 1, typeOfSchool
        )

        if (!isKid() and !hasThirdPage()) {
            list.remove(rchId)
        }

        if (relationToHeadId == 4 || relationToHeadId == 5) hoF?.let {
            if (it.genDetails?.maritalStatusId == 2) {
                if (benIfDataExist != null) {
                    try {
                        handleForAgeDob(formId = reproductiveStatus.id)
                    } catch(e: Exception) {
                        e.printStackTrace()
                    }
//                    handleForAgeDob(formId = reproductiveStatus.id)
                } else {
                    agePopup.min = getHoFMinDobMillis()
                    agePopup.max = getHofMaxDobMillis()
                }

            }
        }

        if (relationToHeadId == 8 || relationToHeadId == 9) hoF?.let {

            val hoFAge = getAgeFromDob(hoF.dob)
            val hoFSpouseAge = hoFSpouse.firstOrNull()?.dob?.let { h -> getAgeFromDob(h) }
            val minParentAge = hoFSpouseAge?.let { minOf(hoFAge, it) } ?: hoFAge

            val hofAgeAtMarriage = hoF.genDetails?.ageAtMarriage ?: 0
            var hoFSpouseAgeAtMarriage = hoFSpouse.firstOrNull()?.genDetails?.ageAtMarriage
            val minAgeAtMarriage =
                hoFSpouseAgeAtMarriage?.let { minOf(hofAgeAtMarriage, it) } ?: hofAgeAtMarriage

            val (maxSonYears, maxSonMonths) = calculateMaxSonAge(
                parentYears = minParentAge,
                parentMonths = 0,
                marriageYears = minAgeAtMarriage,
                marriageMonths = 7
            )

            val totalMonthsToSubtract = maxSonYears * 12 + maxSonMonths
            val maxAllowedDobMillis = Calendar.getInstance().setToStartOfTheDay().apply {
                add(Calendar.MONTH, -totalMonthsToSubtract)
            }.timeInMillis

            agePopup.min = maxAllowedDobMillis

            maxAgeYear = maxSonYears

        }
        // FLW-1289: Stepson (index 22) / Stepdaughter (index 23). Unlike Son / Daughter, the parent
        // names are not pre-filled and the marriage-date cap is not applied (the child was born
        // before the current marriage). Only the older of HoF / spouse must be 15+ years older.
        if (relationToHeadId == 22 || relationToHeadId == 23) hoF?.let {
            val hoFAge = getAgeFromDob(it.dob)
            val hoFSpouseAge = hoFSpouse.firstOrNull()?.dob?.takeIf { dob -> dob > 0 }
                ?.let { dob -> getAgeFromDob(dob) }
            val maxParentAge = hoFSpouseAge?.let { age -> maxOf(hoFAge, age) } ?: hoFAge
            val maxStepChildAge = (maxParentAge - Konstants.minAgeForGenBen).coerceAtLeast(0)
            agePopup.min = Calendar.getInstance().setToStartOfTheDay().apply {
                add(Calendar.YEAR, -maxStepChildAge)
            }.timeInMillis
            maxAgeYear = maxStepChildAge
        }
        if (relationToHeadId == 0 || relationToHeadId == 1) hoF?.let {
            val hoFAge = getAgeFromDob(it.dob)
            val minAge = hoFAge + Konstants.minAgeForGenBen
            agePopup.max = Calendar.getInstance().setToStartOfTheDay().let { age ->
                age.add(Calendar.YEAR, -1 * minAge)
                age.timeInMillis
            }
            minAgeYear = minAge
            ageAtMarriage.max = getAgeFromDob(it.dob).toLong()
        }
        if (isKid()) {
            listOf(
                maritalStatus,
                husbandName,
                wifeName,
                spouseName,
                ageAtMarriage,
                dateOfMarriage,
                reproductiveStatus
            ).forEach { list.remove(it) }
            list.addAll(
                listOf(
                    birthCertificateNumber,
                    placeOfBirth,
                    headLine,
                    fileUploadFront,
                    fileUploadBack
                )
            )
        }
        if (!isKid() and !hasThirdPage()) {
            list.remove(rchId)
        }
        if (hasThirdPage()) list.add(reproductiveStatus)
        // If a saved family-member ben is dead, lock every field below the

        ben?.takeIf { !it.isDraft && it.isDeath }?.let {
            applyDeathLockState(list, isDeath = true)
        }
        setUpPage(list)
    }

    private fun setUpForChild(
        hoF: BenRegCache,
        hoFSpouse: BenRegCache?,
    ) {
        if (hoF.gender == MALE) {
            fatherName.value = "${hoF.firstName} ${hoF.lastName ?: ""}"
            motherName.value = hoFSpouse?.let {
                "${it.firstName} ${it.lastName ?: ""}"
            } ?: hoF.genDetails?.spouseName


            fatherName.value?.let {
                if (it.isNotEmpty()) fatherName.inputType = TEXT_VIEW
            }
            motherName.value?.let {
                if (it.isNotEmpty()) motherName.inputType = TEXT_VIEW
            }

        } else {
            motherName.value = "${hoF.firstName} ${hoF.lastName ?: ""}"
            fatherName.value = hoFSpouse?.let {
                "${it.firstName} ${it.lastName ?: ""}"
            } ?: hoF.genDetails?.spouseName
            fatherName.value?.let {
                if (it.isNotEmpty()) fatherName.inputType = TEXT_VIEW
            }
            motherName.value?.let {
                if (it.isNotEmpty()) motherName.inputType = TEXT_VIEW
            }
        }
        fileUploadFront.value = hof?.kidDetails?.birthCertificateFileFrontView
        fileUploadBack.value = hof?.kidDetails?.birthCertificateFileBackView
        val hoFAge = getAgeFromDob(hoF.dob)
        val hoFSpouseAge = hoFSpouse?.dob?.let { h -> getAgeFromDob(h) }
        val minParentAge = hoFSpouseAge?.let { minOf(hoFAge, it) } ?: hoFAge

        val hofAgeAtMarriage = hoF.genDetails?.ageAtMarriage ?: 0
        var hoFSpouseAgeAtMarriage = hoFSpouse?.genDetails?.ageAtMarriage
        val minAgeAtMarriage =
            hoFSpouseAgeAtMarriage?.let { minOf(hofAgeAtMarriage, it) } ?: hofAgeAtMarriage


        val (maxSonYears, maxSonMonths) = calculateMaxSonAge(
            parentYears = minParentAge,
            parentMonths = 0,
            marriageYears = minAgeAtMarriage,
            marriageMonths = 7
        )

        val totalMonthsToSubtract = maxSonYears * 12 + maxSonMonths
        val maxAllowedDobMillis = Calendar.getInstance().setToStartOfTheDay().apply {
            add(Calendar.MONTH, -totalMonthsToSubtract)
        }.timeInMillis
        agePopup.min = maxAllowedDobMillis

        maxAgeYear = maxSonYears


        lastName.value = hoF.lastName
    }

    private fun setUpForParents(hoF: BenRegCache, benGender: Gender) {
        val hoFAge = getAgeFromDob(hoF.dob)
        val minAge = hoFAge + Konstants.minAgeForGenBen
        agePopup.max = Calendar.getInstance().setToStartOfTheDay().let {
            it.add(Calendar.YEAR, -1 * minAge)
            it.timeInMillis
        }
        minAgeYear = minAge
        firstName.value =
            when (benGender) {
                MALE -> hoF.fatherName?.takeIf { it.isNotEmpty() }?.also { firstName.inputType = TEXT_VIEW }
                FEMALE -> hoF.motherName?.takeIf { it.isNotEmpty() }?.also { firstName.inputType = TEXT_VIEW }
                else -> null
            }
        if (benGender == MALE) wifeName.value = hof?.motherName
        if (benGender == FEMALE) husbandName.value = hof?.fatherName
        maritalStatus.value = maritalStatus.getStringFromPosition(2)
        if (hoF.isSpouseAdded || hoF.isChildrenAdded || hoF.doYouHavechildren) {
            maritalStatus.inputType = DROPDOWN
            agePopup.inputType = org.piramalswasthya.sakhi.model.InputType.AGE_PICKER
        }

        lastName.value = hoF.lastName?.also { lastName.inputType = TEXT_VIEW }
        ageAtMarriage.max = getAgeFromDob(hoF.dob).toLong()
    }

    private fun setUpForSpouse(
        hoFSpouse: BenRegCache,
        hoFSpouse1: List<BenRegCache>,
        list1: MutableList<FormElement>
    ) {
        if (hoFSpouse.genDetails?.maritalStatusId == 2) {
            if (hoFSpouse1.isEmpty()) {
                firstName.value = hoFSpouse.genDetails?.spouseName
                firstName.inputType = TEXT_VIEW
                lastName.value = hoFSpouse.lastName
                lastName.inputType = EDIT_TEXT
            } else {
                lastName.value = hoFSpouse.lastName
                lastName.inputType = EDIT_TEXT
            }
            if (hoFSpouse.gender == FEMALE) {
                wifeName.value = "${hoFSpouse.firstName} ${hoFSpouse.lastName ?: ""}"
                wifeName.inputType = TEXT_VIEW

            } else {
                husbandName.value = "${hoFSpouse.firstName} ${hoFSpouse.lastName ?: ""}"
                husbandName.inputType = TEXT_VIEW
            }

            maritalStatus.value = maritalStatus.getStringFromPosition(2)
            if (hoFSpouse.isSpouseAdded || hoFSpouse.isChildrenAdded || hoFSpouse.doYouHavechildren) {
                maritalStatus.inputType = DROPDOWN
            }
//            maritalStatus.inputType = TEXT_VIEW
            if (hoFSpouse.gender == MALE) {
                list1.add(list1.indexOf(maritalStatus) + 1 ,haveChildren)
            }


            timeStampDateOfMarriageFromSpouse = hoFSpouse.genDetails?.marriageDate
            agePopup.min = getHoFMinDobMillis()
            agePopup.max = getHofMaxDobMillis()
//            reproductiveStatus.isEnabled = true
        }
    }
    private fun setUpPageforOthers(
        hoFSpouse: BenRegCache, hoFSpouse1: List<BenRegCache>,
        selectedben: BenRegCache?,
        list1: MutableList<FormElement>
    ) {
        if (selectedben?.genDetails?.maritalStatusId == 2) {

            firstName.value = selectedben?.genDetails?.spouseName
            if (firstName.value?.isNotEmpty()!!) {
                firstName.inputType = TEXT_VIEW

            }
            lastName.value = selectedben?.lastName
            lastName.inputType = EDIT_TEXT

            if (selectedben?.gender == FEMALE) {
                wifeName.value = "${selectedben?.firstName} ${selectedben?.lastName ?: ""}"
                wifeName.inputType = TEXT_VIEW
            } else {
                husbandName.value = "${selectedben?.firstName} ${selectedben?.lastName ?: ""}"
                husbandName.inputType = TEXT_VIEW
            }
            maritalStatus.value = maritalStatus.getStringFromPosition(2)
            if (selectedben.isSpouseAdded || selectedben.isChildrenAdded || selectedben.doYouHavechildren) {
                maritalStatus.inputType = DROPDOWN
            }
            if (selectedben?.gender  == MALE) {
                list1.add(list1.indexOf(maritalStatus) + 1 ,haveChildren)

            }
            timeStampDateOfMarriageFromSpouse = selectedben?.genDetails?.marriageDate
            agePopup.min = getHoFMinDobMillis()
            agePopup.max = getHofMaxDobMillis()
        }
    }

    private fun hasThirdPage(): Boolean {
        val result = ((getAgeFromDob(getLongFromDate(agePopup.value))) >= Konstants.minAgeForGenBen &&
                (gender.value == gender.entries!![1]))
        return result
    }

    fun isKid(): Boolean {
        return ((getAgeFromDob(getLongFromDate(agePopup.value))) < 15)
    }

    //////////////////////////////////////////Second Page///////////////////////////////////////////

    private val placeOfBirth = FormElement(
        id = 24,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_pob),
        arrayId = R.array.place_of_birth,
        entries = resources.getStringArray(R.array.place_of_birth),
        required = true,
        hasDependants = true
    )
    private val facility = FormElement(
        id = 25,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_facility),
        arrayId = R.array.facility_place,
        entries = resources.getStringArray(R.array.facility_place),
        required = true,
        hasDependants = true
    )
    private val otherFacility = FormElement(
        id = 26,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_child_pob_other_facility),
        arrayId = -1,
        required = true
    )
    private val otherPlaceOfBirth = FormElement(
        id = 27,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_child_pob_other),
        arrayId = -1,
        required = true
    )
    private val whoConductedDelivery = FormElement(
        id = 28,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_who_cond_del),
        arrayId = R.array.delivery_conducted,
        entries = resources.getStringArray(R.array.delivery_conducted),
        required = true,
        hasDependants = true
    )
    private val otherWhoConductedDelivery = FormElement(
        id = 29,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nbr_child_who_cond_del_other),
        arrayId = -1,
        required = true
    )
    private val typeOfDelivery = FormElement(
        id = 30,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_type_del),
        arrayId = R.array.type_of_delivery,
        entries = resources.getStringArray(R.array.type_of_delivery),
        required = true
    )
    private val complicationsDuringDelivery = FormElement(
        id = 31,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_comp_del),
        arrayId = R.array.complications_array,
        entries = resources.getStringArray(R.array.complications_array),
        required = true,
        hasDependants = true
    )
    private val breastFeedWithin1Hr = FormElement(
        id = 32,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_feed_1_hr),
        arrayId = R.array.yes_no_donno,
        entries = resources.getStringArray(R.array.yes_no_donno),
        required = true
    )
    private val birthDose = FormElement(
        id = 33,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_birth_dose),
        arrayId = R.array.given_array,
        entries = resources.getStringArray(R.array.given_array),
        required = true,
        hasDependants = true
    )
    private val birthDoseGiven = FormElement(
        id = 34,
        inputType = CHECKBOXES,
        title = resources.getString(R.string.nbr_child_birth_dose_details),
        arrayId = R.array.birth_doses,
        entries = resources.getStringArray(R.array.birth_doses),
        required = true
    )

    private val term = FormElement(
        id = 35,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_term),
        arrayId = R.array.term_array,
        entries = resources.getStringArray(R.array.term_array),
        required = true,
        hasDependants = true
    )

    private val termGestationalAge = FormElement(
        id = 36,
        inputType = RADIO,
        title = resources.getString(R.string.nbr_child_gest_age),
        arrayId = R.array.gest_age,
        entries = resources.getStringArray(R.array.gest_age),
        required = true,
        hasDependants = true
    )
    private val corticosteroidGivenAtLabor = FormElement(
        id = 37,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_corticosteroid),
        arrayId = R.array.yes_no_donno,
        entries = resources.getStringArray(R.array.yes_no_donno),
        required = true
    )
    private val babyCriedImmediatelyAfterBirth = FormElement(
        id = 38,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_cry_imm_birth),
        arrayId = R.array.yes_no_donno,
        entries = resources.getStringArray(R.array.yes_no_donno),
        required = true
    )
    private val anyDefectAtBirth = FormElement(
        id = 39,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_child_defect_at_birth),
        arrayId = R.array.defects,
        entries = resources.getStringArray(R.array.defects),
        required = true
    )
    private val motherUnselected = FormElement(
        id = 40,
        inputType = CHECKBOXES,
        title = resources.getString(R.string.mother_unselected),
        arrayId = R.array.yes,
        entries = resources.getStringArray(R.array.yes),
        required = false,
        hasDependants = true,
        orientation = LinearLayout.HORIZONTAL
    )
    private val motherOfChild = FormElement(
        id = 41, inputType = DROPDOWN, title = resources.getString(R.string.mother_of_the_child),
        arrayId = -1,
        required = true
    )


    private val babyHeight = FormElement(
        id = 42,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.height_at_birth_cm),
        arrayId = -1,
        required = false,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        etMaxLength = 3
    )
    private val babyWeight = FormElement(
        id = 43,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.weight_at_birth_kg),
        arrayId = -1,
        required = false,
        minDecimal = 0.0,
        maxDecimal = 10.0,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
        etMaxLength = 4
    )
    private val beneficiaryStatus = FormElement(
        id = 50,
        inputType = RADIO,
        title = resources.getString(R.string.str_beneficiary_status),
        arrayId = R.array.beneficiary_status,
        entries = resources.getStringArray(R.array.beneficiary_status),
        required = false,
        hasDependants = true,
    )

    private val dateOfDeath = FormElement(
        id = 51,
        arrayId = -1,
        inputType = DATE_PICKER,
        title = resources.getString(R.string.date_of_death),
        max = System.currentTimeMillis(),
        required = true,
    )

    private val timeOfDeath = FormElement(
        id = 52,
        inputType = org.piramalswasthya.sakhi.model.InputType.TIME_PICKER,
        title = resources.getString(R.string.time_of_death),
        required = false,
    )

    private val reasonOfDeath = FormElement(
        id = 53,
        inputType = DROPDOWN,
        title = resources.getString(R.string.reason_for_death),
        arrayId = R.array.reason_of_death_array,
        entries = resources.getStringArray(R.array.reason_of_death_array),
        required = true
    )


    private val placeOfDeath = FormElement(
        id = 54,
        inputType = DROPDOWN,
        title = resources.getString(R.string.place_of_death),
        arrayId = R.array.death_place_array,
        entries = resources.getStringArray(R.array.death_place_array),
        required = true,
    )

    private val otherPlaceOfDeath = FormElement(
        id = 55,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.other_place_of_death),
        required = true,
        hasDependants = true,
    )


    private val deathRemoveList by lazy {
        listOf(
            breastFeedWithin1Hr,
            birthDose,
            term,
            babyCriedImmediatelyAfterBirth,
            anyDefectAtBirth,
            babyHeight,
            babyWeight
        )
    }

    private val originalInputTypeForLockedFields =
        mutableMapOf<Int, org.piramalswasthya.sakhi.model.InputType>()

    private fun applyDeathLockState(isDeath: Boolean) {
        if (isDeath) {
            val anchor = listOf(otherPlaceOfDeath, placeOfDeath)
                .firstOrNull { getIndexOfElement(it) >= 0 } ?: return
            val anchorIdx = getIndexOfElement(anchor)
            for (i in (anchorIdx + 1) until formElements.size) {
                val el = formElements[i]
                if (el.inputType != TEXT_VIEW) {
                    originalInputTypeForLockedFields.getOrPut(el.id) { el.inputType }
                    el.inputType = TEXT_VIEW
                }
            }
        } else {
            formElements.forEach { el ->
                originalInputTypeForLockedFields[el.id]?.let { originalType ->
                    el.inputType = originalType
                }
            }
            originalInputTypeForLockedFields.clear()
        }
    }

    private fun applyDeathLockState(list: MutableList<FormElement>, isDeath: Boolean) {
        if (isDeath) {
            val anchor = listOf(otherPlaceOfDeath, placeOfDeath)
                .firstOrNull { list.contains(it) } ?: return
            val anchorIdx = list.indexOf(anchor)
            for (i in (anchorIdx + 1) until list.size) {
                val el = list[i]
                if (el.inputType != TEXT_VIEW) {
                    originalInputTypeForLockedFields.getOrPut(el.id) { el.inputType }
                    el.inputType = TEXT_VIEW
                }
            }
        } else {
            list.forEach { el ->
                originalInputTypeForLockedFields[el.id]?.let { originalType ->
                    el.inputType = originalType
                }
            }
            originalInputTypeForLockedFields.clear()
        }
    }

    private val secondPage by lazy {
        listOf(
            placeOfBirth,
            whoConductedDelivery,
            typeOfDelivery,
            motherUnselected,
            complicationsDuringDelivery,
            breastFeedWithin1Hr,
            birthDose,
            term,
            babyCriedImmediatelyAfterBirth,
            anyDefectAtBirth,
            babyHeight,
            babyWeight,
        )
    }

    suspend fun setSecondPage(ben: BenRegCache?) {
        val list = secondPage.toMutableList()
        ben?.takeIf { !it.isDraft }?.let { saved ->
            placeOfBirth.value =
                placeOfBirth.getStringFromPosition(saved.kidDetails?.birthPlaceId ?: 0)
            facility.value = facility.getStringFromPosition(saved.kidDetails?.facilityId ?: 0)
            otherFacility.value = saved.kidDetails?.facilityOther
            otherPlaceOfBirth.value = saved.kidDetails?.placeName
            whoConductedDelivery.value = whoConductedDelivery.getStringFromPosition(
                saved.kidDetails?.conductedDeliveryId ?: 0
            )
            otherWhoConductedDelivery.value = saved.kidDetails?.conductedDeliveryOther
            typeOfDelivery.value =
                typeOfDelivery.getStringFromPosition(saved.kidDetails?.deliveryTypeId ?: 0)
            complicationsDuringDelivery.value = complicationsDuringDelivery.getStringFromPosition(
                saved.kidDetails?.complicationsId ?: 0
            )
            breastFeedWithin1Hr.value =
                breastFeedWithin1Hr.getStringFromPosition(saved.kidDetails?.feedingStartedId ?: 0)
            birthDose.value = birthDose.getStringFromPosition(saved.kidDetails?.birthDosageId ?: 0)
            birthDoseGiven.value =
                "${if (saved.kidDetails?.birthBCG == true) birthDoseGiven.entries?.get(0) else ""}${
                    if (saved.kidDetails?.birthHepB == true) birthDoseGiven.entries?.get(
                        1
                    ) else ""
                }${if (saved.kidDetails?.birthOPV == true) birthDoseGiven.entries?.get(2) else ""}"
            term.value = term.getStringFromPosition(saved.kidDetails?.termId ?: 0)
            termGestationalAge.value =
                termGestationalAge.getStringFromPosition(saved.kidDetails?.gestationalAgeId ?: 0)
            corticosteroidGivenAtLabor.value = corticosteroidGivenAtLabor.getStringFromPosition(
                saved.kidDetails?.corticosteroidGivenMotherId ?: 0
            )
            babyCriedImmediatelyAfterBirth.value =
                babyCriedImmediatelyAfterBirth.getStringFromPosition(
                    saved.kidDetails?.criedImmediatelyId ?: 0
                )
            anyDefectAtBirth.value =
                anyDefectAtBirth.getStringFromPosition(saved.kidDetails?.birthDefectsId ?: 0)
            motherOfChild.value = saved.kidDetails?.childMotherName
            babyHeight.value = saved.kidDetails?.heightAtBirth?.toString()
            babyWeight.value = saved.kidDetails?.weightAtBirth?.toString()
        }
        if (placeOfBirth.value == placeOfBirth.entries!![1]) list.add(
            list.indexOf(placeOfBirth) + 1, facility
        )
        if (placeOfBirth.value == placeOfBirth.entries!!.last()) list.add(
            list.indexOf(placeOfBirth) + 1, otherPlaceOfBirth
        )
        if (facility.value == facility.entries!!.last()) list.add(
            list.indexOf(facility) + 1, otherFacility
        )
        if (birthDose.value == birthDose.entries!!.first())
            list.add(list.indexOf(birthDose) + 1, birthDoseGiven)
        if (term.value == term.entries!![1])
            list.add(list.indexOf(term) + 1, termGestationalAge)
        if (termGestationalAge.value == termGestationalAge.entries!!.first())
            list.add(list.indexOf(termGestationalAge) + 1, corticosteroidGivenAtLabor)
        if (whoConductedDelivery.value == whoConductedDelivery.entries!!.last()) list.add(
            list.indexOf(whoConductedDelivery) + 1, otherWhoConductedDelivery
        )
        if (complicationsDuringDelivery.value == complicationsDuringDelivery.entries!![4]) deathRemoveList.forEach { list.remove(it) }

        setUpPage(list)
    }



    override suspend fun handleListOnValueChanged(formId: Int, index: Int): Int {
        return when (formId) {
            firstName.id -> {
                validateEmptyOnEditText(firstName)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(firstName)
            }

            beneficiaryStatus.id -> {
                val isDeath = beneficiaryStatus.getPosition() == 2

                if (isDeath) {
                    dateOfDeath.min = getMinDateFromRegistration(dateOfReg.value!!)
                    val gender = gender.value
                    val age = agePopup.value
                    val showMaternal = shouldShowMaternalDeath(gender, age)
                    reasonOfDeath.entries = if (showMaternal) {
                        resources.getStringArray(R.array.reason_of_death_array_with_maternal)
                    } else {
                        resources.getStringArray(R.array.reason_of_death_array)
                    }
                } else {
                    /*. Apply Deadlock*/
                    applyDeathLockState(isDeath = false)
                }

                val triggerResult = triggerDependants(
                    source = beneficiaryStatus,
                    passedIndex = if (isDeath) 1 else 0,
                    triggerIndex = 1,
                    target = if (isDeath) {
                        listOf(dateOfDeath, timeOfDeath, reasonOfDeath, placeOfDeath)
                    } else {
                        listOf(
                            dateOfDeath,
                            timeOfDeath,
                            reasonOfDeath,
                            placeOfDeath,
                            otherPlaceOfDeath
                        )
                    }
                )

                if (isDeath) {
                    // Death block was just inserted → lock everything below.
                    applyDeathLockState(isDeath = true)
                }

                return triggerResult
            }


            placeOfDeath.id -> {
                val index = placeOfDeath.entries?.indexOf(placeOfDeath.value).takeIf { it!! >= 0 }
                    ?: return -1
                val triggerIndex = 8
                val result = triggerDependants(
                    source = placeOfDeath,
                    passedIndex = index,
                    triggerIndex = triggerIndex,
                    target = otherPlaceOfDeath
                )
                /*Apply Dead Lock*/
                applyDeathLockState(isDeath = beneficiaryStatus.getPosition() == 2)
                return result
            }

            lastName.id -> {
                // validateAllCapsOrSpaceOnEditText(lastName)
                validateEmptyOnEditText(lastName)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(lastName)
            }

            agePopup.id -> {
                val dob = getLongFromDate(agePopup.value)
                val age = getAgeFromDob(dob)

                if (benIfDataExist != null || !isAddSpouse) {
                    if (gender.value != null) {

                        val genderIndex = when (gender.value) {
                            gender.entries?.get(0) -> 0  // Male
                            gender.entries?.get(1) -> 1  // Female
                            else -> 2                     // Transgender/Other
                        }

                        maritalStatus.entries = when (genderIndex) {
                            1 -> maritalStatusFemale
                            else -> maritalStatusMale
                        }
                        maritalStatus.arrayId = when (genderIndex) {
                            1 -> R.array.nbr_marital_status_female_array
                            else -> R.array.nbr_marital_status_male_array
                        }
                        relationToHead.entries = when (genderIndex) {
                            0 -> relationToHeadListMale
                            1 -> relationToHeadListFemale
                            else -> relationToHeadListDefault
                        }
                        relationToHead.arrayId = when (genderIndex) {
                            0 -> R.array.nbr_relationship_to_head_male
                            1 -> R.array.nbr_relationship_to_head_female
                            else -> R.array.nbr_relationship_to_head
                        }

                        val savedMarriageDate = benIfDataExist?.genDetails?.marriageDate
                            ?: timeStampDateOfMarriageFromSpouse
                            ?: savedMarriageDateOnEdit
                        if (savedMarriageDate != null && savedMarriageDate > 0L && dob > 0L) {
                            val recomputedAgeAtMarriage =
                                calculateAgeAtMarriage(dob, savedMarriageDate)
                            if (recomputedAgeAtMarriage != null) {
                                ageAtMarriage.value = recomputedAgeAtMarriage.toString()
                                ageAtMarriage.max = getAgeFromDob(dob).toLong()
                                dateOfMarriage.value = getDateFromLong(savedMarriageDate)
                            } else {
                                ageAtMarriage.value = null
                                dateOfMarriage.value = null
                            }
                        } else {
                            ageAtMarriage.value = null
                            dateOfMarriage.value = null
                        }

                        // Reset reproductive only for female
                        if (genderIndex == 1) {
                            reproductiveStatus.value = null
                        }

                    } else {
                        // Gender not set yet: reset all values
                        gender.value = null
                        relationToHead.value = null
                        maritalStatus.value = null
                        reproductiveStatus.value = null

                        maritalStatus.inputType = DROPDOWN
                        reproductiveStatus.inputType = DROPDOWN
                        relationToHead.inputType = DROPDOWN

                        maritalStatus.entries = when (index) {
                            1 -> maritalStatusFemale
                            else -> maritalStatusMale
                        }
                        maritalStatus.arrayId = when (index) {
                            1 -> R.array.nbr_marital_status_female_array
                            else -> R.array.nbr_marital_status_male_array
                        }
                        relationToHead.entries = when (index) {
                            0 -> relationToHeadListMale
                            1 -> relationToHeadListFemale
                            else -> relationToHeadListDefault
                        }
                        relationToHead.arrayId = when (index) {
                            0 -> R.array.nbr_relationship_to_head_male
                            1 -> R.array.nbr_relationship_to_head_female
                            else -> R.array.nbr_relationship_to_head
                        }
                    }
                }

                if (isAddSpouse) {
                    ageAtMarriage.max = getAgeFromDob(getLongFromDate(agePopup.value)).toLong()
                    calculateAgeAtMarriage(
                        getLongFromDate(agePopup.value),
                        timeStampDateOfMarriageFromSpouse
                    )?.let { ageAtMarriage.value = it.toString() }

                    dateOfMarriage.value = getDateFromLong(
                        timeStampDateOfMarriageFromSpouse ?: 0
                    )

                    triggerDependants(
                        source = agePopup,
                        addItems = listOf(ageAtMarriage),
                        removeItems = emptyList(),
                        position = 13
                    )
                }

                try {
                    val result = updateReproductiveOptionsBasedOnAgeGender(formId = agePopup.id)
                    return result
                } catch (e: Exception) {
                    e.printStackTrace()
                    return 1
                }
            }
            ageAtMarriage.id -> {

                val rawDob = agePopup.value
                val dobMillis = when {
                    rawDob.isNullOrBlank() -> getLongFromDate(dobReadOnly.value ?: "")
                    rawDob.contains("Year", ignoreCase = true) -> getLongFromDate(dobReadOnly.value ?: "")
                    else -> getLongFromDate(rawDob)
                }

                val currentAge = getAgeFromDob(dobMillis)

                currentAge.takeIf { it > 0 && !ageAtMarriage.value.isNullOrEmpty() }
                    ?.let {

                        validateEmptyOnEditText(ageAtMarriage)
                        ageAtMarriage.max = currentAge.toLong()
                        validateIntMinMax(ageAtMarriage)

                        val enteredAgeAtMarriage = ageAtMarriage.value!!.toIntOrNull() ?: return@let

                        val dobCal = Calendar.getInstance()
                        dobCal.timeInMillis = dobMillis

                        val birthYear = dobCal.get(Calendar.YEAR)

                        val marriageYear = birthYear + enteredAgeAtMarriage


                        val marriageCal = Calendar.getInstance().apply {
                            timeInMillis = dobMillis
                            set(Calendar.YEAR, marriageYear)
                        }


                        dateOfMarriage.value = getDateFromLong(marriageCal.timeInMillis)

                        dateOfMarriage.max = Calendar.getInstance().timeInMillis

                        dateOfMarriage.min = marriageCal.timeInMillis

                        triggerDependants(
                            source = ageAtMarriage,
                            passedIndex = it,
                            triggerIndex = it,
                            target = dateOfMarriage
                        )
                    } ?: -1

                return 0
            }

            dateOfMarriage.id -> {
                val rawDob = agePopup.value
                val dobMillis = when {
                    rawDob.isNullOrBlank() -> getLongFromDate(dobReadOnly.value ?: "")
                    rawDob.contains("Year", ignoreCase = true) -> getLongFromDate(dobReadOnly.value ?: "")
                    else -> getLongFromDate(rawDob)
                }

                val marriageDateMillis = getLongFromDate(dateOfMarriage.value ?: "")

                if (dobMillis > 0L && marriageDateMillis > 0L) {
                    val calculatedAge = calculateAgeAtMarriage(dobMillis, marriageDateMillis)
                    calculatedAge?.let {
                        ageAtMarriage.value = it.toString()
                    }
                }

                return 0
            }

            childRegisteredAtSchool.id -> {
                if ((getAgeFromDob(getLongFromDate(agePopup.value))) in 3..6) {
                    typeOfSchool.required = true
                }
                triggerDependants(
                    source = childRegisteredAtSchool,
                    passedIndex = index,
                    triggerIndex = 0,
                    target = typeOfSchool
                )
            }

            gender.id -> {
                relationToHead.value = null
                maritalStatus.value = null
                reproductiveStatus.value = null

                maritalStatus.inputType = DROPDOWN
                reproductiveStatus.inputType = DROPDOWN
                relationToHead.inputType = DROPDOWN

                maritalStatus.entries = when (index) {
                    1 -> maritalStatusFemale
                    else -> maritalStatusMale
                }

                maritalStatus.arrayId = when (index) {
                    1 -> R.array.nbr_marital_status_female_array
                    else -> R.array.nbr_marital_status_male_array

                }

                relationToHead.entries = when (index) {
                    0 -> relationToHeadListMale
                    1 -> relationToHeadListFemale
                    else -> relationToHeadListDefault
                }

                relationToHead.arrayId = when (index) {
                    0 -> R.array.nbr_relationship_to_head_male
                    1 -> R.array.nbr_relationship_to_head_female
                    else -> R.array.nbr_relationship_to_head
                }
                val listChanged = if (hasThirdPage()) {

                    Log.e("ThirdPage","isThird")
                    updateReproductiveOptionsBasedOnAgeGender(formId = gender.id)
                    triggerDependants(
                        source = rchId,
                        addItems = listOf(reproductiveStatus),
                        removeItems = emptyList(),
                        position = -2
                    )
                } else {
                    fatherName.required = false
                    motherName.required = false

                    triggerDependants(
                        source = rchId,
                        removeItems = listOf(reproductiveStatus),
                        addItems = emptyList()
                    )
                } != -1
                val listChanged2 = triggerDependants(
                    source = gender,
                    removeItems = listOf(otherRelationToHead),
                    addItems = emptyList()
                ) != -1
                if (listChanged || listChanged2)
                    1
                else
                    -1
            }

            maritalStatus.id -> {
                if (index == 0 && isBenParentOfHoF()) {
                    maritalStatus.errorText = "Parents cannot be unmarried!"
                }



                when (maritalStatus.value) {

                    maritalStatus.entries!![0] -> {
                        fatherName.required = false
                        motherName.required = false
                        updateReproductiveOptionsBasedOnAgeGender(formId = maritalStatus.id)
                        return triggerDependants(
                            source = maritalStatus,
                            addItems = emptyList(),
                            removeItems = listOf(
                                spouseName,
                                husbandName,
                                wifeName,
                                ageAtMarriage,
                                haveChildren,
                            )
                        )
                    }

                    maritalStatus.entries!![1] -> {
                        fatherName.required = false
                        motherName.required = false
                        husbandName.required = true
                        wifeName.required = true
                        wifeName.allCaps = true
                        husbandName.inputType = EDIT_TEXT
                        wifeName.inputType = EDIT_TEXT
                        updateReproductiveOptionsBasedOnAgeGender(formId = maritalStatus.id)

                        val savedHusbandName = husbandName.value
                        val savedWifeName = wifeName.value
                        val savedSpouseName = spouseName.value
                        val savedAgeAtMarriage = ageAtMarriage.value
                        val savedHaveChildren = haveChildren.value

                        val result = triggerDependants(
                            source = motherName, addItems = when (gender.value) {
                                gender.entries!![0] -> listOf(wifeName, ageAtMarriage)
                                gender.entries!![1] -> listOf(husbandName, ageAtMarriage, haveChildren)
                                else -> listOf(spouseName, ageAtMarriage)
                            }, removeItems = listOf(
                                wifeName,
                                husbandName,
                                spouseName,
                                ageAtMarriage,
                                haveChildren
                            )
                        )

                        if (!savedHusbandName.isNullOrBlank()) husbandName.value = savedHusbandName
                        if (!savedWifeName.isNullOrBlank()) wifeName.value = savedWifeName
                        if (!savedSpouseName.isNullOrBlank()) spouseName.value = savedSpouseName
                        if (!savedAgeAtMarriage.isNullOrBlank()) ageAtMarriage.value = savedAgeAtMarriage
                        if (!savedHaveChildren.isNullOrBlank()) haveChildren.value = savedHaveChildren

                        if (relationToHead.value == relationToHead.entries!![0]) {
                            husbandName.value = hof?.fatherName
                        }
                        if (relationToHead.value == relationToHead.entries!![1]) {
                            wifeName.value = hof?.motherName
                        }
                        return result
                    }

                    else -> {
                        // Husband name is mandatory for Divorced too (FLW-1199); wife / spouse name stay optional when Divorced.
                        husbandName.required = true
                        wifeName.required = maritalStatus.value != maritalStatus.entries!![2]
                        spouseName.required = maritalStatus.value != maritalStatus.entries!![2]
                        wifeName.allCaps = true
                        fatherName.required = false
                        motherName.required = false
                        updateReproductiveOptionsBasedOnAgeGender(formId = maritalStatus.id)

                        val savedHusbandName = husbandName.value
                        val savedWifeName = wifeName.value
                        val savedSpouseName = spouseName.value
                        val savedAgeAtMarriage = ageAtMarriage.value
                        val savedHaveChildren = haveChildren.value

                        val result = triggerDependants(
                            source = motherName, addItems = when (gender.value) {
                                gender.entries!![0] -> listOf(wifeName, ageAtMarriage)
                                gender.entries!![1] -> listOf(husbandName, ageAtMarriage, haveChildren)
                                else -> listOf(spouseName, ageAtMarriage)
                            }, removeItems = listOf(
                                wifeName,
                                husbandName,
                                spouseName,
                                ageAtMarriage,
                                haveChildren
                            )
                        )

                        if (!savedHusbandName.isNullOrBlank()) husbandName.value = savedHusbandName
                        if (!savedWifeName.isNullOrBlank()) wifeName.value = savedWifeName
                        if (!savedSpouseName.isNullOrBlank()) spouseName.value = savedSpouseName
                        if (!savedAgeAtMarriage.isNullOrBlank()) ageAtMarriage.value = savedAgeAtMarriage
                        if (!savedHaveChildren.isNullOrBlank()) haveChildren.value = savedHaveChildren

                        return result
                    }
                }
            }

            haveChildren.id -> {
                if (haveChildren.entries != null) {
                    val yesIndex = 0
                    val current = haveChildren.getPosition()
                    setIsAddingChildren(current == yesIndex)
                }
                0
            }

            abhaIdCheck.id -> {
                triggerDependants(
                    source = abhaIdCheck,
                    passedIndex = index,
                    triggerIndex = 0,
                    target = listOf(abhaIdInput, abhaSubmitBtn)
                )
            }

            abhaIdInput.id -> {
                validateAbhaOrAyushmanIdOnEditText(abhaIdInput)
            }
            otherRelationToHead.id -> {
                validateEmptyOnEditText(otherRelationToHead)
            }

            otherMobileNoOfRelation.id -> {
                validateEmptyOnEditText(otherMobileNoOfRelation)
            }

            fatherName.id -> {
                validateEmptyOnEditText(fatherName)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(fatherName)
            }

            motherName.id -> {
                validateEmptyOnEditText(motherName)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(motherName)
            }

            husbandName.id -> {
                validateEmptyOnEditText(husbandName)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(husbandName)
            }

            wifeName.id -> {
                validateEmptyOnEditText(wifeName)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(wifeName)
            }

            spouseName.id -> {
                validateEmptyOnEditText(spouseName)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(spouseName)
            }

            tempraryContactNo.id -> {
                if (!isMitaninVariant) {
                    validateEmptyOnEditText(tempraryContactNo)
                    validateMobileNumberOnEditText(tempraryContactNo)
                    if (tempraryContactNo.value!!.isEmpty()) {
                        triggerforHide(
                            source = tempraryContactNoBelongsto,
                            passedIndex = index,
                            triggerIndex = index,
                            target = sendOtpBtn
                        )
                    } else if (tempraryContactNo.value!!.length >= 10) {
                        triggerDependants(
                            source = tempraryContactNoBelongsto,
                            passedIndex = index,
                            triggerIndex = index,
                            target = sendOtpBtn
                        )
                    } else {
                        triggerforHide(
                            source = tempraryContactNoBelongsto,
                            passedIndex = index,
                            triggerIndex = index,
                            target = sendOtpBtn
                        )
                    }
                }
                -1
            }

            contactNumber.id -> {
                validateEmptyOnEditText(contactNumber)
                validateMobileNumberOnEditText(contactNumber)
            }

            sendOtpBtn.id -> {
                if (!isMitaninVariant && sendOtpBtn.isEnabled) {
                    triggerDependants(
                        source = sendOtpBtn,
                        passedIndex = index,
                        triggerIndex = index,
                        target = otpField
                    )
                }
                return 0
            }

            mobileNoOfRelation.id -> {
                contactNumber.value = null
                when (index) {
                    0, 1, 2, 3 -> {
                        val isHusbandNumberForWifeHoF =
                            index == 1 && relationToHead.value == relationToHead.getStringFromPosition(
                                5
                            )
                        val isSonOrDaughterOfHoF =
                            index == 3 && (relationToHead.value == relationToHead.getStringFromPosition(
                                9
                            ) || relationToHead.value == relationToHead.getStringFromPosition(
                                10
                            ))
                        if (isHusbandNumberForWifeHoF || isSonOrDaughterOfHoF) {
                            contactNumber.value = familyHeadPhoneNo
                        }
                        triggerDependants(
                            source = mobileNoOfRelation,
                            removeItems = listOf(otherMobileNoOfRelation),
                            addItems = emptyList(),
                        )
                    }

                    4 -> {

                        val ret = triggerDependants(
                            source = mobileNoOfRelation,
                            addItems = emptyList(),
                            removeItems = listOf(otherMobileNoOfRelation)
                        )
                        contactNumber.errorText = null
                        contactNumber.value = familyHeadPhoneNo
                        ret

                    }

                    else -> {
                        contactNumber.errorText = null
                        triggerDependants(
                            source = mobileNoOfRelation,
                            removeItems = emptyList(),
                            addItems = listOf(otherMobileNoOfRelation)
                        )
                    }
                }
            }


            relationToHead.id -> {
                triggerDependants(
                    source = relationToHead,
                    passedIndex = index,
                    triggerIndex = relationToHead.entries!!.indexOf(otherRelationLabel),
                    target = otherRelationToHead
                )
            }

            religion.id -> {
                triggerDependants(
                    source = religion, passedIndex = index, triggerIndex = 7, target = otherReligion
                )
            }

            otherReligion.id -> validateEmptyOnEditText(otherReligion)
            rchId.id -> validateRchIdOnEditText(rchId)
            birthCertificateNumber.id -> validateBirthCertificateNumber(birthCertificateNumber)

            else -> -1
        }
    }

    suspend fun prefillFromAyushmanCard(member: FamilyMember) {
        member.name?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }?.let { fullName ->
            val parts = fullName.split(" ")
            if (parts.size >= 2) {
                setValueById(firstName.id, parts.dropLast(1).joinToString(" "))
                setValueById(lastName.id, parts.last())
                lastName.isEnabled = false
                updateList(lastName.id, getIndexById(lastName.id))
            } else {
                setValueById(firstName.id, fullName)
            }
            firstName.isEnabled = false
            updateList(firstName.id, getIndexById(firstName.id))
            firstName.errorText = null
            lastName.errorText = null
        }

        // Prefer the real DOB; fall back to an age-derived approximate DOB when the card response
        // carries only `age` (the SECC `dob` is often blank/year-only). agePopup is an AGE_PICKER,
        // so an age-based DOB is the intended representation and the worker can still fine-tune it.
        (parseAyushmanDobToFormDate(member.dob) ?: approxFormDateFromAge(member.age))?.let { dobStr ->
            setValueById(agePopup.id, dobStr)
            updateList(agePopup.id, getIndexById(agePopup.id))
        }

        mapAyushmanGenderToIndex(member.gender)?.let { genderIndex ->
            gender.entries?.getOrNull(genderIndex)?.let { entry ->
                setValueById(gender.id, entry)
                updateList(gender.id, genderIndex)
            }
        }

        sanitizeAyushmanMobile(member.mobileNo)?.let { mobile ->
            val selfIndex = 0
            mobileNoOfRelation.entries?.getOrNull(selfIndex)?.let { selfEntry ->
                setValueById(mobileNoOfRelation.id, selfEntry)
                updateList(mobileNoOfRelation.id, selfIndex)
            }
            setValueById(contactNumber.id, mobile)
            updateList(contactNumber.id, getIndexById(contactNumber.id))
        }

        prefilledAbhaId = member.abhId?.trim()?.takeIf { it.isNotEmpty() }
        prefilledFamilyId = member.familyId?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun mapAyushmanGenderToIndex(raw: String?): Int? {
        return when (raw?.trim()?.lowercase(Locale.ENGLISH)) {
            "1", "m", "male" -> 0
            "2", "f", "female" -> 1
            "3", "t", "tg", "other", "others", "transgender" -> 2
            else -> null
        }
    }

    private fun sanitizeAyushmanMobile(raw: String?): String? {
        val digits = raw?.filter { it.isDigit() }.orEmpty()
        val tenDigit = when {
            digits.length == 10 -> digits
            digits.length > 10 -> digits.takeLast(10)
            else -> return null
        }
        return tenDigit.takeIf { it.first() in '6'..'9' }
    }

    /** Approximate DOB (today minus [rawAge] years) as a "dd-MM-yyyy" string for the age picker. */
    private fun approxFormDateFromAge(rawAge: String?): String? {
        val age = rawAge?.trim()?.toIntOrNull()?.takeIf { it in 0..120 } ?: return null
        val cal = Calendar.getInstance()
        cal.add(Calendar.YEAR, -age)
        return getDateFromLong(cal.timeInMillis)
    }

    private fun parseAyushmanDobToFormDate(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd", "dd-MM-yyyy", "dd/MM/yyyy", "MM/dd/yyyy", "yyyy/MM/dd"
        )
        for (pattern in patterns) {
            try {
                val millis = SimpleDateFormat(pattern, Locale.ENGLISH)
                    .apply { isLenient = false }
                    .parse(value)?.time ?: continue
                if (millis > System.currentTimeMillis()) return null
                if (getAgeFromDob(millis) !in 0..120) return null
                return getDateFromLong(millis)
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    private fun handleForAgeDob(formId: Int): Int {
        if (formId == agePopup.id) {
            if (agePopup.errorText == null) {
                ageAtMarriage.value = null
                val ageAtMarriageMax = if (isBenParentOfHoF())
                    getAgeFromDob(getLongFromDate(agePopup.value)) - (hof?.dob?.let {
                        getAgeFromDob(
                            it
                        )
                    } ?: 0)
                else
                    getAgeFromDob(getLongFromDate(agePopup.value))
                ageAtMarriage.max = ageAtMarriageMax.toLong()
            }

            val age = getAgeFromDob(getLongFromDate(agePopup.value))
            val genderIsFemale = gender.value == gender.entries?.get(1)

            if (benIfDataExist == null) {

                reproductiveStatus.inputType = DROPDOWN

                when {

                    !genderIsFemale -> {
                        reproductiveStatus.entries = emptyList<String>().toTypedArray()
                    }

                    age in 15..19 -> when (maritalStatus.value) {
                        maritalStatus.entries!![0] -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array1)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array1
                        }
                        maritalStatus.entries!![1] -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array2)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array2
                        }
                        else -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array2)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array2
                        }
                    }

                    age in 20..49 -> when (maritalStatus.value) {
                        maritalStatus.entries!![0] -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array3)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array3
                        }
                        maritalStatus.entries!![1] -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array4)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array4
                        }
                        else -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array4)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array4
                        }
                    }

                    age >= 50 -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array5)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array5
                    }

                    else -> reproductiveStatus.entries = emptyList<String>().toTypedArray()

                }

                reproductiveStatus.value = null
                if (reproductiveStatus.entries?.size == 1) {
                    reproductiveStatus.value = reproductiveStatus.entries?.get(0)
                }

            } else {

                val saved = benIfDataExist
                if (saved != null) {
                    val storedEnglishStatus = saved.genDetails?.reproductiveStatus
                    reproductiveStatus.value = if (storedEnglishStatus != null) {
                        listOf(
                            R.array.nbr_reproductive_status_array1,
                            R.array.nbr_reproductive_status_array2,
                            R.array.nbr_reproductive_status_array3,
                            R.array.nbr_reproductive_status_array4,
                            R.array.nbr_reproductive_status_array5
                        ).firstNotNullOfOrNull { getLocalValueInArray(it, storedEnglishStatus) } ?: storedEnglishStatus
                    } else null
                }
                reproductiveStatus.inputType = DROPDOWN

                when {

                    !genderIsFemale -> {
                        reproductiveStatus.entries = emptyList<String>().toTypedArray()
                    }

                    age in 15..19 -> when (maritalStatus.value) {
                        maritalStatus.entries!![0] -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array1)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array1
                        }
                        maritalStatus.entries!![1] -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array2)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array2
                        }
                        else -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array2)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array2
                        }
                    }

                    age in 20..49 -> when (maritalStatus.value) {
                        maritalStatus.entries!![0] -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array3)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array3
                        }
                        maritalStatus.entries!![1] -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array4)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array4
                        }
                        else -> {
                            reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array4)
                            reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array4
                        }
                    }

                    age >= 50 -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array5)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array5
                    }

                    else -> reproductiveStatus.entries = emptyList<String>().toTypedArray()

                }

            }
        }

        val listChanged = if (hasThirdPage()) triggerDependants(
            source = rchId,
            addItems = listOf(reproductiveStatus),
            removeItems = emptyList(),
            position = -2
        ) else {
            fatherName.required = false
            motherName.required = false
            triggerDependants(
                source = rchId,
                removeItems = listOf(reproductiveStatus),
                addItems = emptyList()
            )
        } != -1

        val listChanged2 = triggerDependants(
            age = getAgeFromDob(getLongFromDate(agePopup.value)),
            ageTriggerRange = Range(4, 14),
            target = childRegisteredAtSchool,
            placeAfter = religion,
            targetSideEffect = listOf(typeOfSchool)
        ) != -1

        val listChanged3 =
            if (isNonHouseholdMode || maritalStatus.inputType == TEXT_VIEW) -1 else {

                if (getYearsFromDate(agePopup.value.toString()) <= Konstants.maxAgeForAdolescent) {
                    fatherName.required = false
                    motherName.required = false

                    triggerDependants(
                        source = rchId,
                        addItems = listOf(birthCertificateNumber, placeOfBirth),
                        removeItems = listOf(
                            husbandName,
                            wifeName,
                            spouseName,
                            ageAtMarriage,
                            dateOfMarriage,
                            maritalStatus,
                            reproductiveStatus,
                            haveChildren
                        ),
                        position = -2
                    )

                } else {
                    val isStale = maritalStatus.value == null ||
                            maritalStatus.entries?.contains(maritalStatus.value) != true
                    if (isStale) {
                        maritalStatus.value = null
                    }
                    triggerDependants(
                        source = gender,
                        removeItems = listOf(birthCertificateNumber, placeOfBirth),
                        addItems = listOf(maritalStatus)
                    )
                    if (gender.value == gender.entries!![1]) {
                        triggerDependants(
                            source = rchId,
                            removeItems = listOf(),
                            addItems = listOf(reproductiveStatus),
                            position = -2
                        )

                    } else {
                        triggerDependants(
                            source = rchId,
                            removeItems = listOf(reproductiveStatus),
                            addItems = listOf()
                        )
                    }
                }
            } != -1

        val listChanged4 =
            if (isNonHouseholdMode || maritalStatus.inputType == TEXT_VIEW) -1 else {
                if (getYearsFromDate(agePopup.value.toString()) <= Konstants.maxAgeForAdolescent || gender.value == gender.entries!![1]) {
                    triggerDependants(
                        source = religion,
                        removeItems = emptyList(),
                        addItems = listOf(rchId)
                    )
                } else {
                    triggerDependants(
                        source = religion,
                        removeItems = listOf(rchId),
                        addItems = emptyList()
                    )
                }
            } != -1

        return if (listChanged || listChanged2 || listChanged3 || listChanged4) 1 else -1
    }

    private fun getReproductiveStatusEnglishValue(): String {
        val localized = reproductiveStatus.value?.trim() ?: return ""
        return listOf(
            R.array.nbr_reproductive_status_array1,
            R.array.nbr_reproductive_status_array2,
            R.array.nbr_reproductive_status_array3,
            R.array.nbr_reproductive_status_array4,
            R.array.nbr_reproductive_status_array5
        ).firstNotNullOfOrNull { getEnglishValueInArray(it, localized) } ?: localized
    }

    /**
     * Status of Women for the read-only page. The stored English label is authoritative (edit mode
     * restores from it too): the numeric id is re-mapped on push/pull (Ben.asPostModel, BenRepo pull)
     * and never lined up with the default option array, so decoding it here showed wrong or blank
     * values (FLW-1152, FLW-1199). The id branch is a fallback for records saved without a label.
     */
    private fun getReadModeReproductiveStatus(saved: BenRegCache): String? {
        val gen = saved.genDetails ?: return null
        val isUnmarried = gen.maritalStatusId == 1
        val storedEnglish = gen.reproductiveStatus?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
        if (storedEnglish != null) {
            // Sterilisation recorded against an unmarried woman is stale data and stays hidden.
            if (storedEnglish == "Permanently Sterilised" && isUnmarried) return ""
            return localizeReproductiveStatus(storedEnglish)
        }
        return when (val statusId = gen.reproductiveStatusId) {
            5 -> if (saved.isMarried) reproductiveStatus.entries?.lastOrNull() else resources.getString(R.string.dd_ag)
            6 -> if (isUnmarried) "" else localizeReproductiveStatus("Permanently Sterilised")
            else -> reproductiveStatus.getStringFromPosition(statusId)
        }
    }

    private fun localizeReproductiveStatus(english: String): String =
        listOf(
            R.array.nbr_reproductive_status_array1,
            R.array.nbr_reproductive_status_array2,
            R.array.nbr_reproductive_status_array3,
            R.array.nbr_reproductive_status_array4,
            R.array.nbr_reproductive_status_array5
        ).firstNotNullOfOrNull { getLocalValueInArray(it, english) } ?: english

    private fun validateReproductiveStatusField(genderIsFemale: Boolean, age: Int): Int {
        val reproEnglish = getReproductiveStatusEnglishValue()
        if ((genderIsFemale &&
                    age in 15..19 &&
                    maritalStatus.value == maritalStatus.entries!![1] &&
                    reproEnglish == "Adolescent Girl") ||
            (genderIsFemale &&
                    age in 20..49 &&
                    maritalStatus.value == maritalStatus.entries!![1] &&
                    reproEnglish == "Not Applicable")) {
            reproductiveStatus.inputType = DROPDOWN

        }
        return 1
    }

    private fun isBenParentOfHoF(): Boolean {
        val value = relationToHead.value ?: return false
        val parentRelations = setOf(
            relationToHeadListDefault[0],  // Mother
            relationToHeadListDefault[1],  // Father
            relationToHeadListDefault[10], // Grand Father
            relationToHeadListDefault[11], // Grand Mother
            relationToHeadListDefault[12], // Father in Law
            relationToHeadListDefault[13], // Mother in Law
        )
        return value in parentRelations
    }

    fun getIndexOfAgeAtMarriage() = getIndexOfElement(ageAtMarriage)
    fun getIndexOfContactNumber() = getIndexOfElement(contactNumber)
    fun getIndexOfMaritalStatus() = getIndexOfElement(maritalStatus)
    fun getTempMobileNoStatus() = getIndexOfElement(tempraryContactNo)


    override fun mapValues(cacheModel: FormDataModel, pageNumber: Int) {
        (cacheModel as BenRegCache).let { ben ->
            // Page 001
            ben.isDeathValue = beneficiaryStatus.value
            ben.isDeath = beneficiaryStatus.entries?.indexOf(beneficiaryStatus.value ?: "") == 1
            ben.dateOfDeath = dateOfDeath.value
            ben.timeOfDeath = timeOfDeath.value
            ben.reasonOfDeath = reasonOfDeath.value
            ben.reasonOfDeathId =
                reasonOfDeath.entries?.indexOf(reasonOfDeath.value ?: "")?.takeIf { it != -1 } ?: -1
            ben.placeOfDeath = placeOfDeath.value
            ben.placeOfDeathId =
                placeOfDeath.entries?.indexOf(placeOfDeath.value ?: "")?.takeIf { it != -1 } ?: -1
            ben.otherPlaceOfDeath = otherPlaceOfDeath.value


            ben.userImage = pic.value
            ben.regDate = getLongFromDate(dateOfReg.value)
            ben.firstName = firstName.value
            ben.lastName = lastName.value
            val dobValue = agePopup.value
            val actualDob = when {
                dobValue.isNullOrBlank() -> dobReadOnly.value
                dobValue.contains("Year", ignoreCase = true) -> dobReadOnly.value
                else -> dobValue
            }
            if (actualDob.isNullOrBlank()) {
                Timber.e("DOB is null or blank — skipping")
            } else {
                ben.dob = getLongFromDate(actualDob)
                ben.age = getAgeFromDob(getLongFromDate(actualDob))
            }
            ben.ageUnitId = 3
            ben.ageUnit = AgeUnit.YEARS
            ben.isAdult = ben.ageUnit == AgeUnit.YEARS && ben.age >= 15
            ben.isKid = !ben.isAdult
            ben.genderId = when (gender.value) {
                gender.entries!![0] -> 1
                gender.entries!![1] -> 2
                gender.entries!![2] -> 3
                else -> 0
            }
            ben.gender = when (ben.genderId) {
                1 -> MALE
                2 -> FEMALE
                3 -> TRANSGENDER
                else -> null
            }
            ben.fatherName = fatherName.value
            ben.motherName = motherName.value
            ben.familyHeadRelationPosition = if (isHoF) 19 else {
                val sourceRelationPosition = relationToHeadListDefault.indexOf(relationToHead.value)
                if (sourceRelationPosition >= 0) {
                    sourceRelationPosition + 1
                } else {
                    resources.getStringArray(R.array.nbr_relationship_to_head)
                        .indexOf(relationToHead.value) + 1
                }
            }
            ben.familyHeadRelation = getEnglishValueInArray(
                R.array.nbr_relationship_to_head_src,
                relationToHead.value
            ) ?: getEnglishValueInArray(
                R.array.nbr_relationship_to_head,
                relationToHead.value
            ) ?: relationToHead.value
            ben.familyHeadRelationOther = otherRelationToHead.value
            ben.mobileNoOfRelationId = if (isHoF) 1 else mobileNoOfRelation.getPosition()
            ben.tempMobileNoOfRelationId = if (isMitaninVariant) 0 else if (isHoF) 1 else tempraryContactNoBelongsto.getPosition()
            ben.mobileNoOfRelation =
                mobileNoOfRelation.getEnglishStringFromPosition(ben.mobileNoOfRelationId)
            ben.mobileOthers = otherMobileNoOfRelation.value
            ben.contactNumber =
                if (ben.mobileNoOfRelationId == 5) familyHeadPhoneNo!!.toLong() else contactNumber.value!!.toLong()
            ben.communityId = community.getPosition()
            ben.community = community.getEnglishStringFromPosition(ben.communityId)
            ben.religionId = religion.getPosition()
            ben.religion = religion.getEnglishStringFromPosition(ben.religionId)
            ben.religionOthers = otherReligion.value
            ben.kidDetails?.childRegisteredSchoolId = childRegisteredAtSchool.getPosition()
            ben.kidDetails?.childRegisteredSchool =
                childRegisteredAtSchool.getEnglishStringFromPosition(childRegisteredAtSchool.getPosition())

            ben.kidDetails?.typeOfSchoolId = typeOfSchool.getPosition()
            ben.kidDetails?.typeOfSchool =
                typeOfSchool.getEnglishStringFromPosition(typeOfSchool.getPosition())
            ben.rchId = rchId.value

            ben.genDetails?.maritalStatusId = maritalStatus.getPosition()
            ben.genDetails?.maritalStatus =
                maritalStatus.getEnglishStringFromPosition(ben.genDetails?.maritalStatusId ?: 0)
            ben.genDetails?.spouseName = husbandName.value.takeIf { !it.isNullOrEmpty() }
                ?: wifeName.value.takeIf { !it.isNullOrEmpty() }
                        ?: spouseName.value.takeIf { !it.isNullOrEmpty() }
            ben.genDetails?.ageAtMarriage =
                ageAtMarriage.value?.toInt() ?: 0
            ben.genDetails?.marriageDate = calculateMarriageDate(ben.genDetails?.ageAtMarriage!!, ben.dob)

            ben.genDetails?.let { gen ->
                val selectedValue = getReproductiveStatusEnglishValue()
                val reproductiveMap = mapOf(
                    "Eligible Couple" to 1,
                    "Pregnant Woman" to 2,
                    "Postnatal Mother" to 3,
                    "Elderly Woman" to 4,
                    "Adolescent Girl" to 5,
                    "Permanently Sterilised" to 6,
                    "Not Applicable" to 7
                )

                val selectedId = reproductiveMap[selectedValue] ?: 0

                gen.reproductiveStatusId = selectedId
                gen.reproductiveStatus = selectedValue
            }

            ben.kidDetails?.birthCertificateNumber =
                birthCertificateNumber.value

            ben.kidDetails?.birthPlaceId =
                placeOfBirth.getPosition()
            ben.kidDetails?.birthPlace =
                placeOfBirth.getEnglishStringFromPosition(placeOfBirth.getPosition())
            ben.kidDetails?.placeName = otherPlaceOfBirth.value
            ben.kidDetails?.facilityId = facility.getPosition()
            ben.kidDetails?.facilityOther = otherFacility.value

            ben.kidDetails?.conductedDeliveryId =
                whoConductedDelivery.getPosition()
            ben.kidDetails?.conductedDelivery =
                whoConductedDelivery.getEnglishStringFromPosition(whoConductedDelivery.getPosition())

            ben.kidDetails?.conductedDeliveryOther =
                otherWhoConductedDelivery.value

            ben.kidDetails?.deliveryTypeId =
                typeOfDelivery.getPosition()
            ben.kidDetails?.deliveryType =
                typeOfDelivery.getEnglishStringFromPosition(typeOfDelivery.getPosition())

            ben.kidDetails?.complicationsId =
                complicationsDuringDelivery.getPosition()
            ben.kidDetails?.complications =
                complicationsDuringDelivery.getEnglishStringFromPosition(complicationsDuringDelivery.getPosition())

            ben.kidDetails?.feedingStartedId =
                breastFeedWithin1Hr.getPosition()
            ben.kidDetails?.feedingStarted =
                breastFeedWithin1Hr.getEnglishStringFromPosition(breastFeedWithin1Hr.getPosition())

            ben.kidDetails?.birthDosageId =
                birthDose.getPosition()
            ben.kidDetails?.birthDosage =
                birthDose.getEnglishStringFromPosition(ben.kidDetails!!.birthDosageId)

            ben.kidDetails?.birthBCG =
                birthDoseGiven.value?.contains(birthDoseGiven.entries!![0]) ?: false
            ben.kidDetails?.birthHepB =
                birthDoseGiven.value?.contains(birthDoseGiven.entries!![1]) ?: false
            ben.kidDetails?.birthOPV =
                birthDoseGiven.value?.contains(birthDoseGiven.entries!![2]) ?: false
            ben.kidDetails?.termId =
                term.getPosition()
            ben.kidDetails?.term = term.getEnglishStringFromPosition(term.getPosition())

            ben.kidDetails?.gestationalAgeId =
                termGestationalAge.getPosition()
            ben.kidDetails?.gestationalAge =
                termGestationalAge.getEnglishStringFromPosition(termGestationalAge.getPosition())

            ben.kidDetails?.corticosteroidGivenMotherId =
                corticosteroidGivenAtLabor.getPosition()
            ben.kidDetails?.corticosteroidGivenMother =
                corticosteroidGivenAtLabor.getEnglishStringFromPosition(corticosteroidGivenAtLabor.getPosition())

            ben.kidDetails?.criedImmediatelyId =
                babyCriedImmediatelyAfterBirth.getPosition()
            ben.kidDetails?.criedImmediately =
                babyCriedImmediatelyAfterBirth.getEnglishStringFromPosition(
                    babyCriedImmediatelyAfterBirth.getPosition()
                )
            ben.kidDetails?.birthDefectsId =
                anyDefectAtBirth.getPosition()
            ben.kidDetails?.birthDefects =
                anyDefectAtBirth.getEnglishStringFromPosition(anyDefectAtBirth.getPosition())

            ben.kidDetails?.heightAtBirth =
                babyHeight.value?.takeIf { it.isNotEmpty() }?.toDouble() ?: 0.0
            ben.kidDetails?.weightAtBirth =
                babyWeight.value?.takeIf { it.isNotEmpty() }?.toDouble() ?: 0.0


            ben.kidDetails?.birthCertificateFileBackView = fileUploadBack.value
            ben.kidDetails?.birthCertificateFileFrontView = fileUploadFront.value
            ben.isDraft = false
            ben.isConsent = isOtpVerified
            ben.isSpouseAdded = if (isAddSppouse == 1) {
                true
            } else {
                when (ben.familyHeadRelationPosition) {
                    5 -> true
                    6 -> true
                    else -> false
                }
            }
            ben.isChildrenAdded = false
            ben.isMarried = (maritalStatus.getPosition() == 2)
            ben.doYouHavechildren = (haveChildren.getPosition() == 1)

            if (prefilledAbhaId != null || prefilledFamilyId != null) {
                val hid = ben.healthIdDetails
                    ?: BenHealthIdDetails().also { ben.healthIdDetails = it }
                prefilledAbhaId?.let { hid.healthIdNumber = it }
                prefilledFamilyId?.let { hid.familyId = it }
            }
        }
    }

    fun updateHouseholdWithHoFDetails(household: HouseholdCache, ben: BenRegCache) {
        household.family?.familyHeadName = ben.firstName
        household.family?.familyName = ben.lastName
    }

    fun setImageUriToFormElement(lastImageFormId: Int, dpUri: Uri) {

        if (lastImageFormId == 46) {
            fileUploadFront.value = dpUri.toString()
            fileUploadFront.errorText = null

        } else if (lastImageFormId == 47){
            fileUploadBack.value = dpUri.toString()
            fileUploadBack.errorText = null

        } else {
            pic.value = dpUri.toString()
            pic.errorText = null

        }

    }


    fun yearsAgo(years: Int): Long {
        return Calendar.getInstance().apply {
            val today = Calendar.getInstance().setToStartOfTheDay()
            timeInMillis = today.timeInMillis
            add(Calendar.YEAR, -years)
        }.timeInMillis
    }

    private fun updateReproductiveOptionsBasedOnAgeGender(formId: Int): Int {
        val age = getAgeFromDob(getLongFromDate(agePopup.value))
        val genderIsFemale = gender.value == gender.entries?.get(1)

        if (benIfDataExist == null) {
            if (genderIsFemale) {
                reproductiveStatus.inputType = DROPDOWN
            }

            when {

                !genderIsFemale -> {
                    reproductiveStatus.entries = emptyList<String>().toTypedArray()
                }

                age in 15..19 -> when (maritalStatus.value) {
                    maritalStatus.entries!![0] -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array1)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array1
                    }
                    maritalStatus.entries!![1] -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array2)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array2
                    }
                    else -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array2)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array2
                    }
                }

                age in 20..49 -> when (maritalStatus.value) {
                    maritalStatus.entries!![0] -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array3)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array3
                    }
                    maritalStatus.entries!![1] -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array4)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array4
                    }
                    else -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array4)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array4
                    }
                }

                age >= 50 -> {
                    reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array5)
                    reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array5
                }

                else -> reproductiveStatus.entries = emptyList<String>().toTypedArray()

            }

            val oldReproductiveValue = reproductiveStatus.value
            reproductiveStatus.value = null
            if (reproductiveStatus.entries?.size == 1) {
                reproductiveStatus.value = reproductiveStatus.entries?.get(0)
            } else if (oldReproductiveValue != null && reproductiveStatus.entries?.contains(oldReproductiveValue) == true) {
                reproductiveStatus.value = oldReproductiveValue
            }
            if (maritalStatus.value != null) {
                reproductiveStatus.inputType = DROPDOWN
            }
        } else {

            if (genderIsFemale) {
                reproductiveStatus.inputType = DROPDOWN
            }

            when {

                !genderIsFemale -> {
                    reproductiveStatus.entries = emptyList<String>().toTypedArray()
                }

                age in 15..19 -> when (maritalStatus.value) {
                    maritalStatus.entries!![0] -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array1)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array1
                    }
                    maritalStatus.entries!![1] -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array2)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array2
                    }
                    else -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array2)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array2
                    }
                }

                age in 20..49 -> when (maritalStatus.value) {
                    maritalStatus.entries!![0] -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array3)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array3
                    }
                    maritalStatus.entries!![1] -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array4)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array4
                    }
                    else -> {
                        reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array4)
                        reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array4
                    }
                }

                age >= 50 -> {
                    reproductiveStatus.entries = resources.getStringArray(R.array.nbr_reproductive_status_array5)
                    reproductiveStatus.arrayId = R.array.nbr_reproductive_status_array5
                }

                else -> reproductiveStatus.entries = emptyList<String>().toTypedArray()

            }

            val oldReproductiveValue2 = reproductiveStatus.value
            reproductiveStatus.value = null
//            reproductiveStatus.entries = updatedReproductiveOptions.toTypedArray()
            if (reproductiveStatus.entries?.size == 1) {
                reproductiveStatus.value = reproductiveStatus.entries?.get(0)
            } else if (oldReproductiveValue2 != null && reproductiveStatus.entries?.contains(oldReproductiveValue2) == true) {
                reproductiveStatus.value = oldReproductiveValue2
            }
            validateReproductiveStatusField(genderIsFemale, age)

        }

        if (formId == agePopup.id) {

            val listChanged = if (hasThirdPage()) triggerDependants(
                source = rchId,
                addItems = listOf(reproductiveStatus),
                removeItems = emptyList(),
                position = -2
            ) else {
                fatherName.required = false
                motherName.required = false
                triggerDependants(
                    source = rchId,
                    removeItems = listOf(reproductiveStatus),
                    addItems = emptyList()
                )
            } != -1

            val listChanged2 = triggerDependants(
                age = getAgeFromDob(getLongFromDate(agePopup.value)),
                ageTriggerRange = Range(4, 14),
                target = childRegisteredAtSchool,
                placeAfter = religion,
                targetSideEffect = listOf(typeOfSchool)
            ) != -1

            val listChanged3 =
                if (isNonHouseholdMode || maritalStatus.inputType == TEXT_VIEW) -1 else {

                    if (getYearsFromDate(agePopup.value.toString()) <= Konstants.maxAgeForAdolescent) {
                        fatherName.required = false
                        motherName.required = false

                        triggerDependants(
                            source = rchId,
                            addItems = listOf(birthCertificateNumber, placeOfBirth),
                            removeItems = listOf(
                                husbandName,
                                wifeName,
                                spouseName,
                                ageAtMarriage,
                                dateOfMarriage,
                                maritalStatus,
                                reproductiveStatus,
                                haveChildren
                            ),
                            position = -2
                        )

                    } else {
                        if (gender.value == null) {
                            maritalStatus.value = null
                        }
                        triggerDependants(
                            source = gender,
                            removeItems = listOf(birthCertificateNumber, placeOfBirth),
                            addItems = listOf(maritalStatus)
                        )
                        if (gender.value == gender.entries!![1]) {
                            triggerDependants(
                                source = rchId,
                                removeItems = listOf(),
                                addItems = listOf(reproductiveStatus),
                                position = -2
                            )

                        } else {
                            triggerDependants(
                                source = rchId,
                                removeItems = listOf(reproductiveStatus),
                                addItems = listOf()
                            )
                        }
                    }
                } != -1

            val listChanged4 =
                if (isNonHouseholdMode || maritalStatus.inputType == TEXT_VIEW) -1 else {
                    if (getYearsFromDate(agePopup.value.toString()) <= Konstants.maxAgeForAdolescent || gender.value == gender.entries!![1]) {
                        triggerDependants(
                            source = religion,
                            removeItems = emptyList(),
                            addItems = listOf(rchId)
                        )
                    } else {
                        triggerDependants(
                            source = religion,
                            removeItems = listOf(rchId),
                            addItems = emptyList()
                        )
                    }
                } != -1

            return if (listChanged || listChanged2 || listChanged3 || listChanged4) 1 else -1

        } else {

            val listChanged = if (hasThirdPage()) triggerDependants(
                source = rchId,
                addItems = listOf(reproductiveStatus),
                removeItems = emptyList(),
                position = -2
            ) else {
                // fatherName.required = true
                // motherName.required = true
                triggerDependants(
                    source = rchId,
                    removeItems = listOf(reproductiveStatus),
                    addItems = emptyList()
                )
            }

            return listChanged

        }

    }

    private fun shouldShowMaternalDeath(gender: String?, dob: String?): Boolean {
        Log.v("valuesOfData", "dob:$dob")

        if (gender != "Female") return false
        val age = dob?.let { dobString ->
            val sdf = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            try {
                val date = sdf.parse(dobString)
                val dobInMillis = date?.time ?: return false
                getAgeFromDob(dobInMillis)
            } catch (e: Exception) {
                return false
            }
        } ?: return false
        return age in 15..49
    }

    private fun getMinDateFromRegistration(registrationDate: String): Long {
        return try {

            val sdf = SimpleDateFormat("dd-MM-yyyy", Locale.US)
            val date = sdf.parse(registrationDate)
            date?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }


    private fun initializeDeathFields(
        list: MutableList<FormElement>,
        saved: BenRegCache?,
        lastNameIndex: Int
    ) {
        list.add(lastNameIndex + 1, beneficiaryStatus)
        if (saved?.isDeath == true) {
            list.add(list.indexOf(beneficiaryStatus) + 1, dateOfDeath)
            list.add(list.indexOf(dateOfDeath) + 1, timeOfDeath)
            list.add(list.indexOf(timeOfDeath) + 1, reasonOfDeath)
            list.add(list.indexOf(reasonOfDeath) + 1, placeOfDeath)
            placeOfDeath.entries?.indexOf(saved.placeOfDeath)?.takeIf { it >= 0 }?.let { index ->
                if (index == 8) {
                    list.add(list.indexOf(placeOfDeath) + 1, otherPlaceOfDeath)
                }
            }
        }

        beneficiaryStatus.value = when (saved?.isDeath) {
            true -> BenStatus.Death.name
            false -> BenStatus.Alive.name
            null -> null
        }
        dateOfDeath.value = saved?.dateOfDeath
        timeOfDeath.value = saved?.timeOfDeath
        reasonOfDeath.value = saved?.reasonOfDeath
        placeOfDeath.value = saved?.placeOfDeath
        otherPlaceOfDeath.value = saved?.otherPlaceOfDeath
        /* */
        if (saved?.isDeath == true) {
            applyDeathLockState(list, isDeath = true)
        }
    }

    fun mapValueToBen(ben: BenRegCache?): Boolean {
        var isUpdated = false
        val rchIdFromBen = ben?.rchId?.takeIf { it.isNotEmpty() }?.toLong()
        val aadharNoFromBen = ben?.aadharNum?.takeIf { it.isNotEmpty() }
        rchId.value?.takeIf {
            it.isNotEmpty()
        }?.toLong()?.let {
            if (it != rchIdFromBen) {
                ben?.rchId = it.toString()
                isUpdated = true
            }
        }

        if (isUpdated) {
            if (ben?.processed != "N")
                ben?.processed = "U"
            ben?.syncState = SyncState.UNSYNCED
        }
        return isUpdated
    }

}
