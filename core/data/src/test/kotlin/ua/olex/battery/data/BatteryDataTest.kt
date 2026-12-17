package ua.olex.battery.data

import android.app.Application
import android.content.Intent
import android.os.BatteryManager
import androidx.room.Room
import java.io.StringWriter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ua.olex.battery.model.BatteryState
import ua.olex.battery.model.PlugType
import ua.olex.battery.model.Sample

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BatteryDataTest {
    @Test fun stickyBroadcastRespectsScaleStatusAndMissingCounters() {
        val intent = Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_SCALE, 80)
            .putExtra(BatteryManager.EXTRA_LEVEL, 20)
            .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            .putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_WIRELESS)
            .putExtra(BatteryManager.EXTRA_CYCLE_COUNT, 0)
            .putExtra(BatteryManager.EXTRA_TEMPERATURE, 315)
        val reading = decodeReading(123, intent, -400_000, Int.MIN_VALUE, 0)
        assertEquals(25, reading.sample.level)
        assertEquals(BatteryState.CHARGING, reading.sample.state)
        assertEquals(PlugType.WIRELESS, reading.sample.plug)
        assertEquals(400_000, reading.sample.currentUa)
        assertEquals(31.5, reading.sample.temperatureC)
        assertEquals(0, reading.cycleCount)
        assertNull(reading.averageCurrentUa)
        assertNull(reading.sample.counterUah)
        assertNull(reading.sample.watts)
        assertNull(decodeReading(123, null, 100, null, null).sample.currentUa)
    }

    @Test fun staleChargingStatusAfterUnplugDoesNotInventPower() {
        val intent = Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            .putExtra(BatteryManager.EXTRA_VOLTAGE, 5000)
            .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
        val stale = decodeReading(0, intent, 900_000, 850_000, null)
        assertEquals(PlugType.NONE, stale.sample.plug)
        assertEquals(BatteryState.UNKNOWN, stale.sample.state)
        assertEquals(900_000, stale.sample.rawCurrentUa)
        assertNull(stale.sample.currentUa)
        assertNull(stale.averageCurrentUa)
        assertNull(stale.sample.watts)
        intent.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
        val next = decodeReading(1000, intent, 900_000, 850_000, null)
        assertEquals(BatteryState.DISCHARGING, next.sample.state)
        assertEquals(-4.5, next.sample.watts)
    }

    @Test fun schemaRoundTripsReadingsAndExportsQuotedCsv() = runBlocking {
        val app: Application = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, BatteryDatabase::class.java).build()
        try {
            val dao = db.readings()
            val session = dao.insertSession(SessionRow(startedAt = 123, startLevel = 30, plug = PlugType.AC))
            db.nameCharger(session, "=desk, \"A\"")
            val sample = Sample(123, 30, 1_500_000, 400_000, 4000, 32.0, BatteryState.CHARGING, PlugType.AC)
            dao.insertSample(SampleRow.from(session, sample))
            assertEquals(sample, dao.samples(session).first().single().toSample())
            assertEquals(1, dao.chargers().first().size)
            assertTrue(dao.capacityCandidates().first().isEmpty())
            dao.insertSample(SampleRow.from(session, sample.copy(timeMs = 30_123, level = 95)))
            dao.insertSample(SampleRow.from(session, sample.copy(timeMs = 60_123, level = 89)))
            val stats = dao.statistics().first().single()
            assertEquals(89, stats.lastLevel)
            assertEquals(95, stats.maxLevel)
            dao.updateSession(dao.latestSession()!!.copy(endedAt = 60_123, endLevel = 89))
            assertEquals(listOf(session), dao.capacityCandidates().first())
            val out = StringWriter()
            db.writeHistoryCsv(out)
            val paged = StringWriter()
            db.writeHistoryCsv(paged, batchSize = 1)
            assertEquals(out.toString(), paged.toString())
            assertTrue(out.toString().contains("\"'=desk, \"\"A\"\"\""))
            assertTrue(out.toString().contains("1970-01-01T00:00:00.123Z,30,1500000,400000,4000,32.0,CHARGING,AC"))
        } finally {
            db.close()
        }
    }
}
