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
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.service.UsbLinkForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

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
    val usbHostDevicesSummary: String? = null,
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
    data class Failed(val accessory: UsbAccessory, val reason: String?) : UsbConnectResult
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
    const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"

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
    private val monitorRegistered = AtomicBoolean(false)
    private val foregroundActivities = AtomicInteger(0)
    private val usbDrops = AtomicInteger(0)
    private val pendingRetryOnResume = AtomicBoolean(false)
    private val userStoppedAccessoryKey = AtomicReference<String?>(null)
    private val autoPromptedAccessoryKey = AtomicReference<String?>(null)
    @Volatile private var lastAttachKey: String? = null
    @Volatile private var lastAttachAtElapsedMs: Long = 0L
    private const val ATTACH_DEDUP_MS = 1_500L
    private val _portChangeVersion = MutableStateFlow(0)
    val portChangeVersion: StateFlow<Int> = _portChangeVersion.asStateFlow()

    private val liveMonitorReceiver by lazy { UsbAttachReceiver() }

    fun onActivityStarted() {
        foregroundActivities.incrementAndGet()
    }

    fun onActivityStopped() {
        foregroundActivities.updateAndGet { current -> maxOf(0, current - 1) }
    }

    fun isAppInForeground(): Boolean = foregroundActivities.get() > 0

    fun ensureMonitorRegistered(context: Context) {
        if (!monitorRegistered.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_STATE)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appCtx,
                liveMonitorReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
        }.onFailure { err ->
            monitorRegistered.set(false)
            Log.w(TAG, "Failed to register process-wide USB monitor: ${err.message}")
        }
    }

    fun notifyPortChanged() {
        _portChangeVersion.value = _portChangeVersion.value + 1
    }

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_USB_PERMISSION) return
            val accessory = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
                ?: (context.getSystemService(Context.USB_SERVICE) as? UsbManager)?.accessoryList?.firstOrNull()
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            Log.i(TAG, "USB permission result granted=$granted accessory=${accessory?.manufacturer}/${accessory?.model}")
            if (granted && accessory != null) {
                clearUserStopped()
                autoPromptedAccessoryKey.set(null)
                if (!startUsbSession(context, accessory, forceRestart = false)) {
                    // Android 12-14 can block FGS starts from a BroadcastReceiver while UsbPermissionActivity
                    // is dismissing; flag it so MainActivity.onResume() connects immediately upon return.
                    pendingRetryOnResume.set(true)
                }
            } else if (!granted) {
                pendingRetryOnResume.set(false)
                ConnectionStateHolder.update { snap ->
                    if (snap.link == CarLink.WIRELESS && snap.phase != ConnectionPhase.DISCONNECTED) {
                        snap
                    } else {
                        snap.copy(
                            link = CarLink.CABLE,
                            wireless = dev.caraalink.connection.WirelessPhase.IDLE,
                            phase = ConnectionPhase.ERROR,
                            lastError = "USB accessory permission denied",
                        )
                    }
                }
            }
            notifyPortChanged()
        }
    }

    fun recordUsbDrop() {
        usbDrops.incrementAndGet()
    }

    fun clearUsbDrops() {
        usbDrops.set(0)
    }

    fun consumePendingRetryOnResume(): Boolean = pendingRetryOnResume.getAndSet(false)

    fun markPendingRetryOnResume() {
        pendingRetryOnResume.set(true)
    }

    fun markUserStopped(accessory: UsbAccessory?) {
        if (accessory != null) {
            userStoppedAccessoryKey.set(accessoryKey(accessory))
        }
    }

    fun clearUserStopped() {
        userStoppedAccessoryKey.set(null)
    }

    fun resetAutoPrompt() {
        autoPromptedAccessoryKey.set(null)
    }

    fun isUserStoppedForAccessory(accessory: UsbAccessory?): Boolean {
        val stoppedKey = userStoppedAccessoryKey.get() ?: return false
        return accessory != null && accessoryKey(accessory) == stoppedKey
    }

    internal fun shouldAutoPromptPermission(
        hasAccessory: Boolean,
        hasPermission: Boolean,
        accessoryKey: String?,
        lastPromptedKey: String?,
        userStopped: Boolean,
        carConnected: Boolean,
    ): Boolean =
        hasAccessory &&
            !hasPermission &&
            !userStopped &&
            !carConnected &&
            !accessoryKey.isNullOrEmpty() &&
            accessoryKey != lastPromptedKey

    internal fun sameAccessoryIdentity(
        mfgA: String?,
        modA: String?,
        descA: String?,
        uriA: String?,
        mfgB: String?,
        modB: String?,
        descB: String?,
        uriB: String?,
    ): Boolean {
        val cleanMfgA = mfgA?.trim().orEmpty()
        val cleanMfgB = mfgB?.trim().orEmpty()
        val cleanModA = modA?.trim().orEmpty()
        val cleanModB = modB?.trim().orEmpty()
        if (cleanMfgA.isNotEmpty() || cleanModA.isNotEmpty()) {
            return cleanMfgA == cleanMfgB && cleanModA == cleanModB
        }
        val cleanDescA = descA?.trim().orEmpty()
        val cleanDescB = descB?.trim().orEmpty()
        val cleanUriA = uriA?.trim().orEmpty()
        val cleanUriB = uriB?.trim().orEmpty()
        if (cleanDescA.isNotEmpty() || cleanUriA.isNotEmpty()) {
            return cleanDescA == cleanDescB && cleanUriA == cleanUriB
        }
        return false
    }

    fun sameAccessory(a: UsbAccessory?, b: UsbAccessory?): Boolean {
        if (a == null || b == null) return false
        if (a == b) return true
        return sameAccessoryIdentity(
            mfgA = a.manufacturer,
            modA = a.model,
            descA = a.description,
            uriA = a.uri,
            mfgB = b.manufacturer,
            modB = b.model,
            descB = b.description,
            uriB = b.uri,
        )
    }

    internal fun buildAccessoryKey(
        manufacturer: String?,
        model: String?,
        serial: String?,
        description: String? = null,
        uri: String? = null,
    ): String {
        val mfg = manufacturer?.trim().orEmpty()
        val mod = model?.trim().orEmpty()
        val ser = serial?.trim().orEmpty()
        if (mfg.isNotEmpty() || mod.isNotEmpty() || ser.isNotEmpty()) {
            return "$mfg|$mod|$ser"
        }
        val desc = description?.trim().orEmpty()
        val u = uri?.trim().orEmpty()
        return if (desc.isNotEmpty() || u.isNotEmpty()) "meta|$desc|$u" else ""
    }

    private fun accessoryKey(accessory: UsbAccessory): String {
        val serial = runCatching { accessory.serial }.getOrNull()
        return buildAccessoryKey(
            manufacturer = accessory.manufacturer,
            model = accessory.model,
            serial = serial,
            description = accessory.description,
            uri = accessory.uri,
        )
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
        if (accessories.isEmpty()) {
            clearUserStopped()
            autoPromptedAccessoryKey.set(null)
            val snap = ConnectionStateHolder.snapshot
            if (snap.link == CarLink.CABLE &&
                snap.phase == ConnectionPhase.ERROR &&
                !UsbLinkForegroundService.isUsbSessionActiveOrStarting()
            ) {
                ConnectionStateHolder.update { current ->
                    if (current.link == CarLink.CABLE && current.phase == ConnectionPhase.ERROR) {
                        current.copy(
                            link = CarLink.NONE,
                            phase = ConnectionPhase.DISCONNECTED,
                            lastError = null,
                        )
                    } else {
                        current
                    }
                }
            }
        }
        val deviceList = runCatching { usbManager?.deviceList?.values?.toList().orEmpty() }.getOrDefault(emptyList())
        val hostSummary = deviceList
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { dev ->
                val name = listOfNotNull(
                    dev.manufacturerName?.trim()?.takeIf { it.isNotEmpty() },
                    dev.productName?.trim()?.takeIf { it.isNotEmpty() },
                ).joinToString(" ")
                val vidPid = "0x%04x:0x%04x".format(dev.vendorId, dev.productId)
                if (name.isNotEmpty()) "$name ($vidPid)" else vidPid
            }
        val hasPerm = accessories.firstOrNull()?.let { acc ->
            runCatching { usbManager?.hasPermission(acc) == true }.getOrDefault(false)
        } == true
        return UsbPortStatus(
            accessories = accessories,
            usbDevicesCount = deviceList.size,
            hasPermissionForFirst = hasPerm,
            isUsbPowerConnected = isUsbPowerConnected(context),
            usbDropCount = usbDrops.get(),
            conflictingApps = findConflictingUsbApps(context),
            usbHostDevicesSummary = hostSummary,
        )
    }

    /**
     * Automatically prompts for USB accessory permission once per physical attachment when the
     * app is open in the foreground and an unpermitted accessory is discovered.
     */
    fun autoRequestPermissionIfNeeded(context: Context, accessory: UsbAccessory?): Boolean {
        val target = accessory ?: return false
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        val hasPerm = runCatching { usbManager.hasPermission(target) }.getOrDefault(false)
        val key = accessoryKey(target)
        val snap = ConnectionStateHolder.snapshot
        val carConnected = snap.phase == ConnectionPhase.ATTACHED ||
            snap.phase == ConnectionPhase.STREAMING ||
            snap.phase == ConnectionPhase.RECONNECTING
        val currentPrompted = autoPromptedAccessoryKey.get()
        val shouldPrompt = shouldAutoPromptPermission(
            hasAccessory = true,
            hasPermission = hasPerm,
            accessoryKey = key,
            lastPromptedKey = currentPrompted,
            userStopped = isUserStoppedForAccessory(target),
            carConnected = carConnected,
        )
        if (!shouldPrompt) return false
        if (!autoPromptedAccessoryKey.compareAndSet(currentPrompted, key)) return false
        val requested = requestAccessoryPermission(context, usbManager, target)
        if (!requested) {
            autoPromptedAccessoryKey.compareAndSet(key, null)
        }
        return requested
    }

    /**
     * Handles an OS hardware attach event (from Activity launch/onNewIntent or live broadcast),
     * deduplicating immediate double-delivery while recovering stalled or reconnecting sessions.
     */
    fun handleHardwareAttachIntent(context: Context, accessory: UsbAccessory): Boolean {
        clearUserStopped()
        resetAutoPrompt()
        val key = accessoryKey(accessory)
        val now = android.os.SystemClock.elapsedRealtime()
        val duplicateWindow = key.isNotEmpty() &&
            key == lastAttachKey &&
            now - lastAttachAtElapsedMs in 0L..ATTACH_DEDUP_MS &&
            UsbLinkForegroundService.isUsbSessionActiveOrStarting()
        if (duplicateWindow) {
            Log.i(TAG, "handleHardwareAttachIntent: deduplicated rapid attach for $key")
            notifyPortChanged()
            return true
        }
        lastAttachKey = key
        lastAttachAtElapsedMs = now

        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val hasPerm = runCatching { usbManager?.hasPermission(accessory) == true }.getOrDefault(false)
        val started = if (hasPerm) {
            val forceRestart = !UsbLinkForegroundService.isActivelyStreamingCable(accessory)
            startUsbSession(context, accessory, forceRestart = forceRestart)
        } else {
            if (isAppInForeground()) {
                autoRequestPermissionIfNeeded(context, accessory)
            }
            false
        }
        notifyPortChanged()
        return started
    }

    /**
     * Handles live USB attach/detach/USB_STATE broadcasts so CarBeam reacts immediately across
     * any active screen or while backgrounded during service/permission transitions.
     */
    fun onLiveUsbBroadcast(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.i(TAG, "Live USB broadcast: action=$action")
        when (action) {
            UsbManager.ACTION_USB_ACCESSORY_DETACHED -> {
                lastAttachAtElapsedMs = 0L
                clearUserStopped()
                resetAutoPrompt()
                inspectPort(context)
                notifyPortChanged()
                return
            }
            UsbManager.ACTION_USB_ACCESSORY_ATTACHED -> {
                val attached = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
                    ?: (context.getSystemService(Context.USB_SERVICE) as? UsbManager)?.accessoryList?.firstOrNull()
                if (attached != null) {
                    handleHardwareAttachIntent(context, attached)
                } else {
                    clearUserStopped()
                    resetAutoPrompt()
                    notifyPortChanged()
                }
                return
            }
            UsbManager.ACTION_USB_DEVICE_ATTACHED,
            UsbManager.ACTION_USB_DEVICE_DETACHED,
            ACTION_USB_STATE -> {
                val disconnectedSticky = action == ACTION_USB_STATE &&
                    intent.hasExtra("connected") &&
                    !intent.getBooleanExtra("connected", true)
                val status = inspectPort(context)
                if (disconnectedSticky && !status.hasAccessory) {
                    lastAttachAtElapsedMs = 0L
                    clearUserStopped()
                    resetAutoPrompt()
                }
                val first = status.firstAccessory
                val canInteract = isAppInForeground() || UsbLinkForegroundService.isServiceActive()
                if (first != null && !isUserStoppedForAccessory(first) && canInteract) {
                    if (status.hasPermissionForFirst) {
                        if (!UsbLinkForegroundService.isUsbSessionActiveOrStarting()) {
                            startUsbSession(context, first, forceRestart = false)
                        }
                    } else if (isAppInForeground()) {
                        autoRequestPermissionIfNeeded(context, first)
                    }
                }
                notifyPortChanged()
            }
        }
    }

    /**
     * Checks whether a USB accessory is already attached and starts the USB session if permission
     * is granted, or requests permission from the user when needed.
     */
    fun connectOrRequestPermission(
        context: Context,
        specificAccessory: UsbAccessory? = null,
    ): UsbConnectResult {
        clearUserStopped()
        pendingRetryOnResume.set(false)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return UsbConnectResult.NoAccessory(0)
        val status = inspectPort(context)
        val target = specificAccessory ?: status.firstAccessory
            ?: return UsbConnectResult.NoAccessory(status.usbDevicesCount)

        if (runCatching { usbManager.hasPermission(target) }.getOrDefault(false)) {
            return if (startUsbSession(context, target, forceRestart = true)) {
                UsbConnectResult.Started(target)
            } else {
                UsbConnectResult.Failed(target, ConnectionStateHolder.snapshot.lastError)
            }
        }

        autoPromptedAccessoryKey.set(accessoryKey(target))
        return if (requestAccessoryPermission(context, usbManager, target)) {
            UsbConnectResult.PermissionRequested(target)
        } else {
            UsbConnectResult.Failed(target, "requestPermission failed")
        }
    }

    private fun requestAccessoryPermission(
        context: Context,
        usbManager: UsbManager,
        target: UsbAccessory,
    ): Boolean {
        val appCtx = context.applicationContext
        ensurePermissionReceiver(appCtx)
        val permIntent = Intent(ACTION_USB_PERMISSION).setPackage(appCtx.packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(appCtx, 0, permIntent, flags)
        return runCatching {
            usbManager.requestPermission(target, pi)
            notifyPortChanged()
            true
        }.getOrElse { err ->
            Log.w(TAG, "requestPermission failed (${err.javaClass.simpleName}): ${err.message}")
            false
        }
    }

    /** Auto-attaches silently if a permitted USB accessory is already connected when the app opens. */
    fun startIfPermittedAccessoryPresent(context: Context): Boolean {
        if (UsbLinkForegroundService.isUsbSessionActiveOrStarting()) return true
        val status = inspectPort(context)
        val first = status.firstAccessory ?: return false
        if (!status.hasPermissionForFirst) return false
        if (isUserStoppedForAccessory(first)) return false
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
            UsbLinkForegroundService.markUsbStartPending()
            ContextCompat.startForegroundService(appCtx, serviceIntent)
            pendingRetryOnResume.set(false)
            true
        }.onFailure { err ->
            UsbLinkForegroundService.clearUsbStartPending()
            Log.w(TAG, "Unable to start USB foreground service (${err.javaClass.simpleName}): ${err.message}")
            pendingRetryOnResume.set(true)
            val snap = ConnectionStateHolder.snapshot
            if (snap.link != CarLink.WIRELESS || snap.phase == ConnectionPhase.DISCONNECTED) {
                ConnectionStateHolder.update {
                    it.copy(
                        link = CarLink.NONE,
                        wireless = dev.caraalink.connection.WirelessPhase.IDLE,
                        phase = ConnectionPhase.DISCONNECTED,
                        lastError = err.message ?: err.javaClass.simpleName,
                    )
                }
            }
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
