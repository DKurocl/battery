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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.olex.battery.BatteryApp
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.data.Reading
import ua.olex.battery.data.Retention
import ua.olex.battery.data.SessionRow
import ua.olex.battery.data.SessionStats
import ua.olex.battery.data.TemperatureUnit
import ua.olex.battery.data.writeHistoryCsv
import ua.olex.battery.model.Capacity
import ua.olex.battery.model.Drain
import ua.olex.battery.model.LiveSampleWindow
import ua.olex.battery.model.drainBetween
import ua.olex.battery.model.rankChargerPeaks
import ua.olex.battery.model.Sample
import ua.olex.battery.model.Session
import ua.olex.battery.model.estimateCapacity
import ua.olex.battery.model.timeLeftMs
import ua.olex.battery.model.timeToFullMs

internal data class Live(
    val reading: Reading? = null,
    val currents: List<Double?> = emptyList(),
    val fullInMs: Long? = null,
    val emptyInMs: Long? = null,
)

internal data class HistoryEntry(val row: SessionRow, val stats: SessionStats?, val charger: String?)

internal data class History(
    val entries: List<HistoryEntry> = emptyList(),
    val capacity: Capacity? = null,
    val capacityTimeline: List<Double> = emptyList(),
) {
    val chargers = rankChargerPeaks(entries.mapNotNull { entry ->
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
    val sessionsAbove90 = entries.count { (it.row.endLevel ?: 0) > 90 }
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
    val history = combine(dao.sessions(), dao.statistics(), dao.chargers()) { sessions, stats, chargers ->
        val statsBySession = stats.associateBy { it.sessionId }
        val chargerById = chargers.associateBy { it.id }
        sessions.map { HistoryEntry(it, statsBySession[it.id], chargerById[it.chargerId]?.name) }
    }.mapLatest { entries ->
        val measured = entries.asSequence().filter {
            val start = it.row.startLevel
            val end = it.row.endLevel
            start != null && end != null && end - start > 30
        }
        val valid = mutableListOf<Session>()
        val timeline = mutableListOf<Double>()
        for (entry in measured) {
            val session = Session(dao.samples(entry.row.id).first().map { it.toSample() })
            val estimate = estimateCapacity(listOf(session)) ?: continue
            valid += session
            timeline += estimate.medianMah
            if (valid.size == 10) break
        }
        History(entries, estimateCapacity(valid), timeline.reversed())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), History())

    fun samples(id: Long?) = id?.let { dao.samples(it) } ?: flowOf(emptyList())

    suspend fun observeNow() = withContext(Dispatchers.IO) {
        val window = LiveSampleWindow()
        try {
            while (true) {
                val next = app.reader.read(SystemClock.elapsedRealtime())
                window.add(next.sample)
                val samples = window.readings()
                val capacity = history.value.capacity?.medianMah ?: settings.value.designMah?.toDouble()
                live.value = Live(
                    next,
                    window.currentTraceMa(),
                    timeToFullMs(samples, capacity),
                    timeLeftMs(samples),
                )
                delay(1000)
            }
        } finally {
            live.value = Live()
        }
    }

    fun refreshStatus() { viewModelScope.launch(Dispatchers.IO) { reading.value = app.reader.read() } }
    fun setCapacity(value: Int?) { viewModelScope.launch { app.settings.setDesignCapacity(value) } }
    fun setTemperature(unit: TemperatureUnit) { viewModelScope.launch { app.settings.setTemperature(unit) } }
    fun setRetention(retention: Retention) { viewModelScope.launch { app.settings.setRetention(retention) } }
    fun setHotWarning(on: Boolean) { viewModelScope.launch { app.settings.setHotWarning(on) } }
    fun setLiveCharging(on: Boolean) { viewModelScope.launch { app.settings.setLiveCharging(on) } }
    fun setNotification(level: Int?) { viewModelScope.launch { app.settings.setNotificationLevel(level) } }
    fun saveCharger(id: Long, name: String) { viewModelScope.launch { app.database.nameCharger(id, name) } }

    fun export(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val stream = app.contentResolver.openOutputStream(uri) ?: throw IOException("Output unavailable")
                stream.bufferedWriter().use { app.database.writeHistoryCsv(it) }
                feedback.value = "History exported"
            } catch (_: IOException) {
                feedback.value = "Could not export history"
            } catch (_: SecurityException) {
                feedback.value = "Could not write to the selected file"
            }
        }
    }
}
