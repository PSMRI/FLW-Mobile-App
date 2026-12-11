package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentConfigDto
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentPurpose
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.work.WorkerUtils
import timber.log.Timber
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ConsentCaptureViewModel @Inject constructor(
    application: Application,
    private val consentRepo: ConsentRepo,
    savedStateHandle: SavedStateHandle,
    private val benRepo: BenRepo,
) : AndroidViewModel(application) {

    companion object {
        const val MIN_RECORDING_SEC = 30
        const val MAX_RECORDING_SEC = 60
        const val ARG_GUARDIAN_ONLY = "guardianOnly"
        const val ARG_GUARDIAN_BEN_ID = "guardianBenId"
        const val ARG_GUARDIAN_HH_ID = "guardianHhId"
        const val ARG_REL_TO_HEAD_ID = "relToHeadId"
        const val REL_CHILD_OF_GUARDIAN = -1

        fun guardianRelationship(relToHeadId: Int, guardianGender: Gender?): String {
            fun pick(male: String, female: String) = when (guardianGender) {
                Gender.MALE -> male
                Gender.FEMALE -> female
                else -> ""
            }
            return when (relToHeadId) {
                REL_CHILD_OF_GUARDIAN, 8, 9 -> pick("Father", "Mother")
                0, 1 -> pick("Son", "Daughter")
                2, 3 -> pick("Brother", "Sister")
                4, 5 -> pick("Husband", "Wife")
                6, 7 -> pick("Uncle", "Aunt")
                10, 11 -> pick("Grand Son", "Grand Daughter")
                12, 13 -> pick("Son in Law", "Daughter in Law")
                14, 15 -> pick("Grand Father", "Grand Mother")
                16, 17 -> pick("Father in Law", "Mother in Law")
                19, 21 -> pick("Brother in Law", "Sister in Law")
                else -> ""
            }
        }
    }

    val guardianOnly: Boolean = savedStateHandle[ARG_GUARDIAN_ONLY] ?: false
    private val guardianBenId: Long = savedStateHandle[ARG_GUARDIAN_BEN_ID] ?: 0L
    private val guardianHhId: Long = savedStateHandle[ARG_GUARDIAN_HH_ID] ?: 0L
    private val relToHeadId: Int = savedStateHandle[ARG_REL_TO_HEAD_ID] ?: REL_CHILD_OF_GUARDIAN

    data class GuardianPrefill(val name: String, val relationship: String)

    private var guardianPrefill: GuardianPrefill? = null

    /** Downloaded content for the consent screen; null while the cache is being read. */
    sealed class Content {
        object Loading : Content()
        object Unavailable : Content()
        data class Ready(
            val config: ConsentConfigCache,
            val configDto: ConsentConfigDto,
            val notices: List<ConsentNoticeCache>,
            val modes: List<String>,
        ) : Content()
    }

    /** What the health worker has entered so far. Kept here so it survives rotation. */
    data class Selection(
        val languageCode: String? = null,
        /** Version of the notice and config this capture was started on; see [noticeKey]. */
        val noticeKey: String? = null,
        val noticeRead: Boolean = false,
        val granted: Set<String> = emptySet(),
        val mode: String? = null,
        val agreed: Boolean = false,
        val representativeName: String = "",
        val representativeRelationship: String = "",
        val readAloudAnswer: Boolean? = null,
        val recording: File? = null,
        val recordingDurationSec: Int = 0,
    )

    /** State of the notice download job. WAITING: queued for a connection or a retry. */
    enum class DownloadState { IDLE, WAITING, RUNNING }

    sealed class SaveState {
        object Idle : SaveState()
        object Saving : SaveState()
        data class Saved(val consentLocalId: String) : SaveState()
        object Failed : SaveState()
    }

    val content: StateFlow<Content> = combine(
        consentRepo.observeConfig(),
        consentRepo.observeNotices()
    ) { config, notices ->
        if (config == null || notices.isEmpty()) return@combine Content.Unavailable
        val dto = runCatching { consentRepo.parseConfig(config) }.getOrNull()
            ?: return@combine Content.Unavailable
        val modes = if (guardianOnly) listOf(ConsentMode.WITNESSED) else consentRepo.modesFor(dto)
        if (dto.enabled == false || modes.isEmpty()) Content.Unavailable
        else Content.Ready(config, dto, notices, modes)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Content.Loading)

    val downloadState: LiveData<DownloadState> = WorkManager.getInstance(application)
        .getWorkInfosForUniqueWorkLiveData(WorkerUtils.consentNoticePullUniqueName)
        .map { infos ->
            when {
                infos.any { it.state == WorkInfo.State.RUNNING } -> DownloadState.RUNNING
                infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED } ->
                    DownloadState.WAITING
                else -> DownloadState.IDLE
            }
        }

    private val _selection = MutableStateFlow(Selection())
    val selection: StateFlow<Selection> = _selection.asStateFlow()

    private val _saveState = MutableStateFlow<SaveState>(SaveState.Idle)
    val saveState: StateFlow<SaveState> = _saveState.asStateFlow()

    /** Set when a sync replaced the notice being captured; the capture was restarted. */
    private val _noticeUpdated = MutableStateFlow(false)
    val noticeUpdated: StateFlow<Boolean> = _noticeUpdated.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) { consentRepo.clearStaleRecordings() }
        viewModelScope.launch { loadGuardianPrefill() }
        // A sync can replace the cached notice or config while this screen is open. What was read,
        // granted and recorded belongs to the old version, so the capture starts again.
        viewModelScope.launch {
            content.collect {
                val s = _selection.value
                val code = s.languageCode ?: return@collect
                val key = keyFor(code) ?: return@collect
                if (key != s.noticeKey) {
                    selectLanguage(code)
                    _noticeUpdated.value = true
                }
            }
        }
    }

    private suspend fun loadGuardianPrefill() {
        val guardian = runCatching {
            when {
                guardianBenId != 0L -> benRepo.getBenFromId(guardianBenId)
                guardianHhId != 0L && relToHeadId != 18 ->
                    benRepo.getHousehold(guardianHhId)?.benId
                        ?.takeIf { it != 0L }
                        ?.let { benRepo.getBenFromId(it) }
                else -> null
            }
        }.onFailure { Timber.e(it, "Loading guardian details failed") }.getOrNull() ?: return
        val name = listOfNotNull(guardian.firstName, guardian.lastName)
            .joinToString(" ").trim()
        guardianPrefill = GuardianPrefill(name, guardianRelationship(relToHeadId, guardian.gender))
        _selection.update { withGuardianPrefill(it) }
    }

    private fun withGuardianPrefill(s: Selection): Selection {
        val prefill = guardianPrefill ?: return s
        if (!isRepresentativeMode(s.mode)) return s
        return s.copy(
            representativeName = s.representativeName.ifBlank { prefill.name },
            representativeRelationship = s.representativeRelationship.ifBlank { prefill.relationship }
        )
    }

    fun onNoticeUpdatedShown() {
        _noticeUpdated.value = false
    }

    /** Starts the download now, replacing a queued attempt that is waiting out its retry delay. */
    fun retryDownload() = WorkerUtils.triggerConsentNoticePullWorker(getApplication(), replaceQueued = true)

    /* ---------- Derived content ---------- */

    fun currentNotice(): ConsentNoticeCache? {
        val ready = content.value as? Content.Ready ?: return null
        return ready.notices.firstOrNull { it.languageCode == _selection.value.languageCode }
    }

    private fun noticeKey(notice: ConsentNoticeCache, config: ConsentConfigCache) =
        listOf(notice.languageCode, notice.noticeVersionId, notice.textHash, config.projectId, config.version)
            .joinToString("|")

    private fun keyFor(languageCode: String): String? {
        val ready = content.value as? Content.Ready ?: return null
        val notice = ready.notices.firstOrNull { it.languageCode == languageCode } ?: return null
        return noticeKey(notice, ready.config)
    }

    /** Version key of the notice now cached for the chosen language. */
    fun currentNoticeKey(): String? = _selection.value.languageCode?.let { keyFor(it) }

    fun currentPurposes(): List<ConsentPurpose> {
        val ready = content.value as? Content.Ready ?: return emptyList()
        val notice = currentNotice() ?: return emptyList()
        return consentRepo.purposesFor(notice, ready.configDto)
    }

    fun defaultMode(): String? {
        val ready = content.value as? Content.Ready ?: return null
        return ready.configDto.defaultMode?.takeIf { it in ready.modes } ?: ready.modes.firstOrNull()
    }

    fun isRepresentativeMode(mode: String? = _selection.value.mode) = mode == ConsentMode.WITNESSED

    fun needsRecording(mode: String? = _selection.value.mode) = mode in ConsentMode.NEEDS_VOICE_CLIP

    /** The declaration to show for the chosen mode: the published text, else the app default. */
    fun declarationText(): String {
        val notice = currentNotice()
        val app = getApplication<Application>()
        return if (isRepresentativeMode()) {
            notice?.representativeDeclaration?.takeIf { it.isNotBlank() }
                ?: app.getString(R.string.dpdp_default_representative_declaration)
        } else {
            notice?.declaration?.takeIf { it.isNotBlank() }
                ?: app.getString(R.string.dpdp_default_patient_declaration)
        }
    }

    /* ---------- Selection changes ---------- */

    fun selectLanguage(code: String?) {
        discardRecording()
        _selection.update {
            // A different language means a different notice: it has to be read again.
            withGuardianPrefill(
                Selection(
                    languageCode = code,
                    noticeKey = code?.let { keyFor(it) },
                    mode = if (code == null) null else defaultMode()
                )
            )
        }
    }

    /** [forNoticeKey]: the notice version that was read; ignored if the notice changed since. */
    fun markNoticeRead(forNoticeKey: String? = _selection.value.noticeKey) = _selection.update {
        if (forNoticeKey != it.noticeKey) it else it.copy(noticeRead = true)
    }

    fun setPurposeGranted(code: String, granted: Boolean) = _selection.update {
        it.copy(granted = if (granted) it.granted + code else it.granted - code)
    }

    fun selectMode(mode: String) {
        if (mode == _selection.value.mode) return
        discardRecording()
        _selection.update {
            withGuardianPrefill(
                it.copy(
                    mode = mode, agreed = false, readAloudAnswer = null,
                    representativeName = "", representativeRelationship = ""
                )
            )
        }
    }

    fun setAgreed(agreed: Boolean) = _selection.update { it.copy(agreed = agreed) }

    fun setRepresentativeName(name: String) = _selection.update { it.copy(representativeName = name) }

    fun setRepresentativeRelationship(relationship: String) =
        _selection.update { it.copy(representativeRelationship = relationship) }

    fun setReadAloudAnswer(answer: Boolean?) = _selection.update { it.copy(readAloudAnswer = answer) }

    fun newRecordingFile(): File = consentRepo.newRecordingFile()

    fun setRecording(file: File, durationSec: Int) {
        discardRecording()
        _selection.update { it.copy(recording = file, recordingDurationSec = durationSec) }
    }

    fun discardRecording() {
        _selection.value.recording?.delete()
        _selection.update { it.copy(recording = null, recordingDurationSec = 0) }
    }

    /* ---------- Validation and save ---------- */

    /** The first thing still missing before Accept can be pressed, or null when complete. */
    fun missingRequirement(): Int? {
        val s = _selection.value
        val purposes = currentPurposes()
        return when {
            s.languageCode == null || currentNotice() == null -> R.string.dpdp_hint_choose_language
            !s.noticeRead -> R.string.dpdp_hint_read_notice
            purposes.any { it.isMandatory && it.purposeCode !in s.granted } -> R.string.dpdp_hint_mandatory
            s.mode == null -> R.string.dpdp_hint_mode
            isRepresentativeMode() && (s.representativeName.isBlank() || s.representativeRelationship.isBlank()) ->
                R.string.dpdp_hint_representative
            s.mode == ConsentMode.READ_ALOUD && s.recording == null -> R.string.dpdp_hint_recording
            s.mode == ConsentMode.READ_ALOUD && s.readAloudAnswer == null -> R.string.dpdp_hint_answer
            s.mode == ConsentMode.READ_ALOUD && s.readAloudAnswer == false -> R.string.dpdp_hint_answer_no
            s.mode != ConsentMode.READ_ALOUD && !s.agreed -> R.string.dpdp_hint_agree
            needsRecording() && s.recording == null -> R.string.dpdp_hint_recording
            else -> null
        }
    }

    fun accept() {
        if (missingRequirement() != null || _saveState.value == SaveState.Saving) return
        val ready = content.value as? Content.Ready ?: return
        val notice = currentNotice() ?: return
        val s = _selection.value
        if (s.noticeKey == null || currentNoticeKey() != s.noticeKey) return
        val mode = s.mode ?: return
        val purposes = currentPurposes()
        _saveState.value = SaveState.Saving
        viewModelScope.launch {
            try {
                val id = consentRepo.saveConsent(
                    ConsentRepo.Capture(
                        notice = notice,
                        config = ready.config,
                        mode = mode,
                        purposes = purposes,
                        grantedPurposeCodes = s.granted.intersect(purposes.map { it.purposeCode }.toSet()),
                        declarationText = declarationText(),
                        isRepresentative = isRepresentativeMode(mode),
                        workerConfirmed = true,
                        representativeName = s.representativeName.trim().takeIf { isRepresentativeMode(mode) },
                        representativeRelationship = s.representativeRelationship.trim()
                            .takeIf { isRepresentativeMode(mode) },
                        recording = s.recording.takeIf { needsRecording(mode) },
                        recordingDurationSec = s.recordingDurationSec.takeIf { needsRecording(mode) },
                    )
                )
                // The file now belongs to the saved evidence; don't delete it on clear.
                _selection.update { it.copy(recording = null) }
                _saveState.value = SaveState.Saved(id)
            } catch (e: Exception) {
                Timber.e(e, "Saving consent failed")
                _saveState.value = SaveState.Failed
            }
        }
    }

    fun onSaveFailedShown() {
        if (_saveState.value == SaveState.Failed) _saveState.value = SaveState.Idle
    }

    override fun onCleared() {
        // Declined or abandoned: an unsaved recording is not kept.
        _selection.value.recording?.delete()
        super.onCleared()
    }
}
