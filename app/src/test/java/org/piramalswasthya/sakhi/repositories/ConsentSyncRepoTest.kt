package org.piramalswasthya.sakhi.repositories

import android.content.Context
import android.provider.Settings
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.piramalswasthya.sakhi.base.BaseRepositoryTest
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentDeclarationWording
import org.piramalswasthya.sakhi.model.ConsentEvidenceCache
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.ConsentParty
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.AmritApiService
import org.piramalswasthya.sakhi.repositories.ConsentSyncRepo.Outcome
import retrofit2.Response
import java.io.File
import java.security.MessageDigest
import javax.crypto.KeyGenerator

@OptIn(ExperimentalCoroutinesApi::class)
class ConsentSyncRepoTest : BaseRepositoryTest() {

    @get:Rule
    val tmp = TemporaryFolder()

    @MockK private lateinit var appContext: Context
    @MockK private lateinit var consentDao: ConsentDao
    @MockK private lateinit var api: AmritApiService
    @MockK private lateinit var pref: PreferenceDao
    @MockK private lateinit var userRepo: UserRepo

    private lateinit var repo: ConsentSyncRepo
    private lateinit var cacheDir: File

    /** The real encryptor, with a software key instead of the Android Keystore. */
    private val encryptor = EvidenceFileEncryptor().apply {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        keyProvider = { key }
    }

    /** The original (plain) audio of the test clip and its sha256, as stored at capture time. */
    private val plainAudio = ByteArray(20_000) { (it * 31).toByte() }
    private val plainSha = MessageDigest.getInstance("SHA-256").digest(plainAudio)
        .joinToString("") { "%02x".format(it) }

    @Before
    override fun setUp() {
        super.setUp()
        mockkStatic(Settings.Secure::class)
        every { Settings.Secure.getString(any(), any()) } returns "device01"
        every { pref.getAmritToken() } returns "token"
        cacheDir = tmp.newFolder("cache")
        every { appContext.cacheDir } returns cacheDir
        repo = ConsentSyncRepo(appContext, consentDao, api, pref, userRepo, encryptor)
    }

    /* ------------------------------------------------------------------ helpers */

    private fun loggedIn(userId: Int = 4008): User {
        val user = mockk<User>(relaxed = true)
        every { user.userId } returns userId
        every { user.userName } returns "asha"
        every { user.password } returns "pwd"
        every { pref.getLoggedInUser() } returns user
        return user
    }

    /** A body that can be read more than once, so one stubbed response can serve repeated calls. */
    private fun json(code: Int, body: String): Response<ResponseBody> {
        val bytes = body.toByteArray()
        val rb = object : ResponseBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun contentLength() = bytes.size.toLong()
            override fun source(): BufferedSource = Buffer().write(bytes)
        }
        return if (code in 200..299) Response.success(rb) else Response.error(code, rb)
    }

    private fun ok(data: String) = json(200, """{"success":true,"statusCode":200,"data":$data}""")

    private fun error(code: Int, errorCode: String = "ERR") =
        json(code, """{"success":false,"statusCode":$code,"error":{"code":"$errorCode"},"traceId":"t-1"}""")

    private fun RequestBody.text(): String = Buffer().also { writeTo(it) }.readUtf8()

    private fun record(
        id: String = "local-1",
        mode: String = ConsentMode.READ_ALOUD,
        party: String = ConsentParty.SELF,
        notifyBySms: Boolean = false,
        projectId: Int = 0,
    ) = ConsentRecordCache(
        consentLocalId = id,
        beneficiaryId = 11L,
        benRegId = 1001L,
        context = "REGISTRATION",
        eventType = "NEW",
        consentingParty = party,
        projectId = projectId,
        configVersion = 0,
        noticeVersionId = 41L,
        languageCode = "hi",
        textHash = "hash",
        mode = mode,
        declarationText = "I agree",
        declarationWording = ConsentDeclarationWording.PATIENT,
        workerConfirmed = true,
        representativeName = null,
        representativeRelationship = null,
        capturedBy = 4008,
        capturedAt = 0L,
        syncState = SyncState.UNSYNCED,
        notifyBySms = notifyBySms,
    )

    private fun grant(id: String = "local-1") =
        listOf(ConsentPurposeDecisionCache(id, "P-REG", "GRANT", true))

    private fun evidence(
        file: File,
        sha: String = plainSha,
        serverId: String? = null,
        uploadFailed: Boolean = false,
    ) = ConsentEvidenceCache(
        evidenceLocalId = "ev-1",
        consentLocalId = "local-1",
        type = "VOICE_CLIP",
        filePath = file.absolutePath,
        mimeType = "audio/mp4",
        sha256 = sha,
        sizeBytes = file.length(),
        durationSec = 40,
        idempotencyKey = "key-1",
        serverEvidenceId = serverId,
        syncState = SyncState.UNSYNCED,
        createdAt = 0L,
        uploadedAt = if (serverId != null) System.currentTimeMillis() else null,
        uploadFailed = uploadFailed,
    )

    /** The clip as ConsentRepo stores it: encrypted, in a `.m4a.enc` file. */
    private fun clip(): File {
        val plain = tmp.newFile("rec.m4a").apply { writeBytes(plainAudio) }
        return File(tmp.root, "ev-1.m4a.enc").also { encryptor.encrypt(plain, it) }
    }

    private fun MultipartBody.Part.bytes(): ByteArray = Buffer().also { body.writeTo(it) }.readByteArray()

    private fun uploadLeftovers(): List<File> =
        File(cacheDir, "consent_upload").listFiles()?.toList().orEmpty()

    private fun oneRecord(rec: ConsentRecordCache = record()) {
        loggedIn()
        coEvery { consentDao.getRecordsToUpload(4008, any()) } returns listOf(rec)
        coEvery { consentDao.getDecisions(rec.consentLocalId) } returns grant(rec.consentLocalId)
        coEvery { consentDao.getEvidence(rec.consentLocalId) } returns emptyList()
    }

    private fun savedResult(status: String = "SAVED", errorCode: String? = null) = ok(
        """[{"localId":"local-1","status":"$status","consentId":"26120700001",""" +
            """"errorCode":${errorCode?.let { "\"$it\"" } ?: "null"},"message":"m","purposeCode":null}]"""
    )

    /* ------------------------------------------------------------------ getAll (API 21) */

    @Test
    fun `pull fails without calling the server when nobody is logged in`() = runTest {
        every { pref.getLoggedInUser() } returns null

        assertEquals(Outcome.FAILED, repo.pullConsentStatus())
        coVerify(exactly = 0) { api.getAllConsents(any(), any()) }
    }

    @Test
    fun `first pull starts from 2026-01-01, sends ashaId and saves toDate`() = runTest {
        loggedIn()
        every { pref.getConsentPullToDate(4008) } returns null
        val body = slot<RequestBody>()
        coEvery { api.getAllConsents("token", capture(body)) } returns ok("[]")

        assertEquals(Outcome.DONE, repo.pullConsentStatus(projectId = 0))

        val sent = JsonParser.parseString(body.captured.text()).asJsonObject
        assertEquals(4008, sent["ashaId"].asInt)
        assertEquals(1767225600000L, sent["fromDate"].asLong)
        assertFalse("projectId 0 is not sent", sent.has("projectId"))
        verify { pref.setConsentPullToDate(4008, sent["toDate"].asLong) }
    }

    @Test
    fun `later pull starts from the previous toDate and sends a positive projectId`() = runTest {
        loggedIn()
        every { pref.getConsentPullToDate(4008) } returns 1796904766742L
        val body = slot<RequestBody>()
        coEvery { api.getAllConsents(any(), capture(body)) } returns ok("[]")

        repo.pullConsentStatus(projectId = 3)

        val sent = JsonParser.parseString(body.captured.text()).asJsonObject
        assertEquals(1796904766742L, sent["fromDate"].asLong)
        assertEquals(3, sent["projectId"].asInt)
    }

    @Test
    fun `pull stores status, events and pending actions per beneficiary`() = runTest {
        loggedIn()
        every { pref.getConsentPullToDate(any()) } returns null
        coEvery { api.getAllConsents(any(), any()) } returns ok(
            """[{"beneficiaryRegId":1001,
                "current":[{"purposeCode":"P-REG","name":"Registration","isMandatory":true,"isWithdrawable":false,
                            "status":"GRANTED","validUntil":"2027-12-07T09:58:12Z","versionNo":1},
                           {"purposeCode":null,"status":"GRANTED"}],
                "events":[{"consentId":"26120700001","eventType":"NEW","consentingParty":"SELF","noticeVersionId":41,
                           "languageCode":"hi","mode":"READ_ALOUD","capturedBy":512,"capturedAt":"2026-12-07T09:58:12Z",
                           "serviceLine":"FLW","purposes":[{"purposeCode":"P-REG","status":"GRANTED","versionNo":1}],
                           "withdrawalReason":null}],
                "pendingActions":[{"reason":"RECONSENT_REQUIRED","purposeCodes":["P-REM"],"dueSince":"2026-12-08"}]},
               {"beneficiaryRegId":null}]"""
        )
        val status = slot<List<ConsentPurposeStatusCache>>()

        assertEquals(Outcome.DONE, repo.pullConsentStatus())

        coVerify(exactly = 1) { consentDao.applyServerStatus(1001L, capture(status), any(), any()) }
        assertEquals(1, status.captured.size)
        assertEquals("P-REG", status.captured[0].purposeCode)
        assertTrue(status.captured[0].isMandatory)
        coVerify {
            consentDao.applyServerStatus(
                1001L, any(),
                match { it.size == 1 && it[0].consentId == "26120700001" && it[0].purposesJson.contains("P-REG") },
                match { it.size == 1 && it[0].reason == "RECONSENT_REQUIRED" && it[0].purposeCodesJson == "[\"P-REM\"]" }
            )
        }
    }

    @Test
    fun `pull skips an answer older than the snapshot already applied`() = runTest {
        loggedIn()
        // First read gives fromDate; by the time the answer arrives a newer snapshot is applied.
        every { pref.getConsentPullToDate(4008) } returnsMany listOf(1000L, Long.MAX_VALUE)
        coEvery { api.getAllConsents(any(), any()) } returns ok(
            """[{"beneficiaryRegId":1001,"current":[{"purposeCode":"P-REG","status":"GRANTED"}]}]"""
        )

        assertEquals(Outcome.DONE, repo.pullConsentStatus())

        coVerify(exactly = 0) { consentDao.applyServerStatus(any(), any(), any(), any()) }
        verify(exactly = 0) { pref.setConsentPullToDate(any(), any()) }
    }

    @Test
    fun `pull retries and keeps the previous toDate when a 200 has no data array`() = runTest {
        loggedIn()
        every { pref.getConsentPullToDate(any()) } returns null
        for (body in listOf("not json", """{"success":true,"statusCode":200}""", """{"success":true,"data":{}}""")) {
            coEvery { api.getAllConsents(any(), any()) } returns json(200, body)

            assertEquals(body, Outcome.RETRY, repo.pullConsentStatus())
        }
        coVerify(exactly = 0) { consentDao.applyServerStatus(any(), any(), any(), any()) }
        verify(exactly = 0) { pref.setConsentPullToDate(any(), any()) }
    }

    @Test
    fun `pull with an empty data array succeeds and saves toDate`() = runTest {
        loggedIn()
        every { pref.getConsentPullToDate(any()) } returns null
        coEvery { api.getAllConsents(any(), any()) } returns ok("[]")

        assertEquals(Outcome.DONE, repo.pullConsentStatus())
        verify(exactly = 1) { pref.setConsentPullToDate(4008, any()) }
    }

    @Test
    fun `pull retries on a server error and keeps the previous toDate`() = runTest {
        loggedIn()
        coEvery { api.getAllConsents(any(), any()) } returns error(503)

        assertEquals(Outcome.RETRY, repo.pullConsentStatus())
        verify(exactly = 0) { pref.setConsentPullToDate(any(), any()) }
    }

    @Test
    fun `pull fails on a client error`() = runTest {
        loggedIn()
        coEvery { api.getAllConsents(any(), any()) } returns error(403, "ACCESS_DENIED")

        assertEquals(Outcome.FAILED, repo.pullConsentStatus())
    }

    @Test
    fun `pull refreshes the login once on 401 and retries with the new key`() = runTest {
        loggedIn()
        every { pref.getAmritToken() } returnsMany listOf("old", "new")
        coEvery { api.getAllConsents("old", any()) } returns error(401)
        coEvery { api.getAllConsents("new", any()) } returns ok("[]")
        coEvery { userRepo.refreshTokenTmc("asha", "pwd") } returns true

        assertEquals(Outcome.DONE, repo.pullConsentStatus())
        coVerify(exactly = 1) { userRepo.refreshTokenTmc("asha", "pwd") }
    }

    @Test
    fun `pull retries later when the login cannot be refreshed`() = runTest {
        loggedIn()
        coEvery { api.getAllConsents(any(), any()) } returns error(401)
        coEvery { userRepo.refreshTokenTmc(any(), any()) } returns false

        assertEquals(Outcome.RETRY, repo.pullConsentStatus())
    }

    /* ------------------------------------------------------------------ saveAll (API 20) */

    @Test
    fun `push does nothing when there is nothing to send`() = runTest {
        loggedIn()
        coEvery { consentDao.getRecordsToUpload(any(), any()) } returns emptyList()

        assertEquals(Outcome.DONE, repo.pushConsents())
        coVerify(exactly = 0) { api.saveAllConsents(any(), any()) }
    }

    @Test
    fun `push fills missing benRegIds before picking the consents to send`() = runTest {
        loggedIn()
        coEvery { consentDao.fillMissingBenRegIds() } returns 2
        coEvery { consentDao.getRecordsToUpload(any(), any()) } returns emptyList()

        assertEquals(Outcome.DONE, repo.pushConsents())

        coVerifyOrder {
            consentDao.fillMissingBenRegIds()
            consentDao.getRecordsToUpload(4008, any())
        }
    }

    @Test
    fun `push only sends consents the signed-in worker captured`() = runTest {
        loggedIn(userId = 777)
        coEvery { consentDao.getRecordsToUpload(any(), any()) } returns emptyList()

        assertEquals(Outcome.DONE, repo.pushConsents())

        coVerify(exactly = 1) { consentDao.getRecordsToUpload(777, any()) }
        coVerify(exactly = 0) { api.saveAllConsents(any(), any()) }
    }

    @Test
    fun `push fails when nobody is logged in`() = runTest {
        every { pref.getLoggedInUser() } returns null

        assertEquals(Outcome.FAILED, repo.pushConsents())
    }

    @Test
    fun `withdrawal is sent as a WITHDRAWAL row, not as a consent`() = runTest {
        val rec = record().copy(eventType = "WITHDRAWAL", mode = "PREFERENCE_CENTER", workerConfirmed = false)
        oneRecord(rec)
        coEvery { consentDao.getDecisions("local-1") } returns
            listOf(ConsentPurposeDecisionCache("local-1", "P-FAM", "WITHDRAWN", false))
        coEvery { consentDao.getPurposeStatus(1001L) } returns listOf(
            ConsentPurposeStatusCache(1001L, "P-FAM", "Family", false, true, "GRANTED", null, 3)
        )
        val body = slot<RequestBody>()
        coEvery { api.saveAllConsents(any(), capture(body)) } returns savedResult()

        assertEquals(Outcome.DONE, repo.pushConsents())

        val row = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject
        assertEquals("WITHDRAWAL", row["type"].asString)
        assertEquals(1001L, row["beneficiaryRegId"].asLong)
        assertEquals("1970-01-01T00:00:00Z", row["capturedAt"].asString)
        assertFalse(row.has("consent"))
        assertFalse(row.has("preference"))
        val withdrawal = row["withdrawal"].asJsonObject
        assertEquals("[\"P-FAM\"]", withdrawal["purposeCodes"].toString())
        assertEquals(3, withdrawal["versions"].asJsonObject["P-FAM"].asInt)
        coVerify { consentDao.markSaved("local-1", "26120700001") }
    }

    @Test
    fun `turning a purpose off is sent as a PREFERENCE row with DENY and a version per code`() = runTest {
        val rec = record().copy(eventType = "PREFERENCE_CHANGE", mode = "PREFERENCE_CENTER", workerConfirmed = false)
        oneRecord(rec)
        coEvery { consentDao.getDecisions("local-1") } returns
            listOf(ConsentPurposeDecisionCache("local-1", "P-REM", "DENY", false))
        coEvery { consentDao.getPurposeStatus(1001L) } returns emptyList()
        val body = slot<RequestBody>()
        coEvery { api.saveAllConsents(any(), capture(body)) } returns savedResult()

        assertEquals(Outcome.DONE, repo.pushConsents())

        val row = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject
        assertEquals("PREFERENCE", row["type"].asString)
        assertEquals(1001L, row["beneficiaryRegId"].asLong)
        assertFalse(row.has("consent"))
        val preference = row["preference"].asJsonObject
        assertEquals("[\"P-REM\"]", preference["purposeCodes"].toString())
        assertEquals("DENY", preference["decision"].asString)
        // Never downloaded: the code is still named, with version 0.
        assertEquals(0, preference["versions"].asJsonObject["P-REM"].asInt)
    }

    @Test
    fun `saved consent is marked synced with the server consent id`() = runTest {
        oneRecord()
        val body = slot<RequestBody>()
        coEvery { api.saveAllConsents("token", capture(body)) } returns savedResult()

        assertEquals(Outcome.DONE, repo.pushConsents())

        coVerify { consentDao.markSaved("local-1", "26120700001") }
        val row = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject
        assertEquals("local-1", row["localId"].asString)
        assertEquals("CONSENT", row["type"].asString)
        val consent = row["consent"].asJsonObject
        assertEquals(1001L, consent["beneficiaryRegId"].asLong)
        assertEquals("device01", consent["deviceId"].asString)
        assertEquals("1970-01-01T00:00:00Z", consent["capturedAt"].asString)
        assertEquals("GRANT", consent["decisions"].asJsonArray[0].asJsonObject["decision"].asString)
        assertTrue("a grant carries the declaration", consent.has("declaration"))
        assertTrue(consent["proof"].asJsonObject["workerConfirmed"].asBoolean)
        assertFalse("left out on request of the backend", consent.has("facilityId"))
        assertFalse(consent.has("providerServiceMapId"))
        assertFalse("projectId 0 is not sent", consent.has("projectId"))
        assertFalse(consent.has("guardian"))
        assertFalse(consent.has("notify"))
    }

    @Test
    fun `duplicate result also marks the consent synced`() = runTest {
        oneRecord()
        coEvery { api.saveAllConsents(any(), any()) } returns savedResult(status = "DUPLICATE")

        assertEquals(Outcome.DONE, repo.pushConsents())
        coVerify { consentDao.markSaved("local-1", "26120700001") }
    }

    @Test
    fun `a consent with no grant is sent without a declaration`() = runTest {
        oneRecord()
        coEvery { consentDao.getDecisions("local-1") } returns
            listOf(ConsentPurposeDecisionCache("local-1", "P-REG", "DENY", true))
        val body = slot<RequestBody>()
        coEvery { api.saveAllConsents(any(), capture(body)) } returns savedResult()

        repo.pushConsents()

        val consent = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject["consent"].asJsonObject
        assertFalse(consent.has("declaration"))
    }

    @Test
    fun `witnessed consent sends the witness instead of workerConfirmed`() = runTest {
        oneRecord(record(mode = ConsentMode.WITNESSED).copy(witnessName = "Sita", witnessRelationship = "Neighbour"))
        val body = slot<RequestBody>()
        coEvery { api.saveAllConsents(any(), capture(body)) } returns savedResult()

        repo.pushConsents()

        val proof = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject["consent"]
            .asJsonObject["proof"].asJsonObject
        assertEquals("Sita", proof["witnessName"].asString)
        assertFalse(proof.has("workerConfirmed"))
    }

    @Test
    fun `guardian consent sends the guardian block`() = runTest {
        oneRecord(
            record(party = ConsentParty.GUARDIAN).copy(
                representativeName = "Ram", representativeRelationship = "Father",
                guardianType = "PARENT", guardianPhone = "9876543210", guardianVerification = "ID_SIGHTED",
            )
        )
        val body = slot<RequestBody>()
        coEvery { api.saveAllConsents(any(), capture(body)) } returns savedResult()

        repo.pushConsents()

        val guardian = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject["consent"]
            .asJsonObject["guardian"].asJsonObject
        assertEquals("PARENT", guardian["guardianType"].asString)
        assertEquals("Ram", guardian["name"].asString)
        assertEquals("9876543210", guardian["phone"].asString)
    }

    @Test
    fun `sms notify is sent only with a valid 10-digit mobile`() = runTest {
        oneRecord(record(notifyBySms = true))
        val body = slot<RequestBody>()
        coEvery { api.saveAllConsents(any(), capture(body)) } returns savedResult()

        coEvery { consentDao.getBeneficiaryMobile(11L) } returns 9876543210L
        repo.pushConsents()
        var consent: JsonObject = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject["consent"].asJsonObject
        assertEquals("9876543210", consent["notify"].asJsonObject["phone"].asString)
        assertEquals("SMS", consent["notify"].asJsonObject["channel"].asString)

        coEvery { consentDao.getBeneficiaryMobile(11L) } returns 12345L
        repo.pushConsents()
        consent = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject["consent"].asJsonObject
        assertFalse(consent.has("notify"))
    }

    @Test
    fun `rejected consent is marked with the server's reason`() = runTest {
        oneRecord()
        coEvery { api.saveAllConsents(any(), any()) } returns savedResult(status = "REJECTED", errorCode = "NOTICE_RETIRED")

        assertEquals(Outcome.DONE, repo.pushConsents())
        coVerify { consentDao.markRejected("local-1", "NOTICE_RETIRED", "m", null) }
        coVerify(exactly = 0) { consentDao.markSaved(any(), any()) }
    }

    @Test
    fun `internal error for a row is retried later, not rejected`() = runTest {
        oneRecord()
        coEvery { api.saveAllConsents(any(), any()) } returns savedResult(status = "REJECTED", errorCode = "INTERNAL_ERROR")

        assertEquals(Outcome.RETRY, repo.pushConsents())
        coVerify(exactly = 0) { consentDao.markRejected(any(), any(), any(), any()) }
    }

    @Test
    fun `missing result for a row is retried later`() = runTest {
        oneRecord()
        coEvery { api.saveAllConsents(any(), any()) } returns ok("[]")

        assertEquals(Outcome.RETRY, repo.pushConsents())
        coVerify(exactly = 0) { consentDao.markSaved(any(), any()) }
    }

    @Test
    fun `saveAll server error is retried later`() = runTest {
        oneRecord()
        coEvery { api.saveAllConsents(any(), any()) } returns error(503)

        assertEquals(Outcome.RETRY, repo.pushConsents())
    }

    @Test
    fun `saveAll client error fails`() = runTest {
        oneRecord()
        coEvery { api.saveAllConsents(any(), any()) } returns error(400, "VALIDATION")

        assertEquals(Outcome.FAILED, repo.pushConsents())
    }

    /* ------------------------------------------------------------------ evidence (API 6) */

    @Test
    fun `clip is uploaded first and its evidence id goes in the row`() = runTest {
        oneRecord()
        val file = clip()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(file))
        // The file part is read during the call, as OkHttp would: the decrypted copy is deleted after.
        val part = slot<MultipartBody.Part>()
        var sentBytes = ByteArray(0)
        coEvery {
            api.uploadConsentEvidence("token", "key-1", capture(part), any(), any(), any())
        } coAnswers {
            sentBytes = part.captured.bytes()
            ok("""{"evidenceId":"EV-9"}""")
        }
        val body = slot<RequestBody>()
        coEvery { api.saveAllConsents(any(), capture(body)) } returns savedResult()

        assertEquals(Outcome.DONE, repo.pushConsents())

        assertTrue("the original audio is sent, not the encrypted file", sentBytes.contentEquals(plainAudio))
        val disposition = part.captured.headers?.get("Content-Disposition").orEmpty()
        assertTrue(disposition, disposition.contains("filename=\"ev-1.m4a\""))
        assertEquals("audio/mp4", part.captured.body.contentType().toString())
        assertTrue("the decrypted copy is deleted", uploadLeftovers().isEmpty())
        coVerify { consentDao.markEvidenceUploaded("ev-1", "EV-9", any()) }
        val ids = JsonParser.parseString(body.captured.text()).asJsonArray[0].asJsonObject["consent"]
            .asJsonObject["evidenceIds"].asJsonArray
        assertEquals("EV-9", ids[0].asString)
    }

    @Test
    fun `an already uploaded clip is not uploaded again`() = runTest {
        oneRecord()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(clip(), serverId = "EV-1"))
        coEvery { api.saveAllConsents(any(), any()) } returns savedResult()

        repo.pushConsents()

        coVerify(exactly = 0) { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a consent whose clip failed for good is held and not sent`() = runTest {
        oneRecord()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(clip(), uploadFailed = true))

        assertEquals(Outcome.DONE, repo.pushConsents())
        coVerify(exactly = 0) { api.saveAllConsents(any(), any()) }
        coVerify(exactly = 0) { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a missing recording file holds the consent`() = runTest {
        oneRecord()
        val gone = File(tmp.root, "gone.m4a")
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(gone, sha = "x"))

        assertEquals(Outcome.DONE, repo.pushConsents())
        coVerify { consentDao.markEvidenceFailed("ev-1", "FILE_MISSING", any()) }
        coVerify(exactly = 0) { api.saveAllConsents(any(), any()) }
    }

    @Test
    fun `a changed recording file holds the consent`() = runTest {
        oneRecord()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(clip(), sha = "not-the-hash"))

        repo.pushConsents()
        coVerify { consentDao.markEvidenceFailed("ev-1", "FILE_CHANGED", any()) }
    }

    @Test
    fun `a clip that is not encrypted is held as unreadable`() = runTest {
        oneRecord()
        val plainFile = tmp.newFile("old.m4a").apply { writeBytes(plainAudio) }
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(plainFile))

        assertEquals(Outcome.DONE, repo.pushConsents())
        coVerify { consentDao.markEvidenceFailed("ev-1", "FILE_UNREADABLE", any()) }
        coVerify(exactly = 0) { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { api.saveAllConsents(any(), any()) }
    }

    @Test
    fun `a damaged encrypted clip is held as unreadable`() = runTest {
        oneRecord()
        val file = clip()
        val bytes = file.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0x01).toByte()
        file.writeBytes(bytes)
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(file))

        repo.pushConsents()

        coVerify { consentDao.markEvidenceFailed("ev-1", "FILE_UNREADABLE", any()) }
        coVerify(exactly = 0) { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) }
        assertTrue(uploadLeftovers().isEmpty())
    }

    @Test
    fun `a clip encrypted with a key no longer on the phone is held as unreadable`() = runTest {
        oneRecord()
        val file = clip()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(file))
        val otherKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        encryptor.keyProvider = { otherKey }

        repo.pushConsents()

        coVerify { consentDao.markEvidenceFailed("ev-1", "FILE_UNREADABLE", any()) }
    }

    @Test
    fun `the decrypted copy is deleted even when the upload fails`() = runTest {
        oneRecord()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(clip()))
        coEvery { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) } returns error(503)

        repo.pushConsents()

        assertTrue(uploadLeftovers().isEmpty())
    }

    @Test
    fun `clip refused with 415 is marked failed and the consent held`() = runTest {
        oneRecord()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(clip()))
        coEvery { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) } returns
            error(415, "UNSUPPORTED_MEDIA_TYPE")

        assertEquals(Outcome.DONE, repo.pushConsents())
        coVerify { consentDao.markEvidenceFailed("ev-1", "UNSUPPORTED_MEDIA_TYPE", any()) }
        coVerify(exactly = 0) { api.saveAllConsents(any(), any()) }
    }

    @Test
    fun `clip refused with 422 is tried once more before failing`() = runTest {
        oneRecord()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(clip()))
        coEvery { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) } returns
            error(422, "HASH_MISMATCH")

        repo.pushConsents()

        coVerify(exactly = 2) { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) }
        coVerify { consentDao.markEvidenceFailed("ev-1", "HASH_MISMATCH", any()) }
    }

    @Test
    fun `clip upload server error is retried later and the consent waits`() = runTest {
        oneRecord()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(clip()))
        coEvery { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) } returns error(503)

        assertEquals(Outcome.RETRY, repo.pushConsents())
        coVerify(exactly = 0) { consentDao.markEvidenceFailed(any(), any(), any()) }
        coVerify(exactly = 0) { api.saveAllConsents(any(), any()) }
    }

    @Test
    fun `state conflict with a clip uploads it again under a new key and resends once`() = runTest {
        oneRecord()
        val file = clip()
        val uploaded = evidence(file, serverId = "EV-1")
        val reset = evidence(file).copy(idempotencyKey = "key-2")
        coEvery { consentDao.getEvidence("local-1") } returnsMany listOf(listOf(uploaded), listOf(uploaded), listOf(reset))
        coEvery { consentDao.getRecord("local-1") } returns record()
        coEvery { api.uploadConsentEvidence(any(), "key-2", any(), any(), any(), any()) } returns
            ok("""{"evidenceId":"EV-2"}""")
        coEvery { api.saveAllConsents(any(), any()) } returnsMany listOf(
            savedResult(status = "REJECTED", errorCode = "STATE_CONFLICT"),
            savedResult(),
        )

        assertEquals(Outcome.DONE, repo.pushConsents())

        coVerify { consentDao.resetEvidenceUpload("ev-1", any()) }
        coVerify(exactly = 2) { api.saveAllConsents(any(), any()) }
        coVerify { consentDao.markSaved("local-1", "26120700001") }
    }

    @Test
    fun `a second state conflict marks the consent rejected`() = runTest {
        oneRecord()
        val file = clip()
        val uploaded = evidence(file, serverId = "EV-1")
        coEvery { consentDao.getEvidence("local-1") } returns listOf(uploaded)
        coEvery { consentDao.getRecord("local-1") } returns record()
        coEvery { api.saveAllConsents(any(), any()) } returns
            savedResult(status = "REJECTED", errorCode = "STATE_CONFLICT")

        repo.pushConsents()

        coVerify(exactly = 2) { api.saveAllConsents(any(), any()) }
        coVerify(exactly = 1) { consentDao.markRejected("local-1", "STATE_CONFLICT", any(), any()) }
    }

    @Test
    fun `unauthorized clip upload stops the run for a retry`() = runTest {
        oneRecord()
        coEvery { consentDao.getEvidence("local-1") } returns listOf(evidence(clip()))
        coEvery { api.uploadConsentEvidence(any(), any(), any(), any(), any(), any()) } returns error(401)
        coEvery { userRepo.refreshTokenTmc(any(), any()) } returns false

        assertEquals(Outcome.RETRY, repo.pushConsents())
        coVerify(exactly = 0) { api.saveAllConsents(any(), any()) }
    }
}
