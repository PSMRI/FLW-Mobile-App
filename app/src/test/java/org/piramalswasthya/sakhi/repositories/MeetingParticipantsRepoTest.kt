package org.piramalswasthya.sakhi.repositories

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.database.room.dao.MaaMeetingDao
import org.piramalswasthya.sakhi.database.room.dao.SaasBahuSammelanDao
import org.piramalswasthya.sakhi.model.MaaMeetingEntity
import org.piramalswasthya.sakhi.model.SaasBahuSammelanCache
import java.util.Calendar

class MeetingParticipantsRepoTest {

    private val saasBahuDao = mockk<SaasBahuSammelanDao>()
    private val maaMeetingDao = mockk<MaaMeetingDao>()
    private val repo = MeetingParticipantsRepo(saasBahuDao, maaMeetingDao)

    private fun december(day: Int, hour: Int = 0) =
        Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, day, hour, 0) }.timeInMillis

    private fun saasBahu(id: Long, date: Long?, participants: Int?) =
        SaasBahuSammelanCache(id = id, ashaId = 1, date = date, participants = participants)

    @Test
    fun `a claim matches its Saas Bahu meeting whatever the time of day`() = runTest {
        every { saasBahuDao.getAllSammelan() } returns flowOf(listOf(saasBahu(1, december(3), 20)))

        val byDay = repo.getParticipantsByDay("FP_SAAS_BAHU")

        assertEquals(20, byDay[MeetingParticipantsRepo.dayOf(december(3, hour = 17))])
        assertEquals(null, byDay[MeetingParticipantsRepo.dayOf(december(4))])
    }

    @Test
    fun `the first of two meetings on a day is used`() = runTest {
        // The DAO does not return them in the order they were created
        every { saasBahuDao.getAllSammelan() } returns
                flowOf(listOf(saasBahu(9, december(3), 50), saasBahu(4, december(3), 20)))

        assertEquals(mapOf("03-12-2026" to 20), repo.getParticipantsByDay("FP_SAAS_BAHU"))
    }

    @Test
    fun `a meeting without a count or date is left out`() = runTest {
        every { saasBahuDao.getAllSammelan() } returns flowOf(
            listOf(saasBahu(1, december(3), null), saasBahu(2, december(4), 0), saasBahu(3, null, 5))
        )

        assertTrue(repo.getParticipantsByDay("FP_SAAS_BAHU").isEmpty())
    }

    @Test
    fun `MAA meetings are read from their own table`() = runTest {
        every { maaMeetingDao.getAllMaaData() } returns flowOf(
            listOf(MaaMeetingEntity(id = 1, meetingDate = "20-12-2026", place = null, participants = 25, ashaId = 1))
        )

        val byDay = repo.getParticipantsByDay("MAA_QUARTERLY_MEETING")

        assertEquals(25, byDay[MeetingParticipantsRepo.dayOf(december(20))])
    }

    @Test
    fun `other activities have no participants`() = runTest {
        assertTrue(repo.getParticipantsByDay("VHND_PARTICIPATION").isEmpty())
    }
}
