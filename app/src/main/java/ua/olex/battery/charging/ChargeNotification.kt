package ua.olex.battery.charging

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import java.util.Locale
import ua.olex.battery.BatteryApp
import ua.olex.battery.surfaces.PowerSurfaces
import ua.olex.battery.surfaces.openBattery
import ua.olex.battery.R
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.model.Sample
import ua.olex.battery.model.timeToLevelMs
import ua.olex.battery.model.BatteryState

internal class ChargeNotification(private val context: BatteryApp) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    suspend fun show(sessionId: Long, samples: List<Sample>, settings: BatterySettings) {
        warnWhenHot(sessionId, samples.last(), settings)
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            manager.cancel(ID)
            return
        }
        val latest = samples.last()
        val watts = latest.watts?.takeIf { it >= 0 }?.let { String.format(Locale.getDefault(), "%.1f W", it) }
        val target = settings.notificationLevel
        val goal = target?.takeIf { (latest.level ?: 100) < it } ?: 100
        val remaining = timeToLevelMs(samples, settings.designMah?.toDouble(), goal)
        val time = remaining?.let {
            if (it == 0L) "Fully charged" else {
                val clock = java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
                    .withZone(java.time.ZoneId.systemDefault())
                "About $goal% by ${clock.format(java.time.Instant.ofEpochMilli(latest.timeMs + it))}"
            }
        }
        val detail = listOfNotNull(watts, time).joinToString(" · ").ifEmpty { "Power unavailable" }
        if (settings.liveCharging && latest.state == BatteryState.CHARGING && latest.level != 100) {
            live(latest.level, detail, remaining, target)
        } else manager.cancel(ID)
        if (target == null) return
        if (PowerSurfaces.levelReached(latest.level, target) && context.settings.claimChargeAlert(sessionId, target)) {
            manager.createNotificationChannel(NotificationChannel(ALERTS, "Charge level", NotificationManager.IMPORTANCE_DEFAULT))
            manager.notify(ALERT_ID, Notification.Builder(context, ALERTS)
                .setSmallIcon(R.drawable.battery_mono)
                .setContentTitle("Battery reached $target%")
                .setContentText(detail)
                .setContentIntent(context.openBattery())
                .setAutoCancel(true)
                .build())
        }
    }

    /**
     * The charge as a Live Update (Android 16): a progress bar of the level with the alert level marked on it, the percent in the
     * status bar chip, watts and the estimated time to the goal in the text. Promoted only where Android 16 QPR1 offers it; a plain ongoing
     * notification elsewhere. It exists only while the phone is plugged in.
     */
    private fun live(level: Int?, detail: String, remaining: Long?, target: Int?) {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Charging", NotificationManager.IMPORTANCE_LOW))
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.battery_mono)
            .setContentTitle(level?.let { "Charging · $it%" } ?: "Charging")
            .setContentText(detail)
            .setContentIntent(context.openBattery())
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        if (Build.VERSION.SDK_INT >= 36 && level != null) {
            val style = Notification.ProgressStyle().setStyledByProgress(true).setProgress(level)
                .setProgressSegments(listOf(Notification.ProgressStyle.Segment(100)))
            if (target != null && target in 1..99) style.setProgressPoints(listOf(Notification.ProgressStyle.Point(target)))
            builder.setStyle(style)
            builder.setShortCriticalText(if (remaining != null && remaining > 0 && remaining < 3_600_000) "${(remaining + 59_999) / 60_000}m" else "$level%")
            if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1 && manager.canPostPromotedNotifications()) {
                builder.setRequestPromotedOngoing(true)
            }
        } else if (level != null) {
            builder.setProgress(100, level, false)
        }
        manager.notify(ID, builder.build())
    }

    /** A battery that gets hot while charging, once per session: the phone is on the charger, so the warning costs nothing. */
    private suspend fun warnWhenHot(sessionId: Long, latest: Sample, settings: BatterySettings) {
        val temperature = latest.temperatureC ?: return
        if (!settings.hotWarning || temperature < HOT_C ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
            !context.settings.claimHotWarning(sessionId)
        ) return
        manager.createNotificationChannel(NotificationChannel(HEAT, "Battery heat", NotificationManager.IMPORTANCE_HIGH))
        val shown = String.format(Locale.getDefault(), if (settings.temperature == ua.olex.battery.data.TemperatureUnit.CELSIUS) "%.1f °C" else "%.1f °F",
            if (settings.temperature == ua.olex.battery.data.TemperatureUnit.CELSIUS) temperature else temperature * 1.8 + 32)
        manager.notify(HEAT_ID, Notification.Builder(context, HEAT)
            .setSmallIcon(R.drawable.battery_mono)
            .setContentTitle("Battery is hot · $shown")
            .setContentText("Charging may slow down. Move the phone out of the sun or off a soft surface.")
            .setContentIntent(context.openBattery())
            .setAutoCancel(true)
            .build())
    }

    fun clear() {
        manager.cancel(ID)
        manager.cancel(ALERT_ID)
        manager.cancel(HEAT_ID)
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "charging"
        private const val ALERT_ID = 2
        private const val ALERTS = "charge-level"
        private const val HEAT = "battery-heat"
        private const val HEAT_ID = 3
        private const val HOT_C = 42.0
    }
}
