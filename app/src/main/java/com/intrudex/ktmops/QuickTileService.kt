package com.intrudex.ktmops

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
class QuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this, 3001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val ui = ScheduleWidgetProvider.currentUiState(this)
        val room = if (ui.roomText.isNotBlank()) " (${ui.roomText})" else ""
        tile.label = "${ui.mainTitle}$room"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val timeStr = if (ui.ringUnit.isNotBlank()) "${ui.ringText} ${ui.ringUnit.lowercase()}" else ui.ringText
            tile.subtitle = timeStr
        }
        tile.state = if (ui.mode == "lesson" || ui.mode == "break") Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
