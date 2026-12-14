package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.app.Application
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import io.mockk.mockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentConfigDto
import org.piramalswasthya.sakhi.model.ConsentGuardianType
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.ConsentRepo

@OptIn(ExperimentalCoroutinesApi::class)
class ConsentCaptureViewModelGuardianTest : BaseViewModelTest() {

    @MockK
    private lateinit var application: Application

    @MockK
    private lateinit var consentRepo: ConsentRepo

    private val allModes = listOf(ConsentMode.SELF_READ, ConsentMode.READ_ALOUD, ConsentMode.WITNESSED)

    @Before
    override fun setUp() {
        super.setUp()
        val workManager = mockk<WorkManager>(relaxed = true)
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any()) } returns workManager
        every { workManager.getWorkInfosForUniqueWorkLiveData(any()) } returns
                MutableLiveData<List<WorkInfo>>(emptyList())

        val config = mockk<ConsentConfigCache>(relaxed = true)
        val notice = mockk<ConsentNoticeCache>(relaxed = true)
        every { notice.languageCode } returns "en"
        val dto = ConsentConfigDto(
            enabled = true,
            mandatory = true,
            modes = null,
            defaultMode = ConsentMode.SELF_READ,
            purposes = null,
            languages = null
        )
        every { consentRepo.observeConfig() } returns flowOf(config)
        every { consentRepo.observeNotices() } returns flowOf(listOf(notice))
        every { consentRepo.parseConfig(config) } returns dto
        every { consentRepo.modesFor(dto) } returns allModes
        every { consentRepo.purposesFor(any(), any()) } returns emptyList()
    }

    @MockK
    private lateinit var benRepo: BenRepo

    private fun buildVm(guardianOnly: Boolean?, extras: Map<String, Any> = emptyMap()) =
        ConsentCaptureViewModel(
            application,
            consentRepo,
            SavedStateHandle(
                (if (guardianOnly == null) emptyMap()
                else mapOf(ConsentCaptureViewModel.ARG_GUARDIAN_ONLY to guardianOnly)) + extras
            ),
            benRepo
        )

    private fun ben(first: String?, last: String?, gender: Gender?, phone: Long = 0L) =
        mockk<BenRegCache>(relaxed = true).also {
            every { it.firstName } returns first
            every { it.lastName } returns last
            every { it.gender } returns gender
            every { it.contactNumber } returns phone
        }

    @Test
    fun `guardian ben prefills the mother when guardian is selected`() = runTest {
        coEvery { benRepo.getBenFromId(7L) } returns ben("Sita", "Devi", Gender.FEMALE, 9876543210L)
        val vm = buildVm(true, mapOf(ConsentCaptureViewModel.ARG_GUARDIAN_BEN_ID to 7L))
        advanceUntilIdle()

        vm.selectLanguage("en")

        assertTrue(vm.isGuardian())
        assertEquals("Sita Devi", vm.selection.value.representativeName)
        assertEquals("Mother", vm.selection.value.representativeRelationship)
        assertEquals(ConsentGuardianType.PARENT, vm.selection.value.guardianType)
        assertEquals("9876543210", vm.selection.value.guardianPhone)

        vm.setGuardian(false)
        assertTrue(vm.isGuardian())
    }

    @Test
    fun `household head is prefilled only after guardian mode is picked`() = runTest {
        val household = mockk<HouseholdCache>(relaxed = true)
        every { household.benId } returns 11L
        coEvery { benRepo.getHousehold(3L) } returns household
        coEvery { benRepo.getBenFromId(11L) } returns ben("Ram", null, Gender.MALE)
        val vm = buildVm(
            null,
            mapOf<String, Any>(
                ConsentCaptureViewModel.ARG_GUARDIAN_HH_ID to 3L,
                ConsentCaptureViewModel.ARG_REL_TO_HEAD_ID to 8
            )
        )
        advanceUntilIdle()

        vm.selectLanguage("en")
        assertEquals("", vm.selection.value.representativeName)

        vm.selectMode(ConsentMode.WITNESSED)
        assertEquals("", vm.selection.value.representativeName)

        vm.setGuardian(true)
        assertEquals("Ram", vm.selection.value.representativeName)
        assertEquals("Father", vm.selection.value.representativeRelationship)
        assertEquals(ConsentGuardianType.PARENT, vm.selection.value.guardianType)
        assertEquals("", vm.selection.value.guardianPhone)

        vm.setGuardian(false)
        assertEquals("", vm.selection.value.representativeName)
        vm.setGuardian(true)

        vm.setRepresentativeName("Shyam")
        vm.selectMode(ConsentMode.SELF_READ)
        assertEquals("", vm.selection.value.representativeName)
    }

    @Test
    fun `self registration and lookup failure leave the fields empty`() = runTest {
        val vmSelf = buildVm(
            true,
            mapOf<String, Any>(
                ConsentCaptureViewModel.ARG_GUARDIAN_HH_ID to 3L,
                ConsentCaptureViewModel.ARG_REL_TO_HEAD_ID to 18
            )
        )
        advanceUntilIdle()
        vmSelf.selectLanguage("en")
        assertEquals("", vmSelf.selection.value.representativeName)

        coEvery { benRepo.getBenFromId(9L) } throws IllegalStateException("db")
        val vmFail = buildVm(true, mapOf(ConsentCaptureViewModel.ARG_GUARDIAN_BEN_ID to 9L))
        advanceUntilIdle()
        vmFail.selectLanguage("en")
        assertEquals("", vmFail.selection.value.representativeName)
    }

    @Test
    fun `guardian relationship is the inverse of the relation to head`() {
        val rel = ConsentCaptureViewModel.Companion::guardianRelationship
        assertEquals("Mother", rel(ConsentCaptureViewModel.REL_CHILD_OF_GUARDIAN, Gender.FEMALE))
        assertEquals("Father", rel(9, Gender.MALE))
        assertEquals("Daughter", rel(0, Gender.FEMALE))
        assertEquals("Brother", rel(3, Gender.MALE))
        assertEquals("Wife", rel(5, Gender.FEMALE))
        assertEquals("Aunt", rel(6, Gender.FEMALE))
        assertEquals("Grand Son", rel(10, Gender.MALE))
        assertEquals("Daughter in Law", rel(13, Gender.FEMALE))
        assertEquals("Grand Mother", rel(15, Gender.FEMALE))
        assertEquals("Father in Law", rel(16, Gender.MALE))
        assertEquals("Sister in Law", rel(21, Gender.FEMALE))
        assertEquals("", rel(20, Gender.MALE))
        assertEquals("", rel(8, Gender.TRANSGENDER))
        assertEquals("", rel(8, null))
    }

    @Test
    fun `guardian only offers just the guardian mode and selects it`() = runTest {
        val vm = buildVm(guardianOnly = true)
        advanceUntilIdle()

        val ready = vm.content.value as ConsentCaptureViewModel.Content.Ready
        assertEquals(listOf(ConsentMode.WITNESSED), ready.modes)
        assertTrue(vm.guardianOnly)

        vm.selectLanguage("en")
        assertEquals(ConsentMode.WITNESSED, vm.selection.value.mode)
        assertTrue(vm.isGuardian())
        assertFalse(vm.needsRecording())
    }

    @Test
    fun `without the argument every configured mode is offered`() = runTest {
        val vm = buildVm(guardianOnly = null)
        advanceUntilIdle()

        val ready = vm.content.value as ConsentCaptureViewModel.Content.Ready
        assertEquals(allModes, ready.modes)
        assertFalse(vm.guardianOnly)

        vm.selectLanguage("en")
        assertEquals(ConsentMode.SELF_READ, vm.selection.value.mode)
    }

    @Test
    fun `guardian only false behaves like the default`() = runTest {
        val vm = buildVm(guardianOnly = false)
        advanceUntilIdle()

        val ready = vm.content.value as ConsentCaptureViewModel.Content.Ready
        assertEquals(allModes, ready.modes)
    }
}
