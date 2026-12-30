package org.piramalswasthya.sakhi.ui.claim_documents

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.core.os.BundleCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.databinding.DialogClaimDocumentsBinding
import org.piramalswasthya.sakhi.databinding.ItemClaimDocumentBinding
import org.piramalswasthya.sakhi.model.ClaimDocument
import timber.log.Timber
import java.io.File

/** Read-only list of a claim's proof documents, for the ASHA and her reviewers (FLW-1311). */
class ClaimDocumentsDialog : BottomSheetDialogFragment() {

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val binding = DialogClaimDocumentsBinding.inflate(inflater, container, false)
        val args = requireArguments()
        val documents = BundleCompat
            .getParcelableArrayList(args, ARG_DOCUMENTS, ClaimDocument::class.java).orEmpty()

        val beneficiary = documents.firstNotNullOfOrNull { it.benName?.takeIf(String::isNotBlank) }
            ?: args.getString(ARG_BENEFICIARY).orEmpty()
        binding.tvBeneficiary.text = beneficiary
        binding.tvBeneficiary.isVisible = beneficiary.isNotBlank()

        val date = args.getString(ARG_DATE).orEmpty()
        binding.tvClaimDate.text = getString(R.string.claim_document_date, date)
        binding.tvClaimDate.isVisible = date.isNotBlank()

        binding.rvDocuments.adapter = DocumentAdapter(documents, ::open)
        binding.btnClose.setOnClickListener { dismiss() }
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    private fun open(document: ClaimDocument) {
        val path = document.filePath
        if (path == null || !File(path).exists()) {
            showMessage(R.string.claim_document_open_failed)
        } else if (!document.isImage) {
            openInOtherApp(File(path), document.mimeType)
        } else if (childFragmentManager.findFragmentByTag(ImageZoomDialog.TAG) == null) {
            ImageZoomDialog.newInstance(path).show(childFragmentManager, ImageZoomDialog.TAG)
        }
    }

    private fun openInOtherApp(file: File, mimeType: String?) {
        try {
            val uri = FileProvider.getUriForFile(
                requireContext(), "${requireContext().packageName}.provider", file
            )
            startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, mimeType)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (e: ActivityNotFoundException) {
            showMessage(R.string.claim_document_no_app)
        } catch (e: Exception) {
            Timber.e(e, "Claim document could not be opened")
            showMessage(R.string.claim_document_open_failed)
        }
    }

    private fun showMessage(@StringRes message: Int) =
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()

    private class DocumentAdapter(
        private val documents: List<ClaimDocument>,
        private val onClick: (ClaimDocument) -> Unit
    ) : RecyclerView.Adapter<DocumentAdapter.ViewHolder>() {

        class ViewHolder(val binding: ItemClaimDocumentBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ViewHolder(
            ItemClaimDocumentBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

        override fun getItemCount() = documents.size

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val document = documents[position]
            val binding = holder.binding
            val context = binding.root.context

            val number = context.getString(R.string.claim_document_number, position + 1)
            binding.tvTitle.text = if (document.uploaded) {
                "$number · ${context.getString(R.string.claim_document_uploaded_later)}"
            } else {
                number
            }
            binding.tvMessage.isVisible = document.filePath == null
            binding.tvMessage.setText(R.string.claim_document_open_failed)
            binding.ivPreview.isVisible = document.filePath != null

            if (document.isImage) {
                Glide.with(binding.ivPreview)
                    .load(File(document.filePath.orEmpty()))
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .error(R.drawable.ic_image)
                    .into(binding.ivPreview)
            } else {
                Glide.with(binding.ivPreview).clear(binding.ivPreview)
                binding.ivPreview.setImageResource(fileIcon(document.mimeType))
            }
            binding.root.setOnClickListener { onClick(document) }
        }

        private fun fileIcon(mimeType: String?): Int = when {
            mimeType == null -> R.drawable.ic_document_attach
            mimeType.contains("word") -> R.drawable.ic_word
            mimeType.contains("sheet") -> R.drawable.ic_excel
            else -> R.drawable.ic_document_attach
        }
    }

    companion object {
        private const val TAG = "ClaimDocumentsDialog"
        private const val ARG_DOCUMENTS = "documents"
        private const val ARG_BENEFICIARY = "beneficiary"
        private const val ARG_DATE = "date"

        fun show(
            fragmentManager: FragmentManager,
            documents: List<ClaimDocument>,
            beneficiary: String?,
            date: String
        ) {
            // A quick double tap must not open it twice.
            if (fragmentManager.isStateSaved || fragmentManager.findFragmentByTag(TAG) != null) return
            ClaimDocumentsDialog().apply {
                arguments = bundleOf(
                    ARG_DOCUMENTS to ArrayList(documents),
                    ARG_BENEFICIARY to beneficiary,
                    ARG_DATE to date
                )
            }.showNow(fragmentManager, TAG)
        }
    }
}
