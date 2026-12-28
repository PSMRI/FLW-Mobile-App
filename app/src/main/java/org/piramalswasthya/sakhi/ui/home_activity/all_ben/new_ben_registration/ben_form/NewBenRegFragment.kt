package org.piramalswasthya.sakhi.ui.home_activity.all_ben.new_ben_registration.ben_form

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import androidx.activity.OnBackPressedCallback
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.google.android.material.button.MaterialButton
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.sakhi.BuildConfig
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.ui.home_activity.all_household.showAddMemberBlockedDialog
import org.piramalswasthya.sakhi.adapters.FormInputAdapter
import org.piramalswasthya.sakhi.contracts.SpeechToTextContract
import org.piramalswasthya.sakhi.databinding.AlertConsentBinding
import org.piramalswasthya.sakhi.databinding.FragmentNewFormBinding
import org.piramalswasthya.sakhi.databinding.LayoutMediaOptionsBinding
import org.piramalswasthya.sakhi.databinding.LayoutViewMediaBinding
import org.piramalswasthya.sakhi.configuration.BenRegFormDataset
import org.piramalswasthya.sakhi.helpers.Konstants
import org.piramalswasthya.sakhi.helpers.isInternetAvailable
import org.piramalswasthya.sakhi.network.NetworkResult
import org.piramalswasthya.sakhi.model.BenBasicCache.Companion.getAgeFromDob
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.ui.abha_id_activity.AbhaIdActivity
import org.piramalswasthya.sakhi.ui.checkFileSize
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.ui.home_activity.consent.ConsentCaptureFragment
import org.piramalswasthya.sakhi.ui.home_activity.consent.ConsentCaptureViewModel
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.new_ben_registration.ben_form.NewBenRegViewModel.Companion.isOtpVerified
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.new_ben_registration.ben_form.NewBenRegViewModel.State
import org.piramalswasthya.sakhi.work.WorkerUtils
import timber.log.Timber
import java.io.File


private const val ABHA_ALREADY_EXISTS_CODE = 5001

@AndroidEntryPoint
class NewBenRegFragment : Fragment() {

    private var _binding: FragmentNewFormBinding? = null

    private val binding: FragmentNewFormBinding
        get() = _binding!!

    private val viewModel: NewBenRegViewModel by viewModels()

    private fun navigateBackFromRegistration() {
        val navController = findNavController()
        if (viewModel.hhId == 0L) {
            if (!navController.popBackStack(R.id.allBenFragment, false)) {
                navController.navigateUp()
            }
        } else {
            navController.navigateUp()
        }
    }

    private fun navigateToNonHouseholdList() {
        findNavController().navigate(
            R.id.allBenFragment,
            Bundle().apply { putInt("source", 5) },
            androidx.navigation.NavOptions.Builder()
                .setPopUpTo(R.id.allBenFragment, true)
                .build()
        )
    }

    private val isMitaninFlavor = BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)

    // The HoF has no in-form ABHA button (captured at household stage), so don't gate its Submit —
    // its details arrive prefilled via the hand-off, and manual entry must stay possible.
    private val gateSubmitOnAbhaFetch: Boolean
        get() = isMitaninFlavor && viewModel.benIdFromArgs == 0L && !viewModel.isHoF

    private var micClickedElementId: Int = -1
    private val sttContract = registerForActivityResult(SpeechToTextContract()) { value ->
        val formattedValue = value/*.substring(0,50)*/.uppercase()
        val listIndex =
            viewModel.updateValueByIdAndReturnListIndex(micClickedElementId, formattedValue)
        listIndex.takeIf { it >= 0 }?.let {
            _binding?.form?.rvInputForm?.adapter?.notifyItemChanged(it)
        }
    }

    private val requestLocationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { b ->
            if (b) {
                requestLocationPermission()
            } else navigateBackFromRegistration()
        }


    private var latestTmpUri: Uri? = null
    private var frontViewFileUri: Uri? = null
    private  var backViewFileUri: Uri? = null

    // Post-save spouse/child prompt; kept so repeatOnLifecycle restarts can't stack duplicates
    private var postSaveDialog: AlertDialog? = null


    var isFavClick = false

    var isValidOtp = false

    private val PICK_PDF_FILE = 1


    private val takePicture =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success: Boolean ->
            if (success) {
                val currentBinding = _binding ?: return@registerForActivityResult
                if(viewModel.getDocumentFormId() == 46) {
                    frontViewFileUri?.let { uri ->
                        viewModel.setImageUriToFormElement(uri)

                        currentBinding.form.rvInputForm.apply {
                            val adapter = this.adapter as FormInputAdapter
                            adapter.notifyItemChanged(0)
                        }
                        Timber.d("Image saved at @ $uri")
                    }
                } else if(viewModel.getDocumentFormId() == 47) {
                    backViewFileUri?.let { uri ->
                        viewModel.setImageUriToFormElement(uri)

                        currentBinding.form.rvInputForm.apply {
                            val adapter = this.adapter as FormInputAdapter
                            adapter.notifyItemChanged(0)
                        }
                        Timber.d("Image saved at @ $uri")
                    }
                } else {
                    latestTmpUri?.let { uri ->
                        viewModel.setImageUriToFormElement(uri)

                        currentBinding.form.rvInputForm.apply {
                            val adapter = this.adapter as FormInputAdapter
                            adapter.notifyItemChanged(0)
                        }
                        Timber.d("Image saved at @ $uri")
                    }
                }

            }
        }


    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val currentBinding = _binding ?: return
        if (requestCode == PICK_PDF_FILE && resultCode == Activity.RESULT_OK) {
            if(viewModel.getDocumentFormId() == 46) {
                data?.data?.let { pdfUri ->
                    if (checkFileSize(pdfUri,requireContext())) {
                        Toast.makeText(context, resources.getString(R.string.file_size), Toast.LENGTH_LONG).show()

                    } else {
                        frontViewFileUri = pdfUri
                        frontViewFileUri?.let { uri ->
                            viewModel.setImageUriToFormElement(uri)
                            currentBinding.form.rvInputForm.apply {
                                val adapter = this.adapter as FormInputAdapter
                                adapter.notifyDataSetChanged()
                            }
                        }

//                    updateImageRecord()
                    }
                }
            } else {
                data?.data?.let { pdfUri ->
                    if (checkFileSize(pdfUri,requireContext())) {
                        Toast.makeText(context, resources.getString(R.string.file_size), Toast.LENGTH_LONG).show()

                    } else {
                        backViewFileUri = pdfUri
                        backViewFileUri?.let { uri ->
                            viewModel.setImageUriToFormElement(uri)
                            currentBinding.form.rvInputForm.apply {
                                val adapter = this.adapter as FormInputAdapter
                                adapter.notifyDataSetChanged()
                            }
                        }

//                    updateImageRecord()
                    }
                }
            }

        }
    }
    private fun showAddSpouseAlert() {
        if (!isAdded || postSaveDialog?.isShowing == true) return
        val alertDialog = MaterialAlertDialogBuilder(requireContext()).setCancelable(false)

        // Setting Dialog Title
        alertDialog.setTitle(getString(R.string.add_spouse))

        // Setting Dialog Message
        alertDialog.setMessage(getString(
            R.string.would_you_like_to_add_spouse,
            viewModel.getBenName(),
            getString(if (viewModel.getBenGender() == Gender.MALE) R.string.str_wife else R.string.str_husband)
        ))

        // On pressing Settings button
        alertDialog.setPositiveButton(
            resources.getString(R.string.yes)
        ) { dialog, _ ->
            if (isAdded && findNavController().currentDestination?.id == R.id.newBenRegFragment) {
                val spouseGender = if (viewModel.getBenGender() == Gender.FEMALE) 1 else 2
                findNavController().navigate(
                    NewBenRegFragmentDirections.actionNewBenRegFragmentSelf(
                        hhId = viewModel.hhId,
                        gender = spouseGender,
                        relToHeadId = if (spouseGender == 1) 5 else 4
                    )
                )
            }
            dialog.dismiss()
        }

        // on pressing cancel button
        alertDialog.setNegativeButton(
            resources.getString(R.string.no)
        ) { dialog, _ ->
            try {
                navigateBackFromRegistration()
            } catch (e:Exception){
                dialog.cancel()
            }
            dialog.cancel()
        }
        postSaveDialog = alertDialog.show()
    }

    private fun showAddSChildAlert() {
        if (!isAdded || postSaveDialog?.isShowing == true) return
        val alertDialog = MaterialAlertDialogBuilder(requireContext()).setCancelable(false)

        // Setting Dialog Title
        alertDialog.setTitle(getString(R.string.add_children_title))

        // Setting Dialog Message
        alertDialog.setMessage(getString(R.string.would_you_like_to_add_children))

        // On pressing Settings button
        alertDialog.setPositiveButton(
            resources.getString(R.string.yes)
        ) { dialog, _ ->
            if (isAdded && findNavController().currentDestination?.id == R.id.newBenRegFragment) {
                val spouseGender = if (viewModel.getBenGender() == Gender.FEMALE) 1 else 2
                findNavController().navigate(
                    NewBenRegFragmentDirections.actionNewChildAsBenRegFragment(
                        hhId = viewModel.hhId,
                        benId = viewModel.benIdFromArgs,
                        gender = spouseGender,
                        selectedBenId = viewModel.SelectedbenIdFromArgs.takeIf { it != 0L } ?: viewModel.benIdFromArgs,
                        relToHeadId = viewModel.relToHeadId
                    )
                )
            }
            dialog.dismiss()
        }

        // on pressing cancel button
        alertDialog.setNegativeButton(
            resources.getString(R.string.no)
        ) { dialog, _ ->
            // Only pop this screen; a stale dialog must not pop whatever is on top now
            if (isAdded && findNavController().currentDestination?.id == R.id.newBenRegFragment) {
                try {
                    navigateBackFromRegistration()
                } catch (e:Exception){
                    dialog.cancel()
                }
            }
            dialog.cancel()
        }
        postSaveDialog = alertDialog.show()
    }

    private fun showSettingsAlert() {
        val alertDialog = MaterialAlertDialogBuilder(requireContext())

        // Setting Dialog Title
        alertDialog.setTitle(resources.getString(R.string.enable_gps))

        // Setting Dialog Message
        alertDialog.setMessage(resources.getString(R.string.gps_is_not_enabled_do_you_want_to_go_to_settings_menu))

        // On pressing Settings button
        alertDialog.setPositiveButton(
            resources.getString(R.string.settings)
        ) { _, _ ->
            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            startActivity(intent)
        }

        // on pressing cancel button
        alertDialog.setNegativeButton(
            resources.getString(R.string.cancel)
        ) { dialog, _ ->
            try {
                navigateBackFromRegistration()
            } catch (e:Exception) {
                dialog.cancel()
            }

            dialog.cancel()
        }
        alertDialog.show()
    }

    private fun showCreateNewAbhaDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setCancelable(false)
            .setTitle(getString(R.string.abha_not_created_title))
            .setMessage(getString(R.string.abha_not_created_message))
            .setPositiveButton(getString(R.string.yes_dialog)) { dialog, _ ->
                // Dialog can outlive the fragment; nav/activity calls throw once detached
                if (isAdded) {
                    findNavController().popBackStack(R.id.homeFragment, false)
                    startActivity(Intent(requireActivity(), AbhaIdActivity::class.java))
                }
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.no_dialog)) { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    private fun showLinkHouseholdDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.link_household)
            .setItems(arrayOf(getString(R.string.link_to_existing_household), getString(R.string.create_new_household))) { dialog, which ->
                dialog.dismiss()
                if (which == 0) showHouseholdPicker() else {
                    findNavController().navigate(R.id.newHouseholdFragment, Bundle().apply {
                        putLong("linkBenId", viewModel.benIdFromArgs)
                    })
                }
            }.show()
    }

    private fun showHouseholdPicker() {
        viewLifecycleOwner.lifecycleScope.launch {
            val households = viewModel.getLinkHouseholds()
            val labels = households.map {
                "Head: ${it.family?.familyHeadName.orEmpty()} (HH ID: ${it.householdId})"
            }.toMutableList()
            val container = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(32, 0, 32, 0)
            }
            val search = EditText(requireContext()).apply {
                hint = getString(R.string.search_household_hint)
                setSingleLine(true)
            }
            val list = ListView(requireContext())
            val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, labels)
            list.adapter = adapter
            container.addView(search)
            container.addView(list, LinearLayout.LayoutParams(-1, 420))
            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.select_household)
                .setView(container)
                .setNegativeButton(R.string.cancel, null)
                .create()
            search.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val query = s?.toString()?.trim()?.lowercase().orEmpty()
                    adapter.clear()
                    adapter.addAll(households.filter {
                        query.isBlank() || it.householdId.toString().contains(query) ||
                            it.family?.familyHeadName.orEmpty().lowercase().contains(query)
                    }.map { "Head: ${it.family?.familyHeadName.orEmpty()} (HH ID: ${it.householdId})" })
                    adapter.notifyDataSetChanged()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
            list.setOnItemClickListener { _, _, position, _ ->
                val selectedLabel = adapter.getItem(position) ?: return@setOnItemClickListener
                val selected = households.firstOrNull { selectedLabel.endsWith("${it.householdId})") } ?: return@setOnItemClickListener
                dialog.dismiss()
                showRelationshipPicker(selected.householdId)
            }
            dialog.show()
        }
    }

    private fun showRelationshipPicker(householdId: Long) {
        viewLifecycleOwner.lifecycleScope.launch {
            val ben = viewModel.getLinkBeneficiary() ?: return@launch
            val members = viewModel.getLinkHouseholdMembers(householdId)
            val hof = members.firstOrNull { it.familyHeadRelationPosition == 19 }
            val base = when (ben.gender) {
                Gender.FEMALE -> resources.getStringArray(R.array.nbr_relationship_to_head_female).toList()
                else -> resources.getStringArray(R.array.nbr_relationship_to_head_male).toList()
            }.toMutableList()
            // FLW-1289: synced position = index in (_src + canonical items not in _src) + 1, as in
            // BenRegFormDataset / the Add member dialogs. The canonical index alone is wrong after
            // Daughter in Law (Brother in Law, Stepson .. Step-granddaughter).
            val sourceRelations = resources.getStringArray(R.array.nbr_relationship_to_head_src)
            val relationOptions = sourceRelations.toList() +
                resources.getStringArray(R.array.nbr_relationship_to_head).filter { it !in sourceRelations }
            if (hof != null) {
                val common = resources.getStringArray(R.array.nbr_relationship_to_head)
                if (members.any { it.familyHeadRelationPosition == 2 }) base.remove(common[1])
                if (members.any { it.familyHeadRelationPosition == 1 }) base.remove(common[0])
                if (members.any { it.familyHeadRelationPosition == 5 }) base.remove(common[4])
                if (members.any { it.familyHeadRelationPosition == 6 }) base.remove(common[5])
                val hofHasSpouse = hof.isSpouseAdded || hof.genDetails?.maritalStatusId == 2 ||
                    !hof.genDetails?.spouseName.isNullOrBlank() ||
                    members.any { it.familyHeadRelationPosition == 5 || it.familyHeadRelationPosition == 6 }
                if (hofHasSpouse) {
                    when (hof.gender) {
                        Gender.MALE -> base.remove(common[4])
                        Gender.FEMALE -> base.remove(common[5])
                        else -> Unit
                    }
                }
                if (hof.genDetails?.maritalStatusId == 1) {
                    val unmarriedRelations = resources
                        .getStringArray(R.array.nbr_relationship_to_head_unmarried_filter)
                        .toSet()
                    val spouseRelation = when (hof.gender) {
                        Gender.FEMALE -> common[5]
                        Gender.MALE -> common[4]
                        else -> null
                    }
                    base.removeAll(spouseRelation?.let { unmarriedRelations - it } ?: unmarriedRelations)
                }
                if (hof.gender == Gender.MALE && ben.gender == Gender.MALE) base.remove(common[5])
                if (hof.gender == Gender.FEMALE && ben.gender == Gender.FEMALE) {
                    base.remove(common[4]); base.remove(common[18])
                }
                if (ben.dob > 0 && hof.dob > 0) {
                    val hofSpouse = members.firstOrNull {
                        it.familyHeadRelationPosition == 5 || it.familyHeadRelationPosition == 6
                    }
                    val hofAge = getAgeFromDob(hof.dob)
                    val memberAge = getAgeFromDob(ben.dob)
                    val hofAgeAtMarriage = hof.genDetails?.ageAtMarriage ?: 0
                    val spouseAgeAtMarriage = hofSpouse?.genDetails?.ageAtMarriage
                    base.removeAll {
                        val relationPosition = relationOptions.indexOf(it) + 1
                        !BenRegFormDataset.isRelationAgeEligible(
                            relationPosition = relationPosition,
                            memberAge = memberAge,
                            hofAge = hofAge,
                            spouseAge = hofSpouse?.dob?.takeIf { dob -> dob > 0 }?.let { getAgeFromDob(it) },
                            hofAgeAtMarriage = hofAgeAtMarriage,
                            spouseAgeAtMarriage = spouseAgeAtMarriage,
                        )
                    }
                }
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.select_relationship_to_hof)
                .setItems(base.toTypedArray()) { dialog, which ->
                    val relation = base[which]
                    val position = relationOptions.indexOf(relation) + 1
                    viewLifecycleOwner.lifecycleScope.launch {
                        viewModel.linkToHousehold(householdId, relation, position)
                        Toast.makeText(requireContext(), R.string.beneficiary_linked_successfully, Toast.LENGTH_SHORT).show()
                        navigateToNonHouseholdList()
                    }
                    dialog.dismiss()
                }.setNegativeButton(R.string.cancel, null).show()
        }
    }

    private val consentAlert by lazy {
        val alertBinding = AlertConsentBinding.inflate(layoutInflater, binding.root, false)
        alertBinding.textView4.text = resources.getString(R.string.consent_alert_title)

        alertBinding.scrollableText.text = if (isMitaninFlavor){
            resources.getString(R.string.mitanin_consent_text)
        }else{
            resources.getString(R.string.consent_text)
        }
        val alertDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(alertBinding.root)
            .setCancelable(false)
            .create()
        alertBinding.scrollableText.movementMethod = android.text.method.ScrollingMovementMethod()
        alertBinding.scrollableText.setOnClickListener {
            alertBinding.checkBox.isChecked = !alertBinding.checkBox.isChecked
        }
        alertBinding.btnNegative.setOnClickListener {
            alertDialog.dismiss()
            try {
                navigateBackFromRegistration()
            }catch (e:Exception){
                alertDialog.dismiss()
            }

        }
        alertBinding.btnPositive.setOnClickListener {
            if (alertBinding.checkBox.isChecked) {
                viewModel.setConsentAgreed()
                //requestLocationPermission()
                alertDialog.dismiss()
            } else
                Toast.makeText(
                    context,
                    resources.getString(R.string.please_tick_the_checkbox),
                    Toast.LENGTH_SHORT
                ).show()
        }
        alertDialog
    }


    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNewFormBinding.inflate(layoutInflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (viewModel.hhId == 0L) {
            requireActivity().onBackPressedDispatcher.addCallback(
                viewLifecycleOwner,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        navigateBackFromRegistration()
                    }
                }
            )
        }
        binding.cvPatientInformation.visibility = View.GONE

        val isMitanin = BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)

       // if (gateSubmitOnAbhaFetch) setSubmitEnabled(false)

        viewModel.abhaUserDetails.observe(viewLifecycleOwner) { result ->
            when (result) {
                is NetworkResult.Success -> {
                    val member = result.data.firstOrNull { it.hasUsableData() }
                    if (isMitanin && member != null) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            viewModel.prefillFromAyushmanCard(member)
                            (_binding?.form?.rvInputForm?.adapter as? FormInputAdapter)
                                ?.notifyDataSetChanged()
                          //  if (gateSubmitOnAbhaFetch) setSubmitEnabled(true)
                        }
                    } else {
                        Toast.makeText(
                            requireContext(),
                            getString(R.string.abha_no_valid_details),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    viewModel.clearAbhaUserDetails()
                }

                is NetworkResult.Error -> {
                    if (result.code == ABHA_ALREADY_EXISTS_CODE) {
                        showCreateNewAbhaDialog()
                    } else {
                        val errorMessage = result.message.takeIf { it.isNotBlank() }
                            ?: getString(R.string.abha_no_valid_details)

                        Toast.makeText(requireContext(), errorMessage, Toast.LENGTH_LONG).show()
                    }
                    viewModel.clearAbhaUserDetails()
                }

                NetworkResult.NetworkError -> {
                    Toast.makeText(
                        requireContext(),
                        getString(R.string.network_error),
                        Toast.LENGTH_SHORT
                    ).show()
                    viewModel.clearAbhaUserDetails()
                }

                null -> Unit
            }
        }
        binding.btnSubmit.setOnClickListener {
           // submitBenForm()
            if (validateCurrentPage()) {
                if (gateOnDpdpConsent()) showPreview()
            }
        }
        binding.btnLinkHousehold.setOnClickListener { showLinkHouseholdDialog() }

        viewModel.isDeath.observe(viewLifecycleOwner) { isDeath ->
            binding.fabEdit.visibility = if (isDeath) View.GONE else View.VISIBLE
        }
        viewModel.recordExists.observe(viewLifecycleOwner) { notIt ->
            notIt?.let { recordExists ->
                binding.fabEdit.visibility = if (recordExists) View.VISIBLE else View.GONE
                binding.btnSubmit.visibility = if (recordExists) View.GONE else View.VISIBLE
                binding.btnLinkHousehold.visibility =
                    if (!recordExists && viewModel.hhId == 0L && viewModel.benIdFromArgs != 0L) {
                        View.VISIBLE
                    } else View.GONE
                val adapter =
                    FormInputAdapter(imageClickListener = FormInputAdapter.ImageClickListener {
                        viewModel.setCurrentImageFormId(it)
                        takeImage()
                    }, formValueListener = FormInputAdapter.FormValueListener { formId, index ->
                        when (index) {
                            Konstants.micClickIndex -> {
                                micClickedElementId = formId
                                sttContract.launch(Unit)
                            }

                            else -> {
                                viewModel.updateListOnValueChanged(formId, index)
                                hardCodedListUpdate(formId)
                            }
                        }

                    },
                        sendOtpClickListener = FormInputAdapter.SendOtpClickListener{ clickedFormId, button, timerInsec, tilEditText, isEnabled, position, otpField ->
                        if (clickedFormId == viewModel.dataset.getAbhaSubmitBtnId()) {
                            val abhaId = viewModel.dataset.getAbhaCardInput().orEmpty()
                            if (abhaId.isEmpty()) {
                                Toast.makeText(
                                    requireContext(),
                                    getString(R.string.enter_abha_id_ayushman_card_number),
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                viewModel.getUserDetailsByAyushmanAbhaCardNo(abhaId)
                            }
                            return@SendOtpClickListener
                        }
                       var tempContactNo = ""
                        lifecycleScope.launch {
                            viewModel.formList.collect {
                              tempContactNo = it[viewModel.getIndexofTempraryNumber()].value.toString()
                            }
                        }
                        if (button.text == "Resend OTP") {
                            viewModel.resendOtp(tempContactNo)
                        } else if (button.text == "Send OTP") {
                            viewModel.sentOtp(tempContactNo)
                        }

                        button.isEnabled = !isEnabled
                        startTimer(timerInsec,button,position)
                        tilEditText.visibility = View.VISIBLE
                        otpField.addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {
                                /*
                              * Currently not in use
                              *
                              * */
                            }

                            override fun onTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {
                                /*
                                * Currently not in use
                                *
                                * */

                            }

                            override fun afterTextChanged(s: Editable?) {
                                try {
                                    isValidOtp = (s != null) && (s.length == 6)
                                    if (isValidOtp && isInternetAvailable(binding.root.context)) {

                                        viewModel.validateOtp(tempContactNo,s.toString().toInt(),requireActivity(),otpField,button,timerInsec)

                                    }

                                } catch (e:Exception) {
                                    Timber.d("Called here! $e")
                                }


                            }

                        })
                    },
                        selectImageClickListener  = FormInputAdapter.SelectUploadImageClickListener {
                            isFavClick = false
                            if (!BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)) {
                                viewModel.setCurrentDocumentFormId(it)
                                chooseOptions()
                                Toast.makeText(requireContext(),it.toString(),Toast.LENGTH_LONG).show()
                            }

                        },
                        viewDocumentListner = FormInputAdapter.ViewDocumentOnClick {
                            if (recordExists) {
                                viewDocuments(it)
                            } else {
                                if (isFavClick) {
                                    viewDocuments(it)
                                } else {
                                        if (it == 46) {
                                            frontViewFileUri?.let {
                                                if (it.toString().contains("document")) {
                                                    displayPdf(it)
                                                } else {
                                                    viewImage(it)
                                                }

                                            }
                                        } else {
                                            backViewFileUri?.let {
                                                if (it.toString().contains("document")) {
                                                    displayPdf(it)
                                                } else {
                                                    viewImage(it)
                                                }

                                            }
                                        }
                                }
                            }
                        },
                            isEnabled = !recordExists,

                    )
                binding.form.rvInputForm.adapter = adapter
                viewLifecycleOwner.lifecycleScope.launch {
                    viewModel.formList.collect {
                        Timber.d("Collecting $it")
                        if (it.isNotEmpty())
                            adapter.submitList(it)
                    }
                }
                viewModel.listUpdateState.observe(viewLifecycleOwner) { state ->
                    if (state is NewBenRegViewModel.ListUpdateState.Updated &&
                        (state.formElementId == 50 || state.formElementId == 54)
                    ) {
                        adapter.notifyDataSetChanged()
                    }
                }
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        viewModel.setUpPage()
                    }
                }
            }
        }



        viewModel.addMemberBlock.observe(viewLifecycleOwner) { block ->
            block ?: return@observe
            showAddMemberBlockedDialog(requireContext(), block) {
                if (isAdded) findNavController().navigateUp()
            }
        }

        viewModel.state.observe(viewLifecycleOwner) { state ->
            when (state!!) {
                State.IDLE -> {
                    /*
                              * Currently not in use
                              *
                              * */
                }

                State.SAVING -> {
                    binding.llContent.visibility = View.GONE
                    binding.pbForm.visibility = View.VISIBLE
                }

                State.SAVE_SUCCESS -> {
                    binding.llContent.visibility = View.VISIBLE
                    binding.pbForm.visibility = View.GONE
                    Toast.makeText(
                        context,
                        resources.getString(R.string.save_successful),
                        Toast.LENGTH_LONG
                    ).show()
                    WorkerUtils.triggerAmritPushWorker(requireContext())

                    lifecycleScope.launch {
                        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {

                            // FLW-1250: household full / Migrant Out -> no "add spouse/child" prompt
                            if (!viewModel.canAddMoreMembers()) {
                                navigateBackFromRegistration()
                                return@repeatOnLifecycle
                            }

                            if (viewModel.isHoFMarried() && !viewModel.isBenMarried) {
                                showAddSpouseAlert()
                                return@repeatOnLifecycle
                            }

                            val isAddingChildren = viewModel.dataset.isAddingChildren.first()
                                  if (isAddingChildren) {
                                          showAddSChildAlert()
                                  } else {
                                         navigateBackFromRegistration()
                                     }
                        }
                    }


                }

                State.SAVE_FAILED -> {
                    Toast.makeText(
                        context,
                        resources.getString(R.string.something_wend_wong_contact_testing),
                        Toast.LENGTH_LONG
                    ).show()
                    binding.llContent.visibility = View.VISIBLE
                    binding.pbForm.visibility = View.GONE
                }

                State.CONSENT_REQUIRED -> {
                    binding.llContent.visibility = View.VISIBLE
                    binding.pbForm.visibility = View.GONE
                    Toast.makeText(requireContext(), R.string.dpdp_registration_consent_required, Toast.LENGTH_LONG).show()
                    gateOnDpdpConsent()
                }
            }
        }

        binding.fabEdit.setOnClickListener {
            viewModel.setRecordExist(false)
            isFavClick = true
        }
    }

    /**
     * Opens consent capture before the final save for a new beneficiary.
     */
    private fun gateOnDpdpConsent(): Boolean {
        if (!viewModel.requiresDpdpConsent || viewModel.dpdpConsentId != null) return true
        if (viewModel.dpdpConsentRequested) return false
        viewModel.dpdpConsentRequested = true
        findNavController().navigate(
            R.id.action_newBenRegFragment_to_consentCaptureFragment,
            bundleOf(
                ConsentCaptureViewModel.ARG_GUARDIAN_HH_ID to viewModel.hhId,
                ConsentCaptureViewModel.ARG_REL_TO_HEAD_ID to viewModel.relToHeadId
            )
        )
        return false
    }

    private fun viewDocuments(it: Int) {
        if (it == 46) {
            viewLifecycleOwner.lifecycleScope.launch {
                viewModel.formList.collect{
                    val value = it.get(viewModel.getIndexOfBirthCertificateFront()).value
                    if (value.isNullOrBlank()) return@collect
                    if (value.contains("document")) {
                        displayPdf(value.toUri())
                    } else {
                        viewImage(value.toUri())
                    }
                }
            }
        } else {
            viewLifecycleOwner.lifecycleScope.launch {
                viewModel.formList.collect{
                    val value = it.get(viewModel.getIndexOfBirthCertificateBack()).value
                    if (value.isNullOrBlank()) return@collect
                    if (value.contains("document")) {
                        displayPdf(value.toUri())
                    } else {
                        viewImage(value.toUri())
                    }
                }
            }
        }

    }

    private fun hardCodedListUpdate(formId: Int) {
        // Picker dialogs (age/date) can deliver their value after the view is destroyed; the
        // ViewModel already has the new value, there is just no list left to refresh.
        val binding = _binding ?: return
        binding.form.rvInputForm.adapter?.apply {
            when (formId) {
                1008 -> {
                    notifyDataSetChanged()

                }
                1012 -> {
                    val value = viewModel.dataset.ageAtMarriage.value ?: ""
                    if (value.length >= 2) {
                        notifyDataSetChanged()
                    }
                }

                1013 -> {
                    notifyItemChanged(viewModel.getIndexOfAgeAtMarriage())
                }

                8 -> {
                    notifyItemChanged(viewModel.getIndexOfAgeAtMarriage())
                    notifyItemChanged(5)
                    notifyItemChanged(6)
                }

                7 -> {
                    notifyItemChanged(4)
                    notifyItemChanged(viewModel.getIndexOfAgeAtMarriage())
                }

                5 -> {

                    notifyItemChanged(4)
                    notifyItemChanged(5)

                }

                9 -> notifyDataSetChanged()

                115 -> notifyDataSetChanged()


                12 -> notifyDataSetChanged()
            }
        }
    }

    private fun takeImage() {
        lifecycleScope.launchWhenStarted {
            getTmpFileUri().let { uri ->
                if (viewModel.getDocumentFormId() == 46) {
                    frontViewFileUri = uri
                    takePicture.launch(frontViewFileUri)
                } else if (viewModel.getDocumentFormId() == 47) {
                    backViewFileUri = uri
                    takePicture.launch(backViewFileUri)
                } else {
                    latestTmpUri = uri
                    takePicture.launch(latestTmpUri)
                }

            }
        }
    }

    private fun viewImage(imageUri: Uri) {
        val viewImageBinding = LayoutViewMediaBinding.inflate(layoutInflater, binding.root, false)
        val alertDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(viewImageBinding.root)
            .setCancelable(true)
            .create()
        Glide.with(this).load(Uri.parse(imageUri.toString())).placeholder(R.drawable.ic_person)
            .into(viewImageBinding.viewImage)
        viewImageBinding.btnClose.setOnClickListener {
            alertDialog.dismiss()
        }
        alertDialog.show()
    }


    private fun displayPdf(pdfUri: Uri) {

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(pdfUri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) // Grant permission to read the file
        }
        startActivity(Intent.createChooser(intent, "Open PDF with"))

    }
    private fun getTmpFileUri(): Uri {
        val tmpFile =
            File.createTempFile(Konstants.tempBenImagePrefix, null, requireActivity().cacheDir)
                .apply {
                    createNewFile()
//                deleteOnExit()
                }
        return FileProvider.getUriForFile(
            requireContext(),
            "${BuildConfig.APPLICATION_ID}.provider",
            tmpFile
        )
    }

    private fun showPreview() {
        // run in lifecycleScope since viewModel.getFormPreviewData() is suspend
        lifecycleScope.launch {
            val previewItems = try {
                viewModel.getFormPreviewData()
            } catch (e: Exception) {
                // fallback: show toast and perform direct submit
                Toast.makeText(requireContext(), getString(R.string.something_wend_wong_contact_testing), Toast.LENGTH_SHORT).show()
                return@launch
            }

            val sheet = PreviewBottomSheet()
            sheet.setData(previewItems)
            sheet.setCallbacks(
                onEdit = { /* user wants to edit — do nothing, sheet already dismissed */ },
                onSubmit = {
                    // validate before saving (reuse your existing validateCurrentPage)
                    if (validateCurrentPage()) {
                        viewModel.saveForm()
                    } else {
                        // scroll to first invalid field is handled inside validateCurrentPage
                    }
                }
            )
            sheet.show(parentFragmentManager, "ben_preview_sheet")
        }
    }




    private fun setSubmitEnabled(enabled: Boolean) {
        val b = _binding ?: return
        b.btnSubmit.isEnabled = enabled
        val tint = if (enabled) {
            com.google.android.material.color.MaterialColors.getColor(
                b.btnSubmit, com.google.android.material.R.attr.colorPrimary
            )
        } else {
            ContextCompat.getColor(requireContext(), R.color.md_theme_light_ongray)
        }
        b.btnSubmit.backgroundTintList = android.content.res.ColorStateList.valueOf(tint)
    }

    private fun validateCurrentPage(): Boolean {
        val currentBinding = _binding ?: return false
        val result = currentBinding.form.rvInputForm.adapter?.let {
            (it as FormInputAdapter).validateInput(resources)
        }
        Timber.d("Validation : $result")
        return if (result == -1) true
        else {
            if (result != null) {
                currentBinding.form.rvInputForm.scrollToPosition(result)
            }
            false
        }
    }

    override fun onStart() {
        super.onStart()
    //    requestLocationPermission()
        activity?.let {
            (it as HomeActivity).updateActionBar(
                R.drawable.ic__ben,
                getString(
                    when {
                        viewModel.hhId == 0L -> R.string.beneficiary_registration
                        viewModel.isHoF -> R.string.title_new_ben_reg_hof
                        else -> R.string.title_new_ben_reg_non_hof
                    }
                )
            )
        }

        viewModel.recordExists.observe(viewLifecycleOwner) {
            // New beneficiaries give DPDP consent instead of the old dialog.
            if (!it && !viewModel.getIsConsentAgreed() && !viewModel.requiresDpdpConsent) consentAlert.show()
        }

    }

    override fun onResume() {
        super.onResume()
        if (viewModel.requiresDpdpConsent && viewModel.dpdpConsentId == null && !viewModel.dpdpConsentRequested) {
            // FLW-1250: a full or Migrant Out household shows its own message, so do not ask for consent
            viewLifecycleOwner.lifecycleScope.launch {
                if (viewModel.canAddMoreMembers() &&
                    findNavController().currentDestination?.id == R.id.newBenRegFragment
                ) gateOnDpdpConsent()
            }
        } else if (viewModel.dpdpConsentRequested) {
            val result = findNavController().currentBackStackEntry?.savedStateHandle
                ?.remove<String>(ConsentCaptureFragment.RESULT_CONSENT_ID)
            if (result != null) {
                viewModel.dpdpConsentId = result
                viewModel.dpdpConsentRequested = false
            } else {
                viewModel.dpdpConsentRequested = false
                findNavController().navigateUp()
            }
        }
    }

    private fun requestLocationPermission() {
        val locationManager =
            requireContext().getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val isGPSEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        if (ActivityCompat.checkSelfPermission(
                requireContext(), Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) requestLocationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        else if (!isGPSEnabled) showSettingsAlert()
    }

    override fun onDestroyView() {
        postSaveDialog?.dismiss()
        postSaveDialog = null
        super.onDestroyView()
        _binding = null
    }

    private var countdownTimers : HashMap<Int, CountDownTimer> = HashMap()

    private fun formatTimeInSeconds(millis: Long) : String {
        val seconds = millis / 1000
        return "${seconds} sec"
    }
    private fun startTimer(timerInSec: TextView, generateOtp: MaterialButton,position:Int) {
        viewModel.countDownTimer =  object : CountDownTimer(60000, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                timerInSec.visibility = View.VISIBLE
                timerInSec.text = formatTimeInSeconds(millisUntilFinished)
                if (isOtpVerified) {
                    timerInSec.visibility = View.INVISIBLE
                    countdownTimers.clear()
                }
            }
            override fun onFinish() {
                timerInSec.visibility = View.INVISIBLE
                timerInSec.text = ""
                generateOtp.isEnabled = true
                if (!isOtpVerified) {
                    generateOtp.text = timerInSec.resources.getString(R.string.resend_otp)

                }


            }
        }.start()

        countdownTimers[position] = viewModel.countDownTimer

    }

    private fun chooseOptions() {
        val alertBinding = LayoutMediaOptionsBinding.inflate(layoutInflater, binding.root, false)
        val alertDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(alertBinding.root)
            .setCancelable(true)
            .create()
        alertBinding.btnPdf.setOnClickListener {
            alertDialog.dismiss()
            selectPdf()
        }
        alertBinding.btnCamera.setOnClickListener {
            alertDialog.dismiss()
            takeImage()
        }
        alertBinding.btnGallery.setOnClickListener {
            alertDialog.dismiss()
            selectImage()
        }
        alertBinding.btnCancel.setOnClickListener {
            alertDialog.dismiss()
        }
        alertDialog.show()
    }

    private fun selectPdf() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        startActivityForResult(intent, PICK_PDF_FILE)
    }

    private fun selectImage() {
        val intent = Intent(Intent.ACTION_PICK).apply {
            type = "image/*"
        }
        startActivityForResult(intent, PICK_PDF_FILE)
    }
}
