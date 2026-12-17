package ua.olex.battery.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val HOUR = 3_600_000L
private const val MIN_BASELINE = 3

enum class ChargeBand(val start: Int, val end: Int) {
    FULL(20, 80), MID(40, 80), EARLY(20, 60), TOP(60, 80), MIDDLE(40, 60), LOW(20, 40)
}

data class MeasuredBand(val band: ChargeBand, val elapsedMs: Long, val peakC: Double?)
data class ChargeLog(
    val start: Long,
    val end: Long?,
    val from: Int?,
    val to: Int?,
    val source: PlugType,
    val bands: List<MeasuredBand> = emptyList(),
)

/** Compare first observed crossings only. Ignore interruptions, source changes and gaps over two sampling periods. */
fun measureBands(samples: List<Sample>, source: PlugType): List<MeasuredBand> {
    if (source !in listOf(PlugType.AC, PlugType.USB, PlugType.WIRELESS, PlugType.DOCK)) return emptyList()
    return ChargeBand.entries.mapNotNull { band ->
        val first = samples.indexOfFirst { it.level == band.start }
        if (first < 0) return@mapNotNull null
        var peak = Double.NEGATIVE_INFINITY
        var completeTemperature = true
        for (i in first..samples.lastIndex) {
            val point = samples[i]
            val level = point.level ?: return@mapNotNull null
            if (point.plug != source || level > band.end) return@mapNotNull null
            if (i > first) {
                val previous = samples[i - 1]
                if (point.timeMs - previous.timeMs !in 1..60_000 || level < (previous.level ?: 101)) return@mapNotNull null
            }
            val temperature = point.temperatureC
            if (temperature == null || !temperature.isFinite()) completeTemperature = false
            else peak = maxOf(temperature, peak)
            // At the 80% system limit Android can report a pause on the last sample.
            if (level == band.end) return@mapNotNull MeasuredBand(
                band, point.timeMs - samples[first].timeMs, peak.takeIf { completeTemperature },
            )
            if (point.state != BatteryState.CHARGING) return@mapNotNull null
        }
        null
    }
}

data class Passage(val start: Long, val source: PlugType, val measurement: MeasuredBand)
data class SpeedCheck(val latest: Passage, val usualMs: Long, val count: Int) {
    val slow = latest.measurement.elapsedMs >= usualMs * 1.25 && latest.measurement.elapsedMs - usualMs >= 120_000
}
data class HeatCheck(val wirelessC: Double, val wiredC: Double, val wirelessCount: Int, val wiredCount: Int) {
    val warmer = wirelessC - wiredC >= 2.0
}
data class Gap(val ended: Long, val elapsedMs: Long, val loss: Int) {
    val rate get() = loss * HOUR.toDouble() / elapsedMs
}
data class DrainCheck(val latest: Gap, val usual: Double, val count: Int) {
    val high = latest.rate >= usual * 1.5 && latest.rate - usual >= 1.0
}
data class DailyCharges(val day: LocalDate, val charges: Int, val connectedMs: Long)
data class Week(val charges: Int, val connectedMs: Long, val intervals: Int, val unpluggedMs: Long, val rate: Double?)
data class BandReport(val band: ChargeBand, val passages: List<Passage>, val speed: SpeedCheck?, val heat: HeatCheck?)
data class BatteryReport(val week: Week, val previous: Week, val drain: DrainCheck?, val bands: List<BandReport>, val days: List<DailyCharges>) {
    val preferred get() = bands.firstOrNull { it.speed != null || it.heat != null }
        ?: bands.firstOrNull { it.passages.size >= 2 } ?: bands.firstOrNull { it.passages.isNotEmpty() } ?: bands.first()
}

fun batteryReport(logs: List<ChargeLog>, now: Long, zone: ZoneId = ZoneId.systemDefault()): BatteryReport {
    val ordered = logs.filter { it.start <= now }.sortedByDescending { it.start }
    val finished = ordered.filter { it.end != null && it.end in (it.start + 1)..now }
    val gaps = ordered.zipWithNext().mapNotNull { (next, previous) ->
        val end = previous.end ?: return@mapNotNull null
        val elapsed = next.start - end
        if (end <= previous.start || elapsed !in HOUR..(48 * HOUR)) return@mapNotNull null
        val startLevel = previous.to?.takeIf { it in 0..100 } ?: return@mapNotNull null
        val endLevel = next.from?.takeIf { it in 0..startLevel } ?: return@mapNotNull null
        Gap(next.start, elapsed, startLevel - endLevel)
    }
    // Bucket by the local end date. Civil days can be 23 or 25 hours long.
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    fun LocalDate.start() = atStartOfDay(zone).toInstant().toEpochMilli()
    val first = today.minusDays(6)
    val days = List(7) { index ->
        val day = first.plusDays(index.toLong())
        val range = day.start() until day.plusDays(1).start()
        val sessions = finished.filter { it.end in range }
        DailyCharges(day, sessions.size, sessions.sumOf { requireNotNull(it.end) - it.start })
    }
    fun week(range: LongRange): Week {
        val charges = finished.filter { it.end in range }
        val intervals = gaps.filter { it.ended in range }
        val duration = intervals.sumOf { it.elapsedMs }
        return Week(charges.size, charges.sumOf { requireNotNull(it.end) - it.start }, intervals.size, duration,
            if (duration == 0L) null else intervals.sumOf { it.loss } * HOUR.toDouble() / duration)
    }
    val drain = gaps.firstOrNull()?.let { latest ->
        val similar = gaps.drop(1).filter { it.elapsedMs in latest.elapsedMs / 2..latest.elapsedMs * 2 }.take(10)
        if (similar.size >= MIN_BASELINE) DrainCheck(latest, similar.map { it.rate }.median(), similar.size) else null
    }
    val reports = ChargeBand.entries.map { band ->
        val passages = finished.mapNotNull { log ->
            log.bands.firstOrNull { it.band == band }?.let { Passage(log.start, log.source, it) }
        }
        val speed = passages.firstOrNull()?.let { latest ->
            val others = passages.drop(1).filter { it.source == latest.source }.take(10)
            if (others.size >= MIN_BASELINE)
                SpeedCheck(latest, others.map { it.measurement.elapsedMs.toDouble() }.median().toLong(), others.size)
            else null
        }
        fun peaks(vararg sources: PlugType) = passages.filter { it.source in sources }.mapNotNull { it.measurement.peakC }.take(10)
        val wireless = peaks(PlugType.WIRELESS)
        val wired = peaks(PlugType.AC, PlugType.USB)
        val heat = if (minOf(wireless.size, wired.size) >= MIN_BASELINE)
            HeatCheck(wireless.median(), wired.median(), wireless.size, wired.size) else null
        BandReport(band, passages, speed, heat)
    }
    return BatteryReport(week(first.start()..now), week(first.minusDays(7).start() until first.start()), drain, reports, days)
}
