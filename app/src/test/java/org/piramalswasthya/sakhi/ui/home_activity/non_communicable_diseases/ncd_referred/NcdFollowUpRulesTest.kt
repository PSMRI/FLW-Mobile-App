package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import android.content.Context
import android.content.res.Resources
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.utils.HelperUtil
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.model.BenBasicDomain
import org.piramalswasthya.sakhi.model.BenWithCbacReferDomain
import org.piramalswasthya.sakhi.model.ReferalCache
import org.piramalswasthya.sakhi.model.dynamicEntity.NCDReferalFormResponseJsonEntity
import org.piramalswasthya.sakhi.model.monthKey
import java.util.Calendar

/** FLW-1281: numbering, referral link and closing rules of the NCD follow-up. */
class NcdFollowUpRulesTest {

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 10): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    private fun referral(id: Int, reason: String, date: Long, type: String? = "NCD") = ReferalCache(
        id = id,
        benId = 1L,
        referralReason = reason,
        revisitDate = date,
        type = type,
        syncState = SyncState.SYNCED
    )

    private fun record(
        id: Int,
        visitNo: Int,
        followUpNo: Int,
        diagnosis: String? = "Diabetes (DM)",
        referral: ReferalCache? = null
    ): NCDReferalFormResponseJsonEntity {
        val link = referral?.let {
            ""","referral_reason":"${it.referralReason}","referral_month":${monthKey(it.revisitDate)}"""
        }.orEmpty()
        return NCDReferalFormResponseJsonEntity(
            id = id,
            benId = 1L,
            hhId = 2L,
            visitNo = visitNo,
            followUpNo = followUpNo,
            treatmentStartDate = "2026-01-10",
            followUpDate = null,
            diagnosisCodes = diagnosis,
            formId = "CDTF_001",
            version = 1,
            formDataJson = """{"fields":{"visit_label":"Visit-1"$link}}"""
        )
    }

    // ---------------- wire numbering (server incentives) ----------------

    @Test
    fun `wire numbers keep the visit plus six follow ups pattern`() {
        assertEquals(1 to 0, NcdFollowUpRules.wireNumbers(0))
        assertEquals(1 to 6, NcdFollowUpRules.wireNumbers(6))
        assertEquals(2 to 0, NcdFollowUpRules.wireNumbers(7))
        assertEquals(2 to 6, NcdFollowUpRules.wireNumbers(13))
    }

    @Test
    fun `next index is zero for a beneficiary without records`() {
        assertEquals(0, NcdFollowUpRules.nextIndex(emptyList()))
    }

    @Test
    fun `next index follows the highest wire number across all referrals`() {
        val records = listOf(record(1, 1, 0), record(2, 1, 6), record(3, 1, 2))
        assertEquals(7, NcdFollowUpRules.nextIndex(records))
    }

    // ---------------- status ----------------

    @Test
    fun `normal is found in a comma separated status`() {
        assertTrue(NcdFollowUpRules.isNormal(record(1, 1, 0, diagnosis = "Normal")))
        assertFalse(NcdFollowUpRules.isNormal(record(1, 1, 0, diagnosis = "Hypertension (BP), Diabetes (DM)")))
        assertFalse(NcdFollowUpRules.isNormal(record(1, 1, 0, diagnosis = null)))
    }

    // ---------------- referral link ----------------

    @Test
    fun `old records have no referral key`() {
        assertNull(NcdFollowUpRules.referralKeyOf(record(1, 1, 0)))
    }

    @Test
    fun `records saved for a referral carry its reason and month`() {
        val ref = referral(1, "Suspected NCD case", millis(2026, 3, 15))
        assertEquals("Suspected NCD case" to 202603, NcdFollowUpRules.referralKeyOf(record(1, 1, 0, referral = ref)))
        assertEquals("Suspected NCD case" to 202603, NcdFollowUpRules.referralKeyOf(ref))
    }

    @Test
    fun `visits are split per referral and old records go to the oldest referral`() {
        val ncd = referral(1, "Suspected NCD case", millis(2026, 1, 5))
        val copd = referral(2, "Suspected COPD case", millis(2026, 2, 5))
        val legacy = record(1, 1, 0)
        val ofNcd = record(2, 1, 1, referral = ncd)
        val ofCopd = record(3, 1, 2, referral = copd)
        val all = listOf(ofCopd, ofNcd, legacy)

        assertEquals(listOf(1, 2), NcdFollowUpRules.visitsOf(ncd, all, listOf(ncd, copd)).map { it.id })
        assertEquals(listOf(3), NcdFollowUpRules.visitsOf(copd, all, listOf(ncd, copd)).map { it.id })
    }

    @Test
    fun `a new referral of the same reason in another month starts empty`() {
        val first = referral(1, "Suspected NCD case", millis(2026, 1, 5))
        val second = referral(2, "Suspected NCD case", millis(2026, 6, 5))
        val all = listOf(record(1, 1, 0, diagnosis = "Normal", referral = first))

        assertTrue(NcdFollowUpRules.visitsOf(second, all, listOf(first, second)).isEmpty())
        assertTrue(NcdFollowUpRules.isClosed(NcdFollowUpRules.visitsOf(first, all, listOf(first, second))))
        assertFalse(NcdFollowUpRules.isClosed(NcdFollowUpRules.visitsOf(second, all, listOf(first, second))))
    }

    @Test
    fun `visits are ordered by wire number`() {
        val ref = referral(1, "Suspected NCD case", millis(2026, 1, 5))
        val all = listOf(record(3, 2, 0, referral = ref), record(1, 1, 0, referral = ref), record(2, 1, 6, referral = ref))
        assertEquals(listOf(1, 2, 3), NcdFollowUpRules.visitsOf(ref, all, listOf(ref)).map { it.id })
    }

    @Test
    fun `a referral is closed only by a normal visit`() {
        assertFalse(NcdFollowUpRules.isClosed(emptyList()))
        assertFalse(NcdFollowUpRules.isClosed(listOf(record(1, 1, 0))))
        assertTrue(NcdFollowUpRules.isClosed(listOf(record(1, 1, 0), record(2, 1, 1, diagnosis = "Normal"))))
    }

    @Test
    fun `typed referrals are recognised without resources`() {
        val context = io.mockk.mockk<android.content.Context>()
        assertTrue(NcdFollowUpRules.isNcdReferral(referral(1, "x", 0L, type = "NCD"), context))
        assertFalse(NcdFollowUpRules.isNcdReferral(referral(1, "x", 0L, type = "TB"), context))
    }

    // ---------------- NCD Priority List ----------------

    private fun row(id: Int, date: Long, closed: Boolean, isNcd: Boolean = true) = BenWithCbacReferDomain(
        BenBasicDomain(
            benId = 1L, hhId = 2L, reproductiveStatusId = 0, regDate = "01-01-2026", benName = "A",
            gender = "Male", dob = 0L, relToHeadId = 1, mobileNo = "9999999999", familyHeadName = "A",
            syncState = SyncState.SYNCED, isConsent = true, isSpouseAdded = false,
            isChildrenAdded = false, isMarried = false
        ),
        emptyList(),
        referral(id, "Suspected NCD case", date),
        emptyList(),
        emptyList(),
        isNcdReferral = isNcd,
        isNcdClosed = closed
    )

    @Test
    fun `priority list keeps a beneficiary with no referral since the latest CBAC`() {
        val cbac = millis(2026, 5, 10)
        assertFalse(NcdFollowUpRules.isClosedSinceCbac(emptyList(), cbac))
        assertFalse(NcdFollowUpRules.isClosedSinceCbac(listOf(row(1, millis(2026, 4, 1), closed = true)), cbac))
    }

    @Test
    fun `priority list drops a beneficiary when every referral since the CBAC is normal`() {
        val cbac = millis(2026, 5, 10, hour = 15)
        val sameDayEarlier = millis(2026, 5, 10, hour = 9)
        assertTrue(NcdFollowUpRules.isClosedSinceCbac(listOf(row(1, sameDayEarlier, closed = true)), cbac))
        assertFalse(
            NcdFollowUpRules.isClosedSinceCbac(
                listOf(row(1, sameDayEarlier, closed = true), row(2, millis(2026, 5, 12), closed = false)),
                cbac
            )
        )
    }

    @Test
    fun `priority list ignores non NCD referrals`() {
        val cbac = millis(2026, 5, 10)
        assertFalse(
            NcdFollowUpRules.isClosedSinceCbac(listOf(row(1, millis(2026, 5, 11), closed = true, isNcd = false)), cbac)
        )
    }

    // ---------------- FLW-1281 QA: COPD referral reason saved by CBAC ----------------

    @Test
    fun `isNcdReferral recognises a Hindi COPD referral saved with the CBAC tb_suspected_copd_case text`() {
        val hindi = mockk<Resources>()
        every { hindi.getString(any()) } returns ""
        every { hindi.getString(R.string.tb_suspected_copd_case) } returns "सीओपीडी का संदिग्ध मामला"
        every { hindi.getString(R.string.suspected_copd_case) } returns "सीओपीडी संदिग्ध मामला"
        mockkObject(HelperUtil)
        try {
            every { HelperUtil.getLocalizedResources(any(), any()) } returns hindi
            NcdFollowUpRules::class.java.getDeclaredField("cachedNcdReasons").apply { isAccessible = true }
                .set(NcdFollowUpRules, null)
            val downloaded = referral(1, "सीओपीडी का संदिग्ध मामला", millis(2026, 7, 27), type = null)
            assertTrue(NcdFollowUpRules.isNcdReferral(downloaded, mockk<Context>(relaxed = true)))
        } finally {
            NcdFollowUpRules::class.java.getDeclaredField("cachedNcdReasons").apply { isAccessible = true }
                .set(NcdFollowUpRules, null)
            unmockkObject(HelperUtil)
        }
    }

    @Test
    fun `FLW-1281 QA cancer types follow the beneficiary's gender`() {
        assertEquals(listOf("Oral", "Other"), NcdFollowUpRules.cancerTypesFor(org.piramalswasthya.sakhi.model.Gender.MALE))
        assertEquals(listOf("Oral", "Cervical", "Breast", "Other"), NcdFollowUpRules.cancerTypesFor(org.piramalswasthya.sakhi.model.Gender.FEMALE))
        assertEquals(listOf("Oral", "Cervical", "Breast", "Other"), NcdFollowUpRules.cancerTypesFor(org.piramalswasthya.sakhi.model.Gender.TRANSGENDER))
        assertEquals(listOf("Oral", "Cervical", "Breast", "Other"), NcdFollowUpRules.cancerTypesFor(null))
    }
}
