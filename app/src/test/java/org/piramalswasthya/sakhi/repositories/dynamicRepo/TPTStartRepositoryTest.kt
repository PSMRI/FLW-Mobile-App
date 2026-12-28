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
import org.piramalswasthya.sakhi.database.room.dao.BenDao
import org.piramalswasthya.sakhi.database.room.dao.dynamicSchemaDao.TPTFollowUpDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.BenBasicCache
import org.piramalswasthya.sakhi.model.User
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSchemaDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSchemaEntity
import org.piramalswasthya.sakhi.model.dynamicEntity.TPTFollowUpApiRequest
import org.piramalswasthya.sakhi.model.dynamicEntity.TPTFollowUpEntity
import org.piramalswasthya.sakhi.network.AmritApiService
import retrofit2.Response

class TPTStartRepositoryTest : BaseRepositoryTest() {

    private val db = mockk<InAppDb>()
    private val dao = mockk<TPTFollowUpDao>(relaxed = true)
    private val benDao = mockk<BenDao>(relaxed = true)
    private val schemaRepository = mockk<NCDFollowUpFormRepository>(relaxed = true)
    private val api = mockk<AmritApiService>()
    private val preferences = mockk<PreferenceDao>()

    private fun repository(): TPTStartRepository {
        every { db.tptFollowUpDao() } returns dao
        every { db.benDao } returns benDao
        return TPTStartRepository(db, schemaRepository, api, preferences)
    }

    private fun withUser() {
        val user = mockk<User>()
        every { user.userId } returns 4009
        every { preferences.getLoggedInUser() } returns user
    }

    private fun body(text: String): ResponseBody = ResponseBody.create(null, text)

    private fun entity(id: Long, fieldsJson: String, isSynced: Boolean = false, followUpNo: Int = 1) =
        TPTFollowUpEntity(
            id = id,
            benId = 11L,
            houseHoldId = 22L,
            visitNo = 2,
            followUpNo = followUpNo,
            treatmentType = "3HP",
            treatmentStartDate = "29-09-2026",
            followUpDate = "30-10-2026",
            fieldsJson = fieldsJson,
            isSynced = isSynced
        )

    @Test
    fun observeFollowUps_andObserveAll_delegateToDao() = runTest {
        val rows = listOf(entity(1, "{}"))
        every { dao.observeByBeneficiary(11L) } returns flowOf(rows)
        every { dao.observeAll() } returns flowOf(rows)
        val repo = repository()

        assertThat(repo.observeFollowUps(11L).first()).isEqualTo(rows)
        assertThat(repo.observeAllFollowUps().first()).isEqualTo(rows)
    }

    @Test
    fun getFollowUps_returnsDaoRows() = runTest {
        val rows = listOf(entity(1, "{}"))
        coEvery { dao.getByBeneficiary(11L) } returns rows

        assertThat(repository().getFollowUps(11L)).isEqualTo(rows)
    }

    @Test
    fun getFormSchema_prefersSavedSchemaJson() = runTest {
        val schemaJson = FormSchemaDto(formId = "tb_tpt_follow_up", formName = "TPT", version = 4).toJson()
        coEvery { schemaRepository.getSavedSchema("tb_tpt_follow_up") } returns
                FormSchemaEntity("tb_tpt_follow_up", "TPT", "en", 4, schemaJson)

        val schema = repository().getFormSchema("tb_tpt_follow_up")

        assertThat(schema?.formName).isEqualTo("TPT")
        assertThat(schema?.version).isEqualTo(4)
        coVerify(exactly = 0) { schemaRepository.getFormSchema(any()) }
    }

    @Test
    fun getFormSchema_withoutSavedSchema_fallsBackToSchemaRepository() = runTest {
        val remote = FormSchemaDto(formId = "tb_tpt_follow_up", formName = "Remote")
        coEvery { schemaRepository.getSavedSchema("tb_tpt_follow_up") } returns null
        coEvery { schemaRepository.getFormSchema("tb_tpt_follow_up") } returns remote

        assertThat(repository().getFormSchema("tb_tpt_follow_up")).isEqualTo(remote)
    }

    @Test
    fun saveLocally_upsertsAsUnsynced() = runTest {
        val saved = slot<TPTFollowUpEntity>()
        coEvery { dao.upsert(capture(saved)) } returns Unit

        repository().saveLocally(entity(5, "{}", isSynced = true))

        assertThat(saved.captured.id).isEqualTo(5L)
        assertThat(saved.captured.isSynced).isFalse()
    }

    @Test
    fun pushPending_withoutLoggedInUser_returnsFalse() = runTest {
        every { preferences.getLoggedInUser() } returns null

        assertThat(repository().pushPending()).isFalse()
        coVerify(exactly = 0) { dao.getUnsynced() }
    }

    @Test
    fun pushPending_convertsDateFieldsAndMarksSynced() = runTest {
        withUser()
        val request = slot<TPTFollowUpApiRequest>()
        val json = """{"follow_up_date":"30-10-2026","treatment_start_date":"2026-09-29","date_of_death":"","actual_completion_date":"bad","regimen_type":"3HP","notes":null}"""
        coEvery { dao.getUnsynced() } returns listOf(entity(7, json))
        coEvery { api.saveTPTFollowUp(capture(request)) } returns Response.success(body("""{"statusCode":200}"""))

        assertThat(repository().pushPending()).isTrue()

        assertThat(request.captured.benId).isEqualTo(11L)
        assertThat(request.captured.userId).isEqualTo(4009)
        assertThat(request.captured.fields["follow_up_date"]).isEqualTo("2026-10-30 00:00:00")
        assertThat(request.captured.fields["treatment_start_date"]).isEqualTo("2026-09-29 00:00:00")
        assertThat(request.captured.fields["date_of_death"]).isEqualTo("")
        assertThat(request.captured.fields["actual_completion_date"]).isEqualTo("bad")
        assertThat(request.captured.fields["regimen_type"]).isEqualTo("3HP")
        assertThat(request.captured.fields["notes"]).isEqualTo("")
        coVerify(exactly = 1) { dao.markSynced(7L, any()) }
    }

    @Test
    fun pushPending_nonJsonBody_isTreatedAsSuccess() = runTest {
        withUser()
        coEvery { dao.getUnsynced() } returns listOf(entity(7, "{}"))
        coEvery { api.saveTPTFollowUp(any()) } returns Response.success(body("saved"))

        assertThat(repository().pushPending()).isTrue()
        coVerify(exactly = 1) { dao.markSynced(7L, any()) }
    }

    @Test
    fun pushPending_bodyStatusNot200_returnsFalse() = runTest {
        withUser()
        coEvery { dao.getUnsynced() } returns listOf(entity(7, "{}"))
        coEvery { api.saveTPTFollowUp(any()) } returns Response.success(body("""{"statusCode":409}"""))

        assertThat(repository().pushPending()).isFalse()
        coVerify(exactly = 0) { dao.markSynced(any(), any()) }
    }

    @Test
    fun pushPending_httpError_returnsFalse() = runTest {
        withUser()
        coEvery { dao.getUnsynced() } returns listOf(entity(7, "{}"))
        coEvery { api.saveTPTFollowUp(any()) } returns Response.error(500, body("x"))

        assertThat(repository().pushPending()).isFalse()
        coVerify(exactly = 0) { dao.markSynced(any(), any()) }
    }

    @Test
    fun pushPending_invalidFieldsJson_returnsFalse() = runTest {
        withUser()
        coEvery { dao.getUnsynced() } returns listOf(entity(7, "not json at all ["))

        assertThat(repository().pushPending()).isFalse()
        coVerify(exactly = 0) { api.saveTPTFollowUp(any()) }
    }

    @Test
    fun pushPending_whenApiThrows_returnsFalse() = runTest {
        withUser()
        coEvery { dao.getUnsynced() } returns listOf(entity(7, "{}"))
        coEvery { api.saveTPTFollowUp(any()) } throws RuntimeException("offline")

        assertThat(repository().pushPending()).isFalse()
    }

    @Test
    fun pullFromServer_withoutLoggedInUser_returnsFalse() = runTest {
        every { preferences.getLoggedInUser() } returns null

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_httpError_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTPTFollowUps(any()) } returns Response.error(500, body("x"))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_nullBody_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTPTFollowUps(any()) } returns Response.success<ResponseBody>(null)

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_dataOfUnexpectedType_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTPTFollowUps(any()) } returns Response.success(body("""{"data":5}"""))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_invalidStringData_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTPTFollowUps(any()) } returns Response.success(body("""{"data":"not an array"}"""))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_invalidJson_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTPTFollowUps(any()) } returns Response.success(body("<html>"))

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_whenApiThrows_returnsFalse() = runTest {
        withUser()
        coEvery { api.getTPTFollowUps(any()) } throws RuntimeException("offline")

        assertThat(repository().pullFromServer()).isFalse()
    }

    @Test
    fun pullFromServer_directArray_skipsInvalidAndUnsyncedAndUpdatesExisting() = runTest {
        withUser()
        val json = """
            {"data":[
            {"benId":0,"fields":{"monthly_follow_up":"Month-1"}},
            {"benId":11,"fields":{}},
            {"benId":11,"fields":{"monthly_follow_up":"Month-2"}},
            {"benId":11,"fields":{"monthly_follow_up":"Month-3","regimen_type":"6H","treatment_start_date":"2026-09-29T00:00:00.000Z","follow_up_date":"2026-12-01","date_of_death":null,"notes":"ok"}}
            ]}
        """.trimIndent()
        val saved = slot<TPTFollowUpEntity>()
        coEvery { api.getTPTFollowUps(any()) } returns Response.success(body(json))
        coEvery { dao.getByFollowUpNo(11L, 2) } returns entity(30, "{}", isSynced = false, followUpNo = 2)
        coEvery { dao.getByFollowUpNo(11L, 3) } returns entity(31, "{}", isSynced = true, followUpNo = 3)
        coEvery { dao.upsert(capture(saved)) } returns Unit

        assertThat(repository().pullFromServer()).isTrue()

        coVerify(exactly = 1) { dao.upsert(any()) }
        assertThat(saved.captured.id).isEqualTo(31L)
        assertThat(saved.captured.houseHoldId).isEqualTo(22L)
        assertThat(saved.captured.visitNo).isEqualTo(2)
        assertThat(saved.captured.followUpNo).isEqualTo(3)
        assertThat(saved.captured.treatmentType).isEqualTo("6H")
        assertThat(saved.captured.treatmentStartDate).isEqualTo("29-09-2026")
        assertThat(saved.captured.followUpDate).isEqualTo("01-12-2026")
        assertThat(saved.captured.isSynced).isTrue()
        assertThat(saved.captured.fieldsJson).contains("\"date_of_death\":\"\"")
        assertThat(saved.captured.fieldsJson).contains("\"notes\":\"ok\"")
        coVerify(exactly = 0) { benDao.getBenById(any()) }
    }

    @Test
    fun pullFromServer_dataAsJsonString_newRecordUsesBeneficiaryHousehold() = runTest {
        withUser()
        val inner = """[{"ben_id":12,"fieldsJson":{"follow_up_date":"unparseable"}}]"""
        val json = org.json.JSONObject().put("data", inner).toString()
        val saved = slot<TPTFollowUpEntity>()
        val ben = mockk<BenBasicCache>()
        every { ben.hhId } returns 77L
        coEvery { api.getTPTFollowUps(any()) } returns Response.success(body(json))
        coEvery { dao.getByFollowUpNo(12L, 0) } returns null
        coEvery { benDao.getBenById(12L) } returns ben
        coEvery { dao.upsert(capture(saved)) } returns Unit

        assertThat(repository().pullFromServer()).isTrue()

        assertThat(saved.captured.id).isEqualTo(0L)
        assertThat(saved.captured.benId).isEqualTo(12L)
        assertThat(saved.captured.houseHoldId).isEqualTo(77L)
        assertThat(saved.captured.visitNo).isEqualTo(1)
        assertThat(saved.captured.followUpNo).isEqualTo(0)
        assertThat(saved.captured.followUpDate).isEqualTo("unparseable")
        assertThat(saved.captured.treatmentType).isNull()
    }

    @Test
    fun pullFromServer_newRecordWithUnknownBeneficiary_defaultsHouseholdToZero() = runTest {
        withUser()
        val json = """{"data":{"data":[{"benId":13,"fields":{"monthly_follow_up":"month-4"}}]}}"""
        val saved = slot<TPTFollowUpEntity>()
        coEvery { api.getTPTFollowUps(any()) } returns Response.success(body(json))
        coEvery { dao.getByFollowUpNo(13L, 4) } returns null
        coEvery { benDao.getBenById(13L) } returns null
        coEvery { dao.upsert(capture(saved)) } returns Unit

        assertThat(repository().pullFromServer()).isTrue()

        assertThat(saved.captured.houseHoldId).isEqualTo(0L)
        assertThat(saved.captured.followUpNo).isEqualTo(4)
    }
}
