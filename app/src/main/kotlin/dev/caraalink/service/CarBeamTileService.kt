package dev.caraalink.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.NEARBY_PERMISSION
import dev.caraalink.ui.isCarConnected
import dev.caraalink.ui.startWireless
import java.util.concurrent.Executors

/**
 * Android Quick Settings tile letting drivers start/stop wireless CarBeam connections
 * or jump straight to Android Auto settings from the notification shade.
 */
class CarBeamTileService : TileService() {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private val listener: (ConnectionSnapshot) -> Unit = { snap ->
        main.post { updateTile(snap) }
    }

    override fun onStartListening() {
        super.onStartListening()
        ConnectionStateHolder.addListener(listener)
        updateTile(ConnectionStateHolder.snapshot)
    }

    override fun onStopListening() {
        ConnectionStateHolder.removeListener(listener)
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val snap = ConnectionStateHolder.snapshot
        val busy = snap.phase.isCarConnected() ||
            snap.wireless == WirelessPhase.SEARCHING ||
            snap.wireless == WirelessPhase.CONNECTING ||
            snap.wireless == WirelessPhase.RECONNECTING

        if (busy) {
            UsbLinkForegroundService.stopIfRunning(this)
            return
        }

        if (io.isShutdown) return
        try {
            io.execute {
                val serverRunning = AndroidAutoServer.isRunning()
                val hasCar = AppSettings.wirelessCar(this) != null
                val canScan = checkSelfPermission(NEARBY_PERMISSION) == PackageManager.PERMISSION_GRANTED
                main.post {
                    when {
                        !serverRunning -> {
                            val target = AndroidAutoServer.settingsIntent(this)
                                ?: Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            launchAndCollapse(target)
                        }
                        hasCar && canScan -> startWireless(this)
                        else -> launchAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Tile destroyed before click runnable queued.
        }
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchAndCollapse(intent: Intent) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                val pending = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun updateTile(snap: ConnectionSnapshot) {
        val tile = qsTile ?: return
        val connected = snap.phase.isCarConnected()
        val searching = snap.wireless == WirelessPhase.SEARCHING ||
            snap.wireless == WirelessPhase.CONNECTING ||
            snap.wireless == WirelessPhase.RECONNECTING

        tile.state = if (connected || searching) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name)
        tile.subtitle = when {
            connected -> snap.carName ?: getString(R.string.state_connected)
            searching -> getString(R.string.ring_searching)
            snap.phase == ConnectionPhase.ERROR -> getString(R.string.tile_qs_tap)
            else -> getString(R.string.tile_qs_tap)
        }
        tile.updateTile()
    }
}
