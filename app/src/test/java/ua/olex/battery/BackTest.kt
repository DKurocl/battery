package ua.olex.battery

import android.graphics.Bitmap
import androidx.activity.BackEventCompat
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Back on the real activity: a page closes to the page before it, and the Back gesture shows that page under the one being pulled away. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>()

    private fun back() { screen.runOnUiThread { screen.activity.onBackPressedDispatcher.onBackPressed() } }

    @Test fun backClosesSettingsAndItsPagesOneByOne() {
        screen.onNodeWithContentDescription("Settings").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Units and capacity").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Temperature unit").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Celsius").assertIsDisplayed()
        back(); screen.waitForIdle()
        screen.onNodeWithText("Temperature unit").assertIsDisplayed()
        back(); screen.waitForIdle()
        screen.onNodeWithText("Units and capacity").assertIsDisplayed()
        back(); screen.waitForIdle()
        screen.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }

    /** Frames of the Back gesture on the Temperature unit page: held at 0 to 100 %, then let go, with Units and capacity showing under it. */
    @Test fun filmsThePredictiveBack() {
        screen.onNodeWithContentDescription("Settings").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Units and capacity").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Temperature unit").performClick()
        screen.waitForIdle()
        screen.mainClock.autoAdvance = false
        val frames = ArrayList<Bitmap>()
        fun grab() { frames += screen.onRoot().captureToImage().asAndroidBitmap() }
        fun event(progress: Float) = BackEventCompat(10f, 900f + progress * 60f, progress, BackEventCompat.EDGE_LEFT)
        val dispatcher = screen.activity.onBackPressedDispatcher
        screen.runOnUiThread { dispatcher.dispatchOnBackStarted(event(0f)) }
        screen.mainClock.advanceTimeBy(32)
        for (p in listOf(0.25f, 0.5f, 0.75f, 1f)) {
            screen.runOnUiThread { dispatcher.dispatchOnBackProgressed(event(p)) }
            screen.mainClock.advanceTimeBy(32); grab()
        }
        screen.runOnUiThread { dispatcher.onBackPressed() }
        for (i in 0 until 7) { screen.mainClock.advanceTimeBy(40); grab() }
        val w = frames[0].width / 3
        val h = frames[0].height / 3
        val sheet = Bitmap.createBitmap(w * 6, h * 2, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(sheet)
        frames.forEachIndexed { i, b -> c.drawBitmap(Bitmap.createScaledBitmap(b, w, h, true), ((i % 6) * w).toFloat(), ((i / 6) * h).toFloat(), null) }
        File("build/reports/morph").apply { mkdirs() }.resolve("battery-back-film.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
