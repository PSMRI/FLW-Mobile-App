package org.piramalswasthya.sakhi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.model.HouseholdMembers.AddMemberBlock
import org.piramalswasthya.sakhi.model.MigrationStatus.IN
import org.piramalswasthya.sakhi.model.MigrationStatus.OUT

/** FLW-1250: add-member rule and migration status rules. */
class MigrantHouseholdTest {

    // ---------- HouseholdMembers ----------

    @Test
    fun `non household beneficiaries are never blocked`() {
        assertNull(HouseholdMembers.addMemberBlock(0L, 5, 1, true, OUT))
    }

    @Test
    fun `a member can be added while registered is below total`() {
        assertNull(HouseholdMembers.addMemberBlock(7L, 2, 4, false, null))
        assertNull(HouseholdMembers.addMemberBlock(7L, 3, 4, true, IN))
    }

    @Test
    fun `a full household blocks a new member`() {
        assertEquals(AddMemberBlock.HOUSEHOLD_FULL, HouseholdMembers.addMemberBlock(7L, 4, 4, false, null))
        assertEquals(AddMemberBlock.HOUSEHOLD_FULL, HouseholdMembers.addMemberBlock(7L, 5, 4, true, IN))
    }

    @Test
    fun `several members added together must all fit`() {
        assertNull(HouseholdMembers.addMemberBlock(7L, 2, 4, false, null, adding = 2))
        assertEquals(AddMemberBlock.HOUSEHOLD_FULL, HouseholdMembers.addMemberBlock(7L, 3, 4, false, null, adding = 2))
    }

    @Test
    fun `a household without a total is not treated as full`() {
        assertNull(HouseholdMembers.addMemberBlock(7L, 9, 0, false, null))
    }

    @Test
    fun `migrant out blocks a new member before the full check`() {
        assertEquals(AddMemberBlock.MIGRANT_OUT, HouseholdMembers.addMemberBlock(7L, 0, 4, true, OUT))
        assertEquals(AddMemberBlock.MIGRANT_OUT, HouseholdMembers.addMemberBlock(7L, 4, 4, true, OUT))
    }

    @Test
    fun `an out status on a non migrant household does not block`() {
        assertNull(HouseholdMembers.addMemberBlock(7L, 1, 4, false, OUT))
    }

    @Test
    fun `minimum total is the registered count but at least one`() {
        assertEquals(1, HouseholdMembers.minimumTotal(0))
        assertEquals(1, HouseholdMembers.minimumTotal(1))
        assertEquals(6, HouseholdMembers.minimumTotal(6))
    }

    // ---------- MigrationStatusResolver ----------

    private val reg = 1_000L
    private val now = 9_000L

    private fun resolve(
        isNew: Boolean = false,
        wasMigrant: Boolean = false,
        oldStatus: String? = null,
        oldDate: Long? = null,
        isMigrant: Boolean,
        requested: String? = null,
        outDate: Long? = null,
    ) = MigrationStatusResolver.resolve(isNew, wasMigrant, oldStatus, oldDate, isMigrant, requested, outDate, reg, now)

    @Test
    fun `not migrant has no status or date`() {
        val r = resolve(isNew = true, isMigrant = false)
        assertNull(r.status)
        assertNull(r.date)
        assertFalse(r.differsFrom(false, null))
    }

    @Test
    fun `new migrant household is migrant in from its registration date`() {
        val r = resolve(isNew = true, isMigrant = true)
        assertEquals(IN, r.status)
        assertEquals(reg, r.date)
        assertTrue(r.differsFrom(false, null))
    }

    @Test
    fun `existing household turned migrant is migrant in from today`() {
        val r = resolve(isMigrant = true)
        assertEquals(IN, r.status)
        assertEquals(now, r.date)
    }

    @Test
    fun `in to out uses the moving out date`() {
        val r = resolve(wasMigrant = true, oldStatus = IN, oldDate = 2_000L, isMigrant = true, requested = OUT, outDate = 5_000L)
        assertEquals(OUT, r.status)
        assertEquals(5_000L, r.date)
        assertTrue(r.differsFrom(true, IN))
    }

    @Test
    fun `in to out without a date falls back to today`() {
        val r = resolve(wasMigrant = true, oldStatus = IN, isMigrant = true, requested = OUT)
        assertEquals(now, r.date)
    }

    @Test
    fun `out to in is dated today and ignores any out date`() {
        val r = resolve(wasMigrant = true, oldStatus = OUT, oldDate = 3_000L, isMigrant = true, requested = IN, outDate = 4_000L)
        assertEquals(IN, r.status)
        assertEquals(now, r.date)
    }

    @Test
    fun `unchanged status keeps its date and is not logged`() {
        val keepIn = resolve(wasMigrant = true, oldStatus = IN, oldDate = 2_000L, isMigrant = true, requested = IN)
        assertEquals(IN, keepIn.status)
        assertEquals(2_000L, keepIn.date)
        assertFalse(keepIn.differsFrom(true, IN))

        val keepOut = resolve(wasMigrant = true, oldStatus = OUT, oldDate = 3_000L, isMigrant = true, requested = OUT, outDate = 8_000L)
        assertEquals(OUT, keepOut.status)
        assertEquals(3_000L, keepOut.date)
        assertFalse(keepOut.differsFrom(true, OUT))
    }

    @Test
    fun `migrant turned off clears the status and is logged`() {
        val r = resolve(wasMigrant = true, oldStatus = OUT, oldDate = 3_000L, isMigrant = false)
        assertNull(r.status)
        assertNull(r.date)
        assertTrue(r.differsFrom(true, OUT))
    }

    @Test
    fun `migrant household with a missing status is repaired to migrant in`() {
        val r = resolve(wasMigrant = true, oldStatus = null, isMigrant = true)
        assertEquals(IN, r.status)
        assertTrue(r.differsFrom(true, null))
    }

    // ---------- network model ----------

    private val user = User(
        userId = 100,
        name = "ASHA",
        userName = "asha",
        password = "pw",
        role = "ASHA",
        serviceMapId = 55,
        state = LocationEntity(2, "State"),
        district = LocationEntity(3, "District"),
        block = LocationEntity(4, "Block"),
        villages = listOf(LocationEntity(5, "Village"))
    )

    private fun household(isMigrant: Boolean, status: String?, date: Long?) = HouseholdCache(
        householdId = 42L,
        ashaId = 1,
        locationRecord = LocationRecord(
            country = LocationEntity(1, "India"),
            state = LocationEntity(2, "State"),
            district = LocationEntity(3, "District"),
            block = LocationEntity(4, "Block"),
            village = LocationEntity(5, "Village")
        ),
        processed = "N",
        isDraft = false,
    ).apply {
        totalFamilyMembers = 4
        this.isMigrant = isMigrant
        migrationStatus = status
        migrationStatusDate = date
    }

    @Test
    fun `network model sends the migrant fields and the log`() {
        val log = HouseholdMigrationLog(householdId = 42L, oldStatus = IN, newStatus = OUT, statusDate = 5_000L, changedBy = "asha", changedAt = 6_000L)
        val net = household(true, OUT, 5_000L).asNetworkModel(user, listOf(log))
        assertEquals(4, net.totalHhMembers)
        assertTrue(net.isMigrantHousehold)
        assertEquals("MIGRANT_OUT", net.migrationStatus)
        assertEquals(getDateTimeStringFromLong(5_000L), net.migrantOutDate)
        assertEquals("asha", net.migrationStatusUpdatedBy)
        assertEquals(1, net.migrationLog?.size)
        assertEquals("MIGRANT_IN", net.migrationLog?.first()?.oldStatus)
        assertEquals("MIGRANT_OUT", net.migrationLog?.first()?.newStatus)
    }

    private fun log(old: String?, new: String?, date: Long, by: String = "asha") = HouseholdMigrationLog(
        householdId = 42L, oldStatus = old, newStatus = new, statusDate = date, changedBy = by, changedAt = date
    )

    @Test
    fun `migrant in sends the in date and no out date`() {
        val net = household(true, IN, 2_000L).asNetworkModel(user, emptyList(), listOf(log(null, IN, 2_000L)))
        assertEquals("MIGRANT_IN", net.migrationStatus)
        assertEquals(getDateTimeStringFromLong(2_000L), net.migrantInDate)
        assertNull(net.migrantOutDate)
        assertNull(net.migrationLog)
    }

    @Test
    fun `migrant out takes the in date from the history`() {
        val history = listOf(log(null, IN, 2_000L), log(IN, OUT, 9_000L, "other"))
        val net = household(true, OUT, 9_000L).asNetworkModel(user, emptyList(), history)
        assertEquals(getDateTimeStringFromLong(2_000L), net.migrantInDate)
        assertEquals(getDateTimeStringFromLong(9_000L), net.migrantOutDate)
        assertEquals("other", net.migrationStatusUpdatedBy)
    }

    @Test
    fun `a status without matching local history does not guess the in date or the user`() {
        val pulled = household(true, OUT, 9_000L)
        for (history in listOf(emptyList(), listOf(log(null, IN, 2_000L)))) {
            val net = pulled.asNetworkModel(user, emptyList(), history)
            assertEquals("MIGRANT_OUT", net.migrationStatus)
            assertNull(net.migrantInDate)
            assertNull(net.migrationStatusUpdatedBy)
        }
    }

    @Test
    fun `payload uses the parameter names of the server design`() {
        val moshi = com.squareup.moshi.Moshi.Builder().build()
        val json = moshi.adapter(HouseholdNetwork::class.java).toJson(
            household(true, OUT, 9_000L).asNetworkModel(user, emptyList(), listOf(log(null, IN, 2_000L), log(IN, OUT, 9_000L)))
        )
        listOf(
            "\"totalHhMembers\":4", "\"isMigrantHousehold\":true", "\"migrationStatus\":\"MIGRANT_OUT\"",
            "\"migrantInDate\":", "\"migrantOutDate\":", "\"migrationStatusUpdatedBy\":\"asha\""
        ).forEach { assertTrue("$it missing in $json", json.contains(it)) }
    }

    @Test
    fun `status codes convert both ways and unknown codes are ignored`() {
        listOf(IN, OUT, null).forEach { assertEquals(it, MigrationStatus.fromServer(MigrationStatus.toServer(it))) }
        assertNull(MigrationStatus.fromServer("SOMETHING"))
    }

    @Test
    fun `moving out on the registration day is not before registration`() {
        assertEquals(reg, MigrationStatusResolver.movingOutDate(reg - 500, reg))
        assertEquals(5_000L, MigrationStatusResolver.movingOutDate(5_000L, reg))
        assertEquals(5_000L, MigrationStatusResolver.movingOutDate(5_000L, null))
        assertEquals(reg, resolve(wasMigrant = true, oldStatus = IN, isMigrant = true, requested = OUT, outDate = reg - 500).date)
    }

    @Test
    fun `network model of a non migrant household sends no status`() {
        val net = household(false, OUT, 5_000L).asNetworkModel(user)
        assertFalse(net.isMigrantHousehold)
        assertNull(net.migrationStatus)
        assertNull(net.migrantInDate)
        assertNull(net.migrantOutDate)
        assertNull(net.migrationLog)
    }
}
