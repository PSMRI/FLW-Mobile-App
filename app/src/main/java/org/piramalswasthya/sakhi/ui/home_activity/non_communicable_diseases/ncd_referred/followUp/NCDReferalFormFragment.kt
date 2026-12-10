package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.followUp

import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.LinearLayoutManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.dynamicAdapter.FormRendererAdapter
import org.piramalswasthya.sakhi.configuration.dynamicDataSet.FormField
import org.piramalswasthya.sakhi.databinding.FragmentNcdReferalFollowUpFormBinding
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.NcdFollowUpRules
import org.piramalswasthya.sakhi.ui.home_activity.disease_control.general_checkup.form.GeneralCheckupFormViewModel
import org.piramalswasthya.sakhi.utils.Log
import org.piramalswasthya.sakhi.utils.dynamicFormConstants.FormConstants
import org.piramalswasthya.sakhi.utils.dynamicFiledValidator.FieldValidator
import org.piramalswasthya.sakhi.work.WorkerUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.collections.map

@AndroidEntryPoint
class NCDReferalFormFragment : Fragment() {

    private val args: NCDReferalFormFragmentArgs by navArgs()
    private val viewModel: NCDReferalFormViewModel by viewModels()

    private var benId = -1L
    private var hhId = -1L
    private var referReason = ""

    private lateinit var formAdapter: FormRendererAdapter
    private lateinit var followUpAdapter: VisitFollowUpAdapter

    private var currentImageField: FormField? = null
    private var tempCameraUri: Uri? = null


    private var _binding: FragmentNcdReferalFollowUpFormBinding? = null
    private val binding get() = _binding!!

    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let {
                val sizeInMB = requireContext().getFileSizeInMB(it)
                val maxSize = (currentImageField?.validation?.maxSizeMB ?: 5).toDouble()

                if (sizeInMB != null && sizeInMB > maxSize) {
                    currentImageField?.errorMessage =
                        currentImageField?.validation?.errorMessage
                            ?: "Image must be less than ${maxSize.toInt()}MB"
                    formAdapter.notifyDataSetChanged()
                    return@let
                }

                currentImageField?.apply {
                    value = it.toString()
                    errorMessage = null
                    viewModel.updateFieldValue(fieldId, value)
                }
                formAdapter.updateFields(viewModel.getVisibleFields())
                formAdapter.notifyDataSetChanged()
            }
        }

    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            if (success && tempCameraUri != null) {
                val sizeInMB = requireContext().getFileSizeInMB(tempCameraUri!!)
                val maxSize = (currentImageField?.validation?.maxSizeMB ?: 5).toDouble()

                if (sizeInMB != null && sizeInMB > maxSize) {
                    currentImageField?.errorMessage =
                        currentImageField?.validation?.errorMessage
                            ?: "Image must be less than ${maxSize.toInt()}MB"
                    formAdapter.notifyDataSetChanged()
                    return@registerForActivityResult
                }

                currentImageField?.apply {
                    value = tempCameraUri.toString()
                    errorMessage = null
                    viewModel.updateFieldValue(fieldId, value)
                }
                formAdapter.updateFields(viewModel.getVisibleFields())
                formAdapter.notifyDataSetChanged()
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNcdReferalFollowUpFormBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        benId = args.benId
        hhId = args.hhId
        referReason = args.referReason

        // FLW-1281: NCD labels in the current language (the cached server schema may be in another one)
        if (viewModel.isNcdForm) viewModel.ncdText = buildNcdText()

        setupFormRecyclerView()
        setupFollowUpTable()
        setupFabEdit()
        setupSaveButton()
        observeSchema()

        lifecycleScope.launch {
            viewModel.loadFormSchema(benId)
        }
    }

    private fun setupFormRecyclerView() {
        formAdapter = FormRendererAdapter(
            mutableListOf(),
            isViewOnly = viewModel.isViewMode,
            onValueChanged = { field, value ->

                if (value == "pick_image") {
                    currentImageField = field
                    showImagePickerDialog()
                    return@FormRendererAdapter
                }

                field.value = value
                field.errorMessage = null
                viewModel.updateFieldValue(field.fieldId, value)
                val pos = viewModel.getVisibleFields().indexOfFirst { it.fieldId == field.fieldId }
                if (pos >= 0) {
                    binding.recyclerView
                        .findViewHolderForAdapterPosition(pos)
                        ?.itemView
                        ?.findViewWithTag<android.view.View>("field_error_tv")
                        ?.visibility = android.view.View.GONE
                }
            },
            formId = when {
                viewModel.isGcForm -> FormConstants.GC_REFERRAL_FOLLOW_UP
                viewModel.isTbForm -> FormConstants.Tb_Referral_Follow_Up
//                else -> null
                // FLW-1281: NCD follow-up (Normal disables the other statuses, date bounds, NCD Card label)
                else -> FormConstants.CDTF_001
            }
        )

        binding.recyclerView.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = formAdapter
        }
    }
    private fun setupFollowUpTable() {
        val table = binding.includeBottleTable



        followUpAdapter = VisitFollowUpAdapter()
        table.rvFollowups.layoutManager = LinearLayoutManager(requireContext())
        table.rvFollowups.adapter = followUpAdapter

        lifecycleScope.launch {
            viewModel.visitHistory.collectLatest { history ->
                // FLW-1281: NCD visits are listed in the Follow up (n) sheet, not in the form
                if (viewModel.isNcdForm) {
                    table.root.isGone = true
                    binding.followupHeading.isGone = true
                    return@collectLatest
                }
                val followUpsOnly = history.filter { it.followUpNo >= 1 }

                table.root.isVisible = followUpsOnly.isNotEmpty()
                binding.followupHeading.isVisible=followUpsOnly.isNotEmpty()

                if (followUpsOnly.isNotEmpty()) {
                    val groupedList = followUpsOnly
                        .groupBy { it.visitNo }
                        .map { (visitNo, items) ->
                            val diagnosis = items.firstOrNull()?.diagnosisCodes ?: "-"
                            VisitItem(
                                visitHeader = "${getString(R.string.visit_tb)} - $visitNo ($diagnosis)",
                                followUps = items.map { item ->
                                    val date = item.followUpDate ?: item.treatmentStartDate
                                    "• ${getString(R.string.str_follow_up)} ${item.followUpNo} | $date"
                                }
                            )
                        }

                    followUpAdapter.submitList(groupedList)
                } else {
                    followUpAdapter.submitList(emptyList())
                }
            }
        }
    }
    private fun setupSaveButton() {
        binding.btnSave.setOnClickListener { handleFormSubmission() }
    }
    private var isSaving = false

    private fun handleFormSubmission() {
        // FLW-1281: one tap, one visit
        if (isSaving) return
        val currentSchema = viewModel.schema.value ?: return

        val updatedFields = formAdapter.getUpdatedFields()

        currentSchema.sections.forEach { section ->
            section.fields.forEach { schemaField ->
                if (!schemaField.visible) return@forEach
                updatedFields.find { it.fieldId == schemaField.fieldId }?.let { updated ->
                    schemaField.value = updated.value
                    val result = FieldValidator.validate(updated, null, context = requireContext())
                    updated.errorMessage = if (!result.isValid) result.errorMessage else null
                    schemaField.errorMessage = updated.errorMessage
                }
            }
        }

//        val followUpError = viewModel.getFollowUpDateErrorFromUI()
        // FLW-1281: the NCD form has its own date rules (getNcdErrors); the monthly rule no longer applies
        val followUpError = if (viewModel.isNcdForm) null else viewModel.getFollowUpDateErrorFromUI()
        viewModel.getNcdErrors().forEach { ncdError ->
            val message = getString(ncdError.resId, *ncdError.formatArgs.toTypedArray())
            currentSchema.sections.flatMap { it.fields }
                .find { it.fieldId == ncdError.fieldId }?.errorMessage = message
            updatedFields.find { it.fieldId == ncdError.fieldId }?.errorMessage = message
        }
        if (followUpError != null) {
            val errorMessage = getString(followUpError.resId, *followUpError.formatArgs.toTypedArray())
            currentSchema.sections.flatMap { it.fields }
                .find { it.fieldId == "follow_up_date" }?.let { schemaField ->
                    schemaField.errorMessage = errorMessage
                    updatedFields.find { it.fieldId == "follow_up_date" }?.errorMessage = errorMessage
                }
        }

        val copiedFields = updatedFields.map { updated ->
            val error = currentSchema.sections
                .flatMap { it.fields }
                .find { it.fieldId == updated.fieldId }
                ?.errorMessage
            updated.copy(errorMessage = error)
        }
        formAdapter.updateFields(copiedFields)
        formAdapter.notifyDataSetChanged()

        val firstErrorFieldId = currentSchema.sections
            .flatMap { it.fields }
            .firstOrNull { it.visible && !it.errorMessage.isNullOrBlank() }
            ?.fieldId
        val errorIndex = copiedFields.indexOfFirst { it.fieldId == firstErrorFieldId }
        if (errorIndex >= 0) binding.recyclerView.scrollToPosition(errorIndex)

        val hasErrors = currentSchema.sections.any { section ->
            section.fields.any { it.visible && !it.errorMessage.isNullOrBlank() }
        }
        if (hasErrors) return

        isSaving = true
        binding.btnSave.isEnabled = false
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    viewModel.saveFormResponses(benId, hhId)
                }
                WorkerUtils.triggerAmritPushWorker(requireContext())
                findNavController().popBackStack()
            } catch (_: Exception) {
                isSaving = false
                _binding?.btnSave?.isEnabled = true
            }
        }
    }

    private fun showImagePickerDialog() {
        val options = arrayOf(getString(R.string.take_photo), getString(R.string.choose_from_gallery))
        AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.select_image))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> launchCamera()
                    1 -> galleryLauncher.launch("image/*")
                }
            }
            .show()
    }


    private fun launchCamera() {
        val contentValues = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        }
        tempCameraUri = requireContext().contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        )
        cameraLauncher.launch(tempCameraUri)
    }
    private fun setupFabEdit() {
        binding.fabEdit.setOnClickListener {
            binding.fabEdit.isGone = true
            binding.btnSave.isVisible = true
            viewModel.enableFormEditing()
            formAdapter.setViewMode(false)
            formAdapter.updateFields(viewModel.getVisibleFields())
        }
    }

    private fun observeSchema() {
        lifecycleScope.launch {
            viewModel.schema.collectLatest { schema ->
                schema?.let {
                    if (viewModel.isReferralFollowUpForm) {
                        val visibleFields = viewModel.getVisibleFields()

                        binding.referredOnContainer.isVisible = true
                        args.referredDate.let {
                            val sdf = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
                            binding.tvReferredOnValue.text = sdf.format(Date(it))
                        }

                        formAdapter.updateFields(visibleFields)
                        binding.btnSave.isVisible = !viewModel.isViewMode && !viewModel.isTbFormAlreadyFilled
                        binding.fabEdit.isVisible = viewModel.isViewMode
                        binding.followupHeading.isGone = true
                        binding.includeBottleTable.root.isGone = true

                    } else {
                        val visibleFields = viewModel.getVisibleFields()
                        binding.referredOnContainer.isGone = true

                        visibleFields.forEach { f ->
                            if (f.fieldId == "visit_label") {
                                f.value = getString(R.string.visit_format, viewModel.visitNo)
                            }
                        }

                        formAdapter.updateFields(visibleFields)
//                        binding.btnSave.isVisible = !viewModel.isViewMode
//                        binding.fabEdit.isVisible = viewModel.isViewMode
                        // FLW-1281: a submitted visit is read-only; the edit (pencil) button is removed
                        binding.btnSave.isVisible = !viewModel.isNcdReadOnly
                        binding.fabEdit.isGone = true
                        binding.followupHeading.isGone = true
                        binding.includeBottleTable.root.isGone = true
                    }

                }
            }
        }
    }
    /** FLW-1281: localized labels for the NCD form; stored values stay English. */
    private fun buildNcdText() = NCDReferalFormViewModel.NcdText(
        statusLabel = getString(R.string.ncd_follow_up_status),
        statusOptionLabels = mapOf(
            NcdFollowUpRules.STATUS_HTN to getString(R.string.ncd_status_hypertension),
            NcdFollowUpRules.STATUS_DM to getString(R.string.ncd_status_diabetes),
            NcdFollowUpRules.STATUS_CANCER to getString(R.string.ncd_status_cancer),
            NcdFollowUpRules.STATUS_OTHER to getString(R.string.ncd_status_other),
            NcdFollowUpRules.STATUS_NORMAL to getString(R.string.ncd_status_normal)
        ),
        cancerTypeLabel = getString(R.string.ncd_type_of_cancer),
        cancerTypeOptionLabels = mapOf(
            "Oral" to getString(R.string.ncd_cancer_oral),
            "Cervical" to getString(R.string.ncd_cancer_cervical),
            "Breast" to getString(R.string.ncd_cancer_breast),
            "Other" to getString(R.string.ncd_cancer_other)
        ),
        ncdCardLabel = getString(R.string.ncd_card)
    )

    override fun onStart() {
        super.onStart()
        activity?.let {
            // A General Check-up referral (FLW-1229) is told apart by its reason prefix, since both
            // the HWC and the NCD referred lists open this screen.
            val isGeneralCheckup =
                args.referReason.startsWith(GeneralCheckupFormViewModel.REASON_PREFIX)
            (it as HomeActivity).updateActionBar(
                if (isGeneralCheckup) R.drawable.ic__general_op else R.drawable.ic__ncd_priority,
                getString(
                    when {
                        isGeneralCheckup -> R.string.gc_referral_follow_up_form
                        viewModel.isTbForm -> R.string.tb_suspected_form
                        else -> R.string.ncd_folloup_form
                    }
                )
            )
        }
    }
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }


}
fun Context.getFileSizeInMB(uri: Uri): Double? {
    return try {
        contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            val sizeInBytes = pfd.statSize
            if (sizeInBytes > 0) sizeInBytes / (1024.0 * 1024.0) else null
        }
    } catch (e: Exception) {
        null
    }
}
