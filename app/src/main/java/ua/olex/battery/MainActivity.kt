package ua.olex.battery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import ua.olex.battery.charging.ChargingWorker
import androidx.compose.ui.Modifier
import ua.olex.battery.ui.BatteryRoot
import ua.olex.family.FamilyTheme
import ua.olex.family.LocalPowerSave
import ua.olex.family.RevealState
import ua.olex.family.SplashHandoff
import ua.olex.family.rememberPowerSave
import ua.olex.family.splashReveal

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ChargingWorker.arm(applicationContext)
        ua.olex.battery.surfaces.publishWidgetPreview(applicationContext)
        val reveal = RevealState(1f)
        SplashHandoff.install(this, reveal)
        setContent {
            FamilyTheme {
                CompositionLocalProvider(LocalPowerSave provides rememberPowerSave()) {
                    BatteryRoot(modifier = Modifier.splashReveal(reveal), initialTab = intent.getStringExtra("tab"))
                }
            }
        }
    }
}
