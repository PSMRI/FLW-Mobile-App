package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.tpt.list

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.model.BenBasicDomain
import org.piramalswasthya.sakhi.model.TBSuspectedCache
import org.piramalswasthya.sakhi.model.dynamicEntity.BenWithTbReferralFollowUpDomain
import org.piramalswasthya.sakhi.model.dynamicEntity.TBReferralFollowUpEntity
import org.piramalswasthya.sakhi.model.dynamicEntity.TPTFollowUpEntity
import org.piramalswasthya.sakhi.repositories.dynamicRepo.TBReferralFollowUpRepository
import org.piramalswasthya.sakhi.repositories.dynamicRepo.TPTStartRepository

@OptIn(ExperimentalCoroutinesApi::class)
class TPTListViewModelTest : BaseViewModelTest() {

    private val referralRepository = mockk<TBReferralFollowUpRepository>()
    private val tptRepository = mockk<TPTStartRepository>()

    private fun ben(id: Long, name: String): BenBasicDomain {
        val ben = mockk<BenBasicDomain>()
        every { ben.benId } returns id
        every { ben.age } returns "30 YEARS"
        every { ben.familyHeadName } returns "Head"
        every { ben.benFullName } returns name
        every { ben.spouseName } returns null
        every { ben.fatherName } returns null
        every { ben.mobileNo } returns "9999999999"
        every { ben.gender } returns "MALE"
        every { ben.rchId } returns null
        return ben
    }

    private fun visit(benId: Long, followUpNo: Int, json: String) = TPTFollowUpEntity(
        benId = benId,
        houseHoldId = 1L,
        visitNo = 1,
        followUpNo = followUpNo,
        treatmentType = "3HP",
        treatmentStartDate = "01-01-2025",
        followUpDate = "01-02-2025",
        fieldsJson = json
    )

    @Test
    fun benList_attachesSortedFollowUpHistoryPerBeneficiary() = runTest {
        val referral = TBReferralFollowUpEntity(
            benId = 1L,
            houseHoldId = 1L,
            referredOnDate = "01-01-2025",
            followUpDate = "02-01-2025",
            followUpStatus = "RECOMMEND_TPT",
            fieldsJson = "{}"
        )
        val suspected = mockk<TBSuspectedCache>()
        val first = BenWithTbReferralFollowUpDomain(ben(1L, "Ramesh Kumar"), referral, suspected)
        val second = BenWithTbReferralFollowUpDomain(ben(2L, "Sita Devi"), null, null)
        val histories = listOf(
            visit(1L, 3, "{}"),
            visit(1L, 0, """{"monthly_follow_up":"Month-1"}"""),
            visit(1L, 0, "not json"),
            visit(1L, 0, """{"monthly_follow_up":"none"}"""),
            visit(2L, 2, "{}"),
            visit(3L, 1, "{}")
        )
        every { referralRepository.observeRecommendedTpt } returns flowOf(listOf(first, second))
        every { tptRepository.observeAllFollowUps() } returns flowOf(histories)
        val viewModel = TPTListViewModel(referralRepository, tptRepository)

        val items = viewModel.benList.first()

        assertEquals(2, items.size)
        val firstItem = items[0]
        assertEquals(2, firstItem.followUpHistory.size)
        assertEquals(0, firstItem.followUpHistory[0].followUpNo)
        assertEquals(3, firstItem.followUpHistory[1].followUpNo)
        assertSame(first.ben, firstItem.ben)
        assertSame(suspected, firstItem.tbSuspected)
        assertEquals(referral, firstItem.referralFollowUps)
        val secondItem = items[1]
        assertEquals(1, secondItem.followUpHistory.size)
        assertNull(secondItem.tbSuspected)
        assertNull(secondItem.referralFollowUps)
    }

    @Test
    fun filterText_limitsListToMatchingBeneficiary() = runTest {
        val first = BenWithTbReferralFollowUpDomain(ben(1L, "Ramesh Kumar"), null, null)
        val second = BenWithTbReferralFollowUpDomain(ben(2L, "Sita Devi"), null, null)
        every { referralRepository.observeRecommendedTpt } returns flowOf(listOf(first, second))
        every { tptRepository.observeAllFollowUps() } returns flowOf(emptyList())
        val viewModel = TPTListViewModel(referralRepository, tptRepository)

        viewModel.filterText("sita")
        advanceUntilIdle()
        val items = viewModel.benList.first()

        assertEquals(1, items.size)
        assertSame(second.ben, items[0].ben)
        assertTrue(items[0].followUpHistory.isEmpty())
    }

    @Test
    fun benList_withEmptySources_isEmpty() = runTest {
        every { referralRepository.observeRecommendedTpt } returns flowOf(emptyList())
        every { tptRepository.observeAllFollowUps() } returns flowOf(emptyList())
        val viewModel = TPTListViewModel(referralRepository, tptRepository)

        assertTrue(viewModel.benList.first().isEmpty())
    }
}
