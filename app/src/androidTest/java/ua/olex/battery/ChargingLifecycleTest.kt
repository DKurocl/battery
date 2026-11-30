package ua.olex.battery

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import ua.olex.battery.charging.ChargingWorker

@RunWith(AndroidJUnit4::class)
class ChargingLifecycleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun chargerCreatesAndClosesOneSessionWithoutActiveWorkOnBattery() = runBlocking {
        val app = instrumentation.targetContext.applicationContext as BatteryApp
        try {
            shell("dumpsys battery unplug")
            shell("dumpsys battery set level 38")
            ChargingWorker.arm(app)
            shell("dumpsys battery set ac 1")
            shell("dumpsys battery set status 2")
            waitFor("first charging sample") {
                app.database.readings().latestSession()?.let { app.database.readings().lastSample(it.id) }?.level == 38
            }
            val started = requireNotNull(app.database.readings().latestSession())
            assertEquals(38, started.startLevel)
            shell("dumpsys battery set level 42")
            waitFor("next charging sample") { app.database.readings().lastSample(started.id)?.level == 42 }
            shell("dumpsys battery unplug")
            shell("dumpsys battery set status 3")
            waitFor("closed charge session") { app.database.readings().latestSession()?.endedAt != null }
            val ended = requireNotNull(app.database.readings().latestSession())
            assertEquals(started.id, ended.id)
            assertEquals(42, ended.endLevel)
            assertNotNull(ended.endedAt)

            waitFor("job and wake lock shutdown", 25) {
                val power = shell("dumpsys power")
                val alarms = shell("dumpsys alarm")
                val jobs = shell("dumpsys jobscheduler")
                val appId = app.packageName
                val wakeLocks = power.substringAfter("Wake Locks:", "").substringBefore("Suspend Blockers:")
                check("Active jobs:" in jobs)
                val pendingAlarms = alarms.lineSequence().filter { it.contains("Alarm{") && it.contains(appId) }.toList()
                // The dump also reports stopped contexts. Query the scheduler's current state.
                val ids = jobs.lineSequence().filter { appId in it }
                    .flatMap { line -> Regex("#[\\w]+/(\\d+)\\b").findAll(line) }
                    .map { it.groupValues[1] }.distinct().toList()
                val active = ids.mapNotNull { id ->
                    val state = shell("cmd jobscheduler get-job-state --user 0 $appId $id").trim()
                    check(state.isNotEmpty()) { "No state returned for job $id" }
                    state.takeIf { Regex("\\bactive\\b").containsMatchIn(it) }?.let { "$id: $it" }
                }
                val held = wakeLocks.lineSequence().filter { it.contains(appId) }.toList()
                Log.i("BatteryProof", "active=$active, wakeLocks=$held, pendingAlarms=$pendingAlarms")
                assertFalse(power.isBlank() || alarms.isBlank() || jobs.isBlank())
                active.isEmpty() && held.isEmpty() && pendingAlarms.isEmpty()
            }
        } finally {
            shell("dumpsys battery reset")
        }
    }

    private suspend fun waitFor(description: String, seconds: Long = 90, condition: suspend () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + TimeUnit.SECONDS.toMillis(seconds)
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for $description" }
            kotlinx.coroutines.delay(500)
        }
    }

    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command),
    ).bufferedReader().use { it.readText() }
}
