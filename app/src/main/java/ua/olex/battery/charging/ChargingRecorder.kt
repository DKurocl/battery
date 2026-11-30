package ua.olex.battery.charging

import androidx.room.withTransaction
import ua.olex.battery.data.BatteryDatabase
import ua.olex.battery.data.SampleRow
import ua.olex.battery.data.SessionRow
import ua.olex.battery.model.PlugType
import ua.olex.battery.model.Sample
import ua.olex.battery.model.continuesSession

internal val Sample.plugged: Boolean
    get() = plug != PlugType.NONE && plug != PlugType.UNKNOWN

internal data class ObservedSession(val id: Long, val started: Boolean)

internal class ChargingRecorder(private val database: BatteryDatabase) {
    private val dao = database.readings()

    suspend fun record(sample: Sample) = database.withTransaction {
        require(sample.plugged)
        val latest = dao.latestSession()
        val last = latest?.let { dao.lastSample(it.id) }
        val reuse = when {
            latest == null -> false
            latest.endedAt != null -> continuesSession(latest.endedAt!!, sample.timeMs)
            last == null -> false
            else -> sample.timeMs - last.timeMs in 0..120_000
        }
        val sessionId = if (reuse && latest != null) {
            if (latest.endedAt != null) dao.updateSession(latest.copy(endedAt = null, endLevel = null))
            latest.id
        } else {
            if (latest != null && latest.endedAt == null && last != null) {
                dao.updateSession(latest.copy(endedAt = last.timeMs, endLevel = last.level))
            }
            dao.insertSession(SessionRow(startedAt = sample.timeMs, startLevel = sample.level, plug = sample.plug))
        }
        if (!reuse || last?.timeMs != sample.timeMs) dao.insertSample(SampleRow.from(sessionId, sample))
        ObservedSession(sessionId, !reuse)
    }

    suspend fun unplug(sample: Sample): Boolean {
        if (sample.plug != PlugType.NONE) return false
        return database.withTransaction {
            val latest = dao.latestSession()?.takeIf { it.endedAt == null } ?: return@withTransaction false
            val last = dao.lastSample(latest.id)
            dao.updateSession(latest.copy(
                endedAt = maxOf(sample.timeMs, last?.timeMs ?: latest.startedAt),
                endLevel = sample.level ?: last?.level,
            ))
            true
        }
    }
}
