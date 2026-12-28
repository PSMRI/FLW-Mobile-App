package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.vulnerable_population.list

import android.content.Context
import android.content.res.Resources
import androidx.lifecycle.SavedStateHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.model.BenBasicDomain
import org.piramalswasthya.sakhi.model.BenWithTbScreeningDomain
import org.piramalswasthya.sakhi.model.CbacCache
import org.piramalswasthya.sakhi.model.TBScreeningCache
import org.piramalswasthya.sakhi.model.dynamicEntity.NCDReferalFormResponseJsonEntity
import org.piramalswasthya.sakhi.repositories.RecordsRepo
import org.piramalswasthya.sakhi.utils.HelperUtil

@OptIn(ExperimentalCoroutinesApi::class)
class VulnerablePopulationViewModelTest : BaseViewModelTest() {

    private val recordsRepo = mockk<RecordsRepo>()
    private val preferenceDao = mockk<PreferenceDao>()
    private val context = mockk<Context>(relaxed = true)
    private val resources = mockk<Resources>()
    private val labels = Array(39) { "L$it" }

    private lateinit var tbItem: BenWithTbScreeningDomain
    private lateinit var ncdDiabetesItem: BenWithTbScreeningDomain
    private lateinit var ncdHypertensionItem: BenWithTbScreeningDomain
    private lateinit var ncdHypertensiveItem: BenWithTbScreeningDomain
    private lateinit var cbacItem: BenWithTbScreeningDomain
    private lateinit var prisonItem: BenWithTbScreeningDomain
    private lateinit var pregnantItem: BenWithTbScreeningDomain
    private lateinit var lactatingItem: BenWithTbScreeningDomain
    private lateinit var elderlyItem: BenWithTbScreeningDomain

    @Before
    override fun setUp() {
        super.setUp()
        mockkObject(HelperUtil)
        every { HelperUtil.getLocalizedResources(any(), any()) } returns resources
        every { preferenceDao.getCurrentLanguage() } returns Languages.ENGLISH
        every { resources.getString(any()) } answers { "s" + firstArg<Int>() }
        every { resources.getString(R.string.all) } returns "All"
        every { resources.getStringArray(R.array.key_population_risk_factor_options) } answers { labels.copyOf() }

        val tb = mockk<TBScreeningCache>()
        every { tb.keyPopulationRiskFactors } returns listOf(" diabetes ")
        val cbac = mockk<CbacCache>()
        every { cbac.vulnerabilityRiskFactorCodes() } returns setOf("TOBACCO_SMOKER")

        tbItem = item(ben(1L, "Ramesh Kumar"), tb = tb)
        ncdDiabetesItem = item(ben(2L, "Two"), visits = listOf(visit("Type 2 Diabetes"), visit(null)))
        ncdHypertensionItem = item(ben(3L, "Three"), visits = listOf(visit("Hypertension")))
        ncdHypertensiveItem = item(ben(4L, "Four"), visits = listOf(visit("hypertensive crisis")))
        cbacItem = item(ben(5L, "Five"), cbac = cbac)
        prisonItem = item(ben(6L, "Six"), prison = true)
        pregnantItem = item(ben(7L, "Seven", repro = 2))
        lactatingItem = item(ben(8L, "Eight", repro = 3))
        elderlyItem = item(ben(9L, "Nine", age = 61))

        every { recordsRepo.tbScreeningRiskfactorListforVulneravility } returns flowOf(
            listOf(
                tbItem,
                ncdDiabetesItem,
                ncdHypertensionItem,
                ncdHypertensiveItem,
                cbacItem,
                prisonItem,
                pregnantItem,
                lactatingItem,
                elderlyItem
            )
        )
    }

    private fun viewModel() = VulnerablePopulationViewModel(recordsRepo, SavedStateHandle(), preferenceDao, context)

    private fun ben(id: Long, name: String, repro: Int = 0, age: Int = 30): BenBasicDomain {
        val ben = mockk<BenBasicDomain>()
        every { ben.benId } returns id
        every { ben.age } returns "$age YEARS"
        every { ben.ageInt } returns age
        every { ben.reproductiveStatusId } returns repro
        every { ben.familyHeadName } returns "Head"
        every { ben.benFullName } returns name
        every { ben.spouseName } returns null
        every { ben.fatherName } returns null
        every { ben.mobileNo } returns "9999999999"
        every { ben.gender } returns "MALE"
        every { ben.rchId } returns null
        return ben
    }

    private fun visit(codes: String?): NCDReferalFormResponseJsonEntity {
        val visit = mockk<NCDReferalFormResponseJsonEntity>()
        every { visit.diagnosisCodes } returns codes
        return visit
    }

    private fun item(
        ben: BenBasicDomain,
        tb: TBScreeningCache? = null,
        visits: List<NCDReferalFormResponseJsonEntity> = emptyList(),
        cbac: CbacCache? = null,
        prison: Boolean = false
    ) = BenWithTbScreeningDomain(
        ben = ben,
        tb = tb,
        tbSuspected = null,
        ncdReferralVisits = visits,
        cbac = cbac,
        isPrisonResident = prison
    )

    @Test
    fun benList_withoutFilters_returnsEveryBeneficiary() = runTest {
        val viewModel = viewModel()

        assertEquals(9, viewModel.benList.first().size)
    }

    @Test
    fun filterRiskCode_matchesSavedNcdCbacAndDemographicRiskFactors() = runTest {
        val viewModel = viewModel()
        val expected = linkedMapOf(
            "DIABETES" to listOf(tbItem, ncdDiabetesItem),
            "HYPERTENSIVE" to listOf(ncdHypertensionItem, ncdHypertensiveItem),
            "TOBACCO_SMOKER" to listOf(cbacItem),
            "PRISON" to listOf(prisonItem),
            "PREGNANCY" to listOf(pregnantItem),
            "LACTATING_MOTHER" to listOf(lactatingItem),
            "ELDERLY" to listOf(elderlyItem),
            "CANCER" to emptyList()
        )

        expected.forEach { (code, items) ->
            viewModel.filterRiskCode(" $code ")
            advanceUntilIdle()
            assertEquals(code, items, viewModel.benList.first())
        }

        viewModel.filterRiskCode(null)
        advanceUntilIdle()
        assertEquals(9, viewModel.benList.first().size)
    }

    @Test
    fun filterText_searchesBeneficiaryName() = runTest {
        val viewModel = viewModel()

        viewModel.filterText("  RAMESH ")
        advanceUntilIdle()

        assertEquals(listOf(tbItem), viewModel.benList.first())
    }

    @Test
    fun masterRiskFactorOptions_mapsLabelsToRiskCodes() {
        val options = viewModel().masterRiskFactorOptions()

        assertEquals(39, options.size)
        assertEquals(VulnerablePopulationViewModel.CodedOption(1, "PREGNANCY", "L0"), options.first())
        assertEquals(VulnerablePopulationViewModel.CodedOption(39, "NOT_APPLICABLE", "L38"), options.last())
    }

    @Test
    fun masterRiskFactorOptions_withExtraLabel_fallsBackToUppercasedLabel() {
        every { resources.getStringArray(R.array.key_population_risk_factor_options) } returns
                (labels.toList() + "Extra label").toTypedArray()

        val options = viewModel().masterRiskFactorOptions()

        assertEquals(40, options.size)
        assertEquals("EXTRA_LABEL", options.last().code)
        assertEquals(40, options.last().id)
        assertEquals("Extra label", options.last().label)
    }

    @Test
    fun toEnglishCategory_andToFilterKey_mapLocalizedLabels() {
        val viewModel = viewModel()

        assertEquals("ALL", viewModel.toEnglishCategory("All"))
        assertEquals("Pregnancy", viewModel.toEnglishCategory("L0"))
        assertEquals("Not applicable", viewModel.toEnglishCategory("L38"))
        assertEquals("", viewModel.toEnglishCategory("missing"))

        assertEquals("", viewModel.toFilterKey("All"))
        assertEquals("", viewModel.toFilterKey("missing"))
        assertEquals("PREGNANCY", viewModel.toFilterKey("L0"))
        assertEquals("DIABETES", viewModel.toFilterKey("L9"))
        assertEquals("NOT_APPLICABLE", viewModel.toFilterKey("L38"))
    }

    @Test
    fun categoryData_buildsFortyLocalizedCategoriesEachCall() {
        val viewModel = viewModel()

        val first = viewModel.categoryData()
        val second = viewModel.categoryData()

        assertEquals(40, second.size)
        assertEquals("All", second.first())
        assertEquals("s" + R.string.not_applicable, second.last())
        assertEquals("s" + R.string.kp_risk_pregnancy, second[1])
        assertTrue(first === second)
    }

    @Test
    fun selectedFilterAndPosition_haveDefaults_andBottomSheetUpdateDoesNotFail() = runTest {
        val viewModel = viewModel()

        assertEquals("All", viewModel.selectedFilter.value)
        assertEquals(0, viewModel.selectedPosition)
        viewModel.selectedPosition = 4
        assertEquals(4, viewModel.selectedPosition)
        viewModel.updateBottomSheetData(42L)
        advanceUntilIdle()
        assertEquals(4, viewModel.selectedPosition)
    }
}
