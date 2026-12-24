package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.followUp

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import io.mockk.coEvery
import io.mockk.Runs
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.verify
import io.mockk.impl.annotations.MockK
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.TBSuspectedCache
import org.piramalswasthya.sakhi.model.dynamicEntity.ConditionalLogic
import org.piramalswasthya.sakhi.model.dynamicEntity.FieldValidationDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormFieldDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSchemaDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSchemaEntity
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSectionDto
import org.piramalswasthya.sakhi.model.dynamicEntity.GCReferralFollowUpEntity
import org.piramalswasthya.sakhi.model.dynamicEntity.NCDReferalFormResponseJsonEntity
import org.piramalswasthya.sakhi.model.dynamicEntity.TBReferralFollowUpEntity
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.TBRepo
import org.piramalswasthya.sakhi.repositories.dynamicRepo.NCDFollowUpFormRepository
import org.piramalswasthya.sakhi.repositories.dynamicRepo.TBReferralFollowUpRepository
import org.piramalswasthya.sakhi.repositories.dynamicRepo.GCReferralFollowUpRepository
import org.piramalswasthya.sakhi.utils.dynamicFormConstants.FormConstants
import org.piramalswasthya.sakhi.work.WorkerUtils
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class NCDReferalFormViewModelTest : BaseViewModelTest() {

    @MockK private lateinit var repository: NCDFollowUpFormRepository
    @MockK private lateinit var tbReferralFollowUpRepository: TBReferralFollowUpRepository
    @MockK private lateinit var gcReferralFollowUpRepository: GCReferralFollowUpRepository
    @MockK private lateinit var tbRepo: TBRepo
    @MockK private lateinit var benRepo: BenRepo
    @MockK private lateinit var context: Context

    private lateinit var viewModel: NCDReferalFormViewModel

    @Before
    override fun setUp() {
        super.setUp()
        // FLW-1281 QA: gender decides the Type of cancer options; tests that need a ben stub it later
        coEvery { benRepo.getBenFromId(any()) } returns null
        viewModel = buildViewModel("Suspected NCD case")
    }

    private fun buildViewModel(referReason: String, isViewMode: Boolean = false, followUpRecordId: Int = -1) = NCDReferalFormViewModel(
        repository,
        tbReferralFollowUpRepository,
        gcReferralFollowUpRepository,
        tbRepo,
        benRepo,
        context,
        SavedStateHandle(mapOf(
            "benId" to 1L,
            "hhId" to 2L,
            "referReason" to referReason,
            "referredDate" to 0L,
            "isViewMode" to isViewMode,
            "followUpRecordId" to followUpRecordId
        ))
    )

    @Test
    fun `referReason is read from the saved state handle`() {
        assertEquals("Suspected NCD case", viewModel.referReason)
    }

    @Test
    fun `loadFormSchema uses the NCD form id for a non TB referral`() = runTest {
        stubNcd(defaultNcdSchema())

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        coVerify { repository.getSavedSchema(FormConstants.CDTF_001) }
        coVerify(exactly = 0) { repository.getSavedSchema(FormConstants.Tb_Referral_Follow_Up) }
    }

    @Test
    fun `loadFormSchema uses the TB follow up form id for a TB screening referral`() = runTest {
        viewModel = buildViewModel("TB Screening Form")
        stubNcd(defaultNcdSchema())

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        coVerify { repository.getSavedSchema(FormConstants.Tb_Referral_Follow_Up) }
        coVerify { repository.getFormSchema(FormConstants.Tb_Referral_Follow_Up) }
    }

    @Test
    fun `loadFormSchema uses the TB follow up form id for a TB suspected referral ignoring case`() = runTest {
        viewModel = buildViewModel("tb suspected")
        stubNcd(defaultNcdSchema())

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        coVerify { repository.getSavedSchema(FormConstants.Tb_Referral_Follow_Up) }
        coVerify(exactly = 0) { repository.getSavedSchema(FormConstants.CDTF_001) }
    }

    // Cold and Fever referrals of one beneficiary: each card has its own follow-up (FLW-1229).
    private val oct20 = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 20) }.timeInMillis

    private fun buildGcViewModel(referReason: String) = NCDReferalFormViewModel(
        repository,
        tbReferralFollowUpRepository,
        gcReferralFollowUpRepository,
        tbRepo,
        benRepo,
        context,
        SavedStateHandle(
            mapOf(
                "benId" to 1L, "hhId" to 2L, "referReason" to referReason,
                "referredDate" to oct20, "referralType" to "GENERAL_CHECKUP"
            )
        )
    )

    private fun gcFollowUp(reason: String) = GCReferralFollowUpEntity(
        id = 7, benId = 1L, houseHoldId = 2L, referredOnDate = "2026-10-20", followUpDate = "2026-10-28",
        followUpStatus = "treated_at_hwc", fieldsJson = """{"follow_up_date":"2026-10-28"}""",
        referralReason = reason, referralMonth = 202610
    )

    @Test
    fun `general check-up follow-up of a second reason opens empty after the first is done`() = runTest {
        viewModel = buildGcViewModel("General Check-up: Fever")
        stubNcd(ncdSchema(ncdField("follow_up_date")))
        coEvery { gcReferralFollowUpRepository.getForReferral(1L, "General Check-up: Cold", 202610) } returns
                gcFollowUp("General Check-up: Cold")
        coEvery { gcReferralFollowUpRepository.getForReferral(1L, "General Check-up: Fever", 202610) } returns null

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertFalse(viewModel.isTbFormAlreadyFilled)
        assertNull(ncdFieldOf("follow_up_date").value)
    }

    @Test
    fun `general check-up follow-up already done for this reason opens filled`() = runTest {
        viewModel = buildGcViewModel("General Check-up: Cold")
        stubNcd(ncdSchema(ncdField("follow_up_date")))
        coEvery { gcReferralFollowUpRepository.getForReferral(1L, "General Check-up: Cold", 202610) } returns
                gcFollowUp("General Check-up: Cold")

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertTrue(viewModel.isTbFormAlreadyFilled)
    }

    @Test
    fun `general check-up follow-up is saved against its referral`() = runTest {
        viewModel = buildGcViewModel("General Check-up: Fever")
        stubNcd(ncdSchema(ncdField("follow_up_date")))
        coEvery { gcReferralFollowUpRepository.getForReferral(any(), any(), any()) } returns null
        val saved = slot<GCReferralFollowUpEntity>()
        coEvery { gcReferralFollowUpRepository.save(capture(saved)) } returns 1L
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "28-10-2026")

        runCatching { viewModel.saveFormResponses(1L, 2L) }

        assertEquals("General Check-up: Fever", saved.captured.referralReason)
        assertEquals(202610, saved.captured.referralMonth)
        assertEquals("2026-10-20", saved.captured.referredOnDate)
        assertEquals("2026-10-28", saved.captured.followUpDate)
    }

    @Test
    fun `viewModel initializes successfully`() {
        assertNotNull(viewModel)
    }

    @Test
    fun `schema is initially null`() {
        assertNull(viewModel.schema.value)
    }

    @Test
    fun `visitHistory is not null`() {
        assertNotNull(viewModel.visitHistory)
    }

    @Test
    fun `getVisibleFields returns empty when schema null`() {
        assertTrue(viewModel.getVisibleFields().isEmpty())
    }

    @Test
    fun `visitNo defaults to 1`() {
        assertEquals(1, viewModel.visitNo)
    }

    // =====================================================
    // Helpers
    // =====================================================

    private fun ncdField(
        id: String,
        conditional: ConditionalLogic? = null,
        options: Any? = null,
        validation: FieldValidationDto? = null
    ) = FormFieldDto(
        fieldId = id,
        label = id,
        type = "text",
        options = options,
        conditional = conditional,
        validation = validation
    )

    private fun ncdSchema(vararg fields: FormFieldDto) = FormSchemaDto(
        formId = "CDTF_001",
        formName = "NCD Referral",
        version = 3,
        sections = listOf(
            FormSectionDto(sectionId = "s1", sectionTitle = "Section 1", fields = fields.toList())
        )
    )

    private fun ncdVisit(
        visitNo: Int,
        followUpNo: Int,
        treatmentStartDate: String = "2024-01-10",
        followUpDate: String? = null,
        formDataJson: String = """{"fields":{}}"""
    ) = NCDReferalFormResponseJsonEntity(
        benId = 1L,
        hhId = 2L,
        visitNo = visitNo,
        followUpNo = followUpNo,
        treatmentStartDate = treatmentStartDate,
        followUpDate = followUpDate,
        diagnosisCodes = null,
        formId = "CDTF_001",
        version = 1,
        formDataJson = formDataJson
    )

    private fun defaultNcdSchema() = ncdSchema(
        ncdField("visit_label"),
        ncdField("follow_up_no"),
        ncdField("follow_up_date"),
        ncdField("diagnosis"),
        ncdField("treatment_start_date")
    )

    private fun stubNcd(
        dto: FormSchemaDto?,
        history: List<NCDReferalFormResponseJsonEntity> = emptyList(),
        cached: FormSchemaEntity? = null
    ) {
        coEvery { tbReferralFollowUpRepository.getVisits(any()) } returns emptyList()
        coEvery { repository.getAllVisitsByBeneficiary(any(), any()) } returns history
        coEvery { repository.getSavedSchema(any()) } returns cached
        coEvery { repository.getFormSchema(any()) } returns dto
        // FLW-1281
        coEvery { repository.getReferralsOfBen(any()) } returns emptyList()
        coEvery { repository.getFormResponseById(any()) } returns null
    }

    private fun ncdFieldOf(id: String): FormFieldDto =
        viewModel.schema.value!!.sections.flatMap { it.fields }.first { it.fieldId == id }

    // =====================================================
    // Default state Tests
    // =====================================================

    @Test
    fun `followUpNo defaults to 0`() {
        assertEquals(0, viewModel.followUpNo)
    }

    @Test
    fun `isFollowUpMode defaults to false`() {
        assertFalse(viewModel.isFollowUpMode)
    }

    @Test
    fun `isViewMode defaults to false`() {
        assertFalse(viewModel.isViewMode)
    }

    @Test
    fun `edit enables saved referral fields while keeping referred date locked`() = runTest {
        viewModel = buildViewModel("TB Screening Form", isViewMode = true)
        stubNcd(ncdSchema(ncdField("referred_on_date"), ncdField("follow_up_date")))

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertTrue(viewModel.isViewMode)
        assertFalse(ncdFieldOf("follow_up_date").isEditable)

        viewModel.enableFormEditing()

        assertFalse(viewModel.isViewMode)
        assertFalse(ncdFieldOf("referred_on_date").isEditable)
        assertTrue(ncdFieldOf("follow_up_date").isEditable)
    }

    @Test
    fun `visitHistory is initially empty`() {
        assertTrue(viewModel.visitHistory.value.isEmpty())
    }

    @Test
    fun `updateFieldValue does nothing when schema is null`() {
        viewModel.updateFieldValue("diagnosis", "DM")
        assertNull(viewModel.schema.value)
    }

    // =====================================================
    // loadFormSchema() Tests
    // =====================================================

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `loadFormSchema prepares a first visit`() = runTest {
        stubNcd(defaultNcdSchema())

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertNotNull(viewModel.schema.value)
        assertEquals(1, viewModel.visitNo)
        assertEquals(0, viewModel.followUpNo)
        assertFalse(viewModel.isFollowUpMode)
        assertEquals("Visit-1", ncdFieldOf("visit_label").value)
        assertFalse(ncdFieldOf("visit_label").isEditable)
        assertEquals("0", ncdFieldOf("follow_up_no").value)
        assertFalse(ncdFieldOf("follow_up_date").visible)
        assertTrue(ncdFieldOf("diagnosis").isEditable)
    }
    */

    @Test
    fun `loadFormSchema keeps schema null when nothing is available`() = runTest {
        stubNcd(null)

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertNull(viewModel.schema.value)
    }

    @Test
    fun `loadFormSchema loads schema from the cached entity`() = runTest {
        val dto = defaultNcdSchema()
        stubNcd(
            dto = null,
            cached = FormSchemaEntity(
                formId = "CDTF_001",
                formName = "NCD Referral",
                language = "en",
                version = 3,
                schemaJson = dto.toJson()
            )
        )

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals("CDTF_001", viewModel.schema.value?.formId)
    }

    @Test
    fun `loadFormSchema populates visitHistory`() = runTest {
        stubNcd(defaultNcdSchema(), history = listOf(ncdVisit(1, 0)))

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(1, viewModel.visitHistory.value.size)
    }

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `loadFormSchema switches to follow up mode after a main visit`() = runTest {
        stubNcd(defaultNcdSchema(), history = listOf(ncdVisit(1, 0)))

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(1, viewModel.visitNo)
        assertEquals(1, viewModel.followUpNo)
        assertTrue(viewModel.isFollowUpMode)
        assertTrue(ncdFieldOf("follow_up_date").visible)
        assertTrue(ncdFieldOf("follow_up_date").isEditable)
        assertNull(ncdFieldOf("follow_up_date").value)
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `loadFormSchema rolls over to the next visit after six follow ups`() = runTest {
        stubNcd(defaultNcdSchema(), history = listOf(ncdVisit(1, 6)))

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(2, viewModel.visitNo)
        assertEquals(0, viewModel.followUpNo)
        assertFalse(viewModel.isFollowUpMode)
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `loadFormSchema copies the diagnosis array from the last main visit`() = runTest {
        stubNcd(
            defaultNcdSchema(),
            history = listOf(
                ncdVisit(
                    1,
                    0,
                    formDataJson = """{"fields":{"diagnosis":["DM","HTN"],"treatment_start_date":"2024-01-10"}}"""
                )
            )
        )

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(listOf("DM", "HTN"), ncdFieldOf("diagnosis").value)
        assertFalse(ncdFieldOf("diagnosis").isEditable)
        assertEquals("2024-01-10", ncdFieldOf("treatment_start_date").value)
        assertFalse(ncdFieldOf("treatment_start_date").isEditable)
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `loadFormSchema splits a comma separated diagnosis`() = runTest {
        stubNcd(
            defaultNcdSchema(),
            history = listOf(
                ncdVisit(1, 0, formDataJson = """{"fields":{"diagnosis":"DM, HTN"}}""")
            )
        )

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(listOf("DM", "HTN"), ncdFieldOf("diagnosis").value)
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `loadFormSchema uses an empty diagnosis when none is stored`() = runTest {
        stubNcd(defaultNcdSchema(), history = listOf(ncdVisit(1, 0)))

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(emptyList<String>(), ncdFieldOf("diagnosis").value)
    }
    */

    @Test
    fun `loadFormSchema in view mode disables fields`() = runTest {
        stubNcd(defaultNcdSchema())
        viewModel.isViewMode = true

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertFalse(ncdFieldOf("diagnosis").isEditable)
        assertFalse(ncdFieldOf("visit_label").isEditable)
    }

    // =====================================================
    // updateFieldValue() Tests
    // =====================================================

    @Test
    fun `updateFieldValue replaces the field value`() = runTest {
        stubNcd(defaultNcdSchema())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        viewModel.updateFieldValue("treatment_start_date", "10-01-2024")

        assertEquals("10-01-2024", ncdFieldOf("treatment_start_date").value)
    }

    @Test
    fun `updateFieldValue clears the field error message`() = runTest {
        stubNcd(defaultNcdSchema())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        ncdFieldOf("diagnosis").errorMessage = "required"

        viewModel.updateFieldValue("diagnosis", "DM")

        assertNull(ncdFieldOf("diagnosis").errorMessage)
    }

    // =====================================================
    // getVisibleFields() Tests
    // =====================================================

    @Test
    fun `getVisibleFields resolves the visit label`() = runTest {
        stubNcd(defaultNcdSchema())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        val fields = viewModel.getVisibleFields()

        assertEquals("Visit-1", fields.first { it.fieldId == "visit_label" }.value)
    }

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `getVisibleFields excludes hidden follow up date`() = runTest {
        stubNcd(defaultNcdSchema())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        val fields = viewModel.getVisibleFields()

        assertTrue(fields.none { it.fieldId == "follow_up_date" })
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `getVisibleFields maps options validation and conditional`() = runTest {
        stubNcd(
            ncdSchema(
                ncdField("diagnosis", options = listOf("DM", "HTN")),
                ncdField(
                    "other_diagnosis",
                    conditional = ConditionalLogic("diagnosis", "DM"),
                    validation = FieldValidationDto(min = 1f, max = 5f, maxLength = 20)
                )
            )
        )
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        val fields = viewModel.getVisibleFields()

        assertEquals(2, fields.first { it.fieldId == "diagnosis" }.options?.size)
        val other = fields.first { it.fieldId == "other_diagnosis" }
        assertNotNull(other.validation)
        assertNotNull(other.conditional)
    }
    */

    // =====================================================
    // saveFormResponses() Tests
    // =====================================================

    @Test
    fun `saveFormResponses does nothing when schema is null`() = runTest {
        runCatching { viewModel.saveFormResponses(1L, 2L) }
        advanceUntilIdle()

        coVerify(exactly = 0) {
            repository.saveVisitOrFollowUp(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        }
    }

    @Test
    fun `saveFormResponses persists the visit with a diagnosis list`() = runTest {
        stubNcd(defaultNcdSchema())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("treatment_start_date", "10-01-2024")
        viewModel.updateFieldValue("diagnosis", listOf("DM", "HTN"))

        runCatching { viewModel.saveFormResponses(1L, 2L) }
        advanceUntilIdle()

        coVerify {
            repository.saveVisitOrFollowUp(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        }
    }

    @Test
    fun `saveFormResponses persists a comma separated diagnosis`() = runTest {
        stubNcd(defaultNcdSchema())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("diagnosis", "DM, HTN")

        runCatching { viewModel.saveFormResponses(1L, 2L) }
        advanceUntilIdle()

        coVerify {
            repository.saveVisitOrFollowUp(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        }
    }

    // =====================================================
    // getFollowUpDateErrorFromUI() Tests
    // =====================================================

    @Test
    fun `getFollowUpDateErrorFromUI returns null when the field is absent`() {
        assertNull(viewModel.getFollowUpDateErrorFromUI())
    }

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `getFollowUpDateErrorFromUI reports a missing follow up date`() = runTest {
        stubNcd(defaultNcdSchema(), history = listOf(ncdVisit(1, 0)))
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        val error = viewModel.getFollowUpDateErrorFromUI()

        assertNotNull(error)
        assertEquals(R.string.follow_up_date_required_or_invalid, error!!.resId)
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `getFollowUpDateErrorFromUI reports a date before the treatment start`() = runTest {
        stubNcd(defaultNcdSchema(), history = listOf(ncdVisit(1, 0)))
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "05-01-2024")

        val error = viewModel.getFollowUpDateErrorFromUI()

        assertNotNull(error)
        assertEquals(R.string.follow_up_must_be_after_treatment, error!!.resId)
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `getFollowUpDateErrorFromUI reports an invalid treatment date in db`() = runTest {
        stubNcd(defaultNcdSchema(), history = listOf(ncdVisit(1, 0, treatmentStartDate = "10/01/2024")))
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "10-03-2024")

        val error = viewModel.getFollowUpDateErrorFromUI()

        assertNotNull(error)
        assertEquals(R.string.invalid_treatment_date_in_db, error!!.resId)
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `getFollowUpDateErrorFromUI rejects a future month`() = runTest {
        val treatment = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(
            Calendar.getInstance().time
        )
        val nextMonthFirst = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(
            Calendar.getInstance().apply {
                add(Calendar.MONTH, 1)
                set(Calendar.DAY_OF_MONTH, 1)
            }.time
        )
        stubNcd(defaultNcdSchema(), history = listOf(ncdVisit(1, 0, treatmentStartDate = treatment)))
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", nextMonthFirst)

        val error = viewModel.getFollowUpDateErrorFromUI()

        assertNotNull(error)
        assertEquals(R.string.follow_up_cannot_be_future_month, error!!.resId)
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `getFollowUpDateErrorFromUI accepts the month after the last follow up`() = runTest {
        stubNcd(
            defaultNcdSchema(),
            history = listOf(
                ncdVisit(1, 0),
                ncdVisit(1, 1, followUpDate = "2024-02-05")
            )
        )
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "10-03-2024")

        assertNull(viewModel.getFollowUpDateErrorFromUI())
    }
    */

    // FLW-1281: replaced by the per-referral Visit-n flow (see the FLW-1281 tests below)
    /*
    @Test
    fun `getFollowUpDateErrorFromUI rejects a month that is not the next one`() = runTest {
        stubNcd(
            defaultNcdSchema(),
            history = listOf(
                ncdVisit(1, 0),
                ncdVisit(1, 1, followUpDate = "2024-02-05")
            )
        )
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "10-05-2024")

        val error = viewModel.getFollowUpDateErrorFromUI()

        assertNotNull(error)
        assertEquals(R.string.follow_up_must_be_next_month, error!!.resId)
    }
    */

    // =====================================================
    // FLW-1281: NCD referral follow-up (Visit-n per referral)
    // =====================================================

    private fun ncdRecord(
        id: Int,
        visitNo: Int,
        followUpNo: Int,
        fields: String = "",
        diagnosisCodes: String? = "Diabetes (DM)",
        treatmentStartDate: String = "2024-01-10",
        followUpDate: String? = null
    ) = NCDReferalFormResponseJsonEntity(
        id = id,
        benId = 1L,
        hhId = 2L,
        visitNo = visitNo,
        followUpNo = followUpNo,
        treatmentStartDate = treatmentStartDate,
        followUpDate = followUpDate,
        diagnosisCodes = diagnosisCodes,
        formId = "CDTF_001",
        version = 1,
        formDataJson = """{"fields":{$fields}}"""
    )

    private fun ncdSchemaWithStatus() = ncdSchema(
        ncdField("visit_label"),
        ncdField("follow_up_no"),
        ncdField("diagnosis"),
        ncdField("treatment_start_date"),
        ncdField("follow_up_date")
    )

    @Test
    fun `FLW-1281 first visit of a referral is Visit-1 with status options and dates`() = runTest {
        stubNcd(ncdSchemaWithStatus())

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(1, viewModel.visitNo)
        assertEquals("Visit-1", ncdFieldOf("visit_label").value)
        assertFalse(ncdFieldOf("follow_up_no").visible)
        assertTrue(ncdFieldOf("diagnosis").isEditable)
        assertEquals(5, (ncdFieldOf("diagnosis").options as List<*>).size)
        assertFalse(ncdFieldOf("cancer_type").visible)
        assertTrue(ncdFieldOf("treatment_start_date").isEditable)
        assertTrue(ncdFieldOf("follow_up_date").visible)
        assertTrue(ncdFieldOf("follow_up_date").required)
        assertFalse(viewModel.isNcdReadOnly)
    }

    @Test
    fun `FLW-1281 next visit carries the status and the treatment date`() = runTest {
        stubNcd(
            ncdSchemaWithStatus(),
            history = listOf(ncdRecord(5, 1, 0, fields = """"diagnosis":["DM","HTN"]"""))
        )

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(2, viewModel.visitNo)
        assertEquals("Visit-2", ncdFieldOf("visit_label").value)
        assertEquals(listOf("Diabetes (DM)", "Hypertension (BP)"), ncdFieldOf("diagnosis").value)
        assertTrue(ncdFieldOf("diagnosis").isEditable)
        assertEquals("10-01-2024", ncdFieldOf("treatment_start_date").value)
        assertFalse(ncdFieldOf("treatment_start_date").isEditable)
    }

    @Test
    fun `FLW-1281 visits of another referral are not counted`() = runTest {
        stubNcd(
            ncdSchemaWithStatus(),
            history = listOf(
                ncdRecord(5, 1, 0, fields = """"referral_reason":"Suspected COPD case","referral_month":202401""")
            )
        )

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(1, viewModel.visitNo)
    }

    @Test
    fun `FLW-1281 normal keeps only normal and hides the dates`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        viewModel.updateFieldValue("diagnosis", listOf("Diabetes (DM)", "Normal"))

        assertEquals(listOf("Normal"), ncdFieldOf("diagnosis").value)
        assertFalse(ncdFieldOf("treatment_start_date").visible)
        assertFalse(ncdFieldOf("follow_up_date").visible)
        assertNull(ncdFieldOf("follow_up_date").value)
    }

    @Test
    fun `FLW-1281 cancer shows the type of cancer`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        viewModel.updateFieldValue("diagnosis", listOf("Cancer"))

        assertTrue(ncdFieldOf("cancer_type").visible)
        assertTrue(viewModel.getNcdErrors().any { it.fieldId == "cancer_type" && it.resId == R.string.ncd_select_cancer_type })

        viewModel.updateFieldValue("cancer_type", "Oral")
        assertTrue(viewModel.getNcdErrors().none { it.fieldId == "cancer_type" })
    }

    @Test
    fun `FLW-1281 status is required`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertTrue(viewModel.getNcdErrors().any { it.fieldId == "diagnosis" && it.resId == R.string.ncd_select_follow_up_status })
    }

    @Test
    fun `FLW-1281 follow up date cannot be before the previous visit's follow up date`() = runTest {
        stubNcd(
            ncdSchemaWithStatus(),
            history = listOf(ncdRecord(5, 1, 0, followUpDate = "2024-03-01"))
        )
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        viewModel.updateFieldValue("follow_up_date", "15-02-2024")
        assertTrue(viewModel.getNcdErrors().any { it.fieldId == "follow_up_date" && it.resId == R.string.ncd_select_date_between })

        viewModel.updateFieldValue("follow_up_date", "05-03-2024")
        assertTrue(viewModel.getNcdErrors().none { it.fieldId == "follow_up_date" })
    }

    @Test
    fun `FLW-1281 QA next visit cannot be on the previous visit's follow up date`() = runTest {
        stubNcd(
            ncdSchemaWithStatus(),
            history = listOf(ncdRecord(5, 1, 0, followUpDate = "2024-03-01"))
        )
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        viewModel.updateFieldValue("follow_up_date", "01-03-2024")
        assertTrue(viewModel.getNcdErrors().any {
            it.fieldId == "follow_up_date" && it.resId == R.string.ncd_select_date_between && it.formatArgs == listOf("02-03-2024")
        })
        assertEquals("02-03-2024", ncdFieldOf("follow_up_date").validation?.minDate)

        viewModel.updateFieldValue("follow_up_date", "02-03-2024")
        assertTrue(viewModel.getNcdErrors().none { it.fieldId == "follow_up_date" })
    }

    @Test
    fun `FLW-1281 QA previous visit today asks to record the next visit from tomorrow`() = runTest {
        val db = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)
        val ui = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
        val today = Calendar.getInstance().time
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1) }.time
        stubNcd(
            ncdSchemaWithStatus(),
            history = listOf(ncdRecord(5, 1, 0, followUpDate = db.format(today)))
        )
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        viewModel.updateFieldValue("follow_up_date", ui.format(today))
        assertTrue(viewModel.getNcdErrors().any {
            it.fieldId == "follow_up_date" && it.resId == R.string.ncd_next_visit_from && it.formatArgs == listOf(ui.format(tomorrow))
        })
    }

    private fun cancerOptions(): List<String> =
        (ncdFieldOf("cancer_type").options as List<*>).map { (it as org.piramalswasthya.sakhi.model.dynamicEntity.OptionItem).value.toString() }

    @Test
    fun `FLW-1281 QA a man sees only Oral and Other cancer types`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        coEvery { benRepo.getBenFromId(1L) } returns mockk<BenRegCache> {
            every { gender } returns org.piramalswasthya.sakhi.model.Gender.MALE
        }
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(listOf("Oral", "Other"), cancerOptions())
    }

    @Test
    fun `FLW-1281 QA a woman sees all cancer types`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        coEvery { benRepo.getBenFromId(1L) } returns mockk<BenRegCache> {
            every { gender } returns org.piramalswasthya.sakhi.model.Gender.FEMALE
        }
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(listOf("Oral", "Cervical", "Breast", "Other"), cancerOptions())
    }

    @Test
    fun `FLW-1281 QA a man's next visit drops a carried female-only cancer type`() = runTest {
        stubNcd(
            ncdSchemaWithStatus(),
            history = listOf(ncdRecord(5, 1, 0, fields = """"diagnosis":["Cancer"],"cancer_type":"Breast""""))
        )
        coEvery { benRepo.getBenFromId(1L) } returns mockk<BenRegCache> {
            every { gender } returns org.piramalswasthya.sakhi.model.Gender.MALE
        }
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertNull(ncdFieldOf("cancer_type").value)
        assertEquals(listOf("Oral", "Other"), cancerOptions())
    }

    @Test
    fun `FLW-1281 viewing a saved visit is read only with its own values`() = runTest {
        viewModel = buildViewModel("Suspected NCD case", isViewMode = true, followUpRecordId = 5)
        stubNcd(
            ncdSchemaWithStatus(),
            history = listOf(
                ncdRecord(
                    5, 1, 0,
                    fields = """"diagnosis":["Cancer"],"cancer_type":"Oral","follow_up_date":"05-02-2024"""",
                    diagnosisCodes = "Cancer"
                ),
                ncdRecord(6, 1, 1)
            )
        )

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertTrue(viewModel.isNcdReadOnly)
        assertEquals(1, viewModel.visitNo)
        assertEquals(listOf("Cancer"), ncdFieldOf("diagnosis").value)
        assertFalse(ncdFieldOf("diagnosis").isEditable)
        assertEquals("Oral", ncdFieldOf("cancer_type").value)
        assertEquals("05-02-2024", ncdFieldOf("follow_up_date").value)
        assertTrue(viewModel.getNcdErrors().isEmpty())
    }

    @Test
    fun `FLW-1281 save keeps the server numbering of the beneficiary`() = runTest {
        stubNcd(ncdSchemaWithStatus(), history = listOf(ncdRecord(5, 1, 6)))
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "05-03-2024")
        val json = slot<String>()

        runCatching { viewModel.saveFormResponses(1L, 2L) }
        advanceUntilIdle()

        coVerify {
            repository.saveVisitOrFollowUp(
                1L, 2L, 2, 0, "2024-01-10", "2024-03-05", listOf("Diabetes (DM)"), "CDTF_001", capture(json), any()
            )
        }
        assertTrue(json.captured.contains("\"referral_reason\":\"Suspected NCD case\""))
        assertTrue(json.captured.contains("visit_saved_at"))
    }

    @Test
    fun `FLW-1281 save of a normal visit sends no dates`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("diagnosis", listOf("Normal"))

        runCatching { viewModel.saveFormResponses(1L, 2L) }
        advanceUntilIdle()

        coVerify {
            repository.saveVisitOrFollowUp(1L, 2L, 1, 0, "", null, listOf("Normal"), "CDTF_001", any(), any())
        }
    }

    @Test
    fun `FLW-1281 next visit maps legacy statuses and carries the cancer type`() = runTest {
        stubNcd(
            ncdSchemaWithStatus(),
            history = listOf(
                ncdRecord(5, 1, 0, fields = """"diagnosis":["Cancer of mouth","Unknown","Normal"],"cancer_type":"Oral"""")
            )
        )

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(listOf("Cancer"), ncdFieldOf("diagnosis").value)
        assertTrue(ncdFieldOf("cancer_type").visible)
        assertEquals("Oral", ncdFieldOf("cancer_type").value)
    }

    @Test
    fun `FLW-1281 viewing a record outside the referral loads it by id with its own values`() = runTest {
        viewModel = buildViewModel("Suspected NCD case", isViewMode = true, followUpRecordId = 9)
        stubNcd(
            ncdSchema(
                ncdField("visit_label"),
                ncdField("diagnosis"),
                ncdField("treatment_start_date"),
                ncdField("follow_up_date"),
                FormFieldDto(fieldId = "ncd_card", label = "card", type = "image"),
                ncdField("remarks")
            )
        )
        coEvery { repository.getFormResponseById(9) } returns ncdRecord(
            9, 1, 0,
            fields = """"diagnosis":["Hypertension (BP)"],"ncd_card":"card.jpg","remarks":"ok"""",
            followUpDate = "2024-02-05"
        )

        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(1, viewModel.visitNo)
        assertEquals(listOf("Hypertension (BP)"), ncdFieldOf("diagnosis").value)
        assertEquals("10-01-2024", ncdFieldOf("treatment_start_date").value)
        assertEquals("05-02-2024", ncdFieldOf("follow_up_date").value)
        assertEquals("NCD Card", ncdFieldOf("ncd_card").label)
        assertEquals("card.jpg", ncdFieldOf("ncd_card").value)
        assertFalse(ncdFieldOf("ncd_card").isEditable)
        assertEquals("ok", ncdFieldOf("remarks").value)
        assertFalse(ncdFieldOf("remarks").isEditable)
    }

    @Test
    fun `FLW-1281 localized labels and options are applied to the NCD fields`() = runTest {
        stubNcd(
            ncdSchema(
                ncdField("visit_label"),
                ncdField("diagnosis"),
                FormFieldDto(fieldId = "ncd_card", label = "card", type = "image"),
                ncdField("remarks")
            )
        )
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.ncdText = NCDReferalFormViewModel.NcdText(
            statusLabel = "Status",
            statusOptionLabels = mapOf("Normal" to "सामान्य"),
            cancerTypeLabel = "Cancer type",
            cancerTypeOptionLabels = mapOf("Oral" to "मुख"),
            ncdCardLabel = "NCD card"
        )
        viewModel.updateFieldValue("diagnosis", listOf("Cancer"))

        val fields = viewModel.getVisibleFields()

        val status = fields.first { it.fieldId == "diagnosis" }
        assertEquals("Status", status.label)
        assertEquals("सामान्य", status.options!!.first { it.value == "Normal" }.label)
        assertEquals("Diabetes (DM)", status.options!!.first { it.value == "Diabetes (DM)" }.label)
        val cancer = fields.first { it.fieldId == "cancer_type" }
        assertEquals("Cancer type", cancer.label)
        assertEquals("मुख", cancer.options!!.first { it.value == "Oral" }.label)
        assertEquals("NCD card", fields.first { it.fieldId == "ncd_card" }.label)
        assertEquals("remarks", fields.first { it.fieldId == "remarks" }.label)
        assertNull(fields.first { it.fieldId == "visit_label" }.options)
    }

    @Test
    fun `enableFormEditing on the NCD form keeps the visit label locked`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        viewModel.enableFormEditing()
        assertFalse(ncdFieldOf("visit_label").isEditable)
        assertTrue(ncdFieldOf("follow_up_date").isEditable)
        assertTrue(ncdFieldOf("diagnosis").isEditable)

        viewModel.isFollowUpMode = true
        viewModel.enableFormEditing()
        assertFalse(ncdFieldOf("diagnosis").isEditable)
        assertFalse(ncdFieldOf("treatment_start_date").isEditable)
    }

    // =====================================================
    // getFollowUpDateErrorFromUI() on the NCD form
    // =====================================================

    @Test
    fun `getFollowUpDateErrorFromUI reports a missing follow up date`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertEquals(R.string.follow_up_date_required_or_invalid, viewModel.getFollowUpDateErrorFromUI()!!.resId)
    }

    @Test
    fun `getFollowUpDateErrorFromUI reports a missing main visit`() = runTest {
        stubNcd(ncdSchemaWithStatus())
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "05-03-2024")

        assertEquals(R.string.main_visit_not_found, viewModel.getFollowUpDateErrorFromUI()!!.resId)
    }

    @Test
    fun `getFollowUpDateErrorFromUI reports an invalid treatment date in db`() = runTest {
        stubNcd(ncdSchemaWithStatus(), history = listOf(ncdVisit(1, 0, treatmentStartDate = "10/01/2024")))
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "05-03-2024")

        assertEquals(R.string.invalid_treatment_date_in_db, viewModel.getFollowUpDateErrorFromUI()!!.resId)
    }

    @Test
    fun `getFollowUpDateErrorFromUI reports a date before the treatment start`() = runTest {
        stubNcd(ncdSchemaWithStatus(), history = listOf(ncdVisit(1, 0)))
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "05-01-2024")

        assertEquals(R.string.follow_up_must_be_after_treatment, viewModel.getFollowUpDateErrorFromUI()!!.resId)
    }

    @Test
    fun `getFollowUpDateErrorFromUI accepts a past date after the treatment start`() = runTest {
        stubNcd(ncdSchemaWithStatus(), history = listOf(ncdVisit(1, 0)))
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", "05-02-2024")

        assertNull(viewModel.getFollowUpDateErrorFromUI())
    }

    // =====================================================
    // TB referral follow-up save
    // =====================================================

    private fun tbSchema() = ncdSchema(ncdField("follow_up_date"), ncdField("follow_up_status"))

    private suspend fun loadTbForm(followUpDate: String?, status: String) {
        mockkObject(WorkerUtils)
        every { WorkerUtils.triggerAmritPushWorker(any(), any()) } just Runs
        viewModel = buildViewModel("TB Screening Form")
        stubNcd(tbSchema())
        viewModel.loadFormSchema(1L)
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.updateFieldValue("follow_up_date", followUpDate)
        viewModel.updateFieldValue("follow_up_status", status)
    }

    @Test
    fun `TB follow-up save stores the dated entry and marks the beneficiary confirmed`() = runTest {
        val ben = mockk<BenRegCache>(relaxed = true)
        every { ben.beneficiaryId } returns 1L
        every { ben.processed } returns "S"
        coEvery { benRepo.getBenFromId(1L) } returns ben
        coEvery { tbRepo.getTBSuspected(1L) } returns null
        loadTbForm("05-03-2024", "Confirmed - on DOTS")

        viewModel.saveFormResponses(1L, 2L)

        val entity = slot<TBReferralFollowUpEntity>()
        coVerify { tbReferralFollowUpRepository.save(capture(entity)) }
        assertEquals("2024-03-05 00:00:00", entity.captured.followUpDate)
        assertEquals("", entity.captured.referredOnDate)
        assertEquals("Confirmed - on DOTS", entity.captured.followUpStatus)
        val suspected = slot<TBSuspectedCache>()
        coVerify { tbRepo.saveTBSuspected(capture(suspected)) }
        assertTrue(suspected.captured.isConfirmed)
        assertEquals(true, suspected.captured.isTBConfirmed)
        verify { ben.suspectedTb = "Yes" }
        verify { ben.confirmedTb = "Yes" }
        verify { ben.processed = "U" }
        coVerify { benRepo.updateRecord(ben) }
        verify { WorkerUtils.triggerAmritPushWorker(context, any()) }
    }

    @Test
    fun `TB follow-up save with a TPT status keeps the beneficiary not confirmed`() = runTest {
        val ben = mockk<BenRegCache>(relaxed = true)
        every { ben.processed } returns "N"
        coEvery { benRepo.getBenFromId(1L) } returns ben
        coEvery { tbRepo.getTBSuspected(1L) } returns null
        loadTbForm("2024-03-05", "TPT recommended")

        viewModel.saveFormResponses(1L, 2L)

        coVerify(exactly = 0) { tbRepo.saveTBSuspected(any()) }
        verify { ben.confirmedTb = "No" }
        verify(exactly = 0) { ben.processed = any() }
        coVerify { benRepo.updateRecord(ben) }
    }

    @Test
    fun `TB follow-up save with another status does not touch the beneficiary`() = runTest {
        loadTbForm("05-03-2024", "Under evaluation")

        viewModel.saveFormResponses(1L, 2L)

        coVerify { tbReferralFollowUpRepository.save(any()) }
        coVerify(exactly = 0) { benRepo.getBenFromId(any()) }
    }

    @Test
    fun `TB follow-up save without a follow up date saves nothing`() = runTest {
        loadTbForm(null, "Confirmed - on DOTS")

        viewModel.saveFormResponses(1L, 2L)

        coVerify(exactly = 0) { tbReferralFollowUpRepository.save(any()) }
    }

    // =====================================================
    // General Check-up conditional fields
    // =====================================================

    @Test
    fun `general check-up referred to is shown only for its expected status`() = runTest {
        viewModel = buildGcViewModel("General Check-up: Fever")
        stubNcd(
            ncdSchema(
                ncdField("followup_status"),
                ncdField("referred_to", conditional = ConditionalLogic("followup_status", "Referred")),
                ncdField("no_rule", conditional = ConditionalLogic(null, "x"))
            )
        )
        coEvery { gcReferralFollowUpRepository.getForReferral(any(), any(), any()) } returns null
        viewModel.loadFormSchema(1L)
        advanceUntilIdle()

        assertFalse(ncdFieldOf("referred_to").visible)
        assertTrue(ncdFieldOf("no_rule").visible)

        viewModel.updateFieldValue("followup_status", "referred")
        assertTrue(ncdFieldOf("referred_to").visible)
    }
}
