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
import ua.olex.battery.model.batteryReport
import ua.olex.battery.model.ChargeBand
import ua.olex.battery.model.ChargeLog
import ua.olex.battery.model.MeasuredBand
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
@Config(sdk = [35], qualifiers = "w448dp-h997dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatteryGalleryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rendersEveryPageInBothThemesAndFontSizes() {
        val page = mutableStateOf(Page.NOW)
        val dark = mutableStateOf(false)
        val font = mutableStateOf(1f)
        val empty = mutableStateOf(false)
        val row = SessionRow(1, 1_788_888_888_000, 38, PlugType.AC, endedAt = 1_788_890_988_000, endLevel = 81)
        val entry = HistoryEntry(row, SessionStats(1, 18.7, 36.8, 8.8, 2_100_000, 1_900_000, 4_050_000), "Desk 45 W")
        val points = List(71) { index ->
            val amps = (4_450_000 - index * 16_000 - (index - 42).coerceAtLeast(0) * 65_000 +
                160_000 * kotlin.math.sin(index * .56)).toInt()
            Sample(row.startedAt + 30_000 * index, 38 + (43 * index / 70), 1_900_000 + index * 30_714L,
                amps, 4070, 31.4 + index.coerceAtMost(54) / 10.0, BatteryState.CHARGING, PlugType.AC)
        }
        val current = Reading(points[31].copy(currentUa = 3_940_000), 3_750_000, Health.GOOD, 125)
        val trace = List(60) { i -> 3700.0 + 135 * kotlin.math.sin(i * .2) + 43 * kotlin.math.cos(i * .94) + i * 4 }
            .toMutableList().apply { this[59] = 3940.0 }
        val earlier = HistoryEntry(
            row.copy(id = 2, plug = PlugType.WIRELESS, startedAt = row.startedAt - 43_200_000, endedAt = row.startedAt - 40_000_000),
            SessionStats(2, 12.0, 34.0, 10.4, 3_200_000, 900_000, 3_900_000), "Pixelsnap stand",
        )
        val history = History(listOf(entry, earlier), Capacity(4970.0, 4800.0, 5160.0, 3), listOf(5160.0, 4800.0, 4970.0),
            listOf(row.startedAt - 25_920_000_000L, row.startedAt - 12_960_000_000L, row.startedAt))
        val report = batteryReport(List(12) { index ->
            val stamp = row.startedAt - index * 86_400_000L
            val wireless = index % 2 == 0
            val minutes = when {
                index == 0 -> 57
                wireless -> 42 + (index % 3 - 1) * 6
                else -> 30 + index % 4
            }
            ChargeLog(stamp, stamp + minutes * 60_000L, 20, 80,
                if (wireless) PlugType.WIRELESS else PlugType.AC,
                ChargeBand.entries.map { band ->
                    MeasuredBand(band, minutes * 1000L * (band.end - band.start), if (wireless) 38.5 else 34.2)
                })
        }, row.startedAt + 3_600_000L)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, font.value)) {
                FamilyTheme(dark = dark.value) {
                    BatteryScreen(
                        page = page.value,
                        report = if (empty.value) null else report,
                        live = if (empty.value) Live(Reading(Sample(0, null, null), null, null, null))
                        else Live(current, trace, 18 * 60_000L, chargeTarget = 80),
                        history = if (empty.value) History() else history,
                        settings = BatterySettings(designMah = 5200, notificationLevel = 80),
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
            for (target in listOf(Page.NOW, Page.HEALTH, Page.CHARGING, Page.CHARGERS, Page.DRAIN, Page.SESSION, Page.INSIGHTS)) {
                render(target, theme, 1f, true)
            }
        }
    }

    /** The Now page in each charging, thermal and power mode. */
    @Test fun rendersNowInEveryColourState() {
        val state = mutableStateOf(0)
        val dark = mutableStateOf(false)
        fun sample(level: Int, current: Int, temp: Double, st: BatteryState, plug: PlugType) =
            Sample(1_788_888_888_000, level, 1_800_000, current, 4000, temp, st, plug)
        val cases = listOf(
            "idle" to (Sample(0, 80, null, null, 4030, 28.5, BatteryState.IDLE, PlugType.AC, 1200) to false),
            "full" to (sample(100, 0, 28.5, BatteryState.FULL, PlugType.WIRELESS) to false),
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
                    BatteryScreen(Page.NOW, live = Live(reading, List(60) { i -> sample.currentUa?.let { if (it == 0) 0.0 else it / 1000.0 + 64 * kotlin.math.sin(i * .3) } },
                        targetInMs = (38 * 60_000L).takeIf { sample.state == BatteryState.CHARGING }, emptyInMs = (6 * 3_600_000L + 20 * 60_000L).takeIf { sample.state == BatteryState.DISCHARGING }), settings = BatterySettings(designMah = 5200))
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
