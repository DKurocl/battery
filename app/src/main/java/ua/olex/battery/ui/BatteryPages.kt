package ua.olex.battery.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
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

private const val UNAVAILABLE = "Not available"

@Composable
internal fun NowPage(live: Live, settings: BatterySettings, systemBattery: () -> Unit) {
    val reading = live.reading
    val sample = reading?.sample
    val current = sample?.currentUa
    val state = when (sample?.state) {
        BatteryState.CHARGING -> "Charging"
        BatteryState.DISCHARGING -> "Discharging"
        BatteryState.FULL -> "Fully charged"
        BatteryState.IDLE -> "Not charging"
        else -> "Battery status unavailable"
    }
    Sheet {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val ink = MaterialTheme.colorScheme.onPrimaryContainer
                if (current == null) {
                    Text(UNAVAILABLE, style = MaterialTheme.typography.headlineMedium, color = ink)
                    sample?.rawCurrentUa?.let {
                        if (it != 0) Text("Current direction unavailable", color = ink)
                    }
                } else {
                    val number = String.format(LocalConfiguration.current.locales[0], if (current > 0) "%+.0f" else "%.0f", current / 1000.0)
                    RollingNumber("$number mA", MaterialTheme.typography.displaySmall.copy(color = ink))
                }
                val watts = sample?.watts?.let { unit(abs(it), "W") }
                Text(listOfNotNull(state, watts).joinToString(" · "), color = ink, style = MaterialTheme.typography.titleMedium)
                if (live.currents.count { it != null } >= 2) {
                    Trend(live.currents, "Current over the last 60 seconds", primary = ink)
                    Text("Last 60 seconds", color = ink, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        val estimate = live.fullInMs?.let { if (it == 0L) "Fully charged" else "${duration(it)} to full" }
            ?: live.emptyInMs?.let { "${duration(it)} remaining" }
        val temperature = sample?.temperatureC
        val hot = (temperature ?: 0.0) >= 40.0 || reading?.health == Health.OVERHEAT
        Metrics(listOf(
            "Battery level" to listOfNotNull(level(sample?.level), estimate).joinToString(" · "),
            "Temperature" to if (hot) "Very hot · ${temperature.text(settings.temperature)}" else temperature.text(settings.temperature),
            "Voltage" to sample?.voltageMv?.let { unit(it / 1000.0, "V", 2) },
            "Power source" to plug(sample?.plug),
            "Health" to health(reading?.health),
            "Cycle count" to reading?.cycleCount?.toString(),
        ), alert = if (hot) "Temperature" else null)
        FamilyRow(RowPlace.Alone, "Battery settings", "Charging optimization", onClick = systemBattery)
    }
}

@Composable
internal fun ChargingPage(history: History, settings: BatterySettings, open: (Long) -> Unit, chargers: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
        item {
            FamilyRow(RowPlace.Alone, "Charger check", "Rank chargers by median peak power",
                Modifier.padding(top = 8.dp, bottom = 14.dp), leading = { AccentDisc(Glyph.ENERGY, Accent.BATTERY) }, onClick = chargers)
        }
        if (history.entries.isEmpty()) {
            item { EmptyState("No charging sessions", "Connect a charger to start recording.") }
        } else {
            item { GroupTitle("Charge history") }
            items(history.entries, key = { it.row.id }) { entry ->
                val row = entry.row
                val end = row.endedAt
                val description = listOfNotNull(
                    date(row.startedAt), end?.let { duration(it - row.startedAt) } ?: "Charging",
                    entry.stats?.energyWh?.let { unit(it, "Wh") }, entry.stats?.peakWatts?.let { "${unit(it, "W")} peak" },
                    entry.stats?.average()?.let { "${unit(it, "W")} average" },
                    entry.stats?.peakTemperatureC?.text(settings.temperature), entry.charger ?: plug(row.plug),
                ).joinToString(" · ")
                FamilyRow(RowPlace.Alone, "${level(row.startLevel)} to ${level(row.endLevel)}", description,
                    onClick = { open(row.id) })
            }
        }
    }
}

@Composable
internal fun SessionPage(entry: HistoryEntry?, points: List<Sample>, settings: BatterySettings, name: () -> Unit) = Sheet {
    if (entry == null) {
        EmptyState("Session unavailable", "This session is no longer in the history.")
    } else {
        val row = entry.row
        Metrics(listOf(
            "Battery level" to "${level(row.startLevel)} to ${level(row.endLevel)}",
            "Duration" to row.endedAt?.let { duration(it - row.startedAt) },
            "Energy" to entry.stats?.energyWh?.let { unit(it, "Wh") },
            "Peak power" to entry.stats?.peakWatts?.let { unit(it, "W") },
            "Average power" to entry.stats?.average()?.let { unit(it, "W") },
            "Peak temperature" to entry.stats?.peakTemperatureC?.text(settings.temperature),
            "Power source" to plug(row.plug),
        ))
        Plot("Power", points.map { it.watts })
        Plot("Battery level", points.map { it.level?.toDouble() })
        Plot("Temperature", points.map { it.temperatureC })
        FamilyRow(RowPlace.Alone, "Charger or cable", entry.charger ?: "Add a name", onClick = name)
    }
}

@Composable
internal fun ChargersPage(history: History) = Sheet {
    val ranks = history.chargers
    if (ranks.isEmpty()) EmptyState("No named chargers", "Open a charging session and give its charger or cable a name.")
    else Metrics(ranks.map { it.name to "${unit(it.medianPeakWatts, "W")} median peak · ${it.sessions} sessions" })
}

@Composable
internal fun HealthPage(history: History, reading: Reading?, settings: BatterySettings, capacity: () -> Unit) = Sheet {
    val estimate = history.capacity
    if (estimate == null) EmptyState("Capacity estimate unavailable", "Record a charge that adds more than 30 percentage points.")
    else {
        val percent = settings.designMah?.let { unit(100 * estimate.medianMah / it, "%", 0) }
        Metrics(listOf(
            "Estimated full capacity" to unit(estimate.medianMah, "mAh", 0),
            "Capacity spread" to "${unit(estimate.minMah, "mAh", 0)} to ${unit(estimate.maxMah, "mAh", 0)}",
            "Estimated health" to percent,
        ))
        Plot("Capacity trend", history.capacityTimeline)
    }
    Metrics(listOf(
        "Cycle count" to reading?.cycleCount?.toString(),
        "Battery health status" to health(reading?.health),
        "System state of health" to null,
        "Manufacture date" to null,
        "First use date" to null,
        "Sessions above 90%" to history.sessionsAbove90.toString(),
        "Sessions above 40 °C" to history.hotSessions.toString(),
    ))
    FamilyRow(RowPlace.Alone, "Design capacity", settings.designMah?.let { "$it mAh" } ?: "Set manually", onClick = capacity)
}

@Composable
internal fun DrainPage(history: History, split: ScreenDrain?, systemBattery: () -> Unit) = Sheet {
    val gaps = history.drains
    if (gaps.isEmpty()) EmptyState("No drain intervals", "Battery needs two recorded charging sessions to calculate drain.")
    else {
        if (split != null && gaps.any { it.first == split.chargingStartedAt }) {
            val rows = listOfNotNull(split.on?.let { "Screen on" to it.format() }, split.off?.let { "Screen off" to it.format() })
            if (rows.isNotEmpty()) {
                GroupTitle("Latest observed interval")
                Metrics(rows)
            }
        }
        Metrics(gaps.map { (time, drain) -> date(time) to drain.format() })
    }
    FamilyRow(RowPlace.Alone, "System battery usage", "See usage by app in Android Settings", onClick = systemBattery)
}

private fun Drain.format() =
    listOfNotNull(unit(percentPerHour, "% per hour"), averageMa?.let { unit(it, "mA") }).joinToString(" · ")

@Composable
internal fun SettingsPage(settings: BatterySettings, go: (Page) -> Unit, export: () -> Unit, systemBattery: () -> Unit) = Sheet {
    FamilyGroup("Display and history", listOf(
        { pos -> FamilyRow(pos, "Design capacity", settings.designMah?.let { "$it mAh" } ?: "Set manually", onClick = { go(Page.CAPACITY) }) },
        { pos -> FamilyRow(pos, "Temperature unit", settings.temperature.title(), onClick = { go(Page.TEMPERATURE) }) },
        { pos -> FamilyRow(pos, "Keep history", settings.retention.title(), onClick = { go(Page.RETENTION) }) },
        { pos -> FamilyRow(pos, "Export history", "CSV file", onClick = export) },
    ))
    FamilyGroup("Charging", listOf(
        { pos -> FamilyRow(pos, "Charge notification", settings.notificationLevel?.let { "Notify at $it%" } ?: "Off",
            onClick = { go(Page.NOTIFICATION) }) },
        { pos -> FamilyRow(pos, "Battery settings", "Charging optimization", onClick = systemBattery) },
    ))
}

@Composable
internal fun PreferencePage(
    page: Page, settings: BatterySettings, back: () -> Unit,
    temperature: (TemperatureUnit) -> Unit, retention: (Retention) -> Unit,
) = Sheet {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
        val values = if (page == Page.TEMPERATURE) TemperatureUnit.entries.map { it.title() }
            else Retention.entries.map { it.title() }
        val selected = if (page == Page.TEMPERATURE) settings.temperature.ordinal else settings.retention.ordinal
        val haptics = rememberHaptics()
        values.forEachIndexed { index, label ->
            FamilyRow(RowPlace(index == 0, index == values.lastIndex), label, null, selected = index == selected,
                leading = { RadioButton(index == selected, onClick = null) }) {
                if (index != selected) {
                    haptics.tick()
                    if (page == Page.TEMPERATURE) temperature(TemperatureUnit.entries[index])
                    else retention(Retention.entries[index])
                }
                back()
            }
        }
    }
}

@Composable
internal fun InputPage(
    label: String, initial: String, limit: Int, numeric: Boolean = false, valid: (String) -> Boolean = { true },
    clearLabel: String? = null, save: (String) -> Unit,
) = Sheet {
    var value by rememberSaveable(initial) { mutableStateOf(initial) }
    OutlinedTextField(value, { next -> if (next.length <= limit && (!numeric || next.all(Char::isDigit))) value = next },
        modifier = Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        isError = !valid(value))
    Button(onClick = { save(value.trim()) }, enabled = valid(value) && (value.isNotBlank() || clearLabel == null)) { Text("Save") }
    if (clearLabel != null && initial.isNotBlank()) TextButton(onClick = { save("") }) { Text(clearLabel) }
}

@Composable
private fun Sheet(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

@Composable
private fun EmptyState(title: String, body: String) {
    FamilyRow(RowPlace.Alone, title, body)
}

@Composable
private fun Metrics(rows: List<Pair<String, String?>>, alert: String? = null) {
    FamilyGroup(null, rows.map { (title, body) ->
        { position -> FamilyRow(position, title, body ?: UNAVAILABLE, danger = title == alert) }
    })
}

@Composable
private fun Plot(title: String, values: List<Double?>) {
    if (values.count { it != null } < 2) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Trend(values, title)
        }
    }
}

@Composable
private fun Trend(values: List<Double?>, label: String, primary: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    val present = values.filterNotNull()
    val high = present.maxOrNull() ?: return
    val low = present.minOrNull() ?: return
    val range = high - low
    Canvas(Modifier.fillMaxWidth().height(84.dp).semantics { contentDescription = label }) {
        fun point(index: Int, value: Double) = Offset(
            size.width * index / values.lastIndex,
            if (range == 0.0) size.height / 2 else size.height - 3.dp.toPx() -
                (size.height - 6.dp.toPx()) * ((value - low) / range).toFloat(),
        )
        for (index in 1..values.lastIndex) {
            val previous = values[index - 1] ?: continue
            val current = values[index] ?: continue
            drawLine(primary, point(index - 1, previous), point(index, current), 3.dp.toPx(), StrokeCap.Round)
        }
    }
}

private fun ua.olex.battery.data.SessionStats.average(): Double? =
    sampledMs?.takeIf { it > 0 }?.let { duration -> energyWh?.times(3_600_000)?.div(duration) }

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
