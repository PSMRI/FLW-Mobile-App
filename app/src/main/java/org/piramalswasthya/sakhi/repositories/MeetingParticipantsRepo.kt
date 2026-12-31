package org.piramalswasthya.sakhi.repositories

import kotlinx.coroutines.flow.first
import org.piramalswasthya.sakhi.database.room.dao.MaaMeetingDao
import org.piramalswasthya.sakhi.database.room.dao.SaasBahuSammelanDao
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject

/**
 * Participant counts of the ASHA's own meetings, for their incentive claims (FLW-1296).
 *
 * A claim does not say which meeting it came from. The server creates one claim per ASHA, activity
 * and day, so the day is what links the two.
 */
class MeetingParticipantsRepo @Inject constructor(
    private val saasBahuDao: SaasBahuSammelanDao,
    private val maaMeetingDao: MaaMeetingDao
) {

    /** Counts by meeting day (see [dayOf]). A meeting without a count is left out, not zero. */
    suspend fun getParticipantsByDay(activityName: String): Map<String, Int> {
        // Id, day and count of each meeting
        val meetings: List<Triple<Long, String?, Int?>> = when (activityName) {
            SAAS_BAHU -> saasBahuDao.getAllSammelan().first()
                .map { Triple(it.id, it.date?.let(::dayOf), it.participants) }
            // Stored as dd-MM-yyyy already
            MAA_MEETING -> maaMeetingDao.getAllMaaData().first()
                .map { Triple(it.id, it.meetingDate, it.participants) }
            else -> emptyList()
        }
        val participantsByDay = mutableMapOf<String, Int>()
        // The first meeting of a day is the one the server created the claim for.
        meetings.sortedBy { it.first }.forEach { (_, day, count) ->
            if (day != null && count != null && count > 0) participantsByDay.putIfAbsent(day, count)
        }
        return participantsByDay
    }

    companion object {
        private const val SAAS_BAHU = "FP_SAAS_BAHU"
        private const val MAA_MEETING = "MAA_QUARTERLY_MEETING"

        fun dayOf(millis: Long): String =
            SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(millis)

        fun isMeeting(activityName: String): Boolean =
            activityName == SAAS_BAHU || activityName == MAA_MEETING
    }
}
