package ua.olex.battery.surfaces

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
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
        AppWidgetManager.getInstance(app).updateAppWidget(ids, widgetViews(app, content))
        lastPlug = sample.plug
    }
}

internal fun widgetViews(context: Context, content: WidgetContent): RemoteViews =
    RemoteViews(context.packageName, R.layout.battery_widget).apply {
        setTextViewText(R.id.widget_level, content.level)
        setTextViewText(R.id.widget_rate, content.rate)
        setTextViewText(R.id.widget_temperature, content.temperature)
        setOnClickPendingIntent(R.id.widget_root, context.openBattery())
    }
