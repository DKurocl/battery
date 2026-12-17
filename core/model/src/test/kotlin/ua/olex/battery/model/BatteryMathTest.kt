package ua.olex.battery.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryMathTest {
    // Synthetic readings at 5 percentage-point intervals. The offset orders recorded sessions.
    private fun charge(index: Int, capacityMah: Int, noise: Long = 0): Session {
        val samples = (0..8).map { step ->
            val wobble = if (step == 0 || step == 8) 0 else if (step % 2 == 0) noise else -noise
            Sample(
                timeMs = index * 2_000_000L + step * 30_000,
                level = 20 + step * 5,
                counterUah = capacityMah * (20 + step * 5) * 10L + wobble,
                currentUa = 2_000_000,
                voltageMv = 4000,
                state = BatteryState.CHARGING,
                plug = PlugType.AC,
            )
        }
        return Session(samples)
    }

    @Test fun capacityUsesLastTenOfTwentyFourNoisySessions() {
        val sessions = (0..23).map { charge(it, 4000 + it * 20, noise = 4000) }.reversed()
        assertEquals(Capacity(4370.0, 4280.0, 4460.0, 10), estimateCapacity(sessions))
    }

    @Test fun capacitySkipsResetAndShortSessions() {
        val good = charge(1, 5000)
        val badSamples = good.samples.toMutableList().apply { this[4] = this[4].copy(counterUah = 100_000) }
        val reset = Session(badSamples)
        assertNull(estimateCapacity(listOf(reset, Session(good.samples.take(7)))))
        assertEquals(Capacity(5000.0, 5000.0, 5000.0, 1), estimateCapacity(listOf(reset, good)))
    }

    @Test fun estimateUsesFullStableWindowAndRejectsChangedRate() {
        val window = (0..120).map { Sample(it * 1000L, 80, 3_000_000L + it * 500, state = BatteryState.CHARGING) }
        assertEquals(2_000_000L, timeToFullMs(window, 5000.0))
        assertNull(timeToFullMs(window.drop(1), 5000.0))
        assertNull(timeToFullMs(window, null))
        val unstable = window + window.last().copy(timeMs = 121_000L, counterUah = 3_090_000)
        assertNull(timeToFullMs(unstable, 5000.0))
    }

    @Test fun timeLeftUsesStableDischargeCounter() {
        val window = (0..4).map { Sample(it * 30_000L, 47, 2_400_000L - it * 15_000, state = BatteryState.DISCHARGING) }
        assertEquals(4_680_000L, timeLeftMs(window))
        assertNull(timeLeftMs(window.dropLast(1)))
    }

    @Test fun currentUsesStateEvenWhenVendorInvertsSign() {
        assertEquals(1_000_000, signedCurrent(-1_000_000, BatteryState.CHARGING))
        assertEquals(-1_000_000, signedCurrent(1_000_000, BatteryState.DISCHARGING))
        assertNull(signedCurrent(Int.MIN_VALUE, BatteryState.CHARGING))
        assertNull(signedCurrent(1_000_000, BatteryState.UNKNOWN))
        assertEquals(0, signedCurrent(0, BatteryState.UNKNOWN))
        assertEquals(-4.2, powerWatts(-1_000_000, 4200))
    }

    @Test fun shortReconnectContinuesSameSession() {
        assertTrue(continuesSession(10_000, 10_000))
        assertTrue(continuesSession(10_000, 69_999))
        assertFalse(continuesSession(10_000, 70_000))
        assertFalse(continuesSession(10_000, 9_999))
    }

    @Test fun ranksByMedianPeakAndIntegratesWatts() {
        val base = charge(0, 5000)
        fun at(name: String, amps: Int) =
            Session(base.samples.map { it.copy(currentUa = amps * 1_000_000) }, name)
        val ranked = rankChargers(listOf(at("Desk", 2), at("Desk", 3), at("Desk", 10), at("Car", 4), base))
        assertEquals(listOf(ChargerRank("Car", 16.0, 1), ChargerRank("Desk", 12.0, 3)), ranked)
        assertEquals(8.0, base.averageWatts())
        assertEquals(8.0 / 15, base.energyWh()!!, 0.0001)
    }

    @Test fun drainUsesEndpointsAndDoesNotInventCurrent() {
        val start = Sample(0, 83, 4_150_000)
        val end = Sample(7_200_000, 75, 3_750_000)
        assertEquals(Drain(4.0, 200.0), drainBetween(start, end))
        assertEquals(Drain(4.0, null), drainBetween(start, end.copy(counterUah = null)))
        assertNull(drainBetween(end, start))
    }

    @Test fun liveTraceUsesElapsedSecondsAndLeavesGaps() {
        val window = LiveSampleWindow()
        for (time in listOf(0L, 1000L, 60_000L, 62_000L)) {
            window.add(Sample(time, 40, null, currentUa = 400_000))
        }
        val trace = window.currentTraceMa()
        assertEquals(60, trace.size)
        assertEquals(listOf(400.0, null, 400.0), trace.takeLast(3))
        assertTrue(trace.dropLast(3).all { it == null })
    }

    @Test fun liveWindowRetainsAnInterpolationPointAtTheCutoff() {
        val window = LiveSampleWindow()
        for (index in 0..100) {
            val time = index * 1700L
            window.add(Sample(time, 80, 3_000_000L + time / 2, state = BatteryState.CHARGING))
        }
        val readings = window.readings()
        assertTrue(readings.first().timeMs <= 50_000)
        assertTrue(readings[1].timeMs > 50_000)
        assertEquals(2_000_000L, timeToFullMs(readings, 5000.0))
    }


    @Test fun chargeAlertEstimatesOnlyWhenTheObservedChargeIsStable() {
        val samples = (0..4).map { Sample(it * 30_000L, 70, 3_000_000L + it * 15_000, state = BatteryState.CHARGING) }
        assertEquals(1_040_000L, timeToLevelMs(samples, 5200.0, 80))
        assertEquals(0L, timeToLevelMs(samples, null, 70))
        assertNull(timeToLevelMs(samples, 5200.0, 101))
        assertNull(timeToLevelMs(samples.dropLast(1), 5200.0, 80))
        assertNull(timeToLevelMs(samples, null, 80))
        assertNull(timeToLevelMs(samples.map { it.copy(state = BatteryState.IDLE) }, 5200.0, 80))
        assertNull(timeToLevelMs(samples + samples.last().copy(timeMs = 150_000, counterUah = 3_060_001), 5200.0, 80))
    }

    @Test fun timelineSelectionFollowsTimeEvenWithMissingReadings() {
        val times = listOf(1000L, 2000L, 3000L, 10_000L)
        assertEquals(2, nearestReading(times, 0.6f))
        assertEquals(3, nearestReading(times, 0.7f))
        assertEquals(0, nearestReading(times, -1f))
        assertEquals(3, nearestReading(times, 2f))
        assertEquals(0, nearestReading(listOf(1L), 0.5f))
        assertNull(nearestReading(emptyList(), 0.5f))
        assertNull(nearestReading(times, Float.NaN))
    }

    @Test fun linesBreakAtSensorGapsPausesAndResets() {
        val times = listOf(0L, 30L, 60L, 90L, 180L, 210L, 0L)
        val values = listOf(0.0, 10.0, null, 13.0, 17.0, 11.0, 10.0)
        assertEquals(listOf(0..1, 3..3, 4..5, 6..6), measuredRuns(times, values, 60))
        assertTrue(measuredRuns(times, List(times.size) { null }, 60).isEmpty())
    }
}
