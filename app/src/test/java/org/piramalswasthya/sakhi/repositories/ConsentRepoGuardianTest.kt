package org.piramalswasthya.sakhi.repositories

import android.content.Context
import androidx.room.withTransaction
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.impl.annotations.MockK
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.network.AmritApiService

class ConsentRepoGuardianTest {

    @MockK
    private lateinit var context: Context

    @MockK
    private lateinit var consentDao: ConsentDao

    @MockK
    private lateinit var api: AmritApiService

    @MockK
    private lateinit var pref: PreferenceDao

    @MockK
    private lateinit var database: InAppDb

    @MockK
    private lateinit var encryptor: EvidenceFileEncryptor

    private lateinit var repo: ConsentRepo

    private val record = ConsentRecordCache(
        consentLocalId = "c1",
        beneficiaryId = null,
        benRegId = null,
        context = "REGISTRATION",
        eventType = "NEW",
        consentingParty = "GUARDIAN",
        projectId = 1,
        configVersion = 2,
        noticeVersionId = 3L,
        languageCode = "en",
        textHash = "hash",
        mode = "WITNESSED",
        declarationText = "text",
        declarationWording = "REPRESENTATIVE",
        workerConfirmed = true,
        representativeName = "Rekha",
        representativeRelationship = "Mother",
        capturedBy = 11,
        capturedAt = 100L,
        syncState = SyncState.UNSYNCED
    )

    private val decisions = listOf(
        ConsentPurposeDecisionCache("c1", "CARE", "GRANT", true),
        ConsentPurposeDecisionCache("c1", "RESEARCH", "DENY", false)
    )

    @Before
    fun setUp() {
        MockKAnnotations.init(this, relaxed = true)
        mockkStatic("androidx.room.RoomDatabaseKt")
        coEvery { database.withTransaction(any<suspend () -> Any?>()) } coAnswers {
            secondArg<suspend () -> Any?>().invoke()
        }
        coEvery { consentDao.getRecord("c1") } returns record
        coEvery { consentDao.getDecisions("c1") } returns decisions
        repo = ConsentRepo(context, consentDao, api, pref, database, encryptor)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `one child links the captured consent without copies`() = runTest {
        repo.saveBeneficiariesWithConsent("c1") { listOf(-5L) }

        coVerify { consentDao.linkToBeneficiary("c1", -5L) }
        coVerify(exactly = 0) { consentDao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun `each further child gets its own copy of the consent and its decisions`() = runTest {
        val copied = slot<ConsentRecordCache>()
        val copiedDecisions = slot<List<ConsentPurposeDecisionCache>>()
        coEvery { consentDao.saveConsent(capture(copied), capture(copiedDecisions), null) } returns Unit

        repo.saveBeneficiariesWithConsent("c1") { listOf(-5L, -6L) }

        coVerify { consentDao.linkToBeneficiary("c1", -5L) }
        coVerify(exactly = 1) { consentDao.saveConsent(any(), any(), null) }
        assertNotEquals("c1", copied.captured.consentLocalId)
        assertEquals(-6L, copied.captured.beneficiaryId)
        assertEquals("GUARDIAN", copied.captured.consentingParty)
        assertEquals("Rekha", copied.captured.representativeName)
        assertEquals(listOf("CARE", "RESEARCH"), copiedDecisions.captured.map { it.purposeCode })
        assertEquals(
            setOf(copied.captured.consentLocalId),
            copiedDecisions.captured.map { it.consentLocalId }.toSet()
        )
    }

    @Test
    fun `no saved children leaves the consent untouched`() = runTest {
        repo.saveBeneficiariesWithConsent("c1") { emptyList() }

        coVerify(exactly = 0) { consentDao.linkToBeneficiary(any(), any()) }
        coVerify(exactly = 0) { consentDao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun `a missing consent record is linked but not copied`() = runTest {
        coEvery { consentDao.getRecord("c1") } returns null

        repo.saveBeneficiariesWithConsent("c1") { listOf(-5L, -6L) }

        coVerify { consentDao.linkToBeneficiary("c1", -5L) }
        coVerify(exactly = 0) { consentDao.saveConsent(any(), any(), any()) }
    }
}
