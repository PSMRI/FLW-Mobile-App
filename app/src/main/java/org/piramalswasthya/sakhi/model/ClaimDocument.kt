package org.piramalswasthya.sakhi.model

import android.os.Parcelable
import com.google.gson.annotations.SerializedName
import kotlinx.parcelize.Parcelize

/**
 * One proof document of an incentive claim (FLW-1311). The file itself is kept in the app cache,
 * so a list of claims never holds the images in memory.
 */
@Parcelize
data class ClaimDocument(
    val id: Long,
    /** True when the ASHA added it from the incentive screen, false when it came with the form. */
    val uploaded: Boolean,
    val benName: String?,
    /** Null when the content could not be read (damaged, unknown type or a server path). */
    val filePath: String?,
    val mimeType: String?
) : Parcelable {
    val isImage: Boolean get() = filePath != null && mimeType?.startsWith("image/") == true
}

/** The part of an incentive claim that carries its proof documents. */
data class ClaimWithDocuments(
    @SerializedName("id") val id: Long,
    /** Null when the server does not send documents, which is not the same as having none. */
    @SerializedName("documents") val documents: List<ClaimDocument>?
)
