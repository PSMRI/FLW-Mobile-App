package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.databinding.FragmentConsentCaptureBinding
import org.piramalswasthya.sakhi.model.ConsentGrievanceDto
import org.piramalswasthya.sakhi.model.ConsentGuardianType
import org.piramalswasthya.sakhi.model.ConsentGuardianVerification
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.ui.home_activity.consent.ConsentCaptureViewModel.Companion.MIN_RECORDING_SEC
import org.piramalswasthya.sakhi.ui.home_activity.consent.ConsentCaptureViewModel.Content
import org.piramalswasthya.sakhi.ui.home_activity.consent.ConsentCaptureViewModel.SaveState
import java.util.Locale

/**
 * DPDP consent screen shown before a household member is registered (FLW-1263).
 *
 * On Accept the consent is saved locally and its id is handed back to the previous screen under
 * [RESULT_CONSENT_ID]. Decline, back and close return without a result: nothing is saved and the
 * registration does not open.
 */
@AndroidEntryPoint
class ConsentCaptureFragment : Fragment() {

    companion object {
        const val RESULT_CONSENT_ID = "dpdp_consent_local_id"
    }

    private var _binding: FragmentConsentCaptureBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ConsentCaptureViewModel by viewModels()

    private var speaker: ConsentSpeaker? = null
    private var recorder: ConsentVoiceRecorder? = null
    private val ticker = Handler(Looper.getMainLooper())

    /** Notice version (see ConsentCaptureViewModel.currentNoticeKey) built into the views. */
    private var renderedNoticeKey: String? = null
    private var renderedLanguageList: List<String> = emptyList()
    private var renderedMode: String? = null
    private var bindingViews = false

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startRecording()
            else Toast.makeText(requireContext(), R.string.dpdp_mic_permission_needed, Toast.LENGTH_LONG).show()
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentConsentCaptureBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        speaker = ConsentSpeaker(requireContext()) { if (_binding != null) renderTtsAvailability() }
        recorder = ConsentVoiceRecorder(requireContext()) {
            if (_binding != null) stopRecording()
        }

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = closeWithoutConsent()
            })

        markRequiredFields()
        binding.btnRetry.setOnClickListener { viewModel.retryDownload() }
        binding.btnChangeLanguage.setOnClickListener {
            speaker?.stop()
            recorder?.release()
            viewModel.selectLanguage(null)
        }
        binding.btnPlayNotice.setOnClickListener { toggleNoticeReading() }
        binding.btnPlayDeclaration.setOnClickListener { readDeclaration() }
        binding.svNotice.setOnScrollChangeListener { _: View, _: Int, _: Int, _: Int, _: Int ->
            checkNoticeScrolledToEnd()
        }
        binding.cbAgree.setOnCheckedChangeListener { _, checked ->
            if (!bindingViews) viewModel.setAgreed(checked)
        }
        binding.etRepresentativeName.doAfterTextChanged {
            if (!bindingViews) viewModel.setRepresentativeName(it?.toString().orEmpty())
        }
        binding.etRepresentativeRelationship.doAfterTextChanged {
            if (!bindingViews) viewModel.setRepresentativeRelationship(it?.toString().orEmpty())
        }
        binding.etGuardianPhone.doAfterTextChanged {
            if (!bindingViews) viewModel.setGuardianPhone(it?.toString().orEmpty())
        }
        binding.etWitnessName.doAfterTextChanged {
            if (!bindingViews) viewModel.setWitnessName(it?.toString().orEmpty())
        }
        binding.etWitnessRelationship.doAfterTextChanged {
            if (!bindingViews) viewModel.setWitnessRelationship(it?.toString().orEmpty())
        }
        binding.tgParty.addOnButtonCheckedListener { group, _, _ ->
            if (bindingViews) return@addOnButtonCheckedListener
            when (group.checkedButtonId) {
                R.id.btn_party_self -> viewModel.setGuardian(false)
                R.id.btn_party_guardian -> viewModel.setGuardian(true)
            }
        }
        binding.tgGuardianType.addOnButtonCheckedListener { group, _, _ ->
            if (bindingViews) return@addOnButtonCheckedListener
            viewModel.setGuardianType(
                when (group.checkedButtonId) {
                    R.id.btn_guardian_parent -> ConsentGuardianType.PARENT
                    R.id.btn_guardian_disability -> ConsentGuardianType.DISABILITY_GUARDIAN
                    else -> null
                }
            )
        }
        binding.tgVerification.addOnButtonCheckedListener { group, _, _ ->
            if (bindingViews) return@addOnButtonCheckedListener
            viewModel.setGuardianVerification(
                when (group.checkedButtonId) {
                    R.id.btn_verification_id -> ConsentGuardianVerification.ID_SIGHTED
                    R.id.btn_verification_none -> ConsentGuardianVerification.UNVERIFIED
                    else -> null
                }
            )
        }
        binding.cbNotifySms.setOnCheckedChangeListener { _, checked ->
            if (!bindingViews) viewModel.setNotifyBySms(checked)
        }
        binding.tgAnswer.addOnButtonCheckedListener { group, _, _ ->
            if (bindingViews) return@addOnButtonCheckedListener
            viewModel.setReadAloudAnswer(
                when (group.checkedButtonId) {
                    R.id.btn_answer_yes -> true
                    R.id.btn_answer_no -> false
                    else -> null
                }
            )
        }
        binding.btnRecord.setOnClickListener {
            if (recorder?.isRecording == true) stopRecording() else requestRecording()
        }
        binding.btnRetake.setOnClickListener {
            recorder?.stopPlayback()
            viewModel.discardRecording()
            requestRecording()
        }
        binding.btnPlayRecording.setOnClickListener { togglePlayback() }
        binding.btnDecline.setOnClickListener { confirmDecline() }
        binding.btnAccept.setOnClickListener { viewModel.accept() }

        viewModel.downloadState.observe(viewLifecycleOwner) { state ->
            val running = state == ConsentCaptureViewModel.DownloadState.RUNNING
            binding.pbDownloading.isVisible = running
            binding.tvDownloading.isVisible = state != ConsentCaptureViewModel.DownloadState.IDLE
            binding.tvDownloading.setText(
                if (running) R.string.dpdp_downloading else R.string.dpdp_waiting_for_network
            )
            // Retry stays usable while a download only waits, so it can be started again now.
            binding.btnRetry.isEnabled = !running
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.content.collect { render() } }
                launch { viewModel.selection.collect { render() } }
                launch { viewModel.saveState.collect { onSaveState(it) } }
                launch { viewModel.noticeUpdated.collect { if (it) onNoticeUpdated() } }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (activity as? HomeActivity)?.updateActionBar(
            R.drawable.ic__ben,
            getString(if (viewModel.guardianOnly) R.string.dpdp_child_title else R.string.dpdp_title)
        )
    }

    override fun onStop() {
        // Leaving the screen: stop reading and recording (an unfinished recording is dropped).
        speaker?.stop()
        if (recorder?.isRecording == true) {
            recorder?.release()
            ticker.removeCallbacksAndMessages(null)
        }
        recorder?.stopPlayback()
        super.onStop()
        if (_binding != null) render()
    }

    override fun onDestroyView() {
        ticker.removeCallbacksAndMessages(null)
        speaker?.shutdown()
        speaker = null
        recorder?.release()
        recorder = null
        renderedNoticeKey = null
        renderedLanguageList = emptyList()
        renderedMode = null
        _binding = null
        super.onDestroyView()
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Rendering                                                                                   */
    /* ------------------------------------------------------------------------------------------ */

    private fun render() {
        val b = _binding ?: return
        val content = viewModel.content.value
        val s = viewModel.selection.value

        val ready = content as? Content.Ready
        b.layoutUnavailable.isVisible = content is Content.Unavailable
        b.layoutLanguage.isVisible = ready != null && s.languageCode == null
        b.layoutMain.isVisible = ready != null && s.languageCode != null

        if (ready == null) {
            renderBottomBar(null)
            return
        }

        // A language whose notice is no longer cached cannot be used.
        if (s.languageCode != null && viewModel.currentNotice() == null) {
            viewModel.selectLanguage(null)
            return
        }

        renderLanguageChoices(ready.notices)

        val notice = viewModel.currentNotice()
        if (notice == null) {
            renderedNoticeKey = null
            renderBottomBar(R.string.dpdp_hint_choose_language)
            return
        }
        // The hint is in the notice's language, but the options it names are in the app's.
        b.tvGuardianHint.text = stringIn(
            notice.languageCode, R.string.dpdp_guardian_hint,
            getString(R.string.dpdp_mode_witnessed), getString(R.string.dpdp_party_guardian)
        )

        val noticeKey = viewModel.currentNoticeKey()
        if (renderedNoticeKey != noticeKey) {
            renderedNoticeKey = noticeKey
            renderedMode = null
            buildNotice(notice)
            buildPurposes()
            buildModes(ready.modes)
        }
        renderTtsAvailability()
        b.tvNoticeHint.isVisible = !s.noticeRead
        renderPurposeChecks()
        renderModeDetails()
        renderBottomBar(viewModel.missingRequirement())
    }

    private fun renderLanguageChoices(notices: List<ConsentNoticeCache>) {
        val codes = notices.map { it.languageCode }
        if (codes == renderedLanguageList) return
        renderedLanguageList = codes
        binding.cgLanguages.removeAllViews()
        notices.forEach { notice ->
            binding.cgLanguages.addView(Chip(requireContext()).apply {
                text = notice.languageName
                isCheckable = false
                setOnClickListener { viewModel.selectLanguage(notice.languageCode) }
            })
        }
    }

    private fun buildNotice(notice: ConsentNoticeCache) {
        binding.tvSelectedLanguage.text = notice.languageName
        binding.tvNotice.text = noticeText(notice)
        // These headings are in the notice's language, not the app's.
        binding.tvNoteTitle.text = stringIn(notice.languageCode, R.string.dpdp_note_title)
        binding.tvDeclarationTitle.text = stringIn(notice.languageCode, R.string.dpdp_declaration_title)
        binding.svNotice.scrollTo(0, 0)
        // A notice short enough to fit without scrolling has been seen in full.
        binding.svNotice.post { checkNoticeScrolledToEnd() }
    }

    private fun noticeText(notice: ConsentNoticeCache): CharSequence {
        val text = SpannableStringBuilder(notice.body.trim())
        fun section(titleRes: Int, value: String?) {
            if (value.isNullOrBlank()) return
            text.append("\n\n")
            val start = text.length
            text.append(stringIn(notice.languageCode, titleRes))
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append("\n").append(value.trim())
        }
        section(R.string.dpdp_heading_data, notice.dataItems)
        section(R.string.dpdp_heading_retention, notice.retention)
        section(R.string.dpdp_heading_recipients, notice.recipients)
        section(R.string.dpdp_heading_withdrawal, notice.withdrawalInfo)
        section(R.string.dpdp_heading_grievance, notice.grievanceInfo?.takeIf { it.isNotBlank() } ?: grievanceText(notice))
        return text
    }

    private fun grievanceText(notice: ConsentNoticeCache): String? {
        val json = notice.grievanceJson ?: return null
        val g = runCatching { Gson().fromJson(json, ConsentGrievanceDto::class.java) }.getOrNull() ?: return null
        return listOf(g.officerName, g.phone, g.email, g.address, g.officeHours)
            .filter { !it.isNullOrBlank() }
            .joinToString(", ")
            .takeIf { it.isNotBlank() }
    }

    private fun buildPurposes() {
        val container = binding.llPurposes
        container.removeAllViews()
        viewModel.currentPurposes().forEach { purpose ->
            val tag = getString(if (purpose.isMandatory) R.string.dpdp_required else R.string.dpdp_optional)
            val label = SpannableStringBuilder()
            label.append(purpose.name)
            label.setSpan(StyleSpan(Typeface.BOLD), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            label.append("  ·  ").append(tag)
            purpose.description?.takeIf { it.isNotBlank() }?.let { label.append("\n").append(it) }
            container.addView(MaterialCheckBox(requireContext()).apply {
                this.tag = purpose.purposeCode
                text = label
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (6 * resources.displayMetrics.density).toInt() }
                setOnCheckedChangeListener { _, checked ->
                    if (!bindingViews) viewModel.setPurposeGranted(purpose.purposeCode, checked)
                }
            })
        }
    }

    private fun renderPurposeChecks() {
        val granted = viewModel.selection.value.granted
        bindingViews = true
        for (i in 0 until binding.llPurposes.childCount) {
            val box = binding.llPurposes.getChildAt(i) as? MaterialCheckBox ?: continue
            box.isChecked = box.tag in granted
        }
        bindingViews = false
    }

    private fun stringIn(languageCode: String, resId: Int, vararg args: Any): String {
        val config = Configuration(resources.configuration).apply {
            setLocale(Locale.forLanguageTag(languageCode))
        }
        return requireContext().createConfigurationContext(config).getString(resId, *args)
    }

    private fun buildModes(modes: List<String>) {
        binding.cardGuardianHint.visibility =
            if (modes.size > 1 && ConsentMode.WITNESSED in modes) View.VISIBLE else View.GONE
        val group = binding.rgModes
        group.setOnCheckedChangeListener(null)
        group.removeAllViews()
        modes.forEach { mode ->
            group.addView(RadioButton(requireContext()).apply {
                id = View.generateViewId()
                tag = mode
                text = getString(
                    when (mode) {
                        ConsentMode.SELF_READ -> R.string.dpdp_mode_self_read
                        ConsentMode.READ_ALOUD -> R.string.dpdp_mode_read_aloud
                        else -> R.string.dpdp_mode_witnessed
                    }
                )
            })
        }
        group.setOnCheckedChangeListener { g, checkedId ->
            if (bindingViews || checkedId == View.NO_ID) return@setOnCheckedChangeListener
            val mode = g.findViewById<RadioButton>(checkedId)?.tag as? String ?: return@setOnCheckedChangeListener
            recorder?.release()
            ticker.removeCallbacksAndMessages(null)
            speaker?.stop()
            viewModel.selectMode(mode)
        }
    }

    private fun renderModeDetails() {
        val b = binding
        val s = viewModel.selection.value
        val mode = s.mode

        bindingViews = true
        for (i in 0 until b.rgModes.childCount) {
            val rb = b.rgModes.getChildAt(i) as RadioButton
            if (rb.tag == mode && !rb.isChecked) rb.isChecked = true
        }
        if (mode == null) b.rgModes.clearCheck()

        if (b.cbNotifySms.isChecked != s.notifyBySms) b.cbNotifySms.isChecked = s.notifyBySms
        b.layoutModeDetails.isVisible = mode != null
        if (mode != null) {
            val isReadAloud = mode == ConsentMode.READ_ALOUD
            val isWitnessed = viewModel.isWitnessed(mode)
            val isGuardian = viewModel.isGuardian(s)
            val partyChosen = !isWitnessed || s.guardian != null

            // Text fields are filled from the selection only when their section is (re)opened,
            // so typing is not interrupted.
            val renderKey = "$mode|${s.guardian}"
            if (renderedMode != renderKey) {
                renderedMode = renderKey
                b.etRepresentativeName.setText(s.representativeName)
                b.etRepresentativeRelationship.setText(s.representativeRelationship)
                b.etGuardianPhone.setText(s.guardianPhone)
                b.etWitnessName.setText(s.witnessName)
                b.etWitnessRelationship.setText(s.witnessRelationship)
            } else {
                if (b.etRepresentativeName.text.isNullOrEmpty() && s.representativeName.isNotEmpty())
                    b.etRepresentativeName.setText(s.representativeName)
                if (b.etRepresentativeRelationship.text.isNullOrEmpty() && s.representativeRelationship.isNotEmpty())
                    b.etRepresentativeRelationship.setText(s.representativeRelationship)
                if (b.etGuardianPhone.text.isNullOrEmpty() && s.guardianPhone.isNotEmpty())
                    b.etGuardianPhone.setText(s.guardianPhone)
            }
            b.layoutParty.isVisible = isWitnessed
            b.btnPartySelf.isVisible = !viewModel.guardianOnly
            checkToggle(b.tgParty, when (s.guardian) {
                false -> R.id.btn_party_self
                true -> R.id.btn_party_guardian
                null -> View.NO_ID
            })
            b.layoutRepresentative.isVisible = isGuardian
            checkToggle(b.tgGuardianType, when (s.guardianType) {
                ConsentGuardianType.PARENT -> R.id.btn_guardian_parent
                ConsentGuardianType.DISABILITY_GUARDIAN -> R.id.btn_guardian_disability
                else -> View.NO_ID
            })
            checkToggle(b.tgVerification, when (s.guardianVerification) {
                ConsentGuardianVerification.ID_SIGHTED -> R.id.btn_verification_id
                ConsentGuardianVerification.UNVERIFIED -> R.id.btn_verification_none
                else -> View.NO_ID
            })
            b.layoutWitness.isVisible = isWitnessed && partyChosen

            b.tvDeclaration.text = if (partyChosen) {
                viewModel.declarationText() ?: getString(R.string.dpdp_hint_no_declaration)
            } else getString(R.string.dpdp_hint_party)
            b.tvReadAloudSteps.isVisible = isReadAloud
            b.btnPlayDeclaration.isVisible = isReadAloud
            b.cbAgree.isVisible = !isReadAloud && partyChosen
            b.cbAgree.text = getString(
                if (isGuardian) R.string.dpdp_representative_agrees else R.string.dpdp_patient_agrees
            )
            if (b.cbAgree.isChecked != s.agreed) b.cbAgree.isChecked = s.agreed
            b.layoutReadAloudAnswer.isVisible = isReadAloud
            val answerId = when (s.readAloudAnswer) {
                true -> R.id.btn_answer_yes
                false -> R.id.btn_answer_no
                null -> View.NO_ID
            }
            if (b.tgAnswer.checkedButtonId != answerId) {
                if (answerId == View.NO_ID) b.tgAnswer.clearChecked() else b.tgAnswer.check(answerId)
            }
            b.layoutRecording.isVisible = viewModel.needsRecording(mode)
            b.tvRecordingLabel.text = getString(
                if (isReadAloud) R.string.dpdp_record_read_aloud else R.string.dpdp_record_self_read,
                MIN_RECORDING_SEC, viewModel.maxRecordingSec(mode)
            )
            renderRecordingControls()
        }
        bindingViews = false
    }

    /** Marks the guardian and witness fields Accept waits for, so the worker can see they are required. */
    private fun markRequiredFields() {
        val b = binding
        fun required(resId: Int) = getString(R.string.dpdp_required_field, getString(resId))
        b.tvPartyTitle.text = required(R.string.dpdp_party_title)
        b.tvGuardianType.text = required(R.string.dpdp_guardian_type)
        b.tilRepresentativeName.hint = required(R.string.dpdp_representative_name)
        b.tilRepresentativeRelationship.hint = required(R.string.dpdp_representative_relationship)
        b.tilGuardianPhone.hint = required(R.string.dpdp_guardian_phone)
        b.tvGuardianVerification.text = required(R.string.dpdp_guardian_verification)
        b.tilWitnessName.hint = required(R.string.dpdp_witness_name)
        b.tilWitnessRelationship.hint = required(R.string.dpdp_witness_relationship)
    }

    private fun checkToggle(group: com.google.android.material.button.MaterialButtonToggleGroup, id: Int) {
        if (group.checkedButtonId == id) return
        if (id == View.NO_ID) group.clearChecked() else group.check(id)
    }

    private fun renderRecordingControls() {
        val b = _binding ?: return
        val s = viewModel.selection.value
        val isRecording = recorder?.isRecording == true
        val hasRecording = s.recording != null
        b.btnRecord.isVisible = isRecording || !hasRecording
        b.btnRecord.setText(if (isRecording) R.string.dpdp_stop_recording else R.string.dpdp_start_recording)
        b.btnPlayRecording.isVisible = hasRecording && !isRecording
        b.btnPlayRecording.setText(
            if (recorder?.isPlaying == true) R.string.dpdp_stop_playback else R.string.dpdp_play_recording
        )
        b.btnRetake.isVisible = hasRecording && !isRecording
        b.tvRecordingStatus.text = when {
            isRecording -> formatSeconds(recorder?.elapsedSec ?: 0) + " / " + formatSeconds(viewModel.maxRecordingSec())
            hasRecording -> getString(R.string.dpdp_recording_saved, formatSeconds(s.recordingDurationSec))
            else -> ""
        }
        b.tvRecordingStatus.isVisible = isRecording || hasRecording
    }

    private fun renderTtsAvailability() {
        val b = _binding ?: return
        val code = viewModel.selection.value.languageCode ?: return
        val supported = speaker?.isLanguageSupported(code) == true
        b.btnPlayNotice.isEnabled = supported
        b.btnPlayDeclaration.isEnabled = supported
        b.tvTtsUnavailable.isVisible = !supported
        b.btnPlayNotice.setText(
            if (speaker?.isSpeaking == true) R.string.dpdp_stop_reading else R.string.dpdp_play_notice
        )
    }

    private fun renderBottomBar(missing: Int?) {
        val b = _binding ?: return
        val saving = viewModel.saveState.value == SaveState.Saving
        val ready = viewModel.content.value is Content.Ready
        b.tvHint.text = missing?.let { getString(it) } ?: ""
        b.btnAccept.isEnabled = ready && missing == null && !saving && recorder?.isRecording != true
        b.btnDecline.isEnabled = !saving
        b.pbSaving.isVisible = saving
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Notice reading                                                                              */
    /* ------------------------------------------------------------------------------------------ */

    private fun checkNoticeScrolledToEnd() {
        val b = _binding ?: return
        if (viewModel.selection.value.noticeRead || viewModel.selection.value.languageCode == null) return
        if (!b.svNotice.canScrollVertically(1)) viewModel.markNoticeRead()
    }

    private fun toggleNoticeReading() {
        val s = speaker ?: return
        if (s.isSpeaking) {
            s.stop()
            return
        }
        val notice = viewModel.currentNotice() ?: return
        val noticeKey = viewModel.selection.value.noticeKey
        s.speak(noticeText(notice).toString(), notice.languageCode) { completed ->
            if (completed) viewModel.markNoticeRead(noticeKey)
            renderTtsAvailability()
        }
        renderTtsAvailability()
    }

    private fun readDeclaration() {
        val s = speaker ?: return
        val code = viewModel.selection.value.languageCode ?: return
        val declaration = viewModel.declarationText() ?: return
        if (s.isSpeaking) s.stop()
        s.speak(declaration, code) { renderTtsAvailability() }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Voice clip                                                                                  */
    /* ------------------------------------------------------------------------------------------ */

    private fun requestRecording() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) startRecording() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startRecording() {
        val r = recorder ?: return
        speaker?.stop()
        r.stopPlayback()
        if (!r.start(viewModel.newRecordingFile(), viewModel.maxRecordingSec())) {
            Toast.makeText(requireContext(), R.string.dpdp_recording_failed, Toast.LENGTH_SHORT).show()
            return
        }
        tick()
        render()
    }

    private fun tick() {
        ticker.removeCallbacksAndMessages(null)
        ticker.postDelayed(object : Runnable {
            override fun run() {
                if (_binding == null || recorder?.isRecording != true) return
                renderRecordingControls()
                ticker.postDelayed(this, 500)
            }
        }, 500)
        renderRecordingControls()
    }

    private fun stopRecording() {
        ticker.removeCallbacksAndMessages(null)
        val result = recorder?.stop()
        when {
            result == null ->
                Toast.makeText(requireContext(), R.string.dpdp_recording_failed, Toast.LENGTH_SHORT).show()

            result.second < MIN_RECORDING_SEC -> {
                result.first.delete()
                Toast.makeText(
                    requireContext(),
                    getString(R.string.dpdp_recording_too_short, MIN_RECORDING_SEC),
                    Toast.LENGTH_LONG
                ).show()
            }

            else -> viewModel.setRecording(result.first, result.second)
        }
        render()
    }

    private fun togglePlayback() {
        val r = recorder ?: return
        if (r.isPlaying) {
            r.stopPlayback()
        } else {
            val file = viewModel.selection.value.recording ?: return
            speaker?.stop()
            r.play(file) { renderRecordingControls() }
        }
        renderRecordingControls()
    }

    private fun formatSeconds(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)

    /* ------------------------------------------------------------------------------------------ */
    /* Decline / accept                                                                            */
    /* ------------------------------------------------------------------------------------------ */

    private fun confirmDecline() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dpdp_decline_title)
            .setMessage(R.string.dpdp_decline_message)
            .setPositiveButton(R.string.dpdp_decline) { _, _ -> closeWithoutConsent() }
            .setNegativeButton(R.string.dpdp_cancel, null)
            .show()
    }

    private fun closeWithoutConsent() {
        if (viewModel.saveState.value == SaveState.Saving) return
        speaker?.stop()
        recorder?.release()
        findNavController().popBackStack()
    }

    /** The notice was replaced by a sync: drop what was in progress for the old version. */
    private fun onNoticeUpdated() {
        speaker?.stop()
        if (recorder?.isRecording == true) {
            recorder?.release()
            ticker.removeCallbacksAndMessages(null)
        }
        recorder?.stopPlayback()
        Toast.makeText(requireContext(), R.string.dpdp_notice_updated, Toast.LENGTH_LONG).show()
        viewModel.onNoticeUpdatedShown()
        render()
    }

    private fun onSaveState(state: SaveState) {
        when (state) {
            is SaveState.Saved -> {
                val nav = findNavController()
                if (nav.currentDestination?.id != R.id.consentCaptureFragment) return
                val resumeActionId = arguments.consentResumeActionId()
                if (resumeActionId > 0) {
                    viewLifecycleOwner.lifecycleScope.launch {
                        val beneficiaryId = arguments?.getLong("beneficiaryId") ?: 0L
                        val access = runCatching { viewModel.checkTreatmentConsent(beneficiaryId) }.getOrNull()
                        if (access?.allowed == true) {
                            val resumeArgs = arguments.consentResumeArgs()
                            if (nav.popBackStack()) nav.navigate(resumeActionId, resumeArgs)
                        } else {
                            Toast.makeText(
                                requireContext(),
                                R.string.dpdp_access_treatment_must_be_granted,
                                Toast.LENGTH_LONG
                            ).show()
                            viewModel.onSavedConsentDoesNotAllowTreatment()
                        }
                    }
                    return
                }
                nav.previousBackStackEntry?.savedStateHandle?.set(RESULT_CONSENT_ID, state.consentLocalId)
                nav.popBackStack()
            }

            SaveState.Failed -> {
                Toast.makeText(requireContext(), R.string.dpdp_save_failed, Toast.LENGTH_LONG).show()
                viewModel.onSaveFailedShown()
            }

            else -> render()
        }
    }
}
