package ua.olex.battery

import android.app.Application
import androidx.work.Configuration
import ua.olex.battery.charging.DrainTracker
import ua.olex.battery.surfaces.WidgetPublisher
import ua.olex.battery.data.BatteryDatabase
import ua.olex.battery.data.BatteryReader
import ua.olex.battery.data.SettingsStore

class BatteryApp : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration by lazy { Configuration.Builder().build() }

    val reader by lazy { BatteryReader(this) }
    internal val drain by lazy { DrainTracker(this, reader) }
    internal val widgets by lazy { WidgetPublisher(this) }
    val database by lazy { BatteryDatabase.open(this) }
    val settings by lazy { SettingsStore(this) }
}
