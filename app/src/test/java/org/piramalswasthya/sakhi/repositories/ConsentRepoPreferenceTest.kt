package org.piramalswasthya.sakhi.repositories

import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentRecordWithDecisions
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.AmritApiService

/** Turn off and withdraw, including for consents known only from getAll (e.g. after a reinstall). */
class ConsentRepoPreferenceTest {

    private val dao = mockk<ConsentDao>()
    private val record = slot<ConsentRecordCache>()
    private val decisions = slot<List<ConsentPurposeDecisionCache>>()

    private fun repository(
        history: List<ConsentRecordWithDecisions> = emptyList(),
        serverStatus: List<ConsentPurposeStatusCache> = emptyList(),
        serverEvents: List<ConsentEventCache> = emptyList(),
        benRegId: Long? = 1001L,
    ): ConsentRepo {
        coEvery { dao.getConsentHistory(42L) } returns history
        coEvery { dao.getServerStatus(42L) } returns serverStatus
        coEvery { dao.getServerEvents(42L) } returns serverEvents
        coEvery { dao.getBenRegId(42L) } returns benRegId
        coEvery { dao.getNotices(ConsentContext.REGISTRATION) } returns emptyList()
        coEvery { dao.saveConsent(capture(record), capture(decisions), null) } returns Unit
        val user = mockk<User>(relaxed = true)
        every { user.userId } returns 4008
        val pref = mockk<PreferenceDao>(relaxed = true)
        every { pref.getLoggedInUser() } returns user
        return ConsentRepo(
            mockk<Context>(relaxed = true),
            dao,
            mockk<AmritApiService>(relaxed = true),
            pref,
            mockk<InAppDb>(relaxed = true),
            mockk<EvidenceFileEncryptor>(relaxed = true),
        )
    }

    @Test
    fun turnOff_worksForAConsentKnownOnlyFromTheServer() = runBlocking {
        val repo = repository(
            serverStatus = listOf(status("P-REM", "GRANTED")),
            serverEvents = listOf(serverEvent()),
        )

        assertEquals(1, repo.turnOffPurposeLocally(42L, "P-REM"))

        assertEquals(1001L, record.captured.benRegId)
        assertEquals(42L, record.captured.beneficiaryId)
        assertEquals("PREFERENCE_CHANGE", record.captured.eventType)
        assertEquals(4008, record.captured.capturedBy)
        assertEquals(SyncState.UNSYNCED, record.captured.syncState)
        assertEquals("hi", record.captured.languageCode)
        assertEquals(41L, record.captured.noticeVersionId)
        assertEquals(listOf("P-REM" to "DENY"), decisions.captured.map { it.purposeCode to it.decision })
    }

    @Test
    fun withdrawAll_withdrawsOnlyGrantedOptionalPurposesFromTheServer() = runBlocking {
        val repo = repository(
            serverStatus = listOf(
                status("P-REG", "GRANTED", mandatory = true),
                status("P-REM", "GRANTED"),
                status("P-FAM", "WITHDRAWN"),
            ),
        )

        assertEquals(1, repo.withdrawAllLocally(42L))

        assertEquals("WITHDRAWAL", record.captured.eventType)
        assertEquals(listOf("P-REM" to "WITHDRAWN"), decisions.captured.map { it.purposeCode to it.decision })
    }

    @Test
    fun withdraw_refusesAMandatoryPurpose() = runBlocking {
        val repo = repository(serverStatus = listOf(status("P-REG", "GRANTED", mandatory = true)))

        assertEquals(0, repo.withdrawPurposeLocally(42L, "P-REG"))

        coVerify(exactly = 0) { dao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun turnOff_savesNothingWithoutABenRegId() = runBlocking {
        val repo = repository(serverStatus = listOf(status("P-REM", "GRANTED")), benRegId = 0L)

        assertEquals(0, repo.turnOffPurposeLocally(42L, "P-REM"))

        coVerify(exactly = 0) { dao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun change_basedOnASyncedLocalConsent_doesNotCarryItsServerId() = runBlocking {
        // Not carrying a sync error over is covered by turnOff_canBeRetriedAfterTheServerRejectedTheLastOne:
        // a consent with an error no longer counts as the current decision.
        val base = local().copy(serverConsentId = "26120700001", syncState = SyncState.SYNCED)
        val repo = repository(
            history = listOf(ConsentRecordWithDecisions(base, listOf(ConsentPurposeDecisionCache("local-1", "P-REM", "GRANT", false)))),
        )

        assertEquals(1, repo.turnOffPurposeLocally(42L, "P-REM"))

        assertNull(record.captured.serverConsentId)
        assertNull(record.captured.syncErrorCode)
        assertEquals(SyncState.UNSYNCED, record.captured.syncState)
    }

    @Test
    fun turnOff_canBeRetriedAfterTheServerRejectedTheLastOne() = runBlocking {
        val granted = ConsentRecordWithDecisions(
            local().copy(syncState = SyncState.SYNCED),
            listOf(ConsentPurposeDecisionCache("local-1", "P-REM", "GRANT", false)),
        )
        val rejectedTurnOff = ConsentRecordWithDecisions(
            local().copy(consentLocalId = "local-2", eventType = "PREFERENCE_CHANGE", capturedAt = 2_000L,
                syncErrorCode = "VALIDATION_FAILED"),
            listOf(ConsentPurposeDecisionCache("local-2", "P-REM", "DENY", false)),
        )
        val repo = repository(history = listOf(granted, rejectedTurnOff))

        assertEquals(1, repo.turnOffPurposeLocally(42L, "P-REM"))

        assertNull(record.captured.syncErrorCode)
        assertEquals(listOf("P-REM" to "DENY"), decisions.captured.map { it.purposeCode to it.decision })
    }

    private fun status(code: String, status: String, mandatory: Boolean = false) =
        ConsentPurposeStatusCache(1001L, code, null, mandatory, !mandatory, status, null, 1)

    private fun serverEvent() = ConsentEventCache(
        consentId = "26120700001",
        benRegId = 1001L,
        eventType = "NEW",
        consentingParty = "SELF",
        noticeVersionId = 41L,
        languageCode = "hi",
        mode = "READ_ALOUD",
        capturedBy = 512,
        capturedAt = "2026-12-07T09:58:12Z",
        serviceLine = "FLW",
        purposesJson = """[{"purposeCode":"P-REM","status":"GRANTED","versionNo":1}]""",
        withdrawalReason = null,
    )

    private fun local() = ConsentRecordCache(
        consentLocalId = "local-1",
        beneficiaryId = 42L,
        benRegId = 1001L,
        context = ConsentContext.REGISTRATION,
        eventType = "NEW",
        consentingParty = "SELF",
        projectId = 1,
        configVersion = 1,
        noticeVersionId = 41L,
        languageCode = "hi",
        textHash = "hash",
        mode = "READ_ALOUD",
        declarationText = "I agree",
        declarationWording = "PATIENT",
        workerConfirmed = true,
        representativeName = null,
        representativeRelationship = null,
        capturedBy = 4008,
        capturedAt = 1_000L,
        syncState = SyncState.UNSYNCED,
    )
}
