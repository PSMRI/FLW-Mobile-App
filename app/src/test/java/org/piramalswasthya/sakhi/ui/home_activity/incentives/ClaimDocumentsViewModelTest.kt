package org.piramalswasthya.sakhi.ui.home_activity.incentives

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.ClaimDocument
import org.piramalswasthya.sakhi.model.ClaimWithDocuments
import org.piramalswasthya.sakhi.model.IncentiveActivityCache
import org.piramalswasthya.sakhi.model.IncentiveDomain
import org.piramalswasthya.sakhi.model.IncentiveRecordCache
import org.piramalswasthya.sakhi.repositories.IncentiveClaimRepo
import org.piramalswasthya.sakhi.repositories.IncentiveReply
import org.piramalswasthya.sakhi.ui.claim_documents.ClaimDocumentStatus
import org.piramalswasthya.sakhi.ui.claim_documents.claimDocumentStatus
import org.piramalswasthya.sakhi.ui.claim_documents.formatClaimDate
import org.piramalswasthya.sakhi.ui.home_activity.incentives.ClaimDocumentsViewModel.State
import java.util.Calendar

@OptIn(ExperimentalCoroutinesApi::class)
class ClaimDocumentsViewModelTest : BaseViewModelTest() {

    private val repo = mockk<IncentiveClaimRepo>(relaxed = true)
    private val pref = mockk<PreferenceDao>(relaxed = true)
    private val document = ClaimDocument(1, false, "Ben", "/x/a.jpg", "image/jpeg")

    private fun viewModel() = ClaimDocumentsViewModel(repo, pref)

    private fun record(
        id: Long, month: Int = Calendar.NOVEMBER, status: Int = 102, benId: Long = 0, eligible: Boolean = true
    ): IncentiveRecordCache = mockk {
        every { this@mockk.id } returns id
        every { ashaId } returns 7
        every { activityId } returns 3
        every { approvalStatus } returns status
        every { this@mockk.benId } returns benId
        every { isEligible } returns eligible
        every { createdDate } returns
            Calendar.getInstance().apply { clear(); set(2026, month, 15) }.timeInMillis
    }

    private fun answer(vararg claims: ClaimWithDocuments, status: Int = 200) {
        coEvery { repo.getClaimDocuments(any()) } returns IncentiveReply(status, "msg", claims.toList())
    }

    @Test
    fun `asks once for each month and status and leaves unreported claims out`() = runTest {
        answer(
            ClaimWithDocuments(1, listOf(document)),
            ClaimWithDocuments(2, emptyList()),
            ClaimWithDocuments(3, null)
        )
        val vm = viewModel()
        vm.load(
            listOf(record(1), record(2), record(3, month = Calendar.DECEMBER), record(4, status = 103))
        )
        advanceUntilIdle()

        val documents = (vm.state.value as State.Loaded).documents
        assertEquals(mapOf(1L to listOf(document), 2L to emptyList()), documents)
        coVerify(exactly = 3) { repo.getClaimDocuments(any()) }
        coVerify {
            repo.getClaimDocuments(match {
                it["userId"] == 7 && it["month"] == 12 && it["year"] == 2026 &&
                    it["activityId"] == 3L && it["approvalStatus"] == 102
            })
        }
    }

    @Test
    fun `no record found is not a failure`() = runTest {
        answer(status = 5000)
        val vm = viewModel()
        vm.load(listOf(record(1)))
        advanceUntilIdle()
        assertEquals(State.Loaded(emptyMap()), vm.state.value)
    }

    @Test
    fun `an error or no internet is a failure and can be retried`() = runTest {
        val vm = viewModel()
        answer(status = 500)
        vm.load(listOf(record(1)))
        advanceUntilIdle()
        assertEquals(State.Failed, vm.state.value)

        coEvery { repo.getClaimDocuments(any()) } throws java.io.IOException("offline")
        vm.load(listOf(record(1)))
        advanceUntilIdle()
        assertEquals(State.Failed, vm.state.value)

        answer(ClaimWithDocuments(1, listOf(document)))
        vm.load(listOf(record(1)))
        advanceUntilIdle()
        assertTrue(vm.state.value is State.Loaded)
    }

    @Test
    fun `unknown is never shown as no document`() {
        assertEquals(ClaimDocumentStatus.Hidden, claimDocumentStatus(null, false))
        assertEquals(ClaimDocumentStatus.Hidden, claimDocumentStatus(emptyList(), true))
        assertEquals(ClaimDocumentStatus.NotUploaded, claimDocumentStatus(emptyList(), false))
        assertEquals(ClaimDocumentStatus.Available(1), claimDocumentStatus(listOf(document), true))
        assertEquals("", formatClaimDate(0))
    }

    private fun claim(record: IncentiveRecordCache, activityName: String = "MAA_QUARTERLY_MEETING"): IncentiveDomain {
        val activity = mockk<IncentiveActivityCache> { every { name } returns activityName }
        return IncentiveDomain(record, activity, null)
    }

    @Test
    fun `eligible meeting claims open only in Utprerona`() {
        val meeting = listOf(claim(record(1)))
        assertTrue(canOpenClaims(meeting, isMitanin = false, isUtprerona = true))
        assertFalse(canOpenClaims(meeting, isMitanin = false, isUtprerona = false))
        assertFalse(canOpenClaims(emptyList(), isMitanin = false, isUtprerona = true))

        listOf("MOBILE_BILL_REIMB", "ADDITIONAL_ASHA_INCENTIVE", "ASHA_MONTHLY_ROUTINE").forEach {
            val monthly = listOf(claim(record(1), it))
            assertFalse(canOpenClaims(monthly, isMitanin = false, isUtprerona = true))
        }
    }

    @Test
    fun `other claims open as before`() {
        assertTrue(canOpenClaims(listOf(claim(record(1, benId = 9))), isMitanin = true, isUtprerona = false))
        val notEligible = listOf(claim(record(1, eligible = false)))
        assertTrue(canOpenClaims(notEligible, isMitanin = false, isUtprerona = false))
        assertFalse(canOpenClaims(notEligible, isMitanin = true, isUtprerona = false))
    }
}
