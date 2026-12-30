package org.piramalswasthya.sakhi.ui.home_activity.all_household.household_members

import androidx.appcompat.app.AlertDialog
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import org.piramalswasthya.sakhi.helpers.isInternetAvailable
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.ui.home_activity.all_household.showAddMemberBlockedDialog
import org.piramalswasthya.sakhi.adapters.BenListAdapter
import org.piramalswasthya.sakhi.configuration.IconDataset
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.databinding.AlertNewBenBinding
import org.piramalswasthya.sakhi.databinding.FragmentHouseholdMembersBinding
import org.piramalswasthya.sakhi.model.BenBasicDomain
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.ui.abha_id_activity.AbhaIdActivity
import org.piramalswasthya.sakhi.ui.asha_supervisor.SupervisorActivity
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.utils.RoleConstants
import org.piramalswasthya.sakhi.utils.HelperUtil
import javax.inject.Inject
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.piramalswasthya.sakhi.BuildConfig
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.eye_surgery_registration.eyeBottomsheet.EyeSurgeryBottomSheetFragment
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.isMinorForConsent
import org.piramalswasthya.sakhi.ui.home_activity.consent.ConsentCaptureViewModel
import org.piramalswasthya.sakhi.utils.safeNavigate

@AndroidEntryPoint
class HouseholdMembersFragment : Fragment() {

    @Inject
    lateinit var prefDao: PreferenceDao

    private var _binding: FragmentHouseholdMembersBinding? = null
    private val binding: FragmentHouseholdMembersBinding
        get() = _binding!!

    private val viewModel: HouseholdMembersViewModel by viewModels()

    private var householdMembers: List<BenBasicDomain> = emptyList()
    private var relationMembers: List<BenRegCache> = emptyList()
    private var householdMembersLoaded = false

    private val isMitaninFlavor = BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    var showAbha = false
    private val abhaDisclaimer by lazy {
        AlertDialog.Builder(requireContext())
            .setTitle(resources.getString(R.string.beneficiary_abha_number))
            .setMessage("")
            .setPositiveButton(resources.getString(R.string.ok)) { dialog, _ -> dialog.dismiss() }
            .create()
    }

    private var addBenAlert: AlertDialog? = null

    private fun buildAddBenDialog() {
        val alertBinding = AlertNewBenBinding.inflate(layoutInflater, binding.root, false)
        alertBinding.btnOk.isEnabled = false

        setupGenderListener(alertBinding)
        setupRelationClickListener(alertBinding)

        val alert = createAddBenDialog(alertBinding)
        addBenAlert = alert

        setupButtonListeners(alertBinding, alert)
    }
    private fun setupGenderListener(binding: AlertNewBenBinding) {
        binding.btnOk.isEnabled = false

        binding.rgGender.setOnCheckedChangeListener { _, checkedId ->
            binding.btnOk.isEnabled = false

            val selectedGender = genderFromCheckedId(binding, checkedId)
            if (selectedGender == null) {
                binding.linearLayout4.visibility = View.GONE
                binding.actvRth.setAdapter(null)
                binding.actvRth.text = null
                return@setOnCheckedChangeListener
            }

            if (!householdMembersLoaded) {
                binding.linearLayout4.visibility = View.GONE
                binding.actvRth.setAdapter(null)
                binding.actvRth.text = null
                return@setOnCheckedChangeListener
            }

            binding.linearLayout4.visibility = View.VISIBLE
            binding.actvRth.text = null

            val relations = filterRelationsForMembers(
                selectedGender,
                baseRelationDropdownForMembers(selectedGender),
                computeHofContextForMembers()
            )

            applyRelationAdapterForMembers(binding, relations)
        }
    }
    private fun setupRelationClickListener(binding: AlertNewBenBinding) {
        binding.actvRth.setOnItemClickListener { _, _, _, _ ->
            binding.btnOk.isEnabled = true
        }
    }
    private fun createAddBenDialog(binding: AlertNewBenBinding): AlertDialog {
        return MaterialAlertDialogBuilder(requireContext())
            .setView(binding.root)
            .setOnCancelListener {
                binding.btnOk.isEnabled = false
                binding.rgGender.clearCheck()
                binding.linearLayout4.visibility = View.GONE
                binding.actvRth.text = null
                binding.actvRth.setAdapter(null)
            }
            .create()
    }
    private fun setupButtonListeners(
        binding: AlertNewBenBinding,
        alert: AlertDialog
    ) {

        binding.btnOk.setOnClickListener {

            val selectedRelation = binding.actvRth.text.toString()
            val sourceRelations = resources.getStringArray(R.array.nbr_relationship_to_head_src)
            val canonicalRelations = resources.getStringArray(R.array.nbr_relationship_to_head)
            val relationOptions = sourceRelations.toList() +
                canonicalRelations.filter { it !in sourceRelations }
            val relIndex = relationOptions.indexOf(selectedRelation)

            val gender = genderIntFromRadio(binding)

            if (relIndex < 0 || gender == 0) {
                if (relIndex < 0) {
                    binding.actvRth.error =
                        resources.getString(R.string.relation_with_hof)
                }
                return@setOnClickListener
            }

            findNavController().safeNavigate(
                HouseholdMembersFragmentDirections
                    .actionHouseholdMembersFragmentToNewBenRegFragment(
                        hhId = hhId,
                        relToHeadId = relIndex,
                        gender = gender
                    )
            )

            alert.cancel()
        }

        binding.btnCancel.setOnClickListener {
            alert.cancel()
        }
    }
    private fun genderFromCheckedId(binding: AlertNewBenBinding, checkedId: Int): Gender? {
        return when (checkedId) {
            binding.rbMale.id -> Gender.MALE
            binding.rbFemale.id -> Gender.FEMALE
            binding.rbTrans.id -> Gender.TRANSGENDER
            else -> null
        }
    }

    private fun genderIntFromRadio(binding: AlertNewBenBinding): Int {
        return when (binding.rgGender.checkedRadioButtonId) {
            binding.rbMale.id -> 1
            binding.rbFemale.id -> 2
            binding.rbTrans.id -> 3
            else -> 0
        }
    }

    private data class HofContextForMembers(
        val hof: BenRegCache?,
        val fatherRegistered: Boolean,
        val motherRegistered: Boolean,
        val wifeRegistered: Boolean,
        val husbandRegistered: Boolean,
        val spouseRegistered: Boolean,
        val unmarried: Boolean,
        val married: Boolean
    )

    private fun baseRelationDropdownForMembers(selectedGender: Gender?): List<String> {
        val arrayRes = when (selectedGender) {
            Gender.MALE -> R.array.nbr_relationship_to_head_male
            Gender.FEMALE -> R.array.nbr_relationship_to_head_female
            Gender.TRANSGENDER -> R.array.nbr_relationship_to_head_male
            else -> null
        }
        return arrayRes?.let { resources.getStringArray(it).toList() }.orEmpty()
    }

    private fun computeHofContextForMembers(): HofContextForMembers {
        val hof = relationMembers.firstOrNull { it.familyHeadRelationPosition == 19 }
        return HofContextForMembers(
            hof = hof,
            fatherRegistered = relationMembers.any { it.familyHeadRelationPosition == 2 },
            motherRegistered = relationMembers.any { it.familyHeadRelationPosition == 1 },
            wifeRegistered = relationMembers.any { it.familyHeadRelationPosition == 5 },
            husbandRegistered = relationMembers.any { it.familyHeadRelationPosition == 6 },
            spouseRegistered = hof?.isSpouseAdded == true,
            unmarried = hof?.genDetails?.maritalStatusId == 1,
            married = hof?.genDetails?.maritalStatusId == 2
        )
    }

    private fun filterRelationsForMembers(
        selectedGender: Gender?,
        baseList: List<String>,
        ctx: HofContextForMembers
    ): List<String> {
        if (!householdMembersLoaded) return emptyList()
        if (ctx.hof == null) return baseList

        val list = baseList.toMutableList()
        val common = resources.getStringArray(R.array.nbr_relationship_to_head)
        val unmarriedFilter =
            resources.getStringArray(R.array.nbr_relationship_to_head_unmarried_filter).toSet()

        if (ctx.fatherRegistered) list.remove(common[1])
        if (ctx.motherRegistered) list.remove(common[0])
        if (ctx.wifeRegistered) list.remove(common[4])
        if (ctx.husbandRegistered) list.remove(common[5])

        if (ctx.spouseRegistered) {
            when (ctx.hof.gender) {
                Gender.MALE -> list.remove(common[4])
                Gender.FEMALE -> list.remove(common[5])
                else -> Unit
            }
        }

        if (ctx.unmarried) {
            list.removeAll(unmarriedFilter)
        } else if (!ctx.married) {
            list.remove(common[5])
            list.remove(common[4])
        }

        if (ctx.hof.gender == Gender.MALE && selectedGender == Gender.MALE) {
            list.remove(common[5])
        }

        if (ctx.hof.gender == Gender.FEMALE && selectedGender == Gender.FEMALE) {
            list.remove(common[4])
            list.remove(common[18])
        }

        return list
    }

    private fun applyRelationAdapterForMembers(
        binding: AlertNewBenBinding,
        items: List<String>
    ) {
        binding.actvRth.setAdapter(
            ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, items)
        )
    }

    fun showSoftDeleteDialog(benBasicDomain: BenBasicDomain) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.str_delete_beneficiary))
            .setMessage("${getString(R.string.str_delete_household_msg)} ${benBasicDomain.benFullName}")
            .setPositiveButton(getString(R.string.yes)) { _, _ ->
                viewModel.deActivateBeneficiary(benBasicDomain)
            }
            .setNegativeButton(getString(R.string.no)) { d, _ -> d.dismiss() }
            .show()
    }

    private val hhId by lazy {
        HouseholdMembersFragmentArgs.fromBundle(requireArguments()).hhId
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHouseholdMembersBinding.inflate(inflater, container, false)
        return binding.root
    }
    private fun isAsha(): Boolean =
        prefDao.getLoggedInUser()?.role.equals(RoleConstants.ROLE_ASHA, true)
    private fun canProceed(item: BenBasicDomain): Boolean =
        isAsha() && !item.isDeactivate
    private inline fun routeBenFlow(
        item: BenBasicDomain,
        benId: Long,
        normalFlow: () -> Unit
    ){
        if (!canProceed(item)) return
        if (findNavController().currentDestination?.id != R.id.householdMembersFragment) return
        if (viewModel.isFromDisease == 0) normalFlow() else navigateToDiseaseForm(benId)
    }


    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        buildAddBenDialog()
        binding.btnNextPage.visibility = View.GONE
        binding.llSearch.visibility = View.GONE
        if (viewModel.isFromDisease == 1 && viewModel.diseaseType == IconDataset.Disease.MALARIA.toString()) {
            binding.switchButton.visibility = View.VISIBLE
            showAbha = false
        } else if(viewModel.isFromDisease == 1) {
            binding.switchButton.visibility = View.GONE
            showAbha = false
        } else {
            binding.switchButton.visibility = View.GONE
            showAbha = true
        }
        binding.switchButton.text = if (binding.switchButton.isChecked) "ON" else "OFF"
        binding.switchButton.setOnCheckedChangeListener { _, isChecked ->
            binding.switchButton.text = if (isChecked) "ON" else "OFF"
        }

        binding.fabAddMember.visibility = if (prefDao.getLoggedInUser()?.role.equals(RoleConstants.ROLE_ASHA, true) && viewModel.isFromDisease == 0) {
            View.VISIBLE
        } else {
            View.GONE
        }
        binding.fabAddMember.isEnabled = false

        binding.fabAddMember.setOnClickListener {
            if (householdMembersLoaded) {
                viewLifecycleOwner.lifecycleScope.launch {
                    // FLW-1250: no new member in a full or Migrant Out household
                    val block = viewModel.getAddMemberBlock()
                    if (block != null) showAddMemberBlockedDialog(requireContext(), block)
                    else addBenAlert?.show()
                }
            }
        }

        if (isMitaninFlavor && binding.fabAddMember.visibility == View.VISIBLE) {
           // setupFabAddMemberInternetGate()
        }

        val benAdapter = BenListAdapter(
            clickListener = BenListAdapter.BenClickListener(
                { item, hhId, benId, relToHeadId ->
                    routeBenFlow(item, benId) {
                        findNavController().safeNavigate(
                            HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToNewBenRegFragment(
                                hhId = hhId,
                                benId = benId,
                                gender = 0,
                                isAddSpouse = 0,
                                relToHeadId = relToHeadId
                            )
                        )
                    }
                },
                clickedWifeBen = { item, hhId, benId, relToHeadId ->
                    if (canProceed(item)) {
                        findNavController().safeNavigate(
                            HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToNewBenRegFragment(
                                hhId = hhId,
                                benId = 0,
                                gender = 2,
                                selectedBenId = benId,
                                isAddSpouse = 1,
                                relToHeadId = HelperUtil.getFemaleRelationId(relToHeadId)
                            )
                        )
                    }

                },clickedHusbandBen = { item, hhId, benId, relToHeadId ->
                    if (canProceed(item)) {
                        findNavController().safeNavigate(
                            HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToNewBenRegFragment(
                                hhId = hhId,
                                benId = 0,
                                gender = 1,
                                selectedBenId = benId,
                                isAddSpouse = 1,
                                relToHeadId = HelperUtil.getMaleRelationId(relToHeadId)
                            )
                        )
                    }
                },
                clickedChildben = { item, hhId, benId, relToHeadId ->
                    if (canProceed(item)) {
                        findNavController().safeNavigate(
                            HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToNewChildAsBenRegistrationFragment(
                                hhId = hhId,
                                benId = 0,
                                gender = 0,
                                selectedBenId = benId,
                                isAddSpouse = 0,
                                relToHeadId = HelperUtil.getFemaleRelationId(relToHeadId)
                            )
                        )
                    }
                },
                { item, hhid->

                },
                { item, benId, hhId ->
                    if (canProceed(item)) checkAndGenerateABHA(benId)
                },
                { item,benId, hhId, isViewMode, isIFA ->
                    if (!isIFA && !item.isDeactivate) {
                        showEyeSurgeryBottomSheet(benId, hhId, item.benFullName, item.gender, item.age)
                    }
                    if (canProceed(item)) {
                        findNavController().safeNavigate(
                            HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToEyeSurgeryFormFragment(
                                hhId = hhId,
                                benId = benId,
                                isViewMode = isViewMode,
                            )
                        )
                    }
                },
                {
                    if(!it.isDeactivate){
                        try {
                            val callIntent = Intent(Intent.ACTION_CALL)
                            callIntent.setData(Uri.parse("tel:${it.mobileNo}"))
                            startActivity(callIntent)
                        } catch (e: Exception) {
                            e.printStackTrace()
                            activity?.let {
                                (it as HomeActivity).askForPermissions()
                            }
                            Toast.makeText(requireContext(),
                                getString(R.string.str_pls_allow_permissions), Toast.LENGTH_SHORT).show()
                        }
                    }

                },
                { it ->

                    viewLifecycleOwner.lifecycleScope.launch {
                        val isHof = viewModel.isHOF(it)
                        if (isHof) {
                            if (viewModel.canDeleteHoF(it.hhId)) {
                                showSoftDeleteDialog(it)
                            } else {
                                Toast.makeText(
                                    requireContext(),
                                    getString(R.string.str_hof_cant_delete),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } else {
                            showSoftDeleteDialog(it)
                        }
                    }
                },
                clickedConsent = { item ->
                    if (findNavController().currentDestination?.id != R.id.householdMembersFragment) return@BenClickListener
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
            showRegistrationDate = true,
            showSyncIcon = true,
            showAbha = showAbha,
            showCall = true,
            pref = prefDao,
            context = requireActivity(),
            isSoftDeleteEnabled = true
        )
        binding.rvAny.adapter = benAdapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {

            launch {
                    relationMembers = viewModel.getMembersForRelationFilter()
                    householdMembersLoaded = true
                    binding.fabAddMember.isEnabled = true
                }

                launch {
                    viewModel.benList.collect {
                        householdMembers = it
                    }
                }

                launch {
                    viewModel.benListWithChildren.collect {
                        if (it.isEmpty()) {
                            binding.flEmpty.visibility = View.VISIBLE
                        } else {
                            binding.flEmpty.visibility = View.GONE
                        }
                        benAdapter.submitList(it)
                    }
                }

            }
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
    }

    override fun onStart() {
        super.onStart()
        activity?.let {
            if (prefDao.getLoggedInUser()?.role.equals(RoleConstants.ROLE_ASHA_SUPERVISOR, true)) {
                (it as SupervisorActivity).updateActionBar(
                    R.drawable.ic__hh,
                    getString(R.string.household_members)
                )
            } else {
                (it as HomeActivity).updateActionBar(
                    R.drawable.ic__hh,
                    getString(R.string.household_members)
                )
            }
        }
    }

    private fun setupFabAddMemberInternetGate() {
        updateFabAddMemberState()
        val cm = ContextCompat.getSystemService(requireContext(), ConnectivityManager::class.java)
        connectivityManager = cm
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _binding?.root?.post { updateFabAddMemberState() }
            }

            override fun onLost(network: Network) {
                _binding?.root?.post { updateFabAddMemberState() }
            }
        }
        networkCallback = callback
        cm?.registerDefaultNetworkCallback(callback)
    }

    private fun updateFabAddMemberState() {
        val b = _binding ?: return
        val hasInternet = isInternetAvailable(requireContext())
        b.fabAddMember.isEnabled = hasInternet
        val tint = if (hasInternet) {
            com.google.android.material.color.MaterialColors.getColor(
                b.fabAddMember, com.google.android.material.R.attr.colorPrimary
            )
        } else {
            ContextCompat.getColor(requireContext(), R.color.md_theme_light_ongray)
        }
        b.fabAddMember.backgroundTintList = android.content.res.ColorStateList.valueOf(tint)
    }

    private fun checkAndGenerateABHA(benId: Long) {
        viewModel.fetchAbha(benId)
    }
    private fun navigateToDiseaseForm(benId: Long) {
        when (viewModel.diseaseType) {
            IconDataset.Disease.MALARIA.toString() -> {
                findNavController().safeNavigate(
                    HouseholdMembersFragmentDirections
                        .actionHouseholdMembersFragmentToMalariaFormFragment(
                            benId = benId
                        )
                )
            }

            IconDataset.Disease.KALA_AZAR.toString() -> {
                findNavController().safeNavigate(
                    HouseholdMembersFragmentDirections
                        .actionHouseholdMembersFragmentToKalaAzarFormFragment(
                            benId = benId
                        )
                )
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        networkCallback?.let { connectivityManager?.unregisterNetworkCallback(it) }
        networkCallback = null
        connectivityManager = null
        addBenAlert?.dismiss()
        addBenAlert = null
        householdMembersLoaded = false
        householdMembers = emptyList()
        relationMembers = emptyList()
        _binding = null
    }
    private fun showEyeSurgeryBottomSheet(benId: Long, hhId: Long, benName: String, gender: String, age: String) {
        val bottomSheet = EyeSurgeryBottomSheetFragment.newInstance(benId, hhId, benName, gender, age)
        bottomSheet.setNavigationCallback(object : EyeSurgeryBottomSheetFragment.NavigationCallback {
            override fun navigateToEyeSurgeryForm(
                benId: Long, hhId: Long, eyeSide: String, isViewMode: Boolean,
                formDataJson: String?, recordId: Int, benName: String, gender: String, age: String
            ) {
                findNavController().safeNavigate(
                    HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToEyeSurgeryFormFragment(
                        benId = benId, hhId = hhId, eyeSide = eyeSide,
                        isViewMode = isViewMode, formDataJson = formDataJson,
                        recordId = recordId, benName = benName, gender = gender, age = age
                    )
                )
            }
        })
        bottomSheet.show(childFragmentManager, "EyeSurgeryBottomSheet")
    }
}
