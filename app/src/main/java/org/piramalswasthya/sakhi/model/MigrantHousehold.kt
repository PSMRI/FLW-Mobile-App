package org.piramalswasthya.sakhi.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import org.piramalswasthya.sakhi.database.room.SyncState

/**
 * FLW-1250: migration status of a migrant household. [IN] and [OUT] are the values stored in
 * the local DB (never localized; the v80 views compare against them). The server uses the
 * codes MIGRANT_IN / MIGRANT_OUT, so convert with [toServer] / [fromServer] at the API boundary.
 */
object MigrationStatus {
    const val IN = "Migrant In"
    const val OUT = "Migrant Out"

    const val SERVER_IN = "MIGRANT_IN"
    const val SERVER_OUT = "MIGRANT_OUT"

    fun toServer(status: String?): String? = when (status) {
        IN -> SERVER_IN
        OUT -> SERVER_OUT
        else -> null
    }

    fun fromServer(code: String?): String? = when (code) {
        SERVER_IN -> IN
        SERVER_OUT -> OUT
        else -> null
    }
}

/** FLW-1250: rules for "<registered>/<total> Members Registered". */
object HouseholdMembers {

    const val MIN_TOTAL = 1
    const val MAX_TOTAL = 30

    enum class AddMemberBlock { HOUSEHOLD_FULL, MIGRANT_OUT }

    /**
     * Returns why a member cannot be added to the household, or null if it can.
     *
     * - Household 0 is the shared parent row for non-household beneficiaries. It is never blocked.
     * - A total of 0 means the household has not been backfilled yet (for example, it was pulled
     *   from a server that does not send the field). It is treated as unknown, not as full.
     *
     * @param adding how many members are about to be added (the children form adds several)
     */
    fun addMemberBlock(
        hhId: Long,
        registered: Int,
        total: Int,
        isMigrant: Boolean,
        migrationStatus: String?,
        adding: Int = 1
    ): AddMemberBlock? = when {
        hhId == 0L -> null
        isMigrant && migrationStatus == MigrationStatus.OUT -> AddMemberBlock.MIGRANT_OUT
        total > 0 && registered + adding > total -> AddMemberBlock.HOUSEHOLD_FULL
        else -> null
    }

    /** The lowest total the ASHA may save: at least 1 and never below the registered count. */
    fun minimumTotal(registered: Int): Int = maxOf(MIN_TOTAL, registered)
}

/**
 * FLW-1250: works out the migration status and date a household is saved with, from what
 * the ASHA entered in New / Edit Household.
 */
object MigrationStatusResolver {

    /**
     * The date picker returns midnight, so moving out on the registration day would be earlier
     * than the registration time and the server would reject it. Never go before registration.
     */
    fun movingOutDate(picked: Long, registrationDate: Long?): Long =
        maxOf(picked, registrationDate ?: picked)

    data class Result(val status: String?, val date: Long?) {
        /** True when the change must be written to HOUSEHOLD_MIGRATION_LOG. */
        fun differsFrom(wasMigrant: Boolean, oldStatus: String?): Boolean =
            status != (if (wasMigrant) oldStatus else null)
    }

    /**
     * @param requestedStatus the Migration Status chosen in Edit; null when that field was not shown
     * @param movingOutDate date of moving out entered with [requestedStatus] = OUT
     * @param registrationDate the household's createdTimeStamp
     */
    fun resolve(
        isNewRegistration: Boolean,
        wasMigrant: Boolean,
        oldStatus: String?,
        oldDate: Long?,
        isMigrant: Boolean,
        requestedStatus: String?,
        movingOutDate: Long?,
        registrationDate: Long,
        now: Long,
    ): Result = when {
        // Not migrant: no status (BRD: "Not set when field 1 = No").
        !isMigrant -> Result(null, null)
        // Newly marked migrant: Migrant In. On registration the date is the registration date.
        !wasMigrant || oldStatus == null ->
            Result(MigrationStatus.IN, if (isNewRegistration) registrationDate else now)
        requestedStatus == MigrationStatus.OUT && oldStatus != MigrationStatus.OUT ->
            Result(MigrationStatus.OUT, movingOutDate(movingOutDate ?: now, registrationDate))
        requestedStatus == MigrationStatus.IN && oldStatus == MigrationStatus.OUT ->
            Result(MigrationStatus.IN, now)
        else -> Result(oldStatus, oldDate ?: now)
    }
}

/** FLW-1250: one row per migration status change of a household (status, date, user). */
@Entity(
    tableName = "HOUSEHOLD_MIGRATION_LOG",
    indices = [Index(value = ["householdId"])]
)
data class HouseholdMigrationLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val householdId: Long,
    /** Status before the change; null when the household was not migrant. */
    val oldStatus: String?,
    /** Status after the change; null when the household stopped being migrant. */
    val newStatus: String?,
    val statusDate: Long,
    val changedBy: String,
    val changedAt: Long,
    @ColumnInfo(defaultValue = "0") val syncState: SyncState = SyncState.UNSYNCED,
) {
    fun asNetworkModel() = HouseholdMigrationLogNetwork(
        oldStatus = MigrationStatus.toServer(oldStatus),
        newStatus = MigrationStatus.toServer(newStatus),
        statusDate = getDateTimeStringFromLong(statusDate),
        changedBy = changedBy,
        changedAt = getDateTimeStringFromLong(changedAt),
    )
}

@JsonClass(generateAdapter = true)
data class HouseholdMigrationLogNetwork(
    @Json(name = "oldStatus") val oldStatus: String?,
    @Json(name = "newStatus") val newStatus: String?,
    @Json(name = "statusDate") val statusDate: String?,
    @Json(name = "changedBy") val changedBy: String,
    @Json(name = "changedAt") val changedAt: String?,
)
