package org.piramalswasthya.sakhi.model

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class UploadResponse(
    val data: UploadData?,
    val statusCode: Int,
    val errorMessage: String,
    val status: String
)

@JsonClass(generateAdapter = true)
data class UploadData(
    // Sent by older servers only; FLW-1311 replies with the saved document details instead.
    val response: String? = null,
    val documentsSaved: Int? = null
)