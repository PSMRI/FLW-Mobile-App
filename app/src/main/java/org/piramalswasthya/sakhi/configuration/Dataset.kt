package org.piramalswasthya.sakhi.configuration

import android.content.Context
import android.content.res.Resources
import android.util.Log
import android.util.Range
import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.helpers.Konstants.english
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.helpers.setToStartOfTheDay
import org.piramalswasthya.sakhi.model.FormElement
import org.piramalswasthya.sakhi.model.InputType
import org.piramalswasthya.sakhi.utils.HelperUtil.getDiffYears
import org.piramalswasthya.sakhi.utils.HelperUtil.getLocalizedResources
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs


/**
 * Base class to be extended to use as a sandwich between viewModel and repository objects.
 * @see org.piramalswasthya.sakhi.adapters.FormInputAdapter
 */
abstract class Dataset(context: Context, val currentLanguage: Languages) {

    /**
     * Resource object of currently selected language. To be used to get language specific strings from strings.xml.
     */
    protected var resources: Resources
    protected var englishResources: Resources

    init {
        englishResources = getLocalizedResources(context, Languages.ENGLISH)
        resources = getLocalizedResources(context, currentLanguage)
    }

    /**
     * Helper function to get resource instance chosen language.
     */

     companion object {
        fun getLongFromDate(dateString: String?): Long {
            if (dateString.isNullOrEmpty()) return 0L
            val f = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            return try {
                f.parse(dateString)?.time ?: 0L
            } catch (e: java.text.ParseException) {
                0L
            }
        }


        fun getFinancialYear(dateString: String?): String? {
            val f = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            val date = dateString?.let { f.parse(it) }
            return date?.let {
                if (it.month >= 3) {
                    "" + (it.year + 1900) + " - " + (it.year + 1901)
                } else {
                    "" + (it.year + 1899) + " - " + (it.year + 1900)
                }
            }
        }

        fun getMonth(dateString: String?): Int? {
            val f = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            dateString?.let {
                val date = f.parse(it)
                val cal = Calendar.getInstance().apply { time = date }
                return cal.get(Calendar.MONTH)
            } ?: kotlin.run { return null }

        }

        fun getDateFromLong(dateLong: Long): String? {
            if (dateLong == 0L) return null
            val cal = Calendar.getInstance()
            cal.timeInMillis = dateLong
            val f = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            return f.format(cal.time)


        }

        fun dateFormate(dateStr: String?): String? {
            if (dateStr.isNullOrBlank() || dateStr == "null") return null
            return try {
                val inputFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)
                val outputFormat = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
                val dateResponse = inputFormat.parse(dateStr) ?: return null
                outputFormat.format(dateResponse)
            } catch (e: java.text.ParseException) {
                null
            }
        }

        fun dateReverseFormat(dateStr: String): String? {
            if (dateStr.isEmpty()) return null

            return try {
                val inputFormat = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
                val outputFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)
                
                val dateResponse = inputFormat.parse(dateStr) ?: return null
                outputFormat.format(dateResponse)
            } catch (e: Exception) {
                null
            }
        }

        fun getMinDateOfReg(): Long {
            return Calendar.getInstance().apply {
                set(Calendar.YEAR, 2020)
                set(Calendar.MONTH, 0)
                set(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis

        }
    }


    private val listMutex = Mutex()
    private val list = mutableListOf<FormElement>()

    private val _listFlow = MutableStateFlow<List<FormElement>>(emptyList())
    val listFlow = _listFlow.asStateFlow()

    private val _alertErrorMessageFlow = MutableStateFlow<String?>(null)
    val alertErrorMessageFlow = _alertErrorMessageFlow.asStateFlow()

    suspend fun resetErrorMessageFlow() {
        _alertErrorMessageFlow.emit(null)
    }

    protected fun FormElement.getPosition(): Int {
        return value?.let { entries?.indexOf(it)?.plus(1) } ?: 0
    }

    protected fun FormElement.getStringFromPosition(position: Int): String? {
        return if (position <= 0) null else entries?.getOrNull(position - 1)
    }

    protected fun FormElement.getStringSpauseFromPosition(position: Int): String? {
        return if (position <= 0) entries?.getOrNull(1) else entries?.getOrNull(position - 1)
    }

    protected fun FormElement.getEnglishStringFromPosition(position: Int): String? {
        return if (position <= 0) null else {
            val array = englishResources.getStringArray(arrayId)
            return if (position in 1..array.size) array[position - 1] else null
        }
    }


    protected abstract suspend fun handleListOnValueChanged(formId: Int, index: Int): Int

    abstract fun mapValues(cacheModel: FormDataModel, pageNumber: Int = 0)
    protected fun getIndexOfElement(element: FormElement) = list.indexOf(element)

    protected val formElements: List<FormElement> get() = list

    /** Removes elements from the current page without clearing their values. */
    protected fun removeElements(vararg elements: FormElement) {
        elements.forEach { list.remove(it) }
    }

    /** Inserts [element] right after [anchor] on the current page. */
    protected fun addElementAfter(anchor: FormElement, element: FormElement) {
        list.add(list.indexOf(anchor) + 1, element)
    }
    suspend fun updateList(formId: Int, index: Int) {
        listMutex.withLock {
            list.find { it.id == formId }?.let {
                if (it.inputType == InputType.DROPDOWN) {
                    it.errorText = null
                }
            }
            val updateIndex = handleListOnValueChanged(formId, index)
            if (updateIndex != -1) {
                val newList = list.toMutableList()
//            if (updateUIForCurrentElement) {
//                Timber.d("Updating UI element ...")
//                newList[updateIndex] = list[updateIndex].cloneForm()
//                updateUIForCurrentElement = false
//            }
                Timber.d("Emitting ${newList}}")
//            _listFlow.emit(emptyList())
                _listFlow.emit(newList)
            }
        }
    }

    protected suspend fun setUpPage(mList: List<FormElement>) {
        listMutex.withLock {
            try {
                list.clear()
                list.addAll(mList)
                _listFlow.emit(list.toMutableList())
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }


    protected fun triggerDependants(
        source: FormElement,
        passedIndex: Int,
        triggerIndex: Int,
        target: List<FormElement>,
        targetSideEffect: List<FormElement>? = null
    ): Int {
        return if (passedIndex == triggerIndex) {
            if (!list.containsAll(target)) {
                val listIndex = list.indexOf(source)
                list.addAll(
                    listIndex + 1, target
                )
                listIndex
            } else -1
        } else {
            var anyRemoved = false
            target.forEach { if (list.remove(it)) anyRemoved = true }
            if (anyRemoved) {

                targetSideEffect?.let { sideEffectList ->
                    sideEffectList.forEach {
                        it.value = null
                        it.errorText = null
                    }
                    sideEffectList.forEach { list.remove(it) }
                }
                target.forEach {
                    it.value = null
                    it.errorText = null
                }
                list.indexOf(source)
            } else -1
        }
    }

    protected fun triggerDependantsReverse(
        source: FormElement,
        passedIndex: Int,
        triggerIndex: Int,
        target: List<FormElement>,
        targetSideEffect: List<FormElement>? = null
    ): Int {
        return if (passedIndex != triggerIndex) {
            if (!list.containsAll(target)) {
                val listIndex = list.indexOf(source)
                list.addAll(
                    listIndex + 1, target
                )
                listIndex
            } else -1
        } else {
            var anyRemoved = false
            target.forEach { if (list.remove(it)) anyRemoved = true }
            if (anyRemoved) {
                target.forEach {
                    it.value = null
                }
                targetSideEffect?.let { sideEffectList ->
                    sideEffectList.forEach { list.remove(it) }
                    sideEffectList.forEach { it.value = null }
                }
                list.indexOf(source)
            } else -1
        }
    }


    protected fun triggerDependants(
        source: FormElement,
        passedIndex: Int,
        triggerIndex: Int,
        target: FormElement,
        targetSideEffect: List<FormElement>? = null
    ): Int {
        return if (passedIndex == triggerIndex) {
            if (!list.contains(target)) {
                val listIndex = list.indexOf(source)
                val safeIndex = (listIndex + 1).coerceAtMost(list.size)
                list.add(safeIndex, target)
                listIndex
            } else {
                -1
            }
        } else {
            val anyRemoved = list.remove(target)
            if (anyRemoved) {
                target.value = null
                targetSideEffect?.forEach { element ->
                    if (list.contains(element)) {
                        list.remove(element)
                        element.value = null
                    }
                }
                list.indexOf(source)
            } else {
                -1
            }
        }
    }



    protected fun triggerforHide(
        source: FormElement,
        passedIndex: Int,
        triggerIndex: Int,
        target: FormElement,
        targetSideEffect: List<FormElement>? = null
    ): Int {
        val anyRemoved = list.remove(target)
          return if (anyRemoved) {
                target.value = null
                targetSideEffect?.let { sideEffectList ->
                    sideEffectList.forEach { list.remove(it) }
                    sideEffectList.forEach { it.value = null }
                }
                list.indexOf(source)
            } else -1


    }


    protected fun triggerDependants(
        age: Int,
//        ageUnit: FormElement,
        ageTriggerRange: Range<Int>,
//        ageUnitTriggerIndex: Int,
        target: FormElement,
        placeAfter: FormElement,
        targetSideEffect: List<FormElement>? = null
    ): Int {
        Timber.d("YTRU")
        return if (age in ageTriggerRange
//            && ageUnit.value == ageUnit.entries?.get(
//                ageUnitTriggerIndex
//            )
        ) {
            if (!list.contains(target)) {
                val listIndex = list.indexOf(placeAfter)
                list.add(
                    listIndex + 1, target
                )
                listIndex + 1
            } else -1
        } else {
            val anyRemoved = list.remove(
                target
            )
            if (anyRemoved) {
                target.value = null
                targetSideEffect?.let { sideEffectList ->
                    sideEffectList.forEach { list.remove(it) }
                    sideEffectList.forEach { it.value = null }
                }
                302
            } else -1
        }
    }

    protected fun infantTriggerDependants(
        source: FormElement,
        removeItems: List<FormElement>,
        addItems: List<FormElement>,
        position: Int = -1,
    ): Int {

        removeItems.forEach { it.value = null }
        removeItems.forEach { list.remove(it) }

        addItems.forEach {
            if (list.contains(it)) list.remove(it)
        }

        // FORCE ADD AT BOTTOM → correct sequence always
        val addPosition = list.lastIndex + 1

        list.addAll(addPosition, addItems)

        return addPosition
    }

    protected fun triggerDependants(
        source: FormElement,
        removeItems: List<FormElement>,
        addItems: List<FormElement>,
        position: Int = -1,
    ): Int {
        removeItems.forEach {
            it.value = null
        }
        removeItems.forEach { list.remove(it) }
//        list.removeAll(addItems)
        addItems.forEach {
            if (list.contains(it)) list.remove(it)
        }
        val addPosition = if (position == -2) list.lastIndex + 1 else position.takeIf { it != -1 }
            ?: (list.indexOf(source) + 1)
        list.addAll(addPosition, addItems)
        return addPosition
//        return if (age in ageTriggerRange && ageUnit.value == ageUnit.entries?.get(
//                ageUnitTriggerIndex
//            )
//        ) {
//            if (!list.contains(target)) {
//                val listIndex = list.indexOf(placeAfter)
//                list.add(
//                    listIndex + 1, target
//                )
//                listIndex + 1
//            } else
//                -1
//        } else {
//            val anyRemoved = list.remove(
//                target
//            )
//            if (anyRemoved) {
//                target.value = null
//                targetSideEffect?.let { sideEffectList ->
//                    list.removeAll(sideEffectList)
//                    sideEffectList.forEach { it.value = null }
//                }
//                302
//            } else -1
//        }
    }


    protected fun getDiffMonths(a: Calendar, b: Calendar): Int {
        var diffY = b.get(Calendar.YEAR) - a.get(Calendar.YEAR)
        if (a.get(Calendar.MONTH) > b.get(Calendar.MONTH) || a.get(Calendar.MONTH) == b.get(
                Calendar.MONTH
            ) && a.get(
                Calendar.DAY_OF_MONTH
            ) > b.get(
                Calendar.DAY_OF_MONTH
            )
        ) {
            diffY--
        }
        if (diffY != 0) return -1
        var diffM = b.get(Calendar.MONTH) - a.get(Calendar.MONTH)
        if (a.get(Calendar.DAY_OF_MONTH) > b.get(Calendar.DAY_OF_MONTH)) {
            diffM--
        }
        if (diffM < 0) diffM += 12

        return diffM
    }

    private fun getDiffDays(a: Calendar, b: Calendar): Int {
        val millisDiff = b.timeInMillis - a.timeInMillis
        return TimeUnit.MILLISECONDS.toDays(millisDiff).toInt()
    }

    protected fun getEddFromLmp(lmp: Long) =

        Calendar.getInstance().apply {
            timeInMillis = lmp
            add(Calendar.WEEK_OF_YEAR, 40)
        }.timeInMillis

    protected fun getANCMaxFromLmp(lmp: Long) =

        Calendar.getInstance().apply {
            timeInMillis = lmp
            add(Calendar.DAY_OF_YEAR, 294)
           // add(Calendar.WEEK_OF_YEAR, 42)
        }.timeInMillis

    protected fun getMinFromMaxForLmp(lmp: Long) =

        Calendar.getInstance().apply {
            timeInMillis = lmp
            add(Calendar.WEEK_OF_YEAR, -57)
        }.timeInMillis


    protected suspend fun emitAlertErrorMessage(
        @StringRes errorMessage: Int
    ) {
        _alertErrorMessageFlow.emit(resources.getString(errorMessage))
    }

    protected fun assignValuesToAgeAndAgeUnitFromDob(
        dob: Long,
//        ageElement: FormElement,
//        ageUnitElement: FormElement,
        ageAtMarriageElement: FormElement? = null,
        timeStampDateOfMarriage: Long? = null
    ): Int {
//        ageUnitElement.errorText = null
//        ageElement.errorText = null
        val calDob = Calendar.getInstance().apply {
            timeInMillis = dob
        }.setToStartOfTheDay()
        val calNow = Calendar.getInstance().setToStartOfTheDay()
        val yearsDiff = getDiffYears(calDob, calNow)
        ageAtMarriageElement?.value = null
        ageAtMarriageElement?.max = yearsDiff.toLong()
        timeStampDateOfMarriage?.let {
            ageAtMarriageElement?.value =
                getDiffYears(calDob, Calendar.getInstance().apply { timeInMillis = it }).toString()
        }
        if (yearsDiff > 0) {
//            ageUnitElement.value = ageUnitElement.entries?.last()
//            ageElement.value = yearsDiff.toString()
            return -1
        } else {
            val monthDiff = getDiffMonths(calDob, calNow)
            if (monthDiff > 0) {
//                ageUnitElement.value = ageUnitElement.entries?.get(1)
//                ageElement.value = monthDiff.toString()
                return -1
            } else {
                val dayDiff = getDiffDays(calDob, calNow)
                if (dayDiff >= 0) {
//                    ageUnitElement.value = ageUnitElement.entries?.get(0)
//                    ageElement.value = dayDiff.toString()
                    return -1
                }
            }
            return -1
        }
    }


    protected fun assignValuesToAgeFromDob(
        dob: Long, ageElement: FormElement
    ): Int {
        ageElement.errorText = null
        val calDob = Calendar.getInstance().apply {
            timeInMillis = dob
        }.setToStartOfTheDay()
        val calNow = Calendar.getInstance().setToStartOfTheDay()
        val yearsDiff = getDiffYears(calDob, calNow)
        if (yearsDiff > 0) {
            ageElement.value = yearsDiff.toString()
        } else
            ageElement.value = "0"
        return -1
    }

    protected fun getDoMFromDoR(yearsSinceMarriage: Int?, regDate: Long): Long? {
        if (yearsSinceMarriage == null) return null
        val cal = Calendar.getInstance()
//        cal.timeInMillis = regDate
        cal.add(Calendar.YEAR, -1 * yearsSinceMarriage)
        return cal.timeInMillis

    }


    protected fun validateEmptyOnEditText(formElement: FormElement): Int {
        if (formElement.required) {
            if (formElement.value.isNullOrEmpty()) formElement.errorText =
                resources.getString(R.string.form_input_empty_error)
            else {
                formElement.errorText = null
            }
        }
        return -1
    }

    private fun String.isAllUppercaseOrSpace() =
        takeIf { it.isNotEmpty() }?.toCharArray()?.all { it.isUpperCase() || it.isWhitespace() }
            ?: false


    private fun String.isAllAlphabetsAndSpace() =
        takeIf { it.isNotEmpty() }?.toCharArray()?.all { it.isWhitespace() || it.isLetter() }
            ?: false

    private fun String.isThereAnyNumber() =
        takeIf { it.isNotEmpty() }?.toCharArray()?.any { it.isDigit() }
            ?: false

    private fun String.isAllAlphaNumericAndSpace() =
        takeIf { it.isNotEmpty() }?.toCharArray()
            ?.all { it.isWhitespace() || it.isLetter() || it.isDigit() }
            ?: false

    private fun String.isAllAlphaNumeric() =
        takeIf { it.isNotEmpty() }?.toCharArray()
            ?.all { it.isLetter() || it.isDigit() }
            ?: false

    private fun String.isAnyAlphabetOrSpace() =
        takeIf { it.isNotEmpty() }?.toCharArray()
            ?.any { it.isWhitespace() || it.isLetter() }
            ?: false

    protected fun validateAllCapsOrSpaceOnEditText(formElement: FormElement): Int {
        if (currentLanguage.toString() == english) {
            if (formElement.allCaps) {
                formElement.value?.takeIf { it.isNotEmpty() }?.isAllUppercaseOrSpace()?.let {
                    Timber.d("Is ok : $it")
                    formElement.errorText = if (it) null
                    else resources.getString(R.string.form_input_upper_case_error)
                } ?: run {
                    if (!formElement.required) formElement.errorText = null
                }
            }
        }
        return -1
    }

    protected fun validateEditTextWithTextNonNumericHindiEnabled(formElement: FormElement): Int {
        val value = formElement.value.orEmpty().trim()

        // Function to check if a character is Hindi or Assamese
        fun Char.isHindiOrAssamese(): Boolean {
            return this in '\u0900'..'\u097F' || this in '\u0980'..'\u09FF'
        }

        // Function to check if a string contains only uppercase English letters or spaces
        fun String.isAllUppercaseOrSpace(): Boolean {
            return this.all { it.isUpperCase() || it.isWhitespace() || it.isHindiOrAssamese() }
        }

        when {
            value.isEmpty() -> {
                if (formElement.required) {
                    formElement.errorText = resources.getString(R.string.form_input_empty_error)
                } else {
                    formElement.errorText = null
                }
                return -1
            }
            !value.isAllUppercaseOrSpace() -> {
                formElement.errorText = resources.getString(R.string.form_input_alphabet_space_only_error)
                return -1
            }
        }

        // Convert only English letters to uppercase, keep Hindi/Assamese as is
        val transformedValue = value.map {
            if (it.isLowerCase() && !it.isHindiOrAssamese()) it.uppercaseChar() else it
        }.joinToString("")

        formElement.value = transformedValue

        return -1
    }

    protected fun validateAllCapsOrSpaceOnEditTextWithHindiEnabled(formElement: FormElement): Int {
        val value = formElement.value.orEmpty().trim()

        // Function to check if a character is Hindi or Assamese
        fun Char.isHindiOrAssamese(): Boolean {
            return this in '\u0900'..'\u097F' || this in '\u0980'..'\u09FF'
        }

        // Function to check if a string contains only uppercase English letters or spaces
        fun String.isAllUppercaseOrSpace(): Boolean {
            return this.all { it.isUpperCase() || it.isWhitespace() || it.isHindiOrAssamese() }
        }

        if (formElement.allCaps) {
            when {
                value.isEmpty() -> {
                    if (formElement.required) {
                        formElement.errorText = resources.getString(R.string.form_input_empty_error)
                    } else {
                        formElement.errorText = null
                    }
                    return -1
                }
                !value.isAllUppercaseOrSpace() -> {
                    formElement.errorText = resources.getString(R.string.form_input_upper_case_error)
                    return -1
                }
            }

            // Convert only English letters to uppercase, keep Hindi/Assamese as is
            val transformedValue = value.map {
                if (it.isLowerCase() && !it.isHindiOrAssamese()) it.uppercaseChar() else it
            }.joinToString("")

            formElement.value = transformedValue
        }

        return -1
    }

    protected fun validateEditTextFullLengthOccupied(formElement: FormElement): Int {

        formElement.value?.takeIf { it.isNotEmpty() }?.let {
            Timber.d("length : ${it.length}")
            formElement.errorText = if (it.length == formElement.etMaxLength) null
            else resources.getString(
                R.string.form_input_missing_entry_error,
                formElement.etMaxLength
            )
        } ?: run {
            formElement.errorText = null
        }
        return -1
    }

    protected fun validateAllAlphabetsSpaceOnEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.isAllAlphabetsAndSpace()?.let {
            if (formElement.errorText != null && formElement.errorText != resources.getString(R.string.form_input_alphabet_space_only_error))
                return@let
            if (it) formElement.errorText = null
            else formElement.errorText =
                resources.getString(R.string.form_input_alphabet_space_only_error)
        }
        return -1
    }

    protected fun validateAllAlphabetsSpecialOnEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.isThereAnyNumber()?.let {
            if (formElement.errorText != null && formElement.errorText != resources.getString(R.string.form_input_alphabet_special_only_error))
                return@let
            if (it) formElement.errorText =
                resources.getString(R.string.form_input_alphabet_special_only_error)
            else formElement.errorText =
                null
        }
        return -1
    }

    protected fun validateAllAlphabetsSpecialAndNumericOnEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.let { input ->
            val regex = "^[\\p{L}\\p{M}0-9\\s\\p{Punct}]+$".toRegex() // allows Unicode letters, combining marks (vowel signs, anusvara, nukta), numbers, spaces, and special characters

            val isValid = regex.matches(input)
            if (!isValid) {
                formElement.errorText = resources.getString(R.string.form_input_alphabet_special__digit_only_error)
            } else {
                formElement.errorText = null
            }
        }
        return -1
    }


    protected fun validateAllAlphaNumericSpaceOnEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.let {
            val isValid = it.isAllAlphaNumericAndSpace()
            if (formElement.errorText != null && formElement.errorText != resources.getString(R.string.form_input_alph_numeric_space_only_error))
                return@let
            if (isValid) formElement.errorText = null
            else formElement.errorText =
                resources.getString(R.string.form_input_alph_numeric_space_only_error)
        } ?: kotlin.run {
            formElement.errorText = null
        }
        return -1
    }
    fun String.isValid(): Boolean {
        return this.matches(Regex("^\\d{14}$"))
    }

    protected fun validateABHANumberEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.let {
            val isValid = it.isValid()
            if (formElement.errorText != null && formElement.errorText != resources.getString(R.string.abha_number_digit))
                return@let
            if (isValid) formElement.errorText = null
            else formElement.errorText =
                resources.getString(R.string.abha_number_digit)
        } ?: kotlin.run {
            formElement.errorText = null
        }
        return -1
    }

    protected fun validateAllAlphaNumericOnEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.let {
            val isValid = it.isAllAlphaNumeric()
            if (formElement.errorText != null && formElement.errorText != resources.getString(R.string.form_input_alph_numeric_space_only_error))
                return@let
            if (isValid) formElement.errorText = null
            else formElement.errorText =
                resources.getString(R.string.form_input_alph_numeric_space_only_error)
        } ?: kotlin.run {
            formElement.errorText = null
        }
        return -1
    }
    private fun String.isValidFormat() = takeIf {
        matches(Regex("^[A-Z]{4}[0-9]{7}$"))
    } != null

    protected fun validateIFSCEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.let {
            val isValid = it.isValidFormat()
            if (formElement.errorText != null && formElement.errorText != resources.getString(R.string.ifsc))
                return@let
            if (isValid) formElement.errorText = null
            else formElement.errorText =
                resources.getString(R.string.ifsc)
        } ?: kotlin.run {
            formElement.errorText = null
        }
        return -1
    }

    protected fun validateNoAlphabetSpaceOnEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.isAnyAlphabetOrSpace()?.let {
            if (formElement.errorText != null && formElement.errorText != resources.getString(R.string.form_input__no_alpha_space_error))
                return@let
            if (it) formElement.errorText =
                resources.getString(R.string.form_input__no_alpha_space_error)
            else formElement.errorText =
                null
        } ?: kotlin.run {
            formElement.errorText = null
        }
        return -1
    }

    protected fun validateBirthCertificateNumber(formElement: FormElement): Int {
        val value = formElement.value?.trim() ?: ""

        formElement.errorText = null

        if (value.isEmpty()) {
            return 0
        }

        if (!value.matches(Regex("^[A-Za-z0-9]+$"))) {
            formElement.errorText = resources.getString(R.string.error_invalid_birth_cert)
            return -1
        }

        if (value.length !in 6..20) {
            formElement.errorText = resources.getString(R.string.error_birth_cert_length)
            return -1
        }

        if (value.all { it == value[0] }) {
            formElement.errorText = resources.getString(R.string.error_invalid_birth_cert)
            return -1
        }

        val digitOnly = value.all { it.isDigit() }
        if (digitOnly) {
            val freq = value.groupingBy { it }.eachCount()
            if (freq.any { it.value > value.length / 2 }) {
                formElement.errorText = resources.getString(R.string.error_invalid_birth_cert)
                return -1
            }
        }

        formElement.errorText = null
        return 0
    }
    protected fun validateAllDigitOnEditText(formElement: FormElement): Int {
        formElement.value?.takeIf { it.isNotEmpty() }?.all { it.isDigit() }?.let {
            if (it) formElement.errorText = null
            else formElement.errorText =
                resources.getString(R.string.form_input_digit_only_error)
        } ?: kotlin.run {
            formElement.errorText = null
        }
        return -1
    }

    protected fun validateUploads(
        uploads: List<FormElement>,
        minRequired: Int = 2
    ): Int {
        val uploadCount = uploads.count { !it.value.isNullOrEmpty() }

        return if (uploadCount < minRequired) {
            uploads.forEach {
                if (it.value.isNullOrEmpty()) {
                    it.errorText = resources.getString(R.string.form_input_empty_error)
                }
            }
            0
        } else {
            uploads.forEach { it.errorText = null }
            -1
        }
    }




   /* protected fun validateIntMinMax(formElement: FormElement): Int {
        formElement.errorText = formElement.value?.takeIf { it.isNotEmpty() }?.toLong()?.let {
            formElement.min?.let { min ->
                formElement.max?.let { max ->
                    if (it < min) {
                        resources.getString(
                            R.string.form_input_min_limit_error, formElement.title, min
                        )
                    } else if (it > max) {
                        resources.getString(
                            R.string.form_input_max_limit_error, formElement.title, max
                        )
                    } else null
                }
            }
        }
        return -1
    }*/

    protected fun validateIntMinMax(formElement: FormElement): Int {
        val inputValue = formElement.value

        val longValue = inputValue?.takeIf { it.isNotEmpty() }?.toLongOrNull()

        formElement.errorText = if (longValue == null) {
            null
        } else {
            formElement.min?.let { min ->
                formElement.max?.let { max ->
                    when {
                        longValue < min -> resources.getString(
                            R.string.form_input_min_limit_error, formElement.title, min
                        )

                        longValue > max -> resources.getString(
                            R.string.form_input_max_limit_error, formElement.title, max
                        )

                        else -> null
                    }
                }
            }
        }

        return -1
    }


    protected fun validateDoubleMinMax(formElement: FormElement): Int {
        formElement.errorText = formElement.value?.takeIf { it.isNotEmpty() }?.let {
            if (it.first() == '.')
                "0$it"
            else it
        }?. toDoubleOrNull()?.let {
            formElement.minDecimal?.let { min ->
                formElement.maxDecimal?.let { max ->
                    if (it < min) {
                        resources.getString(
                            R.string.form_input_min_limit_error_decimal, formElement.title, min
                        )
                    } else if (it > max) {
                        resources.getString(
                            R.string.form_input_max_limit_error_decimal, formElement.title, max
                        )
                    } else null
                }
            }
        }
        return -1
    }

    protected fun validateDoubleUpto1DecimalPlaces(formElement: FormElement): Int {
        formElement.errorText = formElement.value?.takeIf { it.isNotEmpty() }?.let {
            val periodCount = it.count { it == '.' }
            if (periodCount > 1) {
                "Invalid value"
            } else if (periodCount == 0) {
                if (it.any { !it.isDigit() })
                    "Invalid value"
                else
                    null
            } else {
                val prePeriod = it.substringBefore('.')
                val postPeriod = it.substringAfter('.')
                if (prePeriod.any { !it.isDigit() } || postPeriod.any { !it.isDigit() })
                    "Invalid value"
                else if (postPeriod.length > 1)
                    "Only 1 decimal place allowed"
                else
                    null
            }

        }
        return -1
    }


    protected fun validateMobileNumberOnEditText(formElement: FormElement): Int {
        formElement.errorText = formElement.value?.takeIf { it.isNotEmpty() }?.toLongOrNull()?.let {
            if (it < 6_000_000_000L || it == 6666666666L || it == 7777777777L || it == 8888888888L
                || it == 9999999999L
            ) resources.getString(R.string.form_input_error_invalid_mobile) else null
        }
        return -1
    }

//    protected fun validateNumberOnEditText(formElement: FormElement): Int {
//        val input = formElement.value?.trim() ?: ""
//
//        formElement.errorText = when {
////            input.isEmpty() -> resources.getString(R.string.form_input_error_mandatory)
////            input.any { !it.isDigit() } -> resources.getString(R.string.form_input_error_numeric_only)
//            input.length > 4 -> resources.getString(R.string.form_input_error_max_digits)
//            else -> null
//        }
//
//        return -1
//    }

    protected fun validateRchIdOnEditText(formElement: FormElement): Int {
        formElement.errorText = formElement.value?.takeIf { it.isNotEmpty() }?.let { text ->
            if (text.length < 12) resources.getString(R.string.form_input_error_invalid_rch) else {
                val firstChar = text.first()
                if (text.all { it == firstChar })
                    "All digits cannot be $firstChar"
                else
                    null
            }
        }
        return -1
    }

    protected fun validateAllZerosOnEditText(formElement: FormElement): Int {

        formElement.value?.takeIf { it.isNotEmpty() }?.let {
            if (it.all { it == '0' })
                formElement.errorText = "Cannot be 0"
            else
                formElement.errorText = null
        } ?: kotlin.run { formElement.errorText = null }
        return -1
    }

    protected fun validateWeightOnEditText(formElement: FormElement): Int {
        val value = formElement.value?.trim()

        if (value.isNullOrEmpty()) {
            formElement.errorText = null
            return -1
        }

        val weight = value.toDoubleOrNull()
        if (weight == null) {
            formElement.errorText = resources.getString(R.string.weight_enter_in_grams)
            return -1
        }

        when {
            weight <= 0 -> {
                formElement.errorText = resources.getString(R.string.weight_cannot_be_zero)
            }
            weight in 1.0..10.0 -> {
                formElement.errorText = resources.getString(R.string.weight_enter_in_grams_example)
            }
            weight < 500 -> {
                formElement.errorText = resources.getString(R.string.weight_min_500)
            }
            weight > 7000 -> {
                formElement.errorText = resources.getString(R.string.weight_max_7000)
            }
            else -> {
                formElement.errorText = null
            }
        }

        return -1
    }


    protected fun validateMcpOnEditText(formElement: FormElement): Int {
        formElement.errorText = formElement.value?.takeIf { it.isNotEmpty() }?.let {
            if (it.length < 12) resources.getString(R.string.form_input_error_invalid_mcp) else if (it.all { it == '0' }) {
                "Cannot be 0"
            } else null
        }
        return -1
    }

    protected fun validateAadharNoOnEditText(formElement: FormElement): Int {
        formElement.errorText = formElement.value?.takeIf { it.isNotEmpty() }?.let { text ->
            if (text.length < 12 || text.all { it == '0' }) resources.getString(R.string.form_input_error_invalid_aadhar) else null
        }
        return -1
    }

    private val bpRegex = Regex("(\\d{2,3})/(\\d{2,3})")

    protected fun validateForBp(
        bp: FormElement,
        minSys: Int = 50,
        maxSys: Int = 300,
        minDia: Int = 30,
        maxDia: Int = 200
    ): Int {
        if (bp.value.isNullOrEmpty()) {
            bp.errorText = null
            return -1
        }
        val matchResult = bpRegex.matchEntire(bp.value!!)
        if (matchResult == null)
            bp.errorText = resources.getString(R.string.bp_invalid_format)
        else {
            val sys = matchResult.groupValues[1].toInt()
            val dia = matchResult.groupValues[2].toInt()
            bp.errorText = if (sys < minSys) resources.getString(R.string.bp_systole_less_than, minSys)
            else if (sys > maxSys) resources.getString(R.string.bp_systole_greater_than, maxSys)
            else if (dia < minDia) resources.getString(R.string.bp_diastole_less_than, minDia)
            else if (dia > maxDia) resources.getString(R.string.bp_diastole_greater_than, maxDia)
            else if (dia > sys) resources.getString(R.string.bp_diastole_greater_than_systole)
            else null
        }
        return -1

    }


    fun getIndexById(id: Int): Int {
        return list.find { it.id == id }?.let {
            list.indexOf(it)
        } ?: -1
    }

    fun getListSize() = list.size

    fun setValueById(id: Int, value: String?) {
        list.find { it.id == id }?.let {
            it.value = value
        }
    }


    protected fun calculateAge(date: Long): Int {
        val dob = Calendar.getInstance()
        dob.timeInMillis = date
        val today = Calendar.getInstance()
        var age = today[Calendar.YEAR] - dob[Calendar.YEAR]
        if (today[Calendar.DAY_OF_MONTH] < dob[Calendar.DAY_OF_MONTH]) {
            age--
        }
        return age
    }

    protected fun calculateDob(age: Int): Long {
        val dob = Calendar.getInstance()
        dob.set(Calendar.YEAR, dob[Calendar.YEAR] - age)
        return dob.timeInMillis
    }


    fun getLocalValueInArray(arrayId: Int, entry: String?): String? {
        if (entry.isNullOrEmpty()) return null

        val englishArray = englishResources.getStringArray(arrayId)
        val localizedArray = resources.getStringArray(arrayId)

        // Try English lookup first (value was stored in English)
        val englishIndex = englishArray.indexOf(entry)
        if (englishIndex in englishArray.indices) {
            return localizedArray[englishIndex]
        }

        // Fallback: value was stored in localized language, find it directly
        val localIndex = localizedArray.indexOf(entry)
        if (localIndex in localizedArray.indices) {
            return localizedArray[localIndex]
        }

        Log.w("Dataset", "Entry '$entry' not found in array for ID $arrayId")
        return null
    }



    /*  fun getLocalValueInArray(arrayId: Int, entry: String?): String? {
          return if (entry.isNullOrEmpty()) {
              null
          } else {
              resources.getStringArray(arrayId)[englishResources.getStringArray(arrayId)
                  .indexOf(entry)]
          }
      }*/

    fun getEnglishValueInArray(arrayId: Int, entry: String?): String? {
        if (entry.isNullOrEmpty()) return null

        val localizedArray = resources.getStringArray(arrayId)
        val englishArray = englishResources.getStringArray(arrayId)
        val index = localizedArray.indexOf(entry)

        return if (index in localizedArray.indices) {
            englishArray[index]
        } else {
            Log.w("Dataset", "Entry '$entry' not found in localized array for ID $arrayId")
            null
        }
    }

    fun getEnglishCheckboxValues(arrayId: Int, indexValues: String?): String? {
        if (indexValues.isNullOrEmpty()) return null
        val englishArray = englishResources.getStringArray(arrayId)
        return indexValues.split("|")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in englishArray.indices }
            .joinToString("|") { englishArray[it] }
            .ifEmpty { null }
    }

    fun getCheckboxIndexesFromValues(arrayId: Int, storedValues: String?): String? {
        if (storedValues.isNullOrEmpty()) return null
        val parts = storedValues.split("|")
        if (parts.all { it.trim().toIntOrNull() != null }) return storedValues
        val englishArray = englishResources.getStringArray(arrayId)
        val localizedArray = resources.getStringArray(arrayId)
        return parts.mapNotNull { value ->
            val trimmed = value.trim()
            val englishIdx = englishArray.indexOf(trimmed)
            if (englishIdx >= 0) englishIdx
            else {
                val localIdx = localizedArray.indexOf(trimmed)
                if (localIdx >= 0) localIdx else null
            }
        }.sorted().joinToString("|") { it.toString() }.ifEmpty { null }
    }

    fun isValidChildGap(formElement: FormElement, firstDobStr: String?/*, secondDobStr: String?*/): Int {
        val dateFormat = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
        try {
            val firstDob = dateFormat.parse(firstDobStr)
            val secondDob = dateFormat.parse(formElement.value)

            if (firstDob == null || secondDob == null) {
                formElement.errorText = null //return false
            }

            // If twins (same DOB), it's valid
            if (firstDob == secondDob){
                formElement.errorText = null
                return -1
            } //true

            val diffInMillis = abs(secondDob.time - firstDob.time)
            val diffInDays = diffInMillis / (1000 * 60 * 60 * 24)

            // Valid if gap is 365 days (approx. 12 months) or more
            if (diffInDays >= 365){
                formElement.errorText = null
            }else{
                formElement.errorText = "Invalid date of birth! The minimum age difference should be at least 12 months."
            }

        } catch (e: Exception) {
            formElement.errorText = "Invalid date format or parsing error"//null // Invalid date format or parsing error
        }

        return -1
    }

}