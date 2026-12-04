package ua.olex.battery.surfaces

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ua.olex.battery.BatteryApp
import ua.olex.battery.R
import ua.olex.battery.model.BatteryState

class BatteryTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val sample = (application as BatteryApp).reader.read().sample
        tile.subtitle = PowerSurfaces.tileSubtitle(sample)
        tile.contentDescription = "Battery, ${tile.subtitle}"
        // One icon per state, so the tile reads without its subtitle: charging, on battery, or too hot.
        tile.icon = Icon.createWithResource(this, when {
            (sample.temperatureC ?: 0.0) >= 40.0 -> R.drawable.ic_widget_hot
            sample.state == BatteryState.CHARGING -> R.drawable.ic_widget_charging
            else -> R.drawable.ic_widget_battery
        })
        tile.state = if (sample.state == BatteryState.CHARGING) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() { startActivityAndCollapse(openBattery()) }
}
