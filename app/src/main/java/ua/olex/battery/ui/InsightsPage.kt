package ua.olex.battery.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.olex.battery.data.TemperatureUnit
import ua.olex.battery.model.BandReport
import ua.olex.battery.model.BatteryReport
import ua.olex.battery.model.ChargeBand
import ua.olex.battery.model.Week
import ua.olex.family.ButtonKind
import ua.olex.family.FamilyBar
import ua.olex.family.FamilyBars
import ua.olex.family.FamilyBrief
import java.time.format.DateTimeFormatter
import java.util.Locale
import ua.olex.family.FamilyButton
import ua.olex.family.FamilyChip
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.GroupTitle
import ua.olex.family.Symbol

private fun ChargeBand.label() = "$start% to $end%"
private fun Double.rate() = unit(this, "% per hour")
private fun Week.overview() = if (charges == 0) "No completed charges"
    else "${countSessions(charges)} · ${duration(connectedMs)} connected"
private fun Week.usage() = rate?.let { "${it.rate()} across ${duration(unpluggedMs)} off the charger" }

internal fun BatteryReport.facts(selected: BandReport, temperature: TemperatureUnit) = buildList {
    val range = selected.band.label()
    if (week.charges > 0) add("In the last 7 days, you finished ${countSessions(week.charges)} with ${duration(week.connectedMs)} connected.")
    week.rate?.let {
        add("Your battery lost ${it.rate()} over ${duration(week.unpluggedMs)} off the charger in the last 7 days.")
        if (week.intervals >= 3 && previous.intervals >= 3 && previous.rate != null) {
            val before = requireNotNull(previous.rate)
            val change = when {
                it >= before * 1.2 && it - before >= .5 -> "faster"
                before >= it * 1.2 && before - it >= .5 -> "more slowly"
                else -> null
            }
            if (change != null) add("Your battery drained $change this week, averaging ${it.rate()} compared with ${before.rate()} last week.")
        }
    }
    drain?.let {
        if (it.high) add("During your last comparable break, your battery lost ${it.latest.rate.rate()}, above your usual ${it.usual.rate()}.")
    }
    selected.speed?.let {
        val elapsed = duration(it.latest.measurement.elapsedMs)
        val comparison = if (it.slow) "slower than usual at $elapsed" else elapsed
        add("${plug(it.latest.source)} charging from $range was $comparison. Your median was ${duration(it.usualMs)}.")
    }
    selected.heat?.let {
        val summary = if (it.warmer) "Wireless charging ran warmer" else "Median peak temperatures"
        add("$summary from $range. Wireless reached ${it.wirelessC.text(temperature)} and wired reached ${it.wiredC.text(temperature)}.")
    }
}

@Composable
internal fun ColumnScope.InsightsPage(report: BatteryReport, temperature: TemperatureUnit) {
    val choices = report.bands.filter { it.passages.isNotEmpty() }
    var selected by rememberSaveable { mutableStateOf<ChargeBand?>(null) }
    val comparison = choices.find { it.band == selected } ?: report.preferred
    val facts = remember(report, comparison, temperature) { report.facts(comparison, temperature) }
    if (facts.size >= 2) key(facts) { SummaryCard(facts) }
    GroupTitle("Weekly report")
    if (report.week.charges == 0 && report.previous.charges == 0 && choices.isEmpty() && report.week.rate == null && report.previous.rate == null && report.drain == null) {
        FamilyBrief(heading = { Text("Your first report", style = MaterialTheme.typography.titleMedium) }) {
            Text("Connect a charger and use your phone as usual. After you unplug, you’ll see the first session here.",
                style = MaterialTheme.typography.bodyMedium)
            Text("Battery compares speed, heat and drain as you charge. Your history stays on this phone.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    if (report.week.charges > 0) DailyChart(report)
    FamilyGroup(null, listOf(
        { pos -> FamilyRow(pos, "Last 7 days", listOfNotNull(report.week.overview(), report.week.usage()).joinToString("\n")) },
        { pos -> FamilyRow(pos, "Previous 7 days", listOfNotNull(report.previous.overview(), report.previous.usage()).joinToString("\n")) },
    ))
    val check = report.drain
    FamilyGroup("Drain between charges", listOf(
        { pos ->
            if (check == null) FamilyRow(pos, "Learning your routine",
                "Compare after 4 similar breaks of 1 to 48 hours off the charger.")
            else FamilyRow(pos, if (check.high) "Higher drain than usual" else "Latest comparable drain",
                "${check.latest.rate.rate()} over ${duration(check.latest.elapsedMs)} · ${date(check.latest.ended)}\n" +
                    "Median of ${check.count} similar breaks · ${check.usual.rate()}")
        },
    ))
    GroupTitle("Compare charges")
    if (choices.isEmpty()) {
        Note("Record a continuous charge across two marks at 20%, 40%, 60% or 80% to compare speed and heat.")
        return
    }
    if (choices.size > 1) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            choices.forEach { option ->
                FamilyChip(option.band.label(), option.band == comparison.band, { selected = option.band })
            }
        }
    } else Note(comparison.band.label())
    val speed = comparison.speed
    val heat = comparison.heat
    FamilyGroup(null, listOf(
        { pos ->
            if (speed == null) FamilyRow(pos, "Charging speed", "Needs 4 charges with the same power source in this range.")
            else FamilyRow(pos, if (speed.slow) "Charging took longer than usual" else "Charging speed",
                "${plug(speed.latest.source)} · ${duration(speed.latest.measurement.elapsedMs)} last time\n" +
                    "Median of ${countSessions(speed.count)} · ${duration(speed.usualMs)}")
        },
        { pos ->
            if (heat == null) FamilyRow(pos, "Wireless charging heat", "Needs 3 wired and 3 wireless charges with temperature readings in this range.")
            else FamilyRow(pos, if (heat.warmer) "Wireless charging ran warmer" else "Median peak temperature",
                "Wireless · ${heat.wirelessC.text(temperature)} over ${countSessions(heat.wirelessCount)}\n" +
                    "Wired · ${heat.wiredC.text(temperature)} over ${countSessions(heat.wiredCount)}")
        },
    ))
    val passages = comparison.passages
    var expanded by rememberSaveable(comparison.band) { mutableStateOf(false) }
    val visible = if (expanded) passages else passages.take(3)
    FamilyGroup("From ${comparison.band.label()}", visible.map { entry ->
        { pos ->
            val reading = entry.measurement
            FamilyRow(pos, "${plug(entry.source)} · ${duration(reading.elapsedMs)}",
                listOfNotNull(date(entry.start), reading.peakC?.let { "Peak ${it.text(temperature)}" }).joinToString(" · "))
        }
    })
    if (passages.size > 3) FamilyButton(if (expanded) "Show fewer" else "See all ${passages.size} sessions",
        { expanded = !expanded }, kind = ButtonKind.TEXT)
    Note("Only uninterrupted ranges from the last 40 completed sessions count. Temperature also depends on your surroundings and how you use your phone.")
}

@Composable
private fun DailyChart(report: BatteryReport) {
    val days = report.days
    val peak = days.maxOf { it.connectedMs }.coerceAtLeast(1L)
    val date = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)
    val weekday = DateTimeFormatter.ofPattern("EEEEE", Locale.ENGLISH)
    var index by rememberSaveable(days.first().day) { mutableIntStateOf(days.indexOfLast { it.charges > 0 }.coerceAtLeast(0)) }
    val chosen = days[index]
    val bars = days.map { day ->
        FamilyBar(day.day.format(weekday),
            "${day.day.format(date)}, ${countSessions(day.charges)}, ${duration(day.connectedMs)} connected",
            day.connectedMs.toFloat() / peak)
    }
    FamilyBrief(heading = {
        Text("Time connected by unplug date", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }) {
        FamilyBars(bars, index, { index = it })
        val reading = if (chosen.charges == 0) "No completed charges" else "${duration(chosen.connectedMs)} · ${countSessions(chosen.charges)}"
        Text("${chosen.day.format(date)} · $reading", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun SummaryCard(
    facts: List<String>,
    request: suspend (android.content.Context, List<String>, Boolean, suspend (Brief) -> Unit) -> Brief = ::summarize,
) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var brief by remember { mutableStateOf<Brief>(Brief.Idle) }
    var job by remember { mutableStateOf<Job?>(null) }
    val current = brief
    val active = current == Brief.Checking || current == Brief.Summarizing || current == Brief.Downloading
    fun cancel() {
        job?.cancel()
        job = null
        if (brief !is Brief.Summary) brief = Brief.Idle
    }
    LifecycleResumeEffect(Unit) { onPauseOrDispose { cancel() } }
    fun start(download: Boolean) {
        if (job?.isActive == true || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        brief = Brief.Checking
        job = scope.launch {
            brief = request(context, facts, download) { state -> withContext(Dispatchers.Main) { brief = state } }
        }
    }
    FamilyBrief(heading = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Symbol(Glyph.AUTO_AWESOME, size = 18.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val title = when (current) {
                Brief.Checking -> "Checking Gemini Nano"
                Brief.Downloading -> "Downloading Gemini Nano"
                Brief.Summarizing -> "Preparing your summary"
                else -> "Battery summary"
            }
            Text(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, loading = active) {
        when (current) {
            is Brief.Summary -> {
                for (line in current.lines) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("•")
                    Text(line, style = MaterialTheme.typography.bodyLarge)
                }
                Text("AI summary by Gemini Nano · On device", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Brief.DownloadOffer -> {
                Text("Android needs to download Gemini Nano first. This may use mobile data.")
                FamilyButton("Download and summarize", { start(true) })
            }
            Brief.Idle, is Brief.Unavailable -> {
                Text(if (current is Brief.Unavailable) current.reason else "Request a private summary with Gemini Nano on this phone.",
                    style = MaterialTheme.typography.bodyMedium)
                FamilyButton(if (current == Brief.Idle) "Explain my battery usage" else "Try again", { start(false) })
            }
            else -> FamilyButton(if (current == Brief.Downloading) "Stop waiting" else "Cancel", { cancel() }, kind = ButtonKind.TEXT)
        }
    }
}
