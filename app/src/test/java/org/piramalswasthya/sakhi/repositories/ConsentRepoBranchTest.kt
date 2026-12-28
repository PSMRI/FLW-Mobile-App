package org.piramalswasthya.sakhi.repositories

import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentAccessReason
import org.piramalswasthya.sakhi.model.ConsentAccessResult
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentParty
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentRecordWithDecisions
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.AmritApiService
import java.util.concurrent.TimeUnit

class ConsentRepoBranchTest {

    private val dao = mockk<ConsentDao>()
    private val pref = mockk<PreferenceDao>(relaxed = true)
    private val savedRecord = slot<ConsentRecordCache>()
    private val savedDecisions = slot<List<ConsentPurposeDecisionCache>>()

    private val allowed = ConsentAccessResult(true)

    private fun denied(reason: String) = ConsentAccessResult(false, reason)

    private fun repository(
        history: List<ConsentRecordWithDecisions> = emptyList(),
        notices: List<ConsentNoticeCache> = emptyList(),
        benRegId: Long? = 1001L,
        purposeStatus: List<ConsentPurposeStatusCache> = emptyList(),
        serverStatus: List<ConsentPurposeStatusCache> = emptyList(),
        serverEvents: List<ConsentEventCache> = emptyList(),
        loggedIn: Boolean = true,
    ): ConsentRepo {
        coEvery { dao.getConsentHistory(42L) } returns history
        coEvery { dao.getNotices(ConsentContext.REGISTRATION) } returns notices
        coEvery { dao.getBenRegId(42L) } returns benRegId
        coEvery { dao.getPurposeStatus(any()) } returns purposeStatus
        coEvery { dao.getServerStatus(42L) } returns serverStatus
        coEvery { dao.getServerEvents(42L) } returns serverEvents
        coEvery { dao.saveConsent(capture(savedRecord), capture(savedDecisions), null) } returns Unit
        if (loggedIn) {
            val user = mockk<User>(relaxed = true)
            every { user.userId } returns 4008
            every { pref.getLoggedInUser() } returns user
        } else {
            every { pref.getLoggedInUser() } returns null
        }
        return ConsentRepo(
            mockk<Context>(relaxed = true),
            dao,
            mockk<AmritApiService>(relaxed = true),
            pref,
            mockk<InAppDb>(relaxed = true),
            mockk<EvidenceFileEncryptor>(relaxed = true),
        )
    }

    private fun record(
        id: String = "local-1",
        eventType: String = "NEW",
        workerConfirmed: Boolean = true,
        noticeVersionId: Long = 7L,
        languageCode: String = "en",
        capturedAt: Long = System.currentTimeMillis(),
        context: String = ConsentContext.REGISTRATION,
        syncState: SyncState = SyncState.SYNCED,
    ) = ConsentRecordCache(
        consentLocalId = id,
        beneficiaryId = 42L,
        benRegId = 1001L,
        context = context,
        eventType = eventType,
        consentingParty = ConsentParty.SELF,
        projectId = 1,
        configVersion = 1,
        noticeVersionId = noticeVersionId,
        languageCode = languageCode,
        textHash = "hash",
        mode = "SELF_READ",
        declarationText = "I agree",
        declarationWording = "PATIENT",
        workerConfirmed = workerConfirmed,
        representativeName = null,
        representativeRelationship = null,
        capturedBy = 1,
        capturedAt = capturedAt,
        syncState = syncState,
    )

    private fun event(
        vararg decisions: Pair<String, String>,
        record: ConsentRecordCache = record(),
        mandatory: Boolean = false,
    ) = ConsentRecordWithDecisions(
        record,
        decisions.map { (code, decision) ->
            ConsentPurposeDecisionCache(record.consentLocalId, code, decision, mandatory)
        }
    )

    private fun notice(
        purposesJson: String,
        version: Long = 7L,
        languageCode: String = "en",
        fetchedAt: Long = 1L,
    ) = ConsentNoticeCache(
        context = ConsentContext.REGISTRATION,
        languageCode = languageCode,
        languageName = languageCode,
        projectId = 5,
        noticeVersionId = version,
        body = "b",
        textHash = "text-$version",
        dataItems = null,
        retention = null,
        recipients = null,
        withdrawalInfo = null,
        grievanceInfo = null,
        declaration = null,
        representativeDeclaration = null,
        purposesJson = purposesJson,
        grievanceJson = null,
        fetchedAt = fetchedAt,
    )

    private fun status(code: String, name: String?, status: String, mandatory: Boolean = false, withdrawable: Boolean = true) =
        ConsentPurposeStatusCache(1001L, code, name, mandatory, withdrawable, status, null, 3)

    private val treatmentNotice = """[{"purposeCode":"P-TRT","name":" Treatment ","validityDays":0}]"""

    @Test
    fun check_unknownDecisionValue_isNotFound() = runTest {
        val repo = repository(history = listOf(event("TREATMENT" to "PENDING")))

        assertEquals(denied(ConsentAccessReason.NOT_FOUND), repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_deniedSpelling_isDenied() = runTest {
        val repo = repository(history = listOf(event("TREATMENT" to "denied")))

        assertEquals(denied(ConsentAccessReason.DENIED), repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_otherContextOnly_usesServerStatus() = runTest {
        val repo = repository(
            history = listOf(event("TREATMENT" to "GRANT", record = record(context = "OTHER"))),
            purposeStatus = listOf(status("P-X", "Treatment care", "denied")),
        )

        assertEquals(denied(ConsentAccessReason.DENIED), repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_grantWithoutNotice_isAllowed() = runTest {
        val repo = repository(history = listOf(event("treatment" to "granted")))

        assertEquals(allowed, repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_noticeCodeFoundByCode_andDecisionMissing_fallsBackToAcceptedRegistration() = runTest {
        val repo = repository(
            history = listOf(event("P-REG" to "GRANTED")),
            notices = listOf(notice("""[{"purposeCode":"TREATMENT_X"},{"purposeCode":"P-REG","name":"Registration"}]""")),
        )

        assertEquals(allowed, repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_noticeCodeFound_decisionMissing_notAccepted_usesServer() = runTest {
        val repo = repository(
            history = listOf(event("P-REG" to "GRANT", record = record(workerConfirmed = false))),
            notices = listOf(notice(treatmentNotice)),
            purposeStatus = listOf(status("P-TRT", null, "GRANTED")),
        )

        assertEquals(allowed, repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_preferenceOnlyHistory_withoutTreatment_andNoBenRegId_isNotFound() = runTest {
        val repo = repository(
            history = listOf(event("P-REM" to "DENY", record = record(eventType = "PREFERENCE_CHANGE"))),
            benRegId = null,
        )

        assertEquals(denied(ConsentAccessReason.NOT_FOUND), repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_grantOnNoticeOfOtherLanguage_isAllowed() = runTest {
        val repo = repository(
            history = listOf(event("P-TRT" to "GRANT", record = record(noticeVersionId = 7L))),
            notices = listOf(notice(treatmentNotice, version = 99L, languageCode = "hi")),
        )

        assertEquals(allowed, repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_latestNoticeIsTheNewestFetched_andCurrentGrantWithinValidity_isAllowed() = runTest {
        val repo = repository(
            history = listOf(event("P-TRT" to "GRANT", record = record(noticeVersionId = 8L))),
            notices = listOf(
                notice(treatmentNotice, version = 7L, fetchedAt = 1L),
                notice("""[{"purposeCode":"P-TRT","name":"Treatment","validityDays":30}]""", version = 8L, fetchedAt = 2L),
                notice("""[{"purposeCode":"P-OTHER","name":"Other"}]""", version = 9L, fetchedAt = 3L),
            ),
        )

        assertEquals(allowed, repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_grantOlderThanValidity_isExpired() = runTest {
        val old = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(40)
        val repo = repository(
            history = listOf(event("P-TRT" to "GRANT", record = record(capturedAt = old))),
            notices = listOf(notice("""[{"purposeCode":"P-TRT","name":"Treatment","validityDays":30}]""")),
        )

        assertEquals(denied(ConsentAccessReason.EXPIRED), repo.checkTreatmentConsent(42L))
    }

    @Test
    fun check_latestEventWins_overOlderOnes() = runTest {
        val now = System.currentTimeMillis()
        val repo = repository(
            history = listOf(
                event("P-TRT" to "GRANT", record = record(id = "a", capturedAt = now - 1000)),
                event("P-REM" to "GRANT", record = record(id = "b", capturedAt = now)),
                event("P-TRT" to "WITHDRAWN", record = record(id = "c", capturedAt = now - 10)),
            ),
            notices = listOf(notice(treatmentNotice)),
        )

        assertEquals(denied(ConsentAccessReason.WITHDRAWN), repo.checkTreatmentConsent(42L))
    }

    @Test
    fun server_statusValues_mapToReasons() = runTest {
        val expectations = mapOf(
            "granted" to allowed,
            "WITHDRAWN" to denied(ConsentAccessReason.WITHDRAWN),
            "DENIED" to denied(ConsentAccessReason.DENIED),
            "EXPIRED" to denied(ConsentAccessReason.EXPIRED),
            "RECONSENT_REQUIRED" to denied(ConsentAccessReason.RECONSENT_REQUIRED),
            "SUPERSEDED" to denied(ConsentAccessReason.NOT_FOUND),
        )
        expectations.forEach { (value, expected) ->
            val repo = repository(
                notices = listOf(notice(treatmentNotice)),
                purposeStatus = listOf(status("P-REG", null, "GRANTED"), status("P-TRT", "x", value)),
            )
            assertEquals(value, expected, repo.checkTreatmentConsent(42L))
        }
    }

    @Test
    fun server_zeroBenRegId_isNotFound() = runTest {
        val repo = repository(benRegId = 0L, purposeStatus = listOf(status("P-TRT", "Treatment", "GRANTED")))

        assertEquals(denied(ConsentAccessReason.NOT_FOUND), repo.checkTreatmentConsent(42L))
    }

    @Test
    fun turnOff_unknownPurpose_savesNothing() = runTest {
        val repo = repository()

        assertEquals(0, repo.turnOffPurposeLocally(42L, "P-REM"))
        coVerify(exactly = 0) { dao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun turnOff_alreadyDenied_orMandatory_savesNothing() = runTest {
        val repo = repository(
            serverStatus = listOf(status("P-REM", null, "DENIED"), status("P-REG", null, "GRANTED", mandatory = true)),
        )

        assertEquals(0, repo.turnOffPurposeLocally(42L, "P-REM"))
        assertEquals(0, repo.turnOffPurposeLocally(42L, "P-REG"))
        coVerify(exactly = 0) { dao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun turnOff_withoutLoggedInUser_throws() = runTest {
        val repo = repository(serverStatus = listOf(status("P-REM", null, "GRANTED")), loggedIn = false)

        val error = runCatching { repo.turnOffPurposeLocally(42L, "P-REM") }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
    }

    @Test
    fun withdraw_unknownDeniedOrMandatory_savesNothing() = runTest {
        val repo = repository(
            serverStatus = listOf(
                status("P-DEN", null, "DENIED"),
                status("P-MAN", null, "GRANTED", mandatory = true),
            ),
        )

        assertEquals(0, repo.withdrawPurposeLocally(42L, "P-NONE"))
        assertEquals(0, repo.withdrawPurposeLocally(42L, "P-DEN"))
        assertEquals(0, repo.withdrawPurposeLocally(42L, "P-MAN"))
        coVerify(exactly = 0) { dao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun withdraw_notWithdrawable_savesNothing() = runTest {
        val repo = repository(serverStatus = listOf(status("P-REM", null, "GRANTED", withdrawable = false)))

        assertEquals(0, repo.withdrawPurposeLocally(42L, "P-REM"))
        coVerify(exactly = 0) { dao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun withdraw_serverWithdrawablePurpose_savesAWithdrawal() = runTest {
        val repo = repository(serverStatus = listOf(status("P-REM", null, "GRANTED", withdrawable = true)))

        assertEquals(1, repo.withdrawPurposeLocally(42L, "P-REM"))

        assertEquals("WITHDRAWAL", savedRecord.captured.eventType)
        assertEquals("PREFERENCE_CENTER", savedRecord.captured.mode)
        assertFalse(savedRecord.captured.workerConfirmed)
        assertEquals(4008, savedRecord.captured.capturedBy)
        assertEquals(1001L, savedRecord.captured.benRegId)
        assertEquals(0, savedRecord.captured.projectId)
        assertEquals(0L, savedRecord.captured.noticeVersionId)
        assertEquals("", savedRecord.captured.languageCode)
        assertEquals("", savedRecord.captured.textHash)
        assertEquals(ConsentParty.SELF, savedRecord.captured.consentingParty)
        assertEquals(listOf("P-REM" to "WITHDRAWN"), savedDecisions.captured.map { it.purposeCode to it.decision })
    }

    @Test
    fun withdraw_localPurposeWithdrawableByNotice_basesTheEventOnTheLatestLocalRecord() = runTest {
        val older = record(id = "old", capturedAt = 1_000L, syncState = SyncState.UNSYNCED)
        val newer = record(id = "new", capturedAt = 2_000L, languageCode = "hi", syncState = SyncState.UNSYNCED)
        val repo = repository(
            history = listOf(event("P-REM" to "GRANT", record = older), event("P-FAM" to "GRANT", record = newer)),
            notices = listOf(
                notice(
                    """[{"purposeCode":"P-REM","name":"Reminders","isWithdrawable":true,"isMandatory":false},""" +
                        """{"purposeCode":"P-REG","name":"Reg","isWithdrawable":true,"isMandatory":true},""" +
                        """{"name":"No code","isWithdrawable":true},""" +
                        """{"purposeCode":"P-FAM","name":"Family"}]"""
                )
            ),
        )

        assertEquals(1, repo.withdrawPurposeLocally(42L, "P-REM"))

        assertEquals("hi", savedRecord.captured.languageCode)
        assertTrue(savedRecord.captured.capturedAt > 2_000L)
        assertTrue(savedRecord.captured.consentLocalId != "new")
        assertNull(savedRecord.captured.serverConsentId)
        assertEquals(SyncState.UNSYNCED, savedRecord.captured.syncState)
    }

    @Test
    fun withdrawAll_withNothingToWithdraw_savesNothing() = runTest {
        val repo = repository(
            serverStatus = listOf(
                status("P-MAN", null, "GRANTED", mandatory = true),
                status("P-DEN", null, "DENIED"),
                status("P-FIX", null, "GRANTED", withdrawable = false),
            ),
        )

        assertEquals(0, repo.withdrawAllLocally(42L))
        coVerify(exactly = 0) { dao.saveConsent(any(), any(), any()) }
    }

    @Test
    fun withdrawAll_withoutAnyBase_savesNothing() = runTest {
        val repo = repository(serverStatus = listOf(status("P-REM", null, "GRANTED")), benRegId = null)

        assertEquals(0, repo.withdrawAllLocally(42L))
    }

    @Test
    fun turnOff_serverOnly_withoutEvents_usesTheFirstCachedNotice() = runTest {
        val repo = repository(
            serverStatus = listOf(status("P-REM", null, "GRANTED")),
            notices = listOf(notice("[]", version = 12L, languageCode = "as"), notice("[]", version = 13L, languageCode = "bn")),
        )

        assertEquals(1, repo.turnOffPurposeLocally(42L, "P-REM"))

        assertEquals("as", savedRecord.captured.languageCode)
        assertEquals(12L, savedRecord.captured.noticeVersionId)
        assertEquals(5, savedRecord.captured.projectId)
        assertEquals("text-12", savedRecord.captured.textHash)
        assertEquals("PREFERENCE_CHANGE", savedRecord.captured.eventType)
        assertEquals(listOf("P-REM" to "DENY"), savedDecisions.captured.map { it.purposeCode to it.decision })
    }

    @Test
    fun turnOff_serverOnly_withEventInAnotherLanguage_keepsTheEventDetails() = runTest {
        val repo = repository(
            serverStatus = listOf(status("P-REM", null, "GRANTED")),
            serverEvents = listOf(
                serverEvent("e1", "2026-12-01T00:00:00Z", "mr", 30L, "SELF"),
                serverEvent("e2", "2026-12-07T09:58:12Z", "ta", null, null),
            ),
            notices = listOf(notice("[]", version = 12L, languageCode = "as")),
        )

        assertEquals(1, repo.turnOffPurposeLocally(42L, "P-REM"))

        assertEquals("ta", savedRecord.captured.languageCode)
        assertEquals(12L, savedRecord.captured.noticeVersionId)
        assertEquals(ConsentParty.SELF, savedRecord.captured.consentingParty)
    }

    @Test
    fun turnOff_serverOnly_withMatchingEventLanguage_usesThatNotice() = runTest {
        val repo = repository(
            serverStatus = listOf(status("P-REM", null, "GRANTED")),
            serverEvents = listOf(serverEvent("e1", "2026-12-07T09:58:12Z", "mr", 30L, "SELF")),
            notices = listOf(notice("[]", version = 12L, languageCode = "as"), notice("[]", version = 14L, languageCode = "mr")),
        )

        assertEquals(1, repo.turnOffPurposeLocally(42L, "P-REM"))

        assertEquals("mr", savedRecord.captured.languageCode)
        assertEquals(30L, savedRecord.captured.noticeVersionId)
        assertEquals("text-14", savedRecord.captured.textHash)
        assertEquals(5, savedRecord.captured.projectId)
    }

    @Test
    fun turnOff_serverOnly_withoutCachedNotices_keepsTheEventDetails() = runTest {
        val repo = repository(
            serverStatus = listOf(status("P-REM", null, "GRANTED")),
            serverEvents = listOf(serverEvent("e1", "2026-12-07T09:58:12Z", null, 30L, "GUARDIAN")),
            notices = emptyList(),
        )

        assertEquals(1, repo.turnOffPurposeLocally(42L, "P-REM"))

        assertEquals("", savedRecord.captured.languageCode)
        assertEquals(30L, savedRecord.captured.noticeVersionId)
        assertEquals(ConsentParty.GUARDIAN, savedRecord.captured.consentingParty)
        assertEquals(0, savedRecord.captured.projectId)
    }

    private fun serverEvent(id: String, at: String, language: String?, version: Long?, party: String?) =
        ConsentEventCache(
            consentId = id,
            benRegId = 1001L,
            eventType = "NEW",
            consentingParty = party,
            noticeVersionId = version,
            languageCode = language,
            mode = "READ_ALOUD",
            capturedBy = 512,
            capturedAt = at,
            serviceLine = "FLW",
            purposesJson = """[{"purposeCode":"P-OTHER","status":"GRANTED","versionNo":1}]""",
            withdrawalReason = null,
        )
}
