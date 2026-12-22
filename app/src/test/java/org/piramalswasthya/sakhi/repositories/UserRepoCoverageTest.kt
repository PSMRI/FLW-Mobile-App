package org.piramalswasthya.sakhi.repositories

import com.google.firebase.perf.metrics.Trace
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseRepositoryTest
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.room.dao.BenDao
import org.piramalswasthya.sakhi.database.room.dao.ImmunizationDao
import org.piramalswasthya.sakhi.database.room.dao.SyncDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.GamificationConfigProvider
import org.piramalswasthya.sakhi.helpers.NetworkResponse
import org.piramalswasthya.sakhi.helpers.PerfTracer
import org.piramalswasthya.sakhi.model.Facility
import org.piramalswasthya.sakhi.model.FacilityData
import org.piramalswasthya.sakhi.model.FacilityLocation
import org.piramalswasthya.sakhi.model.LocationEntity
import org.piramalswasthya.sakhi.model.Supervisor
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.model.UserDetailsInResponse
import org.piramalswasthya.sakhi.model.UserNetworkResponse
import org.piramalswasthya.sakhi.network.AmritApiService
import org.piramalswasthya.sakhi.network.interceptors.TokenInsertTmcInterceptor
import retrofit2.HttpException
import retrofit2.Response
import java.lang.reflect.InvocationTargetException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
class UserRepoCoverageTest : BaseRepositoryTest() {

    @MockK private lateinit var benDao: BenDao
    @MockK private lateinit var db: InAppDb
    @MockK private lateinit var vaccineDao: ImmunizationDao
    @MockK private lateinit var preferenceDao: PreferenceDao
    @MockK private lateinit var syncDao: SyncDao
    @MockK private lateinit var amritApiService: AmritApiService
    @MockK private lateinit var gamificationConfigProvider: GamificationConfigProvider

    private lateinit var userRepo: UserRepo
    private lateinit var trace: Trace

    private val jsonMediaType = "application/json".toMediaTypeOrNull()

    private val fullLoginJson = """
        {"statusCode":200,"errorMessage":"","data":{
          "key":"amritKey","userID":5,"refreshToken":"rt","jwtToken":"jwt","designationID":3,"fullName":"Self Name",
          "facilityData":{
            "location":{"locationType":"Rural","district":"Dist","blockOrUlb":"Blk","state":"St"},
            "user":{"employeeId":"EMP1","demographics":{"gender":"F","dob":"1990-01-01","mobile":"999","email":"a@b.c"}},
            "facility":{"facilityName":"SC1","facilityType":"SC","facilityId":11},
            "facilities":[{"facilityName":"SC2","facilityType":"PHC","facilityId":12}],
            "supervisor":{"fullName":"Sup","employeeId":"SEMP","mobile":"888"}
          }
        }}
    """.trimIndent()

    @Before
    override fun setUp() {
        super.setUp()
        mockkObject(TokenInsertTmcInterceptor)
        every { TokenInsertTmcInterceptor.setToken(any()) } returns Unit
        every { TokenInsertTmcInterceptor.setJwt(any()) } returns Unit
        trace = mockk(relaxed = true)
        mockkObject(PerfTracer)
        every { PerfTracer.start(any()) } returns trace
        every { PerfTracer.stop(any()) } returns Unit
        userRepo = spyk(
            UserRepo(benDao, db, vaccineDao, preferenceDao, syncDao, amritApiService, gamificationConfigProvider),
            recordPrivateCalls = true
        )
        every { userRepo["encrypt"](any<String>()) } returns "enc"
    }

    private fun body(json: String) = json.toResponseBody(jsonMediaType)

    private fun details(facilityData: FacilityData?) = UserDetailsInResponse(
        userId = 5,
        name = "Test User",
        userName = "testuser",
        stateId = 4,
        stateName = "StateX",
        workingDistrictId = 2,
        workingDistrictName = "DistrictX",
        serviceProviderId = 1,
        roleId = 1,
        roleName = "ASHA",
        providerServiceMapId = 1,
        blockId = 1,
        blockName = "BlockX",
        villageId = "1",
        villageName = "VillageX",
        facilityData = facilityData
    )

    private fun stubUserDetails(facilityData: FacilityData?) {
        coEvery { amritApiService.getUserDetailsById(any()) } returns
            UserNetworkResponse(success = true, message = null, data = details(facilityData))
    }

    private fun stubLogin(json: String) {
        coEvery { amritApiService.getJwtToken(any()) } returns Response.success(body(json))
    }

    private fun httpException(code: Int) = HttpException(Response.error<String>(code, body("")))

    @Test
    fun authenticateUser_fullPayload_savesEverything() = runTest {
        stubLogin(fullLoginJson)
        stubUserDetails(
            FacilityData(
                location = FacilityLocation("D2", "B2", "Urban", "S2"),
                facility = Facility(21, "CHC", "FacName"),
                supervisor = Supervisor("777", "SupName", 33)
            )
        )
        val result = userRepo.authenticateUser("testuser", "pwd")
        assertTrue(result is NetworkResponse.Success)
        assertEquals("testuser", result.data?.userName)
        assertEquals("pwd", result.data?.password)
        verify { trace.putAttribute("result", "success") }
        verify { TokenInsertTmcInterceptor.setJwt("jwt") }
        verify { TokenInsertTmcInterceptor.setToken("amritKey") }
        verify { preferenceDao.registerJWTAmritToken("jwt") }
        verify { preferenceDao.registerRefreshToken("rt") }
        verify { preferenceDao.registerAmritToken("amritKey") }
        verify { preferenceDao.saveDesignationId(3) }
        verify { preferenceDao.saveLocationType("Rural") }
        verify { preferenceDao.saveEmployeeId("EMP1") }
        verify { preferenceDao.saveUserGender("F") }
        verify { preferenceDao.saveUserDob("1990-01-01") }
        verify { preferenceDao.saveUserMobile("999") }
        verify { preferenceDao.saveUserEmail("a@b.c") }
        verify { preferenceDao.saveSupervisorName("Self Name") }
        verify { preferenceDao.saveSupervisorId(5) }
        verify { preferenceDao.saveSupervisorDistrict("Dist") }
        verify { preferenceDao.saveSupervisorSubcenter("SC1") }
        verify { preferenceDao.saveSupervisorSubcenter("SC2") }
        verify { preferenceDao.saveFacilityId(12) }
        verify { preferenceDao.saveSupervisorEmpID("SEMP") }
        verify { preferenceDao.saveSupervisorContact("888") }
        verify { preferenceDao.registerUser(any()) }
        verify { preferenceDao.saveStateId(4) }
        verify { preferenceDao.saveSupervisorSubcenter("FacName") }
        verify { preferenceDao.saveFacilityId(21) }
        verify { preferenceDao.saveSupervisorFacilityType("CHC") }
        verify { preferenceDao.saveSupervisorName("SupName") }
        verify { preferenceDao.saveSupervisorId(33) }
        verify { preferenceDao.saveSupervisorContact("777") }
        verify { gamificationConfigProvider.onUserDetail(5, null) }
    }

    @Test
    fun authenticateUser_facilityDataWithoutOptionalSections() = runTest {
        stubLogin(
            """{"statusCode":200,"errorMessage":"","data":{"key":"k","userID":6,"refreshToken":"r","jwtToken":"j",
              "facilityData":{"user":{"employeeId":"E"},"facilities":[]}}}"""
        )
        stubUserDetails(
            FacilityData(
                location = null,
                facility = Facility(null, null, null),
                supervisor = Supervisor(null, null, null)
            )
        )
        val result = userRepo.authenticateUser("u", "p")
        assertTrue(result is NetworkResponse.Success)
        verify { preferenceDao.saveDesignationId(-1) }
        verify { preferenceDao.saveEmployeeId("E") }
        verify(exactly = 0) { preferenceDao.saveUserGender(any()) }
        verify(exactly = 0) { preferenceDao.saveLocationType(any()) }
        verify(exactly = 0) { preferenceDao.saveSupervisorEmpID(any()) }
        verify { preferenceDao.saveSupervisorSubcenter("") }
        verify { preferenceDao.saveFacilityId(0) }
        verify { preferenceDao.saveSupervisorFacilityType("") }
        verify { preferenceDao.saveSupervisorName("") }
        verify { preferenceDao.saveSupervisorId(-1) }
        verify { preferenceDao.saveSupervisorContact("") }
    }

    @Test
    fun authenticateUser_noFacilityData_returnsSuccess() = runTest {
        stubLogin("""{"statusCode":200,"errorMessage":"","data":{"key":"k","userID":6,"refreshToken":"r","jwtToken":"j"}}""")
        stubUserDetails(FacilityData(location = FacilityLocation(null, null, null, null), facility = null, supervisor = null))
        val result = userRepo.authenticateUser("u", "p")
        assertTrue(result is NetworkResponse.Success)
        verify(exactly = 0) { preferenceDao.saveEmployeeId(any()) }
        verify { preferenceDao.saveLocationType("") }
        verify { preferenceDao.saveSupervisorDistrict("") }
    }

    @Test
    fun authenticateUser_gamificationFailure_stillSucceeds() = runTest {
        stubLogin("""{"statusCode":200,"errorMessage":"","data":{"key":"k","userID":6,"refreshToken":"r","jwtToken":"j"}}""")
        stubUserDetails(null)
        every { gamificationConfigProvider.onUserDetail(any(), any()) } throws RuntimeException("x")
        val result = userRepo.authenticateUser("u", "p")
        assertTrue(result is NetworkResponse.Success)
    }

    @Test
    fun authenticateUser_status5002_returnsServerMessage() = runTest {
        stubLogin("""{"statusCode":5002,"errorMessage":"Login failed here"}""")
        val result = userRepo.authenticateUser("u", "p")
        assertTrue(result is NetworkResponse.Error)
        assertEquals("Login failed here", result.message)
        verify { trace.putAttribute("result", "error") }
    }

    @Test
    fun authenticateUser_status401_returnsInvalidCredentials() = runTest {
        stubLogin("""{"statusCode":401,"errorMessage":"x"}""")
        val result = userRepo.authenticateUser("u", "p")
        assertEquals("Invalid Username/password", result.message)
    }

    @Test
    fun authenticateUser_missingBody_returnsMissingDataMessage() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } returns Response.success<ResponseBody>(null)
        val result = userRepo.authenticateUser("u", "p")
        assertTrue(result is NetworkResponse.Error)
        assertTrue(result.message!!.startsWith("Response success but data missing"))
    }

    @Test
    fun authenticateUser_socketTimeout() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws SocketTimeoutException()
        assertEquals("Server timed out !", userRepo.authenticateUser("u", "p").message)
    }

    @Test
    fun authenticateUser_http401() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws httpException(401)
        assertEquals("Unauthorized: Invalid credentials", userRepo.authenticateUser("u", "p").message)
    }

    @Test
    fun authenticateUser_http500() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws httpException(500)
        assertEquals("Unable to connect to server!", userRepo.authenticateUser("u", "p").message)
    }

    @Test
    fun authenticateUser_connectException() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws ConnectException()
        assertEquals("Server refused connection !", userRepo.authenticateUser("u", "p").message)
    }

    @Test
    fun authenticateUser_unknownHost() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws UnknownHostException()
        assertEquals("Unable to connect to server !", userRepo.authenticateUser("u", "p").message)
    }

    @Test
    fun authenticateUser_exceptionWithoutMessage() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws RuntimeException()
        assertEquals("Something went wrong... Try again later", userRepo.authenticateUser("u", "p").message)
    }

    @Test
    fun authenticateUser_exceptionWithMessage() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws RuntimeException("oops")
        assertEquals("oops", userRepo.authenticateUser("u", "p").message)
    }

    @Test
    fun authenticateUser_nullTrace_stillWorks() = runTest {
        every { PerfTracer.start(any()) } returns null
        coEvery { amritApiService.getJwtToken(any()) } throws RuntimeException("oops")
        assertEquals("oops", userRepo.authenticateUser("u", "p").message)
    }

    @Test
    fun saveToken_success() = runTest {
        stubLogin(fullLoginJson)
        stubUserDetails(null)
        val result = userRepo.saveToken("testuser", "pwd")
        assertTrue(result is NetworkResponse.Success)
        coVerify { amritApiService.getUserDetailsById(5) }
    }

    @Test
    fun saveToken_status401_invalidCredentials() = runTest {
        stubLogin("""{"statusCode":401,"errorMessage":"x"}""")
        assertEquals("Invalid Username/password", userRepo.saveToken("u", "p").message)
    }

    @Test
    fun saveToken_exceptionWithMessage() = runTest {
        stubLogin("""{"statusCode":5002,"errorMessage":"nope"}""")
        assertEquals("nope", userRepo.saveToken("u", "p").message)
    }

    @Test
    fun saveToken_exceptionWithoutMessage() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws IllegalStateException()
        assertEquals("Something went wrong... Try again later", userRepo.saveToken("u", "p").message)
    }

    @Test
    fun saveToken_socketTimeout() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws SocketTimeoutException()
        assertEquals("Server timed out !", userRepo.saveToken("u", "p").message)
    }

    @Test
    fun saveToken_httpException() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws httpException(401)
        assertEquals("Unable to connect to server !", userRepo.saveToken("u", "p").message)
    }

    @Test
    fun saveToken_connectException() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws ConnectException()
        assertEquals("Server refused connection !", userRepo.saveToken("u", "p").message)
    }

    @Test
    fun saveToken_unknownHost() = runTest {
        coEvery { amritApiService.getJwtToken(any()) } throws UnknownHostException()
        assertEquals("Unable to connect to server !", userRepo.saveToken("u", "p").message)
    }

    private fun callOfflineLogin(userName: String, password: String): Boolean {
        val method = UserRepo::class.java.getDeclaredMethod("offlineLogin", String::class.java, String::class.java)
        method.isAccessible = true
        return method.invoke(userRepo, userName, password) as Boolean
    }

    private fun loggedIn() = User(
        userId = 1,
        name = "A",
        userName = "asha",
        password = "pw",
        role = "ASHA",
        serviceMapId = 1,
        state = LocationEntity(1, "S"),
        district = LocationEntity(2, "D"),
        block = LocationEntity(3, "B"),
        villages = emptyList()
    )

    @Test
    fun offlineLogin_noUser_returnsFalse() {
        every { preferenceDao.getLoggedInUser() } returns null
        assertFalse(callOfflineLogin("asha", "pw"))
    }

    @Test
    fun offlineLogin_matchingCredentials_setsTokenAndReturnsTrue() {
        every { preferenceDao.getLoggedInUser() } returns loggedIn()
        every { preferenceDao.getAmritToken() } returns "tok"
        assertTrue(callOfflineLogin("asha", "pw"))
        verify { TokenInsertTmcInterceptor.setToken("tok") }
    }

    @Test
    fun offlineLogin_matchingCredentialsWithoutToken_throws() {
        every { preferenceDao.getLoggedInUser() } returns loggedIn()
        every { preferenceDao.getAmritToken() } returns null
        val thrown = try {
            callOfflineLogin("asha", "pw")
            null
        } catch (e: InvocationTargetException) {
            e.targetException
        }
        assertTrue(thrown is IllegalStateException)
    }

    @Test
    fun offlineLogin_wrongPassword_throwsInvalid() {
        every { preferenceDao.getLoggedInUser() } returns loggedIn()
        val thrown = try {
            callOfflineLogin("asha", "bad")
            null
        } catch (e: InvocationTargetException) {
            e.targetException
        }
        assertEquals("Invalid Username/password", thrown?.message)
    }

    @Test
    fun offlineLogin_differentUser_returnsFalse() {
        every { preferenceDao.getLoggedInUser() } returns loggedIn()
        assertFalse(callOfflineLogin("other", "pw"))
    }

    @Test
    fun refreshTokenTmc_unsuccessfulWithoutErrorBody_returnsFalse() = runTest {
        every { preferenceDao.getRefreshToken() } returns "stored"
        val response = mockk<Response<ResponseBody>>(relaxed = true)
        every { response.isSuccessful } returns false
        every { response.code() } returns 500
        every { response.errorBody() } returns null
        coEvery { amritApiService.getRefreshToken(any()) } returns response
        assertFalse(userRepo.refreshTokenTmc("u", "p"))
    }

    @Test
    fun saveFirebaseToken_successWithNullBody_doesNotThrow() = runTest {
        coEvery { amritApiService.saveFirebaseToken(any()) } returns Response.success<ResponseBody>(null)
        userRepo.saveFirebaseToken(1, "t", "d")
        coVerify { amritApiService.saveFirebaseToken(mapOf("userId" to 1, "token" to "t")) }
    }

    @Test
    fun saveFirebaseToken_failureWithNullErrorBody_doesNotThrow() = runTest {
        val response = mockk<Response<ResponseBody>>(relaxed = true)
        every { response.isSuccessful } returns false
        every { response.errorBody() } returns null
        coEvery { amritApiService.saveFirebaseToken(any()) } returns response
        userRepo.saveFirebaseToken(1, "t", "d")
    }

    @Test
    fun clearFirebaseToken_successWithNullBody_doesNotThrow() = runTest {
        coEvery { amritApiService.clearFirebaseToken(any()) } returns Response.success<ResponseBody>(null)
        userRepo.clearFirebaseToken(2)
        coVerify { amritApiService.clearFirebaseToken(mapOf("userId" to 2)) }
    }

    @Test
    fun clearFirebaseToken_failureWithNullErrorBody_doesNotThrow() = runTest {
        val response = mockk<Response<ResponseBody>>(relaxed = true)
        every { response.isSuccessful } returns false
        every { response.errorBody() } returns null
        coEvery { amritApiService.clearFirebaseToken(any()) } returns response
        userRepo.clearFirebaseToken(2)
    }
}
