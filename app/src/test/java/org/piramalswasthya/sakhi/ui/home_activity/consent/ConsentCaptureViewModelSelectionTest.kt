package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.app.Application
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.ConsentAccessResult
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentConfigDto
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.model.ConsentGuardianType
import org.piramalswasthya.sakhi.model.ConsentGuardianVerification
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentPurpose
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.work.WorkerUtils
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ConsentCaptureViewModelSelectionTest : BaseViewModelTest() {

    @get:Rule
    val tmp = TemporaryFolder()

    @MockK
    private lateinit var application: Application

    @MockK
    private lateinit var consentRepo: ConsentRepo

    @MockK
    private lateinit var benRepo: BenRepo

    private lateinit var workInfos: MutableLiveData<List<WorkInfo>>

    private val allModes = listOf(ConsentMode.SELF_READ, ConsentMode.READ_ALOUD, ConsentMode.WITNESSED)

    private val config = ConsentConfigCache(ConsentContext.REGISTRATION, 1, 2, "{}", 0L)

    private val en = notice("en", declaration = "I agree", representative = "On behalf")

    private val hi = notice("hi", declaration = " ", representative = null)

    private val purposes = listOf(
        ConsentPurpose("P-REG", "Registration", null, true),
        ConsentPurpose("P-REM", "Reminders", null, false),
    )

    private val configFlow = MutableStateFlow<ConsentConfigCache?>(config)
    private val noticesFlow = MutableStateFlow(listOf(en, hi))
    private var dto = dto(ConsentMode.SELF_READ)
    private var modes = allModes
    private var parseFails = false

    private fun notice(code: String, declaration: String?, representative: String?, version: Long = 7L) =
        ConsentNoticeCache(
            context = ConsentContext.REGISTRATION,
            languageCode = code,
            languageName = code,
            projectId = 1,
            noticeVersionId = version,
            body = "Body",
            textHash = "hash-$code",
            dataItems = null,
            retention = null,
            recipients = null,
            withdrawalInfo = null,
            grievanceInfo = null,
            declaration = declaration,
            representativeDeclaration = representative,
            purposesJson = "[]",
            grievanceJson = null,
            fetchedAt = 0L,
        )

    private fun dto(defaultMode: String?, enabled: Boolean? = true) = ConsentConfigDto(
        enabled = enabled,
        mandatory = true,
        modes = null,
        defaultMode = defaultMode,
        purposes = null,
        languages = null,
    )

    @Before
    override fun setUp() {
        super.setUp()
        val workManager = mockk<WorkManager>(relaxed = true)
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any()) } returns workManager
        workInfos = MutableLiveData<List<WorkInfo>>(emptyList())
        every { workManager.getWorkInfosForUniqueWorkLiveData(any()) } returns workInfos
        every { consentRepo.observeConfig() } returns configFlow
        every { consentRepo.observeNotices() } returns noticesFlow
        every { consentRepo.parseConfig(any()) } answers {
            if (parseFails) throw IllegalStateException("bad json") else dto
        }
        every { consentRepo.modesFor(any()) } answers { modes }
        every { consentRepo.purposesFor(any(), any()) } returns purposes
    }

    private fun buildVm(extras: Map<String, Any> = emptyMap()) =
        ConsentCaptureViewModel(application, consentRepo, SavedStateHandle(extras), benRepo)

    private fun recording(name: String) = tmp.newFile(name).apply { writeText("clip") }

    private fun ConsentCaptureViewModel.readAndGrant(language: String = "en") {
        selectLanguage(language)
        markNoticeRead()
        setPurposeGranted("P-REG", true)
    }

    private fun workInfo(state: WorkInfo.State) = mockk<WorkInfo>().also { every { it.state } returns state }

    @Test
    fun guardianRelationship_coversEveryRelation() {
        val rel = ConsentCaptureViewModel.Companion::guardianRelationship
        val expected = mapOf(
            listOf(ConsentCaptureViewModel.REL_CHILD_OF_GUARDIAN, 8, 9) to ("Father" to "Mother"),
            listOf(0, 1) to ("Son" to "Daughter"),
            listOf(2, 3) to ("Brother" to "Sister"),
            listOf(4, 5) to ("Husband" to "Wife"),
            listOf(6, 7) to ("Uncle" to "Aunt"),
            listOf(10, 11) to ("Grand Son" to "Grand Daughter"),
            listOf(12, 13) to ("Son in Law" to "Daughter in Law"),
            listOf(14, 15) to ("Grand Father" to "Grand Mother"),
            listOf(16, 17) to ("Father in Law" to "Mother in Law"),
            listOf(19, 21) to ("Brother in Law" to "Sister in Law"),
            listOf(18, 20, 22, 99) to ("" to ""),
        )
        expected.forEach { (ids, names) ->
            ids.forEach { id ->
                assertEquals(names.first, rel(id, Gender.MALE))
                assertEquals(names.second, rel(id, Gender.FEMALE))
                assertEquals("", rel(id, Gender.TRANSGENDER))
                assertEquals("", rel(id, null))
            }
        }
    }

    @Test
    fun guardianTypeFor_isParentOnlyForParents() {
        listOf(ConsentCaptureViewModel.REL_CHILD_OF_GUARDIAN, 8, 9).forEach {
            assertEquals(ConsentGuardianType.PARENT, ConsentCaptureViewModel.guardianTypeFor(it))
        }
        listOf(0, 4, 18, 21).forEach { assertNull(ConsentCaptureViewModel.guardianTypeFor(it)) }
        assertEquals(30, ConsentCaptureViewModel.MIN_RECORDING_SEC)
    }

    @Test
    fun content_isUnavailableUntilEverythingUsableIsCached() = runTest {
        configFlow.value = null
        val vm = buildVm()
        advanceUntilIdle()
        assertEquals(ConsentCaptureViewModel.Content.Unavailable, vm.content.value)
        assertNull(vm.currentNotice())
        assertNull(vm.currentNoticeKey())
        assertTrue(vm.currentPurposes().isEmpty())
        assertNull(vm.defaultMode())
        assertNull(vm.declarationText())

        configFlow.value = config
        noticesFlow.value = emptyList()
        advanceUntilIdle()
        assertEquals(ConsentCaptureViewModel.Content.Unavailable, vm.content.value)

        noticesFlow.value = listOf(en, hi)
        parseFails = true
        configFlow.value = config.copy(fetchedAt = 1L)
        advanceUntilIdle()
        assertEquals(ConsentCaptureViewModel.Content.Unavailable, vm.content.value)

        parseFails = false
        dto = dto(ConsentMode.SELF_READ, enabled = false)
        configFlow.value = config.copy(fetchedAt = 2L)
        advanceUntilIdle()
        assertEquals(ConsentCaptureViewModel.Content.Unavailable, vm.content.value)

        dto = dto(ConsentMode.SELF_READ, enabled = null)
        modes = emptyList()
        configFlow.value = config.copy(fetchedAt = 3L)
        advanceUntilIdle()
        assertEquals(ConsentCaptureViewModel.Content.Unavailable, vm.content.value)

        modes = allModes
        configFlow.value = config.copy(fetchedAt = 4L)
        advanceUntilIdle()
        assertTrue(vm.content.value is ConsentCaptureViewModel.Content.Ready)
    }

    @Test
    fun downloadState_followsTheWorkInfos() = runTest {
        val vm = buildVm()
        val seen = mutableListOf<ConsentCaptureViewModel.DownloadState>()
        vm.downloadState.observeForever { seen += it }

        workInfos.value = listOf(workInfo(WorkInfo.State.SUCCEEDED), workInfo(WorkInfo.State.RUNNING))
        workInfos.value = listOf(workInfo(WorkInfo.State.ENQUEUED))
        workInfos.value = listOf(workInfo(WorkInfo.State.BLOCKED))
        workInfos.value = listOf(workInfo(WorkInfo.State.FAILED))

        assertEquals(
            listOf(
                ConsentCaptureViewModel.DownloadState.IDLE,
                ConsentCaptureViewModel.DownloadState.RUNNING,
                ConsentCaptureViewModel.DownloadState.WAITING,
                ConsentCaptureViewModel.DownloadState.WAITING,
                ConsentCaptureViewModel.DownloadState.IDLE,
            ),
            seen
        )
    }

    @Test
    fun retryDownload_replacesTheQueuedWorker() = runTest {
        mockkObject(WorkerUtils)
        every { WorkerUtils.triggerConsentNoticePullWorker(any(), any()) } returns Unit
        val vm = buildVm()

        vm.retryDownload()

        verify { WorkerUtils.triggerConsentNoticePullWorker(application, true) }
    }

    @Test
    fun noticeReplacedBySync_restartsTheCapture() = runTest {
        val vm = buildVm()
        advanceUntilIdle()
        vm.readAndGrant()
        advanceUntilIdle()
        assertFalse(vm.noticeUpdated.value)

        configFlow.value = config.copy(fetchedAt = 9L)
        advanceUntilIdle()
        assertFalse(vm.noticeUpdated.value)
        assertTrue(vm.selection.value.noticeRead)

        noticesFlow.value = listOf(notice("en", "I agree", "On behalf", version = 8L), hi)
        advanceUntilIdle()

        assertTrue(vm.noticeUpdated.value)
        assertFalse(vm.selection.value.noticeRead)
        assertTrue(vm.selection.value.granted.isEmpty())
        assertEquals(vm.currentNoticeKey(), vm.selection.value.noticeKey)
        assertTrue(vm.selection.value.noticeKey!!.contains("|8|"))

        vm.onNoticeUpdatedShown()
        assertFalse(vm.noticeUpdated.value)

        vm.selectLanguage("xx")
        noticesFlow.value = listOf(en, hi)
        advanceUntilIdle()
        assertFalse(vm.noticeUpdated.value)
    }

    @Test
    fun defaultMode_fallsBackToTheFirstOfferedMode() = runTest {
        dto = dto("OTP")
        val vm = buildVm()
        advanceUntilIdle()
        assertEquals(ConsentMode.SELF_READ, vm.defaultMode())

        dto = dto(null)
        configFlow.value = config.copy(fetchedAt = 5L)
        advanceUntilIdle()
        assertEquals(ConsentMode.SELF_READ, vm.defaultMode())

        dto = dto(ConsentMode.WITNESSED)
        configFlow.value = config.copy(fetchedAt = 6L)
        advanceUntilIdle()
        assertEquals(ConsentMode.WITNESSED, vm.defaultMode())
        vm.selectLanguage("en")
        assertEquals(ConsentMode.WITNESSED, vm.selection.value.mode)
        vm.selectLanguage(null)
        assertNull(vm.selection.value.mode)
        assertNull(vm.selection.value.noticeKey)
    }

    @Test
    fun modeHelpers_describeEachMode() = runTest {
        val vm = buildVm()
        assertEquals(120, vm.maxRecordingSec(ConsentMode.READ_ALOUD))
        assertEquals(60, vm.maxRecordingSec(ConsentMode.SELF_READ))
        assertEquals(60, vm.maxRecordingSec(null))
        assertEquals(60, vm.maxRecordingSec())
        assertTrue(vm.needsRecording(ConsentMode.SELF_READ))
        assertTrue(vm.needsRecording(ConsentMode.READ_ALOUD))
        assertFalse(vm.needsRecording(ConsentMode.WITNESSED))
        assertFalse(vm.needsRecording())
        assertTrue(vm.isWitnessed(ConsentMode.WITNESSED))
        assertFalse(vm.isWitnessed())
        assertFalse(vm.isGuardian())
        assertFalse(vm.guardianOnly)
    }

    @Test
    fun selectionSetters_updateTheSelection() = runTest {
        val vm = buildVm()
        advanceUntilIdle()
        vm.selectLanguage("en")

        vm.markNoticeRead("old-key")
        assertFalse(vm.selection.value.noticeRead)
        vm.markNoticeRead(vm.currentNoticeKey())
        assertTrue(vm.selection.value.noticeRead)

        vm.setPurposeGranted("P-REM", true)
        vm.setPurposeGranted("P-REG", true)
        vm.setPurposeGranted("P-REM", false)
        assertEquals(setOf("P-REG"), vm.selection.value.granted)

        vm.setGuardianType(ConsentGuardianType.DISABILITY_GUARDIAN)
        vm.setGuardianPhone("9876543210")
        vm.setGuardianVerification(ConsentGuardianVerification.UNVERIFIED)
        vm.setWitnessName("W")
        vm.setWitnessRelationship("Neighbour")
        vm.setNotifyBySms(true)
        vm.setAgreed(true)
        vm.setRepresentativeName("Sita")
        vm.setRepresentativeRelationship("Mother")
        vm.setReadAloudAnswer(true)

        val s = vm.selection.value
        assertEquals(ConsentGuardianType.DISABILITY_GUARDIAN, s.guardianType)
        assertEquals("9876543210", s.guardianPhone)
        assertEquals(ConsentGuardianVerification.UNVERIFIED, s.guardianVerification)
        assertEquals("W", s.witnessName)
        assertEquals("Neighbour", s.witnessRelationship)
        assertTrue(s.notifyBySms)
        assertTrue(s.agreed)
        assertEquals("Sita", s.representativeName)
        assertEquals("Mother", s.representativeRelationship)
        assertEquals(true, s.readAloudAnswer)

        vm.selectMode(ConsentMode.SELF_READ)
        assertTrue(vm.selection.value.agreed)

        vm.selectMode(ConsentMode.READ_ALOUD)
        val reset = vm.selection.value
        assertFalse(reset.agreed)
        assertTrue(reset.noticeRead)
        assertEquals(setOf("P-REG"), reset.granted)
        assertTrue(reset.notifyBySms)
        assertEquals("", reset.witnessName)
        assertNull(reset.readAloudAnswer)
        assertEquals(ConsentMode.READ_ALOUD, reset.mode)

        vm.selectMode(ConsentMode.WITNESSED)
        vm.setGuardian(true)
        vm.setGuardian(true)
        assertTrue(vm.isGuardian())
    }

    @Test
    fun recordings_areReplacedDiscardedAndDeletedOnClear() = runTest {
        val fresh = File(tmp.root, "fresh.m4a")
        every { consentRepo.newRecordingFile() } returns fresh
        val vm = buildVm()
        assertEquals(fresh, vm.newRecordingFile())

        val first = recording("a.m4a")
        val second = recording("b.m4a")
        vm.setRecording(first, 40)
        vm.setRecording(second, 50)
        assertFalse(first.exists())
        assertEquals(second, vm.selection.value.recording)
        assertEquals(50, vm.selection.value.recordingDurationSec)

        vm.discardRecording()
        assertFalse(second.exists())
        assertNull(vm.selection.value.recording)
        assertEquals(0, vm.selection.value.recordingDurationSec)

        val third = recording("c.m4a")
        vm.setRecording(third, 35)
        ConsentCaptureViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }.invoke(vm)
        assertFalse(third.exists())
    }

    @Test
    fun missingRequirement_selfReadPath() = runTest {
        val vm = buildVm()
        advanceUntilIdle()
        assertEquals(R.string.dpdp_hint_choose_language, vm.missingRequirement())

        vm.selectLanguage("xx")
        assertEquals(R.string.dpdp_hint_choose_language, vm.missingRequirement())

        vm.selectLanguage("en")
        assertEquals(R.string.dpdp_hint_read_notice, vm.missingRequirement())

        vm.markNoticeRead()
        assertEquals(R.string.dpdp_hint_mandatory, vm.missingRequirement())

        vm.setPurposeGranted("P-REG", true)
        assertEquals(R.string.dpdp_hint_agree, vm.missingRequirement())

        vm.setAgreed(true)
        assertEquals(R.string.dpdp_hint_recording, vm.missingRequirement())

        vm.setRecording(recording("self.m4a"), 40)
        assertNull(vm.missingRequirement())

        vm.readAndGrant("hi")
        assertNull(vm.declarationText())
        assertEquals(R.string.dpdp_hint_no_declaration, vm.missingRequirement())
    }

    @Test
    fun missingRequirement_readAloudPath() = runTest {
        val vm = buildVm()
        advanceUntilIdle()
        vm.readAndGrant()
        vm.selectMode(ConsentMode.READ_ALOUD)
        assertEquals(R.string.dpdp_hint_recording, vm.missingRequirement())

        vm.setRecording(recording("aloud.m4a"), 90)
        assertEquals(R.string.dpdp_hint_answer, vm.missingRequirement())

        vm.setReadAloudAnswer(false)
        assertEquals(R.string.dpdp_hint_answer_no, vm.missingRequirement())

        vm.setReadAloudAnswer(true)
        assertNull(vm.missingRequirement())
    }

    @Test
    fun missingRequirement_witnessedPath() = runTest {
        val vm = buildVm()
        advanceUntilIdle()
        vm.readAndGrant()
        vm.selectMode(ConsentMode.WITNESSED)
        assertEquals(R.string.dpdp_hint_party, vm.missingRequirement())

        vm.setGuardian(false)
        assertEquals("I agree", vm.declarationText())
        assertEquals(R.string.dpdp_hint_witness, vm.missingRequirement())
        vm.setWitnessName("W")
        assertEquals(R.string.dpdp_hint_witness, vm.missingRequirement())
        vm.setWitnessRelationship("Neighbour")
        assertEquals(R.string.dpdp_hint_agree, vm.missingRequirement())
        vm.setAgreed(true)
        assertNull(vm.missingRequirement())

        vm.setGuardian(true)
        assertEquals("On behalf", vm.declarationText())
        assertEquals(ConsentGuardianType.PARENT, vm.selection.value.guardianType)
        assertEquals(R.string.dpdp_hint_representative, vm.missingRequirement())
        vm.setGuardianType(null)
        vm.setRepresentativeName("Sita")
        vm.setRepresentativeRelationship("Mother")
        vm.setGuardianPhone("9876543210")
        vm.setGuardianVerification(ConsentGuardianVerification.ID_SIGHTED)
        assertEquals(R.string.dpdp_hint_representative, vm.missingRequirement())
        vm.setGuardianType(ConsentGuardianType.PARENT)
        vm.setRepresentativeName(" ")
        assertEquals(R.string.dpdp_hint_representative, vm.missingRequirement())
        vm.setRepresentativeName("Sita")
        vm.setRepresentativeRelationship("")
        assertEquals(R.string.dpdp_hint_representative, vm.missingRequirement())
        vm.setRepresentativeRelationship("Mother")
        vm.setGuardianPhone("98765")
        assertEquals(R.string.dpdp_hint_representative, vm.missingRequirement())
        vm.setGuardianPhone("9876543210")
        vm.setGuardianVerification(null)
        assertEquals(R.string.dpdp_hint_representative, vm.missingRequirement())
        vm.setGuardianVerification(ConsentGuardianVerification.ID_SIGHTED)
        assertEquals(R.string.dpdp_hint_agree, vm.missingRequirement())
        vm.setAgreed(true)
        assertNull(vm.missingRequirement())

        vm.selectLanguage("hi")
        vm.markNoticeRead()
        vm.setPurposeGranted("P-REG", true)
        vm.selectMode(ConsentMode.WITNESSED)
        vm.setGuardian(true)
        assertNull(vm.declarationText())
        assertEquals(R.string.dpdp_hint_no_declaration, vm.missingRequirement())
    }

    @Test
    fun accept_selfRead_savesTheConsentOnce() = runTest {
        val captured = slot<ConsentRepo.Capture>()
        coEvery { consentRepo.saveConsent(capture(captured)) } returns "id-1"
        val vm = buildVm(mapOf("beneficiaryId" to 42L))
        advanceUntilIdle()
        vm.readAndGrant()
        vm.setPurposeGranted("P-EXTRA", true)
        vm.setAgreed(true)
        vm.setNotifyBySms(true)
        vm.setWitnessName("ignored")
        val clip = recording("accept.m4a")
        vm.setRecording(clip, 40)

        vm.accept()
        assertEquals(ConsentCaptureViewModel.SaveState.Saving, vm.saveState.value)
        vm.accept()
        advanceUntilIdle()

        assertEquals(ConsentCaptureViewModel.SaveState.Saved("id-1"), vm.saveState.value)
        coVerify(exactly = 1) { consentRepo.saveConsent(any()) }
        val c = captured.captured
        assertEquals(42L, c.beneficiaryId)
        assertEquals(en, c.notice)
        assertEquals(config, c.config)
        assertEquals(ConsentMode.SELF_READ, c.mode)
        assertEquals(purposes, c.purposes)
        assertEquals(setOf("P-REG"), c.grantedPurposeCodes)
        assertEquals("I agree", c.declarationText)
        assertFalse(c.isRepresentative)
        assertTrue(c.workerConfirmed)
        assertNull(c.representativeName)
        assertNull(c.representativeRelationship)
        assertNull(c.guardianType)
        assertNull(c.guardianPhone)
        assertNull(c.guardianVerification)
        assertNull(c.witnessName)
        assertNull(c.witnessRelationship)
        assertTrue(c.notifyBySms)
        assertEquals(clip, c.recording)
        assertEquals(40, c.recordingDurationSec)
        assertNull(vm.selection.value.recording)
        assertTrue(clip.exists())

        vm.onSaveFailedShown()
        assertEquals(ConsentCaptureViewModel.SaveState.Saved("id-1"), vm.saveState.value)
        vm.onSavedConsentDoesNotAllowTreatment()
        assertEquals(ConsentCaptureViewModel.SaveState.Idle, vm.saveState.value)
        vm.onSavedConsentDoesNotAllowTreatment()
        assertEquals(ConsentCaptureViewModel.SaveState.Idle, vm.saveState.value)
    }

    @Test
    fun accept_guardian_sendsTrimmedGuardianAndWitnessDetails() = runTest {
        val captured = slot<ConsentRepo.Capture>()
        coEvery { consentRepo.saveConsent(capture(captured)) } returns "id-2"
        val vm = buildVm(mapOf("beneficiaryId" to 0L))
        advanceUntilIdle()
        vm.readAndGrant()
        vm.selectMode(ConsentMode.WITNESSED)
        vm.setGuardian(true)
        vm.setRepresentativeName("  Sita  ")
        vm.setRepresentativeRelationship(" Mother ")
        vm.setGuardianPhone(" 9876543210 ")
        vm.setGuardianVerification(ConsentGuardianVerification.ID_SIGHTED)
        vm.setWitnessName(" W ")
        vm.setWitnessRelationship(" Neighbour ")
        vm.setAgreed(true)

        vm.accept()
        advanceUntilIdle()

        assertEquals(ConsentCaptureViewModel.SaveState.Saved("id-2"), vm.saveState.value)
        val c = captured.captured
        assertNull(c.beneficiaryId)
        assertTrue(c.isRepresentative)
        assertEquals("On behalf", c.declarationText)
        assertEquals("Sita", c.representativeName)
        assertEquals("Mother", c.representativeRelationship)
        assertEquals(ConsentGuardianType.PARENT, c.guardianType)
        assertEquals("9876543210", c.guardianPhone)
        assertEquals(ConsentGuardianVerification.ID_SIGHTED, c.guardianVerification)
        assertEquals("W", c.witnessName)
        assertEquals("Neighbour", c.witnessRelationship)
        assertNull(c.recording)
        assertNull(c.recordingDurationSec)
    }

    @Test
    fun accept_failure_isReportedThenCleared() = runTest {
        coEvery { consentRepo.saveConsent(any()) } throws IllegalStateException("db")
        val vm = buildVm()
        advanceUntilIdle()
        vm.readAndGrant()
        vm.setAgreed(true)
        vm.setRecording(recording("fail.m4a"), 40)

        vm.accept()
        advanceUntilIdle()

        assertEquals(ConsentCaptureViewModel.SaveState.Failed, vm.saveState.value)
        assertNotNull(vm.selection.value.recording)
        vm.onSaveFailedShown()
        assertEquals(ConsentCaptureViewModel.SaveState.Idle, vm.saveState.value)
        vm.onSaveFailedShown()
        assertEquals(ConsentCaptureViewModel.SaveState.Idle, vm.saveState.value)
    }

    @Test
    fun accept_incompleteOrUnavailable_doesNothing() = runTest {
        val vm = buildVm()
        advanceUntilIdle()
        vm.selectLanguage("en")

        vm.accept()
        advanceUntilIdle()

        assertEquals(ConsentCaptureViewModel.SaveState.Idle, vm.saveState.value)
        coVerify(exactly = 0) { consentRepo.saveConsent(any()) }
    }

    @Test
    fun checkTreatmentConsent_delegatesToTheRepo() = runTest {
        coEvery { consentRepo.checkTreatmentConsent(42L) } returns ConsentAccessResult(true)
        val vm = buildVm()

        assertTrue(vm.checkTreatmentConsent(42L).allowed)
    }

    @Test
    fun guardianPrefill_skipsAHouseholdWithoutAHead() = runTest {
        val household = mockk<HouseholdCache>(relaxed = true)
        every { household.benId } returns 0L
        coEvery { benRepo.getHousehold(3L) } returns household
        coEvery { benRepo.getHousehold(4L) } returns null
        val withoutHead = buildVm(
            mapOf(
                ConsentCaptureViewModel.ARG_GUARDIAN_ONLY to true,
                ConsentCaptureViewModel.ARG_GUARDIAN_HH_ID to 3L,
                ConsentCaptureViewModel.ARG_REL_TO_HEAD_ID to 0,
            )
        )
        val noHousehold = buildVm(
            mapOf(
                ConsentCaptureViewModel.ARG_GUARDIAN_ONLY to true,
                ConsentCaptureViewModel.ARG_GUARDIAN_HH_ID to 4L,
            )
        )
        advanceUntilIdle()

        withoutHead.selectLanguage("en")
        noHousehold.selectLanguage("en")

        assertEquals("", withoutHead.selection.value.representativeName)
        assertNull(withoutHead.selection.value.guardianType)
        assertEquals("", noHousehold.selection.value.representativeName)
        assertEquals(ConsentGuardianType.PARENT, noHousehold.selection.value.guardianType)
    }

    @Test
    fun guardianPrefill_dropsAnInvalidPhone_andKeepsTypedValues() = runTest {
        val guardian = mockk<BenRegCache>(relaxed = true)
        every { guardian.firstName } returns null
        every { guardian.lastName } returns "Devi"
        every { guardian.gender } returns Gender.FEMALE
        every { guardian.contactNumber } returns 12345L
        coEvery { benRepo.getBenFromId(7L) } returns guardian
        val vm = buildVm(
            mapOf<String, Any>(
                ConsentCaptureViewModel.ARG_GUARDIAN_BEN_ID to 7L,
                ConsentCaptureViewModel.ARG_REL_TO_HEAD_ID to 9,
            )
        )
        advanceUntilIdle()
        vm.selectLanguage("en")
        vm.selectMode(ConsentMode.WITNESSED)

        vm.setGuardian(true)

        assertEquals("Devi", vm.selection.value.representativeName)
        assertEquals("Mother", vm.selection.value.representativeRelationship)
        assertEquals("", vm.selection.value.guardianPhone)

        vm.setRepresentativeName("Typed")
        vm.setGuardianPhone("9999999999")
        vm.setRepresentativeRelationship("Aunt")
        vm.setGuardian(false)
        vm.setGuardian(true)
        assertEquals("Devi", vm.selection.value.representativeName)
    }
}
