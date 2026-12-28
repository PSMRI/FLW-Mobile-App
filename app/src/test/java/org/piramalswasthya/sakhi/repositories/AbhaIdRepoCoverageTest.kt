package org.piramalswasthya.sakhi.repositories

import android.util.Base64
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseRepositoryTest
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.ABHAModel
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.AbhaApiService
import org.piramalswasthya.sakhi.network.AbhaGenerateAadhaarOtpRequest
import org.piramalswasthya.sakhi.network.AmritApiService
import org.piramalswasthya.sakhi.network.LoginGenerateOtpRequest
import org.piramalswasthya.sakhi.network.MapHIDtoBeneficiary
import org.piramalswasthya.sakhi.network.NetworkResult
import org.piramalswasthya.sakhi.network.SearchAbhaRequest
import retrofit2.Response
import java.io.IOException
import java.security.KeyPairGenerator

@OptIn(ExperimentalCoroutinesApi::class)
class AbhaIdRepoCoverageTest : BaseRepositoryTest() {

    @MockK private lateinit var abhaApiService: AbhaApiService
    @MockK private lateinit var amritApiService: AmritApiService
    @MockK private lateinit var userRepo: UserRepo
    @MockK private lateinit var abhaGenerated: ABHAGenratedRepo
    @MockK private lateinit var prefDao: PreferenceDao

    private lateinit var repo: AbhaIdRepo

    private val detailsError = """{"details":[{"message":"backend says no"}]}"""

    @Before
    override fun setUp() {
        super.setUp()
        repo = AbhaIdRepo(abhaApiService, amritApiService, userRepo, abhaGenerated, prefDao)
    }

    private fun okResponse(body: String): Response<ResponseBody> {
        val response = mockk<Response<ResponseBody>>(relaxed = true)
        every { response.isSuccessful } returns true
        val responseBody = mockk<ResponseBody>(relaxed = true)
        every { responseBody.string() } returns body
        every { response.body() } returns responseBody
        return response
    }

    private fun failResponse(errorJson: String, code: Int = 400): Response<ResponseBody> {
        val response = mockk<Response<ResponseBody>>(relaxed = true)
        every { response.isSuccessful } returns false
        every { response.code() } returns code
        val body = mockk<ResponseBody>(relaxed = true)
        every { body.string() } returns errorJson
        every { response.errorBody() } returns body
        return response
    }

    private fun enableRealEncryption() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val encodedKey = java.util.Base64.getEncoder().encodeToString(keyPair.public.encoded)
        every { prefDao.getPublicKeyForAbha() } returns encodedKey
        mockkStatic(Base64::class)
        every { Base64.decode(any<String>(), any()) } answers {
            java.util.Base64.getDecoder().decode(firstArg<String>())
        }
        every { Base64.encodeToString(any(), any()) } answers {
            java.util.Base64.getMimeEncoder().encodeToString(firstArg<ByteArray>())
        }
    }

    private fun assertError(expectedCode: Int, result: NetworkResult<*>) {
        assertTrue(result is NetworkResult.Error)
        assertEquals(expectedCode, (result as NetworkResult.Error).code)
    }

    @Test
    fun generateAbhaOtp_realEncryption_encryptsLoginId() = runTest {
        enableRealEncryption()
        val req = LoginGenerateOtpRequest(listOf("abha-login"), "mobile", "9999999999", "abdm", "")
        coEvery { abhaApiService.loginGenerateOtp(any(), any(), any()) } returns okResponse("{}")
        val result = repo.generateAbhaOtp(req)
        assertTrue(result is NetworkResult.Success)
        assertNotEquals("9999999999", req.loginId)
        assertTrue(req.loginId.isNotEmpty())
        assertTrue(!req.loginId.contains("\n"))
    }

    @Test
    fun generateAadhaarOtpV3_realEncryption_success() = runTest {
        enableRealEncryption()
        val req = AbhaGenerateAadhaarOtpRequest("", listOf("abha-enrol"), "aadhaar", "123412341234", "aadhaar")
        coEvery { abhaApiService.generateAadhaarOtpV3(any(), any(), any()) } returns okResponse("{}")
        val result = repo.generateAadhaarOtpV3(req)
        assertTrue(result is NetworkResult.Success)
        assertNotEquals("123412341234", req.loginId)
    }

    @Test
    fun searchAbha_invalidPublicKey_encryptsToEmpty() = runTest {
        mockkStatic(Base64::class)
        every { prefDao.getPublicKeyForAbha() } returns "bad"
        every { Base64.decode(any<String>(), any()) } returns byteArrayOf(1, 2, 3)
        val req = SearchAbhaRequest(listOf("search-abha"), "9999999999")
        coEvery { abhaApiService.searchAbha(any(), any(), any()) } returns okResponse("[{}]")
        val result = repo.searchAbha(req)
        assertTrue(result is NetworkResult.Success)
        assertEquals("", req.mobile)
    }

    @Test
    fun getStateAndDistricts_errorDetails() = runTest {
        coEvery { abhaApiService.getStateAndDistricts() } returns failResponse(detailsError)
        val result = repo.getStateAndDistricts()
        assertEquals(NetworkResult.Error(400, "backend says no"), result)
    }

    @Test
    fun getStateAndDistricts_ioException() = runTest {
        coEvery { abhaApiService.getStateAndDistricts() } throws IOException("x")
        assertError(-1, repo.getStateAndDistricts())
    }

    @Test
    fun getStateAndDistricts_jsonException() = runTest {
        coEvery { abhaApiService.getStateAndDistricts() } throws JSONException("x")
        assertError(-2, repo.getStateAndDistricts())
    }

    @Test
    fun getStateAndDistricts_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.getStateAndDistricts() } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.getStateAndDistricts())
    }

    @Test
    fun getStateAndDistricts_parsesList() = runTest {
        coEvery { abhaApiService.getStateAndDistricts() } returns okResponse("""[{"code":"1","name":"S","districts":[]}]""")
        val result = repo.getStateAndDistricts()
        assertTrue(result is NetworkResult.Success)
        assertEquals(1, (result as NetworkResult.Success).data.size)
    }

    @Test
    fun generateAadhaarOtpV3_jsonExceptionWith953() = runTest {
        coEvery { abhaApiService.generateAadhaarOtpV3(any(), any(), any()) } throws JSONException("UIDAI Error code : 953 x")
        assertError(-5, repo.generateAadhaarOtpV3(mockk(relaxed = true)))
    }

    @Test
    fun generateAadhaarOtpV3_jsonExceptionOther() = runTest {
        coEvery { abhaApiService.generateAadhaarOtpV3(any(), any(), any()) } throws JSONException("other")
        assertError(-2, repo.generateAadhaarOtpV3(mockk(relaxed = true)))
    }

    @Test
    fun generateAadhaarOtpV3_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.generateAadhaarOtpV3(any(), any(), any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.generateAadhaarOtpV3(mockk(relaxed = true)))
    }

    @Test
    fun generateAadhaarOtpV3_emptyErrorBody_fallsBackToSendError() = runTest {
        val response = mockk<Response<ResponseBody>>(relaxed = true)
        every { response.isSuccessful } returns false
        every { response.code() } returns 503
        every { response.errorBody() } returns null
        coEvery { abhaApiService.generateAadhaarOtpV3(any(), any(), any()) } returns response
        assertError(503, repo.generateAadhaarOtpV3(mockk(relaxed = true)))
    }

    @Test
    fun searchAbha_jsonExceptionNoDetails_userNotFound() = runTest {
        coEvery { abhaApiService.searchAbha(any(), any(), any()) } throws JSONException("No value for details")
        assertEquals(NetworkResult.Error(-5, "User not found."), repo.searchAbha(mockk(relaxed = true)))
    }

    @Test
    fun searchAbha_jsonExceptionOther() = runTest {
        coEvery { abhaApiService.searchAbha(any(), any(), any()) } throws JSONException("other")
        assertError(-2, repo.searchAbha(mockk(relaxed = true)))
    }

    @Test
    fun searchAbha_errorDetails() = runTest {
        coEvery { abhaApiService.searchAbha(any(), any(), any()) } returns
            failResponse("""{"error":{"code":"X","message":"Y"},"details":[{"message":"det"}]}""")
        assertEquals(NetworkResult.Error(400, "det"), repo.searchAbha(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaOtp_jsonException() = runTest {
        coEvery { abhaApiService.loginGenerateOtp(any(), any(), any()) } throws JSONException("x")
        assertError(-2, repo.generateAbhaOtp(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaOtp_genericException() = runTest {
        coEvery { abhaApiService.loginGenerateOtp(any(), any(), any()) } throws RuntimeException("m")
        assertEquals(NetworkResult.Error(-4, "m"), repo.generateAbhaOtp(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaOtp_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.loginGenerateOtp(any(), any(), any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.generateAbhaOtp(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaOtp_errorDetails() = runTest {
        coEvery { abhaApiService.loginGenerateOtp(any(), any(), any()) } returns failResponse(detailsError, 422)
        assertEquals(NetworkResult.Error(422, "backend says no"), repo.generateAbhaOtp(mockk(relaxed = true)))
    }

    @Test
    fun verifyAbhaOtp_ioException() = runTest {
        coEvery { abhaApiService.loginVerifyOtp(any(), any(), any()) } throws IOException()
        assertError(-1, repo.verifyAbhaOtp(mockk(relaxed = true)))
    }

    @Test
    fun verifyAbhaOtp_jsonException() = runTest {
        coEvery { abhaApiService.loginVerifyOtp(any(), any(), any()) } throws JSONException("x")
        assertError(-2, repo.verifyAbhaOtp(mockk(relaxed = true)))
    }

    @Test
    fun verifyAbhaOtp_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.loginVerifyOtp(any(), any(), any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.verifyAbhaOtp(mockk(relaxed = true)))
    }

    @Test
    fun verifyAbhaOtp_errorDetails() = runTest {
        coEvery { abhaApiService.loginVerifyOtp(any(), any(), any()) } returns failResponse(detailsError)
        assertEquals(NetworkResult.Error(400, "backend says no"), repo.verifyAbhaOtp(mockk(relaxed = true)))
    }

    @Test
    fun resendOtpForAadhaar_jsonException() = runTest {
        coEvery { abhaApiService.resendAadhaarOtp(any()) } throws JSONException("x")
        assertError(-2, repo.resendOtpForAadhaar(mockk(relaxed = true)))
    }

    @Test
    fun resendOtpForAadhaar_genericException() = runTest {
        coEvery { abhaApiService.resendAadhaarOtp(any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.resendOtpForAadhaar(mockk(relaxed = true)))
    }

    @Test
    fun resendOtpForAadhaar_errorDetails() = runTest {
        coEvery { abhaApiService.resendAadhaarOtp(any()) } returns failResponse(detailsError)
        assertEquals(NetworkResult.Error(400, "backend says no"), repo.resendOtpForAadhaar(mockk(relaxed = true)))
    }

    @Test
    fun resendOtpForAadhaar_serviceUnavailable() = runTest {
        coEvery { abhaApiService.resendAadhaarOtp(any()) } returns failResponse("", 503)
        assertError(503, repo.resendOtpForAadhaar(mockk(relaxed = true)))
    }

    @Test
    fun verifyOtpForAadhaar_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.verifyAadhaarOtp3(any(), any(), any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.verifyOtpForAadhaar(mockk(relaxed = true)))
    }

    @Test
    fun verifyOtpForAadhaar_jsonException() = runTest {
        coEvery { abhaApiService.verifyAadhaarOtp3(any(), any(), any()) } throws JSONException("x")
        assertEquals(
            NetworkResult.Error(-2, "Creation/SMS Limit Reached! Please try again!"),
            repo.verifyOtpForAadhaar(mockk(relaxed = true))
        )
    }

    @Test
    fun printAbhaCard_jsonException() = runTest {
        coEvery { abhaApiService.printAbhaCard(any(), any()) } throws JSONException("x")
        assertError(-2, repo.printAbhaCard())
    }

    @Test
    fun printAbhaCard_genericException() = runTest {
        coEvery { abhaApiService.printAbhaCard(any(), any()) } throws RuntimeException("p")
        assertEquals(NetworkResult.Error(-4, "p"), repo.printAbhaCard())
    }

    @Test
    fun printAbhaCard_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.printAbhaCard(any(), any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.printAbhaCard())
    }

    @Test
    fun printAbhaCard_errorPaths() = runTest {
        val unavailable = failResponse("", 503)
        every { unavailable.body() } returns null
        coEvery { abhaApiService.printAbhaCard(any(), any()) } returns unavailable
        assertError(503, repo.printAbhaCard())
        val rejected = failResponse(detailsError)
        every { rejected.body() } returns null
        coEvery { abhaApiService.printAbhaCard(any(), any()) } returns rejected
        assertEquals(NetworkResult.Error(400, "backend says no"), repo.printAbhaCard())
    }

    @Test
    fun printAbhaCard_successWithNullBody_returnsUnknownError() = runTest {
        val response = mockk<Response<ResponseBody>>(relaxed = true)
        every { response.isSuccessful } returns true
        every { response.body() } returns null
        coEvery { abhaApiService.printAbhaCard(any(), any()) } returns response
        assertError(-4, repo.printAbhaCard())
    }

    @Test
    fun checkAndGenerateOtpForMobileNumber_ioException() = runTest {
        coEvery { abhaApiService.checkAndGenerateMobileOtp(any()) } throws IOException()
        assertError(-1, repo.checkAndGenerateOtpForMobileNumber(mockk(relaxed = true)))
    }

    @Test
    fun checkAndGenerateOtpForMobileNumber_jsonException() = runTest {
        coEvery { abhaApiService.checkAndGenerateMobileOtp(any()) } throws JSONException("x")
        assertError(-2, repo.checkAndGenerateOtpForMobileNumber(mockk(relaxed = true)))
    }

    @Test
    fun checkAndGenerateOtpForMobileNumber_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.checkAndGenerateMobileOtp(any()) } throws RuntimeException()
        assertEquals(
            NetworkResult.Error(-4, "Unknown Error"),
            repo.checkAndGenerateOtpForMobileNumber(mockk(relaxed = true))
        )
    }

    @Test
    fun checkAndGenerateOtpForMobileNumber_errorDetails() = runTest {
        coEvery { abhaApiService.checkAndGenerateMobileOtp(any()) } returns failResponse(detailsError)
        assertEquals(
            NetworkResult.Error(400, "backend says no"),
            repo.checkAndGenerateOtpForMobileNumber(mockk(relaxed = true))
        )
    }

    @Test
    fun verifyOtpForMobileNumber_ioException() = runTest {
        coEvery { abhaApiService.verifyMobileOtp3(any(), any(), any()) } throws IOException()
        assertError(-1, repo.verifyOtpForMobileNumber(mockk(relaxed = true)))
    }

    @Test
    fun verifyOtpForMobileNumber_jsonException() = runTest {
        coEvery { abhaApiService.verifyMobileOtp3(any(), any(), any()) } throws JSONException("x")
        assertError(-2, repo.verifyOtpForMobileNumber(mockk(relaxed = true)))
    }

    @Test
    fun verifyOtpForMobileNumber_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.verifyMobileOtp3(any(), any(), any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.verifyOtpForMobileNumber(mockk(relaxed = true)))
    }

    @Test
    fun verifyOtpForMobileNumber_errorDetails() = runTest {
        coEvery { abhaApiService.verifyMobileOtp3(any(), any(), any()) } returns failResponse(detailsError)
        assertEquals(NetworkResult.Error(400, "backend says no"), repo.verifyOtpForMobileNumber(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaId_ioException() = runTest {
        coEvery { abhaApiService.createAbhaId(any()) } throws IOException()
        assertError(-1, repo.generateAbhaId(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaId_jsonException() = runTest {
        coEvery { abhaApiService.createAbhaId(any()) } throws JSONException("x")
        assertError(-2, repo.generateAbhaId(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaId_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.createAbhaId(any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.generateAbhaId(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaId_errorDetails() = runTest {
        coEvery { abhaApiService.createAbhaId(any()) } returns failResponse(detailsError)
        assertEquals(NetworkResult.Error(400, "backend says no"), repo.generateAbhaId(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaIdGov_ioException() = runTest {
        coEvery { abhaApiService.createAbhaIdGov(any()) } throws IOException()
        assertError(-1, repo.generateAbhaIdGov(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaIdGov_jsonException() = runTest {
        coEvery { abhaApiService.createAbhaIdGov(any()) } throws JSONException("x")
        assertError(-2, repo.generateAbhaIdGov(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaIdGov_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.createAbhaIdGov(any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.generateAbhaIdGov(mockk(relaxed = true)))
    }

    @Test
    fun generateAbhaIdGov_errorPaths() = runTest {
        coEvery { abhaApiService.createAbhaIdGov(any()) } returns failResponse("", 503)
        assertError(503, repo.generateAbhaIdGov(mockk(relaxed = true)))
        coEvery { abhaApiService.createAbhaIdGov(any()) } returns failResponse(detailsError)
        assertEquals(NetworkResult.Error(400, "backend says no"), repo.generateAbhaIdGov(mockk(relaxed = true)))
    }

    @Test
    fun verifyBio_jsonException() = runTest {
        coEvery { abhaApiService.verifyBio(any()) } throws JSONException("x")
        assertError(-2, repo.verifyBio(mockk(relaxed = true)))
    }

    @Test
    fun verifyBio_genericException() = runTest {
        coEvery { abhaApiService.verifyBio(any()) } throws RuntimeException("b")
        assertEquals(NetworkResult.Error(-4, "b"), repo.verifyBio(mockk(relaxed = true)))
    }

    @Test
    fun verifyBio_genericExceptionWithoutMessage() = runTest {
        coEvery { abhaApiService.verifyBio(any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.verifyBio(mockk(relaxed = true)))
    }

    @Test
    fun verifyBio_errorPaths() = runTest {
        coEvery { abhaApiService.verifyBio(any()) } returns failResponse("", 503)
        assertError(503, repo.verifyBio(mockk(relaxed = true)))
        coEvery { abhaApiService.verifyBio(any()) } returns failResponse(detailsError)
        assertEquals(NetworkResult.Error(400, "backend says no"), repo.verifyBio(mockk(relaxed = true)))
    }

    @Test
    fun createHealthIdWithUid_genericExceptionWithoutMessage() = runTest {
        coEvery { amritApiService.createHid(any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.createHealthIdWithUid(mockk(relaxed = true)))
    }

    @Test
    fun addHealthIdRecord_genericExceptionWithoutMessage() = runTest {
        every { prefDao.getLoggedInUser() } returns mockk<User>(relaxed = true)
        coEvery { amritApiService.addHealthIdRecord(any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.addHealthIdRecord(mockk(relaxed = true)))
    }

    @Test
    fun generateOtpHid_genericExceptionWithoutMessage() = runTest {
        coEvery { amritApiService.generateOtpHealthId(any()) } throws RuntimeException()
        assertEquals(NetworkResult.Error(-4, "Unknown Error"), repo.generateOtpHid(mockk(relaxed = true)))
    }

    @Test
    fun verifyOtpAndGenerateHealthCard_genericExceptionWithoutMessage() = runTest {
        coEvery { amritApiService.verifyOtpAndGenerateHealthCard(any()) } throws RuntimeException()
        assertEquals(
            NetworkResult.Error(-4, "Unknown Error"),
            repo.verifyOtpAndGenerateHealthCard(mockk(relaxed = true))
        )
    }

    @Test
    fun mapHealthIDToBeneficiary_genericExceptionWithoutMessage() = runTest {
        every { prefDao.getLoggedInUser() } returns mockk<User>(relaxed = true)
        coEvery { amritApiService.mapHealthIDToBeneficiary(any()) } throws RuntimeException()
        assertEquals(
            NetworkResult.Error(-4, "Unknown Error"),
            repo.mapHealthIDToBeneficiary(mapHid(), null)
        )
    }

    private fun mapHid() = MapHIDtoBeneficiary(
        beneficiaryRegID = 1L,
        beneficiaryID = 100L,
        healthId = "hid@sbx",
        healthIdNumber = "12-3456-7890-1234",
        providerServiceMapId = null,
        createdBy = null,
        message = "msg",
        txnId = null,
        ABHAProfile = null,
        isNew = null
    )

    @Test
    fun saveAbhaModelFromRequest_saveThrows_isSwallowed() = runTest {
        val user = mockk<User>(relaxed = true)
        every { user.serviceMapId } returns 4
        every { prefDao.getLoggedInUser() } returns user
        coEvery { abhaGenerated.saveAbhaGenrated(any()) } throws RuntimeException("db")
        repo.saveAbhaModelFromRequest(mapHid(), null)
        coVerify { abhaGenerated.saveAbhaGenrated(any<ABHAModel>()) }
    }

    @Test
    fun saveAbhaModelFromRequest_noUser_skipsSave() = runTest {
        every { prefDao.getLoggedInUser() } returns null
        repo.saveAbhaModelFromRequest(mapHid(), null)
        coVerify(exactly = 0) { abhaGenerated.saveAbhaGenrated(any()) }
    }

    @Test
    fun saveAbhaModelFromRequest_missingRegIdOrHealthId_skipsSave() = runTest {
        every { prefDao.getLoggedInUser() } returns mockk<User>(relaxed = true)
        repo.saveAbhaModelFromRequest(mapHid().copy(beneficiaryRegID = null), null)
        repo.saveAbhaModelFromRequest(mapHid().copy(healthId = null), null)
        coVerify(exactly = 0) { abhaGenerated.saveAbhaGenrated(any()) }
    }

    @Test
    fun saveAbhaModelFromRequest_defaults_savesModel() = runTest {
        val user = mockk<User>(relaxed = true)
        every { user.serviceMapId } returns 4
        every { prefDao.getLoggedInUser() } returns user
        repo.saveAbhaModelFromRequest(mapHid().copy(healthIdNumber = null, message = null), null)
        coVerify {
            abhaGenerated.saveAbhaGenrated(match {
                it.benName == "" && it.txnId == "" && it.message == "" && it.healthIdNumber == "" && !it.isNewAbha && it.providerServiceMapId == 4
            })
        }
    }
}
