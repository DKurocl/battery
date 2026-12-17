package ua.olex.battery.model

import kotlin.math.abs
import kotlin.math.roundToLong

enum class BatteryState { CHARGING, DISCHARGING, FULL, IDLE, UNKNOWN }
enum class PlugType { NONE, AC, USB, WIRELESS, DOCK, UNKNOWN }

/** A platform reading. Current follows the charging state when it is known. */
data class Sample(
    val timeMs: Long,
    val level: Int?,
    val counterUah: Long?,
    val currentUa: Int? = null,
    val voltageMv: Int? = null,
    val temperatureC: Double? = null,
    val state: BatteryState = BatteryState.UNKNOWN,
    val plug: PlugType = PlugType.UNKNOWN,
    val rawCurrentUa: Int? = null,
) {
    val watts: Double? get() = powerWatts(currentUa, voltageMv)
}

data class Session(val samples: List<Sample>, val charger: String? = null)

data class Capacity(val medianMah: Double, val minMah: Double, val maxMah: Double, val sessions: Int)
data class ChargerRank(val name: String, val medianPeakWatts: Double, val sessions: Int)
data class Drain(val percentPerHour: Double, val averageMa: Double?)

fun signedCurrent(rawUa: Int?, state: BatteryState): Int? {
    if (rawUa == null || rawUa == Int.MIN_VALUE) return null
    if (rawUa == 0) return 0
    return when (state) {
        BatteryState.CHARGING -> abs(rawUa)
        BatteryState.DISCHARGING -> -abs(rawUa)
        else -> null
    }
}

fun powerWatts(currentUa: Int?, voltageMv: Int?): Double? =
    if (currentUa == null || voltageMv == null || voltageMv <= 0) null
    else currentUa.toDouble() * voltageMv / 1_000_000_000.0

fun Session.peakWatts(): Double? = samples.mapNotNull { it.watts }.filter { it > 0 }.maxOrNull()

fun Session.energyWh(): Double? {
    val intervals = samples.zipWithNext().mapNotNull { (a, b) ->
        val duration = b.timeMs - a.timeMs
        val start = a.watts
        val end = b.watts
        if (start == null || end == null || duration !in 1..60_000 || start < 0 || end < 0) null
        else (start + end) / 2 * duration / HOUR_MS
    }
    return intervals.takeIf { it.isNotEmpty() }?.sum()
}

fun Session.averageWatts(): Double? {
    val intervals = samples.zipWithNext().mapNotNull { (a, b) ->
        val duration = b.timeMs - a.timeMs
        val start = a.watts
        val end = b.watts
        if (start == null || end == null || duration !in 1..60_000 || start < 0 || end < 0) null
        else (start + end) / 2 * duration to duration
    }
    if (intervals.isEmpty()) return null
    return intervals.sumOf { it.first } / intervals.sumOf { it.second }
}

internal fun List<Double>.median(): Double {
    val ordered = sorted()
    return (ordered[(size - 1) / 2] + ordered[size / 2]) / 2
}

private fun Session.capacityMah(): Double? {
    val readings = samples.filter { it.level in 0..100 && it.counterUah != null && it.counterUah > 0 }
    val first = readings.firstOrNull() ?: return null
    val last = readings.last()
    val gain = last.level!! - first.level!!
    if (gain <= 30) return null
    val delta = last.counterUah!! - first.counterUah!!
    if (delta <= 0) return null
    val noise = delta * 0.02
    val invalidStep = readings.zipWithNext().any { (a, b) ->
        val step = b.counterUah!! - a.counterUah!!
        val levelChange = b.level!! - a.level!!
        b.timeMs <= a.timeMs || step < -noise || step > noise + delta.toDouble() * (levelChange.coerceAtLeast(0) + 2) / gain
    }
    return if (invalidStep) null else delta / (gain * 10.0)
}

fun estimateCapacity(sessions: List<Session>): Capacity? {
    val estimates = sessions.sortedByDescending { it.samples.lastOrNull()?.timeMs }
        .asSequence().mapNotNull { it.capacityMah() }.take(10).toList()
    if (estimates.isEmpty()) return null
    return Capacity(estimates.median(), estimates.min(), estimates.max(), estimates.size)
}

fun rankChargers(sessions: List<Session>): List<ChargerRank> = rankChargerPeaks(sessions.mapNotNull {
    val name = it.charger?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
    val peak = it.peakWatts() ?: return@mapNotNull null
    name to peak
})

fun rankChargerPeaks(peaks: List<Pair<String, Double>>): List<ChargerRank> =
    peaks.filter { it.second > 0 }.groupBy({ it.first }, { it.second }).map { (name, values) ->
        ChargerRank(name, values.median(), values.size)
    }.sortedWith(compareByDescending<ChargerRank> { it.medianPeakWatts }.thenBy { it.name })

private const val HOUR_MS = 3_600_000.0
private const val WINDOW_MS = 120_000L
private const val QUARTER_MS = WINDOW_MS / 4

/**
 * A live reading window based on elapsed time. Keep the point just before the cutoff so
 * the rate estimator can interpolate at the exact start of its two-minute window.
 */
class LiveSampleWindow {
    private val samples = ArrayDeque<Sample>()

    fun add(sample: Sample) {
        if (samples.lastOrNull()?.let { it.timeMs >= sample.timeMs } == true) samples.clear()
        samples.addLast(sample)
        val cutoff = sample.timeMs - WINDOW_MS
        while (samples.size > 1 && samples[1].timeMs <= cutoff) {
            samples.removeFirst()
        }
        if (samples.size > 1 && samples[1].timeMs - samples[0].timeMs > QUARTER_MS + 2_000) {
            samples.removeFirst()
        }
    }

    fun readings(): List<Sample> = samples.toList()

    /** One point per elapsed second, with gaps where Android supplied no reading. */
    fun currentTraceMa(): List<Double?> {
        val end = samples.lastOrNull()?.timeMs ?: return emptyList()
        val first = maxOf(samples.first().timeMs, end - 59_999)
        val trace = MutableList<Double?>(((end - first) / 1000).toInt() + 1) { null }
        for (sample in samples) {
            if (sample.timeMs < first) continue
            val secondsAgo = ((end - sample.timeMs) / 1000).toInt()
            trace[trace.lastIndex - secondsAgo] = sample.currentUa?.div(1000.0)
        }
        return trace
    }
}

/**
 * Uses four consecutive 30 s rates. All four must be positive in the requested direction and
 * within 10 percent of the mean to avoid displaying a countdown during a change in charge rate.
 */
private fun stableRate(samples: List<Sample>, state: BatteryState): Double? {
    val end = samples.lastOrNull()?.timeMs ?: return null
    val start = end - WINDOW_MS
    val from = samples.indexOfLast { it.timeMs <= start }
    if (from < 0) return null
    val window = samples.subList(from, samples.size)
    if (window.any { it.state != state || it.counterUah == null || it.counterUah <= 0 }) return null
    val pairs = window.zipWithNext()
    if (pairs.any { (a, b) -> b.timeMs - a.timeMs !in 1..(QUARTER_MS + 2_000) }) return null
    val counters = (0..4).map { index ->
        val time = start + index * QUARTER_MS
        val (left, right) = pairs.firstOrNull { (a, b) -> time in a.timeMs..b.timeMs } ?: return null
        val fraction = (time - left.timeMs).toDouble() / (right.timeMs - left.timeMs)
        left.counterUah!! + (right.counterUah!! - left.counterUah) * fraction
    }
    val direction = if (state == BatteryState.CHARGING) 1 else -1
    val rates = counters.zipWithNext { a, b -> direction * (b - a) / QUARTER_MS }
    val mean = rates.average()
    return mean.takeIf { mean > 0 && rates.all { abs(it - mean) <= mean * 0.10 } }
}

fun timeToFullMs(samples: List<Sample>, capacityMah: Double?): Long? =
    timeToLevelMs(samples, capacityMah, 100)

/** The target is an app alert. It cannot tell us whether Android will pause at 80%. */
fun timeToLevelMs(samples: List<Sample>, capacityMah: Double?, target: Int): Long? {
    if (target !in 1..100) return null
    val latest = samples.lastOrNull() ?: return null
    val level = latest.level?.takeIf { it in 0..100 } ?: return null
    if (latest.state != BatteryState.CHARGING && latest.state != BatteryState.FULL) return null
    if (level >= target) return 0
    val capacity = capacityMah?.takeIf { it.isFinite() && it > 0 } ?: return null
    val rate = stableRate(samples, BatteryState.CHARGING) ?: return null
    return (capacity * 1000 * (target - level) / 100 / rate).roundToLong()
}

/** Use timestamps instead of array indices so a missed sample does not compress the time axis. */
fun nearestReading(times: List<Long>, fraction: Float): Int? {
    if (times.isEmpty() || !fraction.isFinite()) return null
    val target = times.first() + ((times.last() - times.first()) * fraction.coerceIn(0f, 1f).toDouble()).roundToLong()
    val index = times.binarySearch(target)
    if (index >= 0) return index
    val next = -index - 1
    return if (target - times[next - 1] <= times[next] - target) next - 1 else next
}

/** Each range represents a measured run. Never fill a gap or interpolate an unknown sensor value. */
fun measuredRuns(times: List<Long>, values: List<Double?>, maxGapMs: Long): List<IntRange> {
    require(times.size == values.size && maxGapMs > 0)
    val runs = mutableListOf<IntRange>()
    var first = -1
    for (i in values.indices) {
        val valid = values[i]?.isFinite() == true
        if (first >= 0 && (!valid || times[i] - times[i - 1] !in 1..maxGapMs)) {
            runs += first until i
            first = -1
        }
        if (valid && first < 0) first = i
    }
    if (first >= 0) runs += first..values.lastIndex
    return runs
}

fun timeLeftMs(samples: List<Sample>): Long? {
    val counter = samples.lastOrNull()?.counterUah ?: return null
    val rate = stableRate(samples, BatteryState.DISCHARGING) ?: return null
    return (counter / rate).roundToLong()
}

fun drainBetween(start: Sample, end: Sample): Drain? {
    val startLevel = start.level?.takeIf { it in 0..100 } ?: return null
    val endLevel = end.level?.takeIf { it in 0..startLevel } ?: return null
    val elapsed = end.timeMs - start.timeMs
    if (elapsed <= 0) return null
    val startCounter = start.counterUah
    val endCounter = end.counterUah
    val hours = elapsed / HOUR_MS
    val current = if (startCounter != null && endCounter != null && endCounter in 1..startCounter) {
        (startCounter - endCounter) / 1000.0 / hours
    } else null
    return Drain((startLevel - endLevel) / hours, current)
}

/** A disconnected interval shorter than a minute does not split a charge session. */
fun continuesSession(unpluggedAtMs: Long, repluggedAtMs: Long): Boolean =
    repluggedAtMs - unpluggedAtMs in 0 until 60_000
