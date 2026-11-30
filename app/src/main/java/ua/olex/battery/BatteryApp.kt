package ua.olex.battery

import android.app.Application
import ua.olex.battery.data.BatteryDatabase
import ua.olex.battery.data.BatteryReader
import ua.olex.battery.data.SettingsStore

class BatteryApp : Application() {
    val reader by lazy { BatteryReader(this) }
    val database by lazy { BatteryDatabase.open(this) }
    val settings by lazy { SettingsStore(this) }
}
