package org.piramalswasthya.sakhi.configuration


import android.content.Context
import android.text.InputType
import org.piramalswasthya.sakhi.BuildConfig
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.model.FamilyMember
import org.piramalswasthya.sakhi.model.FormElement
import org.piramalswasthya.sakhi.model.HouseholdAmenities
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.model.HouseholdDetails
import org.piramalswasthya.sakhi.model.HouseholdFamily
import org.piramalswasthya.sakhi.model.InputType.BUTTON
import org.piramalswasthya.sakhi.model.InputType.DROPDOWN
import org.piramalswasthya.sakhi.model.InputType.EDIT_TEXT
import org.piramalswasthya.sakhi.model.InputType.HEADLINE
import org.piramalswasthya.sakhi.model.InputType.DATE_PICKER
import org.piramalswasthya.sakhi.model.InputType.NUMBER_PICKER
import org.piramalswasthya.sakhi.model.InputType.RADIO
import org.piramalswasthya.sakhi.model.InputType.SWITCH
import org.piramalswasthya.sakhi.model.InputType.TEXT_VIEW
import org.piramalswasthya.sakhi.model.HouseholdMembers
import org.piramalswasthya.sakhi.model.LocationEntity
import org.piramalswasthya.sakhi.model.MigrationStatus
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HouseholdFormDataset(context: Context, language: Languages,var preferenceDao: PreferenceDao) : Dataset(context, language) {

    private var villageList: List<LocationEntity> = emptyList()

    fun setVillages(villages: List<LocationEntity>) {
        villageList = villages
        val villageNames = villages.map { it.name }.toTypedArray()
        villageDropdown.entries = villageNames
        villageDropdown.value = if (villages.size == 1) villageNames[0] else null
    }

    companion object {
        private fun getCurrentDate(): String {
            val calendar = Calendar.getInstance()
            val mdFormat = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            return mdFormat.format(calendar.time)
        }

        private fun getCurrentTime(): String {
            val dateFormat: DateFormat = SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)
            val date = Date()
            return dateFormat.format(date)
        }

        private fun getHHidFromUserId(userId: Int): Long {
            val date = getCurrentDate().replace("-", "")
            val time = getCurrentTime().replace(":", "")
            return (date + time + userId).toLong()
        }
    }

    //////////////////////////////// First Page /////////////////////////////////////////

    private val familyHeading = FormElement(
        id = 17498,
        inputType = HEADLINE,
        title = resources.getString(R.string.nhhr_title_page_1),
        required = false,
        headingLine = false

    )

    private val firstNameHeadOfFamily = FormElement(
        id = 0,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_first_name_hof),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )

    private val lastNameHeadOfFamily = FormElement(
        id = 1,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_last_name_hof),
        arrayId = -1,
        required = false,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )
    private val mobileNoHeadOfFamily = FormElement(
        id = 2,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_mob_no_hof),
        arrayId = -1,
        required = true,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        isMobileNumber = true,
        etMaxLength = 10,
        max = 9999999999,
        min = 6000000000
    )
    private val houseNo = FormElement(
        id = 3,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_house_no),
        arrayId = -1,
        required = false,
        etMaxLength = 100
    )
    private val wardNo = FormElement(
        id = 4,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_ward_no),
        arrayId = -1,
        required = false,
        etMaxLength = 100
    )
    private val wardName = FormElement(
        id = 5,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_ward_name),
        arrayId = -1,
        required = false,
        etMaxLength = 100
    )
    private val mohallaName = FormElement(
        id = 6,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_mohalla_name),
        arrayId = -1,
        required = false,
        etMaxLength = 100
    )
    private val povertyLine = FormElement(
        id = 7,
        inputType = RADIO,
        title = resources.getString(R.string.nhhr_poverty_line),
        arrayId = R.array.nhhr_poverty_line_array,
        entries = resources.getStringArray(R.array.nhhr_poverty_line_array),
        required = true
    )

    private val isMitaninVariant = BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)

    // ---------------- FLW-1250 Migrant Household ----------------

    private val totalFamilyMembers = FormElement(
        id = 30,
        inputType = NUMBER_PICKER,
        title = resources.getString(R.string.nhhr_total_family_members),
        required = true,
        min = HouseholdMembers.MIN_TOTAL.toLong(),
        max = HouseholdMembers.MAX_TOTAL.toLong(),
        value = HouseholdMembers.MIN_TOTAL.toString(),
    )

    /** entries = [No, Yes] */
    private val isMigrantHousehold = FormElement(
        id = 31,
        inputType = SWITCH,
        title = resources.getString(R.string.nhhr_is_migrant_household),
        entries = arrayOf(resources.getString(R.string.no), resources.getString(R.string.yes)),
        required = true,
        hasDependants = true,
    )

    /** Edit only, for a household that is already migrant. entries = [Migrant In, Migrant Out] */
    private val migrationStatus = FormElement(
        id = 32,
        inputType = RADIO,
        title = resources.getString(R.string.nhhr_migration_status),
        entries = arrayOf(resources.getString(R.string.migrant_in), resources.getString(R.string.migrant_out)),
        required = true,
        hasDependants = true,
    )

    private val dateOfMovingOut = FormElement(
        id = 33,
        inputType = DATE_PICKER,
        title = resources.getString(R.string.date_of_moving_out),
        required = true,
        max = System.currentTimeMillis(),
    )

    /** Migration status of the saved household when the form was opened (null = not migrant). */
    private var savedMigrationStatus: String? = null

    private fun isMigrantSelected() =
        isMigrantHousehold.entries!!.indexOf(isMigrantHousehold.value) == 1

    /** Migration Status chosen in Edit, or null when that field is not on the form. */
    fun requestedMigrationStatus(): String? =
        if (!formElements.contains(migrationStatus)) null
        else when (migrationStatus.entries!!.indexOf(migrationStatus.value)) {
            1 -> MigrationStatus.OUT
            0 -> MigrationStatus.IN
            else -> null
        }

    fun movingOutDate(): Long? =
        dateOfMovingOut.value?.takeIf { formElements.contains(dateOfMovingOut) }
            ?.let { getLongFromDate(it) }?.takeIf { it > 0L }

    /** Shows "Date of moving out" only for a new In -> Out change. */
    private fun updateMovingOutDateVisibility(): Int {
        val needsDate = formElements.contains(migrationStatus) &&
                migrationStatus.entries!!.indexOf(migrationStatus.value) == 1 &&
                savedMigrationStatus != MigrationStatus.OUT
        return when {
            needsDate && !formElements.contains(dateOfMovingOut) -> {
                dateOfMovingOut.max = System.currentTimeMillis()
                if (dateOfMovingOut.value == null) dateOfMovingOut.value = getDateFromLong(System.currentTimeMillis())
                addElementAfter(migrationStatus, dateOfMovingOut)
                getIndexOfElement(migrationStatus)
            }
            !needsDate && formElements.contains(dateOfMovingOut) -> {
                removeElements(dateOfMovingOut)
                getIndexOfElement(migrationStatus)
            }
            else -> -1
        }
    }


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
        inputType = BUTTON,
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

    private val villageDropdown = FormElement(
        id = 21,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_village),
        arrayId = -1,
        entries = emptyArray(),
        required = true
    )

    /**
     * @param registeredMembers members already registered in [hh]. In Edit, the total cannot
     * go below this number (FLW-1250).
     */
    suspend fun setupPage(hh: HouseholdCache?, registeredMembers: Int = 0) {

        val list = mutableListOf<FormElement>()
        val firstPage by lazy {
            listOf(
                familyHeading,
                villageDropdown,
                totalFamilyMembers,
                isMigrantHousehold,
                firstNameHeadOfFamily,
                lastNameHeadOfFamily,
                mobileNoHeadOfFamily,
                houseNo,
                wardNo,
                wardName,
                mohallaName,
                povertyLine
            )
        }
        list.addAll(firstPage)
        if (isMitaninVariant && (hh == null || hh.householdId == 0L)) {
            list.add(list.indexOf(villageDropdown), abhaIdCheck)
        }
       /* hh?.locationRecord?.let { loc ->
            villageDropdown.value = loc.village.name
        }*/
        hh?.let { savedHh ->
            if (!savedHh.isDraft || savedHh.householdId != 0L) {
                savedHh.locationRecord.let { loc ->
                    villageDropdown.value = loc.village.name
                }
            }
        }
        // FLW-1250: total members, migrant flag, and Migration Status in Edit
        val minimumTotal = HouseholdMembers.minimumTotal(registeredMembers)
        totalFamilyMembers.min = minimumTotal.toLong()
        // An old household can already have more than 30 members; keep min <= max.
        totalFamilyMembers.max = maxOf(HouseholdMembers.MAX_TOTAL, minimumTotal).toLong()
        totalFamilyMembers.value = maxOf(hh?.totalFamilyMembers ?: 0, minimumTotal).toString()
        isMigrantHousehold.value = isMigrantHousehold.entries!![if (hh?.isMigrant == true) 1 else 0]
        savedMigrationStatus = hh?.migrationStatus?.takeIf { hh.isMigrant }
        if (hh != null && !hh.isDraft && savedMigrationStatus != null) {
            migrationStatus.value =
                migrationStatus.entries!![if (savedMigrationStatus == MigrationStatus.OUT) 1 else 0]
            list.add(list.indexOf(isMigrantHousehold) + 1, migrationStatus)
            // Moving out cannot be dated before the household was registered.
            dateOfMovingOut.min = hh.createdTimeStamp
        }
        hh?.family?.let { saved ->
            firstNameHeadOfFamily.value = saved.familyHeadName
            lastNameHeadOfFamily.value = saved.familyName
            mobileNoHeadOfFamily.value = saved.familyHeadPhoneNo.toString()
            saved.familyHeadName.takeIf { !it.isNullOrEmpty() }?.let { firstNameHeadOfFamily.inputType = TEXT_VIEW }
            saved.familyName.takeIf { !it.isNullOrEmpty() }?.let { lastNameHeadOfFamily.inputType = TEXT_VIEW }
            saved.familyHeadPhoneNo.takeIf { it != null }?.let { mobileNoHeadOfFamily.inputType = TEXT_VIEW }
            houseNo.value = saved.houseNo
            wardNo.value = saved.wardNo
            wardName.value = saved.wardName
            mohallaName.value = saved.mohallaName
            povertyLine.value = povertyLine.getStringFromPosition(saved.povertyLineId)
        }


        val secondPage =
            listOf(
                houseHoldDetails, typeOfHouse, houseOwnership
            )
        list.addAll(secondPage)
        hh?.details?.let { saved ->
//            residentialArea.value = residentialArea.getStringFromPosition(saved.residentialAreaId)
            otherResidentialArea.value = saved.otherResidentialArea
            typeOfHouse.value = typeOfHouse.getStringFromPosition(saved.houseTypeId)
            houseOwnership.value = houseOwnership.getStringFromPosition(saved.isHouseOwnedId)
        }
       /* if (residentialArea.value == residentialArea.entries!![3]) {
            list.add(list.indexOf(residentialArea) + 1, otherResidentialArea)
        }*/
        val thirdPage =
            listOf(
                houseHoldDAmenities,
                separateKitchen,
                fuelForCooking,
                sourceOfWater,
                sourceOfElectricity,
                availOfToilet
            )
        list.addAll(thirdPage)
        hh?.amenities?.let { saved ->
            separateKitchen.value = separateKitchen.getStringFromPosition(saved.separateKitchenId)
            fuelForCooking.value = fuelForCooking.getStringFromPosition(saved.fuelUsedId)
            otherFuelForCooking.value = saved.otherFuelUsed
            sourceOfWater.value = sourceOfWater.getStringFromPosition(saved.sourceOfDrinkingWaterId)
            otherSourceOfWater.value = saved.otherSourceOfDrinkingWater
            sourceOfElectricity.value =
                sourceOfElectricity.getStringFromPosition(saved.availabilityOfElectricityId)
            otherSourceOfElectricity.value = saved.otherAvailabilityOfElectricity
            availOfToilet.value = availOfToilet.getStringFromPosition(saved.availabilityOfToiletId)
            otherAvailOfToilet.value = saved.otherAvailabilityOfToilet
        }
        if (fuelForCooking.value == fuelForCooking.entries!!.last()) {
            list.add(list.indexOf(fuelForCooking) + 1, otherFuelForCooking)
        }
        if (sourceOfWater.value == sourceOfWater.entries!!.last()) {
            list.add(list.indexOf(sourceOfWater) + 1, otherSourceOfWater)
        }
        if (sourceOfElectricity.value == sourceOfElectricity.entries!!.last()) {
            list.add(list.indexOf(sourceOfElectricity) + 1, otherSourceOfElectricity)
        }
        if (availOfToilet.value == availOfToilet.entries!!.let { it[it.size - 2] }) {
            list.add(list.indexOf(availOfToilet) + 1, otherAvailOfToilet)
        }
        setUpPage(list)
    }

    suspend fun setFirstPage(family: HouseholdFamily?) {
        val firstPage by lazy {
            listOf(
                firstNameHeadOfFamily,
                lastNameHeadOfFamily,
                mobileNoHeadOfFamily,
                villageDropdown,
                houseNo,
                wardNo,
                wardName,
                mohallaName,
                povertyLine
            )
        }
        setUpPage(firstPage)
        family?.let { saved ->
            firstNameHeadOfFamily.value = saved.familyHeadName
            lastNameHeadOfFamily.value = saved.familyName
            mobileNoHeadOfFamily.value = saved.familyHeadPhoneNo.toString()
            houseNo.value = saved.houseNo
            wardNo.value = saved.wardNo
            wardName.value = saved.wardName
            mohallaName.value = saved.mohallaName
            povertyLine.value = povertyLine.getStringFromPosition(saved.povertyLineId)
        }
    }

//////////////////////////////// Second Page /////////////////////////////////////////

    private val houseHoldDetails = FormElement(
        id = 17498,
        inputType = HEADLINE,
        title = resources.getString(R.string.nhhr_title_page_2),
        required = false
    )

   /* private val residentialArea = FormElement(
        id = 8,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_type_residential_area),
        arrayId = R.array.nhhr_type_residential_area_array,
        entries = resources.getStringArray(R.array.nhhr_type_residential_area_array),
        required = false,
        hasDependants = true
    )*/


    private val otherResidentialArea = FormElement(
        id = 9,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_type_residential_area_other),
        arrayId = -1,
        required = true,
        etMaxLength = 100
    )

    private val typeOfHouse = FormElement(
        id = 10,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_type_of_house),
        arrayId = R.array.nhhr_type_of_house_array,
        entries = resources.getStringArray(R.array.nhhr_type_of_house_array),
        required = true
    )
    private val houseOwnership = FormElement(
        id = 11,
        inputType = RADIO,
        title = resources.getString(R.string.nhhr_house_own),
        arrayId = R.array.nhhr_house_own_array,
        entries = resources.getStringArray(R.array.nhhr_house_own_array),
        required = true
    )


    suspend fun setSecondPage(details: HouseholdDetails?) {
        val secondPage by lazy {
            listOf(
                 typeOfHouse, houseOwnership
            )
        }
        val list = secondPage.toMutableList()
        details?.let { saved ->
//            residentialArea.value = residentialArea.getStringFromPosition(saved.residentialAreaId)
            otherResidentialArea.value = saved.otherResidentialArea
            typeOfHouse.value = typeOfHouse.getStringFromPosition(saved.houseTypeId)
            houseOwnership.value = houseOwnership.getStringFromPosition(saved.isHouseOwnedId)
        }
      /*  if (residentialArea.value == residentialArea.entries!!.last()) {
            list.add(list.indexOf(residentialArea) + 1, otherResidentialArea)
        }*/
        setUpPage(list)
    }


//////////////////////////////// Third Page /////////////////////////////////////////

    private val houseHoldDAmenities = FormElement(
        id = 17498,
        inputType = HEADLINE,
        title = resources.getString(R.string.nhhr_title_page_3),
        required = false
    )

    private val separateKitchen = FormElement(
        id = 12,
        inputType = RADIO,
        title = resources.getString(R.string.nhhr_separate_kitchen),
        arrayId = R.array.nhhr_separate_kitchen_array,
        entries = resources.getStringArray(R.array.nhhr_separate_kitchen_array),
        required = true
    )

    private val fuelForCooking = FormElement(
        id = 13,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_fuel_cooking),
        arrayId = R.array.nhhr_fuel_cooking_array,
        entries = resources.getStringArray(R.array.nhhr_fuel_cooking_array),
        required = true,
        hasDependants = true,
    )

    private val otherFuelForCooking = FormElement(
        id = 14,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_fuel_cooking_other),
        arrayId = -1,
        required = true,
        etMaxLength = 100
    )


    private val sourceOfWater = FormElement(
        id = 15,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_primary_water),
        arrayId = R.array.nhhr_primary_water_array,
        entries = resources.getStringArray(R.array.nhhr_primary_water_array),
        required = true,
        hasDependants = true,
    )

    private val otherSourceOfWater = FormElement(
        id = 16,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_primary_water_other),
        arrayId = -1,
        required = true,
        etMaxLength = 100
    )


    private val sourceOfElectricity = FormElement(
        id = 17,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_avail_electricity),
        arrayId = R.array.nhhr_avail_electricity_array,
        entries = resources.getStringArray(R.array.nhhr_avail_electricity_array),
        required = true,
        hasDependants = true
    )

    private val otherSourceOfElectricity = FormElement(
        id = 18,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_avail_electricity_other),
        arrayId = -1,
        required = true,
        etMaxLength = 100
    )


    private val availOfToilet = FormElement(
        id = 19,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_avail_toilet),
        arrayId = R.array.nhhr_avail_toilet_array,
        entries = resources.getStringArray(R.array.nhhr_avail_toilet_array),
        required = true,
        hasDependants = true,
    )

    private val otherAvailOfToilet = FormElement(
        id = 20,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_avail_toilet_other),
        arrayId = -1,
        required = true,
        etMaxLength = 100
    )


    suspend fun setThirdPage(amenities: HouseholdAmenities?) {
        val thirdPage =
            listOf(
                separateKitchen, fuelForCooking, sourceOfWater, sourceOfElectricity, availOfToilet
            )
        val list = thirdPage.toMutableList()
        amenities?.let { saved ->
            separateKitchen.value = separateKitchen.getStringFromPosition(saved.separateKitchenId)
            fuelForCooking.value = fuelForCooking.getStringFromPosition(saved.fuelUsedId)
            otherFuelForCooking.value = saved.otherFuelUsed
            sourceOfWater.value = sourceOfWater.getStringFromPosition(saved.sourceOfDrinkingWaterId)
            otherSourceOfWater.value = saved.otherSourceOfDrinkingWater
            sourceOfElectricity.value =
                sourceOfElectricity.getStringFromPosition(saved.availabilityOfElectricityId)
            otherSourceOfElectricity.value = saved.otherAvailabilityOfElectricity
            availOfToilet.value = availOfToilet.getStringFromPosition(saved.availabilityOfToiletId)
            otherAvailOfToilet.value = saved.otherAvailabilityOfToilet
        }
        if (fuelForCooking.value == fuelForCooking.entries!!.last()) {
            list.add(list.indexOf(fuelForCooking) + 1, otherFuelForCooking)
        }
        if (sourceOfWater.value == sourceOfWater.entries!!.last()) {
            list.add(list.indexOf(sourceOfWater) + 1, otherSourceOfWater)
        }
        if (sourceOfElectricity.value == sourceOfElectricity.entries!!.last()) {
            list.add(list.indexOf(sourceOfElectricity) + 1, otherSourceOfElectricity)
        }
        if (availOfToilet.value == availOfToilet.entries!!.let { it[it.size - 2] }) {
            list.add(list.indexOf(availOfToilet) + 1, otherAvailOfToilet)
        }

        setUpPage(list)
    }

    override suspend fun handleListOnValueChanged(formId: Int, index: Int): Int {
        return when (formId) {
            isMigrantHousehold.id -> {
                // Migration Status is only offered in Edit for a household that was migrant.
                if (savedMigrationStatus == null) -1
                else if (index == 1 && !formElements.contains(migrationStatus)) {
                    addElementAfter(isMigrantHousehold, migrationStatus)
                    updateMovingOutDateVisibility()
                    getIndexOfElement(isMigrantHousehold)
                } else if (index == 0 && formElements.contains(migrationStatus)) {
                    removeElements(migrationStatus, dateOfMovingOut)
                    getIndexOfElement(isMigrantHousehold)
                } else -1
            }

            migrationStatus.id -> updateMovingOutDateVisibility()

            firstNameHeadOfFamily.id -> {
                validateEmptyOnEditText(firstNameHeadOfFamily)
                 //  validateAllCapsOrSpaceOnEditText(firstNameHeadOfFamily)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(firstNameHeadOfFamily)
            }
            /*These validations commented because Hindi and Asamese language name and sirname should store in db
            *
            * */
            lastNameHeadOfFamily.id ->{
                validateEmptyOnEditText(lastNameHeadOfFamily)
            // validateAllCapsOrSpaceOnEditText(lastNameHeadOfFamily)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(lastNameHeadOfFamily)
            }
            mobileNoHeadOfFamily.id -> {
                validateEmptyOnEditText(mobileNoHeadOfFamily)
                validateMobileNumberOnEditText(mobileNoHeadOfFamily)
            }

            abhaIdCheck.id -> triggerDependants(
                source = abhaIdCheck,
                passedIndex = index,
                triggerIndex = 0,
                target = listOf(abhaIdInput, abhaSubmitBtn)
            )

            abhaIdInput.id -> {
                validateAbhaOrAyushmanIdOnEditText(abhaIdInput)
            }

          /*  residentialArea.id -> triggerDependants(
                source = residentialArea,
                passedIndex = index,
                triggerIndex = residentialArea.entries!!.size - 2,
                target = otherResidentialArea
            )*/

            fuelForCooking.id -> triggerDependants(
                source = fuelForCooking,
                passedIndex = index,
                triggerIndex = fuelForCooking.entries!!.size - 1,
                target = otherFuelForCooking
            )

            sourceOfWater.id -> triggerDependants(
                source = sourceOfWater,
                passedIndex = index,
                triggerIndex = sourceOfWater.entries!!.size - 1,
                target = otherSourceOfWater
            )

            sourceOfElectricity.id -> triggerDependants(
                source = sourceOfElectricity,
                passedIndex = index,
                triggerIndex = sourceOfElectricity.entries!!.size - 1,
                target = otherSourceOfElectricity
            )

            availOfToilet.id -> triggerDependants(
                source = availOfToilet,
                passedIndex = index,
                triggerIndex = availOfToilet.entries!!.size - 2,
                target = otherAvailOfToilet
            )

            otherResidentialArea.id -> {
                validateEmptyOnEditText(otherResidentialArea)
                //validateAllAlphabetsSpaceOnEditText(otherResidentialArea)
            }

            otherFuelForCooking.id -> {
                validateEmptyOnEditText(otherFuelForCooking)
                //validateAllAlphabetsSpaceOnEditText(otherFuelForCooking)
            }

            otherSourceOfWater.id -> {
                validateEmptyOnEditText(otherSourceOfWater)
                // validateAllAlphabetsSpaceOnEditText(otherSourceOfWater)
            }

            otherSourceOfElectricity.id -> {
                validateEmptyOnEditText(otherSourceOfElectricity)
                //  validateAllAlphabetsSpaceOnEditText(otherSourceOfElectricity)
            }

            otherAvailOfToilet.id -> {
                validateEmptyOnEditText(otherAvailOfToilet)
                // validateAllAlphabetsSpaceOnEditText(otherAvailOfToilet)
            }

            else -> -1
        }
    }

    suspend fun prefillFromAyushmanCard(member: FamilyMember) {
        member.name?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }?.let { fullName ->
            val parts = fullName.split(" ")
            if (parts.size >= 2) {
                setValueById(firstNameHeadOfFamily.id, parts.dropLast(1).joinToString(" "))
                setValueById(lastNameHeadOfFamily.id, parts.last())
                lastNameHeadOfFamily.isEnabled = false
                updateList(lastNameHeadOfFamily.id, getIndexById(lastNameHeadOfFamily.id))
            } else {
                setValueById(firstNameHeadOfFamily.id, fullName)
            }
            firstNameHeadOfFamily.isEnabled = false
            updateList(firstNameHeadOfFamily.id, getIndexById(firstNameHeadOfFamily.id))
            firstNameHeadOfFamily.errorText = null
            lastNameHeadOfFamily.errorText = null
        }

        sanitizeAyushmanMobile(member.mobileNo)?.let { mobile ->
            setValueById(mobileNoHeadOfFamily.id, mobile)
            mobileNoHeadOfFamily.isEnabled = false
            updateList(mobileNoHeadOfFamily.id, getIndexById(mobileNoHeadOfFamily.id))
            mobileNoHeadOfFamily.errorText = null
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

    override fun mapValues(cacheModel: FormDataModel, pageNumber: Int) {
        when (pageNumber) {
            1 -> {
                mapValuesForPage1(cacheModel)
            }

            2 -> {
                mapValuesForPage2(cacheModel)
            }

            3 -> {
                mapValuesForPage3(cacheModel)
            }
        }

    }

    private fun mapValuesForPage1(cacheModel: FormDataModel) {
        val family = HouseholdFamily()
        family.let { family ->
            family.familyHeadName = firstNameHeadOfFamily.value
            family.familyName = lastNameHeadOfFamily.value
            family.familyHeadPhoneNo = mobileNoHeadOfFamily.value?.toLong()
            family.houseNo = houseNo.value
            family.wardNo = wardNo.value
            family.wardName = wardName.value
            family.mohallaName = mohallaName.value
            family.povertyLineId = povertyLine.getPosition()
            family.povertyLine =
                povertyLine.getEnglishStringFromPosition(family.povertyLineId)
        }
        val household = cacheModel as HouseholdCache
        household.family = family
        household.totalFamilyMembers = totalFamilyMembers.value?.toIntOrNull()
            ?: HouseholdMembers.MIN_TOTAL
        household.isMigrant = isMigrantSelected()

        val selectedVillageName = villageDropdown.value
        if (!selectedVillageName.isNullOrEmpty()) {
            val selectedVillage = villageList.find { it.name == selectedVillageName }
            if (selectedVillage != null) {
                household.locationRecord = household.locationRecord.copy(
                    village = selectedVillage
                )
            }
        }
    }

    private fun mapValuesForPage2(cacheModel: FormDataModel) {
        val details = HouseholdDetails()
        details.let { details ->
          /*  details.residentialAreaId = residentialArea.getPosition()
            details.residentialArea =
                residentialArea.getEnglishStringFromPosition(details.residentialAreaId)
       */
            details.residentialArea = preferenceDao.getLocationType()
            details.otherResidentialArea = otherResidentialArea.value
            details.houseTypeId = typeOfHouse.getPosition()
            details.houseType = typeOfHouse.getEnglishStringFromPosition(details.houseTypeId)
            details.isHouseOwnedId = houseOwnership.getPosition()
            details.isHouseOwned =
                houseOwnership.getEnglishStringFromPosition(details.isHouseOwnedId)
        }
        (cacheModel as HouseholdCache).details = details
    }

    private fun mapValuesForPage3(cacheModel: FormDataModel) {
        val amenity = HouseholdAmenities()
        amenity.let { amenities ->
            amenities.separateKitchenId = separateKitchen.getPosition()
            amenities.separateKitchen =
                separateKitchen.getEnglishStringFromPosition(amenities.separateKitchenId)


            amenities.fuelUsedId = fuelForCooking.getPosition()
            amenities.fuelUsed = fuelForCooking.getEnglishStringFromPosition(amenities.fuelUsedId)
            amenities.otherFuelUsed = otherFuelForCooking.value

            amenities.sourceOfDrinkingWaterId = sourceOfWater.getPosition()
            amenities.sourceOfDrinkingWater =
                sourceOfWater.getEnglishStringFromPosition(amenities.sourceOfDrinkingWaterId)
            amenities.otherSourceOfDrinkingWater = otherSourceOfWater.value

            amenities.availabilityOfElectricityId = sourceOfElectricity.getPosition()
            amenities.availabilityOfElectricity =
                sourceOfElectricity.getEnglishStringFromPosition(amenities.availabilityOfElectricityId)
            amenities.otherAvailabilityOfElectricity = otherSourceOfElectricity.value

            amenities.availabilityOfToiletId = availOfToilet.getPosition()
            amenities.availabilityOfToilet =
                availOfToilet.getEnglishStringFromPosition(amenities.availabilityOfToiletId)
            amenities.otherAvailabilityOfToilet = otherAvailOfToilet.value
        }
        (cacheModel as HouseholdCache).apply {
            this.amenities = amenity
        }
    }

    fun freezeHouseholdId(household: HouseholdCache, userId: Int) {
        household.householdId = getHHidFromUserId(userId)
    }


}