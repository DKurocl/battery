package ua.olex.battery.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryInsightsTest {
    private val hour = 3_600_000L
    private val now = 500 * hour
    private val trace = (20..80).map { level ->
        Sample(level * 30_000L, level, null, temperatureC = 35.0, plug = PlugType.AC, state = BatteryState.CHARGING)
    }
    private fun List<Sample>.full() = measureBands(this, PlugType.AC).firstOrNull { it.band == ChargeBand.FULL }

    @Test fun rangesRequireObservedEndpointsAndContinuousCharging() {
        assertEquals(6, measureBands(trace, PlugType.AC).size)
        assertEquals(1_800_000L, trace.full()?.elapsedMs)
        assertNull(trace.drop(1).full())
        assertNull(trace.dropLast(1).full())
        fun replaced(index: Int, value: Sample) = trace.toMutableList().apply { set(index, value) }.full()
        val mid = trace[15]
        assertNull(replaced(15, mid.copy(level = null)))
        assertNull(replaced(15, mid.copy(level = 22)))
        assertNull(replaced(15, mid.copy(plug = PlugType.WIRELESS)))
        assertNull(replaced(15, mid.copy(state = BatteryState.IDLE)))
        assertNull(replaced(15, mid.copy(timeMs = mid.timeMs + 30_001)))
        assertNull(replaced(15, mid.copy(temperatureC = null))!!.peakC)
        assertEquals(35.0, replaced(60, trace.last().copy(state = BatteryState.IDLE))!!.peakC!!, 0.0)
        assertTrue(measureBands(trace, PlugType.UNKNOWN).isEmpty())
    }

    private fun entry(age: Int, minutes: Int = 32, wireless: Boolean = false, peak: Double? = 34.0): ChargeLog {
        val end = now - age * 12 * hour
        return ChargeLog(end - hour, end, 20, 80, if (wireless) PlugType.WIRELESS else PlugType.AC,
            listOf(MeasuredBand(ChargeBand.FULL, minutes * 60_000L, peak)))
    }

    @Test fun speedUsesMedianOfPreviousMatchingSourcesAndIgnoresOpenOrFutureSessions() {
        val few = listOf(entry(1, 40), entry(2, 32), entry(3, 10, true), entry(4, 160),
            entry(0, 10).copy(end = null), entry(-1))
        assertNull(batteryReport(few, now).preferred.speed)
        val report = batteryReport((few + entry(5, 30)).reversed(), now)
        assertEquals(3, report.preferred.speed!!.count)
        assertEquals(32 * 60_000L, report.preferred.speed!!.usualMs)
        assertTrue(report.preferred.speed!!.slow)
        assertFalse(batteryReport(few + entry(5, 35), now).preferred.speed!!.slow)
        assertNull(report.bands.last().speed)
    }

    @Test fun heatNeedsThreeValidPeaksOfEachTypeInTheSameRange() {
        val base = List(3) { entry(it) } + listOf(entry(4, wireless = true, peak = 41.0),
            entry(5, wireless = true, peak = 36.0), entry(6, wireless = true, peak = null))
        assertNull(batteryReport(base, now).preferred.heat)
        val heat = batteryReport(base + entry(7, wireless = true, peak = 35.0), now).preferred.heat!!
        assertEquals(36.0, heat.wirelessC, 0.0)
        assertTrue(heat.warmer)
        assertEquals(3, heat.wirelessCount)
    }

    @Test fun weightedDrainAndWeeklyBoundariesDoNotDoubleCount() {
        val rows = listOf(entry(0).copy(from = 40), entry(1).copy(from = 60), entry(3), entry(14), entry(28))
        val report = batteryReport(rows, now, java.time.ZoneOffset.UTC)
        assertEquals(3, report.days.sumOf { it.charges })
        assertEquals(3, report.week.charges)
        assertEquals(3 * hour, report.week.connectedMs)
        assertEquals(1, report.previous.charges)
        assertEquals(2, report.week.intervals)
        assertEquals(60.0 / 34, report.week.rate!!, .001)
        assertNull(report.previous.rate)
        assertNull(report.drain)
    }

    @Test fun anomalousDrainNeedsThreeSimilarBreaksAndMeaningfulAbsoluteLoss() {
        val rows = List(5) { entry(it).copy(from = if (it == 0) 20 else 60) }
        assertTrue(batteryReport(rows, now).drain!!.high)
        assertNull(batteryReport(rows.dropLast(1), now).drain)
        assertFalse(batteryReport(rows.map { it.copy(from = 78) }, now).drain!!.high)
        assertNull(batteryReport(rows.take(2).map { it.copy(from = 90) }, now).week.rate)
        assertNull(batteryReport(emptyList(), now).week.rate)
    }
}
