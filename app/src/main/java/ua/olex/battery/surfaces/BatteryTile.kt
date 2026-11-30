package ua.olex.battery.surfaces

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ua.olex.battery.BatteryApp
import ua.olex.battery.model.BatteryState

class BatteryTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val sample = (application as BatteryApp).reader.read().sample
        tile.subtitle = PowerSurfaces.tileSubtitle(sample)
        tile.contentDescription = "Battery, ${tile.subtitle}"
        tile.state = if (sample.state == BatteryState.CHARGING) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() { startActivityAndCollapse(openBattery()) }
}
