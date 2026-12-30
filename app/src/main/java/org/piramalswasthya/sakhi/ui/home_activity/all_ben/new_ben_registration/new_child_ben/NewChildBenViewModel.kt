package org.piramalswasthya.sakhi.ui.home_activity.all_ben.new_ben_registration.new_child_ben

import android.content.Context
import android.os.CountDownTimer
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.sakhi.model.HouseholdMembers
import org.piramalswasthya.sakhi.configuration.NewChildBenRegDataset
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.BenRegGen
import org.piramalswasthya.sakhi.model.BenRegKid
import org.piramalswasthya.sakhi.model.EligibleCoupleRegCache
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.model.LocationRecord
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.repositories.EcrRepo
import org.piramalswasthya.sakhi.repositories.HouseholdRepo
import org.piramalswasthya.sakhi.repositories.UserRepo
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.new_ben_registration.ben_form.NewBenRegFragmentArgs
import org.piramalswasthya.sakhi.utils.Log
import timber.log.Timber
import java.util.Calendar
import javax.inject.Inject

@HiltViewModel
class NewChildBenViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val preferenceDao: PreferenceDao,
    @ApplicationContext context: Context,
    private val benRepo: BenRepo,
    private val ecrRepo: EcrRepo,
    private val householdRepo: HouseholdRepo,
    userRepo: UserRepo,
    private val consentRepo: ConsentRepo
) : ViewModel() {
    enum class State {
        IDLE, SAVING, SAVE_SUCCESS, SAVE_FAILED
    }

    lateinit var countDownTimer: CountDownTimer


    sealed class ListUpdateState {
        object Idle : ListUpdateState()

        object Updating : ListUpdateState()
        class Updated(val formElementId: Int) : ListUpdateState()
    }


    val hhId = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).hhId
    val relToHeadId =
        NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).relToHeadId
    private val benGender =
        when (NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).gender) {
            1 -> Gender.MALE
            2 -> Gender.FEMALE
            3 -> Gender.TRANSGENDER
            else -> null
        }

    val isHoF = relToHeadId == 18

    var isBenMarried = false

    companion object {
        var isOtpVerified = false
        private const val KEY_DPDP_CONSENT_ID = "dpdp_consent_id"
        private const val KEY_DPDP_CONSENT_REQUESTED = "dpdp_consent_requested"
    }

    var dpdpConsentId: String?
        get() = savedStateHandle[KEY_DPDP_CONSENT_ID]
        set(value) {
            savedStateHandle[KEY_DPDP_CONSENT_ID] = value
        }

    var dpdpConsentRequested: Boolean
        get() = savedStateHandle[KEY_DPDP_CONSENT_REQUESTED] ?: false
        set(value) {
            savedStateHandle[KEY_DPDP_CONSENT_REQUESTED] = value
        }

    val usesDpdpConsent: Boolean
        get() = oldChildCount == 0 || dpdpConsentRequested || dpdpConsentId != null

    fun needsDpdpConsentForNewChild(formId: Int): Boolean =
        formId == dataset.noOfChildren.id &&
            dpdpConsentId == null &&
            !dpdpConsentRequested &&
            (dataset.noOfChildren.value?.toIntOrNull() ?: 0) > oldChildCount

    val benIdFromArgs =
        NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).benId
    private val SelectedbenIdFromArgs =
        NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).selectedBenId

    val selectedBenId: Long get() = SelectedbenIdFromArgs

    private val isAddspouse =
        NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).isAddSpouse

    private val _state = MutableLiveData(State.IDLE)
    val state: LiveData<State>
        get() = _state
    private val _listUpdateState: MutableLiveData<ListUpdateState> =
        MutableLiveData(ListUpdateState.Idle)
    val listUpdateState: LiveData<ListUpdateState>
        get() = _listUpdateState

    private val _addMemberBlock = MutableLiveData<HouseholdMembers.AddMemberBlock?>(null)
    /** FLW-1250: set when the household is full or Migrant Out, so nothing was saved. */
    val addMemberBlock: LiveData<HouseholdMembers.AddMemberBlock?>
        get() = _addMemberBlock
    fun addMemberBlockShown() { _addMemberBlock.value = null }

    /** True when the block was found on opening the form: the screen then closes. */
    var isBlockedOnOpen = false
        private set

    private val _recordExists = MutableLiveData(SelectedbenIdFromArgs != 0L)
    val recordExists: LiveData<Boolean>
        get() = _recordExists


    private var isConsentAgreed = false

    fun setConsentAgreed() {
        isConsentAgreed = true
    }

    fun getIsConsentAgreed() = isConsentAgreed

    private lateinit var user: User
    val dataset: NewChildBenRegDataset =
        NewChildBenRegDataset(context, preferenceDao.getCurrentLanguage())
    val formList = dataset.listFlow
    private lateinit var household: HouseholdCache
    private lateinit var ben: BenRegCache
    private lateinit var locationRecord: LocationRecord

    private var lastImageFormId: Int = 0
    var otp = 1234

    private var ecrForm: EligibleCoupleRegCache? = null
    var oldChildCount = 0


    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                setUpPage()
            }
        }
    }

    private suspend fun setUpPage() {

        user = preferenceDao.getLoggedInUser() ?: run {
            Timber.e("User not logged in")
            _state.postValue(State.SAVE_FAILED)
            return
        }
        household = benRepo.getHousehold(hhId) ?: run {
            Timber.e("Household not found: hhId=$hhId")
            _state.postValue(State.SAVE_FAILED)
            return
        }
        locationRecord = household.locationRecord

        val benForEcr = ecrRepo.getBenFromId(SelectedbenIdFromArgs)
        val savedEcr = ecrRepo.getSavedRecord(SelectedbenIdFromArgs)
//        val recordExistsLocal = savedEcr != null
        if (savedEcr != null) {
            ecrForm = savedEcr

        } else if (benForEcr != null) {
            val calDob = Calendar.getInstance().apply {
                timeInMillis = benForEcr.dob
            }
            ecrForm = EligibleCoupleRegCache(
                benId = benForEcr.beneficiaryId,
                syncState = SyncState.UNSYNCED,
                createdBy = user.userName,
                updatedBy = user.userName,
                lmp_date = calDob.timeInMillis,
                isKitHandedOver = false
            )
            oldChildCount = 0
        } else {
            oldChildCount = 0
        }

        ben = benRepo.getBeneficiaryRecord(SelectedbenIdFromArgs, hhId) ?: run {
            Timber.e("Beneficiary not found: benId=$SelectedbenIdFromArgs, hhId=$hhId")
            _state.postValue(State.SAVE_FAILED)
            return
        }
        _isDeath.postValue(ben.isDeath ?: false)

        isBenMarried = ben.genDetails?.maritalStatus != "Unmarried"
        isOtpVerified = ben.isConsent

        val familyList = benRepo.getBenListFromHousehold(hhId)
        val hoFBen = familyList.firstOrNull { it.beneficiaryId == household.benId }
        val selectedben = familyList.firstOrNull { it.beneficiaryId == SelectedbenIdFromArgs }
        val childList = benRepo.getChildBenListFromHousehold(hhId,SelectedbenIdFromArgs,selectedben?.firstName)
       val  recordExistsLocal = childList.isNotEmpty()
        oldChildCount = childList.size
        // FLW-1250: nothing to show or add when the household is full or Migrant Out.
        // With children already registered the form still opens, to view or edit them.
        if (childList.isEmpty()) householdRepo.getAddMemberBlock(hhId)?.let { block ->
            isBlockedOnOpen = true
            _addMemberBlock.postValue(block)
            return
        }
        val above15Childcount = benRepo.getChildAbove15(hhId, SelectedbenIdFromArgs,selectedben?.firstName)

        _recordExists.postValue(recordExistsLocal)

        Log.e("DATANEW",childList.toString())
        dataset.setUpPage(
            if (recordExistsLocal) ecrForm else null,
            household = household,
            hoF = hoFBen,
            benGender = ben.gender ?: benGender ?: Gender.MALE,
            relationToHeadId = relToHeadId,
            hoFSpouse = familyList.filter {
                it.familyHeadRelationPosition == 5 || it.familyHeadRelationPosition == 6
            },
            selectedben,
            isAddspouse,
            childList,
            above15Childcount
        )
    }


    fun saveForm() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {

                try {
                    _state.postValue(State.SAVING)

                    val childCount = dataset.noOfChildren.value?.toIntOrNull() ?: 0

                    // FLW-1250: all new children must fit in the household's total
                    val newChildren = childCount - oldChildCount
                    if (newChildren > 0) householdRepo.getAddMemberBlock(hhId, newChildren)?.let { block ->
                        _addMemberBlock.postValue(block)
                        _state.postValue(State.IDLE)
                        return@withContext
                    }

                    val consentId = dpdpConsentId
                    if (consentId != null) {
                        consentRepo.saveBeneficiariesWithConsent(consentId) { saveNewChildren() }
                    } else saveNewChildren()

                    benRepo.updateBeneficiaryChildrenAdded(
                        hhId,
                        SelectedbenIdFromArgs,
                        SyncState.UNSYNCED
                    )
                    dataset.mapValues(ecrForm!!, 1)
                    ecrRepo.persistRecord(ecrForm!!)
                    _state.postValue(State.SAVE_SUCCESS)

                } catch (e: Exception) {
                    Timber.d("saving Ben data failed: $e")
                    _state.postValue(State.SAVE_FAILED)
                }
            }
        }
    }

    private suspend fun saveNewChildren(): List<Long> {
        val savedIds = mutableListOf<Long>()
        val childCount = dataset.noOfChildren.value?.toIntOrNull() ?: 0

        for (i in (oldChildCount + 1)..childCount) {

            val benIdToSet = minOf(benRepo.getMinBenId() - 1L, -1L)

            val ben = BenRegCache(
                ashaId = user.userId,
                beneficiaryId = benIdToSet,
                isDeath = false,
                isDeathValue = "",
                dateOfDeath = "",
                timeOfDeath = "",
                reasonOfDeath = "",
                reasonOfDeathId = -1,
                placeOfDeath = "",
                placeOfDeathId = -1,
                otherPlaceOfDeath = "",
                householdId = hhId,
                isAdult = false,
                isKid = true,
                isDraft = true,
                kidDetails = BenRegKid(),
                genDetails = BenRegGen(),
                syncState = SyncState.UNSYNCED,
                locationRecord = locationRecord,
                isConsent = isOtpVerified
            )

            val mapped = dataset.mapChild(ben, i)

            mapped.apply {
                if (beneficiaryId < 0L) {
                    serverUpdatedStatus = 1
                    processed = "N"
                } else {
                    serverUpdatedStatus = 2
                    processed = "U"
                }
                syncState = SyncState.UNSYNCED

                if (createdDate == null) {
                    createdDate = System.currentTimeMillis()
                    createdBy = user.userName
                }
                updatedDate = System.currentTimeMillis()
                updatedBy = user.userName
            }

            benRepo.persistRecord(mapped)
            savedIds.add(mapped.beneficiaryId)
        }
        return savedIds
    }

    fun updateListOnValueChanged(formId: Int, index: Int) {
        viewModelScope.launch {
            _listUpdateState.value = ListUpdateState.Updating
            dataset.updateList(formId, index)
            _listUpdateState.value = ListUpdateState.Updated(formId)
        }

    }

    fun resetListUpdateState() {
        _listUpdateState.value = ListUpdateState.Idle
    }

    private val _isDeath = MutableLiveData<Boolean>()
    val isDeath: LiveData<Boolean> get() = _isDeath

    fun getBenGender() = ben.gender
    fun getBenName() = "${ben.firstName} ${ben.lastName ?: ""}"
    fun isHoFMarried() = isHoF && ben.genDetails?.maritalStatusId == 2


    fun setCurrentImageFormId(id: Int) {
        lastImageFormId = id
    }


    fun updateValueByIdAndReturnListIndex(id: Int, value: String?): Int {
        dataset.setValueById(id, value)
        return dataset.getIndexById(id)
    }


    fun setRecordExist(b: Boolean) {
        _recordExists.value = b
    }


    fun getIndexOfChildren(): Int {
        return dataset.getIndexOfChildren()
    }


    fun getIndexOfMaleChildren(): Int {
        return dataset.getIndexOfMaleChildren()
    }

    fun getIndexOfFeMaleChildren(): Int {
        return dataset.getIndexOfFeMaleChildren()
    }

    fun getIndexOfAge1(): Int {
        return dataset.getIndexOfAge1()
    }

    fun getIndexOfGap1(): Int {
        return dataset.getIndexOfGap1()
    }

    fun getIndexOfAge2(): Int {
        return dataset.getIndexOfAge2()
    }

    fun getIndexOfGap2(): Int {
        return dataset.getIndexOfGap2()
    }

    fun getIndexOfAge3(): Int {
        return dataset.getIndexOfAge3()
    }

    fun getIndexOfGap3(): Int {
        return dataset.getIndexOfGap3()
    }

    fun getIndexOfAge4(): Int {
        return dataset.getIndexOfAge4()
    }

    fun getIndexOfGap4(): Int {
        return dataset.getIndexOfGap4()
    }

    fun getIndexOfAge5(): Int {
        return dataset.getIndexOfAge5()
    }

    fun getIndexOfGap5(): Int {
        return dataset.getIndexOfGap5()
    }

    fun getIndexOfAge6(): Int {
        return dataset.getIndexOfAge6()
    }

    fun getIndexOfGap6(): Int {
        return dataset.getIndexOfGap6()
    }

    fun getIndexOfAge7(): Int {
        return dataset.getIndexOfAge7()
    }

    fun getIndexOfGap7(): Int {
        return dataset.getIndexOfGap7()
    }

    fun getIndexOfAge8(): Int {
        return dataset.getIndexOfAge8()
    }

    fun getIndexOfGap8(): Int {
        return dataset.getIndexOfGap8()
    }

    fun getIndexOfAge9(): Int {
        return dataset.getIndexOfAge9()
    }

    fun getIndexOfGap9(): Int {
        return dataset.getIndexOfGap9()
    }


}