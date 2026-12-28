package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.tpt.start

import androidx.lifecycle.SavedStateHandle
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseRepositoryTest
import org.piramalswasthya.sakhi.configuration.dynamicDataSet.FormField
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.dynamicEntity.ConditionalLogic
import org.piramalswasthya.sakhi.model.dynamicEntity.FieldValidationDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormFieldDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSchemaDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSectionDto
import org.piramalswasthya.sakhi.model.dynamicEntity.TPTFollowUpEntity
import org.piramalswasthya.sakhi.repositories.BenRepo
import org.piramalswasthya.sakhi.repositories.dynamicRepo.TPTStartRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class TPTStartViewModelCoverageTest : BaseRepositoryTest() {

    private val benIdValue = 1001L
    private val hhIdValue = 2002L
    private val repository = mockk<TPTStartRepository>(relaxed = true)
    private val benRepo = mockk<BenRepo>(relaxed = true)

    @Test
    fun loadForm_newPatient_configuresValidationsAndHidesDependentFields() = runTest {
        val viewModel = buildViewModel(emptyList(), fullSchema())

        viewModel.loadForm()
        advanceUntilIdle()

        assertNotNull(viewModel.schema.value)
        assertFalse(viewModel.loading.value)
        assertNull(viewModel.error.value)
        assertEquals(1, viewModel.currentFollowUpNo)
        assertEquals(1, viewModel.currentVisitNo)
        assertFalse(viewModel.isTreatmentCompleted)
        assertFalse(viewModel.isFollowUpLimitReached())
        assertTrue(viewModel.history.value.isEmpty())
        assertEquals("Month-1", schemaValue(viewModel, "monthly_follow_up"))

        val fields = viewModel.getVisibleFields()
        val ids = fields.map { it.fieldId }
        assertFalse(ids.contains("date_of_death"))
        assertFalse(ids.contains("reason_for_death"))
        assertFalse(ids.contains("place_of_death"))
        assertFalse(ids.contains("side_effects"))
        assertFalse(ids.contains("notes"))

        val start = fields.first { it.fieldId == "treatment_start_date" }
        assertEquals("10-01-2025", start.validation?.minDate)
        assertEquals(today(), start.validation?.maxDate)
        assertEquals(10, start.validation?.maxLength)

        val followUp = fields.first { it.fieldId == "follow_up_date" }
        assertEquals("01-01-2020", followUp.validation?.minDate)
        assertEquals(today(), followUp.validation?.maxDate)
        assertEquals("Only one TPT follow-up is allowed per month", followUp.validation?.errorMessage)

        val actual = fields.first { it.fieldId == "actual_completion_date" }
        assertNull(actual.validation?.minDate)
        assertEquals(today(), actual.validation?.maxDate)

        assertNull(fields.first { it.fieldId == "regimen_type" }.validation)
        assertEquals("Enter a valid treatment start date", viewModel.validateTreatmentStartDate())
        assertEquals("Enter a valid follow-up date", viewModel.validateFollowUpDates())
        assertTrue(viewModel.followUpSchedule().isEmpty())
    }

    @Test
    fun updateFieldValue_calculatesCompletionDateAndRefreshesConditions() = runTest {
        val viewModel = buildViewModel(emptyList(), fullSchema())
        viewModel.loadForm()
        advanceUntilIdle()

        viewModel.updateFieldValue("regimen_type", "3HP")
        viewModel.updateFieldValue("treatment_start_date", "15-02-2025")

        assertEquals("15-05-2025", schemaValue(viewModel, "expected_treatment_completion_date"))
        val notes = viewModel.getVisibleFields().first { it.fieldId == "notes" }
        assertNull(notes.conditional)

        viewModel.updateFieldValue("treatment_completed", "No")
        val sideEffects = viewModel.getVisibleFields().first { it.fieldId == "side_effects" }
        assertEquals("treatment_completed", sideEffects.conditional?.dependsOn)
        assertEquals("No", sideEffects.conditional?.expectedValue)

        val fields = viewModel.getVisibleFields()
        assertEquals("15-02-2025", fields.first { it.fieldId == "follow_up_date" }.validation?.minDate)
        assertEquals("16-02-2025", fields.first { it.fieldId == "actual_completion_date" }.validation?.minDate)
        assertFalse(fields.first { it.fieldId == "expected_treatment_completion_date" }.isEditable)
    }

    @Test
    fun validateTreatmentStartDate_coversReferralFutureAndValidDates() = runTest {
        val viewModel = buildViewModel(emptyList(), fullSchema())
        viewModel.loadForm()
        advanceUntilIdle()

        viewModel.updateFieldValue("treatment_start_date", "15-02-2025")
        assertNull(viewModel.validateTreatmentStartDate())

        viewModel.updateFieldValue("treatment_start_date", "05-01-2025")
        assertEquals(
            "Treatment start date must be on or after the referral follow-up date",
            viewModel.validateTreatmentStartDate()
        )

        viewModel.updateFieldValue("treatment_start_date", "01-01-2099")
        assertEquals("Treatment start date cannot be after today", viewModel.validateTreatmentStartDate())

        viewModel.updateFieldValue("treatment_start_date", "2025-02-15")
        assertNull(viewModel.validateTreatmentStartDate())
    }

    @Test
    fun validateFollowUpDates_withoutHistory_coversAllOutcomes() = runTest {
        val viewModel = buildViewModel(emptyList(), fullSchema())
        viewModel.loadForm()
        advanceUntilIdle()
        viewModel.updateFieldValue("treatment_start_date", "15-02-2025")

        viewModel.updateFieldValue("follow_up_date", "10-02-2025")
        assertEquals("Follow-up date must be after the previous visit", viewModel.validateFollowUpDates())

        viewModel.updateFieldValue("follow_up_date", "01-01-2099")
        assertEquals("Follow-up date cannot be after today", viewModel.validateFollowUpDates())

        viewModel.updateFieldValue("follow_up_date", "20-03-2025")
        viewModel.updateFieldValue("actual_completion_date", "10-03-2025")
        assertEquals(
            "Actual treatment completion date must be after the follow-up date and cannot be a future date",
            viewModel.validateFollowUpDates()
        )

        viewModel.updateFieldValue("actual_completion_date", "01-01-2099")
        assertEquals(
            "Actual treatment completion date must be after the follow-up date and cannot be a future date",
            viewModel.validateFollowUpDates()
        )

        viewModel.updateFieldValue("actual_completion_date", "25-03-2025")
        assertNull(viewModel.validateFollowUpDates())

        viewModel.updateFieldValue("actual_completion_date", null)
        assertNull(viewModel.validateFollowUpDates())
    }

    @Test
    fun updateFieldValue_mapsEveryRegimenToItsDuration() = runTest {
        val viewModel = buildViewModel(emptyList(), fullSchema())
        viewModel.loadForm()
        advanceUntilIdle()
        viewModel.updateFieldValue("treatment_start_date", "31-01-2025")

        val expected = linkedMapOf(
            "6H" to "31-07-2025",
            "3RH" to "30-04-2025",
            "3HP" to "30-04-2025",
            "6LFX" to "31-07-2025",
            "4R" to "31-05-2025",
            "1HP" to "28-02-2025",
            "1" to "31-07-2025",
            "2" to "30-04-2025",
            "3" to "30-04-2025",
            "4" to "31-07-2025",
            "5" to "31-05-2025",
            "6" to "28-02-2025",
            "XYZ" to null
        )
        expected.forEach { (regimen, completion) ->
            viewModel.updateFieldValue("regimen_type", regimen)
            assertEquals(regimen, completion, schemaValue(viewModel, "expected_treatment_completion_date"))
        }

        viewModel.updateFieldValue("regimen_type", "3HP")
        viewModel.updateFieldValue("treatment_start_date", "bad-date")
        assertNull(schemaValue(viewModel, "expected_treatment_completion_date"))

        viewModel.updateFieldValue("regimen_type", null)
        viewModel.updateFieldValue("treatment_start_date", "31-01-2025")
        assertNull(schemaValue(viewModel, "expected_treatment_completion_date"))
    }

    @Test
    fun updateFieldValue_beforeSchemaLoaded_doesNothing() = runTest {
        val viewModel = buildViewModel(emptyList(), fullSchema())

        viewModel.updateFieldValue("regimen_type", "3HP")

        assertNull(viewModel.schema.value)
        assertTrue(viewModel.getVisibleFields().isEmpty())
    }

    @Test
    fun loadForm_withExistingHistory_restoresMainVisitAndPreviousFollowUp() = runTest {
        val history = listOf(
            visit(
                visitNo = 1,
                type = "3HP",
                start = "15-02-2025",
                json = """{"fields":{"regimen_type":"3HP","treatment_start_date":"15-02-2025"}}"""
            ),
            visit(
                visitNo = 1,
                followUpDate = "20-03-2025",
                json = """{"monthly_follow_up":"Month-1"}"""
            ),
            visit(visitNo = 2, json = "not json"),
            visit(
                visitNo = 1,
                followUpDate = "",
                json = """{"monthly_follow_up":"Month-1"}"""
            )
        )
        val viewModel = buildViewModel(history, fullSchema(), "null")

        viewModel.loadForm()
        advanceUntilIdle()

        assertEquals(2, viewModel.currentFollowUpNo)
        assertEquals(2, viewModel.currentVisitNo)
        assertFalse(viewModel.isTreatmentCompleted)
        assertEquals("15-05-2025", schemaValue(viewModel, "expected_treatment_completion_date"))
        assertEquals("Month-2", schemaValue(viewModel, "monthly_follow_up"))

        val fields = viewModel.getVisibleFields()
        val regimen = fields.first { it.fieldId == "regimen_type" }
        assertEquals("3HP", regimen.value)
        assertFalse(regimen.isEditable)
        val start = fields.first { it.fieldId == "treatment_start_date" }
        assertEquals("15-02-2025", start.value)
        assertFalse(start.isEditable)
        assertEquals("01-01-2020", start.validation?.minDate)
        assertEquals("21-03-2025", fields.first { it.fieldId == "follow_up_date" }.validation?.minDate)
        assertEquals("21-03-2025", fields.first { it.fieldId == "actual_completion_date" }.validation?.minDate)

        assertEquals(listOf("Follow-up 1 | 20-03-2025 (Completed)"), viewModel.followUpSchedule())
        assertNull(viewModel.validateTreatmentStartDate())
        assertFalse(viewModel.isFollowUpLimitReached())
    }

    @Test
    fun validateFollowUpDates_withPreviousFollowUp_enforcesOrderingAndMonthlyLimit() = runTest {
        val history = listOf(
            visit(visitNo = 1, type = "3HP", start = "15-02-2025", json = """{"regimen_type":"3HP"}"""),
            visit(visitNo = 1, followUpNo = 1, followUpDate = "20-03-2025", json = "{}")
        )
        val viewModel = buildViewModel(history, fullSchema(), "null")
        viewModel.loadForm()
        advanceUntilIdle()

        viewModel.updateFieldValue("follow_up_date", "25-03-2025")
        assertEquals("Only one TPT follow-up is allowed per month", viewModel.validateFollowUpDates())

        viewModel.updateFieldValue("follow_up_date", "20-03-2025")
        assertEquals("Follow-up date must be after the previous visit", viewModel.validateFollowUpDates())

        viewModel.updateFieldValue("follow_up_date", "10-04-2025")
        assertNull(viewModel.validateFollowUpDates())
    }

    @Test
    fun validateTreatmentStartDate_withNullReferral_skipsMinimumCheck() = runTest {
        val viewModel = buildViewModel(emptyList(), fullSchema(), "null")
        viewModel.loadForm()
        advanceUntilIdle()

        val start = viewModel.getVisibleFields().first { it.fieldId == "treatment_start_date" }
        assertEquals("01-01-2020", start.validation?.minDate)

        viewModel.updateFieldValue("treatment_start_date", "01-01-2001")
        assertNull(viewModel.validateTreatmentStartDate())
    }

    @Test
    fun saveFormResponses_withoutDeath_savesEntityAndSkipsBeneficiary() = runTest {
        val saved = slot<TPTFollowUpEntity>()
        coEvery { repository.saveLocally(capture(saved)) } returns Unit
        val viewModel = buildViewModel(emptyList(), fullSchema())
        viewModel.loadForm()
        advanceUntilIdle()

        viewModel.saveFormResponses(
            listOf(
                field("regimen_type", "6H"),
                field("treatment_start_date", "15-02-2025"),
                field("follow_up_date", "20-03-2025"),
                field("treatment_completed", "No"),
                field("tpt_outcome", "1")
            )
        )

        assertEquals(benIdValue, saved.captured.benId)
        assertEquals(hhIdValue, saved.captured.houseHoldId)
        assertEquals(1, saved.captured.visitNo)
        assertEquals(1, saved.captured.followUpNo)
        assertEquals("6H", saved.captured.treatmentType)
        assertEquals("15-02-2025", saved.captured.treatmentStartDate)
        assertEquals("20-03-2025", saved.captured.followUpDate)
        assertEquals(3, saved.captured.version)
        assertEquals(viewModel.formId, saved.captured.formId)
        assertTrue(saved.captured.fieldsJson.contains("\"date_of_death\":\"\""))
        assertTrue(saved.captured.fieldsJson.contains("\"regimen_type\":\"6H\""))
        coVerify(exactly = 0) { benRepo.getBenFromId(any()) }
        assertNotNull(viewModel.schema.value)
    }

    @Test
    fun saveFormResponses_beforeSchemaLoaded_doesNothing() = runTest {
        val viewModel = buildViewModel(emptyList(), fullSchema())

        viewModel.saveFormResponses(listOf(field("regimen_type", "6H")))

        coVerify(exactly = 0) { repository.saveLocally(any()) }
    }

    @Test
    fun saveFormResponses_deathByOptionLabel_keepsNewRecordProcessedFlag() = runTest {
        val beneficiary = mockk<BenRegCache>(relaxed = true)
        every { beneficiary.processed } returns "N"
        coEvery { benRepo.getBenFromId(benIdValue) } returns beneficiary
        val viewModel = buildViewModel(emptyList(), fullSchema())
        viewModel.loadForm()
        advanceUntilIdle()

        viewModel.saveFormResponses(
            listOf(
                field("treatment_completed", "Yes"),
                field("tpt_outcome", "4"),
                field("date_of_death", "")
            )
        )

        verify { beneficiary.isDeath = true }
        verify { beneficiary.isDeathValue = "Death" }
        verify { beneficiary.dateOfDeath = null }
        verify { beneficiary.reasonOfDeath = "Tuberculosis" }
        verify { beneficiary.placeOfDeath = null }
        verify(exactly = 0) { beneficiary.processed = "U" }
        coVerify(exactly = 1) { benRepo.updateRecord(beneficiary) }
    }

    @Test
    fun saveFormResponses_deathWithUnknownBeneficiary_onlySavesLocally() = runTest {
        coEvery { benRepo.getBenFromId(benIdValue) } returns null
        val viewModel = buildViewModel(emptyList(), fullSchema())
        viewModel.loadForm()
        advanceUntilIdle()

        viewModel.saveFormResponses(
            listOf(field("treatment_completed", "Yes"), field("tpt_outcome", "Deceased"))
        )

        coVerify(exactly = 1) { repository.saveLocally(any()) }
        coVerify(exactly = 0) { benRepo.updateRecord(any()) }
    }

    @Test
    fun loadForm_whenSchemaMissing_reportsError() = runTest {
        val viewModel = buildViewModel(emptyList(), null)

        viewModel.loadForm()
        advanceUntilIdle()

        assertEquals("TPT form schema is unavailable", viewModel.error.value)
        assertFalse(viewModel.loading.value)
        assertNull(viewModel.schema.value)
    }

    @Test
    fun loadForm_whenExceptionHasNoMessage_reportsDefaultError() = runTest {
        coEvery { repository.getFollowUps(benIdValue) } throws RuntimeException()
        val viewModel = TPTStartViewModel(repository, benRepo, savedState("2025-01-10 00:00:00"))

        viewModel.loadForm()
        advanceUntilIdle()

        assertEquals("Unable to load TPT form", viewModel.error.value)
        assertFalse(viewModel.loading.value)
    }

    @Test
    fun loadForm_completedVisit_restoresDeathDetailsAndLocksForm() = runTest {
        val completed = visit(
            visitNo = 1,
            followUpNo = 3,
            type = "6H",
            start = "15-02-2025",
            followUpDate = "20-05-2025",
            json = """{"fields":{"treatment_completed":"Yes","tpt_outcome":"4","reason_for_death":"","date_of_death":"18-05-2025","place_of_death":"Home"}}"""
        )
        val viewModel = buildViewModel(listOf(completed), fullSchema())

        viewModel.loadForm()
        advanceUntilIdle()

        assertTrue(viewModel.isTreatmentCompleted)
        val fields = viewModel.getVisibleFields()
        assertEquals("Tuberculosis", fields.first { it.fieldId == "reason_for_death" }.value)
        assertEquals("18-05-2025", fields.first { it.fieldId == "date_of_death" }.value)
        assertEquals("Home", fields.first { it.fieldId == "place_of_death" }.value)
        assertTrue(fields.none { it.isEditable })

        val before = viewModel.schema.value
        viewModel.updateFieldValue("notes", "changed")
        assertSame(before, viewModel.schema.value)

        viewModel.saveFormResponses(fields)
        coVerify(exactly = 0) { repository.saveLocally(any()) }
    }

    @Test
    fun loadForm_completedKeyWithoutSchemaField_usesSavedKeyAndDefault() = runTest {
        val schema = FormSchemaDto(
            formId = "tb_tpt_follow_up",
            formName = "TPT",
            sections = listOf(
                FormSectionDto(
                    fields = listOf(FormFieldDto(fieldId = "notes", type = "text", default = "n/a"))
                )
            )
        )
        val viewModel = buildViewModel(
            listOf(visit(visitNo = 1, json = """{"treatmentCompleted":"true"}""")),
            schema
        )

        viewModel.loadForm()
        advanceUntilIdle()

        assertTrue(viewModel.isTreatmentCompleted)
        val notes = viewModel.getVisibleFields().first { it.fieldId == "notes" }
        assertEquals("n/a", notes.value)
        assertEquals("n/a", notes.defaultValue)
        assertFalse(notes.isEditable)
    }

    @Test
    fun isFollowUpLimitReached_whenSixMonthsRecordedByMonthlyField() = runTest {
        val history = (1..6).map { month ->
            visit(
                visitNo = 1,
                followUpDate = "0$month-0$month-2025",
                json = """{"monthly_follow_up":"Month-$month"}"""
            )
        }
        val viewModel = buildViewModel(history, fullSchema())
        viewModel.loadForm()
        advanceUntilIdle()

        assertEquals(7, viewModel.currentFollowUpNo)
        assertTrue(viewModel.isFollowUpLimitReached())
        assertEquals("Month-6", schemaValue(viewModel, "monthly_follow_up"))
        assertEquals(6, viewModel.followUpSchedule().size)
        assertEquals("Follow-up 6 | 06-06-2025 (Completed)", viewModel.followUpSchedule().last())
    }

    private fun buildViewModel(
        history: List<TPTFollowUpEntity>,
        schema: FormSchemaDto?,
        referral: String = "2025-01-10 00:00:00"
    ): TPTStartViewModel {
        coEvery { repository.getFollowUps(benIdValue) } returns history
        coEvery { repository.getFormSchema(any()) } returns schema
        return TPTStartViewModel(repository, benRepo, savedState(referral))
    }

    private fun savedState(referral: String) = SavedStateHandle(
        mapOf(
            "benId" to benIdValue,
            "hhId" to hhIdValue,
            "referralFollowUpDate" to referral
        )
    )

    private fun visit(
        visitNo: Int,
        followUpNo: Int = 0,
        type: String? = null,
        start: String? = null,
        followUpDate: String? = null,
        json: String
    ) = TPTFollowUpEntity(
        benId = benIdValue,
        houseHoldId = hhIdValue,
        visitNo = visitNo,
        followUpNo = followUpNo,
        treatmentType = type,
        treatmentStartDate = start,
        followUpDate = followUpDate,
        fieldsJson = json
    )

    private fun schemaValue(viewModel: TPTStartViewModel, fieldId: String): Any? =
        viewModel.schema.value!!.sections.flatMap { it.fields }.first { it.fieldId == fieldId }.value

    private fun today(): String = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(Date())

    private fun field(fieldId: String, value: String) = FormField(
        fieldId = fieldId,
        label = fieldId,
        type = "text",
        isRequired = false,
        value = value
    )

    private fun fullSchema() = FormSchemaDto(
        formId = "tb_tpt_follow_up",
        formName = "TPT Follow-up",
        version = 3,
        sections = listOf(
            FormSectionDto(
                fields = listOf(
                    FormFieldDto(fieldId = "regimen_type", label = "Regimen", type = "dropdown"),
                    FormFieldDto(
                        fieldId = "treatment_start_date",
                        type = "date",
                        validation = FieldValidationDto(minDate = "01-01-2020", maxLength = 10)
                    ),
                    FormFieldDto(fieldId = "expected_treatment_completion_date", type = "date"),
                    FormFieldDto(
                        fieldId = "follow_up_date",
                        type = "date",
                        validation = FieldValidationDto(minDate = "01-01-2020")
                    ),
                    FormFieldDto(fieldId = "monthly_follow_up", type = "dropdown"),
                    FormFieldDto(
                        fieldId = "actual_completion_date",
                        type = "date",
                        validation = FieldValidationDto()
                    ),
                    FormFieldDto(fieldId = "treatment_completed", type = "radio"),
                    FormFieldDto(
                        fieldId = "tpt_outcome",
                        type = "dropdown",
                        options = listOf(
                            mapOf("value" to "4", "label" to "Died"),
                            mapOf("value" to "1", "label" to "Completed")
                        )
                    ),
                    FormFieldDto(fieldId = "date_of_death", type = "date"),
                    FormFieldDto(fieldId = "reason_for_death", type = "text", defaultValue = "Tuberculosis"),
                    FormFieldDto(fieldId = "place_of_death", type = "dropdown"),
                    FormFieldDto(
                        fieldId = "side_effects",
                        type = "text",
                        conditional = ConditionalLogic(dependsOn = "treatment_completed", expectedValue = "No")
                    ),
                    FormFieldDto(
                        fieldId = "notes",
                        type = "text",
                        conditional = ConditionalLogic(dependsOn = "regimen_type")
                    )
                )
            )
        )
    )
}
