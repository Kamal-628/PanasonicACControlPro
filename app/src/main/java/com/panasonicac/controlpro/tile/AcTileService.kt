package com.panasonicac.controlpro.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.panasonicac.controlpro.data.settings.acPrefs
import com.panasonicac.controlpro.data.settings.toCached
import com.panasonicac.controlpro.work.CommandWorker
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Quick Settings tile: tap = toggle AC power. Shows last known state (cached). */
class AcTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onStartListening() {
        scope.launch {
            val c = applicationContext.acPrefs.data.first().toCached()
            qsTile?.apply {
                state = if (c?.power == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                label = "AC"
                subtitle = c?.let { "${it.target.toInt()}°C" + if (it.demo) " (demo)" else "" } ?: "Not set up"
                updateTile()
            }
        }
    }
    override fun onClick() {
        CommandWorker.enqueue(applicationContext, "toggle", "Quick tile")
        qsTile?.apply { state = if (state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE; updateTile() }
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
