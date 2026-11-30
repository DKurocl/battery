package ua.olex.battery.charging

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Locale
import ua.olex.battery.MainActivity
import ua.olex.battery.R
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.model.Sample
import ua.olex.battery.model.timeToFullMs

internal class ChargeNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var shown = false

    fun show(samples: List<Sample>, settings: BatterySettings) {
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
        val action = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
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
        shown = true
    }

    fun clear() {
        if (shown) manager.cancel(ID)
        shown = false
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "charging"
    }
}
