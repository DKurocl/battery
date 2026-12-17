package ua.olex.battery

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import ua.olex.battery.ui.Brief
import ua.olex.battery.ui.SummaryCard
import ua.olex.battery.model.ChargeBand
import ua.olex.battery.model.MeasuredBand
import ua.olex.battery.model.ChargeLog
import ua.olex.battery.model.batteryReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.data.SessionRow
import ua.olex.battery.data.SessionStats
import ua.olex.battery.data.TemperatureUnit
import ua.olex.battery.model.PlugType
import ua.olex.battery.model.Sample
import ua.olex.battery.ui.BatteryScreen
import ua.olex.battery.ui.History
import ua.olex.battery.ui.HistoryEntry
import ua.olex.battery.ui.Page
import ua.olex.battery.ui.isPixel10ProXl
import ua.olex.family.FamilyTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w448dp-h997dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InspectionTest {
    @get:Rule val screen = createComposeRule()
    private val row = SessionRow(11, 0, 45, PlugType.AC, endedAt = 90_000, endLevel = 50)
    private val stats = SessionStats(11, 12.0, 40.5, 0.3, 90_000, null, null, 50, 50)
    private val entry = HistoryEntry(row, stats, "Desk")
    private val other = HistoryEntry(row.copy(id = 8, plug = PlugType.WIRELESS, startedAt = -300_000, endedAt = -200_000),
        stats.copy(sessionId = 8, peakWatts = 8.0), "Stand")

    @Test fun selectedMomentIsPreservedBetweenUnitsAndGaps() {
        val points = listOf(
            Sample(0, 45, null, 3_000_000, 4000, 30.0),
            Sample(30_000, 47, null, 2_500_000, 4000, null),
            Sample(90_000, 50, null, 2_000_000, 4000, 35.0),
        )
        screen.setContent {
            FamilyTheme {
                BatteryScreen(Page.SESSION, selected = entry, points = points,
                    settings = BatterySettings(temperature = TemperatureUnit.FAHRENHEIT))
            }
        }
        screen.onNodeWithContentDescription("Power, 8.0\u00a0W at", substring = true).performTouchInput {
            click(Offset(width * .34f, center.y))
        }
        screen.onNodeWithText("10.0\u00a0W").assertIsDisplayed()
        screen.onNodeWithText("Level").performClick()
        screen.onNodeWithText("47%").assertIsDisplayed()
        screen.onNodeWithText("Temp").performClick()
        screen.onNodeWithText("Not available").assertIsDisplayed()
        screen.onNodeWithContentDescription("Temp, Not available at", substring = true).performTouchInput {
            click(Offset(0f, center.y))
        }
        screen.onNodeWithText("86.0\u00a0°F").assertIsDisplayed()
        val actions = screen.onNodeWithContentDescription("Temp, 86.0\u00a0°F at", substring = true)
            .fetchSemanticsNode().config[SemanticsActions.CustomActions]
        screen.runOnIdle {
            assertFalse(actions.single { it.label == "Previous reading" }.action())
            assertTrue(actions.single { it.label == "Next reading" }.action())
        }
        screen.onNodeWithText("Not available").assertIsDisplayed()
    }

    @Test fun wirelessFilterKeepsOnlyMatchingSessionsAndOpensTheRightId() {
        var selected = -1L
        screen.setContent {
            FamilyTheme {
                ua.olex.battery.ui.BatteryPage(Page.CHARGING, history = History(listOf(entry, other)), open = { selected = it })
            }
        }
        screen.onNodeWithText("Wireless").performClick()
        screen.onNodeWithText("Desk").assertDoesNotExist()
        screen.onNodeWithText("Stand").performClick()
        assertEquals(8L, selected)
        screen.onNodeWithText("All").performClick()
        screen.onNodeWithText("Desk").assertIsDisplayed()
    }

    @Test fun openSessionsDoNotChangeComparisons() {
        val pending = entry.copy(row = row.copy(endedAt = null, endLevel = null),
            stats = stats.copy(peakWatts = 25.0, maxLevel = 100))
        val history = History(listOf(pending, other))
        assertEquals(listOf("Stand"), history.chargers.map { it.name })
        assertEquals(1, history.hotSessions)
        assertEquals(0, history.sessionsAbove90)
    }

    @Test fun changeComparisonAndInspectOneDay() {
        val now = 1_800_000_000_000L
        val report = batteryReport(List(4) { i ->
            val time = now - i * 86_400_000L
            ChargeLog(time - 3_600_000, time, 20, 80, PlugType.AC, listOf(
                MeasuredBand(ChargeBand.FULL, if (i == 0) 3_000_000 else 2_000_000, 36.0),
                MeasuredBand(ChargeBand.TOP, 600_000, 34.0),
            ))
        }, now, java.time.ZoneOffset.UTC)
        screen.setContent { FamilyTheme { BatteryScreen(Page.INSIGHTS, report = report) } }
        screen.onNodeWithContentDescription("Mon, Jan 11", substring = true).performClick()
        screen.onNodeWithText("Mon, Jan 11 ·", substring = true).assertIsDisplayed()
        screen.onNodeWithText("Charging took longer than usual").performScrollTo().assertIsDisplayed()
        screen.onNodeWithText("60% to 80%").performScrollTo().performClick()
        screen.onNodeWithText("Charging took longer than usual").assertDoesNotExist()
        screen.onNodeWithText("From 60% to 80%").performScrollTo().assertIsDisplayed()
    }

    @Test fun nanoRequiresTapAndSeparateDownloadConsent() {
        val requests = mutableListOf<Boolean>()
        screen.setContent {
            FamilyTheme {
                SummaryCard(listOf("First fact", "Second fact")) { _, lines, download, _ ->
                    requests += download
                    if (download) Brief.Summary(lines.reversed()) else Brief.DownloadOffer
                }
            }
        }
        screen.runOnIdle { assertTrue(requests.isEmpty()) }
        screen.onNodeWithText("Explain my battery usage").performClick()
        screen.onNodeWithText("Download and summarize").assertIsDisplayed()
        screen.runOnIdle { assertEquals(listOf(false), requests) }
        screen.onNodeWithText("Download and summarize").performClick()
        screen.onNodeWithText("Second fact").assertIsDisplayed()
        screen.runOnIdle { assertEquals(listOf(false, true), requests) }
    }

    @Test fun cancellationStopsPendingSummaryAndNoResultIsInvented() {
        var stopped = false
        screen.setContent {
            FamilyTheme {
                SummaryCard(listOf("First fact", "Second fact")) { _, _, _, update ->
                    update(Brief.Summarizing)
                    try {
                        kotlinx.coroutines.awaitCancellation()
                    } finally {
                        stopped = true
                    }
                }
            }
        }
        screen.onNodeWithText("Explain my battery usage").performClick()
        screen.onNodeWithText("Cancel").performClick()
        screen.onNodeWithText("Explain my battery usage").assertIsDisplayed()
        screen.onNodeWithText("First fact").assertDoesNotExist()
        screen.runOnIdle { assertTrue(stopped) }
    }

    @Test fun hardwarePresetAndMemoryFallbackAreConservative() {
        assertTrue(isPixel10ProXl("Google", "Pixel 10 Pro XL"))
        assertFalse(isPixel10ProXl("Google", "Pixel 10 Pro"))
        assertFalse(isPixel10ProXl("Google", "Pixel 9 Pro XL"))
        assertFalse(nearBudget(-1, 2048))
        assertFalse(nearBudget(100, 89))
        assertTrue(nearBudget(100, 90))
        assertEquals(512, org.robolectric.RuntimeEnvironment.getApplication().exportBatchSize())
    }
}
