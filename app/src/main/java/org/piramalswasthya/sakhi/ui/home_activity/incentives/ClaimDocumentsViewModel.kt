package org.piramalswasthya.sakhi.ui.home_activity.incentives

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.ClaimDocument
import org.piramalswasthya.sakhi.model.IncentiveRecordCache
import org.piramalswasthya.sakhi.repositories.IncentiveClaimRepo
import timber.log.Timber
import java.util.Calendar
import javax.inject.Inject

/** Proof documents of the claims an ASHA has opened (FLW-1311). They are only available online. */
@HiltViewModel
class ClaimDocumentsViewModel @Inject constructor(
    private val claimRepo: IncentiveClaimRepo,
    private val pref: PreferenceDao
) : ViewModel() {

    sealed class State {
        object Loading : State()
        object Failed : State()

        /** Documents by claim id. A claim the server did not report on is absent, not empty. */
        data class Loaded(val documents: Map<Long, List<ClaimDocument>>) : State()
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state

    private var loadJob: Job? = null

    /** The API answers for one month and approval status at a time, so ask once for each. */
    private data class Query(
        val ashaId: Int, val activityId: Long, val month: Int, val year: Int, val status: Int
    )

    fun load(records: List<IncentiveRecordCache>) {
        val previousLoad = loadJob
        loadJob = viewModelScope.launch {
            _state.value = State.Loading
            previousLoad?.cancelAndJoin()
            _state.value = try {
                val stateId = pref.getLoggedInUser()?.state?.id ?: 0
                val documents = mutableMapOf<Long, List<ClaimDocument>>()
                records.map { it.toQuery() }.distinct().forEach { query ->
                    val reply = claimRepo.getClaimDocuments(
                        mapOf(
                            "userId" to query.ashaId,
                            "month" to query.month,
                            "year" to query.year,
                            "villageID" to stateId,
                            "activityId" to query.activityId,
                            "approvalStatus" to query.status
                        )
                    )
                    // 5000 means "no record found"
                    check(reply.statusCode == 200 || reply.statusCode == 5000) {
                        "Claim documents: ${reply.statusCode} ${reply.errorMessage}"
                    }
                    reply.data.forEach { claim ->
                        claim.documents?.let { documents[claim.id] = it }
                    }
                }
                State.Loaded(documents)
            } catch (e: CancellationException) {
                // The screen may have closed while a reply was still being written to the cache.
                claimRepo.clearDocuments()
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Claim documents could not be loaded")
                State.Failed
            }
        }
    }

    private fun IncentiveRecordCache.toQuery(): Query {
        // Same date the incentive list filters its months by.
        val created = Calendar.getInstance().apply { timeInMillis = createdDate }
        return Query(
            ashaId = ashaId,
            activityId = activityId,
            month = created.get(Calendar.MONTH) + 1,
            year = created.get(Calendar.YEAR),
            status = approvalStatus
        )
    }

    override fun onCleared() {
        claimRepo.clearDocuments()
        super.onCleared()
    }
}
