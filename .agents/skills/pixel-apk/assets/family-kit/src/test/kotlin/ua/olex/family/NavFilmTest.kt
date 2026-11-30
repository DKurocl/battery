package ua.olex.family

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Frames of the bottom bar while a tab is pressed and chosen: ripple, underlay, indicator growing, the old pill shrinking. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavFilmTest {
    @get:Rule val compose = createComposeRule()

    @Test fun film() {
        var selected by mutableIntStateOf(0)
        compose.setContent { FamilyTheme(dark = false) {
            androidx.compose.material3.Surface(color = Surfaces.page) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                FamilyNavBar(listOf(NavItem("Home", "home"), NavItem("Apps", "apps"), NavItem("Books", "menu_book"), NavItem("Search", "search")), selected, { selected = it }) } } } }
        compose.mainClock.autoAdvance = false
        compose.waitForIdle()
        val frames = ArrayList<Bitmap>()
        fun grab() { frames += compose.onRoot().captureToImage().asAndroidBitmap() }
        grab()
        compose.onNodeWithText("Apps").performTouchInput { down(center) }
        for (i in 0 until 3) { compose.mainClock.advanceTimeBy(40); grab() }
        compose.onNodeWithText("Apps").performTouchInput { up() }
        for (i in 0 until 8) { compose.mainClock.advanceTimeBy(50); grab() }
        compose.mainClock.advanceTimeBy(600); grab()
        val w = frames[0].width; val h = frames[0].height
        val crop = 260
        val sheet = Bitmap.createBitmap(w, crop * frames.size / 2 + 1, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        // two columns of frames, bottom bar only
        frames.forEachIndexed { i, b -> val strip = Bitmap.createBitmap(b, 0, h - 240, w, 240); c.save(); c.scale(0.5f, 0.5f); c.drawBitmap(strip, (i % 2) * w.toFloat(), (i / 2) * 250f, null); c.restore() }
        File("build/reports/morph").apply { mkdirs() }.resolve("nav-film.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
