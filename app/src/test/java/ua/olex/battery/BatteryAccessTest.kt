package ua.olex.battery

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ua.olex.family.FamilyTheme
import ua.olex.battery.ui.BatteryScreen
import ua.olex.battery.ui.Page

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatteryAccessTest {
    @get:Rule val compose = createComposeRule()

    @Test fun nowHeaderActionsExposeLabelsWith48DpTargets() {
        compose.setContent { FamilyTheme { BatteryScreen(Page.NOW) } }
        for (label in listOf("Drain", "Settings")) {
            val action = compose.onNodeWithContentDescription(label).assertHasClickAction()
            val bounds = action.getUnclippedBoundsInRoot()
            assertTrue("$label is too small", (bounds.right - bounds.left).value >= 48 && (bounds.bottom - bounds.top).value >= 48)
        }
    }

    @Test fun mainTextColorPairsMeetContrastInBothThemes() {
        compose.setContent {
            for (dark in listOf(false, true)) {
                FamilyTheme(dark = dark) {
                    val colors = MaterialTheme.colorScheme
                    SideEffect {
                        assertTrue(contrast(colors.onPrimaryContainer, colors.primaryContainer) >= 4.5)
                        assertTrue(contrast(colors.onSurface, colors.surfaceContainer) >= 4.5)
                        assertTrue(contrast(colors.onSurface, if (dark) colors.surfaceContainerHigh else colors.surfaceBright) >= 4.5)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun contrast(a: Color, b: Color): Double {
        val luminance = listOf(a.luminance().toDouble(), b.luminance().toDouble()).sorted()
        return (luminance[1] + 0.05) / (luminance[0] + 0.05)
    }
}
