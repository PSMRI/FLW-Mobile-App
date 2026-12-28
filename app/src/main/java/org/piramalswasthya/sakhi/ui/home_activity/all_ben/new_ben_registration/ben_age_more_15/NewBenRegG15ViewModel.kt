package org.piramalswasthya.sakhi.ui.home_activity.all_ben.new_ben_registration.ben_age_more_15

import android.content.Context
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.sakhi.configuration.BenGenRegFormDataset
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.BenRegGen
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.repositories.UserRepo
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class NewBenRegG15ViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    @ApplicationContext context: Context,
    private val benRepo: BenRepo,
    preferenceDao: PreferenceDao,
    userRepo: UserRepo,
    private val consentRepo: ConsentRepo
) : ViewModel() {
    enum class State {
        IDLE, SAVING, SAVE_SUCCESS, SAVE_FAILED, CONSENT_REQUIRED
    }

    private val hhId = NewBenRegG15FragmentArgs.fromSavedStateHandle(savedStateHandle).hhId
    private val benIdFromArgs =
        NewBenRegG15FragmentArgs.fromSavedStateHandle(savedStateHandle).benId
    val isNewBeneficiary: Boolean get() = benIdFromArgs == 0L
    private val consentLocalIdKey = "dpdp_g15_consent_id"
    var consentLocalId: String?
        get() = savedStateHandle[consentLocalIdKey]
        set(value) { savedStateHandle[consentLocalIdKey] = value }
    var consentRequested: Boolean
        get() = savedStateHandle["dpdp_g15_consent_requested"] ?: false
        set(value) { savedStateHandle["dpdp_g15_consent_requested"] = value }

    private val _currentPage = MutableStateFlow(1)
    val currentPage = _currentPage.asStateFlow()
    val prevPageButtonVisibility = currentPage.transform {
        emit(it > 1)
    }
    val nextPageButtonVisibility = currentPage.transform {
        emit(it == 1 || (it == 2 && dataset.hasThirdPage()))
    }
    val submitPageButtonVisibility = currentPage.transform {
        emit(((it == 2 && !dataset.hasThirdPage()) || it == 3) && recordExists.value == false)
    }

    private val _state = MutableLiveData(State.IDLE)
    val state: LiveData<State>
        get() = _state


    private val _errorMessage = MutableLiveData<String?>(null)
    val errorMessage: LiveData<String?>
        get() = _errorMessage


    private val _recordExists = MutableLiveData(benIdFromArgs > 0)
    val recordExists: LiveData<Boolean>
        get() = _recordExists

    private lateinit var user: User
    private val dataset: BenGenRegFormDataset =
        BenGenRegFormDataset(context, preferenceDao.getCurrentLanguage())
    val formList = dataset.listFlow
    private lateinit var household: HouseholdCache
    private lateinit var ben: BenRegCache

    private var lastImageFormId: Int = 0


    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                user = preferenceDao.getLoggedInUser()!!
                household = benRepo.getHousehold(hhId)!!
                ben = benRepo.getBeneficiaryRecord(benIdFromArgs, hhId) ?: BenRegCache(
                    ashaId = user.userId,
                    beneficiaryId = -1,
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
                    isAdult = true,
                    isKid = false,
                    isDraft = true,
                    genDetails = BenRegGen(),
                    syncState = SyncState.UNSYNCED,
                    locationRecord = household.locationRecord,
                    isConsent = false
                )
                currentPage.collect {
                    when (it) {
                        1 -> dataset.setFirstPage(ben, household.family?.familyHeadPhoneNo)
                        2 -> {
                            dataset.setSecondPage(ben)
//                            dataset.mapValues(household, 1)
//                            householdRepo.persistRegisterRecord(household)
                        }

                        3 -> dataset.setThirdPage(ben)
                    }
                }
            }
        }
    }

    fun getIndexOfRelationToHead() = dataset.getIndexOfRelationToHead()
    fun getIndexOfAgeAtMarriage() = dataset.getIndexOfAgeAtMarriage()

//    fun getIndexOfExpectedDateOfDelivery() = dataset.getIndexOfExpectedDateOfDelivery()

    fun getIndexOfFatherName() = dataset.getIndexOfFatherName()
    fun getIndexOfMotherName() = dataset.getIndexOfMotherName()
    fun getIndexOfSpouseName() = dataset.getIndexOfSpouseName()
    fun getIndexOfMaritalStatus() = dataset.getIndexOfMaritalStatus()
    fun getIndexOfElement(id: Int) = dataset.getIndexById(id)

    fun updateValueByIdAndReturnListIndex(id: Int, value: String?): Int {
        dataset.setValueById(id, value)
        return dataset.getIndexById(id)
    }

    fun saveForm() {
        viewModelScope.launch {
            if (benIdFromArgs == 0L && consentLocalId == null) {
                _state.value = State.CONSENT_REQUIRED
                return@launch
            }
            withContext(Dispatchers.IO) {
                try {
                    _state.postValue(State.SAVING)
                    dataset.mapValues(ben, 2)
                    ben.apply {
                        if (beneficiaryId == -1L) {
                            benRepo.substituteBenIdForDraft(ben)
                            serverUpdatedStatus = 1
                            processed = "N"
                        } else {
                            serverUpdatedStatus = 2
                            processed = "U"
                        }

                        if (createdDate == null) {
                            createdDate = System.currentTimeMillis()
                            createdBy = user.userName
                        }
                        updatedDate = System.currentTimeMillis()
                        updatedBy = user.userName
                    }
                    val savedConsentId = consentLocalId
                    if (benIdFromArgs == 0L && savedConsentId != null) {
                        consentRepo.saveBeneficiaryWithConsent(savedConsentId, ben.beneficiaryId) {
                            benRepo.persistRecord(ben)
                        }
                    } else {
                        benRepo.persistRecord(ben)
                    }
                    _state.postValue(State.SAVE_SUCCESS)
                } catch (e: Exception) {
                    // e.g. persistRecord's "Failed to save beneficiary image" - report, don't crash.
                    Timber.d("saving Ben data failed!! $e")
                    _state.postValue(State.SAVE_FAILED)
                } catch (e: IllegalAccessError) {
                    Timber.d("saving Ben data failed!! $e")
                    _state.postValue(State.SAVE_FAILED)
                }
            }
        }
    }

    fun goToPreviousPage() {
        viewModelScope.launch {
            _currentPage.emit(currentPage.value - 1)
        }
    }

    fun goToNextPage() {
        viewModelScope.launch {
            _currentPage.emit(currentPage.value + 1)
        }
    }

    fun updateListOnValueChanged(formId: Int, index: Int) {
        viewModelScope.launch {
            dataset.updateList(formId, index)
        }

    }

    fun setCurrentImageFormId(id: Int) {
        lastImageFormId = id
    }

    fun setImageUriToFormElement(dpUri: Uri) {
        dataset.setImageUriToFormElement(lastImageFormId, dpUri)

    }

    fun resetErrorMessage() {
        _errorMessage.value = null
    }

}
