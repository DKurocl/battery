package ua.olex.battery.charging

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import ua.olex.battery.data.BatteryReader
import ua.olex.battery.model.Drain
import ua.olex.battery.model.Sample
import ua.olex.battery.model.drainBetween

internal data class ScreenDrain(val chargingStartedAt: Long, val on: Drain?, val off: Drain?)

/** Process-local coverage. A process restart discards the unfinished interval. */
internal class DrainTracker(app: Application, private val reader: BatteryReader) {
    private data class Totals(var ms: Long = 0, var percentMs: Double = 0.0, var currentMs: Double = 0.0, var currentKnown: Boolean = true) {
        fun add(drain: Drain, duration: Long) {
            ms += duration
            percentMs += drain.percentPerHour * duration
            drain.averageMa?.let { currentMs += it * duration } ?: run { currentKnown = false }
        }

        fun result() = if (ms > 0) Drain(percentMs / ms, if (currentKnown) currentMs / ms else null) else null
    }

    private data class Interval(
        var start: Sample,
        var interactive: Boolean,
        val on: Totals = Totals(),
        val off: Totals = Totals(),
        var complete: Boolean = true,
    )

    private val power = app.getSystemService(PowerManager::class.java)
    private var interval: Interval? = null
    val lastSplit = MutableStateFlow<ScreenDrain?>(null)

    init {
        val screen = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                switch(intent.action == Intent.ACTION_SCREEN_ON)
            }
        }, screen, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    @Synchronized
    fun begin(sample: Sample) {
        interval = power?.let { Interval(sample, it.isInteractive) }
    }

    @Synchronized
    private fun switch(interactive: Boolean) {
        val active = interval ?: return
        if (active.interactive == interactive) return
        val sample = reader.read().sample
        if (!sample.plugged) closePart(active, sample)
        else active.complete = false
        active.interactive = interactive
    }

    @Synchronized
    fun finish(sample: Sample, newSession: Boolean) {
        val active = interval ?: return
        interval = null
        if (!newSession || active.interactive != power?.isInteractive) return
        closePart(active, sample)
        if (active.complete) {
            lastSplit.value = ScreenDrain(sample.timeMs, active.on.result(), active.off.result())
        }
    }

    private fun closePart(active: Interval, end: Sample) {
        val drain = drainBetween(active.start, end)
        if (drain == null) active.complete = false
        else {
            val totals = if (active.interactive) active.on else active.off
            totals.add(drain, end.timeMs - active.start.timeMs)
        }
        active.start = end
    }
}
