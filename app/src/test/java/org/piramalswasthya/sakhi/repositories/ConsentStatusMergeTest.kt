package org.piramalswasthya.sakhi.repositories

import org.junit.Assert.assertEquals
import org.junit.Test

class ConsentStatusMergeTest {

    private val base = 1796710200000L // 2026-12-08T06:10:00Z

    @Test
    fun parseIsoUtc_readsWholeSeconds() {
        assertEquals(base, ConsentStatusMerge.parseIsoUtc("2026-12-08T06:10:00Z"))
    }

    @Test
    fun parseIsoUtc_keepsFractionsToTheMillisecond() {
        assertEquals(base + 123, ConsentStatusMerge.parseIsoUtc("2026-12-08T06:10:00.123Z"))
        assertEquals(base + 900, ConsentStatusMerge.parseIsoUtc("2026-12-08T06:10:00.9Z"))
        assertEquals(base + 496, ConsentStatusMerge.parseIsoUtc("2026-12-08T06:10:00.496804264Z"))
    }

    @Test
    fun parseIsoUtc_returnsZeroForMissingOrUnreadableTimes() {
        assertEquals(0L, ConsentStatusMerge.parseIsoUtc(null))
        assertEquals(0L, ConsentStatusMerge.parseIsoUtc("2026-12-08"))
        assertEquals(0L, ConsentStatusMerge.parseIsoUtc("not a timestamp at all"))
    }
}
