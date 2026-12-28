package org.piramalswasthya.sakhi.ui.home_activity.all_household

import androidx.lifecycle.LiveData
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.model.HouseholdMembers
import org.piramalswasthya.sakhi.model.MigrationStatus
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.HouseHoldBasicDomain
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.HouseholdRepo
import org.piramalswasthya.sakhi.repositories.RecordsRepo
import timber.log.Timber
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AllHouseholdViewModel @Inject constructor(
    private val householdRepo: HouseholdRepo, recordsRepo: RecordsRepo, private val benRepo: BenRepo,
    private val preferenceDao: PreferenceDao,
    savedStateHandle: SavedStateHandle = SavedStateHandle(),
    ) : ViewModel() {

    /** FLW-1250: [AllHouseholdListType.ALL] or [AllHouseholdListType.MIGRANT] (nav arg "listType"). */
    val listType: Int = savedStateHandle.get<Int>("listType") ?: AllHouseholdListType.ALL
    val isMigrantList: Boolean get() = listType == AllHouseholdListType.MIGRANT

    /** Migrant list tab: false = Active (Migrant In), true = Migrated Out. */
    private val showMigratedOut = MutableStateFlow(false)
    val isShowingMigratedOut: Boolean get() = showMigratedOut.value

    fun showMigratedOut(show: Boolean) {
        showMigratedOut.value = show
    }

    private val _migrationMessage = MutableLiveData<Int?>(null)
    /** One-off string resource to show after a Migrant In/Out change. */
    val migrationMessage: LiveData<Int?> get() = _migrationMessage
    fun migrationMessageShown() { _migrationMessage.value = null }

    private val _hasDraft = MutableLiveData(false)
    val hasDraft: LiveData<Boolean>
        get() = _hasDraft

    private val filter = MutableStateFlow("")

    private val _navigateToNewHouseholdRegistration = MutableLiveData(false)
    val navigateToNewHouseholdRegistration: LiveData<Boolean>
        get() = _navigateToNewHouseholdRegistration

    private val sourceList: Flow<List<HouseHoldBasicDomain>> =
        if (listType == AllHouseholdListType.MIGRANT) {
            showMigratedOut.flatMapLatest { out ->
                if (out) recordsRepo.migrantOutHhList else recordsRepo.migrantInHhList
            }
        } else recordsRepo.hhList

    val householdList = sourceList.combine(filter) { list, filter ->
        filterHH(list, filter)
    }
    private var _selectedHouseholdId: Long = 0

    private val _householdBenList = mutableListOf<BenRegCache>()
    val householdBenList: List<BenRegCache>
        get() = _householdBenList

    val selectedHouseholdId: Long
        get() = _selectedHouseholdId

    private var _selectedHousehold: HouseholdCache? = null
    val selectedHousehold: HouseholdCache?
        get() = _selectedHousehold


    fun checkDraft() {
        viewModelScope.launch {
            _hasDraft.value = householdRepo.getDraftRecord() != null
        }
    }

    fun navigateToNewHouseholdRegistration(delete: Boolean) {

        viewModelScope.launch {
            if (delete) householdRepo.deleteHouseholdDraft()
            _navigateToNewHouseholdRegistration.value = true
        }
    }

    fun navigateToNewHouseholdRegistrationCompleted() {
        _navigateToNewHouseholdRegistration.value = false
    }

    fun filterText(text: String) {
        viewModelScope.launch {
            filter.emit(text.trim())
        }

    }

    private fun filterHH(
        list: List<HouseHoldBasicDomain>,
        filter: String
    ): List<HouseHoldBasicDomain> {

        val filteredList = if (filter.isBlank()) {
            list
        } else {
            val filterText = filter.trim().lowercase().replace(" ", "")
            list.filter {
                it.hhId.toString().contains(filterText) ||
                        it.headFullName.lowercase().replace(" ", "").contains(filterText) ||
                        it.contactNumber.contains(filterText)
            }
        }

        // FLW-1250: Migrated Out keeps the query order (latest moving-out date first).
        if (isMigrantList && showMigratedOut.value) return filteredList
        return filteredList.sortedWith(
            compareBy<HouseHoldBasicDomain> { it.isDeactivate }
                .thenByDescending { maxOf(it.updatedTimeStamp ?: 0L, it.createdTimeStamp ?: 0L) }
        )
    }


    fun resetSelectedHouseholdId() {
        _selectedHouseholdId = 0
        _householdBenList.clear()
    }

    fun setSelectedHouseholdId(id: Long) {
        _selectedHouseholdId = id
        viewModelScope.launch {
            loadSelectedHousehold(id)
        }
    }

    suspend fun loadSelectedHousehold(id: Long) {
        _selectedHouseholdId = id
        _selectedHousehold = withContext(Dispatchers.IO) {
            householdRepo.getRecord(id)
        }
        _householdBenList.clear()
        _householdBenList.addAll(householdRepo.getAllBenOfHousehold(id))
    }


    fun deActivateHouseHold(houseHoldBasicDomain: HouseHoldBasicDomain) {
        viewModelScope.launch {
            val user = preferenceDao.getLoggedInUser() ?: run {
                return@launch
            }
            val houseHoldCache = householdRepo.getRecord(houseHoldBasicDomain.hhId) ?: run {
                return@launch
            }
            houseHoldBasicDomain.apply {
                isDeactivate = !isDeactivate
            }.also {
                houseHoldCache.isDeactivate = houseHoldBasicDomain.isDeactivate
                houseHoldCache.processed = "U"
                houseHoldCache.serverUpdatedStatus = 2
            }
            householdRepo.persistRecord(houseHoldCache)
            val benList = benRepo.getBenListFromHousehold(houseHoldBasicDomain.hhId)
            benList.forEach {
                it?.isDeactivate =  houseHoldBasicDomain.isDeactivate
                if (it?.processed != "N"){
                    it?.processed = "U"
                    it?.syncState = SyncState.UNSYNCED
                    it?.serverUpdatedStatus = 2
                }
                benRepo.updateRecord(it)
            }
            try {
                benRepo.deactivateHouseHold(benList, houseHoldCache.asNetworkModel(user))
            } catch (e: Exception) {
                Timber.d("error : $e")
            }
        }
    }

    // ---------------- FLW-1250 Migrant Household ----------------

    /** Why Add Member is not allowed for [hhId] (fresh from the database), or null. */
    suspend fun getAddMemberBlock(hhId: Long): HouseholdMembers.AddMemberBlock? =
        householdRepo.getAddMemberBlock(hhId)

    /** Card switch to Migrant Out; [movingOutDate] comes from the dialog. */
    fun markMigrantOut(hh: HouseHoldBasicDomain, movingOutDate: Long) =
        changeMigrationStatus(hh, MigrationStatus.OUT, movingOutDate)

    /** Card switch back to Migrant In; dated today, no dialog. */
    fun markMigrantIn(hh: HouseHoldBasicDomain) =
        changeMigrationStatus(hh, MigrationStatus.IN, System.currentTimeMillis())

    private fun changeMigrationStatus(hh: HouseHoldBasicDomain, status: String, date: Long) {
        viewModelScope.launch {
            val user = preferenceDao.getLoggedInUser() ?: return@launch
            val changed = householdRepo.changeMigrationStatus(hh.hhId, status, date, user.userName)
            if (changed) {
                _migrationMessage.value =
                    if (status == MigrationStatus.OUT) R.string.migrant_out_saved else R.string.migrant_in_saved
            }
        }
    }
}
