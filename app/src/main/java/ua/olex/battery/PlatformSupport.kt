package ua.olex.battery

import android.app.MemoryBudgetManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/** The Android 18 preview exposes the 37.2 memory service while SDK_INT is still 37.
 * Check once on the export IO dispatcher. No timer and no change to the OS limits.
 */
internal fun Context.exportBatchSize(): Int {
    if (Build.VERSION.SDK_INT < 37 || Build.VERSION.SDK_INT_FULL < Build.VERSION_CODES_FULL.CINNAMON_BUN_2) return 512
    return try {
        val service = getSystemService(MemoryBudgetManager::class.java) ?: return 512
        val process = service.processBudgetBytes
        val pkg = service.packageBudgetBytes
        val constrained = (process > 0 && nearBudget(process, service.processCurrentUsageBytes)) ||
            (pkg > 0 && nearBudget(pkg, service.packageCurrentUsageBytes))
        if (constrained) 64 else 512
    } catch (_: UnsupportedOperationException) {
        512
    } catch (_: SecurityException) {
        512
    }
}

// Reserve headroom for the rest of the app. Negative or disabled limits are not pressure signals.
internal fun nearBudget(limit: Long, usage: Long) = limit > 0 && usage >= limit - limit / 10

internal enum class NotificationAccess(val summary: String) {
    BLOCKED("Notifications are off in Android Settings"),
    STANDARD("Standard notifications only"),
    PROMOTED("Live Updates allowed by Android"),
}

internal fun Context.notificationAccess(): NotificationAccess {
    val manager = getSystemService(NotificationManager::class.java)
    return when {
        !manager.areNotificationsEnabled() -> NotificationAccess.BLOCKED
        Build.VERSION.SDK_INT >= 36 && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1 &&
            manager.canPostPromotedNotifications() -> NotificationAccess.PROMOTED
        else -> NotificationAccess.STANDARD
    }
}

internal fun Context.openNotificationSettings(access: NotificationAccess): Boolean {
    fun open(action: String) = try {
        startActivity(Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        true
    } catch (_: android.content.ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (access != NotificationAccess.BLOCKED && Build.VERSION.SDK_INT >= 36 &&
        Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1 &&
        open(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)) return true
    return open(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
}

internal fun androidBuildLabel(): String {
    val version = Build.VERSION.RELEASE_OR_PREVIEW_DISPLAY
    val preview = Build.VERSION.PREVIEW_SDK_INT
    val name = when {
        preview == 3801 -> "Android 18 Beta 1"
        preview > 0 -> "Android $version · Preview $preview"
        else -> "Android $version"
    }
    return "$name · ${Build.ID}"
}
