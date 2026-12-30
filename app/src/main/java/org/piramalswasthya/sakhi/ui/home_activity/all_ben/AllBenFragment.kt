package org.piramalswasthya.sakhi.ui.home_activity.all_ben

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import androidx.core.content.ContextCompat
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.paging.LoadState
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.BenListAdapter
import org.piramalswasthya.sakhi.adapters.BenPagingAdapter
import org.piramalswasthya.sakhi.contracts.SpeechToTextContract
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.databinding.AlertFilterBinding
import org.piramalswasthya.sakhi.databinding.FragmentDisplaySearchAndToggleRvButtonBinding
import org.piramalswasthya.sakhi.model.AgeUnit
import org.piramalswasthya.sakhi.ui.abha_id_activity.AbhaIdActivity
import org.piramalswasthya.sakhi.ui.asha_supervisor.SupervisorActivity
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.eye_surgery_registration.EyeSurgeryFormViewModel
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.eye_surgery_registration.eyeBottomsheet.EyeSurgeryBottomSheetFragment
import org.piramalswasthya.sakhi.ui.home_activity.all_household.AllHouseholdFragmentDirections
import org.piramalswasthya.sakhi.ui.home_activity.consent.ConsentCaptureViewModel
import org.piramalswasthya.sakhi.utils.HelperUtil
import org.piramalswasthya.sakhi.utils.RoleConstants
import timber.log.Timber
import javax.inject.Inject

internal fun isMinorForConsent(ageUnit: AgeUnit, ageInt: Int): Boolean =
    ageUnit != AgeUnit.YEARS || ageInt < 18

@AndroidEntryPoint
class AllBenFragment : Fragment() {

    @Inject
    lateinit var prefDao: PreferenceDao

    private var _binding: FragmentDisplaySearchAndToggleRvButtonBinding? = null

    private val binding: FragmentDisplaySearchAndToggleRvButtonBinding
        get() = _binding!!

    val args: AllBenFragmentArgs by lazy {
        AllBenFragmentArgs.fromBundle(requireArguments())
    }

    private lateinit var benAdapter: BenPagingAdapter

    private var selectedAbha = Abha.ALL

    private val viewModel: AllBenViewModel by viewModels()
    private val viewModelEyeSurgery: EyeSurgeryFormViewModel by viewModels()

    private val sttContract = registerForActivityResult(SpeechToTextContract()) { value ->
        val lowerValue = value.lowercase()
        _binding?.searchView?.setText(lowerValue)
        _binding?.searchView?.setSelection(lowerValue.length)
        viewModel.filterText(lowerValue)
    }

    private val abhaDisclaimer by lazy {
        AlertDialog.Builder(requireContext())
            .setTitle(resources.getString(R.string.beneficiary_abha_number))
            .setMessage("it")
            .setPositiveButton(resources.getString(R.string.ok)) { dialog, _ -> dialog.dismiss() }
            .create()
    }

    enum class Abha {
        ALL,
        WITH,
        WITHOUT,
        AGE_ABOVE_40,
//        WARA
    }

    private val filterAlert by lazy {
        val filterAlertBinding = AlertFilterBinding.inflate(layoutInflater, binding.root, false)
        filterAlertBinding.rgAbha.setOnCheckedChangeListener { radioGroup, i ->
            Timber.d("RG Gender selected id : $i")
            selectedAbha = when (i) {
                filterAlertBinding.rbAll.id -> Abha.ALL
                filterAlertBinding.rbWith.id -> Abha.WITH
                filterAlertBinding.rbWithout.id -> Abha.WITHOUT
                filterAlertBinding.rbAgeAboveThirty.id -> Abha.AGE_ABOVE_40
//                filterAlertBinding.rbWara.id -> Abha.WARA
                else -> Abha.ALL
            }

        }

        filterAlertBinding.tvRch.visibility = View.GONE
        filterAlertBinding.cbRch.visibility = View.GONE

        val alert = MaterialAlertDialogBuilder(requireContext()).setView(filterAlertBinding.root)
            .setOnCancelListener {
            }.create()

        filterAlertBinding.btnOk.setOnClickListener {
            val filter = when (selectedAbha) {
                Abha.WITH -> 1
                Abha.WITHOUT -> 2
                Abha.AGE_ABOVE_40 -> 3
//                Abha.WARA -> 4
                else -> 0
            }
            viewModel.filterType(filter)
            alert.cancel()
        }
        filterAlertBinding.btnCancel.setOnClickListener {
            alert.cancel()
        }

        alert
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDisplaySearchAndToggleRvButtonBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val isNonHousehold = args.source == 5
        binding.btnNextPage.visibility = if (isNonHousehold) View.VISIBLE else View.GONE
        if (isNonHousehold) {
            binding.btnNextPage.text = getString(R.string.add_beneficiary)
            // FLW-1250: green "Add Beneficiary" (set here; the layout is shared)
            binding.btnNextPage.backgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), android.R.color.holo_green_dark)
            )
        }

        viewModelEyeSurgery.loadAllBenIds()

        binding.ibFilter.setOnClickListener {
            filterAlert.show()
        }

        binding.ibDownload.setOnClickListener {
            viewModel.downloadCsv(requireContext())
        }

        if (args.source == 1 || args.source == 2 || args.source == 3 || args.source == 4) {
            binding.ibFilter.visibility = View.GONE
            binding.ibDownload.visibility = View.VISIBLE
        }

        benAdapter = BenPagingAdapter(
            clickListener = BenListAdapter.BenClickListener(
                { item,hhId, benId, relToHeadId ->
                    if (findNavController().currentDestination?.id != R.id.allBenFragment) return@BenClickListener
                        findNavController().navigate(
                            AllBenFragmentDirections.actionAllBenFragmentToNewBenRegFragment(
                                hhId = hhId,
                                benId = benId,
                                relToHeadId = relToHeadId,
                                isAddSpouse = 0,
                                gender = 0

                            )
                        )

                },
                clickedWifeBen = {
                        item, hhId, benId, relToHeadId ->

                    if (prefDao.getLoggedInUser()?.role.equals("asha", true) && findNavController().currentDestination?.id == R.id.allBenFragment) {
                        findNavController().navigate(
                            AllBenFragmentDirections.actionAllBenFragmentToNewBenRegFragment(
                                hhId = hhId,
                                benId = 0,
                                relToHeadId = HelperUtil.getFemaleRelationId(relToHeadId),
                                selectedBenId = benId,
                                isAddSpouse = 1,

                                gender = 2

                            )
                        )
                    }
                },
                clickedHusbandBen = {
                        item, hhId, benId, relToHeadId ->

                    if (prefDao.getLoggedInUser()?.role.equals("asha", true) && findNavController().currentDestination?.id == R.id.allBenFragment) {
                        findNavController().navigate(
                            AllBenFragmentDirections.actionAllBenFragmentToNewBenRegFragment(
                                hhId = hhId,
                                benId = 0,
                                relToHeadId = HelperUtil.getMaleRelationId(relToHeadId),
                                selectedBenId = benId,
                                isAddSpouse = 1,
                                gender = 1

                            )
                        )
                    }
                },
                clickedChildben = {
                        item, hhId, benId, relToHeadId ->

                    if (prefDao.getLoggedInUser()?.role.equals("asha", true) && findNavController().currentDestination?.id == R.id.allBenFragment) {
                        findNavController().navigate(
                            AllBenFragmentDirections.actionAllBenFragmentToNewChildAsBenRegistrationFragment(
                                hhId = hhId,
                                benId = 0,
                                relToHeadId = relToHeadId,
                                selectedBenId = benId,
                                isAddSpouse = 0,
                                gender = 0

                            )
                        )
                    }

                },

                {item,hhid->
                },
                { item,benId, hhId ->
                    checkAndGenerateABHA(benId)
                },
                {item, benId, hhId , isViewMode, isIFA->
                    if (findNavController().currentDestination?.id != R.id.allBenFragment) return@BenClickListener
                        if (isIFA){
                            findNavController().navigate(
                                AllBenFragmentDirections.actionAllBenFragmentToBenIfaFormFragment(
                                    hhId = hhId,
                                    benId = benId,
                                    isViewMode = isViewMode,
                                )
                            )
                        }else{

                            showEyeSurgeryBottomSheet(benId, hhId,item.benFullName, item.gender, item.age)
                        }

                },
                {
                    try {
                        val callIntent = Intent(Intent.ACTION_CALL)
                        callIntent.setData(Uri.parse("tel:${it.mobileNo}"))
                        startActivity(callIntent)
                    } catch (e: Exception) {
                        e.printStackTrace()
                        activity?.let {
                            (it as? HomeActivity)?.askForPermissions()
                        }
                        Toast.makeText(requireContext(), "Please allow permissions first", Toast.LENGTH_SHORT).show()
                    }
                },{

                },
                { item ->
                    if (findNavController().currentDestination?.id != R.id.allBenFragment) return@BenClickListener
                    if (item.hasDpdpConsent) {
                        findNavController().navigate(
                            R.id.consentPreferencesFragment,
                            Bundle().apply {
                                putLong("beneficiaryId", item.benId)
                                putString("beneficiaryName", item.benFullName)
                            }
                        )
                    } else {
                        findNavController().navigate(
                            R.id.consentCaptureFragment,
                            Bundle().apply {
                                putLong("beneficiaryId", item.benId)
                                if (isMinorForConsent(item.ageUnit, item.ageInt)) {
                                    putBoolean(ConsentCaptureViewModel.ARG_GUARDIAN_ONLY, true)
                                    if (item.hhId > 0L && item.relToHeadId > 0) {
                                        putLong(ConsentCaptureViewModel.ARG_GUARDIAN_HH_ID, item.hhId)
                                        putInt(ConsentCaptureViewModel.ARG_REL_TO_HEAD_ID, item.relToHeadId - 1)
                                    }
                                }
                            }
                        )
                    }
                }

                ),
            showBeneficiaries = true,
            showRegistrationDate = true,
            showSyncIcon = true,
            showAbha = true,
            showCall = true,
            pref = prefDao,
            context = requireActivity()
        )
        binding.rvAny.adapter = benAdapter
        binding.rvAny.setHasFixedSize(true)
        binding.rvAny.setItemViewCacheSize(20)
        (binding.rvAny.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager)?.apply {
            initialPrefetchItemCount = 10
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.benList.collectLatest {
                benAdapter.submitData(it)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            benAdapter.loadStateFlow.collectLatest { loadStates ->
                val isEmpty = loadStates.refresh is LoadState.NotLoading && benAdapter.itemCount == 0
                binding.flEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.childCounts.collectLatest { countMap ->
                benAdapter.submitChildCounts(countMap)
            }
        }

        binding.btnNextPage.setOnClickListener {
            if (isNonHousehold) {
                findNavController().navigate(R.id.action_allBenFragment_to_nonHouseholdLivingFragment)
            } else {
                findNavController().navigate(AllHouseholdFragmentDirections.actionAllHouseholdFragmentToNewHouseholdFragment())
            }
        }
        binding.ibSearch.visibility = View.VISIBLE
        binding.ibSearch.setOnClickListener { sttContract.launch(Unit) }
        val searchTextWatcher = object : TextWatcher {
            override fun beforeTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {

            }

            override fun onTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {

            }

            override fun afterTextChanged(p0: Editable?) {
                viewModel.filterText(p0?.toString() ?: "")
            }

        }
        binding.searchView.setOnFocusChangeListener { searchView, b ->
            if (b)
                (searchView as EditText).addTextChangedListener(searchTextWatcher)
            else
                (searchView as EditText).removeTextChangedListener(searchTextWatcher)

        }

        viewModel.abha.observe(viewLifecycleOwner) {
            it.let {
                if (it != null) {
                    abhaDisclaimer.setMessage(it)
                    abhaDisclaimer.show()
                }
            }
        }

        viewModel.benRegId.observe(viewLifecycleOwner) {
            if (it != null) {
                val intent = Intent(requireActivity(), AbhaIdActivity::class.java)
                intent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                intent.putExtra("benId", viewModel.benId.value)
                intent.putExtra("benRegId", it)
                requireActivity().startActivity(intent)
                viewModel.resetBenRegId()
            }

        }

        viewModelEyeSurgery.benIdList.observe(viewLifecycleOwner) { benIds ->
            if (benIds.isNotEmpty()) {
                benAdapter.submitBenIds(benIds)
            }
        }
    }

    private fun checkAndGenerateABHA(benId: Long) {
        lifecycleScope.launch {
            if (viewModel.getBenFromId(benId) == 0L) {
                androidx.appcompat.app.AlertDialog.Builder(requireContext())
                    .setTitle(getString(R.string.str_alert))
                    .setMessage(getString(R.string.str_pls_wait_for_the_record_to_sync_and_try_again))
                    .setCancelable(false)
                    .setPositiveButton(getString(R.string.ok)) { dialog, _ -> dialog.dismiss() }
                    .show()
            } else {
                viewModel.fetchAbha(benId)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        activity?.let {
            if (prefDao.getLoggedInUser()?.role.equals(RoleConstants.ROLE_ASHA_SUPERVISOR, true)) {
                (it as SupervisorActivity).updateActionBar(
                    R.drawable.ic__ben,
                    title = if (args.source == 1) {
                        getString(R.string.icon_title_abhas)
                    } else if (args.source == 2) {
                        getString(R.string.icon_title_rchs)
                    } else {
                        if (args.source == 5) getString(R.string.non_households_title) else getString(R.string.icon_title_ben)
                    }
                )
            } else {
                (it as HomeActivity).updateActionBar(
                    R.drawable.ic__ben,
                    title = if (args.source == 1) {
                        getString(R.string.icon_title_abhas)
                    } else if (args.source == 2) {
                        getString(R.string.icon_title_rchs)
                    } else if (args.source == 5) {
                        getString(R.string.non_households_title)
                    } else {
                        getString(R.string.icon_title_ben)
                    }
                )
            }
        }
    }

    private fun showEyeSurgeryBottomSheet(benId: Long, hhId: Long, benName: String, gender: String, age: String) {
        val bottomSheet = EyeSurgeryBottomSheetFragment.newInstance(benId, hhId, benName, gender, age)
        bottomSheet.setNavigationCallback(object : EyeSurgeryBottomSheetFragment.NavigationCallback {
            override fun navigateToEyeSurgeryForm(
                benId: Long, hhId: Long, eyeSide: String, isViewMode: Boolean,
                formDataJson: String?, recordId: Int, benName: String, gender: String, age: String
            ) {
                findNavController().navigate(
                    AllBenFragmentDirections.actionAllBenFragmentToEyeSurgeryFormFragment(
                        benId = benId, hhId = hhId, eyeSide = eyeSide,
                        isViewMode = isViewMode, formDataJson = formDataJson,
                        recordId = recordId, benName = benName, gender = gender, age = age
                    )
                )
            }
        })
        bottomSheet.show(childFragmentManager, "EyeSurgeryBottomSheet")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding?.rvAny?.adapter = null
        _binding = null
    }
}
