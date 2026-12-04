package ua.olex.battery

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.data.Health
import ua.olex.battery.data.Reading
import ua.olex.battery.data.SessionRow
import ua.olex.battery.data.SessionStats
import ua.olex.battery.model.BatteryState
import ua.olex.battery.model.Capacity
import ua.olex.battery.model.PlugType
import ua.olex.battery.model.Sample
import ua.olex.family.FamilyTheme
import ua.olex.battery.ui.BatteryScreen
import ua.olex.battery.ui.History
import ua.olex.battery.ui.HistoryEntry
import ua.olex.battery.ui.Live
import ua.olex.battery.ui.Page

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatteryGalleryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rendersEveryPageInBothThemesAndFontSizes() {
        val page = mutableStateOf(Page.NOW)
        val dark = mutableStateOf(false)
        val font = mutableStateOf(1f)
        val empty = mutableStateOf(false)
        val row = SessionRow(1, 1_788_888_888_000, 38, PlugType.AC, endedAt = 1_788_891_000_000, endLevel = 81)
        val entry = HistoryEntry(row, SessionStats(1, 18.7, 41.2, 9.8, 2_110_000, 1_800_000, 3_900_000), "Desk 45 W")
        val points = List(12) { index ->
            Sample(row.startedAt + 30_000 * index, 38 + index, 1_800_000 + index * 20_000L,
                2_400_000 - index * 70_000, 4070, 39.4 + index / 10.0, BatteryState.CHARGING, PlugType.AC)
        }
        val current = Reading(points.last(), 2_400_000, Health.GOOD, 125)
        val earlier = HistoryEntry(
            row.copy(id = 2, startedAt = row.startedAt - 43_200_000, endedAt = row.startedAt - 40_000_000),
            SessionStats(2, 12.0, 34.0, 10.4, 3_200_000, 900_000, 3_900_000), "Car USB",
        )
        val history = History(listOf(entry, earlier), Capacity(4970.0, 4800.0, 5160.0, 3), listOf(5160.0, 4800.0, 4970.0))
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, font.value)) {
                FamilyTheme(dark = dark.value) {
                    BatteryScreen(
                        page = page.value,
                        live = if (empty.value) Live() else Live(current, points.map { it.currentUa?.div(1000.0) }, 38 * 60_000L),
                        history = if (empty.value) History() else history,
                        settings = BatterySettings(designMah = 5000, notificationLevel = 80),
                        selected = if (empty.value) null else entry,
                        points = points,
                    )
                }
            }
        }
        val folder = File("build/reports/battery-gallery").apply { mkdirs() }
        fun render(target: Page, theme: Boolean, fontScale: Float, noData: Boolean) {
            compose.runOnIdle {
                page.value = target
                dark.value = theme
                font.value = fontScale
                empty.value = noData
            }
            compose.onAllNodes(hasText(target.title)).onFirst().assertIsDisplayed()
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            val name = "${target.name.lowercase()}-${if (theme) "dark" else "light"}-${fontScale.toInt()}${if (noData) "-empty" else ""}.png"
            File(folder, name).outputStream().use { out -> check(image.compress(Bitmap.CompressFormat.PNG, 100, out)) }
        }

        for (theme in listOf(false, true)) {
            for (scale in listOf(1f, 2f)) {
                for (target in Page.entries) render(target, theme, scale, false)
            }
            for (target in listOf(Page.NOW, Page.HEALTH, Page.CHARGING, Page.CHARGERS, Page.DRAIN, Page.SESSION)) {
                render(target, theme, 1f, true)
            }
        }
    }

    /** The Now page in each state that has its own colour: charging (green), hot (red), low (red), Battery Saver (amber), plain battery (the wallpaper's tone). */
    @Test fun rendersNowInEveryColourState() {
        val state = mutableStateOf(0)
        val dark = mutableStateOf(false)
        fun sample(level: Int, current: Int, temp: Double, st: BatteryState, plug: PlugType) =
            Sample(1_788_888_888_000, level, 1_800_000, current, 4000, temp, st, plug)
        val cases = listOf(
            "charging" to (sample(49, 1_630_000, 31.0, BatteryState.CHARGING, PlugType.AC) to false),
            "hot" to (sample(49, 1_630_000, 41.2, BatteryState.CHARGING, PlugType.AC) to false),
            "low" to (sample(12, -420_000, 29.0, BatteryState.DISCHARGING, PlugType.NONE) to false),
            "saver" to (sample(64, -300_000, 28.0, BatteryState.DISCHARGING, PlugType.NONE) to true),
            "battery" to (sample(64, -300_000, 28.0, BatteryState.DISCHARGING, PlugType.NONE) to false),
        )
        compose.setContent {
            val (sample, saver) = cases[state.value].second
            FamilyTheme(dark = dark.value) {
                CompositionLocalProvider(ua.olex.family.LocalPowerSave provides saver) {
                    val reading = Reading(sample, null, Health.GOOD, 125)
                    BatteryScreen(Page.NOW, live = Live(reading, List(12) { (sample.currentUa ?: 0) / 1000.0 + it * 8 },
                        fullInMs = (38 * 60_000L).takeIf { sample.state == BatteryState.CHARGING }, emptyInMs = (6 * 3_600_000L + 20 * 60_000L).takeIf { sample.state != BatteryState.CHARGING }), settings = BatterySettings(designMah = 5000))
                }
            }
        }
        val folder = File("build/reports/battery-gallery").apply { mkdirs() }
        for (theme in listOf(false, true)) for ((index, case) in cases.withIndex()) {
            compose.runOnIdle { state.value = index; dark.value = theme }
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            File(folder, "now-${case.first}-${if (theme) "dark" else "light"}.png").outputStream().use { out -> check(image.compress(Bitmap.CompressFormat.PNG, 100, out)) }
        }
    }
}
