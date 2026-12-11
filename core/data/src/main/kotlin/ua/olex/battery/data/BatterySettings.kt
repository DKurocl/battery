package ua.olex.battery.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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
    val hotWarning: Boolean = false,
    /** A Live Update while charging: level, watts and time to full in the status bar chip; off by default (SPEC 4). */
    val liveCharging: Boolean = false,
)

private val Context.batterySettings by preferencesDataStore("battery_settings")

class SettingsStore(context: Context) {
    private val store = context.applicationContext.batterySettings
    private val capacity = intPreferencesKey("design_capacity_mah")
    private val temperature = stringPreferencesKey("temperature_unit")
    private val notification = intPreferencesKey("notify_at_level")
    private val retention = stringPreferencesKey("retention")
    private val lastAlert = stringPreferencesKey("last_charge_alert")
    private val hot = androidx.datastore.preferences.core.booleanPreferencesKey("hot_warning")
    private val lastHot = longPreferencesKey("last_hot_warning_session")
    private val live = androidx.datastore.preferences.core.booleanPreferencesKey("live_charging")

    val settings = store.data.map {
        BatterySettings(
            designMah = it[capacity],
            temperature = TemperatureUnit.entries.firstOrNull { unit -> unit.name == it[temperature] } ?: TemperatureUnit.CELSIUS,
            notificationLevel = it[notification],
            retention = Retention.entries.firstOrNull { keep -> keep.name == it[retention] } ?: Retention.FOREVER,
            hotWarning = it[hot] ?: false,
            liveCharging = it[live] ?: false,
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
    suspend fun setHotWarning(value: Boolean) { store.edit { it[hot] = value } }
    suspend fun setLiveCharging(value: Boolean) { store.edit { it[live] = value } }

    /** One heat warning per charging session. */
    suspend fun claimHotWarning(sessionId: Long): Boolean {
        var claimed = false
        store.edit { if (it[lastHot] != sessionId) { it[lastHot] = sessionId; claimed = true } }
        return claimed
    }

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
