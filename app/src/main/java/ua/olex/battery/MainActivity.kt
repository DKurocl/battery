package ua.olex.battery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ua.olex.battery.charging.ChargingWorker
import ua.olex.battery.ui.AppTheme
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
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
                            Text(
                                text = stringResource(R.string.app_name),
                                modifier = Modifier.semantics { heading() },
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    }
                }
                SideEffect { composed = true }
            }
        }
    }
}
