package ua.olex.battery.charging

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import java.util.Locale
import ua.olex.battery.BatteryApp
import ua.olex.battery.surfaces.PowerSurfaces
import ua.olex.battery.surfaces.openBattery
import ua.olex.battery.R
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.model.Sample
import ua.olex.battery.model.timeToFullMs

internal class ChargeNotification(private val context: BatteryApp) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    suspend fun show(sessionId: Long, samples: List<Sample>, settings: BatterySettings) {
        if (settings.notificationLevel == null ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            clear()
            return
        }
        val latest = samples.last()
        val watts = latest.watts?.takeIf { it >= 0 }?.let { String.format(Locale.getDefault(), "%.1f W", it) }
        val time = timeToFullMs(samples, settings.designMah?.toDouble())?.let { "${(it + 59_999) / 60_000} min to full" }
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Charging", NotificationManager.IMPORTANCE_LOW))
        val action = context.openBattery()
        val detail = listOfNotNull(watts, time).joinToString(" · ").ifEmpty { "Not available" }
        val title = latest.level?.let { "Charging · $it%" } ?: "Charging"
        manager.notify(ID, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.battery_mono)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(action)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build())
        val target = settings.notificationLevel ?: return
        if (PowerSurfaces.levelReached(latest.level, target) && context.settings.claimChargeAlert(sessionId, target)) {
            manager.createNotificationChannel(NotificationChannel(ALERTS, "Charge level", NotificationManager.IMPORTANCE_DEFAULT))
            manager.notify(ALERT_ID, Notification.Builder(context, ALERTS)
                .setSmallIcon(R.drawable.battery_mono)
                .setContentTitle("Battery reached $target%")
                .setContentText(detail)
                .setContentIntent(action)
                .setAutoCancel(true)
                .build())
        }
    }

    fun clear() {
        manager.cancel(ID)
        manager.cancel(ALERT_ID)
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "charging"
        private const val ALERT_ID = 2
        private const val ALERTS = "charge-level"
    }
}
