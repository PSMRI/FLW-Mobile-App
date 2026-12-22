package org.piramalswasthya.sakhi.repositories

import android.content.Context
import androidx.room.withTransaction
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.model.ConsentDeclarationWording
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentEvidenceCache
import org.piramalswasthya.sakhi.model.ConsentEvidenceType
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentParty
import org.piramalswasthya.sakhi.model.ConsentPurpose
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentRecordWithDecisions
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.AmritApiService
import java.io.ByteArrayInputStream
import java.io.File

class ConsentRepoCaptureTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val appContext = mockk<Context>()
    private val dao = mockk<ConsentDao>(relaxed = true)
    private val pref = mockk<PreferenceDao>(relaxed = true)
    private val database = mockk<InAppDb>(relaxed = true)
    private val encryptor = mockk<EvidenceFileEncryptor>(relaxed = true)
    private lateinit var filesDir: File
    private lateinit var cacheDir: File
    private lateinit var repo: ConsentRepo

    private val record = slot<ConsentRecordCache>()
    private val decisions = slot<List<ConsentPurposeDecisionCache>>()
    private val evidence = mutableListOf<ConsentEvidenceCache?>()

    private val notice = ConsentNoticeCache(
        context = ConsentContext.REGISTRATION,
        languageCode = "hi",
        languageName = "Hindi",
        projectId = 9,
        noticeVersionId = 41L,
        body = "Body",
        textHash = "hash-41",
        dataItems = null,
        retention = null,
        recipients = null,
        withdrawalInfo = null,
        grievanceInfo = null,
        declaration = "I agree",
        representativeDeclaration = "On behalf",
        purposesJson = "[]",
        grievanceJson = null,
        fetchedAt = 0L,
    )

    private val config = ConsentConfigCache(ConsentContext.REGISTRATION, 9, 3, "{}", 0L)

    private val purposes = listOf(
        ConsentPurpose("P-REG", "Registration", null, true),
        ConsentPurpose("P-REM", "Reminders", "sms", false),
    )

    @Before
    fun setUp() {
        filesDir = tmp.newFolder("files")
        cacheDir = tmp.newFolder("cache")
        every { appContext.filesDir } returns filesDir
        every { appContext.cacheDir } returns cacheDir
        val user = mockk<User>(relaxed = true)
        every { user.userId } returns 4008
        every { pref.getLoggedInUser() } returns user
        coEvery { dao.saveConsent(capture(record), capture(decisions), captureNullable(evidence)) } returns Unit
        mockkStatic("androidx.room.RoomDatabaseKt")
        coEvery { database.withTransaction(any<suspend () -> Any?>()) } coAnswers {
            secondArg<suspend () -> Any?>().invoke()
        }
        repo = ConsentRepo(appContext, dao, mockk<AmritApiService>(relaxed = true), pref, database, encryptor)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun captureOf(
        beneficiaryId: Long? = 42L,
        mode: String = ConsentMode.SELF_READ,
        representative: Boolean = false,
        recording: File? = null,
    ) = ConsentRepo.Capture(
        beneficiaryId = beneficiaryId,
        notice = notice,
        config = config,
        mode = mode,
        purposes = purposes,
        grantedPurposeCodes = setOf("P-REG"),
        declarationText = "I agree",
        isRepresentative = representative,
        workerConfirmed = true,
        representativeName = if (representative) "Sita" else null,
        representativeRelationship = if (representative) "Mother" else null,
        guardianType = if (representative) "PARENT" else null,
        guardianPhone = if (representative) "9876543210" else null,
        guardianVerification = if (representative) "ID_SIGHTED" else null,
        witnessName = if (representative) "Witness" else null,
        witnessRelationship = if (representative) "Neighbour" else null,
        notifyBySms = representative,
        recording = recording,
        recordingDurationSec = recording?.let { 45 },
    )

    @Test
    fun saveConsent_withRecording_encryptsTheClipAndStoresItsEvidence() = runTest {
        val recording = tmp.newFile("rec.m4a").apply { writeText("abc") }
        every { encryptor.encrypt(recording, any()) } answers { secondArg<File>().writeText("enc") }

        val id = repo.saveConsent(captureOf(recording = recording))

        assertEquals(id, record.captured.consentLocalId)
        assertEquals(42L, record.captured.beneficiaryId)
        assertNull(record.captured.benRegId)
        assertEquals("NEW", record.captured.eventType)
        assertEquals(ConsentParty.SELF, record.captured.consentingParty)
        assertEquals(ConsentDeclarationWording.PATIENT, record.captured.declarationWording)
        assertEquals(9, record.captured.projectId)
        assertEquals(3, record.captured.configVersion)
        assertEquals(41L, record.captured.noticeVersionId)
        assertEquals("hi", record.captured.languageCode)
        assertEquals("hash-41", record.captured.textHash)
        assertEquals(4008, record.captured.capturedBy)
        assertEquals(SyncState.UNSYNCED, record.captured.syncState)
        assertEquals(
            listOf("P-REG" to "GRANT", "P-REM" to "DENY"),
            decisions.captured.map { it.purposeCode to it.decision }
        )
        assertEquals(listOf(true, false), decisions.captured.map { it.isMandatory })
        val saved = evidence.single()!!
        assertEquals(id, saved.consentLocalId)
        assertEquals(ConsentEvidenceType.VOICE_CLIP, saved.type)
        assertEquals("audio/mp4", saved.mimeType)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", saved.sha256)
        assertEquals(3L, saved.sizeBytes)
        assertEquals(45, saved.durationSec)
        assertNull(saved.serverEvidenceId)
        assertTrue(saved.filePath.endsWith("${saved.evidenceLocalId}.m4a.enc"))
        assertTrue(File(saved.filePath).exists())
        assertEquals(File(filesDir, "consent_evidence").absolutePath, File(saved.filePath).parentFile!!.absolutePath)
        assertFalse(recording.exists())
    }

    @Test
    fun saveConsent_byGuardianWithoutRecording_savesNoEvidence() = runTest {
        repo.saveConsent(captureOf(beneficiaryId = null, mode = ConsentMode.WITNESSED, representative = true))

        assertNull(evidence.single())
        assertNull(record.captured.beneficiaryId)
        assertEquals(ConsentParty.GUARDIAN, record.captured.consentingParty)
        assertEquals(ConsentDeclarationWording.REPRESENTATIVE, record.captured.declarationWording)
        assertEquals("Sita", record.captured.representativeName)
        assertEquals("Mother", record.captured.representativeRelationship)
        assertEquals("PARENT", record.captured.guardianType)
        assertEquals("9876543210", record.captured.guardianPhone)
        assertEquals("ID_SIGHTED", record.captured.guardianVerification)
        assertEquals("Witness", record.captured.witnessName)
        assertEquals("Neighbour", record.captured.witnessRelationship)
        assertTrue(record.captured.notifyBySms)
        verify(exactly = 0) { encryptor.encrypt(any(), any()) }
    }

    @Test
    fun saveConsent_whenTheDatabaseFails_removesTheEvidenceCopyAndKeepsTheRecording() = runTest {
        val recording = tmp.newFile("rec2.m4a").apply { writeText("abc") }
        every { encryptor.encrypt(recording, any()) } answers { secondArg<File>().writeText("enc") }
        coEvery { dao.saveConsent(any(), any(), any()) } throws IllegalStateException("db")

        val error = runCatching { repo.saveConsent(captureOf(recording = recording)) }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertTrue(recording.exists())
        assertTrue(File(filesDir, "consent_evidence").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun saveConsent_withoutLoggedInUser_fails() = runTest {
        every { pref.getLoggedInUser() } returns null

        val error = runCatching { repo.saveConsent(captureOf()) }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        coVerify(exactly = 0) { dao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun recordingFiles_areCreatedAndClearedInTheCache() {
        repo.clearStaleRecordings()

        val first = repo.newRecordingFile()
        assertEquals("consent_recordings", first.parentFile!!.name)
        assertTrue(first.name.startsWith("rec_"))
        assertTrue(first.name.endsWith(".m4a"))
        first.writeText("x")
        repo.newRecordingFile().writeText("y")
        assertEquals(2, first.parentFile!!.listFiles()!!.size)

        repo.clearStaleRecordings()

        assertEquals(0, first.parentFile!!.listFiles()!!.size)
    }

    @Test
    fun openEvidence_decryptsTheStoredFile() {
        val stream = ByteArrayInputStream(byteArrayOf(1, 2))
        every { encryptor.openDecrypted(File("/stored.enc")) } returns stream
        val stored = ConsentEvidenceCache(
            "e1", "c1", "VOICE_CLIP", "/stored.enc", "audio/mp4", "s", 2L, 30, "k", null, SyncState.UNSYNCED, 0L
        )

        assertSame(stream, repo.openEvidence(stored))
    }

    @Test
    fun saveBeneficiaryWithConsent_savesThenLinksInOneTransaction() = runTest {
        var saved = false

        repo.saveBeneficiaryWithConsent("c1", 42L) { saved = true }

        assertTrue(saved)
        coVerify { dao.linkToBeneficiary("c1", 42L) }
    }

    @Test
    fun linkAndIdChanges_areForwardedToTheDao() = runTest {
        repo.linkToBeneficiary("c1", 42L)
        repo.onBeneficiaryIdChanged(-5L, 42L, 1001L)

        coVerify { dao.linkToBeneficiary("c1", 42L) }
        coVerify { dao.updateBeneficiaryId(-5L, 42L, 1001L) }
    }

    @Test
    fun observers_delegateToTheDao() {
        val ids = flowOf(listOf(42L))
        val events = flowOf(emptyList<ConsentEventCache>())
        val history = flowOf(emptyList<ConsentRecordWithDecisions>())
        val status = flowOf(emptyList<ConsentPurposeStatusCache>())
        every { dao.observeBeneficiaryIdsWithConsent() } returns ids
        every { dao.observeServerEvents(42L) } returns events
        every { dao.observeConsentHistory(42L) } returns history
        every { dao.observePurposeStatusForBeneficiary(42L) } returns status

        assertSame(ids, repo.observeBeneficiaryIdsWithConsent())
        assertSame(events, repo.observeServerEvents(42L))
        assertSame(history, repo.observeConsentHistory(42L))
        assertSame(status, repo.observeServerPurposeStatus(42L))
    }
}
