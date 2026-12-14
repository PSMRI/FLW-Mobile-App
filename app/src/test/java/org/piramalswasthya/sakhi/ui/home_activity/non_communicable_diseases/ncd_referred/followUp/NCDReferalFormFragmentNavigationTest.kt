package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.followUp

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NCDReferalFormFragmentNavigationTest {

    private lateinit var bundle: Bundle

    @Before
    fun setUp() {
        bundle = mockk(relaxed = true)
        every { bundle.setClassLoader(any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkConstructor(Bundle::class)
    }

    private fun args(isViewMode: Boolean = false) = NCDReferalFormFragmentArgs(
        benId = 10L,
        hhId = 20L,
        referReason = "TB Screening Form",
        referredDate = 30L,
        referralType = null,
        isViewMode = isViewMode
    )

    @Test
    fun constructor_exposesEveryArgument() {
        val a = args()
        assertEquals(10L, a.benId)
        assertEquals(20L, a.hhId)
        assertEquals("TB Screening Form", a.referReason)
        assertEquals(30L, a.referredDate)
        assertFalse(a.isViewMode)
    }

    @Test
    fun dataClassSynthetics_behaveAsValueType() {
        val a = args()
        assertEquals(a, a.copy())
        assertEquals(a.hashCode(), a.copy().hashCode())
        assertEquals(a, a)
        assertFalse(a.equals(null))
        assertFalse(a.equals(Any()))
        assertTrue(a.toString().contains("NCDReferalFormFragmentArgs"))
        assertEquals(10L, a.component1())
        assertEquals(20L, a.component2())
        assertEquals("TB Screening Form", a.component3())
        assertEquals(30L, a.component4())
    }

    @Test
    fun copy_replacesSingleArgument() {
        val a = args()
        val b = a.copy(benId = 99L)
        assertEquals(99L, b.benId)
        assertNotEquals(a, b)
    }

    @Test
    fun toSavedStateHandle_thenFromSavedStateHandle_roundTrips() {
        val handle = args().toSavedStateHandle()
        assertEquals(10L, handle.get<Long>("benId"))
        assertEquals(20L, handle.get<Long>("hhId"))
        assertEquals("TB Screening Form", handle.get<String>("referReason"))
        assertEquals(false, handle.get<Boolean>("isViewMode"))
        assertEquals(args(), NCDReferalFormFragmentArgs.fromSavedStateHandle(handle))
    }

    @Test
    fun fromSavedStateHandle_preservesViewFollowUpMode() {
        val handle = args(isViewMode = true).toSavedStateHandle()

        assertTrue(NCDReferalFormFragmentArgs.fromSavedStateHandle(handle).isViewMode)
    }

    @Test
    fun fromSavedStateHandle_throws_whenRequiredArgumentMissing() {
        assertThrows(IllegalArgumentException::class.java) {
            NCDReferalFormFragmentArgs.fromSavedStateHandle(SavedStateHandle())
        }
    }

    @Test
    fun fromSavedStateHandle_throws_whenRequiredArgumentIsNull() {
        val handle = SavedStateHandle(mapOf<String, Any?>("benId" to null, "hhId" to 20L, "referReason" to "x"))
        assertThrows(IllegalArgumentException::class.java) {
            NCDReferalFormFragmentArgs.fromSavedStateHandle(handle)
        }
    }

    @Test
    fun fromSavedStateHandle_throws_whenReferReasonIsNull() {
        val handle = SavedStateHandle(mapOf<String, Any?>("benId" to 10L, "hhId" to 20L, "referReason" to null))
        assertThrows(IllegalArgumentException::class.java) {
            NCDReferalFormFragmentArgs.fromSavedStateHandle(handle)
        }
    }

    @Test
    fun fromBundle_readsEveryArgument() {
        every { bundle.containsKey(any()) } returns true
        every { bundle.getLong("benId") } returns 10L
        every { bundle.getLong("hhId") } returns 20L
        every { bundle.getString("referReason") } returns "TB Screening Form"
        every { bundle.getLong("referredDate") } returns 30L
        every { bundle.getBoolean("isViewMode") } returns false
        // Optional, nullable (General Check-up referrals pass GENERAL_CHECKUP); the relaxed mock would return "".
        every { bundle.getString("referralType") } returns null
        // FLW-1281: optional, -1 = new visit; the relaxed mock would return 0.
        every { bundle.getInt("followUpRecordId") } returns -1
        assertEquals(args(), NCDReferalFormFragmentArgs.fromBundle(bundle))
    }

    @Test
    fun fromBundle_readsReferralType() {
        every { bundle.containsKey(any()) } returns true
        every { bundle.getLong(any()) } returns 10L
        every { bundle.getString("referReason") } returns "General Check-up: Fever"
        every { bundle.getString("referralType") } returns "GENERAL_CHECKUP"
        assertEquals("GENERAL_CHECKUP", NCDReferalFormFragmentArgs.fromBundle(bundle).referralType)
    }

    @Test
    fun fromBundle_readsViewFollowUpMode() {
        every { bundle.containsKey(any()) } returns true
        every { bundle.getLong(any()) } returns 10L
        every { bundle.getString("referReason") } returns "TB Screening Form"
        every { bundle.getBoolean("isViewMode") } returns true

        assertTrue(NCDReferalFormFragmentArgs.fromBundle(bundle).isViewMode)
    }

    @Test
    fun fromBundle_throws_whenRequiredArgumentMissing() {
        every { bundle.containsKey(any()) } returns false
        assertThrows(IllegalArgumentException::class.java) {
            NCDReferalFormFragmentArgs.fromBundle(bundle)
        }
    }

    @Test
    fun toBundle_putsEveryArgument() {
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putLong(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putInt(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putBoolean(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putString(any(), any()) } returns Unit
        assertNotNull(args().toBundle())
    }

    @Before
    fun setUpDirections() {
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putLong(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putInt(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putBoolean(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putString(any(), any()) } returns Unit
    }

    @After
    fun tearDownDirections() {
        unmockkConstructor(Bundle::class)
    }

    @Test
    fun actionGlobalPwAncFormFragment_buildsDirections() {
        val d = NCDReferalFormFragmentDirections.actionGlobalPwAncFormFragment(benId = 10L, hhId = "v2", visitNumber = 31, fromPmsma = true, lastItemClick = true)
        assertNotNull(d)
        assertTrue(d.actionId != 0)
        assertNotNull(d.arguments)
        assertTrue(d.toString().isNotEmpty())
        val same = NCDReferalFormFragmentDirections.actionGlobalPwAncFormFragment(benId = 10L, hhId = "v2", visitNumber = 31, fromPmsma = true, lastItemClick = true)
        assertEquals(d, same)
        assertEquals(d.hashCode(), same.hashCode())
        assertFalse(d.equals(null))
        assertFalse(d.equals(Any()))
    }
}
