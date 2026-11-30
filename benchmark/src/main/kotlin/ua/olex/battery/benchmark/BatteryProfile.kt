package ua.olex.battery.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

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
            val settings = checkNotNull(device.wait(Until.findObject(By.desc("Settings")), 8_000))
            settings.click()
            check(device.wait(Until.hasObject(By.text("Keep history")), 8_000))
            device.pressBack()
            val charging = checkNotNull(device.wait(Until.findObject(By.text("Charging")), 8_000))
            charging.click()
            check(device.wait(Until.hasObject(By.text("Charger check")), 8_000))
        }
    }
}
