package ua.olex.battery.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Finds and clicks again when the node went stale: the bar animates while a page changes. */
private fun UiDevice.clickWhenStable(selector: BySelector, attempts: Int = 5) {
    repeat(attempts) {
        waitForIdle()
        val node = wait(Until.findObject(selector), 8_000)
        checkNotNull(node) { "Not found: $selector" }
        try {
            node.click()
            return
        } catch (_: StaleObjectException) {
            // The node was replaced by a recomposition: look it up again.
        }
    }
    error("Could not click $selector after $attempts attempts")
}

@RunWith(AndroidJUnit4::class)
class BatteryProfile {
    @get:Rule val profile = BaselineProfileRule()

    @Test fun startup() {
        profile.collect(packageName = "ua.olex.battery", includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait()
            check(device.wait(Until.hasObject(By.desc("Settings")), 8_000))
        }
    }

    @Test fun navigation() {
        profile.collect(packageName = "ua.olex.battery", includeInStartupProfile = false) {
            pressHome()
            startActivityAndWait()
            device.clickWhenStable(By.desc("Settings"))
            check(device.wait(Until.hasObject(By.text("Units and capacity")), 8_000))
            device.pressBack()
            device.clickWhenStable(By.text("Charging"))
            check(device.wait(Until.hasObject(By.text("Charger check")), 8_000))
        }
    }
}
