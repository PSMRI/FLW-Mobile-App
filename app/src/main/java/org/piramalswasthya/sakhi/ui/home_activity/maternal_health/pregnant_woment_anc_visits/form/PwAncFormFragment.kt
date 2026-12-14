package org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pregnant_woment_anc_visits.form

import android.app.Activity
import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.bumptech.glide.Glide
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.BuildConfig
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.FormInputAdapterWithBgIcon
import org.piramalswasthya.sakhi.databinding.FragmentNewFormBinding
import org.piramalswasthya.sakhi.databinding.LayoutMediaOptionsBinding
import org.piramalswasthya.sakhi.databinding.LayoutViewMediaBinding
import org.piramalswasthya.sakhi.helpers.Konstants
import org.piramalswasthya.sakhi.ui.checkFileSize
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pnc.form.PncFormFragmentDirections
import org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pregnant_woment_anc_visits.form.PwAncFormViewModel.State
import org.piramalswasthya.sakhi.utils.Log
import org.piramalswasthya.sakhi.work.WorkerUtils
import timber.log.Timber
import java.io.File

@AndroidEntryPoint
class PwAncFormFragment : Fragment() {

    private var _binding: FragmentNewFormBinding? = null
    private val binding: FragmentNewFormBinding
        get() = _binding!!

    private val viewModel: PwAncFormViewModel by viewModels()

    companion object {
        var latestTmpUri: Uri? = null
        var backViewFileUri: Uri? = null    }

    private val PICK_PDF_FILE = 1



    private val takePicture =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success: Boolean ->
            if (success) {
                if(viewModel.getDocumentFormId() == 31) {
                    latestTmpUri?.let { uri ->
                        if (checkFileSize(uri,requireContext())) {
                            Toast.makeText(context, resources.getString(R.string.file_size), Toast.LENGTH_LONG).show()

                        } else {
                            viewModel.setImageUriToFormElement(uri)
                            binding.form.rvInputForm.apply {
                                // Null when the result lands while the activity is being re-created
                                // (list not bound yet); the value is in the ViewModel and renders then.
                                (this.adapter as? FormInputAdapterWithBgIcon)?.notifyDataSetChanged()
                            }
                        }

                    }
                } else {
                    backViewFileUri?.let { uri ->
                        if (checkFileSize(uri,requireContext())) {
                            Toast.makeText(context, resources.getString(R.string.file_size), Toast.LENGTH_LONG).show()

                        } else {
                            viewModel.setImageUriToFormElement(uri)
                            binding.form.rvInputForm.apply {
                                // Null when the result lands while the activity is being re-created
                                // (list not bound yet); the value is in the ViewModel and renders then.
                                (this.adapter as? FormInputAdapterWithBgIcon)?.notifyDataSetChanged()
                            }
                        }

                    }
                }

            }
        }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_PDF_FILE && resultCode == Activity.RESULT_OK) {
            if(viewModel.getDocumentFormId() == 31) {
                data?.data?.let { pdfUri ->
                    if (checkFileSize(pdfUri,requireContext())) {
                        Toast.makeText(context, resources.getString(R.string.file_size), Toast.LENGTH_LONG).show()

                    } else {
                        latestTmpUri = pdfUri
                        latestTmpUri?.let { uri ->
                            viewModel.setImageUriToFormElement(uri)
                            binding.form.rvInputForm.apply {
                                // Null when the result lands while the activity is being re-created
                                // (list not bound yet); the value is in the ViewModel and renders then.
                                (this.adapter as? FormInputAdapterWithBgIcon)?.notifyDataSetChanged()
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
                            binding.form.rvInputForm.apply {
                                // Null when the result lands while the activity is being re-created
                                // (list not bound yet); the value is in the ViewModel and renders then.
                                (this.adapter as? FormInputAdapterWithBgIcon)?.notifyDataSetChanged()
                            }
                        }

//                    updateImageRecord()
                    }
                }
            }

        }
    }

    private fun displayPdf(pdfUri: Uri) {
        activity?.contentResolver?.takePersistableUriPermission(
            pdfUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(pdfUri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Open PDF with"))

    }

  private fun updateImageRecord() {
        viewModel.recordExists.observe(viewLifecycleOwner) { notIt ->
            notIt?.let { it ->
                submitAncForm()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNewFormBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewModel.recordExists.observe(viewLifecycleOwner) { notIt ->
            notIt?.let { recordExists ->
                binding.btnSubmit.visibility = if (recordExists) View.GONE else View.VISIBLE
                val adapter = FormInputAdapterWithBgIcon(
                    formValueListener = FormInputAdapterWithBgIcon.FormValueListener { formId, index ->
                        viewModel.updateListOnValueChanged(formId, index)
                        hardCodedListUpdate(formId)
                    }, isEnabled = !recordExists,
                    selectImageClickListener  = FormInputAdapterWithBgIcon.SelectUploadImageClickListener {
                        if (!BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)) {
                            viewModel.setCurrentDocumentFormId(it)
                            chooseOptions()
                        }
                    },
                    viewDocumentListner = FormInputAdapterWithBgIcon.ViewDocumentOnClick {
                        if (!recordExists) {
                            if (it == 31) {
                                latestTmpUri?.let {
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

                        } else {
                            val formId = it
                            lifecycleScope.launch {
                                viewModel.formList.collect{
                                    if (formId == 31) {
                                        it.get(viewModel.getIndexOfMCPCardFront()).value.let {
                                            if (it.toString().contains("document")) {
                                                displayPdf(it!!.toUri())
                                            } else {
                                                viewImage(it!!.toUri())
                                            }
                                        }
                                    } else {
                                        it.get(viewModel.getIndexOfMCPCardBack()).value.let {
                                            if (it.toString().contains("document")) {
                                                displayPdf(it!!.toUri())
                                            } else {
                                                viewImage(it!!.toUri())
                                            }
                                        }
                                    }

                                }
                            }

                        }

                    }
                )
                binding.form.rvInputForm.adapter = adapter
                binding.form.rvInputForm.itemAnimator = null
                lifecycleScope.launch {
                    viewModel.formList.collect {
                        if (it.isNotEmpty())

                            adapter.submitList(it)

                    }
                }
            }
        }
        viewModel.benName.observe(viewLifecycleOwner) {
            binding.tvBenName.text = it
        }
        viewModel.benAgeGender.observe(viewLifecycleOwner) {
            binding.tvAgeGender.text = it
        }
        // FLW-1254: ANC header - LMP, EDD and last TD date
        binding.llPatientInformation2.visibility = View.VISIBLE
        binding.llBenPwrTrackingDetails1.visibility = View.GONE
        binding.llBenPwrTrackingDetails2.visibility = View.GONE
        binding.llWeeksOfPreg.visibility = View.GONE
        binding.llLastTd.visibility = View.VISIBLE
        val notAvailable = resources.getString(R.string.str_not_available)
        // FLW-1254: default to "Not available"; the observers below only fire when a value exists
        binding.lmp.text = notAvailable
        binding.edd.text = notAvailable
        binding.lastTd.text = notAvailable
        viewModel.benLmp.observe(viewLifecycleOwner) {
            binding.lmp.text = it ?: notAvailable
        }
        viewModel.benEdd.observe(viewLifecycleOwner) {
            binding.edd.text = it ?: notAvailable
        }
        viewModel.lastTdDate.observe(viewLifecycleOwner) {
            binding.lastTd.text = it ?: notAvailable
        }
        binding.btnSubmit.setOnClickListener {
            submitAncForm()
        }
        binding.fabEdit.setOnClickListener {
            binding.fabEdit.visibility = View.GONE
            viewModel.setRecordExist(false)
        }
        viewModel.state.observe(viewLifecycleOwner) { state ->
            when (state) {
                is  State.IDLE -> Unit
                is  State.SAVING -> toggleLoading(true)
                is  State.SAVE_SUCCESS -> handleSaveSuccess(state.shouldNavigateToMdsr)
                is  State.SAVE_FAILED -> handleSaveFailed()
            }
        }

        if (viewModel.lastItemClick) binding.fabEdit.visibility = View.VISIBLE else View.GONE



    }

    private fun toggleLoading(isLoading: Boolean) {
        binding.llContent.visibility = if (isLoading) View.GONE else View.VISIBLE
        binding.pbForm.visibility = if (isLoading) View.VISIBLE else View.GONE
    }

    private fun handleSaveSuccess(shouldNavigateToMdsr: Boolean) {
        toggleLoading(false)
        WorkerUtils.triggerAmritPushWorker(requireContext())
        if (shouldNavigateToMdsr) navigateToMdsr()
        else findNavController().navigateUp()
    }

    private fun handleSaveFailed() {
        toggleLoading(false)
    }

//    private fun navigateToMdsr() {
//        viewModel.hhID.let {
//            val action = PwAncFormFragmentDirections.actionPwAncFormFragmentToMdsrObjectFragment(
//                hhId = it.toLong(), benId = viewModel.benId
//            )
//            findNavController().navigate(action)
//        }
//    }

    private fun navigateToMdsr() {
        val hhIdString = viewModel.hhID

        val hhId = hhIdString?.toLongOrNull()
        if (hhId == null) {
            Log.e("PwAncForm", "Invalid hhID: $hhIdString")
            return
        }

        val action =
            PwAncFormFragmentDirections
                .actionPwAncFormFragmentToMdsrObjectFragment(
                    hhId = hhId,
                    benId = viewModel.benId
                )

        findNavController().navigate(action)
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

    private fun submitAncForm() {
        if (validateCurrentPage()) {
            viewModel.saveForm()
        }
    }

    private fun validateCurrentPage(): Boolean {
        val result = binding.form.rvInputForm.adapter?.let {
            (it as FormInputAdapterWithBgIcon).validateInput(resources)
        }
        Timber.d("Validation : $result")
        return if (result == -1) true
        else {
            if (result != null) {
                binding.form.rvInputForm.scrollToPosition(result)
            }
            false
        }
    }

    private fun hardCodedListUpdate(formId: Int) {
        binding.form.rvInputForm.adapter?.apply {
            when (formId) {
                1 -> {
                    notifyDataSetChanged()
//                    notifyItemChanged(viewModel.getIndexOfWeeksOfPregnancy())
//                    notifyItemChanged(viewModel.getIndexOfWeeksOfPregnancy() + 1)
                }

                16 -> {
                    notifyItemChanged(viewModel.getIndexOfTTBooster())
                }

                18 -> {
                    notifyItemChanged(viewModel.getIndexOfTT1())
                    notifyItemChanged(viewModel.getIndexOfTT2())

                }
            }
        }
    }



    private fun takeImage() {
        lifecycleScope.launchWhenStarted {
            getTmpFileUri().let { uri ->
                if(viewModel.getDocumentFormId() == 31) {
                    latestTmpUri = uri
                    if (checkFileSize(uri,requireContext())) {
                        Toast.makeText(context, resources.getString(R.string.file_size), Toast.LENGTH_LONG).show()
                    } else {
                        takePicture.launch(latestTmpUri)
                    }
                } else {
                    backViewFileUri = uri
                    if (checkFileSize(uri,requireContext())) {
                        Toast.makeText(context, resources.getString(R.string.file_size), Toast.LENGTH_LONG).show()
                    } else {
                        takePicture.launch(backViewFileUri)
                    }
                }


            }
        }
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

    override fun onStart() {
        super.onStart()
        activity?.let {
            (it as HomeActivity).updateActionBar(
                R.drawable.ic__anc_visit,
                getString(R.string.anc_visit)
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        _binding = null
    }



}