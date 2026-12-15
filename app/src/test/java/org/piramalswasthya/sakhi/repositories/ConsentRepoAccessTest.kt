package org.piramalswasthya.sakhi.repositories

import android.content.Context
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentAccessReason
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentPurposeDecisionCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentRecordWithDecisions
import org.piramalswasthya.sakhi.network.AmritApiService

class ConsentRepoAccessTest {

    @Test
    fun checkTreatmentConsent_missingHistory_isDeniedAsNotFound() = runBlocking {
        val repo = repository(history = emptyList())

        val result = repo.checkTreatmentConsent(42L)

        assertFalse(result.allowed)
        assertEquals(ConsentAccessReason.NOT_FOUND, result.reason)
    }

    @Test
    fun checkTreatmentConsent_grantedCurrentNotice_isAllowed() = runBlocking {
        val repo = repository(
            history = listOf(event(decision = "GRANT", noticeVersion = 7L)),
            notices = listOf(notice(version = 7L))
        )

        val result = repo.checkTreatmentConsent(42L)

        assertTrue(result.allowed)
        assertEquals(null, result.reason)
    }

    @Test
    fun checkTreatmentConsent_deniedDecision_returnsDeniedReason() = runBlocking {
        val repo = repository(history = listOf(event(decision = "DENY")))

        val result = repo.checkTreatmentConsent(42L)

        assertFalse(result.allowed)
        assertEquals(ConsentAccessReason.DENIED, result.reason)
    }

    @Test
    fun checkTreatmentConsent_withdrawnDecision_returnsWithdrawnReason() = runBlocking {
        val repo = repository(history = listOf(event(decision = "WITHDRAWN")))

        val result = repo.checkTreatmentConsent(42L)

        assertFalse(result.allowed)
        assertEquals(ConsentAccessReason.WITHDRAWN, result.reason)
    }

    @Test
    fun checkTreatmentConsent_changedNoticeVersion_requiresReconsent() = runBlocking {
        val repo = repository(
            history = listOf(event(decision = "GRANTED", noticeVersion = 7L)),
            notices = listOf(notice(version = 8L))
        )

        val result = repo.checkTreatmentConsent(42L)

        assertFalse(result.allowed)
        assertEquals(ConsentAccessReason.RECONSENT_REQUIRED, result.reason)
    }

    @Test
    fun checkTreatmentConsent_noLocalHistory_serverGranted_isAllowed() = runBlocking {
        val repo = repository(
            history = emptyList(),
            benRegId = 10703142L,
            serverStatus = listOf(serverStatus("P-TRT", "Treatment", "GRANTED"))
        )

        val result = repo.checkTreatmentConsent(42L)

        assertTrue(result.allowed)
        assertEquals(null, result.reason)
    }

    @Test
    fun checkTreatmentConsent_noLocalHistory_serverWithdrawn_returnsWithdrawnReason() = runBlocking {
        val repo = repository(
            history = emptyList(),
            benRegId = 10703142L,
            serverStatus = listOf(serverStatus("P-TRT", "Treatment", "WITHDRAWN"))
        )

        val result = repo.checkTreatmentConsent(42L)

        assertFalse(result.allowed)
        assertEquals(ConsentAccessReason.WITHDRAWN, result.reason)
    }

    @Test
    fun checkTreatmentConsent_onlyLocalPreferenceChange_usesServerTreatmentStatus() = runBlocking {
        // After a reinstall the worker turned off reminders: the phone now has a record, but it
        // says nothing about Treatment, which only the downloaded status knows.
        val preferenceChange = event(decision = "GRANT").let {
            ConsentRecordWithDecisions(
                it.record.copy(eventType = "PREFERENCE_CHANGE", mode = "PREFERENCE_CENTER", workerConfirmed = false),
                listOf(ConsentPurposeDecisionCache("local-1", "P-REM", "DENY", false)),
            )
        }
        val repo = repository(
            history = listOf(preferenceChange),
            benRegId = 10703142L,
            serverStatus = listOf(serverStatus("P-TRT", "Treatment", "GRANTED"))
        )

        val result = repo.checkTreatmentConsent(42L)

        assertTrue(result.allowed)
        assertEquals(null, result.reason)
    }

    @Test
    fun checkTreatmentConsent_acceptedLocalRegistrationWithoutTreatmentCode_isAllowedWithoutServer() = runBlocking {
        // Accepted registration consent on the phone, but no notice or decision names Treatment:
        // the local acceptance still counts, even if the downloaded status says otherwise.
        val accepted = event(decision = "GRANT").let {
            ConsentRecordWithDecisions(it.record, listOf(ConsentPurposeDecisionCache("local-1", "P-REG", "GRANT", true)))
        }
        val repo = repository(
            history = listOf(accepted),
            benRegId = 10703142L,
            serverStatus = listOf(serverStatus("P-TRT", "Treatment", "WITHDRAWN"))
        )

        val result = repo.checkTreatmentConsent(42L)

        assertTrue(result.allowed)
        assertEquals(null, result.reason)
    }

    @Test
    fun checkTreatmentConsent_noLocalHistory_serverHasNoTreatmentPurpose_isNotFound() = runBlocking {
        val repo = repository(
            history = emptyList(),
            benRegId = 10703142L,
            serverStatus = listOf(serverStatus("P-REG", "Registration", "GRANTED"))
        )

        val result = repo.checkTreatmentConsent(42L)

        assertFalse(result.allowed)
        assertEquals(ConsentAccessReason.NOT_FOUND, result.reason)
    }

    private fun serverStatus(code: String, name: String, status: String) = ConsentPurposeStatusCache(
        benRegId = 10703142L,
        purposeCode = code,
        name = name,
        isMandatory = true,
        isWithdrawable = false,
        status = status,
        validUntil = null,
        versionNo = 1,
    )

    private fun repository(
        history: List<ConsentRecordWithDecisions>,
        notices: List<ConsentNoticeCache> = emptyList(),
        benRegId: Long? = null,
        serverStatus: List<ConsentPurposeStatusCache> = emptyList(),
    ): ConsentRepo {
        val dao = mockk<ConsentDao>()
        coEvery { dao.getConsentHistory(42L) } returns history
        coEvery { dao.getNotices(ConsentContext.REGISTRATION) } returns notices
        coEvery { dao.getBenRegId(42L) } returns benRegId
        coEvery { dao.getPurposeStatus(any()) } returns serverStatus
        return ConsentRepo(
            mockk<Context>(relaxed = true),
            dao,
            mockk<AmritApiService>(relaxed = true),
            mockk<PreferenceDao>(relaxed = true),
            mockk<InAppDb>(relaxed = true),
            mockk<EvidenceFileEncryptor>(relaxed = true),
        )
    }

    private fun event(decision: String, noticeVersion: Long = 7L): ConsentRecordWithDecisions {
        val record = ConsentRecordCache(
            consentLocalId = "local-1",
            beneficiaryId = 42L,
            benRegId = null,
            context = ConsentContext.REGISTRATION,
            eventType = "NEW",
            consentingParty = "SELF",
            projectId = 1,
            configVersion = 1,
            noticeVersionId = noticeVersion,
            languageCode = "EN",
            textHash = "hash",
            mode = "SELF_READ",
            declarationText = "I agree",
            declarationWording = "PATIENT",
            workerConfirmed = true,
            representativeName = null,
            representativeRelationship = null,
            capturedBy = 1,
            capturedAt = System.currentTimeMillis(),
            syncState = SyncState.SYNCED,
        )
        return ConsentRecordWithDecisions(
            record,
            listOf(ConsentPurposeDecisionCache("local-1", "TREATMENT", decision, false))
        )
    }

    private fun notice(version: Long) = ConsentNoticeCache(
        context = ConsentContext.REGISTRATION,
        languageCode = "EN",
        languageName = "English",
        projectId = 1,
        noticeVersionId = version,
        body = "Consent notice",
        textHash = "hash-$version",
        dataItems = null,
        retention = null,
        recipients = null,
        withdrawalInfo = null,
        grievanceInfo = null,
        declaration = "I agree",
        representativeDeclaration = null,
        purposesJson = """[{"purposeCode":"TREATMENT","name":"Treatment","isMandatory":false}]""",
        grievanceJson = null,
        fetchedAt = System.currentTimeMillis(),
    )
}
