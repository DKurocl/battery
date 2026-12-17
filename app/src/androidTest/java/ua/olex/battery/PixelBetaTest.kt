package ua.olex.battery

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import ua.olex.battery.ui.OnDevice
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the public accessibility tree. Espresso's input bridge calls a removed
 * InputManager method on Android 18 Beta 1, before it can inspect the activity.
 */
@RunWith(AndroidJUnit4::class)
class PixelBetaTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** Only query availability. This test never downloads a model or runs inference. */
    @Test fun checkLocalModelStatus() {
        OnDevice.initialize(context)
        val model = Generation.getClient()
        try {
            val status = runBlocking { withTimeout(20_000) { model.checkStatus() } }
            assertTrue(status in listOf(FeatureStatus.UNAVAILABLE, FeatureStatus.DOWNLOADABLE,
                FeatureStatus.DOWNLOADING, FeatureStatus.AVAILABLE))
        } finally {
            model.close()
        }
    }

    @Test fun launchReadPlatformAndShowBuild() {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val activity = instrumentation.startActivitySync(intent)
        try {
            val batch = context.exportBatchSize()
            assertTrue(batch == 64 || batch == 512)
            awaitLabel("Battery insights", click = true)
            awaitLabel("Weekly report")
            awaitLabel("Back", click = true)
            awaitLabel("Settings", click = true)
            awaitLabel("About", click = true)
            awaitLabel(Build.ID)
            awaitLabel("Back", click = true)
            awaitLabel("Units and capacity")
            awaitLabel("Charging", click = true)
            awaitLabel(context.notificationAccess().summary)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun awaitLabel(label: String, click: Boolean = false) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            if (root != null && root.packageName == context.packageName) {
                var node = find(root, label)
                if (node != null && !click) return
                while (node != null) {
                    if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
                    node = node.parent
                }
            }
            SystemClock.sleep(150)
        }
        error("Could not ${if (click) "activate" else "read"} $label on ${Build.ID}")
    }

    private fun find(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.isVisibleToUser && (node.text?.contains(label) == true ||
                node.contentDescription?.contains(label) == true)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            find(child, label)?.let { return it }
        }
        return null
    }
}
