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
import org.piramalswasthya.sakhi.repositories.ConsentStatusMerge
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class ConsentPreferencesViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    var consentRepo: ConsentRepo,
) : ViewModel() {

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
        /** When the decision expires: the server's validUntil for downloaded status, else worked out locally. */
        val validUntil: Long? = null,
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
        consentRepo.observeServerPurposeStatus(beneficiaryId),
        consentRepo.observeServerEvents(beneficiaryId),
    ) { events, notices, serverStatus, serverEvents ->
        val purposeDetails = notices.flatMap { notice ->
            runCatching {
                gson.fromJson<List<ConsentNoticePurposeDto>>(
                    notice.purposesJson,
                    object : TypeToken<List<ConsentNoticePurposeDto>>() {}.type
                ).orEmpty()
            }.getOrDefault(emptyList())
        }.filter { !it.purposeCode.isNullOrBlank() }
            .associateBy { it.purposeCode!! }

        // Consents downloaded by getAll: after a reinstall, or when the consent was taken
        // elsewhere, these are all the phone has. Events this phone sent come back too.
        val sentIds = events.mapNotNull { it.record.serverConsentId }.toSet()
        val downloaded = serverEvents.filter { it.consentId !in sentIds }.map { event ->
            event to ConsentStatusMerge.eventPurposes(event.purposesJson)
        }
        val serverNames = serverStatus.associate { it.purposeCode to it.name }

        val current = ConsentStatusMerge.latest(events, serverStatus, serverEvents).values.map { value ->
            val detail = purposeDetails[value.purposeCode]
            PurposeState(
                code = value.purposeCode,
                name = detail?.name?.takeIf { it.isNotBlank() }
                    ?: value.serverName?.takeIf { it.isNotBlank() } ?: value.purposeCode,
                decision = value.decision,
                mandatory = detail?.isMandatory == true || value.isMandatory,
                withdrawable = detail?.isWithdrawable == true || value.isWithdrawable,
                validityDays = detail?.validityDays,
                updatedAt = value.capturedAt,
                pendingSync = value.pendingSync,
                // The server's expiry is authoritative (null means none); a local decision's is
                // counted from when it was captured.
                validUntil = if (value.fromServer) {
                    ConsentStatusMerge.parseIsoUtc(value.serverValidUntil).takeIf { it > 0L }
                } else {
                    detail?.validityDays?.takeIf { it > 0 }
                        ?.let { value.capturedAt + TimeUnit.DAYS.toMillis(it.toLong()) }
                },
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
        } + downloaded.flatMap { (event, purposes) ->
            purposes.filter { !it.purposeCode.isNullOrBlank() && !it.status.isNullOrBlank() }.map { purpose ->
                val code = purpose.purposeCode!!
                HistoryState(
                    purposeName = purposeDetails[code]?.name?.takeIf { it.isNotBlank() }
                        ?: serverNames[code]?.takeIf { it.isNotBlank() } ?: code,
                    decision = purpose.status!!,
                    capturedAt = ConsentStatusMerge.parseIsoUtc(event.capturedAt),
                    mode = event.mode.orEmpty(),
                    languageCode = event.languageCode.orEmpty(),
                    capturedBy = event.capturedBy ?: 0,
                    pendingSync = false,
                )
            }
        }
        val sortedHistory = history.sortedByDescending { it.capturedAt }

        Content(current, sortedHistory, events.isNotEmpty() || serverStatus.isNotEmpty() || serverEvents.isNotEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Content(emptyList(), emptyList(), false))

    fun formatValidity(capturedAt: Long, validityDays: Int?): String? {
        if (validityDays == null || validityDays <= 0) return null
        return formatDate(capturedAt + TimeUnit.DAYS.toMillis(validityDays.toLong()))
    }

    fun formatDate(millis: Long): String =
        java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault()).format(java.util.Date(millis))

    suspend fun applyLocalChange(action: String, purposeCode: String?): Int? = when (action) {
        "TURN_OFF" -> purposeCode?.let { consentRepo.turnOffPurposeLocally(beneficiaryId, it) } ?: 0
        "WITHDRAW" -> purposeCode?.let { consentRepo.withdrawPurposeLocally(beneficiaryId, it) } ?: 0
        "WITHDRAW_ALL" -> consentRepo.withdrawAllLocally(beneficiaryId)
        else -> null // TURN_ON requires the patient OTP API.
    }
}
