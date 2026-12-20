package com.skydroid.app.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.skydroid.app.SkydroidApplication

class SkydroidTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val session = (application as SkydroidApplication).session
        if (session.state.value.isRunning) session.stop() else session.start()
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val session = (application as SkydroidApplication).session
        val running = session.state.value.isRunning
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (running) "Skydroid Active" else "Skydroid"
        tile.updateTile()
    }
}
