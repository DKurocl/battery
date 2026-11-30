package ua.olex.battery.surfaces

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Locale
import kotlin.math.abs
import ua.olex.battery.MainActivity
import ua.olex.battery.data.TemperatureUnit
import ua.olex.battery.model.Sample

internal object PowerSurfaces {
    fun tileSubtitle(sample: Sample): String =
        listOfNotNull(sample.level?.let { "$it%" }, sample.watts?.let { watts(it) })
            .joinToString(" · ").ifEmpty { "Not available" }

    fun widgetContent(sample: Sample, lastRate: Double?, temperatureUnit: TemperatureUnit): WidgetContent {
        val level = sample.level?.let { "$it%" } ?: "Not available"
        val rate = lastRate?.let { "Last charge · ${watts(it)}" } ?: "Charge rate unavailable"
        val temperature = sample.temperatureC?.let { value ->
            if (temperatureUnit == TemperatureUnit.FAHRENHEIT) format(value * 1.8 + 32, "°F")
            else format(value, "°C")
        } ?: "Temperature unavailable"
        return WidgetContent(level, rate, temperature)
    }

    fun levelReached(level: Int?, target: Int?): Boolean =
        level != null && target != null && level >= target

    private fun watts(value: Double): String = format(abs(value), "W")

    private fun format(value: Double, unit: String): String =
        String.format(Locale.getDefault(), "%.1f %s", value, unit)
}

internal data class WidgetContent(val level: String, val rate: String, val temperature: String)

internal fun Context.openBattery(): PendingIntent = PendingIntent.getActivity(
    this,
    0,
    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)
