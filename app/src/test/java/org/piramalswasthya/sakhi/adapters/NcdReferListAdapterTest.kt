package org.piramalswasthya.sakhi.adapters

import android.os.Looper
import androidx.recyclerview.widget.DiffUtil
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.model.BenBasicDomain
import org.piramalswasthya.sakhi.model.BenWithCbacReferDomain
import org.piramalswasthya.sakhi.model.ReferalCache

class NcdReferListAdapterTest {

    private fun benBasic(benId: Long = 1L, hhId: Long = 1L) = BenBasicDomain(
        benId = benId,
        hhId = hhId,
        reproductiveStatusId = 0,
        regDate = "01-01-2020",
        benName = "Test",
        gender = "MALE",
        dob = 0L,
        relToHeadId = 1,
        mobileNo = "9999999999",
        familyHeadName = "Head",
        syncState = null,
        isConsent = true,
        isSpouseAdded = false,
        isChildrenAdded = false,
        isMarried = false
    )

    private fun referalCache(benId: Long = 1L) = ReferalCache(
        benId = benId,
        revisitDate = 0L,
        syncState = SyncState.UNSYNCED
    )

    private fun benWithCbacRefer(benId: Long = 1L, records: List<org.piramalswasthya.sakhi.model.CbacCache> = emptyList()) =
        BenWithCbacReferDomain(
            benBasic(benId = benId), records, referalCache(benId = benId), emptyList(), emptyList()
        )

    @Suppress("UNCHECKED_CAST")
    private fun diffCallback(): DiffUtil.ItemCallback<BenWithCbacReferDomain> {
        val clazz = Class.forName("org.piramalswasthya.sakhi.adapters.NcdReferListAdapter\$BenDiffUtilCallBack")
        val field = clazz.getDeclaredField("INSTANCE")
        field.isAccessible = true
        return field.get(null) as DiffUtil.ItemCallback<BenWithCbacReferDomain>
    }

    // FLW-1281: a beneficiary can have several referral cards, so rows are matched by referral id
    @Test
    fun areItemsTheSame_comparesByReferralId() {
        val callback = diffCallback()
        val old = benWithCbacRefer(benId = 1L).let { it.copy(referalCac = it.referalCac.copy(id = 10)) }
        val same = benWithCbacRefer(benId = 1L).let { it.copy(referalCac = it.referalCac.copy(id = 10)) }
        val otherReferralOfSameBen = benWithCbacRefer(benId = 1L).let { it.copy(referalCac = it.referalCac.copy(id = 11)) }
        assertTrue(callback.areItemsTheSame(old, same))
        assertFalse(callback.areItemsTheSame(old, otherReferralOfSameBen))
    }

    @Test
    fun clickListener_openNcdVisitsReceivesTheRow() {
        var opened: BenWithCbacReferDomain? = null
        val listener = NcdReferListAdapter.NcdReferallickListener(
            openNcdVisits = { opened = it },
            goToFollowUp = { _, _, _, _, _, _ -> }
        )
        val row = benWithCbacRefer(benId = 3L)

        listener.openNcdVisits(row)

        assertEquals(row, opened)
    }

    @Test
    fun areContentsTheSame_usesFullEquality() {
        val callback = diffCallback()
        val old = benWithCbacRefer(benId = 1L)
        val same = benWithCbacRefer(benId = 1L)
        val different = benWithCbacRefer(benId = 1L, records = listOf(
            org.piramalswasthya.sakhi.model.CbacCache(benId = 1L, ashaId = 1, fillDate = 1L, syncState = SyncState.SYNCED)
        ))
        assertTrue(callback.areContentsTheSame(old, same))
        assertFalse(callback.areContentsTheSame(old, different))
    }

    @Test
    fun clickListener_invokesLambdaWithBenIdHhIdAndReferReason() {
        var capturedBenId: Long? = null
        var capturedHhId: Long? = null
        var capturedReason: String? = null
        var capturedReferredDate: Long? = null
        var capturedIsViewMode: Boolean? = null
        val listener = NcdReferListAdapter.NcdReferallickListener { benId, hhId, referReason, referredDate, _, isViewMode ->
            capturedBenId = benId
            capturedHhId = hhId
            capturedReason = referReason
            capturedReferredDate = referredDate
            capturedIsViewMode = isViewMode
        }
        val referral = referalCache(benId = 7L).apply {
            referralReason = "TB Screening Form"
            revisitDate = 123L
        }
        listener.onClickedFollowUp(benBasic(benId = 7L, hhId = 11L), referral)
        assertEquals(7L, capturedBenId)
        assertEquals(11L, capturedHhId)
        assertEquals("TB Screening Form", capturedReason)
        assertEquals(123L, capturedReferredDate)
        assertEquals(false, capturedIsViewMode)
    }

    @Test
    fun clickListener_passesViewFollowUpMode() {
        var capturedIsViewMode: Boolean? = null
        val listener = NcdReferListAdapter.NcdReferallickListener { _, _, _, _, _, isViewMode ->
            capturedIsViewMode = isViewMode
        }

        listener.onClickedFollowUp(benBasic(), referalCache(), isViewMode = true)

        assertEquals(true, capturedIsViewMode)
    }

    @Test
    fun followUpButton_usesStartForFirstPresumptiveTbAndHwcVisit() {
        assertEquals(
            R.string.start_follow_up,
            ncdReferralFollowUpButtonText(
                isFirstVisit = true,
                isPresumptiveTbReferral = true,
                isGcReferral = false
            )
        )
        assertEquals(
            R.string.start_follow_up,
            ncdReferralFollowUpButtonText(
                isFirstVisit = true,
                isPresumptiveTbReferral = false,
                isGcReferral = true
            )
        )
    }

    @Test
    fun followUpButton_usesAddAndEditableActionForLaterPresumptiveTbAndHwcVisits() {
        assertEquals(
            R.string.add_follow_up,
            ncdReferralFollowUpButtonText(
                isFirstVisit = false,
                isPresumptiveTbReferral = true,
                isGcReferral = false
            )
        )
        assertEquals(
            R.string.add_follow_up,
            ncdReferralFollowUpButtonText(
                isFirstVisit = false,
                isPresumptiveTbReferral = false,
                isGcReferral = true
            )
        )
        assertFalse(ncdReferralFollowUpIsViewMode(true, isPresumptiveTbReferral = true, isGcReferral = false))
        assertFalse(ncdReferralFollowUpIsViewMode(true, isPresumptiveTbReferral = false, isGcReferral = true))
    }

    @Test
    fun existingNonTbNonHwcFollowUp_remainsViewOnly() {
        assertEquals(
            R.string.view_follow_up,
            ncdReferralFollowUpButtonText(
                isFirstVisit = false,
                isPresumptiveTbReferral = false,
                isGcReferral = false
            )
        )
        assertTrue(ncdReferralFollowUpIsViewMode(true, isPresumptiveTbReferral = false, isGcReferral = false))
    }

    @Test
    fun itemCount_isZeroBeforeAnyListSubmitted() {
        mockkStatic(Looper::class)
        every { Looper.getMainLooper() } returns mockk(relaxed = true)
        try {
            val adapter = NcdReferListAdapter(
                userName = "ASHA",
                listener = NcdReferListAdapter.NcdReferallickListener { _, _, _, _, _, _ -> },
                visible = true
            )
            assertEquals(0, adapter.itemCount)
        } finally {
            unmockkStatic(Looper::class)
        }
    }
}
