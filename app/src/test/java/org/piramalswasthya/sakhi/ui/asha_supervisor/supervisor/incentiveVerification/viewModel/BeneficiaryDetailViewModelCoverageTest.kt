package org.piramalswasthya.sakhi.ui.asha_supervisor.supervisor.incentiveVerification.viewModel

import io.mockk.coEvery
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.LocationEntity
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.AmritApiService
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class BeneficiaryDetailViewModelCoverageTest : BaseViewModelTest() {

    @MockK private lateinit var apiService: AmritApiService
    @MockK private lateinit var preferenceDao: PreferenceDao

    private lateinit var viewModel: BeneficiaryDetailViewModel

    private val jsonMediaType = "application/json".toMediaTypeOrNull()
    private fun body(json: String) = json.toResponseBody(jsonMediaType)

    private val user = User(
        userId = 1,
        name = "Asha",
        userName = "asha1",
        password = "pwd",
        role = "ASHA",
        serviceMapId = 1,
        state = LocationEntity(7, "State"),
        district = LocationEntity(2, "District"),
        block = LocationEntity(3, "Block"),
        villages = emptyList()
    )

    @Before
    override fun setUp() {
        super.setUp()
        viewModel = BeneficiaryDetailViewModel(apiService, preferenceDao)
    }

    private fun actionState() = viewModel.actionState.value

    @Test
    fun verifyBeneficiaries_success_usesFilterMonthAndYear() = runTest {
        every { preferenceDao.getLoggedInUser() } returns user
        coEvery { apiService.getActivityDetailRecords(any()) } returns Response.success(body("""{"statusCode":5000}"""))
        val captured = slot<Map<String, Any>>()
        coEvery { apiService.updateApprovalStatus(capture(captured)) } returns
            Response.success(body("""{"statusCode":200,"updatedRecords":3}"""))
        viewModel.fetchBeneficiaries(1, 4, 2026, 9, 102)
        advanceUntilIdle()
        viewModel.verifyBeneficiaries(5, listOf(10L, 11L))
        advanceUntilIdle()
        assertEquals(ActionState.Success("Successfully verified 3 records"), actionState())
        assertEquals(5, captured.captured["ashaId"])
        assertEquals(4, captured.captured["month"])
        assertEquals(2026, captured.captured["year"])
        assertEquals(101, captured.captured["approvalStatus"])
        assertEquals("10,11", captured.captured["incentiveIds"])
        assertEquals("", captured.captured["reason"])
    }

    @Test
    fun verifyBeneficiaries_successWithoutUpdatedRecords_reportsZero() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } returns Response.success(body("""{"statusCode":200}"""))
        viewModel.verifyBeneficiaries(1, emptyList())
        advanceUntilIdle()
        assertEquals(ActionState.Success("Successfully verified 0 records"), actionState())
    }

    @Test
    fun verifyBeneficiaries_non200Status_emitsVerificationFailed() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } returns Response.success(body("""{"statusCode":500}"""))
        viewModel.verifyBeneficiaries(1, listOf(1L))
        advanceUntilIdle()
        assertEquals(ActionState.Error("Verification failed"), actionState())
    }

    @Test
    fun verifyBeneficiaries_nullBody_emitsVerificationFailed() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } returns Response.success<ResponseBody>(null)
        viewModel.verifyBeneficiaries(1, listOf(1L))
        advanceUntilIdle()
        assertEquals(ActionState.Error("Verification failed"), actionState())
    }

    @Test
    fun verifyBeneficiaries_httpError_emitsServerError() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } returns Response.error(503, body(""))
        viewModel.verifyBeneficiaries(1, listOf(1L))
        advanceUntilIdle()
        assertEquals(ActionState.Error("Server error: 503"), actionState())
    }

    @Test
    fun verifyBeneficiaries_exceptionWithMessage_emitsMessage() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } throws RuntimeException("boom")
        viewModel.verifyBeneficiaries(1, listOf(1L))
        advanceUntilIdle()
        assertEquals(ActionState.Error("boom"), actionState())
    }

    @Test
    fun verifyBeneficiaries_exceptionWithoutMessage_emitsUnknown() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } throws RuntimeException()
        viewModel.verifyBeneficiaries(1, listOf(1L))
        advanceUntilIdle()
        assertEquals(ActionState.Error("Unknown error"), actionState())
    }

    @Test
    fun verifyBeneficiaries_invalidJson_emitsErrorFromException() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } returns Response.success(body("not-json"))
        viewModel.verifyBeneficiaries(1, listOf(1L))
        advanceUntilIdle()
        assertTrue(actionState() is ActionState.Error)
    }

    @Test
    fun rejectBeneficiaries_success_sendsReasons() = runTest {
        val captured = slot<Map<String, Any>>()
        coEvery { apiService.updateApprovalStatus(capture(captured)) } returns
            Response.success(body("""{"statusCode":200,"updatedRecords":2}"""))
        viewModel.rejectBeneficiaries(8, listOf(3L, 4L), "R", "O")
        advanceUntilIdle()
        assertEquals(ActionState.Success("Successfully rejected 2 records"), actionState())
        assertEquals(103, captured.captured["approvalStatus"])
        assertEquals("R", captured.captured["reason"])
        assertEquals("O", captured.captured["otherReason"])
        assertEquals("3,4", captured.captured["incentiveIds"])
        assertEquals(0, captured.captured["month"])
        assertEquals(0, captured.captured["year"])
    }

    @Test
    fun rejectBeneficiaries_non200Status_emitsRejectionFailed() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } returns Response.success(body("""{"statusCode":400}"""))
        viewModel.rejectBeneficiaries(1, listOf(1L), "r", "")
        advanceUntilIdle()
        assertEquals(ActionState.Error("Rejection failed"), actionState())
    }

    @Test
    fun rejectBeneficiaries_nullBody_emitsRejectionFailed() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } returns Response.success<ResponseBody>(null)
        viewModel.rejectBeneficiaries(1, listOf(1L), "r", "")
        advanceUntilIdle()
        assertEquals(ActionState.Error("Rejection failed"), actionState())
    }

    @Test
    fun rejectBeneficiaries_httpError_emitsServerError() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } returns Response.error(404, body(""))
        viewModel.rejectBeneficiaries(1, listOf(1L), "r", "")
        advanceUntilIdle()
        assertEquals(ActionState.Error("Server error: 404"), actionState())
    }

    @Test
    fun rejectBeneficiaries_exceptionWithMessage_emitsMessage() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } throws IllegalStateException("bad")
        viewModel.rejectBeneficiaries(1, listOf(1L), "r", "")
        advanceUntilIdle()
        assertEquals(ActionState.Error("bad"), actionState())
    }

    @Test
    fun rejectBeneficiaries_exceptionWithoutMessage_emitsUnknown() = runTest {
        coEvery { apiService.updateApprovalStatus(any()) } throws IllegalStateException()
        viewModel.rejectBeneficiaries(1, listOf(1L), "r", "")
        advanceUntilIdle()
        assertEquals(ActionState.Error("Unknown error"), actionState())
    }

    @Test
    fun fetchBeneficiaries_exceptionWithoutMessage_emitsUnknown() = runTest {
        every { preferenceDao.getLoggedInUser() } returns user
        coEvery { apiService.getActivityDetailRecords(any()) } throws RuntimeException()
        viewModel.fetchBeneficiaries(1, 1, 2026, 1, 102)
        advanceUntilIdle()
        assertEquals(BeneficiaryUiState.Error("Unknown error"), viewModel.uiState.value)
    }

    @Test
    fun fetchBeneficiaries_nullBody_emitsEmptyResponse() = runTest {
        every { preferenceDao.getLoggedInUser() } returns user
        coEvery { apiService.getActivityDetailRecords(any()) } returns Response.success<ResponseBody>(null)
        viewModel.fetchBeneficiaries(1, 1, 2026, 1, 102)
        advanceUntilIdle()
        assertEquals(BeneficiaryUiState.Error("Empty response"), viewModel.uiState.value)
    }

    @Test
    fun fetchBeneficiaries_unknownStatusWithoutMessage_emitsUnknown() = runTest {
        every { preferenceDao.getLoggedInUser() } returns user
        coEvery { apiService.getActivityDetailRecords(any()) } returns Response.success(body("""{"statusCode":401}"""))
        viewModel.fetchBeneficiaries(1, 1, 2026, 1, 102)
        advanceUntilIdle()
        assertEquals(BeneficiaryUiState.Error("Unknown error"), viewModel.uiState.value)
    }

    @Test
    fun fetchBeneficiaries_success_sortsDescendingAndSendsVillage() = runTest {
        every { preferenceDao.getLoggedInUser() } returns user
        val captured = slot<Map<String, Any>>()
        coEvery { apiService.getActivityDetailRecords(capture(captured)) } returns Response.success(
            body("""{"statusCode":200,"data":[{"id":1,"activityId":1,"ashaId":1,"benId":1,"amount":1},{"id":5,"activityId":1,"ashaId":1,"benId":2,"amount":1}]}""")
        )
        viewModel.fetchBeneficiaries(2, 3, 2025, 4, 101)
        advanceUntilIdle()
        val records = (viewModel.uiState.value as BeneficiaryUiState.Success).records
        assertEquals(listOf(5L, 1L), records.map { it.id })
        assertEquals(7, captured.captured["villageID"])
        assertEquals(101, captured.captured["approvalStatus"])
    }
}
