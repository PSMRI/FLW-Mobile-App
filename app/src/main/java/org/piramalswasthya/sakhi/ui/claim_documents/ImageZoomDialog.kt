package org.piramalswasthya.sakhi.ui.claim_documents

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.databinding.DialogImageZoomBinding
import java.io.File

class ImageZoomDialog : DialogFragment() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.FullScreenDialog)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val binding = DialogImageZoomBinding.inflate(inflater, container, false)
        binding.btnClose.setOnClickListener { dismiss() }
        Glide.with(this)
            .load(File(requireArguments().getString(ARG_PATH).orEmpty()))
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .override(MAX_IMAGE_SIZE)
            .fitCenter()
            .into(binding.ivZoom)
        return binding.root
    }

    companion object {
        const val TAG = "ImageZoomDialog"
        private const val ARG_PATH = "path"
        // Sharp enough to read a zoomed page without loading a full camera photo.
        private const val MAX_IMAGE_SIZE = 2048

        fun newInstance(path: String) = ImageZoomDialog().apply {
            arguments = bundleOf(ARG_PATH to path)
        }
    }
}
