package dev.caraalink.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.service.UsbLinkForegroundService
import java.util.concurrent.atomic.AtomicBoolean

data class UsbPortStatus(
    val accessories: List<UsbAccessory>,
    val usbDevicesCount: Int,
    val hasPermissionForFirst: Boolean,
) {
    val hasAccessory: Boolean get() = accessories.isNotEmpty()
    val firstAccessory: UsbAccessory? get() = accessories.firstOrNull()
}

sealed interface UsbConnectResult {
    data class Started(val accessory: UsbAccessory) : UsbConnectResult
    data class PermissionRequested(val accessory: UsbAccessory) : UsbConnectResult
    data class NoAccessory(val usbDevicesCount: Int) : UsbConnectResult
}

/**
 * Active USB AOA helper so CarBeam doesn't rely solely on Android's passive plug-in chooser.
 * Inspects [UsbManager.getAccessoryList], requests USB accessory permission when needed, and
 * starts [UsbLinkForegroundService] with [UsbLinkForegroundService.ACTION_START_SESSION].
 */
object UsbAccessoryHelper {

    private const val TAG = "UsbAccessoryHelper"
    private const val ACTION_USB_PERMISSION = "dev.caraalink.usb.ACTION_USB_PERMISSION"

    private val receiverRegistered = AtomicBoolean(false)

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_USB_PERMISSION) return
            @Suppress("DEPRECATION")
            val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY)
                ?: (context.getSystemService(Context.USB_SERVICE) as? UsbManager)?.accessoryList?.firstOrNull()
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            Log.i(TAG, "USB permission result granted=$granted accessory=${accessory?.manufacturer}/${accessory?.model}")
            if (granted && accessory != null) {
                startUsbSession(context, accessory)
            } else if (!granted) {
                ConnectionStateHolder.update {
                    it.copy(phase = ConnectionPhase.ERROR, lastError = "USB accessory permission denied")
                }
            }
        }
    }

    fun inspectPort(context: Context): UsbPortStatus {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val accessories = runCatching { usbManager?.accessoryList?.toList().orEmpty() }.getOrDefault(emptyList())
        val devicesCount = runCatching { usbManager?.deviceList?.size ?: 0 }.getOrDefault(0)
        val hasPerm = accessories.firstOrNull()?.let { acc ->
            runCatching { usbManager?.hasPermission(acc) == true }.getOrDefault(false)
        } == true
        return UsbPortStatus(
            accessories = accessories,
            usbDevicesCount = devicesCount,
            hasPermissionForFirst = hasPerm,
        )
    }

    /**
     * Checks whether a USB accessory is already attached and starts the USB session if permission
     * is granted, or requests permission from the user when needed.
     */
    fun connectOrRequestPermission(
        context: Context,
        specificAccessory: UsbAccessory? = null,
    ): UsbConnectResult {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return UsbConnectResult.NoAccessory(0)
        val status = inspectPort(context)
        val target = specificAccessory ?: status.firstAccessory
            ?: return UsbConnectResult.NoAccessory(status.usbDevicesCount)

        if (usbManager.hasPermission(target)) {
            startUsbSession(context, target)
            return UsbConnectResult.Started(target)
        }

        ensurePermissionReceiver(context.applicationContext)
        val permIntent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(context.applicationContext, 0, permIntent, flags)
        usbManager.requestPermission(target, pi)
        return UsbConnectResult.PermissionRequested(target)
    }

    /** Auto-attaches silently if a permitted USB accessory is already connected when the app opens. */
    fun startIfPermittedAccessoryPresent(context: Context): Boolean {
        val status = inspectPort(context)
        val first = status.firstAccessory ?: return false
        if (!status.hasPermissionForFirst) return false
        startUsbSession(context, first)
        return true
    }

    fun startUsbSession(context: Context, accessory: UsbAccessory) {
        val appCtx = context.applicationContext
        val serviceIntent = Intent(appCtx, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_SESSION)
            .putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
        ContextCompat.startForegroundService(appCtx, serviceIntent)
    }

    private fun ensurePermissionReceiver(appContext: Context) {
        if (!receiverRegistered.compareAndSet(false, true)) return
        ContextCompat.registerReceiver(
            appContext,
            permissionReceiver,
            IntentFilter(ACTION_USB_PERMISSION),
            ContextCompat.RECEIVER_EXPORTED,
        )
    }
}
