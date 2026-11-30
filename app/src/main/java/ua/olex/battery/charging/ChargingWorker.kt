package ua.olex.battery.charging

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import java.time.ZonedDateTime
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ua.olex.battery.BatteryApp
import ua.olex.battery.data.Retention
import ua.olex.battery.model.Sample

class ChargingWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val app = applicationContext as BatteryApp

    override suspend fun doWork(): Result {
        val recorder = ChargingRecorder(app.database)
        val notifications = ChargeNotification(app)
        val unplugged = Channel<Unit>(Channel.CONFLATED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { unplugged.trySend(Unit) }
        }
        // Listen only while this charging-constrained job is active.
        ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_POWER_DISCONNECTED), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val started = SystemClock.elapsedRealtime()
            val lead = app.reader.read().sample
            if (lead.plugged) {
                val months = when (app.settings.settings.first().retention) {
                    Retention.THREE_MONTHS -> 3L
                    Retention.TWELVE_MONTHS -> 12L
                    Retention.FOREVER -> null
                }
                if (months != null) {
                    val cutoff = ZonedDateTime.now().minusMonths(months).toInstant().toEpochMilli()
                    app.database.readings().prune(cutoff)
                }
                val window = ArrayDeque<Sample>()
                var sample = lead
                while (sample.plugged && SystemClock.elapsedRealtime() - started < WORK_WINDOW_MS) {
                    val observed = recorder.record(sample)
                    app.drain.finish(sample, observed.started)
                    if (window.isEmpty()) app.widgets.update(sample)
                    window.addLast(sample)
                    while (window.size > 6) window.removeFirst()
                    notifications.show(observed.id, window.toList(), app.settings.settings.first())
                    withTimeoutOrNull(SAMPLE_INTERVAL_MS) { unplugged.receive() }
                    sample = app.reader.read().sample
                }
                if (recorder.unplug(sample)) app.drain.begin(sample)
            } else {
                if (recorder.unplug(lead)) app.drain.begin(lead)
            }
            // The successor cannot start until this one finishes. Loss of constraints causes
            // WorkManager to reschedule this request itself, so cancellation skips this append.
            plan(app, ExistingWorkPolicy.APPEND_OR_REPLACE).await()
            return Result.success()
        } finally {
            app.unregisterReceiver(receiver)
            unplugged.close()
            withContext(NonCancellable) {
                val last = app.reader.read().sample
                if (recorder.unplug(last)) app.drain.begin(last)
                if (!last.plugged) {
                    notifications.clear()
                    app.widgets.update(last)
                }
            }
        }
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 30_000L
        private const val WORK_WINDOW_MS = 480_000L
        private const val NAME = "battery-charging"

        fun arm(context: Context) { plan(context, ExistingWorkPolicy.KEEP) }

        private fun plan(context: Context, policy: ExistingWorkPolicy) =
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME,
                policy,
                OneTimeWorkRequestBuilder<ChargingWorker>()
                    .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
                    .build(),
            )
    }
}
