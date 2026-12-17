package ua.olex.battery.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import ua.olex.battery.model.BatteryState
import ua.olex.battery.model.PlugType
import ua.olex.battery.model.Sample
import ua.olex.battery.model.signedCurrent

enum class Health { GOOD, OVERHEAT, DEAD, OVER_VOLTAGE, FAILURE, COLD }

data class Reading(val sample: Sample, val averageCurrentUa: Int?, val health: Health?, val cycleCount: Int?)

class BatteryReader(context: Context) {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(BatteryManager::class.java)

    fun read(nowMs: Long = System.currentTimeMillis()): Reading {
        // A null receiver only retrieves the sticky broadcast; it does not register a listener.
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val current = property(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val average = property(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        val counter = property(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        return decodeReading(nowMs, intent, current, average, counter)
    }

    private fun property(id: Int): Int? = try {
        manager?.getIntProperty(id)?.takeUnless { it == Int.MIN_VALUE }
    } catch (_: SecurityException) {
        null
    }
}

internal fun decodeReading(
    nowMs: Long,
    intent: Intent?,
    current: Int?,
    average: Int?,
    counter: Int?,
): Reading {
    fun extra(key: String): Int? = intent?.getIntExtra(key, Int.MIN_VALUE)?.takeUnless { it == Int.MIN_VALUE }
    val reportedState = when (extra(BatteryManager.EXTRA_STATUS)) {
        BatteryManager.BATTERY_STATUS_CHARGING -> BatteryState.CHARGING
        BatteryManager.BATTERY_STATUS_DISCHARGING -> BatteryState.DISCHARGING
        BatteryManager.BATTERY_STATUS_FULL -> BatteryState.FULL
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> BatteryState.IDLE
        else -> BatteryState.UNKNOWN
    }
    val plug = when (extra(BatteryManager.EXTRA_PLUGGED)) {
        0 -> PlugType.NONE
        BatteryManager.BATTERY_PLUGGED_AC -> PlugType.AC
        BatteryManager.BATTERY_PLUGGED_USB -> PlugType.USB
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> PlugType.WIRELESS
        BatteryManager.BATTERY_PLUGGED_DOCK -> PlugType.DOCK
        else -> PlugType.UNKNOWN
    }
    // A sticky broadcast can still say CHARGING after the source has gone away.
    // Keep the raw sensor data, but wait for a coherent status before signing current.
    val state = if (plug == PlugType.NONE && reportedState == BatteryState.CHARGING) {
        BatteryState.UNKNOWN
    } else reportedState
    val health = when (extra(BatteryManager.EXTRA_HEALTH)) {
        BatteryManager.BATTERY_HEALTH_GOOD -> Health.GOOD
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> Health.OVERHEAT
        BatteryManager.BATTERY_HEALTH_DEAD -> Health.DEAD
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> Health.OVER_VOLTAGE
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> Health.FAILURE
        BatteryManager.BATTERY_HEALTH_COLD -> Health.COLD
        else -> null
    }
    val scale = extra(BatteryManager.EXTRA_SCALE)?.takeIf { it > 0 }
    val level = scale?.let { max -> extra(BatteryManager.EXTRA_LEVEL)?.takeIf { it in 0..max }?.let {
        ((it * 100L + max / 2) / max).toInt()
    } }
    val sample = Sample(
        timeMs = nowMs,
        level = level,
        counterUah = counter?.takeIf { it > 0 }?.toLong(),
        currentUa = signedCurrent(current, state),
        voltageMv = extra(BatteryManager.EXTRA_VOLTAGE)?.takeIf { it > 0 },
        temperatureC = extra(BatteryManager.EXTRA_TEMPERATURE)?.let { it / 10.0 },
        state = state,
        plug = plug,
        rawCurrentUa = current?.takeUnless { it == Int.MIN_VALUE },
    )
    return Reading(sample, signedCurrent(average, state), health, extra(BatteryManager.EXTRA_CYCLE_COUNT)?.takeIf { it >= 0 })
}
