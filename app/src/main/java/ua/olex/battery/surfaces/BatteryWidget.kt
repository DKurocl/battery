package ua.olex.battery.surfaces

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.SizeF
import androidx.core.content.edit
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ua.olex.battery.BatteryApp
import ua.olex.battery.R
import ua.olex.battery.model.PlugType
import ua.olex.battery.model.Sample

class BatteryWidget : AppWidgetProvider() {
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle) = onUpdate(context, manager, intArrayOf(id))

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val result = goAsync()
        val app = context.applicationContext as BatteryApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000) { app.widgets.update(app.reader.read().sample, ids, force = true) }
            } finally {
                result.finish()
            }
        }
    }
}

internal class WidgetPublisher(private val app: BatteryApp) {
    private var lastPlug: PlugType? = null

    suspend fun update(
        sample: Sample,
        ids: IntArray = AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, BatteryWidget::class.java)),
        force: Boolean = false,
    ) {
        if (ids.isEmpty() || (!force && lastPlug == sample.plug)) return
        val previous = app.database.readings().latestSession()?.let {
            app.database.readings().lastSample(it.id)?.toSample()?.watts
        }
        val rate = sample.watts?.takeIf { it > 0 } ?: previous?.takeIf { it >= 0 }
        val content = PowerSurfaces.widgetContent(sample, rate, app.settings.settings.first().temperature)
        AppWidgetManager.getInstance(app).updateAppWidget(ids, sizedViews(app, content))
        lastPlug = sample.plug
    }
}

/**
 * One answer per size: the launcher picks the largest layout that fits the cell it has (a full card, or one row when the widget is one cell
 * high). The launcher rounds the root (`@android:id/background`) itself; the colours are fixed pairs, never a grey from the wallpaper.
 */
internal fun sizedViews(context: Context, content: WidgetContent): RemoteViews =
    RemoteViews(mapOf(SizeF(110f, 40f) to widgetViews(context, content, compact = true), SizeF(180f, 100f) to widgetViews(context, content)))

internal fun widgetViews(context: Context, content: WidgetContent, compact: Boolean = false): RemoteViews =
    RemoteViews(context.packageName, if (compact) R.layout.battery_widget_compact else R.layout.battery_widget).apply {
        val root = android.R.id.background
        setInt(root, "setBackgroundResource", when (content.tone) {
            WidgetTone.CHARGING -> R.drawable.widget_charging
            WidgetTone.IDLE -> R.drawable.widget_idle
            WidgetTone.ALERT -> R.drawable.widget_alert
        })
        val ink = context.getColor(when (content.tone) {
            WidgetTone.CHARGING -> R.color.widget_charging_text
            WidgetTone.IDLE -> R.color.widget_idle_text
            WidgetTone.ALERT -> R.color.widget_alert_text
        })
        setImageViewResource(R.id.widget_icon, when {
            content.hot -> R.drawable.ic_widget_hot
            content.tone == WidgetTone.CHARGING -> R.drawable.ic_widget_charging
            else -> R.drawable.ic_widget_battery
        })
        setInt(R.id.widget_icon, "setColorFilter", ink)
        setColorStateList(R.id.widget_icon, "setBackgroundTintList", ColorStateList.valueOf(Color.argb(0x26, Color.red(ink), Color.green(ink), Color.blue(ink))))
        val texts = if (compact) listOf(R.id.widget_level, R.id.widget_state) else listOf(R.id.widget_level, R.id.widget_state, R.id.widget_rate)
        for (id in texts) setTextColor(id, ink)
        setTextViewText(R.id.widget_level, content.level)
        setTextViewText(R.id.widget_state, if (compact) content.state else "${content.state} · ${content.temperature}")
        if (!compact) {
            setTextViewText(R.id.widget_rate, content.rate)
            setProgressBar(R.id.widget_bar, 100, content.percent, false)
            setColorStateList(R.id.widget_bar, "setProgressTintList", ColorStateList.valueOf(ink))
            setColorStateList(R.id.widget_bar, "setProgressBackgroundTintList", ColorStateList.valueOf(Color.argb(0x3D, Color.red(ink), Color.green(ink), Color.blue(ink))))
        }
        setContentDescription(root, "${content.state}. Battery ${content.level}. ${content.rate}. ${content.temperature}")
        setOnClickPendingIntent(root, context.openBattery())
    }

/**
 * The picture the widget picker shows: the real layout filled with an example, so the picker shows the widget and not a stand-in.
 * Asked once per app version (the system limits how often a preview may be set).
 */
internal fun publishWidgetPreview(context: Context) {
    val prefs = context.getSharedPreferences("widget_preview", Context.MODE_PRIVATE)
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0L)
    if (prefs.getLong("version", -1L) == version) return
    val example = WidgetContent("78%", "Last charge · 18.4 W", "29.0 °C", WidgetTone.CHARGING, "Charging", 78)
    val ok = runCatching {
        AppWidgetManager.getInstance(context).setWidgetPreview(ComponentName(context, BatteryWidget::class.java),
            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD, sizedViews(context, example))
    }.getOrDefault(false)
    if (ok) prefs.edit { putLong("version", version) }
}
