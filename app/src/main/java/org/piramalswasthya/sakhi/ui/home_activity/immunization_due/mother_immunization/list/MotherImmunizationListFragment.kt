package org.piramalswasthya.sakhi.ui.home_activity.immunization_due.mother_immunization.list

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.ImmunizationBenListAdapter
import org.piramalswasthya.sakhi.databinding.FragmentChildImmunizationListBinding
import org.piramalswasthya.sakhi.model.ConsentAccessReason
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.ui.home_activity.consent.navigateToTreatmentConsentCapture
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class MotherImmunizationListFragment : Fragment() {

    @Inject lateinit var consentRepo: ConsentRepo

    private var _binding: FragmentChildImmunizationListBinding? = null
    private val binding: FragmentChildImmunizationListBinding
        get() = _binding!!


    private val viewModel: MotherImmunizationListViewModel by viewModels()
    private var pendingConsentBeneficiaryId: Long? = null

    private val bottomSheet: MotherImmunizationVaccineBottomSheetFragment by lazy { MotherImmunizationVaccineBottomSheetFragment() }
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentChildImmunizationListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.rvList.adapter =
            ImmunizationBenListAdapter(
                ImmunizationBenListAdapter.VaccinesClickListener(clickedVaccine = {
                    openImmunizationForBen(it)
                }, {})
            )

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.benWithVaccineDetails.collect {
                Timber.d("Collecting list : $it")
                binding.rvList.apply {
                    (adapter as ImmunizationBenListAdapter).submitList(it)
                }
            }
        }
    }

    private fun openImmunizationForBen(beneficiaryId: Long) {
        pendingConsentBeneficiaryId = beneficiaryId
        viewLifecycleOwner.lifecycleScope.launch {
            val access = runCatching { consentRepo.checkTreatmentConsent(beneficiaryId) }.getOrNull()
            if (access?.allowed == true) {
                pendingConsentBeneficiaryId = null
                viewModel.updateBottomSheetData(beneficiaryId)
                if (!bottomSheet.isVisible) bottomSheet.show(childFragmentManager, "ImM")
            } else {
                navigateToTreatmentConsentCapture(
                    beneficiaryId,
                    access?.reason ?: ConsentAccessReason.NOT_FOUND
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val beneficiaryId = pendingConsentBeneficiaryId ?: return
        if (findNavController().currentDestination?.id == R.id.consentCaptureFragment) return
        viewLifecycleOwner.lifecycleScope.launch {
            val allowed = runCatching { consentRepo.checkTreatmentConsent(beneficiaryId).allowed }.getOrDefault(false)
            pendingConsentBeneficiaryId = null
            if (allowed) {
                viewModel.updateBottomSheetData(beneficiaryId)
                if (!bottomSheet.isVisible) bottomSheet.show(childFragmentManager, "ImM")
            } else {
                Toast.makeText(requireContext(), R.string.dpdp_access_treatment_must_be_granted, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

}
