package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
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
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.work.WorkerUtils
import timber.log.Timber
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ConsentCaptureViewModel @Inject constructor(
    application: Application,
    private val consentRepo: ConsentRepo,
) : AndroidViewModel(application) {

    companion object {
        const val MIN_RECORDING_SEC = 30
        const val MAX_RECORDING_SEC = 60
    }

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
        val modes = consentRepo.modesFor(dto)
        if (dto.enabled == false || modes.isEmpty()) Content.Unavailable
        else Content.Ready(config, dto, notices, modes)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Content.Loading)

    /** True while the notice download job is queued or running. */
    val isDownloading: LiveData<Boolean> = WorkManager.getInstance(application)
        .getWorkInfosForUniqueWorkLiveData(WorkerUtils.consentNoticePullUniqueName)
        .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } }

    private val _selection = MutableStateFlow(Selection())
    val selection: StateFlow<Selection> = _selection.asStateFlow()

    private val _saveState = MutableStateFlow<SaveState>(SaveState.Idle)
    val saveState: StateFlow<SaveState> = _saveState.asStateFlow()

    fun retryDownload() = WorkerUtils.triggerConsentNoticePullWorker(getApplication())

    /* ---------- Derived content ---------- */

    fun currentNotice(): ConsentNoticeCache? {
        val ready = content.value as? Content.Ready ?: return null
        return ready.notices.firstOrNull { it.languageCode == _selection.value.languageCode }
    }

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
            Selection(languageCode = code, mode = if (code == null) null else defaultMode())
        }
    }

    fun markNoticeRead() = _selection.update { it.copy(noticeRead = true) }

    fun setPurposeGranted(code: String, granted: Boolean) = _selection.update {
        it.copy(granted = if (granted) it.granted + code else it.granted - code)
    }

    fun selectMode(mode: String) {
        if (mode == _selection.value.mode) return
        discardRecording()
        _selection.update {
            it.copy(
                mode = mode, agreed = false, readAloudAnswer = null,
                representativeName = "", representativeRelationship = ""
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
