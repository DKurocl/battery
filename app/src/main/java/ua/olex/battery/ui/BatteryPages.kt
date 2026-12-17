@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ua.olex.battery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch
import ua.olex.battery.androidBuildLabel
import ua.olex.battery.notificationAccess
import ua.olex.battery.NotificationAccess
import ua.olex.battery.charging.ScreenDrain
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.data.Health
import ua.olex.battery.data.Reading
import ua.olex.battery.data.Retention
import ua.olex.battery.data.TemperatureUnit
import ua.olex.battery.model.BatteryState
import ua.olex.battery.model.Drain
import ua.olex.battery.model.PlugType
import ua.olex.battery.model.Sample
import ua.olex.battery.model.measuredRuns
import ua.olex.battery.model.nearestReading
import ua.olex.family.Accent
import ua.olex.family.AccentDisc
import ua.olex.family.ConnectedChoice
import ua.olex.family.EmptyState
import ua.olex.family.EntryIcon
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.FamilyTrend
import ua.olex.family.Glyph
import ua.olex.family.GroupTitle
import ua.olex.family.HeroCard
import ua.olex.family.LocalPowerSave
import ua.olex.family.ROW_GAP_DP
import ua.olex.family.RollingNumber
import ua.olex.family.RowPlace
import ua.olex.family.StatGrid
import ua.olex.family.Status
import ua.olex.family.StatusColors
import ua.olex.family.Surfaces
import ua.olex.family.SwitchRow
import ua.olex.family.Symbol
import ua.olex.family.UiTokens

private const val UNAVAILABLE = "Not available"

/** Charging speed words: under 5 W is slow, 15 W and over is rapid. */
private const val SLOW_W = 5.0
private const val RAPID_W = 15.0

@Composable
internal fun ColumnScope.NowPage(live: Live, settings: BatterySettings, drain: () -> Unit, systemBattery: () -> Unit) {
    val reading = live.reading ?: return
    val sample = reading.sample
    val current = sample.currentUa
    val rate = sample.watts?.let { abs(it) }
    val charging = sample.state == BatteryState.CHARGING
    val hot = (sample.temperatureC ?: 0.0) >= 40.0 || reading.health == Health.OVERHEAT
    val low = !charging && (sample.level ?: 100) <= 15
    val saver = LocalPowerSave.current
    val state = when (sample.state) {
        BatteryState.CHARGING -> when {
            rate == null || rate == 0.0 -> "Charging"
            rate >= RAPID_W -> "Charging rapidly"
            rate < SLOW_W -> "Charging slowly"
            else -> "Charging"
        }
        BatteryState.DISCHARGING -> "Discharging"
        BatteryState.FULL -> "Fully charged"
        BatteryState.IDLE -> if (sample.plug == PlugType.NONE) "Not charging" else "Charging paused"
        BatteryState.UNKNOWN -> "Status unavailable"
    }
    val estimate = when {
        live.targetInMs != null && live.targetInMs > 0 -> "About ${duration(live.targetInMs)} to ${live.chargeTarget}%"
        live.emptyInMs != null -> "About ${duration(live.emptyInMs)} left"
        charging && settings.notificationLevel != null && (sample.level ?: 0) < settings.notificationLevel!! ->
            "Alert at ${settings.notificationLevel}%"
        else -> null
    }
    val warning = when {
        hot -> "Battery is hot"
        low -> "Low battery"
        saver && !charging -> "Battery Saver is on"
        else -> null
    }
    val haptics = ua.olex.family.rememberHaptics()
    var seen by remember { mutableStateOf(charging) }
    LaunchedEffect(charging) {
        if (charging != seen) {
            if (charging) haptics.confirm() else haptics.tick()
            seen = charging
        }
    }
    val tone = when {
        hot || low -> Status.bad()
        charging -> Status.good()
        saver -> Status.warn()
        else -> normalTone()
    }
    val glyph = when {
        hot -> Glyph.THERMOSTAT
        low -> Glyph.WARNING
        charging -> Glyph.BOLT
        saver -> Glyph.SPA
        else -> Glyph.BATTERY_FULL
    }
    HeroCard(container = tone.paper) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                val caption = listOfNotNull(state, rate?.let { unit(it, "W") }).joinToString(" · ")
                Text(warning ?: caption, color = tone.ink, style = MaterialTheme.typography.titleMedium)
                if (warning != null) Text(caption, color = tone.ink, style = MaterialTheme.typography.bodyMedium)
                if (current != null) {
                    val number = String.format(LocalConfiguration.current.locales[0], if (current >= 500) "%+.0f" else "%.0f",
                        if (abs(current) < 500) 0.0 else current / 1000.0)
                    MainValue(number, "mA", tone.ink)
                } else {
                    Text(UNAVAILABLE, style = MaterialTheme.typography.headlineSmall, color = tone.ink)
                    if (sample.rawCurrentUa != null) Text("Current direction unknown", color = tone.ink, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Badge(glyph, tone)
        }
        val level = sample.level
        if (level != null) LevelBar(level, estimate, tone)
        else Text("Level unavailable", style = MaterialTheme.typography.bodyMedium, color = tone.ink)
    }
    LiveGraph(live.currents)
    StatGrid(
        (if (hot) "High temperature" else "Temperature") to sample.temperatureC.text(settings.temperature),
        "Voltage" to (sample.voltageMv?.let { unit(it / 1000.0, "V", 2) } ?: UNAVAILABLE),
        "Power source" to (plug(sample.plug) ?: UNAVAILABLE),
        "Average current" to (reading.averageCurrentUa?.let { unit(it / 1000.0, "mA", 0) } ?: UNAVAILABLE),
        "Android status" to (health(reading.health) ?: UNAVAILABLE),
        "Cycle count" to (reading.cycleCount?.toString() ?: UNAVAILABLE),
        alert = if (hot) "High temperature" else null, rolling = true,
    )
    FamilyGroup(null, listOf(
        { pos -> FamilyRow(pos, "Drain between charges", "Average loss per hour", leading = { EntryIcon(Glyph.TIMER) }, onClick = drain) },
        { pos -> FamilyRow(pos, "Battery settings", "Charging optimization and usage", leading = { EntryIcon(Glyph.OPEN_IN_NEW) }, onClick = systemBattery) },
    ))
}

@Composable
private fun normalTone(): StatusColors {
    val scheme = MaterialTheme.colorScheme
    return StatusColors(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.primary, scheme.onPrimary)
}

@Composable
private fun Badge(glyph: Glyph, tone: StatusColors) {
    Box(Modifier.size(64.dp).background(tone.accent, MaterialShapes.Cookie9Sided.toShape()), contentAlignment = Alignment.Center) {
        Symbol(glyph, size = 32.dp, color = tone.onAccent, filled = true)
    }
}

@Composable
private fun MainValue(number: String, suffix: String, ink: Color) {
    val type = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val unitStyle = if (suffix == "%") type.displaySmall else type.titleLarge
        val space = measurer.measure(suffix, unitStyle).size.width + with(LocalDensity.current) { 10.dp.roundToPx() }
        val style = listOf(type.displayLarge, type.displayMedium, type.displaySmall, type.headlineMedium).firstOrNull {
            measurer.measure(number, it.copy(fontFeatureSettings = "tnum"), softWrap = false).size.width + space <= constraints.maxWidth
        }
        val label = if (suffix == "%") "$number%" else "$number $suffix"
        val spoken = Modifier.clearAndSetSemantics { contentDescription = label }
        if (style == null) Text(label, modifier = spoken, style = type.headlineSmall, color = ink)
        else Row(spoken, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RollingNumber(number, style, color = ink, tabular = true)
            Text(suffix, style = unitStyle, color = ink, modifier = Modifier.padding(bottom = if (style == type.displayLarge) 9.dp else 5.dp))
        }
    }
}

@Composable
private fun LevelBar(level: Int, note: String?, tone: StatusColors) {
    val value = level.coerceIn(0, 100) / 100f
    val spoken = "Battery level $level percent"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(androidx.compose.ui.text.buildAnnotatedString {
            withStyle(MaterialTheme.typography.titleLarge.toSpanStyle()) { append("$level%") }
            if (note != null) append("   $note")
        }, style = MaterialTheme.typography.bodyLarge, color = tone.ink)
        LinearProgressIndicator(
            progress = { value },
            modifier = Modifier.fillMaxWidth().height(10.dp).clearAndSetSemantics { contentDescription = spoken },
            color = tone.accent,
            trackColor = tone.ink.copy(alpha = .14f).compositeOver(tone.paper),
        )
    }
}

@Composable
private fun LiveGraph(currents: List<Double?>) {
    val values = remember(currents) { currents.takeLast(60) }
    val times = remember(values.size) { List(values.size) { it * 1000L } }
    val runs = remember(values) { measuredRuns(times, values, 1000L) }
    val valid = values.filterNotNull()
    val title = when {
        valid.isEmpty() -> "Current"
        values.size >= 60 -> "Last minute"
        values.size > 1 -> "Last ${values.size} s"
        else -> "Live current"
    }
    val range = when {
        valid.isEmpty() -> "No current readings"
        valid.min() == valid.max() -> unit(valid.first(), "mA", 0)
        else -> "${unit(valid.min(), "", 0)} to ${unit(valid.max(), "mA", 0)}"
    }
    Surface(color = Surfaces.card, shape = RoundedCornerShape(UiTokens.outerCorner), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleMedium)
                Text(range, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (valid.isNotEmpty()) {
                FamilyTrend(times, values, runs, "Current, $title, $range", Modifier.height(90.dp), minRange = 100.0)
            }
        }
    }
}

@Composable
internal fun ColumnScope.ChargingPage(history: History, settings: BatterySettings, open: (Long) -> Unit, chargers: () -> Unit) {
    if (history.entries.isEmpty()) {
        EmptyState(Glyph.BATTERY_CHARGING_FULL, "No charges yet", "Connect a charger to start recording. Sessions stay on this phone.",
            Modifier.verticalScroll(rememberScrollState()))
        return
    }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val wireless = history.entries.any { it.row.plug == PlugType.WIRELESS }
    val wired = history.entries.any { it.row.plug.isWired() }
    val mode = if (wireless && wired) filter else 0
    val entries = remember(history.entries, mode) {
        history.entries.filter { when (mode) {
            1 -> it.row.plug.isWired()
            2 -> it.row.plug == PlugType.WIRELESS
            else -> true
        } }
    }
    val days = remember(entries) { entries.groupBy { day(it.row.startedAt) } }
    val top = history.chargers.firstOrNull()
    val recent = entries.first()
    val peak = recent.stats?.peakWatts
    val ongoing = recent.row.endedAt == null
    val end = recent.row.endLevel ?: recent.stats?.lastLevel
    val peakTemp = recent.stats?.peakTemperatureC
    val tone = if (peakTemp != null && peakTemp >= 40.0) Status.warn() else normalTone()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
        item(key = "overview") {
            HeroCard(Modifier.padding(bottom = 6.dp), container = tone.paper) {
                Text(if (ongoing) "In progress" else "Last charge", style = MaterialTheme.typography.titleMedium, color = tone.ink)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        LevelPair(recent.row.startLevel, end, tone.ink)
                    }
                    Badge(if (recent.row.plug == PlugType.WIRELESS) Glyph.BATTERY_CHARGING_FULL else Glyph.BOLT, tone)
                }
                Text(listOfNotNull(
                    recent.row.endedAt?.let { duration(it - recent.row.startedAt) },
                    peak?.let { "${unit(it, "W")} peak" },
                    peakTemp?.let { if (it >= 40.0) "High temperature · ${it.text(settings.temperature)}" else "${it.text(settings.temperature)} max" },
                ).joinToString(" · ").ifBlank { "Waiting for readings" }, style = MaterialTheme.typography.bodyLarge, color = tone.ink)
            }
        }
        item(key = "check") {
            FamilyRow(RowPlace.Alone, "Charger check",
                top?.let { "${it.name} · ${unit(it.medianPeakWatts, "W")} median peak" } ?: "Compare named chargers and cables",
                leading = { EntryIcon(Glyph.SPEED) }, onClick = chargers)
        }
        if (wireless && wired) item(key = "filter") {
            ConnectedChoice(listOf("All", "Wired", "Wireless"), mode, {
                filter = it
                scope.launch { list.scrollToItem(0) }
            }, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
        days.forEach { (date, charges) ->
            item(key = "day-$date") { GroupTitle(dayTitle(date)) }
            itemsIndexed(charges, key = { _, entry -> entry.row.id }) { index, entry ->
                val row = entry.row
                val summary = listOfNotNull(
                    time(row.startedAt), row.endedAt?.let { duration(it - row.startedAt) } ?: "In progress",
                    entry.stats?.peakWatts?.let { "${unit(it, "W")} peak" },
                ).joinToString(" · ")
                FamilyRow(RowPlace(index == 0, index == charges.lastIndex), entry.charger ?: plug(row.plug) ?: "Charge", summary,
                    leading = { LevelChange(row.startLevel, row.endLevel ?: entry.stats?.lastLevel) }, onClick = { open(row.id) })
            }
        }
    }
}

private fun PlugType.isWired() = this == PlugType.AC || this == PlugType.USB

@Composable
private fun LevelPair(from: Int?, to: Int?, color: Color) {
    val type = MaterialTheme.typography
    val label = when {
        from != null && to != null -> "$from% → $to%"
        from != null -> "From $from%"
        to != null -> "$to%"
        else -> UNAVAILABLE
    }
    val style = if (LocalDensity.current.fontScale > 1.25f || label.length > 10) type.headlineMedium else type.displaySmall
    Text(label, color = color, style = style, modifier = Modifier.clearAndSetSemantics {
        contentDescription = label.replace("→", "to")
    })
}

@Composable
internal fun ColumnScope.SessionPage(entry: HistoryEntry?, points: List<Sample>, settings: BatterySettings, name: () -> Unit) {
    if (entry == null) {
        EmptyState(Glyph.HISTORY, "Session unavailable", "This session is no longer in the history.")
        return
    }
    val row = entry.row
    val peak = entry.stats?.peakTemperatureC
    val hot = (peak ?: 0.0) >= 40.0
    val tone = if (hot) Status.warn() else normalTone()
    HeroCard(container = tone.paper) {
        Text(listOfNotNull(date(row.startedAt), row.endedAt?.let { duration(it - row.startedAt) } ?: "In progress").joinToString(" · "),
            style = MaterialTheme.typography.titleMedium, color = tone.ink)
        LevelPair(row.startLevel, row.endLevel ?: entry.stats?.lastLevel ?: points.lastOrNull()?.level, tone.ink)
        Text(listOfNotNull(entry.charger, plug(row.plug), "High temperature".takeIf { hot }).distinct().joinToString(" · ").ifEmpty { "Power source unknown" },
            style = MaterialTheme.typography.bodyLarge, color = tone.ink)
    }
    if (points.isNotEmpty()) SessionChart(row.id, points, settings.temperature)
    StatGrid(
        "Energy" to (entry.stats?.energyWh?.let { unit(it, "Wh") } ?: UNAVAILABLE),
        "Peak power" to (entry.stats?.peakWatts?.let { unit(it, "W") } ?: UNAVAILABLE),
        "Average power" to (entry.stats?.average()?.let { unit(it, "W") } ?: UNAVAILABLE),
        "Peak temperature" to peak.text(settings.temperature),
        alert = if (hot) "Peak temperature" else null,
    )
    FamilyRow(RowPlace.Alone, "Charger or cable", entry.charger ?: "Add a name to compare chargers",
        leading = { EntryIcon(Glyph.EDIT) }, onClick = name)
    Note("Power is measured at the battery. It can differ from the wattage printed on a charger.")
}

private enum class Metric(val label: String) { POWER("Power"), LEVEL("Level"), TEMP("Temp") }

@Composable
private fun SessionChart(id: Long, points: List<Sample>, temperature: TemperatureUnit) {
    var metric by rememberSaveable(id) { mutableStateOf(Metric.POWER) }
    var pinnedTime by rememberSaveable(id) { mutableStateOf<Long?>(null) }
    val times = remember(points) { points.map { it.timeMs } }
    val values = remember(points, metric, temperature) {
        points.map {
            when (metric) {
                Metric.POWER -> it.watts?.takeIf { w -> w >= 0 }
                Metric.LEVEL -> it.level?.toDouble()
                Metric.TEMP -> it.temperatureC?.let { c -> if (temperature == TemperatureUnit.CELSIUS) c else c * 1.8 + 32 }
            }
        }
    }
    val runs = remember(times, values) { measuredRuns(times, values, 60_000) }
    val chosen = pinnedTime?.let { times.binarySearch(it).takeIf { i -> i >= 0 } } ?: times.lastIndex
    val suffix = when (metric) {
        Metric.POWER -> "W"
        Metric.LEVEL -> "%"
        Metric.TEMP -> if (temperature == TemperatureUnit.CELSIUS) "°C" else "°F"
    }
    val measured = values[chosen]?.let { unit(it, suffix, if (metric == Metric.LEVEL) 0 else 1) } ?: UNAVAILABLE
    val stamp = timeWithSeconds(times[chosen])
    fun select(index: Int): Boolean {
        if (index !in times.indices || index == chosen) return false
        pinnedTime = times[index].takeUnless { index == times.lastIndex }
        return true
    }
    ConnectedChoice(Metric.entries.map { it.label }, metric.ordinal, { metric = Metric.entries[it] }, Modifier.fillMaxWidth())
    Surface(color = Surfaces.card, shape = RoundedCornerShape(UiTokens.outerCorner), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (runs.isEmpty()) {
                Text("${if (metric == Metric.TEMP) "Temperature" else metric.label} unavailable", style = MaterialTheme.typography.titleMedium)
                Text("Android didn’t report this measurement.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
            } else {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(measured, style = MaterialTheme.typography.headlineSmall)
                    Text(stamp, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                FamilyTrend(times, values, runs, "${metric.label}, $measured at $stamp", Modifier.height(130.dp),
                    selected = chosen, minRange = if (metric == Metric.TEMP) 2.0 else 1.0,
                    onInspect = { fraction -> nearestReading(times, fraction)?.let(::select) },
                    onStep = { delta -> select(chosen + delta) })
                if (times.size > 1) {
                    Axis(time(times.first()), time(times.last()))
                    Text(if (runs.size > 1) "Gaps indicate missing readings" else "Touch the chart to inspect a reading",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun Axis(start: String, end: String) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(start, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(end, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
internal fun ColumnScope.ChargersPage(history: History) {
    val ranks = history.chargers
    if (ranks.isEmpty()) {
        EmptyState(Glyph.BOLT, "No chargers to compare", "Name a completed session with a power reading to add it here.")
        return
    }
    val top = ranks.first()
    HeroCard {
        Text("Highest median peak", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleMedium)
        MainValue(unit(top.medianPeakWatts, ""), "W", MaterialTheme.colorScheme.onPrimaryContainer)
        Text(top.name, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyLarge)
    }
    FamilyGroup("Median peak power", ranks.mapIndexed { index, rank ->
        { pos: RowPlace ->
            FamilyRow(pos, rank.name, "${unit(rank.medianPeakWatts, "W")} · ${countSessions(rank.sessions)}",
                leading = { Rank(index + 1) })
        }
    })
    Note("Only completed charges with a power reading count. Compare sessions at similar battery levels and temperatures.")
}

private fun countSessions(value: Int) = "$value ${if (value == 1) "session" else "sessions"}"

@Composable
internal fun ColumnScope.HealthPage(history: History, reading: Reading?, settings: BatterySettings, capacity: () -> Unit) {
    val estimate = history.capacity
    if (estimate == null) {
        EmptyState(Glyph.FAVORITE_BORDER, "Learning your battery",
            "Finish a charge that adds over 30 percentage points, for example from 30% to 70%.")
    } else {
        val percent = settings.designMah?.takeIf { it > 0 }?.let { 100 * estimate.medianMah / it }
        val tone = if (percent != null && percent < 80.0) Status.warn() else normalTone()
        HeroCard(container = tone.paper) {
            Text(if (percent == null) "Estimated full capacity" else "Estimated health", style = MaterialTheme.typography.titleMedium, color = tone.ink)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    MainValue(unit(percent ?: estimate.medianMah, "", 0), if (percent == null) "mAh" else "%", tone.ink)
                }
                Badge(Glyph.SHIELD, tone)
            }
            val note = when {
                percent == null -> "Set design capacity to see a percentage"
                percent < 80.0 -> "Below 80% of design capacity"
                else -> "${unit(estimate.medianMah, "mAh", 0)} of ${settings.designMah}\u00a0mAh"
            }
            Text(note, style = MaterialTheme.typography.bodyLarge, color = tone.ink)
            Text("Based on ${countSessions(estimate.sessions)}", style = MaterialTheme.typography.bodyMedium, color = tone.ink)
        }
        val trend = history.capacityTimeline
        val dates = history.capacityTimes
        if (trend.size > 1 && dates.size == trend.size) {
            val range = "${unit(estimate.minMah, "", 0)} to ${unit(estimate.maxMah, "mAh", 0)}"
            Surface(color = Surfaces.card, shape = RoundedCornerShape(UiTokens.outerCorner)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Capacity trend", style = MaterialTheme.typography.titleMedium)
                    Text(range, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FamilyTrend(dates, trend, listOf(trend.indices), "Estimated capacity, $range", minRange = 250.0)
                    Axis(shortDate(dates.first()), shortDate(dates.last()))
                }
            }
        }
    }
    FamilyRow(RowPlace.Alone, "Design capacity", settings.designMah?.let { "$it\u00a0mAh" } ?: "Set capacity when new", onClick = capacity)
    StatGrid("Android status" to (health(reading?.health) ?: UNAVAILABLE), "Cycle count" to (reading?.cycleCount?.toString() ?: UNAVAILABLE))
    if (history.completed > 0) {
        GroupTitle("Charging habits")
        StatGrid(
            "Above 90% charge" to countSessions(history.sessionsAbove90),
            "Above ${if (settings.temperature == TemperatureUnit.CELSIUS) "40 °C" else "104 °F"}" to countSessions(history.hotSessions),
        )
    }
    Note("Android reports battery faults separately. Health is an estimate from the median of up to 10 qualifying charges. Temperature and measurement noise can affect it.")
}

@Composable
internal fun ColumnScope.DrainPage(history: History, split: ScreenDrain?, systemBattery: () -> Unit) {
    val gaps = history.drains
    val cs = MaterialTheme.colorScheme
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(UiTokens.rowGap)) {
        if (gaps.isEmpty()) {
            item { EmptyState(Glyph.TIMER, "No drain data yet", "Record two charges to see how quickly the battery drains between them.") }
        } else {
            val (end, latest) = gaps.first()
            item(key = "latest") {
                HeroCard(Modifier.padding(bottom = 6.dp)) {
                    Text("Latest drain", style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer)
                    MainValue(unit(latest.percentPerHour, ""), "% per hour", cs.onPrimaryContainer)
                    Text(listOfNotNull(date(end), latest.averageMa?.let { unit(it, "mA", 0) + " average" }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyLarge, color = cs.onPrimaryContainer)
                }
            }
            if (split != null && split.chargingStartedAt == end && (split.on != null || split.off != null)) {
                item(key = "split") {
                    StatGrid("Screen on" to (split.on?.format() ?: UNAVAILABLE), "Screen off" to (split.off?.format() ?: UNAVAILABLE),
                        modifier = Modifier.padding(bottom = 6.dp))
                }
            }
        }
        item(key = "system") {
            FamilyRow(RowPlace.Alone, "System battery usage", "See usage by app in Android Settings",
                leading = { EntryIcon(Glyph.OPEN_IN_NEW) }, onClick = systemBattery)
        }
        if (gaps.size > 1) {
            item { GroupTitle("Earlier intervals") }
            itemsIndexed(gaps.drop(1)) { i, (end, drain) ->
                FamilyRow(RowPlace(i == 0, i == gaps.size - 2), date(end), drain.format())
            }
        }
    }
}

private fun Drain.format() =
    listOfNotNull(unit(percentPerHour, "% per hour"), averageMa?.let { unit(it, "mA", 0) }).joinToString(" · ")

/** The top level of Settings, as Android's own and as Alerts: one row per section, each with its coloured disc, each opening its page. */
@Composable
internal fun ColumnScope.SettingsPage(settings: BatterySettings, go: (Page) -> Unit) {
    val alerts = listOfNotNull(
        "progress".takeIf { settings.liveCharging },
        settings.notificationLevel?.let { "alert at $it%" },
        "heat warning".takeIf { settings.hotWarning },
    )
    FamilyGroup("Battery", listOf(
        { pos -> FamilyRow(pos, "Charging", if (alerts.isEmpty()) "No charging notifications" else alerts.joinToString(", ").replaceFirstChar { it.uppercase() },
            leading = { AccentDisc(Glyph.BOLT, Accent.BATTERY) }, onClick = { go(Page.CHARGE_SETTINGS) }) },
        { pos -> FamilyRow(pos, "Units and capacity", settings.temperature.title() + ", " + (settings.designMah?.let { "$it mAh design" } ?: "design capacity not set"),
            leading = { AccentDisc(Glyph.THERMOSTAT, Accent.DISPLAY) }, onClick = { go(Page.UNITS) }) },
        { pos -> FamilyRow(pos, "History", settings.retention.title() + " · CSV export",
            leading = { AccentDisc(Glyph.HISTORY, Accent.STORAGE) }, onClick = { go(Page.HISTORY_SETTINGS) }) },
    ))
    FamilyGroup("App", listOf(
        { pos -> FamilyRow(pos, "About", "Version " + appVersion(), leading = { AccentDisc(Glyph.INFO, Accent.SYSTEM) }, onClick = { go(Page.ABOUT) }) },
    ), Modifier.padding(top = 8.dp))
}

@Composable
internal fun ColumnScope.ChargeSettingsPage(settings: BatterySettings, go: (Page) -> Unit, systemBattery: () -> Unit,
    setHotWarning: (Boolean) -> Unit = {}, setLiveCharging: (Boolean) -> Unit = {},
    openNotifications: (NotificationAccess) -> Unit = {}) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var access by remember { mutableStateOf(context.notificationAccess()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(settings) {
        access = context.notificationAccess()
        onPauseOrDispose { }
    }
    FamilyGroup("While charging", listOf(
        { pos -> SwitchRow(pos, "Charging progress", "Show power, level and estimated time while charging", settings.liveCharging, onChange = setLiveCharging) },
        { pos -> FamilyRow(pos, "Charge alert", settings.notificationLevel?.let { "When the battery reaches $it%" } ?: "Off", onClick = { go(Page.NOTIFICATION) }) },
        { pos -> SwitchRow(pos, "Hot battery warning", "Notify once at " + (if (settings.temperature == TemperatureUnit.CELSIUS) "42 °C" else "107.6 °F"), settings.hotWarning, onChange = setHotWarning) },
    ))
    FamilyGroup("Android Settings", listOf(
        { pos -> FamilyRow(pos, "Notification access", access.summary, leading = { EntryIcon(Glyph.OPEN_IN_NEW) },
            onClick = { openNotifications(access) }) },
        { pos -> FamilyRow(pos, "Battery settings", "Charging optimization", leading = { EntryIcon(Glyph.OPEN_IN_NEW) }, onClick = systemBattery) },
    ))
}

@Composable
internal fun ColumnScope.UnitsPage(settings: BatterySettings, go: (Page) -> Unit, edit: (Edit) -> Unit) {
    FamilyGroup(null, listOf(
        { pos -> FamilyRow(pos, "Temperature unit", settings.temperature.title(), onClick = { go(Page.TEMPERATURE) }) },
        { pos -> FamilyRow(pos, "Design capacity", settings.designMah?.let { "$it\u00a0mAh" } ?: "Not set", onClick = { edit(Edit.CAPACITY) }) },
    ))
    Text("Health compares the measured full charge with the design capacity.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
internal fun ColumnScope.HistorySettingsPage(settings: BatterySettings, go: (Page) -> Unit, export: () -> Unit) {
    FamilyGroup(null, listOf(
        { pos -> FamilyRow(pos, "Keep history", settings.retention.title(), onClick = { go(Page.RETENTION) }) },
        { pos -> FamilyRow(pos, "Export history", "CSV file", onClick = export) },
    ))
}

@Composable
internal fun ColumnScope.AboutPage() {
    HeroCard {
        Text("Battery", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text("Battery readings and charging history", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
    FamilyGroup("App information", listOf(
        { pos -> FamilyRow(pos, "Version", appVersion()) },
        { pos -> FamilyRow(pos, android.os.Build.MODEL, androidBuildLabel()) },
        { pos -> FamilyRow(pos, "Source", "Android's battery service: level, current, charge counter, temperature and cycle count") },
        { pos -> FamilyRow(pos, "Storage", "Charge sessions and settings are stored on this phone only.") },
    ), Modifier.padding(top = 8.dp))
}

@Composable
private fun appVersion(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "unknown"
    }
}

/** As Battery Saver's "turn on at" page: the switch the page depends on at the top, the level rolling above its slider, 5 % steps. */
@Composable
internal fun ColumnScope.AlertLevelPage(level: Int?, set: (Int?) -> Unit) {
    val haptics = ua.olex.family.rememberHaptics()
    var chosen by rememberSaveable(level) { androidx.compose.runtime.mutableIntStateOf(level ?: 80) }
    ua.olex.family.MainSwitchBar("Alert at a battery level", level != null) { on -> set(if (on) chosen else null) }
    Surface(color = Surfaces.card, shape = RoundedCornerShape(UiTokens.outerCorner), modifier = Modifier.padding(top = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RollingNumber("$chosen%", MaterialTheme.typography.displayMedium.copy(
                color = if (level != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant), tabular = true)
            ua.olex.family.FamilySlider("Alert level", "$chosen percent", chosen.toFloat(), { value ->
                val next = (value / 5).toInt() * 5
                if (next != chosen) { chosen = next; haptics.tick(); if (level != null) set(next) }
            }, range = 50f..100f, steps = 9)
        }
    }
    Text("One alert per charge. This does not limit charging. Set a charge limit in Android Settings.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

/** Typing a value, in the family's dialog over the page it belongs to: the design capacity or the charger of the open session. */
@Composable
internal fun EditDialog(edit: Edit?, settings: BatterySettings, charger: String?, dismiss: () -> Unit,
    saveCapacity: (Int?) -> Unit = {}, saveCharger: (String) -> Unit = {}) {
    if (edit == null) return
    val form = rememberEditForm(edit, settings, charger)
    ua.olex.family.FamilyDialog(
        title = form.title, onDismiss = dismiss,
        confirmButton = { form.Confirm({ if (edit == Edit.CAPACITY) saveCapacity(form.number) else saveCharger(form.value.trim()); dismiss() }) },
        dismissButton = { form.Dismiss(dismiss, { saveCharger(""); dismiss() }) },
    ) { form.Body() }
}

/**
 * The dialog drawn in place, for the design gallery only: Robolectric cannot capture a dialog window that holds a text field, so the
 * gallery shows the same form on Material's dialog surface (28 dp corners, surfaceContainerHigh, 24 dp padding).
 */
@Composable
internal fun EditDialogPreview(edit: Edit, settings: BatterySettings, charger: String?) {
    val form = rememberEditForm(edit, settings, charger)
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(horizontal = 27.dp)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(form.title, style = MaterialTheme.typography.headlineSmall)
            form.Body()
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                form.Dismiss({}, {}); form.Confirm({})
            }
        }
    }
}

internal fun isPixel10ProXl(manufacturer: String, model: String) =
    manufacturer.equals("Google", ignoreCase = true) && model.equals("Pixel 10 Pro XL", ignoreCase = true)

@Stable
internal class EditForm(val edit: Edit, private val initial: String) {
    var value by mutableStateOf(initial)
    val capacity get() = edit == Edit.CAPACITY
    val title get() = if (capacity) "Design capacity" else "Charger or cable"
    val number get() = value.toIntOrNull()
    val valid get() = if (capacity) value.isBlank() || number?.let { it in 1000..20_000 } == true else value.isNotBlank()

    @Composable fun Confirm(save: () -> Unit) =
        ua.olex.family.FamilyButton("Save", save, kind = ua.olex.family.ButtonKind.TEXT, enabled = valid && value.trim() != initial)

    @Composable fun Dismiss(dismiss: () -> Unit, remove: () -> Unit) =
        if (!capacity && initial.isNotBlank()) ua.olex.family.FamilyButton("Remove", remove, kind = ua.olex.family.ButtonKind.TEXT)
        else ua.olex.family.FamilyButton("Cancel", dismiss, kind = ua.olex.family.ButtonKind.TEXT)

    @Composable fun Body() {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val pixel = capacity && isPixel10ProXl(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
            Text(if (pixel) "Pixel 10 Pro XL has a typical capacity of 5200 mAh. You can enter a different value."
                else if (capacity) "Enter the capacity when new. Clear the field to remove it."
                else "Use the same name across sessions to compare chargers.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (pixel && value != "5200") {
                ua.olex.family.FamilyButton("Use 5200 mAh", { value = "5200" })
            }
            OutlinedTextField(value, { next -> if (next.length <= (if (capacity) 5 else 40) && (!capacity || next.all(Char::isDigit))) value = next },
                modifier = Modifier.fillMaxWidth(), singleLine = true, isError = value.isNotEmpty() && !valid,
                label = { Text(if (capacity) "Capacity in mAh" else "Name") },
                supportingText = if (capacity && value.isNotEmpty() && !valid) ({ Text("Between 1000 and 20000 mAh") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = if (capacity) KeyboardType.Number else KeyboardType.Text,
                    capitalization = if (capacity) androidx.compose.ui.text.input.KeyboardCapitalization.None else androidx.compose.ui.text.input.KeyboardCapitalization.Sentences))
        }
    }
}

@Composable
private fun rememberEditForm(edit: Edit, settings: BatterySettings, charger: String?): EditForm {
    val initial = if (edit == Edit.CAPACITY) settings.designMah?.toString().orEmpty() else charger.orEmpty()
    return rememberSaveable(edit, initial, saver = androidx.compose.runtime.saveable.Saver<EditForm, String>({ it.value }, { EditForm(edit, initial).apply { value = it } })) {
        EditForm(edit, initial)
    }
}

@Composable
private fun LevelChange(from: Int?, to: Int?) {
    Column(Modifier.width(if (LocalDensity.current.fontScale > 1.25f) 86.dp else 68.dp), horizontalAlignment = Alignment.Start) {
        Text(to?.let { "$it%" } ?: "?", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (from != null) Text("from $from%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Rank(position: Int) {
    Surface(shape = CircleShape, color = if (position == 1) MaterialTheme.colorScheme.primaryContainer else Surfaces.control, modifier = Modifier.width(40.dp).height(40.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text("$position", style = MaterialTheme.typography.titleMedium,
                color = if (position == 1) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun ua.olex.battery.data.SessionStats.average(): Double? =
    sampledMs?.takeIf { it > 0 }?.let { duration -> energyWh?.times(3_600_000)?.div(duration) }

private fun plug(value: PlugType?): String? = when (value) {
    PlugType.NONE -> "On battery"
    PlugType.AC -> "Wired"
    PlugType.USB -> "USB"
    PlugType.WIRELESS -> "Wireless"
    PlugType.DOCK -> "Dock"
    else -> null
}

private fun health(value: Health?): String? = when (value) {
    Health.GOOD -> "Good"
    Health.OVERHEAT -> "Overheating"
    Health.DEAD -> "Battery failure"
    Health.OVER_VOLTAGE -> "Over voltage"
    Health.FAILURE -> "Fault reported"
    Health.COLD -> "Cold"
    null -> null
}

private fun Double?.text(unit: TemperatureUnit): String = if (this == null) UNAVAILABLE
    else if (unit == TemperatureUnit.CELSIUS) unit(this, "°C") else unit(this * 1.8 + 32, "°F")

private fun TemperatureUnit.title() = if (this == TemperatureUnit.CELSIUS) "Celsius" else "Fahrenheit"
private fun Retention.title() = when (this) {
    Retention.THREE_MONTHS -> "3 months"
    Retention.TWELVE_MONTHS -> "12 months"
    Retention.FOREVER -> "Forever"
}

/** Keep a measurement together when a summary wraps. Percent signs need no space. */
private fun unit(value: Double, suffix: String, decimals: Int = 1): String =
    String.format(Locale.getDefault(), if (suffix.startsWith("%")) "%.${decimals}f%s" else "%.${decimals}f\u00a0%s", value, suffix).trim()

private fun duration(ms: Long): String {
    val minutes = (ms.coerceAtLeast(0) + 59_999) / 60_000
    return when {
        minutes < 60 -> "$minutes\u00a0min"
        minutes % 60 == 0L -> "${minutes / 60}\u00a0h"
        else -> "${minutes / 60}\u00a0h ${minutes % 60}\u00a0min"
    }
}

private fun date(ms: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

private fun timeWithSeconds(ms: Long): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

private fun shortDate(ms: Long): String =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

private fun time(ms: Long): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

private fun dayTitle(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date)
    }
}
