package org.piramalswasthya.sakhi.repositories

import android.content.Context
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import org.piramalswasthya.sakhi.model.ClaimDocument
import org.piramalswasthya.sakhi.model.ClaimWithDocuments
import org.piramalswasthya.sakhi.network.AmritApiService
import org.piramalswasthya.sakhi.ui.asha_supervisor.supervisor.incentiveVerification.viewModel.BeneficiaryRecordUI
import org.piramalswasthya.sakhi.ui.asha_supervisor.supervisor.incentiveVerification.viewModel.ClaimedIncentiveUI
import org.piramalswasthya.sakhi.utils.DocumentTypeDetector
import retrofit2.Response
import timber.log.Timber
import java.io.EOFException
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Online claim lists with their proof documents, for the ASHA and for her reviewers (FLW-1311).
 * Each document is written to the app cache while the reply is read; only its path is kept.
 *
 * Not a singleton: every screen gets its own folder, so closing one never removes another's files.
 */
class IncentiveClaimRepo(
    private val apiService: AmritApiService,
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher
) {
    @Inject
    constructor(apiService: AmritApiService, @ApplicationContext context: Context) :
            this(apiService, context, Dispatchers.IO)

    private val documentsRoot get() = File(context.cacheDir, DOCUMENTS_DIR)
    private val folderName = UUID.randomUUID().toString()
    private val documentsDir get() = File(documentsRoot, folderName)

    private val claimGson: Gson by lazy {
        GsonBuilder()
            .registerTypeAdapter(ClaimDocument::class.java, ClaimDocumentReader(::saveToCache))
            .create()
    }

    /**
     * Claims of one activity in a month. Their documents are saved to the cache only when
     * [withDocuments] is set; otherwise the files are skipped while reading.
     */
    suspend fun getClaims(
        request: Map<String, Any>, withDocuments: Boolean
    ): IncentiveReply<BeneficiaryRecordUI> =
        read(BeneficiaryRecordUI::class.java, if (withDocuments) claimGson else Gson()) {
            if (withDocuments) deleteAbandonedDocuments()
            apiService.getActivityDetailRecords(request)
        }

    /** The same claims with their documents, which are saved to the cache. */
    suspend fun getClaimDocuments(request: Map<String, Any>): IncentiveReply<ClaimWithDocuments> =
        read(ClaimWithDocuments::class.java, claimGson) {
            deleteAbandonedDocuments()
            apiService.getActivityDetailRecords(request)
        }

    /** Activity-wise summary of an ASHA's claims in a month. */
    suspend fun getClaimedActivities(request: Map<String, Any>): IncentiveReply<ClaimedIncentiveUI> =
        read(ClaimedIncentiveUI::class.java, Gson()) {
            apiService.getClaimedIncentiveByUser(request)
        }

    /** The documents are patient data, so they are removed when the claim list is closed. */
    fun clearDocuments() {
        documentsDir.deleteRecursively()
    }

    /** Folders left behind when the app was killed before its screen could clean up. */
    private fun deleteAbandonedDocuments() {
        val oldest = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        documentsRoot.listFiles()
            ?.filter { it.name != folderName && it.lastModified() < oldest }
            ?.forEach { it.deleteRecursively() }
    }

    private suspend fun <T> read(
        itemType: Class<T>,
        gson: Gson,
        call: suspend () -> Response<ResponseBody>
    ): IncentiveReply<T> = withContext(ioDispatcher) {
        val response = call()
        if (!response.isSuccessful) throw IllegalStateException("Server error: ${response.code()}")
        val body = response.body() ?: throw IllegalStateException(EMPTY_RESPONSE)
        try {
            body.use { readIncentiveReply(it.charStream(), itemType, gson) }
        } catch (e: EOFException) {
            throw IllegalStateException(EMPTY_RESPONSE, e)
        }
    }

    /** Returns the file and its type, or null when the content is not a file the app can open. */
    private fun saveToCache(documentId: Long, content: String): Pair<File, String>? = try {
        // Decode first instead of looking for a path: a Base64 JPEG also starts with "/" ("/9j/").
        val base64 = if (content.startsWith("data:")) content.substringAfter(",") else content
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        DocumentTypeDetector.detect(bytes)?.let { type ->
            documentsDir.mkdirs()
            // Not named by document id: form and uploaded files may share one.
            val file = File.createTempFile("claim_", ".${type.extension}", documentsDir)
            file.writeBytes(bytes)
            file to type.mimeType
        }
    } catch (e: Exception) {
        Timber.w(e, "Claim document $documentId could not be read")
        null
    }

    private companion object {
        const val DOCUMENTS_DIR = "claim_documents"
        const val EMPTY_RESPONSE = "Empty response"
    }
}

/** Reads one document and hands its content to [save] at once, so only one is in memory. */
private class ClaimDocumentReader(
    private val save: (documentId: Long, content: String) -> Pair<File, String>?
) : TypeAdapter<ClaimDocument>() {

    override fun read(reader: JsonReader): ClaimDocument {
        var id = 0L
        var uploaded = false
        var benName: String? = null
        var content: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            when {
                reader.peek() == JsonToken.NULL -> reader.nextNull()
                name == "id" -> id = reader.nextLong()
                name == "uploaded" -> uploaded = reader.nextBoolean()
                name == "benName" -> benName = reader.nextString()
                name == "doc" -> content = reader.nextString()
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val saved = content?.let { save(id, it) }
        return ClaimDocument(id, uploaded, benName, saved?.first?.absolutePath, saved?.second)
    }

    override fun write(out: JsonWriter, value: ClaimDocument?) =
        throw UnsupportedOperationException("Claim documents are only read")
}
