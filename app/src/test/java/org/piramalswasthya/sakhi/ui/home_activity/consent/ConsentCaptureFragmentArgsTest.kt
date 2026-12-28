package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConsentCaptureFragmentArgsTest {

    private lateinit var bundle: Bundle

    @Before
    fun setUp() {
        bundle = mockk(relaxed = true)
        every { bundle.setClassLoader(any()) } returns Unit
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putLong(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putInt(any(), any()) } returns Unit
        every { anyConstructed<Bundle>().putBoolean(any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkConstructor(Bundle::class)
    }

    private fun args() = ConsentCaptureFragmentArgs(
        guardianOnly = true,
        guardianBenId = 10L,
        guardianHhId = 20L,
        relToHeadId = 8,
        beneficiaryId = 30L,
    )

    @Test
    fun constructor_usesDefaults() {
        val a = ConsentCaptureFragmentArgs()
        assertFalse(a.guardianOnly)
        assertEquals(0L, a.guardianBenId)
        assertEquals(0L, a.guardianHhId)
        assertEquals(-1, a.relToHeadId)
        assertEquals(0L, a.beneficiaryId)
    }

    @Test
    fun dataClassSynthetics_behaveAsValueType() {
        val a = args()
        assertEquals(a, a.copy())
        assertEquals(a.hashCode(), a.copy().hashCode())
        assertFalse(a.equals(null))
        assertFalse(a.equals(Any()))
        assertTrue(a.toString().contains("ConsentCaptureFragmentArgs"))
        assertEquals(true, a.component1())
        assertEquals(10L, a.component2())
        assertEquals(20L, a.component3())
        assertEquals(8, a.component4())
        assertEquals(30L, a.component5())
        assertNotEquals(a, a.copy(guardianOnly = false))
        assertNotEquals(a, a.copy(guardianBenId = 1L))
        assertNotEquals(a, a.copy(guardianHhId = 1L))
        assertNotEquals(a, a.copy(relToHeadId = 1))
        assertNotEquals(a, a.copy(beneficiaryId = 1L))
    }

    @Test
    fun toBundle_putsEveryArgument() {
        assertNotNull(args().toBundle())
        verify { anyConstructed<Bundle>().putBoolean("guardianOnly", true) }
        verify { anyConstructed<Bundle>().putLong("guardianBenId", 10L) }
        verify { anyConstructed<Bundle>().putLong("guardianHhId", 20L) }
        verify { anyConstructed<Bundle>().putInt("relToHeadId", 8) }
        verify { anyConstructed<Bundle>().putLong("beneficiaryId", 30L) }
    }

    @Test
    fun fromBundle_readsEveryArgument() {
        every { bundle.containsKey(any()) } returns true
        every { bundle.getBoolean("guardianOnly") } returns true
        every { bundle.getLong("guardianBenId") } returns 10L
        every { bundle.getLong("guardianHhId") } returns 20L
        every { bundle.getInt("relToHeadId") } returns 8
        every { bundle.getLong("beneficiaryId") } returns 30L

        assertEquals(args(), ConsentCaptureFragmentArgs.fromBundle(bundle))
    }

    @Test
    fun fromBundle_appliesDefaults_whenArgumentsMissing() {
        every { bundle.containsKey(any()) } returns false

        assertEquals(ConsentCaptureFragmentArgs(), ConsentCaptureFragmentArgs.fromBundle(bundle))
    }

    @Test
    fun toSavedStateHandle_thenFromSavedStateHandle_roundTrips() {
        val handle = args().toSavedStateHandle()
        assertEquals(true, handle.get<Boolean>("guardianOnly"))
        assertEquals(10L, handle.get<Long>("guardianBenId"))
        assertEquals(20L, handle.get<Long>("guardianHhId"))
        assertEquals(8, handle.get<Int>("relToHeadId"))
        assertEquals(30L, handle.get<Long>("beneficiaryId"))
        assertEquals(args(), ConsentCaptureFragmentArgs.fromSavedStateHandle(handle))
    }

    @Test
    fun fromSavedStateHandle_appliesDefaults_whenArgumentsMissing() {
        assertEquals(ConsentCaptureFragmentArgs(), ConsentCaptureFragmentArgs.fromSavedStateHandle(SavedStateHandle()))
    }

    @Test
    fun fromSavedStateHandle_throws_whenAnyArgumentIsNull() {
        val full = mapOf<String, Any?>(
            "guardianOnly" to true,
            "guardianBenId" to 10L,
            "guardianHhId" to 20L,
            "relToHeadId" to 8,
            "beneficiaryId" to 30L,
        )
        full.keys.forEach { key ->
            val handle = SavedStateHandle(full + (key to null))
            assertThrows(IllegalArgumentException::class.java) {
                ConsentCaptureFragmentArgs.fromSavedStateHandle(handle)
            }
        }
    }
}
