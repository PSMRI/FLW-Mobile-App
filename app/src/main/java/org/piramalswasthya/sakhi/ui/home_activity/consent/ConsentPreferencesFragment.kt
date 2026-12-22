package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.databinding.FragmentConsentPreferencesBinding
import org.piramalswasthya.sakhi.work.WorkerUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@AndroidEntryPoint
class ConsentPreferencesFragment : Fragment() {

    private var _binding: FragmentConsentPreferencesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConsentPreferencesViewModel by viewModels()
    private var showHistory = false
    private var displayedContent = ConsentPreferencesViewModel.Content(emptyList(), emptyList(), false)
    private data class PendingAction(val action: String, val purposeCode: String?, val purposeName: String)
    private var pendingAction: PendingAction? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentConsentPreferencesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.tvBeneficiary.text = viewModel.beneficiaryName
        binding.btnClose.setOnClickListener { findNavController().popBackStack() }
        binding.btnCurrent.setOnClickListener { showHistory = false; render() }
        binding.btnHistory.setOnClickListener {
            showHistory = true
            pendingAction = null
            render()
        }
        binding.btnCancelChange.setOnClickListener { pendingAction = null; render() }
        binding.btnConfirmChange.setOnClickListener {
            val action = pendingAction ?: return@setOnClickListener
            if (action.action == "TURN_ON") {
                Toast.makeText(requireContext(), R.string.dpdp_preferences_api_pending, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            binding.btnConfirmChange.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                val result = runCatching { viewModel.applyLocalChange(action.action, action.purposeCode) }.getOrNull()
                if (_binding == null) return@launch
                binding.btnConfirmChange.isEnabled = true
                when {
                    result == null -> Toast.makeText(requireContext(), R.string.dpdp_local_change_failed, Toast.LENGTH_LONG).show()
                    result == 0 -> Toast.makeText(requireContext(), R.string.dpdp_no_eligible_purposes, Toast.LENGTH_LONG).show()
                    else -> {
                        // The preference change is already appended to Room as a new event.
                        // Queue the normal consent sync so it is sent without waiting for the
                        // next app launch or manual sync; offline failures remain retryable.
                        WorkerUtils.triggerConsentSyncWorker(requireContext(), runNow = true)
                        pendingAction = null
                        render()
                        Toast.makeText(requireContext(), R.string.dpdp_preference_saved_locally, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        binding.btnSendOtp.setOnClickListener {
            Toast.makeText(requireContext(), R.string.dpdp_preferences_api_pending, Toast.LENGTH_LONG).show()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.content.collect {
                    displayedContent = it
                    render()
                }
            }
        }
    }

    private fun render() {
        val b = _binding ?: return
        b.btnCurrent.isSelected = !showHistory
        b.btnHistory.isSelected = showHistory
        b.btnCurrent.backgroundTintList = android.content.res.ColorStateList.valueOf(
            if (!showHistory) 0xFFDCECF5.toInt() else 0x00000000
        )
        b.btnHistory.backgroundTintList = android.content.res.ColorStateList.valueOf(
            if (showHistory) 0xFFDCECF5.toInt() else 0x00000000
        )
        b.tvEmpty.isVisible = if (showHistory) displayedContent.history.isEmpty() else displayedContent.current.isEmpty()
        b.tvEmpty.setText(if (displayedContent.hasConsent) R.string.dpdp_no_preference_history else R.string.dpdp_no_consent_records)
        b.llPurposes.removeAllViews()
        if (showHistory) {
            displayedContent.history.forEach { state ->
                val card = newCard()
                val col = cardColumn(card)
                val row = horizontal()
                row.addView(label(state.purposeName, 16f, true), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(label(formatDate(state.capturedAt), 14f, false, secondary = true))
                row.addView(syncStateIcon(state.pendingSync))
                col.addView(row)
                val status = statusChip(state.decision)
                col.addView(status)
                col.addView(label(
                    getString(R.string.dpdp_history_metadata, displayMode(state.mode), state.languageCode, state.capturedBy),
                    14f, false, secondary = true
                ))
                b.llPurposes.addView(card)
            }
        } else {
            displayedContent.current.forEach { state ->
                val card = newCard()
                val col = cardColumn(card)
                val row = horizontal()
                val titleCol = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
                titleCol.addView(label(state.name, 16f, false))
                val badges = horizontal()
                badges.addView(statusChip(state.decision))
                badges.addView(label(
                    getString(if (state.mandatory) R.string.dpdp_required_for_service else R.string.dpdp_optional),
                    13f, true, chip = true
                ))
                if (!state.mandatory && isGranted(state.decision)) {
                    state.validUntil?.let(viewModel::formatDate)?.let {
                        badges.addView(label(getString(R.string.dpdp_valid_until, it), 13f, false, secondary = true))
                    }
                }
                titleCol.addView(badges)
                row.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(syncStateIcon(state.pendingSync))
                col.addView(row)
                val actions = horizontal().apply { gravity = Gravity.END }
                if (!state.mandatory && state.withdrawable && isGranted(state.decision)) {
                    actions.addView(actionButton(R.string.dpdp_turn_off, filled = true) { preview("TURN_OFF", state.name, state.code) })
                    actions.addView(actionButton(R.string.dpdp_withdraw, destructive = true) { preview("WITHDRAW", state.name, state.code) })
                } else if (!state.mandatory && (isDenied(state.decision) || state.decision.equals("WITHDRAWN", true))) {
                    actions.addView(actionButton(R.string.dpdp_turn_on, filled = true) { preview("TURN_ON", state.name, state.code) })
                }
                if (actions.childCount > 0) col.addView(actions)
                if (state.mandatory) col.addView(label(getString(R.string.dpdp_required_cannot_withdraw), 14f, false, secondary = true))
                b.llPurposes.addView(card)
            }
        }
        val pending = pendingAction
        b.cardActionPreview.isVisible = pending != null
        if (pending != null) {
            val action = pending.action
            val name = pending.purposeName
            b.tvActionTitle.text = getString(
                when (action) {
                    "TURN_ON" -> R.string.dpdp_turn_on_purpose
                    "TURN_OFF" -> R.string.dpdp_turn_off_purpose
                    "WITHDRAW_ALL" -> R.string.dpdp_withdraw_all_title
                    else -> R.string.dpdp_withdraw_purpose
                }, name
            )
            b.tvActionDescription.setText(when (action) {
                "TURN_ON" -> R.string.dpdp_turn_on_explanation
                "TURN_OFF" -> R.string.dpdp_one_purpose_changes
                "WITHDRAW_ALL" -> R.string.dpdp_withdraw_all_explanation
                else -> R.string.dpdp_withdraw_explanation
            })
            b.layoutOtp.isVisible = action == "TURN_ON"
        }
        b.btnWithdrawAll.isVisible = !showHistory && displayedContent.current.any {
            !it.mandatory && it.withdrawable && isGranted(it.decision)
        }
        b.btnWithdrawAll.setOnClickListener { preview("WITHDRAW_ALL", "all purposes", null) }
    }

    private fun preview(action: String, purposeName: String, purposeCode: String?) {
        pendingAction = PendingAction(action, purposeCode, purposeName)
        binding.svContent.smoothScrollTo(0, 0)
        render()
    }

    private fun newCard() = MaterialCardView(requireContext()).apply {
        radius = dp(12).toFloat()
        cardElevation = 0f
        strokeWidth = dp(1)
        setStrokeColor(0xFFD6DEE5.toInt())
        setCardBackgroundColor(0xFFFFFFFF.toInt())
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }

    private fun cardColumn(card: MaterialCardView) = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        card.addView(this)
    }

    private fun horizontal() = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun label(text: String, sp: Float, bold: Boolean, secondary: Boolean = false, chip: Boolean = false) =
        TextView(requireContext()).apply {
            this.text = text
            textSize = sp
            setTextColor(if (secondary) 0xFF75808A.toInt() else 0xFF20262B.toInt())
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            if (chip) {
                setBackgroundColor(0xFFF4F6F8.toInt())
                setPadding(dp(10), dp(5), dp(10), dp(5))
            } else setPadding(0, dp(3), dp(8), dp(3))
        }

    private fun statusChip(decision: String) = TextView(requireContext()).apply {
        text = when (decision.uppercase(Locale.ROOT)) {
            "GRANT", "GRANTED" -> getString(R.string.dpdp_granted)
            "WITHDRAWN" -> getString(R.string.dpdp_withdrawn)
            else -> getString(R.string.dpdp_denied)
        }
        textSize = 13f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(if (decision.equals("GRANT", true) || decision.equals("GRANTED", true)) 0xFFFFFFFF.toInt() else 0xFF30343A.toInt())
        setBackgroundColor(if (decision.equals("GRANT", true) || decision.equals("GRANTED", true)) 0xFF168653.toInt() else 0xFFF2F4F6.toInt())
        setPadding(dp(12), dp(5), dp(12), dp(5))
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }
    }

    private fun actionButton(textRes: Int, destructive: Boolean = false, filled: Boolean = false, action: () -> Unit) =
        MaterialButton(requireContext()).apply {
            text = getString(textRes)
            isAllCaps = false
            setTextColor(if (filled || destructive) 0xFFFFFFFF.toInt() else 0xFF20262B.toInt())
            if (filled || destructive) backgroundTintList = android.content.res.ColorStateList.valueOf(
                if (destructive) 0xFFE5384F.toInt()
                else ContextCompat.getColor(requireContext(), R.color.md_theme_light_primary)
            )
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-2, dp(44)).apply { marginStart = dp(6) }
        }

    private fun formatDate(millis: Long) = SimpleDateFormat("dd/MM/yyyy, h:mm a", Locale.getDefault()).format(Date(millis))
    private fun syncStateIcon(unsynced: Boolean) = ImageView(requireContext()).apply {
        setImageResource(if (unsynced) R.drawable.cloud_off else R.drawable.cloud_upload)
        contentDescription = getString(if (unsynced) R.string.dpdp_sync_unsynced_description else R.string.dpdp_sync_synced_description)
        layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(8) }
    }

    private fun isGranted(decision: String) = decision.equals("GRANT", true) || decision.equals("GRANTED", true)
    private fun isDenied(decision: String) = decision.equals("DENY", true) || decision.equals("DENIED", true)
    private fun displayMode(mode: String) = getString(when (mode) {
        "SELF_READ" -> R.string.dpdp_mode_self_read
        "READ_ALOUD" -> R.string.dpdp_mode_read_aloud
        "WITNESSED" -> R.string.dpdp_mode_witnessed
        "PREFERENCE_CENTER" -> R.string.dpdp_mode_preference_center
        else -> R.string.dpdp_mode_unknown
    })
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
