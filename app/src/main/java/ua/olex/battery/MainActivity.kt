package ua.olex.battery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import ua.olex.battery.charging.ChargingWorker
import ua.olex.battery.ui.AppTheme
import ua.olex.battery.ui.BatteryRoot
import ua.olex.battery.ui.LocalPowerSave
import ua.olex.battery.ui.rememberPowerSave

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ChargingWorker.arm(applicationContext)
        var composed = false
        SplashHandoff.install(this) { composed }
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalPowerSave provides rememberPowerSave()) {
                    BatteryRoot()
                }
                SideEffect { composed = true }
            }
        }
    }
}
