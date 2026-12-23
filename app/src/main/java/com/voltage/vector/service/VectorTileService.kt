package com.voltage.vector.service

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.voltage.vector.MainActivity

class VectorTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val isRunning = isVpnRunning()

        if (isRunning) {
            val stopIntent = Intent(this, VectorVpnService::class.java).apply {
                action = VectorVpnService.ACTION_STOP
            }
            startService(stopIntent)
            setTileUi(false)
        } else {
            val prepareIntent = VpnService.prepare(this)
            if (prepareIntent != null) {
                val openApp = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pendingIntent = PendingIntent.getActivity(
                        this,
                        0,
                        openApp,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    startActivityAndCollapse(pendingIntent)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(openApp)
                }
            } else {
                val mode = com.voltage.vector.data.VectorRepository(this).loadSettings().routingMode.key
                val startIntent = Intent(this, VectorVpnService::class.java).apply {
                    action = VectorVpnService.ACTION_START
                    putExtra(VectorVpnService.EXTRA_MODE, mode)
                }
                startForegroundService(startIntent)
                setTileUi(true)
            }
        }
    }

    private fun isVpnRunning(): Boolean {
        return getSharedPreferences("vector_state", MODE_MULTI_PROCESS)
            .getBoolean(VectorVpnService.EXTRA_IS_RUNNING, false)
    }

    private fun updateTileState() {
        setTileUi(isVpnRunning())
    }

    private fun setTileUi(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Vector"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "Активен" else "Отключён"
        }
        tile.updateTile()
    }
}
