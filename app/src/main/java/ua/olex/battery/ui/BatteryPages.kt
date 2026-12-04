@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ua.olex.battery.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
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
import ua.olex.family.Accent
import ua.olex.family.AccentDisc
import ua.olex.family.EmptyState
import ua.olex.family.EntryIcon
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.GroupTitle
import ua.olex.family.HeroCard
import ua.olex.family.LocalPowerSave
import ua.olex.family.ROW_GAP_DP
import ua.olex.family.RollingNumber
import ua.olex.family.RowPlace
import ua.olex.family.StatTile
import ua.olex.family.SwitchRow
import ua.olex.family.Status
import ua.olex.family.StatusColors
import ua.olex.family.Surfaces
import ua.olex.family.UiTokens

private const val UNAVAILABLE = "Not available"

/** Charging speed words: under 5 W is slow, 15 W and over is rapid. */
private const val SLOW_W = 5.0
private const val RAPID_W = 15.0

@Composable
internal fun ColumnScope.NowPage(live: Live, settings: BatterySettings, drain: () -> Unit, systemBattery: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val reading = live.reading
    val sample = reading?.sample
    val current = sample?.currentUa
    val rate = sample?.watts?.let { abs(it) }
    val state = when (sample?.state) {
        // As Android words it: the speed is part of the state.
        BatteryState.CHARGING -> when {
            rate == null -> "Charging"
            rate >= RAPID_W -> "Charging rapidly"
            rate < SLOW_W -> "Charging slowly"
            else -> "Charging"
        }
        BatteryState.DISCHARGING -> "Discharging"
        BatteryState.FULL -> "Fully charged"
        BatteryState.IDLE -> "Not charging"
        else -> "Battery status unavailable"
    }
    val estimate = live.fullInMs?.let { if (it == 0L) "Fully charged" else "Full by ${time(System.currentTimeMillis() + it)} · ${duration(it)}" }
        ?: live.emptyInMs?.let { "${duration(it)} remaining" }
    val temperature = sample?.temperatureC
    val hot = (temperature ?: 0.0) >= 40.0 || reading?.health == Health.OVERHEAT
    val charging = sample?.state == BatteryState.CHARGING
    val low = !charging && (sample?.level ?: 100) <= 15
    val saver = ua.olex.family.LocalPowerSave.current
    // A little feedback when the charger is connected or removed while the page is open.
    val haptics = ua.olex.family.rememberHaptics()
    var seen by remember { androidx.compose.runtime.mutableStateOf(charging) }
    LaunchedEffect(charging) { if (charging != seen) { if (charging) haptics.confirm() else haptics.tick(); seen = charging } }
    // As Android shows the battery: green while charging, red when hot or nearly empty, amber in Battery Saver, otherwise the wallpaper's tone.
    val tone = when {
        hot || low -> Status.bad()
        charging -> Status.good()
        saver -> Status.warn()
        else -> StatusColors(cs.primaryContainer, cs.onPrimaryContainer, cs.primary, cs.onPrimary)
    }
    HeroCard(container = tone.paper) {
        val ink = tone.ink
        val watts = sample?.watts?.let { unit(abs(it), "W") }
        Text(listOfNotNull(state, watts).joinToString(" · "), color = ink, style = MaterialTheme.typography.titleMedium)
        if (current == null) {
            Text(UNAVAILABLE, style = MaterialTheme.typography.headlineMedium, color = ink)
            sample?.rawCurrentUa?.let { if (it != 0) Text("Current direction unavailable", color = ink, style = MaterialTheme.typography.bodyMedium) }
        } else {
            val number = String.format(LocalConfiguration.current.locales[0], if (current > 0) "%+.0f" else "%.0f", current / 1000.0)
            RollingNumber("$number mA", MaterialTheme.typography.displayMedium.copy(color = ink), tabular = true)
        }
        sample?.level?.let { LevelBar(it, estimate, ink, tone.accent, Modifier.padding(top = 8.dp)) }
        if (live.currents.count { it != null } >= 2) {
            Trend(live.currents, "Current over the last 60 seconds", tone.accent, Modifier.padding(top = 8.dp))
            Text("Last 60 seconds", color = ink, style = MaterialTheme.typography.labelMedium)
        }
    }
    Tiles(
        (if (hot) "Very hot" else "Temperature") to temperature.text(settings.temperature),
        "Voltage" to (sample?.voltageMv?.let { unit(it / 1000.0, "V", 2) } ?: UNAVAILABLE),
        "Power source" to (plug(sample?.plug) ?: UNAVAILABLE),
        "Health" to (health(reading?.health) ?: UNAVAILABLE),
        "Cycle count" to (reading?.cycleCount?.toString() ?: UNAVAILABLE),
        alert = if (hot) "Very hot" else null, rolling = true,
    )
    FamilyGroup(null, listOf(
        { pos -> FamilyRow(pos, "Drain between charges", "How fast the battery empties", leading = { EntryIcon(Glyph.TIMER) }, onClick = drain) },
        { pos -> FamilyRow(pos, "Battery settings", "Charging optimization", leading = { EntryIcon(Glyph.OPEN_IN_NEW) }, onClick = systemBattery) },
    ), Modifier.padding(top = 8.dp))
}

@Composable
internal fun ColumnScope.ChargingPage(history: History, settings: BatterySettings, open: (Long) -> Unit, chargers: () -> Unit) {
    if (history.entries.isEmpty()) {
        EmptyState(Glyph.BATTERY_CHARGING_FULL, "No charging sessions", "Connect a charger and Battery records the charge.")
        return
    }
    val days = history.entries.groupBy { day(it.row.startedAt) }.entries.toList()
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
        item {
            FamilyRow(RowPlace.Alone, "Charger check", history.chargers.firstOrNull()?.let { "Best: ${it.name}, ${unit(it.medianPeakWatts, "W")} median peak" } ?: "Rank chargers by median peak power",
                Modifier.padding(top = 8.dp), leading = { AccentDisc(Glyph.BOLT, Accent.BATTERY) }, onClick = chargers)
        }
        days.forEach { (date, entries) ->
            item(key = "day-$date") { GroupTitle(dayTitle(date), Modifier.padding(top = 8.dp)) }
            entries.forEachIndexed { index, entry ->
                item(key = entry.row.id) {
                    val row = entry.row
                    val summary = listOfNotNull(
                        time(row.startedAt), row.endedAt?.let { duration(it - row.startedAt) } ?: "Charging",
                        entry.stats?.peakWatts?.let { "${unit(it, "W")} peak" },
                    ).joinToString(" · ")
                    FamilyRow(RowPlace(index == 0, index == entries.lastIndex), entry.charger ?: plug(row.plug) ?: "Charge", summary,
                        leading = { LevelChange(row.startLevel, row.endLevel) }, onClick = { open(row.id) })
                }
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
internal fun ColumnScope.SessionPage(entry: HistoryEntry?, points: List<Sample>, settings: BatterySettings, name: () -> Unit) {
    if (entry == null) {
        EmptyState(Glyph.HISTORY, "Session unavailable", "This session is no longer in the history.")
        return
    }
    val row = entry.row
    val cs = MaterialTheme.colorScheme
    val good = Status.good()
    HeroCard(container = good.paper) {
        Text(listOfNotNull(date(row.startedAt), row.endedAt?.let { duration(it - row.startedAt) }).joinToString(" · "),
            style = MaterialTheme.typography.titleMedium, color = good.ink)
        Text("${level(row.startLevel)} to ${level(row.endLevel)}", style = MaterialTheme.typography.displayMedium, color = good.ink)
        Text(listOfNotNull(entry.charger, plug(row.plug)).distinct().joinToString(" · "), style = MaterialTheme.typography.bodyLarge, color = good.ink)
    }
    val peak = entry.stats?.peakTemperatureC
    val hot = (peak ?: 0.0) >= 40.0
    Tiles(
        "Energy" to (entry.stats?.energyWh?.let { unit(it, "Wh") } ?: UNAVAILABLE),
        "Peak power" to (entry.stats?.peakWatts?.let { unit(it, "W") } ?: UNAVAILABLE),
        "Average power" to (entry.stats?.average()?.let { unit(it, "W") } ?: UNAVAILABLE),
        (if (hot) "Very hot peak" else "Peak temperature") to peak.text(settings.temperature),
        alert = if (hot) "Very hot peak" else null,
    )
    val times = points.firstOrNull()?.timeMs?.let(::time) to points.lastOrNull()?.timeMs?.let(::time)
    Plot("Power", points.map { it.watts }, times, "W")
    Plot("Battery level", points.map { it.level?.toDouble() }, times, "%", 0)
    Plot("Temperature", points.map { it.temperatureC }, times, if (settings.temperature == TemperatureUnit.CELSIUS) "°C" else "°F",
        convert = { if (settings.temperature == TemperatureUnit.CELSIUS) it else it * 1.8 + 32 })
    FamilyGroup(null, listOf { pos ->
        FamilyRow(pos, "Charger or cable", entry.charger ?: "Add a name", onClick = name)
    }, Modifier.padding(top = 8.dp))
}

@Composable
internal fun ColumnScope.ChargersPage(history: History) {
    val ranks = history.chargers
    if (ranks.isEmpty()) {
        EmptyState(Glyph.BOLT, "No named chargers", "Open a charging session and give its charger or cable a name.")
        return
    }
    FamilyGroup("Ranked by median peak power", ranks.mapIndexed { index, rank ->
        { pos: RowPlace ->
            FamilyRow(pos, rank.name, "${unit(rank.medianPeakWatts, "W")} median peak · ${rank.sessions} ${if (rank.sessions == 1) "session" else "sessions"}",
                leading = { Rank(index + 1) })
        }
    })
}

@Composable
internal fun ColumnScope.HealthPage(history: History, reading: Reading?, settings: BatterySettings, capacity: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val estimate = history.capacity
    if (estimate == null) {
        EmptyState(Glyph.FAVORITE_BORDER, "Capacity estimate unavailable", "Record a charge that adds more than 30 percentage points.")
    } else {
        val percent = settings.designMah?.let { 100 * estimate.medianMah / it }
        HeroCard {
            Text("Estimated health", style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer)
            if (percent != null) {
                RollingNumber(unit(percent, "%", 0), MaterialTheme.typography.displayMedium.copy(color = cs.onPrimaryContainer), tabular = true)
                Text("${unit(estimate.medianMah, "mAh", 0)} of ${settings.designMah} mAh when new · ${wear(percent)}", style = MaterialTheme.typography.bodyLarge, color = cs.onPrimaryContainer)
            } else {
                RollingNumber(unit(estimate.medianMah, "mAh", 0), MaterialTheme.typography.displayMedium.copy(color = cs.onPrimaryContainer), tabular = true)
                Text("Enter the design capacity to see health in percent", style = MaterialTheme.typography.bodyLarge, color = cs.onPrimaryContainer)
            }
        }
        Tiles(
            "Spread (mAh)" to "${unit(estimate.minMah, "", 0).trim()} to ${unit(estimate.maxMah, "", 0).trim()}",
            "Cycle count" to (reading?.cycleCount?.toString() ?: UNAVAILABLE),
        )
        Plot("Capacity trend", history.capacityTimeline, null, "mAh", 0)
    }
    Tiles(
        "Status" to (health(reading?.health) ?: UNAVAILABLE),
        "Charged above 90%" to "${history.sessionsAbove90} ${if (history.sessionsAbove90 == 1) "time" else "times"}",
        "Hotter than 40 °C" to "${history.hotSessions} ${if (history.hotSessions == 1) "time" else "times"}",
    )
    FamilyGroup(null, listOf { pos ->
        FamilyRow(pos, "Design capacity", settings.designMah?.let { "$it mAh" } ?: "Set manually", onClick = capacity)
    }, Modifier.padding(top = 8.dp))
    Text("Android does not give apps the system state of health, the manufacture date or the first use date on this phone.",
        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
internal fun ColumnScope.DrainPage(history: History, split: ScreenDrain?, systemBattery: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val gaps = history.drains
    if (gaps.isEmpty()) {
        EmptyState(Glyph.TIMER, "No drain intervals yet", "Battery needs two recorded charges to measure the drain between them.")
    } else {
        val (when_, latest) = gaps.first()
        HeroCard {
            Text("Latest drain", style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer)
            Text(unit(latest.percentPerHour, "% per hour"), style = MaterialTheme.typography.displayMedium, color = cs.onPrimaryContainer)
            Text(listOfNotNull(date(when_), latest.averageMa?.let { unit(it, "mA") + " average" }).joinToString(" · "), style = MaterialTheme.typography.bodyLarge, color = cs.onPrimaryContainer)
        }
        if (split != null && gaps.any { it.first == split.chargingStartedAt }) {
            val on = split.on?.format()
            val off = split.off?.format()
            if (on != null || off != null) Tiles("Screen on" to (on ?: UNAVAILABLE), "Screen off" to (off ?: UNAVAILABLE))
        }
        FamilyGroup("Between charges", gaps.map { (time, drain) ->
            { pos: RowPlace -> FamilyRow(pos, date(time), drain.format()) }
        })
    }
    FamilyGroup(null, listOf { pos ->
        FamilyRow(pos, "System battery usage", "See usage by app in Android Settings", leading = { EntryIcon(Glyph.OPEN_IN_NEW) }, onClick = systemBattery)
    }, Modifier.padding(top = 8.dp))
}

private fun Drain.format() =
    listOfNotNull(unit(percentPerHour, "% per hour"), averageMa?.let { unit(it, "mA") }).joinToString(" · ")

@Composable
internal fun ColumnScope.SettingsPage(settings: BatterySettings, go: (Page) -> Unit, export: () -> Unit, systemBattery: () -> Unit, setHotWarning: (Boolean) -> Unit = {}) {
    FamilyGroup("Display and history", listOf(
        { pos -> FamilyRow(pos, "Design capacity", settings.designMah?.let { "$it mAh" } ?: "Set manually", onClick = { go(Page.CAPACITY) }) },
        { pos -> FamilyRow(pos, "Temperature unit", settings.temperature.title(), onClick = { go(Page.TEMPERATURE) }) },
        { pos -> FamilyRow(pos, "Keep history", settings.retention.title(), onClick = { go(Page.RETENTION) }) },
        { pos -> FamilyRow(pos, "Export history", "CSV file", onClick = export) },
    ))
    FamilyGroup("Charging", listOf(
        { pos -> FamilyRow(pos, "Charge notification", settings.notificationLevel?.let { "Notify at $it%" } ?: "Off",
            onClick = { go(Page.NOTIFICATION) }) },
        { pos -> SwitchRow(pos, "Hot battery warning", "Notify once per charge when the battery gets hot", settings.hotWarning, onChange = setHotWarning) },
        { pos -> FamilyRow(pos, "Battery settings", "Charging optimization", onClick = systemBattery) },
    ), Modifier.padding(top = 8.dp))
}

@Composable
internal fun ColumnScope.InputPage(
    label: String, initial: String, limit: Int, numeric: Boolean = false, valid: (String) -> Boolean = { true },
    clearLabel: String? = null, save: (String) -> Unit,
) {
    var value by rememberSaveable(initial) { mutableStateOf(initial) }
    OutlinedTextField(value, { next -> if (next.length <= limit && (!numeric || next.all(Char::isDigit))) value = next },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        isError = !valid(value))
    Button(onClick = { save(value.trim()) }, enabled = valid(value) && (value.isNotBlank() || clearLabel == null),
        shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 8.dp)) { Text("Save") }
    if (clearLabel != null && initial.isNotBlank()) TextButton(onClick = { save("") }, shapes = ButtonDefaults.shapes()) { Text(clearLabel) }
}

/** Facts in tiles, two to a row; an odd last one takes the whole row. A tile named in [alert] turns to the error container. */
@Composable
private fun Tiles(vararg facts: Pair<String, String>, alert: String? = null, rolling: Boolean = false) {
    val gap = UiTokens.rowGap
    val rows = facts.toList().chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        rows.forEachIndexed { r, pair ->
            val top = if (r == 0) UiTokens.outerCorner else UiTokens.innerCorner
            val bottom = if (r == rows.lastIndex) UiTokens.outerCorner else UiTokens.innerCorner
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(gap)) {
                pair.forEachIndexed { c, (label, value) ->
                    val full = pair.size == 1
                    val right = c == 1 || full
                    val shape = RoundedCornerShape(
                        topStart = if (c == 0) top else UiTokens.innerCorner,
                        topEnd = if (right) top else UiTokens.innerCorner,
                        bottomEnd = if (right) bottom else UiTokens.innerCorner,
                        bottomStart = if (c == 0) bottom else UiTokens.innerCorner,
                    )
                    StatTile(label, value, Modifier.weight(1f).fillMaxSize(), alert = label == alert, rolling = rolling, shape = shape)
                }
            }
        }
    }
}

@Composable
private fun LevelBar(level: Int, note: String?, ink: Color, fill: Color, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("$level%", style = MaterialTheme.typography.titleLarge, color = ink)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = ink)
        }
        val still = LocalPowerSave.current
        val shown by animateFloatAsState(level.coerceIn(0, 100) / 100f, if (still) snap() else MaterialTheme.motionScheme.defaultSpatialSpec(), label = "Level")
        val color by animateColorAsState(fill, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Level tone")
        Box(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(ink.copy(alpha = 0.16f))
            .semantics { contentDescription = "Battery level $level percent" }) {
            Box(Modifier.fillMaxWidth(shown).height(12.dp).clip(CircleShape).background(color))
        }
    }
}

@Composable
private fun LevelChange(from: Int?, to: Int?) {
    Column(Modifier.width(68.dp), horizontalAlignment = Alignment.Start) {
        Text(level(to), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text("from ${level(from)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
private fun Plot(title: String, values: List<Double?>, times: Pair<String?, String?>?, suffix: String, decimals: Int = 1, convert: (Double) -> Double = { it }) {
    val present = values.filterNotNull().map(convert)
    if (present.size < 2) return
    Surface(color = Surfaces.card, shape = RoundedCornerShape(UiTokens.outerCorner)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text("${unit(present.min(), "", decimals).trim()} to ${unit(present.max(), suffix, decimals)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Trend(values.map { it?.let(convert) }, title, MaterialTheme.colorScheme.primary, Modifier.padding(top = 8.dp), fill = true, reveal = true)
            if (times?.first != null && times.second != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(times.first!!, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(times.second!!, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Trend(values: List<Double?>, label: String, line: Color, modifier: Modifier = Modifier, fill: Boolean = false, reveal: Boolean = false) {
    // A chart opens left to right once, when it first appears; a live one never replays and Battery Saver skips it.
    val still = LocalPowerSave.current
    val wipe = remember { Animatable(if (reveal && !still) 0f else 1f) }
    LaunchedEffect(Unit) { if (wipe.value < 1f) wipe.animateTo(1f, tween(650, easing = androidx.compose.animation.core.CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))) }
    val present = values.filterNotNull()
    val high = present.maxOrNull() ?: return
    val low = present.minOrNull() ?: return
    val range = high - low
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = label }) {
        val pad = 4.dp.toPx()
        fun point(index: Int, value: Double) = Offset(
            size.width * index / values.lastIndex.coerceAtLeast(1),
            if (range == 0.0) size.height / 2 else size.height - pad - (size.height - 2 * pad) * ((value - low) / range).toFloat(),
        )
        val ink = if (fill) grid else line.copy(alpha = 0.3f)
        for (g in listOf(pad, size.height / 2, size.height - pad)) drawLine(ink, Offset(0f, g), Offset(size.width, g), 1.dp.toPx())
        clipRect(right = size.width * wipe.value) {
        val path = Path()
        var started = false
        var last: Offset? = null
        values.forEachIndexed { index, value ->
            if (value == null) return@forEachIndexed
            val p = point(index, value)
            if (!started) { path.moveTo(p.x, p.y); started = true } else path.lineTo(p.x, p.y)
            last = p
        }
        if (fill) {
            val area = Path().apply { addPath(path); lineTo(last!!.x, size.height); lineTo(0f, size.height); close() }
            drawPath(area, line.copy(alpha = 0.12f))
        }
        drawPath(path, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        last?.let { drawCircle(line, 5.dp.toPx(), it) }
        }
    }
}

private fun ua.olex.battery.data.SessionStats.average(): Double? =
    sampledMs?.takeIf { it > 0 }?.let { duration -> energyWh?.times(3_600_000)?.div(duration) }

private fun wear(percent: Double): String = when {
    percent >= 90 -> "excellent"
    percent >= 80 -> "good"
    else -> "worn"
}

private fun level(value: Int?): String = value?.let { "$it%" } ?: UNAVAILABLE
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

private fun unit(value: Double, suffix: String, decimals: Int = 1): String =
    String.format(Locale.getDefault(), "%.${decimals}f %s", value, suffix)

private fun duration(ms: Long): String {
    val minutes = (ms.coerceAtLeast(0) + 59_999) / 60_000
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}

private fun date(ms: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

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
