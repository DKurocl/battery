package ua.olex.battery.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import ua.olex.family.Load
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.olex.battery.BatteryApp
import ua.olex.battery.exportBatchSize
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.data.Reading
import ua.olex.battery.data.Retention
import ua.olex.battery.data.SessionRow
import ua.olex.battery.data.SessionStats
import ua.olex.battery.data.TemperatureUnit
import ua.olex.battery.data.writeHistoryCsv
import ua.olex.battery.model.BatteryReport
import ua.olex.battery.model.ChargeLog
import ua.olex.battery.model.batteryReport
import ua.olex.battery.model.measureBands
import ua.olex.battery.model.Capacity
import ua.olex.battery.model.Drain
import ua.olex.battery.model.LiveSampleWindow
import ua.olex.battery.model.drainBetween
import ua.olex.battery.model.rankChargerPeaks
import ua.olex.battery.model.Sample
import ua.olex.battery.model.Session
import ua.olex.battery.model.estimateCapacity
import ua.olex.battery.model.timeLeftMs
import ua.olex.battery.model.timeToLevelMs
import ua.olex.battery.model.BatteryState

internal data class Live(
    val reading: Reading? = null,
    val currents: List<Double?> = emptyList(),
    val targetInMs: Long? = null,
    val emptyInMs: Long? = null,
    val chargeTarget: Int = 100,
)

internal data class HistoryEntry(val row: SessionRow, val stats: SessionStats?, val charger: String?)

internal data class CapacitySeries(val estimate: Capacity?, val values: List<Double>, val times: List<Long>)

internal data class History(
    val entries: List<HistoryEntry> = emptyList(),
    val capacity: Capacity? = null,
    val capacityTimeline: List<Double> = emptyList(),
    val capacityTimes: List<Long> = emptyList(),
) {
    val chargers = rankChargerPeaks(entries.filter { it.row.endedAt != null }.mapNotNull { entry ->
        val name = entry.charger ?: return@mapNotNull null
        val peak = entry.stats?.peakWatts ?: return@mapNotNull null
        name to peak
    })
    val drains: List<Pair<Long, Drain>> = entries.zipWithNext().mapNotNull { (following, previous) ->
        val ended = previous.row.endedAt ?: return@mapNotNull null
        val start = Sample(ended, previous.row.endLevel, previous.stats?.lastCounter)
        val end = Sample(following.row.startedAt, following.row.startLevel, following.stats?.firstCounter)
        drainBetween(start, end)?.let { following.row.startedAt to it }
    }
    val completed = entries.count { it.row.endedAt != null }
    val sessionsAbove90 = entries.count {
        it.row.endedAt != null && maxOf(it.row.endLevel ?: 0, it.stats?.maxLevel ?: 0) > 90
    }
    val hotSessions = entries.count { it.row.endedAt != null && (it.stats?.peakTemperatureC ?: 0.0) > 40 }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class BatteryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BatteryApp
    private val dao = app.database.readings()
    val live = MutableStateFlow(Live())
    val screenDrain = app.drain.lastSplit
    val feedback = MutableStateFlow<String?>(null)
    val settings = app.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), BatterySettings())
    val reading = MutableStateFlow<Reading?>(null)
    // The set of completed charges seldom changes. Recording another point in an open
    // session, or renaming a charger, must not re-read ten entire charge traces.
    private val capacities = dao.capacityCandidates().distinctUntilChanged().mapLatest { ids ->
        val valid = mutableListOf<Session>()
        val values = mutableListOf<Double>()
        val times = mutableListOf<Long>()
        for (id in ids) {
            val session = Session(dao.samples(id).first().map { it.toSample() })
            val estimate = estimateCapacity(listOf(session)) ?: continue
            valid += session
            values += estimate.medianMah
            times += session.samples.last().timeMs
            if (valid.size == 10) break
        }
        CapacitySeries(estimateCapacity(valid), values.reversed(), times.reversed())
    }.flowOn(Dispatchers.Default)

    private val retry = MutableStateFlow(0)
    // Only the report subscribes. New points in an open charge do not invalidate completed comparisons.
    val report = retry.flatMapLatest {
        dao.sessions().distinctUntilChanged().mapLatest { rows ->
            var remaining = 40
            val logs = rows.map { row ->
                val bands = if (row.endedAt != null && remaining > 0) {
                    remaining--
                    measureBands(dao.comparisonSamples(row.id).map { it.toSample() }, row.plug)
                } else emptyList()
                ChargeLog(row.startedAt, row.endedAt, row.startLevel, row.endLevel, row.plug, bands)
            }
            val state: Load<BatteryReport> = Load.Ready(batteryReport(logs, System.currentTimeMillis()))
            state
        }.flowOn(Dispatchers.Default).catch {
            emit(Load.Failed("Couldn’t read battery insights") { retry.value++ })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), Load.Loading)

    val history = retry.flatMapLatest {
        combine(dao.sessions(), dao.statistics(), dao.chargers(), capacities) { sessions, stats, chargers, series ->
            val statsBySession = stats.associateBy { it.sessionId }
            val chargerById = chargers.associateBy { it.id }
            val entries = sessions.map { HistoryEntry(it, statsBySession[it.id], chargerById[it.chargerId]?.name) }
            val history: Load<History> = Load.Ready(History(entries, series.estimate, series.values, series.times))
            history
        }.flowOn(Dispatchers.Default).catch {
            emit(Load.Failed("Couldn’t read charge history") { retry.value++ })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 3000, replayExpirationMillis = 0), Load.Loading)

    fun samples(id: Long) = dao.samples(id).map { rows -> rows.map { it.toSample() } }.flowOn(Dispatchers.Default)

    suspend fun observeNow() = withContext(Dispatchers.IO) {
        val window = LiveSampleWindow()
        var measured: Double? = null
        var checked = false
        try {
            while (true) {
                val next = app.reader.read(SystemClock.elapsedRealtime())
                window.add(next.sample)
                val samples = window.readings()
                val preferences = settings.value
                val level = next.sample.level
                val target = preferences.notificationLevel?.takeIf { level != null && it > level } ?: 100
                // No history scan on cold start. Only charging can use a capacity estimate.
                if (next.sample.state != BatteryState.CHARGING) {
                    checked = false
                    measured = null
                } else if (!checked && samples.last().timeMs - samples.first().timeMs >= 120_000) {
                    measured = (history.value as? Load.Ready)?.value?.capacity?.medianMah
                        ?: try { capacities.first().estimate?.medianMah } catch (_: android.database.SQLException) { null }
                    checked = true
                }
                live.value = Live(
                    next,
                    window.currentTraceMa(),
                    timeToLevelMs(samples, measured ?: preferences.designMah?.toDouble(), target),
                    timeLeftMs(samples),
                    target,
                )
                delay(1000)
            }
        } finally {
            live.value = Live()
        }
    }

    fun refreshStatus() { viewModelScope.launch(Dispatchers.IO) { reading.value = app.reader.read() } }
    fun setCapacity(value: Int?) { viewModelScope.launch { app.settings.setDesignCapacity(value) } }
    fun setTemperature(unit: TemperatureUnit) {
        viewModelScope.launch(Dispatchers.IO) {
            app.settings.setTemperature(unit)
            app.widgets.update(app.reader.read().sample, force = true)
        }
    }
    fun setRetention(retention: Retention) { viewModelScope.launch { app.settings.setRetention(retention) } }
    fun setHotWarning(on: Boolean) { viewModelScope.launch { app.settings.setHotWarning(on) } }
    fun setLiveCharging(on: Boolean) { viewModelScope.launch { app.settings.setLiveCharging(on) } }
    fun setNotification(level: Int?) { viewModelScope.launch { app.settings.setNotificationLevel(level) } }
    fun saveCharger(id: Long, name: String) { viewModelScope.launch { app.database.nameCharger(id, name) } }

    fun export(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val stream = app.contentResolver.openOutputStream(uri) ?: throw IOException("Output unavailable")
                stream.bufferedWriter().use { app.database.writeHistoryCsv(it, app.exportBatchSize()) }
                feedback.value = "History exported"
            } catch (_: IOException) {
                feedback.value = "Could not export history"
            } catch (_: SecurityException) {
                feedback.value = "Could not write to the selected file"
            }
        }
    }
}
