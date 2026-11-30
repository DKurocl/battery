package ua.olex.battery.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

enum class TemperatureUnit { CELSIUS, FAHRENHEIT }
enum class Retention { THREE_MONTHS, TWELVE_MONTHS, FOREVER }

data class BatterySettings(
    val designMah: Int? = null,
    val temperature: TemperatureUnit = TemperatureUnit.CELSIUS,
    val notificationLevel: Int? = null,
    val retention: Retention = Retention.FOREVER,
)

private val Context.batterySettings by preferencesDataStore("battery_settings")

class SettingsStore(context: Context) {
    private val store = context.applicationContext.batterySettings
    private val capacity = intPreferencesKey("design_capacity_mah")
    private val temperature = stringPreferencesKey("temperature_unit")
    private val notification = intPreferencesKey("notify_at_level")
    private val retention = stringPreferencesKey("retention")
    private val lastAlert = stringPreferencesKey("last_charge_alert")

    val settings = store.data.map {
        BatterySettings(
            designMah = it[capacity],
            temperature = TemperatureUnit.entries.firstOrNull { unit -> unit.name == it[temperature] } ?: TemperatureUnit.CELSIUS,
            notificationLevel = it[notification],
            retention = Retention.entries.firstOrNull { keep -> keep.name == it[retention] } ?: Retention.FOREVER,
        )
    }

    suspend fun setDesignCapacity(value: Int?) {
        require(value == null || value in 1..100_000)
        saveInt(capacity, value)
    }

    suspend fun setNotificationLevel(value: Int?) {
        require(value == null || value in 1..100)
        saveInt(notification, value)
    }

    suspend fun setTemperature(value: TemperatureUnit) { store.edit { it[temperature] = value.name } }
    suspend fun setRetention(value: Retention) { store.edit { it[retention] = value.name } }

    suspend fun claimChargeAlert(sessionId: Long, level: Int): Boolean {
        val stamp = "$sessionId:$level"
        var claimed = false
        store.edit {
            if (it[lastAlert] != stamp) {
                it[lastAlert] = stamp
                claimed = true
            }
        }
        return claimed
    }

    private suspend fun saveInt(key: androidx.datastore.preferences.core.Preferences.Key<Int>, value: Int?) {
        store.edit { if (value == null) it.remove(key) else it[key] = value }
    }
}
