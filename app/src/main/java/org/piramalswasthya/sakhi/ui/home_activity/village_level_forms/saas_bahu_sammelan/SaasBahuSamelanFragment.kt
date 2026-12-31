package org.piramalswasthya.sakhi.ui.home_activity.village_level_forms.saas_bahu_sammelan

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.FormInputAdapter
import org.piramalswasthya.sakhi.databinding.FragmentSaasBahuSamelanBinding
import org.piramalswasthya.sakhi.model.FormElement
import org.piramalswasthya.sakhi.ui.checkFileSize
import org.piramalswasthya.sakhi.utils.HelperUtil.getMimeFromUri
import org.piramalswasthya.sakhi.utils.HelperUtil.showFileLoadedMessage
import org.piramalswasthya.sakhi.utils.HelperUtil.showImageLoadedMessage
import org.piramalswasthya.sakhi.utils.UploadSourceDialog
import org.piramalswasthya.sakhi.utils.createCameraPhotoUri
import org.piramalswasthya.sakhi.work.WorkerUtils
import timber.log.Timber


@AndroidEntryPoint
class SaasBahuSamelanFragment : Fragment() {

    private var _binding: FragmentSaasBahuSamelanBinding? = null
    private val binding: FragmentSaasBahuSamelanBinding
        get() = _binding!!

    private val viewModel: SaasBahuSamelanViewModel by viewModels()
    private var lastFileFormId: Int = -1

    private lateinit var formAdapter: FormInputAdapter

    private val selectedFiles = mutableListOf<Uri>()


    private var cameraPhotoUri: Uri? = null

    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val uri = cameraPhotoUri
            // No size check: the photo is compressed when it is uploaded.
            if (success && uri != null) {
                viewModel.setUploadUriFor(lastFileFormId, uri)
                showImageLoadedMessage(requireContext())
                (binding.form.rvInputForm.adapter as? FormInputAdapter)?.notifyDataSetChanged()
            }
        }

    private fun setupUploadSourceListener() {
        childFragmentManager.setFragmentResultListener(
            UploadSourceDialog.REQUEST_KEY, viewLifecycleOwner
        ) { _, bundle ->
            when (bundle.getString(UploadSourceDialog.RESULT_SOURCE)) {
                UploadSourceDialog.SOURCE_CAMERA -> openCamera()
                UploadSourceDialog.SOURCE_GALLERY -> showFileChooser("image/jpeg", "image/png")
                UploadSourceDialog.SOURCE_DOCUMENT -> showFileChooser("application/pdf")
            }
        }
    }

    private fun openCamera() {
        try {
            val uri = createCameraPhotoUri(requireContext())
            cameraPhotoUri = uri
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            Timber.e(e, "Could not open the camera")
            Toast.makeText(
                requireContext(), "Unable to open camera", Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun showFileChooser(vararg mimeTypes: String) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, 1010)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1010 && resultCode == Activity.RESULT_OK) {
            data?.data?.let { uri ->
                try {
                    requireContext().contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {}

                val mime = requireContext().contentResolver.getType(uri) ?: getMimeFromUri(uri)
                val allowed = setOf("image/jpeg", "image/png", "application/pdf")
                if (!allowed.contains(mime)) {
                    Toast.makeText(requireContext(), "Only JPEG, PNG, PDF allowed", Toast.LENGTH_LONG).show()
                    return
                }

                if (checkFileSize(uri, requireContext())) {
                    Toast.makeText(requireContext(), getString(R.string.file_size), Toast.LENGTH_LONG).show()
                    return
                }
                viewModel.setUploadUriFor(lastFileFormId, uri)
                if (mime.contains("/pdf")) {
                    showFileLoadedMessage(requireContext())

                } else {
                    showImageLoadedMessage(requireContext())

                }
                (binding.form.rvInputForm.adapter as? FormInputAdapter)?.notifyDataSetChanged()
            }
        }
    }


    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSaasBahuSamelanBinding.inflate(layoutInflater, container, false)
        return binding.root

    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupUploadSourceListener()


        viewModel.recordExists.observe(viewLifecycleOwner) { notIt ->
            notIt?.let { recordExists ->
                binding.btnSubmit.visibility = if (recordExists) View.GONE else View.VISIBLE
                formAdapter = FormInputAdapter(
                    formValueListener = FormInputAdapter.FormValueListener { formId, index ->
                        viewModel.updateListOnValueChanged(formId, index)
                    },
                    selectImageClickListener = FormInputAdapter.SelectUploadImageClickListener { formId ->
                        lastFileFormId = formId
                        // showFileChooser()
                        UploadSourceDialog.newInstance()
                            .show(childFragmentManager, "UploadSourceDialog")
                    },
                    isEnabled = !recordExists,
                    viewDocumentListner = FormInputAdapter.ViewDocumentOnClick { formId ->
                        val element = (binding.form.rvInputForm.adapter as? FormInputAdapter)
                            ?.currentList?.firstOrNull { it.id == formId }

                        element?.value?.let { uriStr ->
                            val uri = Uri.parse(uriStr)
                            val mime =
                                requireContext().contentResolver.getType(uri) ?: getMimeFromUri(uri)
                            try {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, mime)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                startActivity(intent)
                            } catch (e: Exception) {
                                Toast.makeText(requireContext(), "Issue No Image Found", Toast.LENGTH_SHORT)
                                    .show()
                            }
                        }
                    },
                    fileList = selectedFiles
                )
                binding.form.rvInputForm.adapter = formAdapter
                lifecycleScope.launch {
                    viewModel.formList.collect {
                        if (it.isNotEmpty())

                            formAdapter.submitList(it)

                    }
                }
            }
        }

        viewModel.state.observe(viewLifecycleOwner) { state ->
            when (state!!) {
                SaasBahuSamelanViewModel.State.SAVE_SUCCESS -> {
                    Toast.makeText(
                        context,
                        resources.getString(R.string.save_successful),
                        Toast.LENGTH_LONG
                    ).show()
                    WorkerUtils.triggerAmritPushWorker(requireContext())
                    findNavController().navigateUp()
                    viewModel.resetState()
                }

                SaasBahuSamelanViewModel.State.SAVE_FAILED -> {
                    Toast.makeText(
                        context,
                        resources.getString(R.string.something_wend_wong_contact_testing),
                        Toast.LENGTH_LONG
                    ).show()
                }

                else -> {}
            }
        }


        binding.btnSubmit.setOnClickListener {
            submitSaasBahuSammelanForm(formAdapter)
        }
    }

    private fun submitSaasBahuSammelanForm(formAdapter: FormInputAdapter) {

        viewLifecycleOwner.lifecycleScope.launch {
            if (validateBeforeSubmit(formAdapter.currentList)) {
                viewModel.saveForm()
            }
        }
    }


    private fun validateBeforeSubmit(list: List<FormElement>): Boolean {
        var valid = true
        val date = list.firstOrNull { it.id == 1 }
        val place = list.firstOrNull { it.id == 2 }
        val participants = list.firstOrNull { it.id == 3 }

        if (date?.value.isNullOrEmpty()) { date?.errorText = getString(R.string.form_input_empty_error); valid = false }
        if (place?.value.isNullOrEmpty()) { place?.errorText = getString(R.string.form_input_empty_error); valid = false }
        if (participants?.value.isNullOrEmpty()) { participants?.errorText = getString(R.string.form_input_empty_error); valid = false }

//        val uploads = list.filter { it.id in 10..14 }
//        val uploadCount = uploads.count { !it.value.isNullOrEmpty() }
//        if (uploadCount < 2) {
//            uploads.forEach { if (it.value.isNullOrEmpty()) it.errorText = getString(R.string.form_input_empty_error) }
//            valid = false
//        } else {
//            uploads.forEach { it.errorText = null }
//        }

        if (!valid) {
            (binding.form.rvInputForm.adapter as? FormInputAdapter)?.notifyDataSetChanged()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.alert))
                .setMessage("Please fill all mandatory fields before submitting.")
                .setPositiveButton(R.string.ok, null)
                .show()
        }
        return valid
    }


}