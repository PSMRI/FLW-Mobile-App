package org.piramalswasthya.sakhi.ui.asha_supervisor.incentiveDashboard

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.LocationEntity
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.AmritApiService
import org.piramalswasthya.sakhi.repositories.UserRepo
import retrofit2.Response
import java.net.SocketTimeoutException

@OptIn(ExperimentalCoroutinesApi::class)
class IncentiveDashboardViewModelCoverageTest : BaseViewModelTest() {

    @MockK private lateinit var apiService: AmritApiService
    @MockK private lateinit var preferenceDao: PreferenceDao
    @MockK private lateinit var userRepo: UserRepo

    private lateinit var viewModel: IncentiveDashboardViewModel

    private val successJson = """
        {"status":"Success","statusCode":200,"errorMessage":null,
        "data":{"incentiveSummary":{"overDue":1,"rejected":0,"pending":2,"verified":3,"unclaimed":4},
        "location":{"district":"D","blockOrUlb":"B","locationType":"Rural","state":"S"},
        "totalAshaCount":7,"facilities":[],
        "supervisor":{"gender":"F","mobile":"9999999999","fullName":"Sup","userId":1}}}
    """.trimIndent()

    @Before
    override fun setUp() {
        super.setUp()
        viewModel = IncentiveDashboardViewModel(apiService, preferenceDao, userRepo)
    }

    private fun covUser() = User(
        userId = 1,
        name = "Supervisor",
        userName = "sup1",
        password = "pwd",
        role = "SUPERVISOR",
        serviceMapId = 1,
        state = LocationEntity(1, "State"),
        district = LocationEntity(2, "District"),
        block = LocationEntity(3, "Block"),
        villages = emptyList()
    )

    private fun covResponse(body: String?, successful: Boolean = true, code: Int = 200): Response<ResponseBody> {
        val response = mockk<Response<ResponseBody>>(relaxed = true)
        if (body == null) {
            every { response.body() } returns null
        } else {
            val responseBody = mockk<ResponseBody>(relaxed = true)
            every { responseBody.string() } returns body
            every { response.body() } returns responseBody
        }
        every { response.isSuccessful } returns successful
        every { response.code() } returns code
        return response
    }

    private fun subError(): String = (viewModel.subCenterData.value as SubCenterUiState.Error).message

    private fun dashError(): String = (viewModel.dashboardData.value as DashboardUiState.Error).message

    @Test
    fun getSubcenter_noUser_emitsError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns null
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("User not logged in", subError())
    }

    @Test
    fun getSubcenter_success_emitsData() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns covResponse(successJson)
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        val state = viewModel.subCenterData.value
        assertTrue(state is SubCenterUiState.Success)
        assertEquals(7, (state as SubCenterUiState.Success).data.totalAshaCount)
        coVerify { apiService.getSubCenterDashboard(mapOf("month" to 1, "year" to 2026)) }
    }

    @Test
    fun getSubcenter_successStatusWithNullData_emitsDefaultError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns
            covResponse("""{"status":"Success","statusCode":200,"errorMessage":null,"data":null}""")
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Something went wrong", subError())
    }

    @Test
    fun getSubcenter_failureWithMessage_emitsMessage() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns
            covResponse("""{"status":"Failed","statusCode":400,"errorMessage":"Bad","data":null}""")
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Bad", subError())
    }

    @Test
    fun getSubcenter_nullBody_emitsDefaultError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns covResponse(null)
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Something went wrong", subError())
    }

    @Test
    fun getSubcenter_status401_refreshFails_emitsSessionExpired() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns
            covResponse("""{"status":"Failed","statusCode":401,"errorMessage":null,"data":null}""")
        coEvery { userRepo.refreshTokenTmc(any(), any()) } returns false
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Session expired, please login again", subError())
    }

    @Test
    fun getSubcenter_status5002_refreshSucceeds_retriesThenExpires() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns
            covResponse("""{"status":"Failed","statusCode":5002,"errorMessage":null,"data":null}""")
        coEvery { userRepo.refreshTokenTmc(any(), any()) } returns true
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Session expired, please login again", subError())
        coVerify(exactly = 1) { userRepo.refreshTokenTmc("sup1", "pwd") }
        coVerify(exactly = 2) { apiService.getSubCenterDashboard(any()) }
    }

    @Test
    fun getSubcenter_status401_retryFlagSet_skipsRefresh() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns
            covResponse("""{"status":"Failed","statusCode":401,"errorMessage":null,"data":null}""")
        viewModel.getSubcenter(1, 2026, isRetry = true)
        advanceUntilIdle()
        assertEquals("Session expired, please login again", subError())
        coVerify(exactly = 0) { userRepo.refreshTokenTmc(any(), any()) }
    }

    @Test
    fun getSubcenter_http500_emitsServerError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns covResponse("", successful = false, code = 500)
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Server error: 500", subError())
    }

    @Test
    fun getSubcenter_http401_refreshSucceeds_retries() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns covResponse("", successful = false, code = 401)
        coEvery { userRepo.refreshTokenTmc(any(), any()) } returns true
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Server error: 401", subError())
        coVerify(exactly = 2) { apiService.getSubCenterDashboard(any()) }
    }

    @Test
    fun getSubcenter_http401_refreshFails_emitsServerError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns covResponse("", successful = false, code = 401)
        coEvery { userRepo.refreshTokenTmc(any(), any()) } returns false
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Server error: 401", subError())
        coVerify(exactly = 1) { apiService.getSubCenterDashboard(any()) }
    }

    @Test
    fun getSubcenter_http401_withRetryFlag_emitsServerError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } returns covResponse("", successful = false, code = 401)
        viewModel.getSubcenter(1, 2026, isRetry = true)
        advanceUntilIdle()
        assertEquals("Server error: 401", subError())
        coVerify(exactly = 0) { userRepo.refreshTokenTmc(any(), any()) }
    }

    @Test
    fun getSubcenter_timeout_emitsTimeoutError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } throws SocketTimeoutException("t")
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Timeout error, please try again", subError())
    }

    @Test
    fun getSubcenter_exceptionWithMessage_emitsMessage() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } throws IllegalStateException("boom")
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("boom", subError())
    }

    @Test
    fun getSubcenter_exceptionWithoutMessage_emitsUnknown() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getSubCenterDashboard(any()) } throws IllegalStateException()
        viewModel.getSubcenter(1, 2026)
        advanceUntilIdle()
        assertEquals("Unknown error occurred", subError())
    }

    @Test
    fun fetchDashboard_exceptionWithoutMessage_emitsUnknown() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getAshaSupervisorDashboard(any()) } throws IllegalStateException()
        viewModel.fetchDashboard(1, 2026, 3)
        advanceUntilIdle()
        assertEquals("Unknown error occurred", dashError())
    }

    @Test
    fun fetchDashboard_nullBody_emitsDefaultError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getAshaSupervisorDashboard(any()) } returns covResponse(null)
        viewModel.fetchDashboard(1, 2026, 3)
        advanceUntilIdle()
        assertEquals("Something went wrong", dashError())
    }

    @Test
    fun fetchDashboard_successStatusWithNullData_emitsDefaultError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getAshaSupervisorDashboard(any()) } returns
            covResponse("""{"status":"Success","statusCode":200,"errorMessage":null,"data":null}""")
        viewModel.fetchDashboard(1, 2026, 3)
        advanceUntilIdle()
        assertEquals("Something went wrong", dashError())
    }

    @Test
    fun fetchDashboard_status401_withRetryFlag_skipsRefresh() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getAshaSupervisorDashboard(any()) } returns
            covResponse("""{"status":"Failed","statusCode":401,"errorMessage":null,"data":null}""")
        viewModel.fetchDashboard(1, 2026, 3, isRetry = true)
        advanceUntilIdle()
        assertEquals("Session expired, please login again", dashError())
        coVerify(exactly = 0) { userRepo.refreshTokenTmc(any(), any()) }
    }

    @Test
    fun fetchDashboard_http401_withRetryFlag_emitsServerError() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getAshaSupervisorDashboard(any()) } returns covResponse("", successful = false, code = 401)
        viewModel.fetchDashboard(1, 2026, 3, isRetry = true)
        advanceUntilIdle()
        assertEquals("Server error: 401", dashError())
        coVerify(exactly = 0) { userRepo.refreshTokenTmc(any(), any()) }
    }

    @Test
    fun fetchDashboard_success_sendsFacilityId() = runTest {
        every { preferenceDao.getLoggedInUser() } returns covUser()
        coEvery { apiService.getAshaSupervisorDashboard(any()) } returns covResponse(successJson)
        viewModel.fetchDashboard(2, 2025, 9)
        advanceUntilIdle()
        assertTrue(viewModel.dashboardData.value is DashboardUiState.Success)
        coVerify { apiService.getAshaSupervisorDashboard(mapOf("month" to 2, "year" to 2025, "facilityId" to 9)) }
    }

    @Test
    fun uiStates_dataClassMembers() {
        assertNotNull(viewModel.subCenterData)
        val e1 = SubCenterUiState.Error("a")
        assertEquals(e1, SubCenterUiState.Error("a"))
        assertEquals(e1.hashCode(), SubCenterUiState.Error("a").hashCode())
        assertTrue(e1.toString().contains("a"))
        assertEquals("b", e1.copy(message = "b").message)
        assertNotNull(SubCenterUiState.Loading)
        assertNotNull(DashboardUiState.Loading)
    }
}
