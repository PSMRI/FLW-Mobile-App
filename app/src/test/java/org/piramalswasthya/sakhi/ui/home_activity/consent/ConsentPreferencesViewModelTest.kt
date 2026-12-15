package org.piramalswasthya.sakhi.ui.home_activity.consent

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentRecordWithDecisions
import org.piramalswasthya.sakhi.repositories.ConsentRepo

@OptIn(ExperimentalCoroutinesApi::class)
class ConsentPreferencesViewModelTest : BaseViewModelTest() {

    @Test
    fun content_showsLatestPurposeStateAndEveryHistoryEvent() = runTest(testDispatcher) {
        val repo = mockk<ConsentRepo>()
        every { repo.observeConsentHistory(42L) } returns flowOf(listOf(
            event("new-1", 1_000L, "GRANT", "TREATMENT", SyncState.SYNCED),
            event("new-2", 2_000L, "WITHDRAWN", "SMS", SyncState.UNSYNCED),
            event("new-3", 3_000L, "GRANTED", "TREATMENT", SyncState.UNSYNCED),
        ))
        every { repo.observeNotices() } returns flowOf(listOf(notice()))
        nothingDownloaded(repo)
        val viewModel = viewModel(repo)

        viewModel.content.test {
            awaitItem() // Initial StateFlow value before the WhileSubscribed source emits.
            val content = awaitItem()
            assertTrue(content.hasConsent)
            assertEquals(listOf("TREATMENT", "SMS"), content.current.map { it.code })
            val treatment = content.current.first()
            assertEquals("Treatment", treatment.name)
            assertEquals("GRANTED", treatment.decision)
            assertTrue(treatment.mandatory)
            assertEquals(365, treatment.validityDays)
            assertTrue(treatment.pendingSync)
            val sms = content.current.last()
            assertEquals("WITHDRAWN", sms.decision)
            assertTrue(sms.withdrawable)
            assertEquals(3, content.history.size)
            assertEquals(3_000L, content.history.first().capturedAt)
            assertEquals("Worker", content.history.first().mode)
            assertEquals("EN", content.history.first().languageCode)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun content_fallsBackToPurposeCodeAndHandlesMalformedNoticeJson() = runTest(testDispatcher) {
        val repo = mockk<ConsentRepo>()
        every { repo.observeConsentHistory(42L) } returns flowOf(listOf(
            event("new-1", 1_000L, "DENY", "UNKNOWN", SyncState.SYNCED),
        ))
        every { repo.observeNotices() } returns flowOf(listOf(notice(purposesJson = "not-json")))
        nothingDownloaded(repo)
        val viewModel = viewModel(repo)

        viewModel.content.test {
            awaitItem() // Initial StateFlow value before the WhileSubscribed source emits.
            val content = awaitItem()
            assertTrue(content.hasConsent)
            assertEquals("UNKNOWN", content.current.single().name)
            assertEquals("UNKNOWN", content.history.single().purposeName)
            assertFalse(content.current.single().mandatory)
            assertFalse(content.current.single().withdrawable)
            assertNull(content.current.single().validityDays)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun content_showsDownloadedConsentWhenNothingWasCapturedOnThisPhone() = runTest(testDispatcher) {
        // After a reinstall: no local records, only what getAll downloaded.
        val repo = mockk<ConsentRepo>()
        every { repo.observeConsentHistory(42L) } returns flowOf(emptyList())
        every { repo.observeNotices() } returns flowOf(listOf(notice()))
        every { repo.observeServerStatus(42L) } returns flowOf(listOf(
            serverStatus("TREATMENT", "GRANTED", mandatory = true),
            serverStatus("SMS", "WITHDRAWN", mandatory = false, versionNo = 2),
        ))
        every { repo.observeServerEvents(42L) } returns flowOf(listOf(
            serverEvent("c-1", "2026-12-07T09:58:12Z",
                """[{"purposeCode":"TREATMENT","status":"GRANTED","versionNo":1},{"purposeCode":"SMS","status":"GRANTED","versionNo":1}]"""),
            serverEvent("c-2", "2026-12-08T06:10:00.123Z",
                """[{"purposeCode":"SMS","status":"WITHDRAWN","versionNo":2}]""", eventType = "WITHDRAWAL"),
        ))
        val viewModel = viewModel(repo)

        viewModel.content.test {
            awaitItem()
            val content = awaitItem()
            assertTrue(content.hasConsent)
            assertEquals(listOf("TREATMENT", "SMS"), content.current.map { it.code })
            assertEquals("GRANTED", content.current[0].decision)
            assertEquals("Treatment", content.current[0].name)
            assertEquals("WITHDRAWN", content.current[1].decision)
            assertFalse(content.current[1].pendingSync)
            assertEquals(1796710200000L, content.current[1].updatedAt) // 2026-12-08T06:10:00Z
            assertEquals(3, content.history.size)
            assertEquals("WITHDRAWN", content.history.first().decision)
            assertEquals("READ_ALOUD", content.history.first().mode)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun content_prefersUnsentLocalChangeAndSkipsEventsThisPhoneSent() = runTest(testDispatcher) {
        val repo = mockk<ConsentRepo>()
        val sent = event("new-1", 1_000L, "GRANT", "SMS", SyncState.SYNCED).let {
            it.copy(record = it.record.copy(serverConsentId = "c-1"))
        }
        every { repo.observeConsentHistory(42L) } returns flowOf(listOf(
            sent,
            event("new-2", 2_000L, "WITHDRAWN", "SMS", SyncState.UNSYNCED),
        ))
        every { repo.observeNotices() } returns flowOf(listOf(notice()))
        every { repo.observeServerStatus(42L) } returns flowOf(listOf(serverStatus("SMS", "GRANTED", mandatory = false)))
        every { repo.observeServerEvents(42L) } returns flowOf(listOf(
            serverEvent("c-1", "2026-12-07T09:58:12Z", """[{"purposeCode":"SMS","status":"GRANTED","versionNo":1}]"""),
        ))
        val viewModel = viewModel(repo)

        viewModel.content.test {
            awaitItem()
            val content = awaitItem()
            val sms = content.current.single()
            assertEquals("WITHDRAWN", sms.decision)
            assertTrue(sms.pendingSync)
            // c-1 is the phone's own consent: shown once, from the local record.
            assertEquals(2, content.history.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun applyLocalChange_routesSupportedLocalActionsAndRejectsUnknownAction() = runTest(testDispatcher) {
        val repo = mockk<ConsentRepo>()
        every { repo.observeConsentHistory(42L) } returns flowOf(emptyList())
        every { repo.observeNotices() } returns flowOf(emptyList())
        nothingDownloaded(repo)
        io.mockk.coEvery { repo.turnOffPurposeLocally(42L, "SMS") } returns 1
        io.mockk.coEvery { repo.withdrawPurposeLocally(42L, "SMS") } returns 1
        io.mockk.coEvery { repo.withdrawAllLocally(42L) } returns 2
        val viewModel = viewModel(repo)

        assertEquals(1, viewModel.applyLocalChange("TURN_OFF", "SMS"))
        assertEquals(1, viewModel.applyLocalChange("WITHDRAW", "SMS"))
        assertEquals(2, viewModel.applyLocalChange("WITHDRAW_ALL", null))
        assertEquals(0, viewModel.applyLocalChange("TURN_OFF", null))
        assertNull(viewModel.applyLocalChange("TURN_ON", "SMS"))
        assertNull(viewModel.applyLocalChange("other", "SMS"))
        assertEquals("", viewModel.beneficiaryName)
        assertTrue(viewModel.formatValidity(0L, 1).orEmpty().isNotBlank())
        assertNull(viewModel.formatValidity(0L, 0))
    }

    private fun viewModel(repo: ConsentRepo) = ConsentPreferencesViewModel(
        SavedStateHandle(mapOf("beneficiaryId" to 42L)), repo
    )

    /** Nothing downloaded by getAll. */
    private fun nothingDownloaded(repo: ConsentRepo) {
        every { repo.observeServerStatus(42L) } returns flowOf(emptyList())
        every { repo.observeServerEvents(42L) } returns flowOf(emptyList())
    }

    private fun serverStatus(code: String, status: String, mandatory: Boolean, versionNo: Int = 1) =
        ConsentPurposeStatusCache(1001L, code, null, mandatory, !mandatory, status, null, versionNo)

    private fun serverEvent(consentId: String, capturedAt: String, purposesJson: String, eventType: String = "NEW") =
        ConsentEventCache(
            consentId = consentId,
            benRegId = 1001L,
            eventType = eventType,
            consentingParty = "SELF",
            noticeVersionId = 1L,
            languageCode = "hi",
            mode = "READ_ALOUD",
            capturedBy = 512,
            capturedAt = capturedAt,
            serviceLine = "FLW",
            purposesJson = purposesJson,
            withdrawalReason = null,
        )

    private fun event(
        id: String,
        capturedAt: Long,
        decision: String,
        purposeCode: String,
        syncState: SyncState,
    ): ConsentRecordWithDecisions {
        val record = ConsentRecordCache(
            consentLocalId = id,
            beneficiaryId = 42L,
            benRegId = null,
            context = ConsentContext.REGISTRATION,
            eventType = "PREFERENCE_CHANGE",
            consentingParty = "SELF",
            projectId = 1,
            configVersion = 1,
            noticeVersionId = 1L,
            languageCode = "EN",
            textHash = "hash",
            mode = "Worker",
            declarationText = "I agree",
            declarationWording = "PATIENT",
            workerConfirmed = true,
            representativeName = null,
            representativeRelationship = null,
            capturedBy = 77,
            capturedAt = capturedAt,
            syncState = syncState,
        )
        return ConsentRecordWithDecisions(
            record,
            listOf(ConsentPurposeDecisionCache(id, purposeCode, decision, false))
        )
    }

    private fun notice(purposesJson: String = """[
        {"purposeCode":"TREATMENT","name":"Treatment","isMandatory":true,"isWithdrawable":false,"validityDays":365},
        {"purposeCode":"SMS","name":"SMS reminders","isMandatory":false,"isWithdrawable":true}
    ]""") = ConsentNoticeCache(
        context = ConsentContext.REGISTRATION,
        languageCode = "EN",
        languageName = "English",
        projectId = 1,
        noticeVersionId = 1L,
        body = "Notice",
        textHash = "hash",
        dataItems = null,
        retention = null,
        recipients = null,
        withdrawalInfo = null,
        grievanceInfo = null,
        declaration = null,
        representativeDeclaration = null,
        purposesJson = purposesJson,
        grievanceJson = null,
        fetchedAt = 1L,
    )
}
