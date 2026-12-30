package org.piramalswasthya.sakhi.ui.asha_supervisor.supervisor.incentiveVerification.viewModel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.annotations.SerializedName
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.ClaimDocument
import org.piramalswasthya.sakhi.network.AmritApiService
import org.piramalswasthya.sakhi.repositories.IncentiveClaimRepo
import org.piramalswasthya.sakhi.utils.isUtpreronaBuild
import javax.inject.Inject

@HiltViewModel
class BeneficiaryDetailViewModel @Inject constructor(
    private val apiService: AmritApiService,
    private val preferenceDao: PreferenceDao,
    private val claimRepo: IncentiveClaimRepo
) : ViewModel() {

    private val _uiState = MutableLiveData<BeneficiaryUiState>()
    val uiState: LiveData<BeneficiaryUiState> = _uiState

    private val _actionState = MutableLiveData<ActionState>()
    val actionState: LiveData<ActionState> = _actionState

    private var filterMonth: Int = 0
    private var filterYear: Int = 0

    fun fetchBeneficiaries(userId: Int, month: Int, year: Int, activityId: Int,filterApprovalStatus: Int) {
        filterMonth = month
        filterYear = year
        viewModelScope.launch {
            _uiState.value = BeneficiaryUiState.Loading
            try {
                val user = preferenceDao.getLoggedInUser()
                if (user == null) {
                    _uiState.value = BeneficiaryUiState.Error("User not logged in")
                    return@launch
                }

                val reply = claimRepo.getClaims(
                    mapOf(
                        "userId"     to userId,
                        "month"      to month,
                        "year"       to year,
                        "villageID"  to user.state.id,
                        "activityId" to activityId,
                        "approvalStatus" to filterApprovalStatus
                    ),
                    withDocuments = isUtpreronaBuild()
                )

                _uiState.value = when (reply.statusCode) {
                    200 -> BeneficiaryUiState.Success(reply.data.sortedByDescending { it.id })
                    5000 -> BeneficiaryUiState.Success(emptyList())
                    else -> BeneficiaryUiState.Error(reply.errorMessage ?: "Unknown error")
                }
            } catch (e: CancellationException) {
                // The screen may have closed while a reply was still being written to the cache.
                claimRepo.clearDocuments()
                throw e
            } catch (e: Exception) {
                _uiState.value = BeneficiaryUiState.Error(e.message ?: "Unknown error")
            }
        }
    }

    override fun onCleared() {
        claimRepo.clearDocuments()
        super.onCleared()
    }

    fun verifyBeneficiaries(ashaId: Int, incentiveIds: List<Long>) {
        viewModelScope.launch {
            _actionState.value = ActionState.Loading
            try {
                val response = apiService.updateApprovalStatus(
                    mapOf(
                        "ashaId" to ashaId,
                        "month" to filterMonth,
                        "year" to filterYear,
                        "approvalStatus" to 101,
                        "incentiveIds" to incentiveIds.joinToString(","),
                        "reason" to "",
                        "otherReason" to ""
                    )
                )
                if (response.isSuccessful) {
                    val json = response.body()?.string()
                    val jsonObj = JSONObject(json ?: "{}")
                    if (jsonObj.optInt("statusCode", 0) == 200) {
                        val updated = jsonObj.optInt("updatedRecords", 0)
                        _actionState.value = ActionState.Success("Successfully verified $updated records")
                    } else {
                        _actionState.value = ActionState.Error("Verification failed")
                    }
                } else {
                    _actionState.value = ActionState.Error("Server error: ${response.code()}")
                }
            } catch (e: Exception) {
                _actionState.value = ActionState.Error(e.message ?: "Unknown error")
            }
        }
    }

    fun rejectBeneficiaries(ashaId: Int, incentiveIds: List<Long>, reason: String, otherReason: String) {
        viewModelScope.launch {
            _actionState.value = ActionState.Loading
            try {
                val response = apiService.updateApprovalStatus(
                    mapOf(
                        "ashaId" to ashaId,
                        "month" to filterMonth,
                        "year" to filterYear,
                        "approvalStatus" to 103,
                        "incentiveIds" to incentiveIds.joinToString(","),
                        "reason" to reason,
                        "otherReason" to otherReason
                    )
                )
                if (response.isSuccessful) {
                    val json = response.body()?.string()
                    val jsonObj = JSONObject(json ?: "{}")
                    if (jsonObj.optInt("statusCode", 0) == 200) {
                        val updated = jsonObj.optInt("updatedRecords", 0)
                        _actionState.value = ActionState.Success("Successfully rejected $updated records")
                    } else {
                        _actionState.value = ActionState.Error("Rejection failed")
                    }
                } else {
                    _actionState.value = ActionState.Error("Server error: ${response.code()}")
                }
            } catch (e: Exception) {
                _actionState.value = ActionState.Error(e.message ?: "Unknown error")
            }
        }
    }
}

data class BeneficiaryRecordUI(
    @SerializedName("id") val id: Long,
    @SerializedName("activityId") val activityId: Long,
    @SerializedName("ashaId") val ashaId: Int,
    @SerializedName("benId") val benId: Long,
    @SerializedName("amount") val amount: Long,
    @SerializedName("name") val name: String?,
    @SerializedName("startDate") val startDate: String?,
    @SerializedName("activityDec") val activityDec: String?,
    @SerializedName("groupName") val groupName: String?,
    @SerializedName("approvalStatus") val approvalStatus: Int?,
    @SerializedName("rchId") val rchId: String?,
    @SerializedName("abhaNumber") val abhaNumber: String?,
    @SerializedName("isClaimed") val isClaimed: Boolean?,
    @SerializedName("verifiedByUserName") val verifiedByUserName: String?,
    /** Server-side flag on AllIncentiveByActivityId; null when the field is absent. */
    @SerializedName("isApproved") val isApproved: Boolean? = null,
    @SerializedName("isEligible") val isEligible: Boolean? = null,
    /** Proof documents of the claim (FLW-1311); null when the server does not send them. */
    @SerializedName("documents") val documents: List<ClaimDocument>? = null,
    /** Attendance of a meeting claim (FLW-1296); null for other claims and older servers. */
    @SerializedName("participants") val participants: Int? = null
)

sealed class BeneficiaryUiState {
    object Loading : BeneficiaryUiState()
    data class Success(val records: List<BeneficiaryRecordUI>) : BeneficiaryUiState()
    data class Error(val message: String) : BeneficiaryUiState()
}