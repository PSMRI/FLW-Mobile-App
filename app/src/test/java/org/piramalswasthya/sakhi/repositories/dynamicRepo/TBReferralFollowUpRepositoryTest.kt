package org.piramalswasthya.sakhi.repositories.dynamicRepo

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseRepositoryTest
import org.piramalswasthya.sakhi.database.room.InAppDb
import org.piramalswasthya.sakhi.database.room.dao.dynamicSchemaDao.TBReferralFollowUpDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.BenBasicCache
import org.piramalswasthya.sakhi.model.BenBasicDomain
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.model.dynamicEntity.BenWithTbReferralFollowUpCache
import org.piramalswasthya.sakhi.model.dynamicEntity.TBReferralFollowUpEntity
import org.piramalswasthya.sakhi.model.dynamicEntity.TBReferralFollowUpRequest
import org.piramalswasthya.sakhi.network.AmritApiService
import retrofit2.Response

class TBReferralFollowUpRepositoryTest : BaseRepositoryTest() {

    private val db = mockk<InAppDb>()
    private val dao = mockk<TBReferralFollowUpDao>(relaxed = true)
    private val api = mockk<AmritApiService>()
    private val preferences = mockk<PreferenceDao>()

    private fun repository(
        rows: List<BenWithTbReferralFollowUpCache> = emptyList()
    ): TBReferralFollowUpRepository {
        every { db.tbReferralFollowUpDao() } returns dao
        every { dao.observeBeneficiariesByFollowUpStatus("RECOMMEND_TPT") } returns flowOf(rows)
        return TBReferralFollowUpRepository(api, preferences, db)
    }

    private fun withUser() {
        val user = mockk<User>()
        every { user.userId } returns 4009
        every { preferences.getLoggedInUser() } returns user
    }

    private fun body(text: String): ResponseBody = ResponseBody.create(null, text)

    private fun entity(
        id: Long = 0,
        followUpDate: String = "29-09-2026",
        fieldsJson: String = """{"follow_up_status":"RECOMMEND_TPT"}""",
        isSynced: Boolean = false
    ) = TBReferralFollowUpEntity(
        id = id,
        benId = 11L,
        houseHoldId = 22L,
        referredOnDate = "01-09-2026",
        followUpDate = followUpDate,
        followUpStatus = "RECOMMEND_TPT",
        fieldsJson = fieldsJson,
        isSynced = isSynced
    )

    @Test
    fun observeRecommendedTpt_mapsRowsToDomainAndCounts() = runTest {
        val benCache = mockk<BenBasicCache>()
        val domain = mockk<BenBasicDomain>()
        every { benCache.asBasicDomainModel() } returns domain
        val referral = entity(id = 3)
        val repo = repository(listOf(BenWithTbReferralFollowUpCache(benCache, referral, null)))

        val result = repo.observeRecommendedTpt.first()

        assertThat(result).hasSize(1)
        assertThat(result[0].ben).isSameInstanceAs(domain)
        assertThat(result[0].referralFollowUps).isEqualTo(referral)
        assertThat(result[0].tbSuspected).isNull()
        assertThat(repo.tptListCount.first()).isEqualTo(1)
    }

    @Test
    fun getVisits_returnsDaoRows() = runTest {
        val rows = listOf(entity(id = 1), entity(id = 2, followUpDate = "30-09-2026"))
        coEvery { dao.getByBeneficiary(11L) } returns rows

        assertThat(repository().getVisits(11L)).isEqualTo(rows)
    }

    @Test
    fun save_whenExistingRowFound_reusesIdAndMarksUnsynced() = runTest {
        val saved = slot<TBReferralFollowUpEntity>()
        coEvery { dao.getByBeneficiaryAndDate(11L, "29-09-2026") } returns entity(id = 77, isSynced = true)
        coEvery { dao.insertOrUpdate(capture(saved)) } returns 77L

        repository().save(entity(id = 0, isSynced = true))

        assertThat(saved.captured.id).isEqualTo(77L)
        assertThat(saved.captured.isSynced).isFalse()
    }

    @Test
    fun save_whenNoExistingRow_keepsEntityId() = runTest {
        val saved = slot<TBReferralFollowUpEntity>()
        coEvery { dao.getByBeneficiaryAndDate(11L, "29-09-2026") } returns null
        coEvery { dao.insertOrUpdate(capture(saved)) } returns 5L

        repository().save(entity(id = 5))

        assertThat(saved.captured.id).isEqualTo(5L)
        assertThat(saved.captured.isSynced).isFalse()
    }

    @Test
    fun pushPending_whenNothingUnsynced_returnsTrue() = runTest {
        coEvery { dao.getUnsynced() } returns emptyList()

        assertThat(repository().pushPending()).isTrue()
    }

    @Test
    fun pushPending_successfulResponse_marksSyncedAndSendsFields() = runTest {
        val request = slot<TBReferralFollowUpRequest>()
        coEvery { dao.getUnsynced() } returns listOf(entity(id = 9))
        coEvery { api.saveTBReferralFollowUp(capture(request)) } returns
                Response.success(body("""{"statusCode":200}"""))

        assertThat(repository().pushPending()).isTrue()

        assertThat(request.captured.benId).isEqualTo(11L)
        assertThat(request.captured.houseHoldId).isEqualTo(22L)
        assertThat(request.captured.fields["follow_up_status"]).isEqualTo("RECOMMEND_TPT")
        coVerify(exactly = 1) { dao.markSynced(9L, any()) }
    }

    @Test
    fun pushPending_nonJsonBody_isTreatedAsSuccess() = runTest {
        coEvery { dao.getUnsynced() } returns listOf(entity(id = 9))
        coEvery { api.saveTBReferralFollowUp(any()) } returns Response.success(body("OK"))

        assertThat(repository().pushPending()).isTrue()
        coVerify(exactly = 1) { dao.markSynced(9L, any()) }
    }

    @Test
    fun pushPending_bodyStatusNot200_returnsFalse() = runTest {
        coEvery { dao.getUnsynced() } returns listOf(entity(id = 9))
        coEvery { api.saveTBReferralFollowUp(any()) } returns
                Response.success(body("""{"statusCode":500}"""))

        assertThat(repository().pushPending()).isFalse()
        coVerify(exactly = 0) { dao.markSynced(any(), any()) }
    }

    @Test
    fun pushPending_httpError_returnsFalse() = runTest {
        coEvery { dao.getUnsynced() } returns listOf(entity(id = 9))
        coEvery { api.saveTBReferralFollowUp(any()) } returns Response.error(500, body("boom"))

        assertThat(repository().pushPending()).isFalse()
        coVerify(exactly = 0) { dao.markSynced(any(), any()) }
    }

    @Test
    fun pushPending_whenApiThrows_continuesAndReturnsFalse() = runTest {
        coEvery { dao.getUnsynced() } returns listOf(entity(id = 9), entity(id = 10, followUpDate = "30-09-2026"))
        coEvery { api.saveTBReferralFollowUp(any()) } throws RuntimeException("offline") andThen
                Response.success(body("""{"statusCode":200}"""))

        assertThat(repository().pushPending()).isFalse()
        coVerify(exactly = 0) { dao.markSynced(9L, any()) }
        coVerify(exactly = 1) { dao.markSynced(10L, any()) }
    }

    @Test
    fun pullFromServer_withoutLoggedInUser_returnsFalse() = runTest {
        every { preferences.getLoggedInUser() } returns null

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_httpError_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTBReferralFollowUps(any()) } returns Response.error(500, body("x"))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_nullBody_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTBReferralFollowUps(any()) } returns Response.success<ResponseBody>(null)

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_missingData_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTBReferralFollowUps(any()) } returns Response.success(body("{}"))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_nestedDataMissing_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTBReferralFollowUps(any()) } returns Response.success(body("""{"data":{}}"""))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_dataOfUnexpectedType_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTBReferralFollowUps(any()) } returns Response.success(body("""{"data":5}"""))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_invalidJson_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTBReferralFollowUps(any()) } returns Response.success(body("not-json"))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_whenApiThrows_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTBReferralFollowUps(any()) } throws RuntimeException("offline")

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_directArray_skipsInvalidAndUnsyncedRowsAndUpdatesSyncedOnes() = runTest {
        withUser()
        val json = """
            {"data":[
            {"benId":0,"houseHoldId":1,"fields":{"follow_up_date":"01-10-2026"}},
            {"benId":11,"houseHoldId":22,"fields":{"follow_up_date":""}},
            {"benId":11,"houseHoldId":22,"fields":{"follow_up_date":"02-10-2026"}},
            {"benId":11,"houseHoldId":22,"fields":{"follow_up_date":"03-10-2026","referred_on_date":"01-09-2026","follow_up_status":"RECOMMEND_TPT"}}
            ]}
        """.trimIndent()
        val saved = slot<TBReferralFollowUpEntity>()
        coEvery { api.getTBReferralFollowUps(any()) } returns Response.success(body(json))
        coEvery { dao.getByBeneficiaryAndDate(11L, "02-10-2026") } returns entity(id = 40, followUpDate = "02-10-2026", isSynced = false)
        coEvery { dao.getByBeneficiaryAndDate(11L, "03-10-2026") } returns entity(id = 41, followUpDate = "03-10-2026", isSynced = true)
        coEvery { dao.insertOrUpdate(capture(saved)) } returns 41L

        assertThat(repository().pullFromServer()).isTrue()

        coVerify(exactly = 1) { dao.insertOrUpdate(any()) }
        assertThat(saved.captured.id).isEqualTo(41L)
        assertThat(saved.captured.benId).isEqualTo(11L)
        assertThat(saved.captured.houseHoldId).isEqualTo(22L)
        assertThat(saved.captured.referredOnDate).isEqualTo("01-09-2026")
        assertThat(saved.captured.followUpDate).isEqualTo("03-10-2026")
        assertThat(saved.captured.followUpStatus).isEqualTo("RECOMMEND_TPT")
        assertThat(saved.captured.isSynced).isTrue()
        assertThat(saved.captured.fieldsJson).contains("\"follow_up_status\":\"RECOMMEND_TPT\"")
    }

    @Test
    fun pullFromServer_dataAsJsonString_insertsNewRowWithDefaults() = runTest {
        withUser()
        val inner = """[{"benId":12,"houseHoldId":23,"fields":{"follow_up_date":"05-10-2026"}}]"""
        val json = org.json.JSONObject().put("data", inner).toString()
        val saved = slot<TBReferralFollowUpEntity>()
        coEvery { api.getTBReferralFollowUps(any()) } returns Response.success(body(json))
        coEvery { dao.getByBeneficiaryAndDate(12L, "05-10-2026") } returns null
        coEvery { dao.insertOrUpdate(capture(saved)) } returns 1L

        assertThat(repository().pullFromServer()).isTrue()

        assertThat(saved.captured.id).isEqualTo(0L)
        assertThat(saved.captured.benId).isEqualTo(12L)
        assertThat(saved.captured.referredOnDate).isEmpty()
        assertThat(saved.captured.followUpStatus).isNull()
    }
}
