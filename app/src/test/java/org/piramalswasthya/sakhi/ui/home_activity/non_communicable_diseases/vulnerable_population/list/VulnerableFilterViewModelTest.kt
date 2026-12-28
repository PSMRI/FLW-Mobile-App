package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.vulnerable_population.list

import android.content.Context
import android.content.res.Resources
import androidx.lifecycle.SavedStateHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.base.BaseViewModelTest
import org.piramalswasthya.sakhi.database.room.dao.ImmunizationDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.utils.HelperUtil

@OptIn(ExperimentalCoroutinesApi::class)
class VulnerableFilterViewModelTest : BaseViewModelTest() {

    private val vaccineDao = mockk<ImmunizationDao>(relaxed = true)
    private val preferenceDao = mockk<PreferenceDao>()
    private val context = mockk<Context>(relaxed = true)
    private val resources = mockk<Resources>()

    @Before
    override fun setUp() {
        super.setUp()
        mockkObject(HelperUtil)
        every { HelperUtil.getLocalizedResources(any(), any()) } returns resources
        every { preferenceDao.getCurrentLanguage() } returns Languages.ENGLISH
        every { resources.getString(any()) } answers { "s" + firstArg<Int>() }
        every { resources.getString(R.string.all) } returns "All"
    }

    private fun viewModel() = VulnerableFilterViewModel(vaccineDao, preferenceDao, context, SavedStateHandle())

    @Test
    fun toEnglishCategory_mapsEachLocalizedCategory() {
        val viewModel = viewModel()
        val expected = linkedMapOf(
            R.string.imm_cat_birth_dose to "Birth Dose",
            R.string.imm_cat_6_weeks to "6 WEEKS",
            R.string.imm_cat_10_weeks to "10 WEEKS",
            R.string.imm_cat_14_weeks to "14 WEEKS",
            R.string.imm_cat_9_12_months to "9-12 MONTHS",
            R.string.imm_cat_16_24_months to "16-24 MONTHS",
            R.string.imm_cat_5_6_years to "5-6 YEARS",
            R.string.imm_cat_10_years to "10 YEARS",
            R.string.imm_cat_16_years to "16 YEARS"
        )

        expected.forEach { (id, english) ->
            assertEquals(english, viewModel.toEnglishCategory("s$id"))
        }
    }

    @Test
    fun toEnglishCategory_allOrUnknown_returnsEmpty() {
        val viewModel = viewModel()

        assertEquals("", viewModel.toEnglishCategory("All"))
        assertEquals("", viewModel.toEnglishCategory("unknown"))
    }

    @Test
    fun categoryData_returnsTenCategoriesAndReusesList() {
        val viewModel = viewModel()

        val first = viewModel.categoryData()
        val second = viewModel.categoryData()

        assertSame(first, second)
        assertEquals(10, second.size)
        assertEquals("All", second[0])
        assertEquals("s" + R.string.imm_cat_birth_dose, second[1])
        assertEquals("s" + R.string.imm_cat_16_years, second[9])
    }

    @Test
    fun defaults_andFilterAndBottomSheetUpdates() = runTest {
        val viewModel = viewModel()

        assertEquals("All", viewModel.selectedFilter.value)
        assertEquals(0, viewModel.selectedPosition)

        viewModel.filterText("  BCG ")
        viewModel.updateBottomSheetData(7L)
        viewModel.selectedPosition = 3
        advanceUntilIdle()

        assertEquals(3, viewModel.selectedPosition)
    }
}
