package org.piramalswasthya.sakhi.repositories

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.model.ConsentEventCache
import org.piramalswasthya.sakhi.model.ConsentPurposeStatusCache
import org.piramalswasthya.sakhi.model.ConsentRecordCache
import org.piramalswasthya.sakhi.model.ConsentRecordWithDecisions
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** A purpose's latest decision for a beneficiary. */
data class MergedPurposeDecision(
    val purposeCode: String,
    /** GRANT/DENY/WITHDRAWN from this phone, or the server's GRANTED/DENIED/WITHDRAWN/…. */
    val decision: String,
    val isMandatory: Boolean,
    /** Only known from the server; false when it has not been downloaded. */
    val isWithdrawable: Boolean,
    /** The server's name for the purpose, if downloaded. */
    val serverName: String?,
    val capturedAt: Long,
    val pendingSync: Boolean,
    /** True when [decision] is the server's downloaded status, not a change on this phone. */
    val fromServer: Boolean = false,
    /** The server's expiry for [decision] (ISO-8601 UTC); only set when [fromServer]. */
    val serverValidUntil: String? = null,
)

/** One entry of a downloaded event's `purposes`. */
data class ConsentEventPurpose(val purposeCode: String?, val status: String?, val versionNo: Int?)

/**
 * Combines consents captured on this phone with what getAll downloaded. After a reinstall, or
 * when consent was taken elsewhere, the download is all the phone has.
 */
object ConsentStatusMerge {

    private val gson = Gson()

    /**
     * Latest decision per purpose. A change not yet sent, or newer than the downloaded events for
     * that purpose, wins; otherwise the server's status does (it includes changes made by others).
     * A change saveAll rejected never took effect, so it is left out (it stays in history).
     */
    fun latest(
        local: List<ConsentRecordWithDecisions>,
        serverStatus: List<ConsentPurposeStatusCache>,
        serverEvents: List<ConsentEventCache>,
    ): Map<String, MergedPurposeDecision> {
        val localLatest = linkedMapOf<String, MergedPurposeDecision>()
        local.filter { it.record.syncErrorCode == null }.sortedByDescending { it.record.capturedAt }.forEach { event ->
            event.decisions.forEach { decision ->
                localLatest.putIfAbsent(
                    decision.purposeCode,
                    MergedPurposeDecision(
                        purposeCode = decision.purposeCode,
                        decision = decision.decision,
                        isMandatory = decision.isMandatory,
                        isWithdrawable = false,
                        serverName = null,
                        capturedAt = event.record.capturedAt,
                        pendingSync = isPendingSync(event.record),
                    )
                )
            }
        }
        val serverTimes = serverTimesByPurpose(serverEvents)
        val serverByCode = serverStatus.associateBy { it.purposeCode }

        val merged = linkedMapOf<String, MergedPurposeDecision>()
        (localLatest.keys + serverByCode.keys).forEach { code ->
            val mine = localLatest[code]
            val server = serverByCode[code]
            merged[code] = when {
                server == null -> mine!!
                mine != null && (mine.pendingSync || mine.capturedAt >= (serverTimes[code] ?: 0L)) ->
                    mine.copy(
                        isMandatory = mine.isMandatory || server.isMandatory,
                        isWithdrawable = server.isWithdrawable,
                        serverName = server.name,
                    )
                else -> MergedPurposeDecision(
                    purposeCode = code,
                    decision = server.status,
                    isMandatory = server.isMandatory || mine?.isMandatory == true,
                    isWithdrawable = server.isWithdrawable,
                    serverName = server.name,
                    capturedAt = serverTimes[code] ?: mine?.capturedAt ?: 0L,
                    pendingSync = false,
                    fromServer = true,
                    serverValidUntil = server.validUntil,
                )
            }
        }
        return merged
    }

    /** Latest downloaded event time per purpose. */
    private fun serverTimesByPurpose(serverEvents: List<ConsentEventCache>): Map<String, Long> {
        val times = mutableMapOf<String, Long>()
        serverEvents.forEach { event ->
            val at = parseIsoUtc(event.capturedAt)
            eventPurposes(event.purposesJson).mapNotNull { it.purposeCode }.forEach { code ->
                if (at > (times[code] ?: 0L)) times[code] = at
            }
        }
        return times
    }

    fun eventPurposes(json: String): List<ConsentEventPurpose> = runCatching {
        gson.fromJson<List<ConsentEventPurpose>>(json, object : TypeToken<List<ConsentEventPurpose>>() {}.type)
            .orEmpty()
    }.getOrDefault(emptyList())

    /**
     * Server times are ISO-8601 UTC, e.g. 2026-12-07T09:58:12Z or 2026-12-07T09:58:12.123456Z.
     * Fractions are kept to the millisecond, as local times are in milliseconds; 0 if unreadable.
     */
    fun parseIsoUtc(value: String?): Long {
        if (value == null || value.length < 19) return 0L
        return runCatching {
            val seconds = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(value.substring(0, 19))?.time ?: return@runCatching 0L
            val fraction = if (value.getOrNull(19) == '.') value.drop(20).takeWhile { it.isDigit() } else ""
            seconds + fraction.take(3).padEnd(3, '0').toLong()
        }.getOrDefault(0L)
    }

    /**
     * Still waiting to be sent. A row saveAll rejected keeps UNSYNCED but is never sent again, so
     * it is not pending: newer server events win over it and it shows no not-synced icon.
     */
    fun isPendingSync(record: ConsentRecordCache) =
        record.syncState == SyncState.UNSYNCED && record.syncErrorCode == null

    fun isGranted(decision: String) =
        decision.equals("GRANT", ignoreCase = true) || decision.equals("GRANTED", ignoreCase = true)
}
