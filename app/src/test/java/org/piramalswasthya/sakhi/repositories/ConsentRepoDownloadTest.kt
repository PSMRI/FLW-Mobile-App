package org.piramalswasthya.sakhi.repositories

import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.EvidenceFileEncryptor
import org.piramalswasthya.sakhi.model.ConsentConfigCache
import org.piramalswasthya.sakhi.model.ConsentConfigDto
import org.piramalswasthya.sakhi.model.ConsentConfigModeDto
import org.piramalswasthya.sakhi.model.ConsentConfigPurposeDto
import org.piramalswasthya.sakhi.model.ConsentConfigRequest
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.model.ConsentMode
import org.piramalswasthya.sakhi.model.ConsentNoticeCache
import org.piramalswasthya.sakhi.model.ConsentPurpose
import org.piramalswasthya.sakhi.model.LocationEntity
import org.piramalswasthya.sakhi.model.LocationRecord
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.network.AmritApiService
import retrofit2.Response

class ConsentRepoDownloadTest {

    private val dao = mockk<ConsentDao>(relaxed = true)
    private val api = mockk<AmritApiService>()
    private val pref = mockk<PreferenceDao>(relaxed = true)
    private val ctx = ConsentContext.REGISTRATION

    private val repo = ConsentRepo(
        mockk<Context>(relaxed = true),
        dao,
        api,
        pref,
        mockk<InAppDb>(relaxed = true),
        mockk<EvidenceFileEncryptor>(relaxed = true),
    )

    private val user = User(
        userId = 4008,
        name = "Asha",
        userName = "asha",
        password = "pwd",
        role = "ASHA",
        serviceMapId = 1,
        state = LocationEntity(1, "State"),
        district = LocationEntity(2, "District"),
        block = LocationEntity(3, "Block"),
        villages = emptyList(),
        serviceProviderId = 5,
    )

    private val location = LocationRecord(
        country = LocationEntity(91, "India"),
        state = LocationEntity(11, "S"),
        district = LocationEntity(12, "D"),
        block = LocationEntity(13, "B"),
        village = LocationEntity(14, "V"),
    )

    private fun ok(body: String): Response<ResponseBody> =
        Response.success(body.toResponseBody("application/json".toMediaType()))

    private fun error(code: Int): Response<ResponseBody> =
        Response.error(code, "{}".toResponseBody("application/json".toMediaType()))

    private val fullConfig = """{"data":{"projectId":9,"version":3,"context":"REGISTRATION","config":{""" +
        """"enabled":true,"mandatory":true,"modes":[{"mode":"SELF_READ","rank":1}],"defaultMode":"SELF_READ",""" +
        """"purposes":[{"purposeCode":"P-REG","shown":true,"rank":1,"isMandatory":true},""" +
        """{"purposeCode":"","shown":true,"rank":2,"isMandatory":true},""" +
        """{"purposeCode":"P-OPT","shown":true,"rank":3,"isMandatory":false},""" +
        """{"purposeCode":"P-HID","shown":false,"rank":4,"isMandatory":true}],""" +
        """"languages":["en","hi","as","mr","gu","pa","ta","kn","bn"]}}}"""

    private fun noticeJson(
        version: String = "41",
        body: String = "\"Notice body\"",
        hash: String = "\"hash\"",
        purposes: String? = """[{"purposeCode":"P-REG","name":"Registration","isMandatory":true}]""",
    ) = """{"data":{"noticeVersionId":$version,"languageCode":"x","context":"REGISTRATION","body":$body,""" +
        """"textHash":$hash,"dataItems":"d","retention":"r","recipients":"rc","withdrawalInfo":"w",""" +
        """"grievanceInfo":"g",""" + (if (purposes != null) """"purposes":$purposes,""" else "") +
        """"declaration":"I agree","representativeDeclaration":"On behalf",""" +
        """"grievance":{"officerName":"Officer"}}}"""

    @Test
    fun download_withoutLoggedInUser_fails() = runTest {
        every { pref.getLoggedInUser() } returns null

        val result = repo.downloadNotices()

        assertEquals(ConsentRepo.DownloadResult.Failed("No logged-in user"), result)
        coVerify(exactly = 0) { dao.replaceContext(any(), any(), any()) }
    }

    @Test
    fun download_configThrows_languagesFail_keepsCache() = runTest {
        every { pref.getLoggedInUser() } returns user
        every { pref.getLocationRecord() } returns null
        val request = slot<ConsentConfigRequest>()
        coEvery { api.fetchConsentConfig(capture(request)) } throws IllegalStateException("offline")
        coEvery { api.getConsentNoticeLanguages(ctx, null) } returns error(500)

        val result = repo.downloadNotices(ctx)

        assertEquals(ConsentRepo.DownloadResult.Failed("Notice languages: HTTP 500"), result)
        assertEquals(1, request.captured.stateId)
        assertEquals(2, request.captured.districtId)
        assertEquals(3, request.captured.blockId)
        assertEquals(5, request.captured.serviceProviderId)
        assertEquals(ctx, request.captured.context)
        coVerify(exactly = 0) { dao.replaceContext(any(), any(), any()) }
    }

    @Test
    fun download_configWithoutData_usesDefaultsAndNoProject() = runTest {
        every { pref.getLoggedInUser() } returns user.copy(serviceProviderId = 0)
        every { pref.getLocationRecord() } returns location
        val request = slot<ConsentConfigRequest>()
        coEvery { api.fetchConsentConfig(capture(request)) } returns ok("""{"data":{"projectId":9}}""")
        coEvery { api.getConsentNoticeLanguages(ctx, null) } returns ok("""{"data":{}}""")
        val config = slot<ConsentConfigCache>()
        val notices = slot<List<ConsentNoticeCache>>()
        coEvery { dao.replaceContext(ctx, capture(config), capture(notices)) } returns Unit

        val result = repo.downloadNotices(ctx)

        assertEquals(ConsentRepo.DownloadResult.Success, result)
        assertEquals(11, request.captured.stateId)
        assertEquals(12, request.captured.districtId)
        assertEquals(13, request.captured.blockId)
        assertNull(request.captured.serviceProviderId)
        assertEquals(0, config.captured.projectId)
        assertEquals(0, config.captured.version)
        assertTrue(config.captured.configJson.contains("SELF_READ"))
        assertTrue(notices.captured.isEmpty())
    }

    @Test
    fun download_configHttpError_usesDefaults_andNoLanguagesData() = runTest {
        every { pref.getLoggedInUser() } returns user
        coEvery { api.fetchConsentConfig(any()) } returns error(503)
        coEvery { api.getConsentNoticeLanguages(ctx, null) } returns ok("""{"other":1}""")
        val config = slot<ConsentConfigCache>()
        coEvery { dao.replaceContext(ctx, capture(config), emptyList()) } returns Unit

        assertEquals(ConsentRepo.DownloadResult.Success, repo.downloadNotices(ctx))
        assertEquals(0, config.captured.projectId)
    }

    @Test
    fun download_configDataNotAnObject_usesDefaults() = runTest {
        every { pref.getLoggedInUser() } returns user
        coEvery { api.fetchConsentConfig(any()) } returns ok("""{"data":[1,2]}""")
        coEvery { api.getConsentNoticeLanguages(ctx, null) } returns ok("""{"data":[]}""")

        assertEquals(ConsentRepo.DownloadResult.Success, repo.downloadNotices(ctx))
        coVerify { dao.replaceContext(ctx, any(), emptyList()) }
    }

    @Test
    fun download_fullConfig_keepsOnlyUsableNotices() = runTest {
        every { pref.getLoggedInUser() } returns user
        every { pref.getLocationRecord() } returns location
        coEvery { api.fetchConsentConfig(any()) } returns ok(fullConfig)
        coEvery { api.getConsentNoticeLanguages(ctx, 9) } returns ok(
            """{"data":[{"languageCode":"en","languageName":"English"},{"languageCode":"hi","languageName":"Hindi"},""" +
                """{"languageCode":"as","languageName":"Assamese"},{"languageCode":"mr","languageName":"Marathi"},""" +
                """{"languageCode":"gu","languageName":"Gujarati"},{"languageCode":"pa","languageName":"Punjabi"},""" +
                """{"languageCode":"ta","languageName":"Tamil"},{"languageCode":"kn"},""" +
                """{"languageCode":"or","languageName":"Odia"},{"languageCode":"","languageName":"Blank"},""" +
                """{"languageName":"None"}]}"""
        )
        coEvery { api.getActiveConsentNotice(ctx, "en", 9) } returns ok(noticeJson())
        coEvery { api.getActiveConsentNotice(ctx, "hi", 9) } returns error(404)
        coEvery { api.getActiveConsentNotice(ctx, "as", 9) } returns ok("""{"data":null}""")
        coEvery { api.getActiveConsentNotice(ctx, "mr", 9) } returns ok(noticeJson(version = "null"))
        coEvery { api.getActiveConsentNotice(ctx, "gu", 9) } returns ok(noticeJson(body = "\" \""))
        coEvery { api.getActiveConsentNotice(ctx, "pa", 9) } returns ok(noticeJson(hash = "\"\""))
        coEvery { api.getActiveConsentNotice(ctx, "ta", 9) } returns ok(noticeJson(purposes = "[]"))
        coEvery { api.getActiveConsentNotice(ctx, "kn", 9) } returns ok(noticeJson(purposes = null))
        coEvery { api.getActiveConsentNotice(ctx, "bn", 9) } returns ok(noticeJson(version = "42"))
        val config = slot<ConsentConfigCache>()
        val notices = slot<List<ConsentNoticeCache>>()
        coEvery { dao.replaceContext(ctx, capture(config), capture(notices)) } returns Unit

        val result = repo.downloadNotices(ctx)

        assertEquals(ConsentRepo.DownloadResult.Success, result)
        assertEquals(9, config.captured.projectId)
        assertEquals(3, config.captured.version)
        assertEquals(listOf("en"), notices.captured.map { it.languageCode })
        val en = notices.captured.single()
        assertEquals("English", en.languageName)
        assertEquals(9, en.projectId)
        assertEquals(41L, en.noticeVersionId)
        assertEquals("Notice body", en.body)
        assertEquals("hash", en.textHash)
        assertEquals("I agree", en.declaration)
        assertEquals("On behalf", en.representativeDeclaration)
        assertTrue(en.grievanceJson!!.contains("Officer"))
        assertTrue(en.purposesJson.contains("P-REG"))
        coVerify(exactly = 0) { api.getActiveConsentNotice(ctx, "or", any()) }
        coVerify(exactly = 0) { api.getActiveConsentNotice(ctx, "", any()) }
    }

    @Test
    fun download_noticeServerError_failsWithoutReplacingCache() = runTest {
        every { pref.getLoggedInUser() } returns user
        coEvery { api.fetchConsentConfig(any()) } returns ok(fullConfig)
        coEvery { api.getConsentNoticeLanguages(ctx, 9) } returns ok(
            """{"data":[{"languageCode":"en","languageName":"English"}]}"""
        )
        coEvery { api.getActiveConsentNotice(ctx, "en", 9) } returns error(500)

        val result = repo.downloadNotices(ctx)

        assertEquals(ConsentRepo.DownloadResult.Failed("Notice en: HTTP 500"), result)
        coVerify(exactly = 0) { dao.replaceContext(any(), any(), any()) }
    }

    @Test
    fun download_withoutConfigLanguages_keepsEveryLanguage_andUsesCodeAsName() = runTest {
        every { pref.getLoggedInUser() } returns user
        coEvery { api.fetchConsentConfig(any()) } returns ok(
            """{"data":{"projectId":0,"config":{"enabled":true}}}"""
        )
        coEvery { api.getConsentNoticeLanguages(ctx, null) } returns ok("""{"data":[{"languageCode":"kn"}]}""")
        coEvery { api.getActiveConsentNotice(ctx, "kn", null) } returns ok(noticeJson(purposes = null))
        val notices = slot<List<ConsentNoticeCache>>()
        coEvery { dao.replaceContext(ctx, any(), capture(notices)) } returns Unit

        assertEquals(ConsentRepo.DownloadResult.Success, repo.downloadNotices(ctx))

        val kn = notices.captured.single()
        assertEquals("kn", kn.languageName)
        assertEquals(0, kn.projectId)
        assertEquals("[]", kn.purposesJson)
    }

    @Test
    fun parseConfig_readsTheCachedJson() {
        val dto = repo.parseConfig(
            ConsentConfigCache(ctx, 1, 1, """{"enabled":false,"defaultMode":"WITNESSED","languages":["en"]}""", 0L)
        )

        assertEquals(false, dto.enabled)
        assertEquals("WITNESSED", dto.defaultMode)
        assertEquals(listOf("en"), dto.languages)
        assertNull(dto.modes)
    }

    @Test
    fun modesFor_keepsSupportedModesInRankOrderWithoutDuplicates() {
        val dto = configDto(
            modes = listOf(
                ConsentConfigModeDto(ConsentMode.WITNESSED, 3),
                ConsentConfigModeDto(ConsentMode.SELF_READ, 1),
                ConsentConfigModeDto("OTP", 0),
                ConsentConfigModeDto(ConsentMode.READ_ALOUD, null),
                ConsentConfigModeDto(ConsentMode.SELF_READ, 2),
                ConsentConfigModeDto(null, 1),
            )
        )

        assertEquals(
            listOf(ConsentMode.SELF_READ, ConsentMode.WITNESSED, ConsentMode.READ_ALOUD),
            repo.modesFor(dto)
        )
        assertTrue(repo.modesFor(configDto(modes = null)).isEmpty())
    }

    @Test
    fun purposesFor_withoutConfigPurposes_showsEveryNamedNoticePurpose_mandatoryFirst() {
        val notice = notice(
            """[{"purposeCode":"P-OPT","name":"Optional","description":"d"},""" +
                """{"purposeCode":"P-REG","name":"Registration","isMandatory":true},""" +
                """{"purposeCode":"P-NONAME"},{"name":"No code"},{"purposeCode":"","name":"Blank"}]"""
        )

        val purposes = repo.purposesFor(notice, configDto(purposes = null))

        assertEquals(
            listOf(
                ConsentPurpose("P-REG", "Registration", null, true),
                ConsentPurpose("P-OPT", "Optional", "d", false),
            ),
            purposes
        )
    }

    @Test
    fun purposesFor_withConfigPurposes_followsConfigRulesAndRank() {
        val notice = notice(
            """[{"purposeCode":"P-A","name":"A","isMandatory":true},""" +
                """{"purposeCode":"P-B","name":"B","isMandatory":false},""" +
                """{"purposeCode":"P-C","name":"C"},""" +
                """{"purposeCode":"P-D","name":"D"},""" +
                """{"purposeCode":"P-E","name":"E","isMandatory":true}]"""
        )
        val config = configDto(
            purposes = listOf(
                ConsentConfigPurposeDto("P-A", true, 5, false),
                ConsentConfigPurposeDto("P-B", true, 2, true),
                ConsentConfigPurposeDto("P-C", false, 1, false),
                ConsentConfigPurposeDto("P-E", true, null, null),
                ConsentConfigPurposeDto("P-D", null, 1, null),
                ConsentConfigPurposeDto(null, true, 1, true),
                ConsentConfigPurposeDto("", true, 1, true),
            )
        )

        val purposes = repo.purposesFor(notice, config)

        assertEquals(listOf("P-B", "P-E", "P-A"), purposes.map { it.purposeCode })
        assertEquals(listOf(true, true, false), purposes.map { it.isMandatory })
    }

    @Test
    fun purposesFor_noticeWithNullPurposes_isEmpty() {
        assertTrue(repo.purposesFor(notice("null"), configDto()).isEmpty())
    }

    @Test
    fun observers_delegateToTheDao() {
        val config = kotlinx.coroutines.flow.flowOf<ConsentConfigCache?>(null)
        val notices = kotlinx.coroutines.flow.flowOf(emptyList<ConsentNoticeCache>())
        every { dao.observeConfig(ctx) } returns config
        every { dao.observeNotices(ctx) } returns notices

        assertTrue(repo.observeConfig() === config)
        assertTrue(repo.observeNotices() === notices)
    }

    private fun configDto(
        modes: List<ConsentConfigModeDto>? = null,
        purposes: List<ConsentConfigPurposeDto>? = null,
    ) = ConsentConfigDto(
        enabled = true,
        mandatory = true,
        modes = modes,
        defaultMode = null,
        purposes = purposes,
        languages = null,
    )

    private fun notice(purposesJson: String) = ConsentNoticeCache(
        context = ctx,
        languageCode = "en",
        languageName = "English",
        projectId = 1,
        noticeVersionId = 1L,
        body = "b",
        textHash = "h",
        dataItems = null,
        retention = null,
        recipients = null,
        withdrawalInfo = null,
        grievanceInfo = null,
        declaration = null,
        representativeDeclaration = null,
        purposesJson = purposesJson,
        grievanceJson = null,
        fetchedAt = 0L,
    )
}
