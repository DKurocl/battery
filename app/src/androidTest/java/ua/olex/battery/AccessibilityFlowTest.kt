package ua.olex.battery

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccessibilityFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun navigateSettingsWithAccessibilityChecksEnabled() {
        compose.enableAccessibilityChecks()
        compose.onNodeWithContentDescription("Settings").performClick()
        // Let the page arrive before the next check looks at it: the checks measure what is on screen at that moment.
        Thread.sleep(1_500)
        compose.waitForIdle()
        // Every node over the top-left corner, with its bounds, for the record in logcat.
        for (root in compose.onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true).fetchSemanticsNodes()) {
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode, depth: Int) {
                val b = n.boundsInWindow
                if (b.left < 80f && b.top < 120f) android.util.Log.i("BatteryTree", "  ".repeat(depth) + "${n.id} $b ${n.config}")
                n.children.forEach { walk(it, depth + 1) }
            }
            walk(root, 0)
        }
        // Charging settings come first, so on a small screen the display rows sit below the fold.
        compose.onNodeWithText("Temperature unit").performScrollTo().performClick()
        compose.onNodeWithText("Fahrenheit").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Fahrenheit").performScrollTo().assertIsDisplayed()
    }
}
