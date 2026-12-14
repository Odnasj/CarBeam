package dev.caraalink.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.isCarConnected
import dev.caraalink.usb.UsbAccessoryHelper

data class PairedBtDevice(
    val name: String,
    val address: String,
)

/**
 * Listens for the driver's chosen car Bluetooth link ([BluetoothDevice.ACTION_ACL_CONNECTED]
 * or [BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED]), readies Bluetooth audio routing, and
 * auto-starts the CarBeam wireless/USB session without touching personal headphones or watches.
 */
class BluetoothAutoConnectReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val targetAddr = AppSettings.autoConnectBtAddress(context) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        if (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) {
            val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
            if (state != BluetoothProfile.STATE_CONNECTED) return
        } else if (action != BluetoothDevice.ACTION_ACL_CONNECTED) {
            return
        }

        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        if (!device.address.equals(targetAddr, ignoreCase = true)) return

        val log = DiagnosticLogger(context, "bt-autoconnect")
        log.log("Matched car Bluetooth ${device.name ?: device.address} via $action")

        CarAudioRouter.ensureMediaRoutingReady(context)
        CarAudioRouter.refresh(context)

        val snap = ConnectionStateHolder.snapshot
        if (snap.phase.isCarConnected()) {
            log.log("Already connected (${snap.phase}), skipping auto-start")
            return
        }

        // Prefer USB accessory if plugged in; otherwise start wireless to remembered car.
        val usbPort = UsbAccessoryHelper.inspectPort(context)
        if (usbPort.hasAccessory) {
            if (usbPort.hasPermissionForFirst && UsbAccessoryHelper.startIfPermittedAccessoryPresent(context)) {
                maybeOpenAppUi(context, device.name ?: targetAddr)
            } else {
                log.log("USB accessory present (perm=${usbPort.hasPermissionForFirst}); posting tap-to-connect notification")
                postLaunchNotification(context, device.name ?: targetAddr)
            }
            return
        }

        val remembered = AppSettings.wirelessCar(context)
        if (remembered != null) {
            val serviceIntent = Intent(context, UsbLinkForegroundService::class.java)
                .setAction(UsbLinkForegroundService.ACTION_START_WIRELESS)
                .putExtra(UsbLinkForegroundService.EXTRA_CAR_ADDRESS, remembered.address)
                .putExtra(UsbLinkForegroundService.EXTRA_CAR_NAME, remembered.name)
            runCatching { context.startForegroundService(serviceIntent) }
                .onSuccess {
                    log.log("Auto-started wireless search for ${remembered.name}")
                    maybeOpenAppUi(context, remembered.name)
                }
                .onFailure {
                    log.log("Background FGS blocked (${it.javaClass.simpleName}); posting tap-to-connect notification")
                    postLaunchNotification(context, remembered.name)
                }
        } else {
            postLaunchNotification(context, device.name ?: targetAddr)
        }
    }

    private fun maybeOpenAppUi(context: Context, carLabel: String) {
        val target = AppSettings.effectiveAutoLaunchTarget(context)
        if (target == AppSettings.AutoLaunchTarget.PHONE_STAY) return
        if (Settings.canDrawOverlays(context)) {
            runCatching {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(EXTRA_BT_AUTO_OPEN_TARGET, target.name),
                )
            }
        } else {
            postLaunchNotification(context, carLabel)
        }
    }

    private fun postLaunchNotification(context: Context, carLabel: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.bt_auto_notif_channel),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        val launch = PendingIntent.getActivity(
            context,
            401,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(context.getString(R.string.bt_auto_notif_title, carLabel))
            .setContentText(context.getString(R.string.bt_auto_notif_body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(launch)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notif) }
    }

    companion object {
        const val EXTRA_BT_AUTO_OPEN_TARGET = "bt_auto_open_target"
        private const val CHANNEL_ID = "bt_auto_connect"
        private const val NOTIFICATION_ID = 41

        fun hasBluetoothConnectPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        @SuppressLint("MissingPermission")
        fun bondedDevices(context: Context): List<PairedBtDevice> {
            if (!hasBluetoothConnectPermission(context)) return emptyList()
            return runCatching {
                val bm = context.getSystemService(BluetoothManager::class.java) ?: return emptyList()
                val adapter = bm.adapter ?: return emptyList()
                adapter.bondedDevices.orEmpty()
                    .mapNotNull { dev ->
                        val addr = dev.address ?: return@mapNotNull null
                        val name = dev.name?.trim()?.takeIf { it.isNotEmpty() } ?: addr
                        PairedBtDevice(name = name, address = addr)
                    }
                    .sortedBy { it.name.lowercase() }
            }.getOrDefault(emptyList())
        }
    }
}
