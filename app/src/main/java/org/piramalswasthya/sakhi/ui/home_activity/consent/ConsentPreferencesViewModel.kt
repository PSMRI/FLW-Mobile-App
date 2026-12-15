package org.piramalswasthya.sakhi.ui.home_activity.consent

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.piramalswasthya.sakhi.model.ConsentNoticePurposeDto
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class ConsentPreferencesViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    var consentRepo: ConsentRepo,
) : ViewModel() {

    private data class LatestDecision(
        val decision: String,
        val capturedAt: Long,
        val mandatory: Boolean,
        val pendingSync: Boolean,
    )

    val beneficiaryId: Long = checkNotNull(savedStateHandle["beneficiaryId"])
    val beneficiaryName: String = savedStateHandle["beneficiaryName"] ?: ""

    data class PurposeState(
        val code: String,
        val name: String,
        val decision: String,
        val mandatory: Boolean,
        val withdrawable: Boolean,
        val validityDays: Int?,
        val updatedAt: Long,
        val pendingSync: Boolean,
    )

    data class HistoryState(
        val purposeName: String,
        val decision: String,
        val capturedAt: Long,
        val mode: String,
        val languageCode: String,
        val capturedBy: Int,
        val pendingSync: Boolean,
    )

    data class Content(
        val current: List<PurposeState>,
        val history: List<HistoryState>,
        val hasConsent: Boolean,
    )

    private val gson = Gson()
    val content = combine(
        consentRepo.observeConsentHistory(beneficiaryId),
        consentRepo.observeNotices(),
        consentRepo.observeServerPurposeStatus(beneficiaryId)
    ) { events, notices, serverStatus ->
        val purposeDetails = notices.flatMap { notice ->
            runCatching {
                gson.fromJson<List<ConsentNoticePurposeDto>>(
                    notice.purposesJson,
                    object : TypeToken<List<ConsentNoticePurposeDto>>() {}.type
                ).orEmpty()
            }.getOrDefault(emptyList())
        }.filter { !it.purposeCode.isNullOrBlank() }
            .associateBy { it.purposeCode!! }

        if (events.isEmpty() && serverStatus.isNotEmpty()) {
            val serverCurrent = serverStatus.map { status ->
                PurposeState(
                    code = status.purposeCode,
                    name = status.name?.takeIf { it.isNotBlank() }
                        ?: purposeDetails[status.purposeCode]?.name?.takeIf { it.isNotBlank() }
                        ?: status.purposeCode,
                    decision = status.status,
                    mandatory = status.isMandatory,
                    withdrawable = false,
                    validityDays = null,
                    updatedAt = 0L,
                    pendingSync = false,
                )
            }.sortedWith(compareByDescending<PurposeState> { it.mandatory }.thenBy { it.name })
            return@combine Content(serverCurrent, emptyList(), true)
        }

        val latestDecisions = linkedMapOf<String, LatestDecision>()
        events.sortedByDescending { it.record.capturedAt }.forEach { event ->
            event.decisions.forEach { decision ->
                latestDecisions.putIfAbsent(
                    decision.purposeCode,
                    LatestDecision(
                        decision = decision.decision,
                        capturedAt = event.record.capturedAt,
                        mandatory = decision.isMandatory,
                        pendingSync = event.record.syncState == org.piramalswasthya.sakhi.database.room.SyncState.UNSYNCED,
                    )
                )
            }
        }

        val current = latestDecisions.map { (code, value) ->
            val detail = purposeDetails[code]
            PurposeState(
                code = code,
                name = detail?.name?.takeIf { it.isNotBlank() } ?: code,
                decision = value.decision,
                mandatory = detail?.isMandatory == true || value.mandatory,
                withdrawable = detail?.isWithdrawable == true,
                validityDays = detail?.validityDays,
                updatedAt = value.capturedAt,
                pendingSync = value.pendingSync,
            )
        }.sortedWith(compareByDescending<PurposeState> { it.mandatory }.thenBy { it.name })

        val history = events.flatMap { event ->
            event.decisions.map { decision ->
                HistoryState(
                    purposeName = purposeDetails[decision.purposeCode]?.name
                        ?.takeIf { it.isNotBlank() } ?: decision.purposeCode,
                    decision = decision.decision,
                    capturedAt = event.record.capturedAt,
                    mode = event.record.mode,
                    languageCode = event.record.languageCode,
                    capturedBy = event.record.capturedBy,
                    pendingSync = event.record.syncState == org.piramalswasthya.sakhi.database.room.SyncState.UNSYNCED,
                )
            }
        }.sortedByDescending { it.capturedAt }

        Content(current, history, events.isNotEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Content(emptyList(), emptyList(), false))

    fun formatValidity(capturedAt: Long, validityDays: Int?): String? {
        if (validityDays == null || validityDays <= 0) return null
        val date = capturedAt + TimeUnit.DAYS.toMillis(validityDays.toLong())
        return java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault()).format(java.util.Date(date))
    }

    suspend fun applyLocalChange(action: String, purposeCode: String?): Int? = when (action) {
        "TURN_OFF" -> purposeCode?.let { consentRepo.turnOffPurposeLocally(beneficiaryId, it) } ?: 0
        "WITHDRAW" -> purposeCode?.let { consentRepo.withdrawPurposeLocally(beneficiaryId, it) } ?: 0
        "WITHDRAW_ALL" -> consentRepo.withdrawAllLocally(beneficiaryId)
        else -> null // TURN_ON requires the patient OTP API.
    }
}
