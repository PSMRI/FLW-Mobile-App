package org.piramalswasthya.sakhi.ui.home_activity.all_household.new_household_registration

import android.content.Context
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
import org.piramalswasthya.sakhi.configuration.HouseholdFormDataset
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.HofAbhaPrefillCache
import org.piramalswasthya.sakhi.model.FamilyMember
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.model.MigrationStatusResolver
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.NetworkResult
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.HouseholdRepo
import org.piramalswasthya.sakhi.repositories.UserRepo
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class NewHouseholdViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    preferenceDao: PreferenceDao,
    @ApplicationContext context: Context,
    private val benRepo: BenRepo,
    private val householdRepo: HouseholdRepo,
    private val hofAbhaPrefillCache: HofAbhaPrefillCache,
    userRepo: UserRepo
) : ViewModel() {

    enum class State {
        IDLE, SAVING, SAVE_SUCCESS, SAVE_FAILED
    }

    private var isConsentAgreed = false

    fun setConsentAgreed() {
        isConsentAgreed = true
    }

    fun getIsConsentAgreed() = isConsentAgreed

    private val hhIdFromArgs = NewHouseholdFragmentArgs.fromSavedStateHandle(savedStateHandle).hhId
    private val isAshaFamily = NewHouseholdFragmentArgs.fromSavedStateHandle(savedStateHandle).isAshaFamily
    private val linkBenId = NewHouseholdFragmentArgs.fromSavedStateHandle(savedStateHandle).linkBenId
    val isLinkMode: Boolean get() = linkBenId != 0L

    private val _state = MutableLiveData(State.IDLE)
    val state: LiveData<State>
        get() = _state

    private val _readRecord = MutableLiveData(hhIdFromArgs > 0)
    val readRecord: LiveData<Boolean>
        get() = _readRecord

    val isNewRegistration: Boolean
        get() = hhIdFromArgs == 0L

    private lateinit var user: User
    private val dataset = HouseholdFormDataset(context, preferenceDao.getCurrentLanguage(),preferenceDao)
    val formList = dataset.listFlow
    private lateinit var household: HouseholdCache


    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                user = preferenceDao.getLoggedInUser()!!
                val locationRecord = preferenceDao.getLocationRecord()!!
                household = householdRepo.getRecord(hhIdFromArgs) ?: householdRepo.getDraftRecord()
                        ?: HouseholdCache(
                    householdId = 0,
                    ashaId = user.userId,
                    isDraft = true,
                    processed = "N",
                    registrationType = isAshaFamily,
                    locationRecord = locationRecord
                )
                dataset.setVillages(user.villages)
                val registeredMembers =
                    if (household.householdId == 0L) 0
                    else householdRepo.getRegisteredMemberCount(household.householdId)
                dataset.setupPage(household, registeredMembers)
            }
        }

    }

    fun saveForm() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    _state.postValue(State.SAVING)
                    // FLW-1250: migrant state before this save, for the status-change log
                    val isNewRegistration = household.householdId == 0L
                    val wasMigrant = household.isMigrant
                    val oldMigrationStatus = household.migrationStatus
                    dataset.mapValues(household, 1)
                    dataset.mapValues(household, 2)
                    dataset.mapValues(household, 3)
                    household.apply {
                        if (householdId == 0L) {
                            dataset.freezeHouseholdId(household, user.userId)
                            if (!isLinkMode) {
                                householdRepo.substituteHouseholdIdForDraft(household)
                            } else {
                                household.isDraft = false
                            }
                            serverUpdatedStatus = 1
                            processed = "N"
                        } else {
                            serverUpdatedStatus = 2
                            processed = "U"
                        }

                        if (createdTimeStamp == null) {
                            createdTimeStamp = System.currentTimeMillis()
                            createdBy = user.userName
                        }
                        updatedTimeStamp = System.currentTimeMillis()
                        updatedBy = user.userName
                    }
                    val migration = MigrationStatusResolver.resolve(
                        isNewRegistration = isNewRegistration,
                        wasMigrant = wasMigrant,
                        oldStatus = oldMigrationStatus,
                        oldDate = household.migrationStatusDate,
                        isMigrant = household.isMigrant,
                        requestedStatus = dataset.requestedMigrationStatus(),
                        movingOutDate = dataset.movingOutDate(),
                        registrationDate = household.createdTimeStamp ?: System.currentTimeMillis(),
                        now = System.currentTimeMillis(),
                    )
                    household.migrationStatus = migration.status
                    household.migrationStatusDate = migration.date
                    householdRepo.persistRecord(household)
                    if (migration.differsFrom(wasMigrant, oldMigrationStatus)) {
                        householdRepo.logMigrationChange(
                            hhId = household.householdId,
                            oldStatus = oldMigrationStatus.takeIf { wasMigrant },
                            newStatus = migration.status,
                            statusDate = migration.date ?: System.currentTimeMillis(),
                            userName = user.userName
                        )
                    }
                    if (linkBenId != 0L) {
                        benRepo.linkBeneficiaryToHousehold(linkBenId, household.householdId, "Self", 19)
                    }
                    // Hand off the fetched HoF ABHA details, keyed by this household's frozen id,
                    // so the HoF beneficiary registration can prefill gender/dob and persist abhId.
                    pendingAbhaMember?.let { hofAbhaPrefillCache.put(household.householdId, it) }
                    benRepo.updateBenToSync(household.householdId, SyncState.UNSYNCED)
                    _state.postValue(State.SAVE_SUCCESS)
                } catch (e: Exception) {
                    Timber.d("saving HH data failed!!")
                    _state.postValue(State.SAVE_FAILED)
                }
            }
        }
    }

    fun getHHId() = household.householdId
    fun getHoFName() = "${household.family?.familyHeadName} ${household.family?.familyName ?: ""}"


    private val _abhaUserDetails = MutableLiveData<NetworkResult<List<FamilyMember>>?>(null)
    val abhaUserDetails: LiveData<NetworkResult<List<FamilyMember>>?>
        get() = _abhaUserDetails

    // The HoF member used to prefill this household; published to the cache once the household saves.
    private var pendingAbhaMember: FamilyMember? = null

    fun getUserDetailsByAyushmanAbhaCardNo(abhaId: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                benRepo.getUserDetailsByAyushmanAbhaCardNo(abhaId, "")
            }
            _abhaUserDetails.postValue(result)
        }
    }

    fun clearAbhaUserDetails() {
        _abhaUserDetails.value = null
    }

    suspend fun prefillFromAyushmanCard(member: FamilyMember) {
        pendingAbhaMember = member
        dataset.prefillFromAyushmanCard(member)
    }

    fun getAbhaSubmitBtnId(): Int = dataset.getAbhaSubmitBtnId()

    fun getAbhaCardInput(): String? = dataset.getAbhaCardInput()

    fun updateListOnValueChanged(formId: Int, index: Int) {
        viewModelScope.launch {
            dataset.updateList(formId, index)
        }

    }

    fun setRecordExists(b: Boolean) {
        _readRecord.value = b


    }

    fun updateValueByIdAndReturnListIndex(id: Int, value: String): Int {
        dataset.setValueById(id, value)
        return dataset.getIndexById(id)
    }

}
