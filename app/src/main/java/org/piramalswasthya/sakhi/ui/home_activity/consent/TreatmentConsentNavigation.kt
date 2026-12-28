package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.os.Bundle
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavDirections
import androidx.navigation.fragment.findNavController
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.model.ConsentAccessReason
import org.piramalswasthya.sakhi.repositories.ConsentRepo

private const val ARG_RESUME_ACTION_ID = "dpdp_resume_action_id"
private const val ARG_RESUME_ARGS = "dpdp_resume_args"

/** Opens a beneficiary module only when its Treatment consent is granted in the local DB. */
fun Fragment.navigateWithTreatmentConsent(
    consentRepo: ConsentRepo,
    beneficiaryId: Long,
    destination: NavDirections,
) {
    viewLifecycleOwner.lifecycleScope.launch {
        val access = runCatching { consentRepo.checkTreatmentConsent(beneficiaryId) }.getOrNull()
        if (access?.allowed == true) {
            findNavController().navigate(destination)
            return@launch
        }

        val reason = access?.reason ?: ConsentAccessReason.NOT_FOUND
        navigateToTreatmentConsentCapture(beneficiaryId, reason, destination)
    }
}

fun Fragment.navigateToTreatmentConsentCapture(
    beneficiaryId: Long,
    reason: String = ConsentAccessReason.NOT_FOUND,
    destination: NavDirections? = null,
    extraArgs: Bundle? = null,
) {
    val message = when (reason) {
        ConsentAccessReason.DENIED -> R.string.dpdp_access_consent_denied
        ConsentAccessReason.WITHDRAWN -> R.string.dpdp_access_consent_withdrawn
        ConsentAccessReason.EXPIRED -> R.string.dpdp_access_consent_expired
        ConsentAccessReason.RECONSENT_REQUIRED -> R.string.dpdp_access_reconsent_required
        ConsentAccessReason.GUARDIAN_REQUIRED -> R.string.dpdp_access_guardian_required
        else -> R.string.dpdp_access_consent_missing
    }
    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    val captureArgs = Bundle().apply {
        putLong("beneficiaryId", beneficiaryId)
        destination?.let {
            putInt(ARG_RESUME_ACTION_ID, it.actionId)
            putBundle(ARG_RESUME_ARGS, it.arguments)
        }
        extraArgs?.let { putAll(it) }
    }
    findNavController().navigate(R.id.consentCaptureFragment, captureArgs)
}

internal fun Bundle?.consentResumeActionId(): Int = this?.getInt(ARG_RESUME_ACTION_ID, 0) ?: 0
internal fun Bundle?.consentResumeArgs(): Bundle? = this?.getBundle(ARG_RESUME_ARGS)
