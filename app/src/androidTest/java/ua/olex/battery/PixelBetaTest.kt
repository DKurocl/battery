package ua.olex.battery

import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PixelBetaTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun launchReadPlatformAndShowBuild() {
        val context = compose.activity.applicationContext
        val io = Executors.newSingleThreadExecutor()
        try {
            val batch = io.submit(Callable { context.exportBatchSize() }).get()
            assertTrue(batch == 64 || batch == 512)
        } finally {
            io.shutdown()
        }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("About").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(Build.ID, substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Charging").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(context.notificationAccess().summary).performScrollTo().assertIsDisplayed()
    }
}
