package org.piramalswasthya.sakhi.repositories

import android.content.Context
import android.util.Base64
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.network.AmritApiService
import retrofit2.Response
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class IncentiveClaimRepoTest : BaseViewModelTest() {

    @get:Rule
    val cache = TemporaryFolder()

    private val api = mockk<AmritApiService>()
    private val context = mockk<Context>(relaxed = true)
    private lateinit var repo: IncentiveClaimRepo

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2)
    private val pdf = "%PDF-1.4 test".toByteArray()

    @Before
    override fun setUp() {
        super.setUp()
        mockkStatic(Base64::class)
        every { Base64.decode(any<String>(), any()) } answers {
            java.util.Base64.getMimeDecoder().decode(firstArg<String>())
        }
        every { context.cacheDir } returns cache.root
        repo = IncentiveClaimRepo(api, context, testDispatcher)
    }

    private fun b64(bytes: ByteArray) = java.util.Base64.getEncoder().encodeToString(bytes)

    private fun answer(json: String) {
        coEvery { api.getActivityDetailRecords(any()) } answers {
            Response.success(json.toResponseBody())
        }
    }

    private fun cachedFiles() = cache.root.walk().filter(File::isFile).toList()

    @Test
    fun `documents are saved to separate files even when ids repeat`() = runTest(testDispatcher) {
        // Base64 JPEG starts with "/9j/", which must not be mistaken for a server path.
        assertTrue(b64(jpeg).startsWith("/9j/"))
        answer(
            """{"data":[{"id":5,"name":"A","documents":[
                {"id":1,"uploaded":false,"benName":"Ben","doc":"${b64(jpeg)}","createdDate":"x"},
                {"id":1,"uploaded":true,"doc":"data:application/pdf;base64,${b64(pdf)}"}
            ]}],"statusCode":200,"errorMessage":"Success"}"""
        )

        val claim = repo.getClaimDocuments(emptyMap()).data.single()

        assertEquals(5L, claim.id)
        val (photo, file) = claim.documents!!
        assertTrue(photo.isImage)
        assertEquals("Ben", photo.benName)
        assertArrayEquals(jpeg, File(photo.filePath!!).readBytes())
        assertEquals("application/pdf", file.mimeType)
        assertTrue(file.uploaded)
        assertArrayEquals(pdf, File(file.filePath!!).readBytes())
    }

    @Test
    fun `an unreadable document keeps its place and does not hide the others`() = runTest(testDispatcher) {
        answer(
            """{"statusCode":200,"data":[{"id":5,"documents":[
                {"id":1,"doc":"/var/files/photo.txt"},{"id":2,"doc":null},{"id":3,"doc":"${b64(jpeg)}"}
            ]}]}"""
        )

        val documents = repo.getClaimDocuments(emptyMap()).data.single().documents!!

        assertEquals(3, documents.size)
        assertNull(documents[0].filePath)
        assertNull(documents[1].filePath)
        assertTrue(documents[2].isImage)
    }

    @Test
    fun `no documents and documents not sent are different`() = runTest(testDispatcher) {
        answer("""{"statusCode":200,"data":[{"id":1,"documents":[]},{"id":2}]}""")

        val claims = repo.getClaimDocuments(emptyMap()).data

        assertEquals(0, claims[0].documents!!.size)
        assertNull(claims[1].documents)
    }

    @Test
    fun `the reviewer list saves documents only when asked to`() = runTest(testDispatcher) {
        answer("""{"statusCode":200,"data":[{"id":5,"name":"A","documents":[{"id":1,"doc":"${b64(jpeg)}"}]}]}""")

        assertEquals("A", repo.getClaims(emptyMap(), withDocuments = false).data.single().name)
        assertTrue(cachedFiles().isEmpty())

        val claim = repo.getClaims(emptyMap(), withDocuments = true).data.single()
        assertTrue(claim.documents!!.single().isImage)
        assertEquals(1, cachedFiles().size)
    }

    @Test
    fun `clearDocuments removes only this screen's files`() = runTest(testDispatcher) {
        answer("""{"statusCode":200,"data":[{"id":5,"documents":[{"id":1,"doc":"${b64(jpeg)}"}]}]}""")
        val other = IncentiveClaimRepo(api, context, testDispatcher)
        val mine = repo.getClaimDocuments(emptyMap()).data.single().documents!!.single()
        val theirs = other.getClaimDocuments(emptyMap()).data.single().documents!!.single()

        repo.clearDocuments()

        assertFalse(File(mine.filePath!!).exists())
        assertTrue(File(theirs.filePath!!).exists())
    }

    @Test
    fun `documents abandoned by a killed app are removed on the next load`() = runTest(testDispatcher) {
        val abandoned = File(cache.root, "claim_documents/old").apply { mkdirs() }
        File(abandoned, "claim_1.jpg").writeBytes(jpeg)
        abandoned.setLastModified(System.currentTimeMillis() - 2 * 24 * 60 * 60 * 1000L)
        answer("""{"statusCode":200,"data":[]}""")

        repo.getClaimDocuments(emptyMap())

        assertFalse(abandoned.exists())
    }
}
