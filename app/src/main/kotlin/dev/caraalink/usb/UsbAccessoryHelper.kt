package dev.caraalink.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.service.UsbLinkForegroundService
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class ConflictingUsbApp(
    val packageName: String,
    val label: String,
)

data class UsbPortStatus(
    val accessories: List<UsbAccessory>,
    val usbDevicesCount: Int,
    val hasPermissionForFirst: Boolean,
    val isUsbPowerConnected: Boolean = false,
    val usbDropCount: Int = 0,
    val conflictingApps: List<ConflictingUsbApp> = emptyList(),
) {
    val hasAccessory: Boolean get() = accessories.isNotEmpty()
    val firstAccessory: UsbAccessory? get() = accessories.firstOrNull()
    val isLikelyChargeOnlyOrBadCable: Boolean
        get() = isUsbPowerConnected && accessories.isEmpty() && usbDevicesCount == 0
}

sealed interface UsbConnectResult {
    data class Started(val accessory: UsbAccessory) : UsbConnectResult
    data class PermissionRequested(val accessory: UsbAccessory) : UsbConnectResult
    data class NoAccessory(val usbDevicesCount: Int) : UsbConnectResult
}

/**
 * Active USB AOA helper so CarBeam doesn't rely solely on Android's passive plug-in chooser.
 * Inspects [UsbManager.getAccessoryList], detects USB power-only ports/cables and rival
 * mirroring apps (CarbitLink/QDLink/EasyConnection), requests USB accessory permission when
 * needed, and starts [UsbLinkForegroundService] with [UsbLinkForegroundService.ACTION_START_SESSION].
 */
object UsbAccessoryHelper {

    private const val TAG = "UsbAccessoryHelper"
    private const val ACTION_USB_PERMISSION = "dev.caraalink.usb.ACTION_USB_PERMISSION"

    private val RIVAL_USB_PACKAGES = listOf(
        "com.carbit.carlink",
        "com.carbit.carbitlink",
        "net.easyconn",
        "net.easyconn.carman",
        "com.qdlink.qdlink",
        "cn.manstep.phonemirrorBox",
        "com.suding.speedplay",
        "com.zjinnova.zlink",
    )

    private val receiverRegistered = AtomicBoolean(false)
    private val usbDrops = AtomicInteger(0)

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_USB_PERMISSION) return
            val accessory = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
                ?: (context.getSystemService(Context.USB_SERVICE) as? UsbManager)?.accessoryList?.firstOrNull()
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            Log.i(TAG, "USB permission result granted=$granted accessory=${accessory?.manufacturer}/${accessory?.model}")
            if (granted && accessory != null) {
                startUsbSession(context, accessory, forceRestart = false)
            } else if (!granted) {
                ConnectionStateHolder.update {
                    it.copy(phase = ConnectionPhase.ERROR, lastError = "USB accessory permission denied")
                }
            }
        }
    }

    fun recordUsbDrop() {
        usbDrops.incrementAndGet()
    }

    fun clearUsbDrops() {
        usbDrops.set(0)
    }

    fun isUsbPowerConnected(context: Context): Boolean = runCatching {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0
    }.getOrDefault(false)

    fun findConflictingUsbApps(context: Context): List<ConflictingUsbApp> {
        val pm = context.packageManager
        return RIVAL_USB_PACKAGES.mapNotNull { pkg ->
            if (pkg == context.packageName) return@mapNotNull null
            runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(appInfo).toString().ifBlank { pkg }
                ConflictingUsbApp(pkg, label)
            }.getOrNull()
        }
    }

    fun openAppDetails(context: Context, packageName: String) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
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
            isUsbPowerConnected = isUsbPowerConnected(context),
            usbDropCount = usbDrops.get(),
            conflictingApps = findConflictingUsbApps(context),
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
            startUsbSession(context, target, forceRestart = true)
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
        if (UsbLinkForegroundService.isUsbSessionActiveOrStarting()) return true
        val status = inspectPort(context)
        val first = status.firstAccessory ?: return false
        if (!status.hasPermissionForFirst) return false
        return startUsbSession(context, first, forceRestart = false)
    }

    fun startUsbSession(
        context: Context,
        accessory: UsbAccessory,
        forceRestart: Boolean = true,
    ): Boolean {
        val appCtx = context.applicationContext
        val serviceIntent = Intent(appCtx, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_SESSION)
            .putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
            .putExtra(UsbLinkForegroundService.EXTRA_FORCE_RESTART, forceRestart)
        return runCatching {
            ContextCompat.startForegroundService(appCtx, serviceIntent)
            true
        }.onFailure {
            Log.w(TAG, "Unable to start USB foreground service (${it.javaClass.simpleName}): ${it.message}")
        }.getOrDefault(false)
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
