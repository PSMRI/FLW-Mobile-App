package org.piramalswasthya.sakhi.utils

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Where the camera saves a new photo for a form. Not the cache folder: Android may clear that
 * before the form has synced.
 */
fun createCameraPhotoUri(context: Context): Uri = FileProvider.getUriForFile(
    context,
    "${context.packageName}.provider",
    File.createTempFile("FORM_PHOTO_", ".jpg", context.getExternalFilesDir(null))
)
