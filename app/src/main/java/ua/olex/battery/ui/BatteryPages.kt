@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ua.olex.battery.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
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
import ua.olex.family.EmptyState
import ua.olex.family.EntryIcon
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Accent
import ua.olex.family.AccentDisc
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
        sample?.level?.let { LevelBar(it, estimate, ink, tone.accent, Modifier.padding(top = 8.dp), charging = charging) }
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
                Modifier.padding(top = 8.dp), leading = { EntryIcon(Glyph.BOLT) }, onClick = chargers)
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
        // Health means something, so its colour is fixed: green while the battery keeps 80 % or more, amber below; the wallpaper's tone
        // only while there is no design capacity to judge by.
        val tone = when {
            percent == null -> StatusColors(cs.primaryContainer, cs.onPrimaryContainer, cs.primary, cs.onPrimary)
            percent >= 80 -> Status.good()
            else -> Status.warn()
        }
        HeroCard(container = tone.paper) {
            Text("Estimated health", style = MaterialTheme.typography.titleMedium, color = tone.ink)
            if (percent != null) {
                RollingNumber(unit(percent, "%", 0), MaterialTheme.typography.displayMedium.copy(color = tone.ink), tabular = true)
                Text("${unit(estimate.medianMah, "mAh", 0)} of ${settings.designMah} mAh when new · ${wear(percent)}", style = MaterialTheme.typography.bodyLarge, color = tone.ink)
            } else {
                RollingNumber(unit(estimate.medianMah, "mAh", 0), MaterialTheme.typography.displayMedium.copy(color = tone.ink), tabular = true)
                Text("Set the design capacity to see health in percent", style = MaterialTheme.typography.bodyLarge, color = tone.ink)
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
        { pos -> FamilyRow(pos, "History", "Kept " + settings.retention.title().replaceFirstChar { it.lowercase() } + ", export as CSV",
            leading = { AccentDisc(Glyph.HISTORY, Accent.STORAGE) }, onClick = { go(Page.HISTORY_SETTINGS) }) },
    ))
    FamilyGroup("App", listOf(
        { pos -> FamilyRow(pos, "About", "Version " + appVersion(), leading = { AccentDisc(Glyph.INFO, Accent.SYSTEM) }, onClick = { go(Page.ABOUT) }) },
    ), Modifier.padding(top = 8.dp))
}

@Composable
internal fun ColumnScope.ChargeSettingsPage(settings: BatterySettings, go: (Page) -> Unit, systemBattery: () -> Unit,
    setHotWarning: (Boolean) -> Unit = {}, setLiveCharging: (Boolean) -> Unit = {}) {
    FamilyGroup("While charging", listOf(
        { pos -> SwitchRow(pos, "Charging progress", "A Live Update with the level and the time to full while the phone charges", settings.liveCharging, onChange = setLiveCharging) },
        { pos -> FamilyRow(pos, "Charge alert", settings.notificationLevel?.let { "When the battery reaches $it%" } ?: "Off", onClick = { go(Page.NOTIFICATION) }) },
        { pos -> SwitchRow(pos, "Hot battery warning", "Notify once per charge when the battery gets hot", settings.hotWarning, onChange = setHotWarning) },
    ))
    FamilyGroup(null, listOf { pos ->
        FamilyRow(pos, "Battery settings", "Charging optimization in Android Settings", leading = { EntryIcon(Glyph.OPEN_IN_NEW) }, onClick = systemBattery)
    }, Modifier.padding(top = 8.dp))
}

@Composable
internal fun ColumnScope.UnitsPage(settings: BatterySettings, go: (Page) -> Unit, edit: (Edit) -> Unit) {
    FamilyGroup(null, listOf(
        { pos -> FamilyRow(pos, "Temperature unit", settings.temperature.title(), onClick = { go(Page.TEMPERATURE) }) },
        { pos -> FamilyRow(pos, "Design capacity", settings.designMah?.let { "$it mAh" } ?: "Not set", onClick = { edit(Edit.CAPACITY) }) },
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
    ua.olex.family.HeroCard {
        Text("Battery", style = MaterialTheme.typography.headlineMedium)
        Text("Level, charging, drain and health of this phone's battery.", style = MaterialTheme.typography.bodyLarge)
    }
    FamilyGroup("App information", listOf(
        { pos -> FamilyRow(pos, "Version", appVersion()) },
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
    Text("One notification when the battery reaches this level while it charges.",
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                form.Dismiss({}, {}); form.Confirm({})
            }
        }
    }
}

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
            Text(if (capacity) "The capacity printed for this phone's battery when new, from its specifications. Health compares the estimate with it."
                else "A name for the charger or cable of this session, such as Desk 45 W. Charger check ranks chargers by it.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun LevelBar(level: Int, note: String?, ink: Color, fill: Color, modifier: Modifier = Modifier, charging: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // One text, so at a large font the note wraps after the level instead of squeezing beside it.
        val large = MaterialTheme.typography.titleLarge.toSpanStyle()
        Text(androidx.compose.ui.text.buildAnnotatedString {
            withStyle(large) { append("$level%") }
            if (note != null) append("  $note")
        }, style = MaterialTheme.typography.bodyMedium, color = ink)
        // Material 3 Expressive's own progress bars: wavy while the battery charges (as a seek bar is wavy while music plays), flat
        // otherwise and in Battery Saver. The level moves with Material's progress spec.
        val still = LocalPowerSave.current
        val target = level.coerceIn(0, 100) / 100f
        val moving by animateFloatAsState(target, androidx.compose.material3.ProgressIndicatorDefaults.ProgressAnimationSpec, label = "Level")
        val shown = if (still) target else moving
        val color by animateColorAsState(fill, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Level tone")
        val track = ink.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.surface)
        val bar = Modifier.fillMaxWidth().semantics { contentDescription = "Battery level $level percent" }
        if (charging && !still) androidx.compose.material3.LinearWavyProgressIndicator({ shown }, bar, color = color, trackColor = track)
        else androidx.compose.material3.LinearProgressIndicator({ shown }, bar.height(8.dp), color = color, trackColor = track)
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
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(Unit) { if (wipe.value < 1f) wipe.animateTo(1f, spec) }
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

/** "18.4 W", "4970 mAh"; a percent sign follows the number directly, as Android writes it ("99%", "3.9% per hour"). */
private fun unit(value: Double, suffix: String, decimals: Int = 1): String =
    String.format(Locale.getDefault(), if (suffix.startsWith("%")) "%.${decimals}f%s" else "%.${decimals}f %s", value, suffix).trim()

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
