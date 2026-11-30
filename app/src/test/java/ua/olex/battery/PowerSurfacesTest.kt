package ua.olex.battery

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ua.olex.battery.data.TemperatureUnit
import ua.olex.battery.model.Sample
import ua.olex.battery.surfaces.PowerSurfaces
import ua.olex.battery.surfaces.widgetViews

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PowerSurfacesTest {
    private val sample = Sample(0, 78, null, 1_800_000, 4000, 28.0)

    @Test fun formatsVisibleTileValuesAndLevelAlerts() {
        assertEquals("78% · 7.2 W", PowerSurfaces.tileSubtitle(sample))
        assertEquals("Not available", PowerSurfaces.tileSubtitle(Sample(0, null, null)))
        assertFalse(PowerSurfaces.levelReached(79, 80))
        assertFalse(PowerSurfaces.levelReached(90, null))
        assertTrue(PowerSurfaces.levelReached(80, 80))
        assertTrue(PowerSurfaces.levelReached(81, 80))
    }

    @Test fun rendersActualWidgetLayoutInBothThemes() {
        val app: Application = RuntimeEnvironment.getApplication()
        val output = File("build/reports/battery-gallery").apply { mkdirs() }
        for (theme in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers("+$theme")
            val content = PowerSurfaces.widgetContent(sample, 7.2, TemperatureUnit.CELSIUS)
            val view = widgetViews(app, content).apply(app, FrameLayout(app))
            assertEquals("78%", view.findViewById<TextView>(R.id.widget_level).text.toString())
            assertEquals("Last charge · 7.2 W", view.findViewById<TextView>(R.id.widget_rate).text.toString())
            assertEquals("28.0 °C", view.findViewById<TextView>(R.id.widget_temperature).text.toString())
            val width = 400
            val height = 245
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
            val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(output, "widget-$theme.png").outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
}
