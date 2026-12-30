package org.piramalswasthya.sakhi.ui.claim_documents

import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.model.ClaimDocument
import java.text.SimpleDateFormat
import java.util.Locale

/** What a claim row says about its proof documents. */
sealed class ClaimDocumentStatus {
    /** Not known (still loading, offline, older server) or the activity takes no document. */
    object Hidden : ClaimDocumentStatus()
    object NotUploaded : ClaimDocumentStatus()
    data class Available(val count: Int) : ClaimDocumentStatus()
}

/**
 * The server marks a claim not eligible when its activity needs a document and has none. An
 * eligible claim without documents either needs none, or is an old claim whose form photo was
 * never copied, so it must not be reported as "No document uploaded".
 */
fun claimDocumentStatus(documents: List<ClaimDocument>?, isEligible: Boolean?): ClaimDocumentStatus =
    when {
        documents == null -> ClaimDocumentStatus.Hidden
        documents.isNotEmpty() -> ClaimDocumentStatus.Available(documents.size)
        isEligible == false -> ClaimDocumentStatus.NotUploaded
        else -> ClaimDocumentStatus.Hidden
    }

/** Fills the document line and View button shared by the ASHA and reviewer claim rows. */
fun bindClaimDocuments(
    statusView: TextView,
    viewButton: View,
    status: ClaimDocumentStatus,
    onView: () -> Unit
) {
    statusView.isVisible = status != ClaimDocumentStatus.Hidden
    viewButton.isVisible = status is ClaimDocumentStatus.Available
    statusView.text = when (status) {
        is ClaimDocumentStatus.Available ->
            statusView.context.getString(R.string.claim_document_count, status.count)
        ClaimDocumentStatus.NotUploaded ->
            statusView.context.getString(R.string.no_document_uploaded)
        ClaimDocumentStatus.Hidden -> ""
    }
    viewButton.setOnClickListener { onView() }
}

/** Claim date for display, or an empty string when there is none. */
fun formatClaimDate(millis: Long): String =
    if (millis <= 0L) "" else SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(millis)
