package org.piramalswasthya.sakhi.repositories

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseRepositoryTest
import org.piramalswasthya.sakhi.database.room.dao.BenDao
import org.piramalswasthya.sakhi.database.room.dao.HouseholdDao
import org.piramalswasthya.sakhi.model.BenRegCache
import org.piramalswasthya.sakhi.model.HouseholdCache
import org.piramalswasthya.sakhi.model.MigrationStatus
import org.piramalswasthya.sakhi.model.HouseholdMigrationLog
import org.piramalswasthya.sakhi.model.HouseholdMembers
import org.piramalswasthya.sakhi.database.room.SyncState

/**
 * Unit tests for [HouseholdRepo]. Consolidated from the previously separate
 * HouseholdRepoTest + Extra* files into a single class.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HouseholdRepoTest : BaseRepositoryTest() {

    @MockK private lateinit var householdDao: HouseholdDao
    @MockK private lateinit var benDao: BenDao

    private lateinit var repo: HouseholdRepo

    @Before
    override fun setUp() {
        super.setUp()
        repo = HouseholdRepo(householdDao, benDao)
    }

    @Test
    fun `getDraftRecord returns draft when exists`() = runTest {
        val draft = mockk<HouseholdCache>()
        coEvery { householdDao.getDraftHousehold() } returns draft

        val result = repo.getDraftRecord()

        assertNotNull(result)
        assertEquals(draft, result)
    }

    @Test
    fun `getDraftRecord returns null when no draft`() = runTest {
        coEvery { householdDao.getDraftHousehold() } returns null

        val result = repo.getDraftRecord()

        assertNull(result)
    }

    @Test
    fun `getRecord returns household by id`() = runTest {
        val household = mockk<HouseholdCache>()
        coEvery { householdDao.getHousehold(100L) } returns household

        val result = repo.getRecord(100L)

        assertNotNull(result)
        coVerify { householdDao.getHousehold(100L) }
    }

    @Test
    fun `getRecord returns null for non existent id`() = runTest {
        coEvery { householdDao.getHousehold(999L) } returns null

        val result = repo.getRecord(999L)

        assertNull(result)
    }

    @Test
    fun `persistRecord inserts when household does not exist`() = runTest {
        val household = mockk<HouseholdCache>(relaxed = true)
        coEvery { household.householdId } returns 100L
        coEvery { householdDao.getHousehold(100L) } returns null
        coEvery { householdDao.upsert(household) } returns Unit

        repo.persistRecord(household)

        coVerify { householdDao.upsert(household) }
        coVerify(exactly = 0) { householdDao.update(household) }
    }

    @Test
    fun `persistRecord updates when household already exists`() = runTest {
        val existing = mockk<HouseholdCache>(relaxed = true)
        val household = mockk<HouseholdCache>(relaxed = true)
        coEvery { household.householdId } returns 100L
        coEvery { householdDao.getHousehold(100L) } returns existing
        coEvery { householdDao.update(household) } returns Unit

        repo.persistRecord(household)

        coVerify { householdDao.update(household) }
        coVerify(exactly = 0) { householdDao.upsert(household) }
    }

    @Test
    fun `persistRecord with null does nothing`() = runTest {
        repo.persistRecord(null)

        coVerify(exactly = 0) { householdDao.upsert(any()) }
        coVerify(exactly = 0) { householdDao.update(any<HouseholdCache>()) }
    }

    @Test
    fun `getAllBenOfHousehold returns beneficiaries`() = runTest {
        val benList = listOf(mockk<BenRegCache>(), mockk<BenRegCache>(), mockk<BenRegCache>())
        coEvery { benDao.getAllBenForHousehold(100L) } returns benList

        val result = repo.getAllBenOfHousehold(100L)

        assertEquals(3, result.size)
    }

    @Test
    fun `getAllBenOfHousehold returns empty for non existent household`() = runTest {
        coEvery { benDao.getAllBenForHousehold(999L) } returns emptyList()

        val result = repo.getAllBenOfHousehold(999L)

        assertEquals(0, result.size)
    }

    @Test
    fun `deleteHouseholdDraft calls dao delete`() = runTest {
        coEvery { householdDao.deleteDraftHousehold() } returns Unit

        repo.deleteHouseholdDraft()

        coVerify(exactly = 1) { householdDao.deleteDraftHousehold() }
    }

    @Test
    fun `updateHousehold calls dao update`() = runTest {
        val household = mockk<HouseholdCache>()
        coEvery { householdDao.update(household) } returns Unit

        repo.updateHousehold(household)

        coVerify(exactly = 1) { householdDao.update(household) }
    }

    @Test
    fun `updateHouseholdToSync passes correct params`() = runTest {
        coEvery { householdDao.updateHouseholdToSync(100L, "U", 2) } returns Unit

        repo.updateHouseholdToSync(100L)

        coVerify { householdDao.updateHouseholdToSync(100L, "U", 2) }
    }

    @Test
    fun `substituteHouseholdIdForDraft delegates to dao and clears draft flag`() = runTest {
        val household = mockk<HouseholdCache>(relaxed = true)
        every { household.householdId } returns 321L

        repo.substituteHouseholdIdForDraft(household)

        coVerify { householdDao.substituteHouseholdId(0, 321L) }
    }

    @Test
    fun `persistRecord isFinal flag does not change insert path`() = runTest {
        val household = mockk<HouseholdCache>(relaxed = true)
        every { household.householdId } returns 100L
        coEvery { householdDao.getHousehold(100L) } returns null

        repo.persistRecord(household, isFinal = true)

        coVerify { householdDao.upsert(household) }
        coVerify(exactly = 0) { householdDao.update(household) }
    }

    // ---------------- FLW-1250 Migrant Household ----------------

    private fun migrantHousehold(status: String?, processed: String = "P") = HouseholdCache(
        householdId = 77L,
        ashaId = 1,
        locationRecord = mockk(relaxed = true),
        processed = processed,
        isDraft = false,
    ).apply {
        isMigrant = status != null
        migrationStatus = status
        totalFamilyMembers = 3
    }

    @Test
    fun `changeMigrationStatus moves a synced household to migrant out and logs it`() = runTest {
        val hh = migrantHousehold(MigrationStatus.IN)
        val log = io.mockk.slot<HouseholdMigrationLog>()
        coEvery { householdDao.getHousehold(77L) } returns hh
        coEvery { householdDao.update(any()) } returns Unit
        coEvery { householdDao.insertMigrationLog(capture(log)) } returns 1L
        coEvery { benDao.updateBenToSync(any(), any(), any(), any()) } returns Unit

        val changed = repo.changeMigrationStatus(77L, MigrationStatus.OUT, 5_000L, "asha")

        assertTrue(changed)
        assertEquals(MigrationStatus.OUT, hh.migrationStatus)
        assertEquals(5_000L, hh.migrationStatusDate)
        assertEquals("U", hh.processed)
        assertEquals(2, hh.serverUpdatedStatus)
        assertEquals("asha", hh.updatedBy)
        assertEquals(MigrationStatus.IN, log.captured.oldStatus)
        assertEquals(MigrationStatus.OUT, log.captured.newStatus)
        assertEquals(5_000L, log.captured.statusDate)
        coVerify { householdDao.update(hh) }
        coVerify { benDao.updateBenToSync(77L, SyncState.UNSYNCED, "U", 2) }
    }

    @Test
    fun `moving out on the registration day keeps the date at registration time`() = runTest {
        val hh = migrantHousehold(MigrationStatus.IN).apply { createdTimeStamp = 8_000L }
        coEvery { householdDao.getHousehold(77L) } returns hh
        coEvery { householdDao.update(any()) } returns Unit
        coEvery { householdDao.insertMigrationLog(any()) } returns 1L
        coEvery { benDao.updateBenToSync(any(), any(), any(), any()) } returns Unit

        assertTrue(repo.changeMigrationStatus(77L, MigrationStatus.OUT, 5_000L, "asha"))
        assertEquals(8_000L, hh.migrationStatusDate)
        coVerify { householdDao.insertMigrationLog(match { it.statusDate == 8_000L }) }
    }

    @Test
    fun `changeMigrationStatus keeps a never synced household as new`() = runTest {
        val hh = migrantHousehold(MigrationStatus.OUT, processed = "N")
        coEvery { householdDao.getHousehold(77L) } returns hh
        coEvery { householdDao.update(any()) } returns Unit
        coEvery { householdDao.insertMigrationLog(any()) } returns 1L
        coEvery { benDao.updateBenToSync(any(), any(), any(), any()) } returns Unit

        assertTrue(repo.changeMigrationStatus(77L, MigrationStatus.IN, 6_000L, "asha"))
        assertEquals("N", hh.processed)
        assertEquals(MigrationStatus.IN, hh.migrationStatus)
    }

    @Test
    fun `changeMigrationStatus ignores a non migrant household and an unchanged status`() = runTest {
        coEvery { householdDao.getHousehold(1L) } returns migrantHousehold(null)
        coEvery { householdDao.getHousehold(2L) } returns migrantHousehold(MigrationStatus.OUT)
        coEvery { householdDao.getHousehold(3L) } returns null

        assertFalse(repo.changeMigrationStatus(1L, MigrationStatus.OUT, 1L, "asha"))
        assertFalse(repo.changeMigrationStatus(2L, MigrationStatus.OUT, 1L, "asha"))
        assertFalse(repo.changeMigrationStatus(3L, MigrationStatus.OUT, 1L, "asha"))
        coVerify(exactly = 0) { householdDao.update(any()) }
        coVerify(exactly = 0) { householdDao.insertMigrationLog(any()) }
    }

    @Test
    fun `getAddMemberBlock uses the stored total and status`() = runTest {
        coEvery { householdDao.getHousehold(77L) } returns migrantHousehold(MigrationStatus.IN)
        coEvery { householdDao.getRegisteredMemberCount(77L) } returns 3
        assertEquals(HouseholdMembers.AddMemberBlock.HOUSEHOLD_FULL, repo.getAddMemberBlock(77L))

        coEvery { householdDao.getRegisteredMemberCount(77L) } returns 2
        assertNull(repo.getAddMemberBlock(77L))

        coEvery { householdDao.getHousehold(77L) } returns migrantHousehold(MigrationStatus.OUT)
        assertEquals(HouseholdMembers.AddMemberBlock.MIGRANT_OUT, repo.getAddMemberBlock(77L))

        assertNull(repo.getAddMemberBlock(0L))
    }
}
