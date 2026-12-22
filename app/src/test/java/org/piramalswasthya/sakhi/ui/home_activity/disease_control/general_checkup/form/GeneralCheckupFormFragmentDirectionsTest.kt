package org.piramalswasthya.sakhi.ui.home_activity.disease_control.general_checkup.form

import android.os.Bundle
import io.mockk.every
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.R

class GeneralCheckupFormFragmentDirectionsTest {

    @Before
    fun setUp() {
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putLong(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putInt(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putBoolean(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putString(any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkConstructor(Bundle::class)
    }

    @Test
    fun ncdReferalForm_defaults_buildsDirections() {
        val d = GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(
            benId = 1L, referral = "r", referralType = "t"
        )
        assertEquals(R.id.action_generalCheckupFormFragment_to_NCDReferalForm, d.actionId)
        assertNotNull(d.arguments)
        verify { anyConstructed<Bundle>().putLong("benId", 1L) }
        verify { anyConstructed<Bundle>().putString("referral", "r") }
        verify { anyConstructed<Bundle>().putString("referralType", "t") }
        verify { anyConstructed<Bundle>().putInt("cbacId", 0) }
        verify { anyConstructed<Bundle>().putLong("referralDate", 0L) }
        verify { anyConstructed<Bundle>().putString("priority", "") }
        assertTrue(d.toString().contains("benId"))
    }

    @Test
    fun ncdReferalForm_equalsAndHashCode_coverAllFields() {
        val base = GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(
            1L, "r", "t", 2, 3L, "p"
        )
        val same = GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(
            1L, "r", "t", 2, 3L, "p"
        )
        assertEquals(base, same)
        assertEquals(base.hashCode(), same.hashCode())
        assertTrue(base == base)
        assertFalse(base.equals(null))
        assertFalse(base.equals(Any()))
        assertNotEquals(base, GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(9L, "r", "t", 2, 3L, "p"))
        assertNotEquals(base, GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(1L, "x", "t", 2, 3L, "p"))
        assertNotEquals(base, GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(1L, "r", "x", 2, 3L, "p"))
        assertNotEquals(base, GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(1L, "r", "t", 9, 3L, "p"))
        assertNotEquals(base, GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(1L, "r", "t", 2, 9L, "p"))
        assertNotEquals(base, GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNCDReferalForm(1L, "r", "t", 2, 3L, "x"))
        assertNotNull(base.arguments)
        assertTrue(base.toString().isNotEmpty())
    }

    @Test
    fun allBenFragment_defaultAndCustomSource() {
        val d = GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToAllBenFragment()
        assertEquals(R.id.action_generalCheckupFormFragment_to_allBenFragment, d.actionId)
        assertNotNull(d.arguments)
        verify { anyConstructed<Bundle>().putInt("source", 0) }
        val custom = GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToAllBenFragment(5)
        assertNotNull(custom.arguments)
        assertNotEquals(d, custom)
        assertEquals(custom, GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToAllBenFragment(5))
        assertEquals(custom.hashCode(), GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToAllBenFragment(5).hashCode())
        assertTrue(d == d)
        assertFalse(d.equals(null))
        assertFalse(d.equals(Any()))
        assertTrue(custom.toString().contains("5"))
    }

    @Test
    fun actionOnlyDirections_haveExpectedIds() {
        assertEquals(
            R.id.action_generalCheckupFormFragment_to_communicableDiseasesGridFragment,
            GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToCommunicableDiseasesGridFragment().actionId
        )
        assertEquals(
            R.id.action_generalCheckupFormFragment_to_ncdFragment,
            GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToNcdFragment().actionId
        )
        assertEquals(
            R.id.action_generalCheckupFormFragment_to_motherCareFragment,
            GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToMotherCareFragment().actionId
        )
        assertEquals(
            R.id.action_generalCheckupFormFragment_to_childCareFragment,
            GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToChildCareFragment().actionId
        )
        assertEquals(
            R.id.action_generalCheckupFormFragment_to_eligibleCoupleFragment,
            GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToEligibleCoupleFragment().actionId
        )
        assertEquals(
            R.id.action_generalCheckupFormFragment_to_hwcReferredListFragment,
            GeneralCheckupFormFragmentDirections.actionGeneralCheckupFormFragmentToHwcReferredListFragment().actionId
        )
    }

    @Test
    fun globalPwAncFormFragment_buildsDirections() {
        val d = GeneralCheckupFormFragmentDirections.actionGlobalPwAncFormFragment(
            benId = 3L, hhId = "h", visitNumber = 2, fromPmsma = true, lastItemClick = true
        )
        assertNotNull(d)
        assertTrue(d.actionId != 0)
        assertNotNull(d.arguments)
        val defaults = GeneralCheckupFormFragmentDirections.actionGlobalPwAncFormFragment(3L, null, 1)
        assertNotNull(defaults.arguments)
        assertNotEquals(d, defaults)
    }
}
