package ua.olex.battery

import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser

/** The launcher shortcuts open their tab, and every shortcut names a tab the app has. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShortcutTest {
    @get:Rule val screen = createEmptyComposeRule()

    private fun open(tab: String?) = ActivityScenario.launch<MainActivity>(
        Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).apply { if (tab != null) putExtra("tab", tab) })

    @Test fun healthShortcutOpensHealth() {
        open("HEALTH").use {
            screen.waitForIdle()
            // Settings sits only in the Now tab's top bar.
            screen.onAllNodesWithContentDescription("Settings").assertCountEquals(0)
            val content = androidx.compose.ui.test.hasText("Estimated health")
                .or(androidx.compose.ui.test.hasText("Learning your battery"))
                .or(androidx.compose.ui.test.hasText("Estimated full capacity"))
            screen.waitUntil(timeoutMillis = 5000) { screen.onAllNodes(content).fetchSemanticsNodes().isNotEmpty() }
            screen.onNode(content).assertExists()
        }
    }

    @Test fun noShortcutOpensNow() {
        open(null).use {
            screen.waitForIdle()
            screen.onAllNodesWithContentDescription("Settings").assertCountEquals(1)
        }
    }

    @Test fun everyShortcutNamesATab() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val parser = context.resources.getXml(R.xml.shortcuts)
        val tabs = ArrayList<String>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "extra")
                tabs += parser.getAttributeValue("http://schemas.android.com/apk/res/android", "value")
        }
        check(tabs == listOf("CHARGING", "HEALTH")) { "shortcuts: $tabs" }
        tabs.forEach { name -> check(ua.olex.battery.ui.topPages.any { it.name == name }) { "no tab $name" } }
    }
}
