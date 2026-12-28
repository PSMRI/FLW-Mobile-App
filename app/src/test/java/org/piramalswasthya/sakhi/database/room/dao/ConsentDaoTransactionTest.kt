package org.piramalswasthya.sakhi.database.room.dao

import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentEvidenceCache
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentPendingActionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache

class ConsentDaoTransactionTest {

    private val inner = mockk<ConsentDao>(relaxed = true)

    private val dao: ConsentDao = object : ConsentDao by inner {
        override suspend fun replaceContext(
            context: String,
            config: ConsentConfigCache?,
            notices: List<ConsentNoticeCache>
        ) = super.replaceContext(context, config, notices)

        override suspend fun saveConsent(
            record: ConsentRecordCache,
            decisions: List<ConsentPurposeDecisionCache>,
            evidence: ConsentEvidenceCache?
        ) = super.saveConsent(record, decisions, evidence)

        override suspend fun markSaved(consentLocalId: String, serverConsentId: String?) =
            super.markSaved(consentLocalId, serverConsentId)

        override suspend fun applyServerStatus(
            benRegId: Long,
            status: List<ConsentPurposeStatusCache>,
            events: List<ConsentEventCache>,
            pendingActions: List<ConsentPendingActionCache>,
        ) = super.applyServerStatus(benRegId, status, events, pendingActions)
    }

    private val config = ConsentConfigCache("REGISTRATION", 1, 2, "{}", 3L)

    private val notice = ConsentNoticeCache(
        context = "REGISTRATION",
        languageCode = "en",
        languageName = "English",
        projectId = 1,
        noticeVersionId = 7L,
        body = "Body",
        textHash = "hash",
        dataItems = null,
        retention = null,
        recipients = null,
        withdrawalInfo = null,
        grievanceInfo = null,
        declaration = null,
        representativeDeclaration = null,
        purposesJson = "[]",
        grievanceJson = null,
        fetchedAt = 0L,
    )

    private val record = ConsentRecordCache(
        consentLocalId = "c1",
        beneficiaryId = 42L,
        benRegId = null,
        context = "REGISTRATION",
        eventType = "NEW",
        consentingParty = "SELF",
        projectId = 1,
        configVersion = 1,
        noticeVersionId = 7L,
        languageCode = "en",
        textHash = "hash",
        mode = "SELF_READ",
        declarationText = "I agree",
        declarationWording = "PATIENT",
        workerConfirmed = true,
        representativeName = null,
        representativeRelationship = null,
        capturedBy = 1,
        capturedAt = 1L,
        syncState = SyncState.UNSYNCED,
    )

    private val decisions = listOf(ConsentPurposeDecisionCache("c1", "P", "GRANT", true))

    private val evidence = ConsentEvidenceCache(
        "e1", "c1", "VOICE_CLIP", "/f", "audio/mp4", "sha", 1L, 30, "k", null, SyncState.UNSYNCED, 0L
    )

    private val status = listOf(ConsentPurposeStatusCache(1001L, "P", null, true, false, "GRANTED", null, 1))

    private val events = listOf(
        ConsentEventCache("id", 1001L, "NEW", null, null, null, null, null, null, null, "[]", null)
    )

    private val actions = listOf(ConsentPendingActionCache(benRegId = 1001L, reason = "LEGACY", purposeCodesJson = "[]", dueSince = null))

    @Test
    fun replaceContext_withConfigAndNotices_deletesThenInsertsBoth() = runTest {
        dao.replaceContext("REGISTRATION", config, listOf(notice))

        coVerifyOrder {
            inner.deleteConfig("REGISTRATION")
            inner.deleteNotices("REGISTRATION")
            inner.upsertConfig(config)
            inner.upsertNotices(listOf(notice))
        }
    }

    @Test
    fun replaceContext_withoutConfigOrNotices_onlyDeletes() = runTest {
        dao.replaceContext("REGISTRATION", null, emptyList())

        coVerify { inner.deleteConfig("REGISTRATION") }
        coVerify { inner.deleteNotices("REGISTRATION") }
        coVerify(exactly = 0) { inner.upsertConfig(any()) }
        coVerify(exactly = 0) { inner.upsertNotices(any()) }
    }

    @Test
    fun saveConsent_withEvidence_insertsRecordDecisionsAndEvidence() = runTest {
        dao.saveConsent(record, decisions, evidence)

        coVerifyOrder {
            inner.insertRecord(record)
            inner.insertDecisions(decisions)
            inner.insertEvidence(evidence)
        }
    }

    @Test
    fun saveConsent_withoutEvidence_skipsEvidenceInsert() = runTest {
        dao.saveConsent(record, decisions, null)

        coVerify { inner.insertRecord(record) }
        coVerify { inner.insertDecisions(decisions) }
        coVerify(exactly = 0) { inner.insertEvidence(any()) }
    }

    @Test
    fun markSaved_marksRecordAndEvidenceSynced() = runTest {
        dao.markSaved("c1", "S1")

        coVerify { inner.markRecordSynced("c1", "S1", SyncState.SYNCED) }
        coVerify { inner.markEvidenceSynced("c1", SyncState.SYNCED) }
    }

    @Test
    fun applyServerStatus_withEverything_replacesStatusAndActionsAndAddsEvents() = runTest {
        dao.applyServerStatus(1001L, status, events, actions)

        coVerifyOrder {
            inner.deletePurposeStatus(1001L)
            inner.upsertPurposeStatus(status)
            inner.upsertEvents(events)
            inner.deletePendingActions(1001L)
            inner.insertPendingActions(actions)
        }
    }

    @Test
    fun applyServerStatus_withNothing_onlyDeletes() = runTest {
        dao.applyServerStatus(1001L, emptyList(), emptyList(), emptyList())

        coVerify { inner.deletePurposeStatus(1001L) }
        coVerify { inner.deletePendingActions(1001L) }
        coVerify(exactly = 0) { inner.upsertPurposeStatus(any()) }
        coVerify(exactly = 0) { inner.upsertEvents(any()) }
        coVerify(exactly = 0) { inner.insertPendingActions(any()) }
    }

    @Test
    fun delegatedQueries_reachTheUnderlyingDao() = runTest {
        dao.getRecord("c1")
        dao.getConsentHistory(42L)
        coVerify { inner.getRecord("c1") }
        coVerify { inner.getConsentHistory(42L) }
    }
}
