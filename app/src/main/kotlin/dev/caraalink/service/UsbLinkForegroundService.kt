package dev.caraalink.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import dev.caraalink.link.CarSession
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import dev.caraalink.MainActivity
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.AdbHandshakeProbe
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.link.QdTransport
import dev.caraalink.link.SocketTransport
import dev.caraalink.ui.isCarConnected
import dev.caraalink.wireless.CarHello
import dev.caraalink.wireless.CarMatch
import dev.caraalink.wireless.NearbyDevice
import dev.caraalink.wireless.RememberedCar
import dev.caraalink.wireless.WirelessLink
import dev.caraalink.wireless.findCar
import java.net.InetAddress
import dev.caraalink.diagnostics.UsbSnifferDiagnostic

/**
 * Keeps the USB link alive while the app is backgrounded (screen off is
 * expected and fine — see claude/roadmap.md; this does NOT force the screen
 * on, only holds a partial wake lock so the CPU doesn't doze mid-read).
 * Currently only drives [UsbSnifferDiagnostic]; swap in the real protocol
 * once Phase 3 lands.
 */
class UsbLinkForegroundService : Service() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(dev.caraalink.settings.AppLanguage.wrapServiceContext(newBase))
    }

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var sniffer: UsbSnifferDiagnostic? = null
    private var adbProbe: AdbHandshakeProbe? = null
    private var session: CarSession? = null
    private var pendingAccessory: UsbAccessory? = null
    private var resumeActiveMode: ((UsbAccessory) -> Unit)? = null
    private var detachStopRunnable: Runnable? = null
    private var reattachPollRunnable: Runnable? = null
    private var usbPhysicallyDetached = false
    // Confirmed from real logs (chatgpt-status.md "EIO" findings): the
    // Mirror transport dies with "read failed: EIO" after sustained use,
    // at a different request count every time -- not a fixed timeout or
    // counter, looks like CarbitLink itself dropping the link. Previously
    // this always fell straight to stopSelfCleanly(), which is the actual
    // mechanism behind the long-standing "have to manually toggle head
    // unit server" complaint. The accessory is usually still physically
    // attached when this happens (unlike a real unplug, which the
    // detachReceiver below already handles separately with its own grace
    // period) -- reusing the already-granted [pendingAccessory] avoids
    // re-triggering Android's accessory chooser (see maybeScheduleReconnect's
    // comment for why a *fresh* openAccessory() retry loop was avoided
    // before). Capped and backed off so a permanently-dead link still gives
    // up instead of retrying forever.
    private var transportReconnectAttempts = 0
    private var transportReconnectRunnable: Runnable? = null
    private var stopping = false

    private val wirelessLog by lazy { DiagnosticLogger(this, "wireless") }
    private val phoneLog by lazy { DiagnosticLogger(this, "phone") }
    private var wirelessLink: WirelessLink? = null
    private var wirelessTarget: RememberedCar? = null
    private var connectingTo: String? = null
    private var carHost: Pair<String, InetAddress?>? = null
    private var wirelessStreamed = false
    private var wirelessTimeout: Runnable? = null
    private var helloThread: Thread? = null
    private var reconnectUntil = 0L
    private var hotspotBlockingActive = false
    private var userStoppedService = false
    private var hasMicrophoneForegroundType = false
    private var hasLocationForegroundType = false

    private var destroyed = false

    private val stateListener: (ConnectionSnapshot) -> Unit = { snapshot ->
        if (!destroyed && !stopping && !cleaningUp) {
            handler.post {
                if (destroyed || stopping || cleaningUp) return@post
                updateNotification(snapshot)
                // A reconnect that streams again refills the budget; a dead link never streams, so it still gives up.
                if (snapshot.phase == ConnectionPhase.STREAMING && snapshot.link == CarLink.WIRELESS && snapshot.wireless != WirelessPhase.IDLE) {
                    onWirelessStreaming()
                }
                if (snapshot.phase == ConnectionPhase.STREAMING) {
                    transportReconnectAttempts = 0
                    if (snapshot.link == CarLink.CABLE) dev.caraalink.usb.UsbAccessoryHelper.clearUsbDrops()
                    AppSettings.setCarConnectedOnce(this)
                }
            }
        }
    }

    // Shouldn't keep running (and showing a notification) indefinitely once
    // actually unplugged from the car -- 30s grace in case it's a brief
    // reseat, then quietly stop: no lingering service, no lingering AA
    // reconnect loop, notification gone.
    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val detached = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
            if (pendingAccessory != null && detached != null && !dev.caraalink.usb.UsbAccessoryHelper.sameAccessory(pendingAccessory, detached)) return
            Log.i(TAG, "USB_ACCESSORY_DETACHED -- holding 30s grace window for reseat")
            usbPhysicallyDetached = true
            clearUsbStartPending()
            dev.caraalink.usb.UsbAccessoryHelper.clearUserStopped()
            dev.caraalink.usb.UsbAccessoryHelper.resetAutoPrompt()
            // Close the old session/fd immediately so Android can cleanly re-enumerate/reopen on reseat.
            val staleSession = session
            session = null
            staleSession?.stop()
            transportReconnectRunnable?.let { handler.removeCallbacks(it) }
            transportReconnectRunnable = null
            reattachPollRunnable?.let { handler.removeCallbacks(it) }
            reattachPollRunnable = null
            dev.caraalink.usb.UsbAccessoryHelper.recordUsbDrop()
            dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
            if (ConnectionStateHolder.snapshot.link == CarLink.CABLE) {
                ConnectionStateHolder.update {
                    it.copy(phase = ConnectionPhase.RECONNECTING, lastError = "USB cable disconnected")
                }
            }
            detachStopRunnable?.let { handler.removeCallbacks(it) }
            val stopRunnable = Runnable {
                Log.i(TAG, "detachStopRunnable: still unplugged after 30s, stopping")
                reattachPollRunnable?.let { handler.removeCallbacks(it) }
                reattachPollRunnable = null
                stopping = true
                stopSelfCleanly()
            }
            detachStopRunnable = stopRunnable
            handler.postDelayed(stopRunnable, 30_000L)

            val poll = object : Runnable {
                override fun run() {
                    if (destroyed || stopping || cleaningUp || !usbPhysicallyDetached) return
                    val usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager
                    val reattached = runCatching { usbManager?.accessoryList?.firstOrNull() }.getOrNull()
                    if (reattached != null && runCatching { usbManager?.hasPermission(reattached) == true }.getOrDefault(false)) {
                        Log.i(TAG, "detachReceiver poll detected permitted accessory return -- resuming USB session")
                        usbPhysicallyDetached = false
                        detachStopRunnable?.let { handler.removeCallbacks(it) }
                        detachStopRunnable = null
                        reattachPollRunnable = null
                        pendingAccessory = reattached
                        transportReconnectAttempts = 0
                        beginSession(reattached, fresh = false)
                        return
                    }
                    handler.postDelayed(this, 1_000L)
                }
            }
            reattachPollRunnable = poll
            handler.postDelayed(poll, 1_000L)
        }
    }

    // Testers report car blackouts on screen lock; this puts the lock next to them in the log.
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) =
            phoneLog.log(intent.action.orEmpty().substringAfterLast('.'))
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val screenFilter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, screenFilter, ContextCompat.RECEIVER_EXPORTED)
        ConnectionStateHolder.addListener(stateListener)
        val detachFilter = IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
        ContextCompat.registerReceiver(this, detachReceiver, detachFilter, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand: action=${intent?.action}")
        when (intent?.action) {
            ACTION_START_SNIFFER -> handleStart(intent) { accessory -> beginSniffing(accessory) }
            ACTION_START_ADB_PROBE -> handleStart(intent) { accessory -> beginAdbProbe(accessory) }
            ACTION_START_SESSION -> {
                // A replug while this service still holds a cable is the same drive, not a fresh connection.
                val fresh = pendingAccessory == null
                handleStart(intent) { accessory -> beginSession(accessory, fresh) }
            }
            ACTION_START_WIRELESS -> {
                clearUserStoppedWireless()
                val address = intent.getStringExtra(EXTRA_CAR_ADDRESS)
                val target = address?.let { RememberedCar(intent.getStringExtra(EXTRA_CAR_NAME) ?: it, it) }
                    ?: AppSettings.wirelessCar(this)
                beginWireless(target)
            }
            ACTION_UPGRADE_MICROPHONE -> maybeUpgradeForegroundWithMic()
            ACTION_UPGRADE_LOCATION -> maybeUpgradeForegroundWithLocation()
            ACTION_STOP -> {
                Log.i(TAG, "onStartCommand: ACTION_STOP")
                if (pendingAccessory != null || ConnectionStateHolder.snapshot.link == CarLink.CABLE) {
                    dev.caraalink.usb.UsbAccessoryHelper.markUserStopped(pendingAccessory)
                }
                if (wirelessTarget != null ||
                    ConnectionStateHolder.snapshot.link == CarLink.WIRELESS ||
                    dev.caraalink.ui.isWirelessSearchingOrConnecting(ConnectionStateHolder.snapshot)
                ) {
                    markUserStoppedWireless()
                }
                userStoppedService = true
                stopping = true
                stopSelfCleanly()
            }
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent, begin: (UsbAccessory) -> Unit) {
        val accessory = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
        if (accessory == null) {
            Log.w(TAG, "handleStart: ${intent.action} with no EXTRA_ACCESSORY")
            return
        }
        if (intent.action == ACTION_START_SESSION) {
            val forceRestart = intent.getBooleanExtra(EXTRA_FORCE_RESTART, true)
            val snap = ConnectionStateHolder.snapshot
            val activeOrRetryingCable = shouldIgnoreDuplicateAutoStart(
                forceRestart = forceRestart,
                physicallyDetached = usbPhysicallyDetached,
                stopping = stopping,
                sameTarget = dev.caraalink.usb.UsbAccessoryHelper.sameAccessory(pendingAccessory, accessory),
                link = snap.link,
                phase = snap.phase,
                hasSession = session != null,
                hasPendingReconnect = transportReconnectRunnable != null,
            )
            if (activeOrRetryingCable) {
                clearUsbStartPending()
                Log.i(TAG, "handleStart: ignoring duplicate auto-start for active accessory=${accessory.manufacturer}/${accessory.model}")
                return
            }
        }
        Log.i(TAG, "handleStart: ${intent.action} with accessory=${accessory.manufacturer}/${accessory.model}")
        pendingAccessory = accessory
        usbPhysicallyDetached = false
        // The cable wins: drop any wireless search before the cable session starts.
        closeWireless(disconnect = true)
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        reattachPollRunnable?.let { handler.removeCallbacks(it) }
        reattachPollRunnable = null
        // A fresh connect request from outside (user action, accessory
        // attach) -- not an internal transport-failure retry -- so the
        // backoff/stop state from any earlier reconnect attempt no longer
        // applies.
        transportReconnectRunnable?.let { handler.removeCallbacks(it) }
        transportReconnectRunnable = null
        transportReconnectAttempts = 0
        userStoppedService = false
        stopping = false
        ConnectionStateHolder.addListener(stateListener)
        // CRASH SEEN ON REAL HARDWARE (claude/roadmap.md): starting a
        // connectedDevice-typed foreground service throws SecurityException
        // once the accessory's permission grant has lapsed (e.g. it was
        // unplugged between the intent being sent and this running). Don't
        // let that take the whole app down.
        val started = try {
            startForegroundWithMic()
            true
        } catch (e: SecurityException) {
            clearUsbStartPending()
            ConnectionStateHolder.removeListener(stateListener)
            Log.w(TAG, "startForeground(connectedDevice) refused -- accessory permission likely lapsed", e)
            session?.stop()
            session = null
            pendingAccessory = null
            stopping = true
            isServiceRunning = false
            ConnectionStateHolder.update {
                it.copy(
                    link = CarLink.CABLE,
                    wireless = WirelessPhase.IDLE,
                    phase = ConnectionPhase.ERROR,
                    lastError = "No USB accessory permission",
                )
            }
            dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
            stopSelf()
            false
        } catch (e: IllegalStateException) {
            clearUsbStartPending()
            ConnectionStateHolder.removeListener(stateListener)
            dev.caraalink.usb.UsbAccessoryHelper.markPendingRetryOnResume()
            Log.w(TAG, "startForeground(connectedDevice) blocked from current app state", e)
            session?.stop()
            session = null
            pendingAccessory = null
            stopping = true
            isServiceRunning = false
            // Keep phase DISCONNECTED/NONE so resume and Home polling immediately retry when foregrounded.
            ConnectionStateHolder.update {
                it.copy(
                    link = CarLink.NONE,
                    wireless = WirelessPhase.IDLE,
                    phase = ConnectionPhase.DISCONNECTED,
                    lastError = e.message ?: "Foreground start blocked",
                )
            }
            dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
            stopSelf()
            false
        }
        if (started) {
            acquireWakeLock()
            begin(accessory)
        }
    }

    private fun beginSniffing(accessory: UsbAccessory) {
        Log.i(TAG, "beginSniffing: ${accessory.manufacturer}/${accessory.model}")
        adbProbe?.stop()
        sniffer?.stop()
        val s = UsbSnifferDiagnostic(this)
        sniffer = s
        resumeActiveMode = ::beginSniffing
        s.start(accessory)
    }

    private fun beginAdbProbe(accessory: UsbAccessory) {
        Log.i(TAG, "beginAdbProbe: ${accessory.manufacturer}/${accessory.model}")
        sniffer?.stop()
        adbProbe?.stop()
        val p = AdbHandshakeProbe(this)
        adbProbe = p
        resumeActiveMode = ::beginAdbProbe
        p.start(accessory)
    }

    private fun beginSession(accessory: UsbAccessory, fresh: Boolean = false) {
        clearUsbStartPending()
        val usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager
        val liveAccessory = runCatching {
            val list = usbManager?.accessoryList
            list?.firstOrNull { dev.caraalink.usb.UsbAccessoryHelper.sameAccessory(it, accessory) }
                ?: list?.firstOrNull()
        }.getOrNull() ?: accessory
        pendingAccessory = liveAccessory
        Log.i(TAG, "beginSession: ${liveAccessory.manufacturer}/${liveAccessory.model} fresh=$fresh")
        sniffer?.stop()
        adbProbe?.stop()
        // Detach the old session reference BEFORE calling stop() so its synchronous
        // onTransportClosed/onEnded cannot clobber the new session's state or stop the service.
        val previousSession = session
        session = null
        previousSession?.stop()

        lastPhase = ConnectionPhase.DISCONNECTED
        ConnectionStateHolder.update {
            it.copy(
                link = CarLink.CABLE,
                phase = ConnectionPhase.DISCONNECTED,
                wireless = WirelessPhase.IDLE,
                hotspotBlockingWifiDirect = false,
                suggestion = null,
                lastError = null,
                reconnectAttempts = 0,
                bytesRead = 0,
                bytesWritten = 0,
                accessoryManufacturer = liveAccessory.manufacturer,
                accessoryModel = liveAccessory.model,
            )
        }

        lateinit var s: CarSession
        s = CarSession(this, liveAccessory, showSupportPage = supportPageDue(fresh)) { reason ->
            handler.post {
                Log.i(TAG, "session ended: $reason")
                // A replaced session's end must not stop the service under the new one.
                if (session !== s) return@post
                session = null
                if (!stopping && !usbPhysicallyDetached && isTransportIoFailure(reason) && pendingAccessory != null) {
                    dev.caraalink.usb.UsbAccessoryHelper.recordUsbDrop()
                    scheduleTransportReconnect(reason)
                } else if (!usbPhysicallyDetached) {
                    stopSelfCleanly()
                }
            }
        }
        session = s
        if (!s.start()) {
            session = null
            val matchedAcc = runCatching {
                usbManager?.accessoryList?.firstOrNull {
                    dev.caraalink.usb.UsbAccessoryHelper.sameAccessory(it, liveAccessory)
                }
            }.getOrNull()
            val stillPresentWithoutPerm = matchedAcc != null &&
                runCatching { usbManager?.hasPermission(matchedAcc) == false }.getOrDefault(false)
            if (stillPresentWithoutPerm) {
                ConnectionStateHolder.update {
                    it.copy(phase = ConnectionPhase.ERROR, lastError = "No USB accessory permission")
                }
                dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
                stopSelfCleanly()
                return
            }
            // openAccessory() can fail this way for a beat right after a
            // physical USB-C reconnect (uevent port0-partner "add" lands a
            // few hundred ms before the accessory is actually openable) --
            // route through the retry path instead of giving up on the first miss.
            if (!stopping && !usbPhysicallyDetached && pendingAccessory != null) {
                scheduleTransportReconnect("openAccessory() returned null")
            } else if (!usbPhysicallyDetached) {
                ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = "openAccessory() returned null") }
                dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
                stopSelfCleanly()
            }
            return
        }
        if (AppSettings.shouldStartObdAutoConnect(AppSettings.pureAndroidAutoMode(this))) {
            dev.caraalink.obd.ObdConnectionManager.startIfAutoConnectEnabled(this)
        }
    }

    override fun onDestroy() {
        destroyed = true
        stopping = true
        isServiceRunning = false
        hasMicrophoneForegroundType = false
        hasLocationForegroundType = false
        handler.removeCallbacksAndMessages(null)
        dev.caraalink.obd.ObdConnectionManager.disconnect()
        closeWireless(disconnect = true)
        session?.stop()
        session = null
        ConnectionStateHolder.removeListener(stateListener)
        detachStopRunnable = null
        runCatching { unregisterReceiver(detachReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        sniffer?.stop()
        adbProbe?.stop()
        releaseWakeLock()
        runCatching {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.cancel(NOTIFICATION_ID)
            mgr?.cancel(OPEN_TO_RECONNECT_ID)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Called by the sniffer/transport layer (via ConnectionStateHolder) on
     * link loss. No auto-retry here (holding/retrying the accessory blocked
     * Android's app chooser on the next plug-in) -- just release everything;
     * [detachReceiver] handles the real "give it 30s in case it's a brief
     * reseat" grace period off the actual USB detach event instead.
     */
    // An ERROR left by the last service instance isn't news. Treating it as new stopped a replugged cable's session.
    private var lastPhase: ConnectionPhase? = ConnectionStateHolder.snapshot.phase

    private fun maybeScheduleReconnect(snapshot: ConnectionSnapshot) {
        val previous = lastPhase
        lastPhase = snapshot.phase
        // Never kill an active session, a queued transport retry, or a 30s detach reseat window.
        if (!shouldStopServiceForCableError(
                previous = previous,
                snapshot = snapshot,
                hasSession = session != null,
                hasPendingReconnect = transportReconnectRunnable != null,
                physicallyDetached = usbPhysicallyDetached,
            )
        ) return
        stopSelfCleanly()
    }

    /**
     * Android 14 refuses a microphone-typed start from the background (transport reconnects run there),
     * so fall back to connectedDevice alone rather than failing the session.
     */
    private fun maybeUpgradeForegroundWithMic() {
        if (hasMicrophoneForegroundType || stopping || destroyed) return
        val micGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!micGranted) return
        if (session == null && wirelessLink == null && pendingAccessory == null) return
        val isWireless = ConnectionStateHolder.snapshot.link == CarLink.WIRELESS
        try {
            startForegroundWithMic(wireless = isWireless)
        } catch (e: Exception) {
            Log.w(TAG, "maybeUpgradeForegroundWithMic skipped: ${e.message}")
        }
    }

    private fun maybeUpgradeForegroundWithLocation() {
        if (hasLocationForegroundType || stopping || destroyed) return
        if (!hasAnyLocationPermission()) return
        if (session == null && wirelessLink == null && pendingAccessory == null) return
        val isWireless = ConnectionStateHolder.snapshot.link == CarLink.WIRELESS
        try {
            startForegroundWithMic(wireless = isWireless)
        } catch (e: Exception) {
            Log.w(TAG, "maybeUpgradeForegroundWithLocation skipped: ${e.message}")
        }
    }

    private fun startForegroundWithMic(wireless: Boolean = false) {
        val notification = buildNotification(ConnectionStateHolder.snapshot)
        val micGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val locGranted = hasAnyLocationPermission()
        val locationType = if (locGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }

        // The microphone type only exists from Android 11; on 10 it's an undeclared type and throws.
        if (micGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        locationType,
                )
                hasMicrophoneForegroundType = true
                hasLocationForegroundType = locationType != 0
                isServiceRunning = true
                phoneLog.log("service started with microphone (location=${hasLocationForegroundType}, wireless=$wireless)")
                return
            } catch (e: SecurityException) {
                Log.w(TAG, "startForeground with microphone+location refused -- retrying fallback", e)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "startForeground with microphone+location blocked -- retrying fallback", e)
            }
        }
        hasMicrophoneForegroundType = false
        if (locationType != 0) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or locationType,
                )
                hasLocationForegroundType = true
                isServiceRunning = true
                phoneLog.log("service started with connectedDevice+location (wireless=$wireless)")
                return
            } catch (e: SecurityException) {
                Log.w(TAG, "startForeground with location refused -- retrying connectedDevice only", e)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "startForeground with location blocked -- retrying connectedDevice only", e)
            }
        }
        hasLocationForegroundType = false
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        isServiceRunning = true
        phoneLog.log("service started without microphone/location (mic=$micGranted, loc=$locGranted)")
    }

    private fun needsLocationForWifiDirect() = Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2

    private fun hasFineLocation() =
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun hasAnyLocationPermission() =
        hasFineLocation() ||
            checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    // --- wireless ---

    private fun beginWireless(target: RememberedCar?) {
        // startForegroundService needs startForeground even when there turns out to be nothing to do.
        val started = try {
            startForegroundWithMic(wireless = true)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "startForeground(wireless) refused", e)
            ConnectionStateHolder.update {
                it.copy(phase = ConnectionPhase.ERROR, wireless = WirelessPhase.FAILED, lastError = e.message ?: "Foreground permission denied")
            }
            stopSelf()
            false
        } catch (e: IllegalStateException) {
            Log.w(TAG, "startForeground(wireless) not allowed from current app state", e)
            ConnectionStateHolder.update {
                it.copy(phase = ConnectionPhase.ERROR, wireless = WirelessPhase.FAILED, lastError = e.message ?: "Background foreground start blocked")
            }
            stopSelf()
            false
        }
        if (!started) return
        if (target == null || ConnectionStateHolder.snapshot.link == CarLink.CABLE) {
            wirelessLog.log("start wireless ignored: ${if (target == null) "no car" else "cable session active"}")
            if (session == null) {
                stopping = true
                stopSelfCleanly()
            }
            return
        }
        wirelessLog.log("start wireless: looking for '${target.name}' ${target.address}")
        dev.caraalink.settings.CarProfiles.findAndApplyForCar(this, target.address)
        userStoppedService = false
        stopping = false
        ConnectionStateHolder.addListener(stateListener)
        acquireWakeLock()
        closeWireless(disconnect = false)
        wirelessTarget = target
        wirelessStreamed = false
        val wifiClientEnabled = runCatching {
            applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled == true
        }.getOrDefault(false)
        hotspotBlockingActive = dev.caraalink.wireless.HotspotNetworkHelper.isHotspotActive(this) && !wifiClientEnabled
        ConnectionStateHolder.update {
            it.copy(
                link = CarLink.WIRELESS,
                wireless = WirelessPhase.SEARCHING,
                hotspotBlockingWifiDirect = hotspotBlockingActive,
                suggestion = null,
                phase = ConnectionPhase.DISCONNECTED,
                target = target,
            )
        }
        startWirelessSession(fresh = true)
        if (AppSettings.shouldStartObdAutoConnect(AppSettings.pureAndroidAutoMode(this))) {
            dev.caraalink.obd.ObdConnectionManager.startIfAutoConnectEnabled(this)
        }
        val priorityIp = target.address.takeIf { dev.caraalink.wireless.HotspotNetworkHelper.isIpAddress(it) }
            ?: AppSettings.lastHotspotCarIp(this)
        wirelessLink = WirelessLink(this, wirelessLog, wirelessListener).also { it.scan(priorityIp) }
        armWirelessTimeout(SEARCH_TIMEOUT_MS) {
            endWireless(if (hotspotBlockingActive) WirelessPhase.HOTSPOT_CONFLICT else WirelessPhase.NOT_FOUND)
        }
    }

    private fun startWirelessSession(fresh: Boolean = false) {
        session?.stop()
        session = null
        lateinit var s: CarSession
        s = CarSession(this, null, keepAndroidAuto = true, showSupportPage = supportPageDue(fresh)) { reason -> handler.post { if (session === s) onWirelessSessionEnded(reason) } }
        session = s
        s.startWireless()
    }

    private val wirelessListener = object : WirelessLink.Listener {
        override fun onPeers(peers: List<NearbyDevice>) {
            val target = wirelessTarget ?: return
            if (connectingTo != null || carHost != null) return
            when (val match = findCar(peers, target)) {
                is CarMatch.Found -> connectToPeer(match.device, target)
                is CarMatch.SameName -> {
                    val networkMatch = dev.caraalink.wireless.findHotspotCar(
                        peers,
                        target,
                        AppSettings.lastHotspotCarIp(this@UsbLinkForegroundService),
                    )
                    if (networkMatch != null) {
                        connectToPeer(networkMatch, target)
                    } else {
                        ConnectionStateHolder.update { it.copy(suggestion = match.device) }
                    }
                }
                CarMatch.None -> {
                    val networkMatch = dev.caraalink.wireless.findHotspotCar(
                        peers,
                        target,
                        AppSettings.lastHotspotCarIp(this@UsbLinkForegroundService),
                    )
                    if (networkMatch != null) {
                        connectToPeer(networkMatch, target)
                    }
                }
            }
        }

        private fun connectToPeer(device: NearbyDevice, target: RememberedCar) {
            connectingTo = device.address
            // Preserve a saved P2P MAC when connecting transiently over a Hotspot or traditional Wi-Fi IP.
            val isNetworkIp = device.viaHotspot || device.viaWifiLan
            val preservedAddress = if (isNetworkIp && !dev.caraalink.wireless.HotspotNetworkHelper.isIpAddress(target.address)) {
                target.address
            } else {
                device.address
            }
            val found = target.copy(name = device.name.ifBlank { target.name }, address = preservedAddress)
            wirelessTarget = found
            val reconnecting = reconnectUntil > 0
            ConnectionStateHolder.update {
                it.copy(wireless = if (reconnecting) WirelessPhase.RECONNECTING else WirelessPhase.CONNECTING, suggestion = null, target = found)
            }
            wirelessLink?.connect(device.address)
            if (!reconnecting) armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
        }

        override fun onCarReachable(host: String, local: InetAddress?) {
            carHost = host to local
            if (ConnectionStateHolder.snapshot.wireless == WirelessPhase.SEARCHING) {
                ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.CONNECTING) }
                armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
            }
            sendHello(host, local)
        }

        override fun onGroupLost() {
            carHost = null
            connectingTo = null
            if (stopping || wirelessTarget == null) return
            val hotspotUp = dev.caraalink.wireless.HotspotNetworkHelper.isHotspotActive(this@UsbLinkForegroundService)
            if (hotspotUp) {
                hotspotBlockingActive = true
                ConnectionStateHolder.update { it.copy(hotspotBlockingWifiDirect = true) }
            }
            if (!wirelessStreamed) {
                wirelessLink?.scan()
                return
            }
            if (!hotspotUp && needsLocationForWifiDirect() && !hasFineLocation()) {
                notifyOpenToReconnect()
                endWireless(WirelessPhase.IDLE)
                return
            }
            wirelessLog.log("link lost -- reconnecting for up to ${RECONNECT_WINDOW_MS / 1000}s (hotspot=$hotspotUp)")
            reconnectUntil = android.os.SystemClock.elapsedRealtime() + RECONNECT_WINDOW_MS
            ConnectionStateHolder.update {
                it.copy(wireless = WirelessPhase.RECONNECTING, hotspotBlockingWifiDirect = hotspotUp)
            }
            val priorityIp = wirelessTarget?.address?.takeIf { dev.caraalink.wireless.HotspotNetworkHelper.isIpAddress(it) }
                ?: AppSettings.lastHotspotCarIp(this@UsbLinkForegroundService)
            startWirelessSession()
            wirelessLink?.scan(priorityIp)
            armWirelessTimeout(RECONNECT_WINDOW_MS) {
                endWireless(if (hotspotBlockingActive) WirelessPhase.HOTSPOT_CONFLICT else WirelessPhase.IDLE)
            }
        }

        override fun onWifiOff() {
            val hotspotUp = dev.caraalink.wireless.HotspotNetworkHelper.isHotspotActive(this@UsbLinkForegroundService)
            val wifiOn = runCatching {
                applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled == true
            }.getOrDefault(false)
            when {
                hotspotUp -> {
                    wirelessLog.log("Wi-Fi Direct reported off while Hotspot is active — staying in Hotspot fallback")
                    onHotspotBlockingWifiDirect()
                }
                wifiOn -> {
                    wirelessLog.log("Wi-Fi Direct off while traditional Wi-Fi stays enabled — keeping LAN scan")
                }
                else -> endWireless(WirelessPhase.WIFI_OFF)
            }
        }

        override fun onHotspotBlockingWifiDirect() {
            if (stopping || destroyed) return
            hotspotBlockingActive = true
            ConnectionStateHolder.update { it.copy(hotspotBlockingWifiDirect = true) }
        }

        override fun onWifiDirectRestored() {
            if (stopping || destroyed) return
            hotspotBlockingActive = false
            ConnectionStateHolder.update { it.copy(hotspotBlockingWifiDirect = false) }
        }
    }

    /** Our own name first; CarbitLink's only if the car hasn't connected back within 3 s. */
    private fun sendHello(host: String, local: InetAddress?) {
        helloThread?.interrupt()
        helloThread = Thread({
            val before = SocketTransport.accepted
            for ((label, pkg) in listOf("own" to packageName, "carbitlink" to CarHello.CARBITLINK_PACKAGE)) {
                if (stopping || destroyed || Thread.currentThread().isInterrupted) return@Thread
                val answered = CarHello.send(
                    host = host,
                    local = local,
                    packageName = pkg,
                    bindSocket = { sock ->
                        dev.caraalink.wireless.HotspotNetworkHelper.bindSocketToLocalNetwork(
                            this@UsbLinkForegroundService,
                            sock,
                            local,
                        )
                    },
                )
                val until = android.os.SystemClock.elapsedRealtime() + HELLO_WAIT_MS
                while (!stopping && !destroyed &&
                    SocketTransport.accepted == before &&
                    android.os.SystemClock.elapsedRealtime() < until
                ) {
                    try {
                        Thread.sleep(100)
                    } catch (_: InterruptedException) {
                        return@Thread
                    }
                }
                if (stopping || destroyed) return@Thread
                if (SocketTransport.accepted > before) {
                    wirelessLog.log("hello answered: $label (reply=$answered)")
                    return@Thread
                }
                wirelessLog.log("hello as $label: no connect-back (reply=$answered)")
            }
            if (!stopping && !destroyed) {
                handler.post { if (!stopping && !destroyed && carHost?.first == host) onAttemptFailed() }
            }
        }, "car-hello").apply {
            isDaemon = true
            start()
        }
    }

    /** Gives up, or inside the reconnect window drops the attempt and scans again. */
    private fun onAttemptFailed() {
        val phase = afterFailedAttempt(
            reconnectUntil = reconnectUntil,
            now = android.os.SystemClock.elapsedRealtime(),
            hotspotBlocking = hotspotBlockingActive,
        )
        if (phase != null) {
            endWireless(phase)
            return
        }
        wirelessLog.log("attempt failed -- scanning again inside the reconnect window")
        connectingTo = null
        carHost = null
        wirelessLink?.disconnect()
        wirelessLink?.scan()
    }

    private fun onWirelessStreaming() {
        val target = wirelessTarget ?: return
        cancelWirelessTimeout()
        reconnectUntil = 0L
        wirelessStreamed = true
        hotspotBlockingActive = false
        val hostIp = carHost?.first
        val viaNonP2p = hostIp != null &&
            dev.caraalink.wireless.HotspotNetworkHelper.isIpAddress(hostIp) &&
            !dev.caraalink.wireless.HotspotNetworkHelper.isP2pInterfaceName(
                runCatching {
                    carHost?.second?.let { java.net.NetworkInterface.getByInetAddress(it)?.name }
                }.getOrNull(),
            )
        if (viaNonP2p) {
            AppSettings.setLastHotspotCarIp(this, hostIp)
        }
        val snap = ConnectionStateHolder.snapshot
        val resolvedName = snap.headUnitName ?: snap.carName
        val mergedCar = dev.caraalink.wireless.mergeRememberedCar(
            previous = AppSettings.wirelessCar(this),
            connected = target,
            isDirectIp = viaNonP2p,
            resolvedCarName = resolvedName,
        )
        wirelessTarget = mergedCar
        AppSettings.setWirelessCar(this, mergedCar)
        ConnectionStateHolder.update {
            it.copy(wireless = WirelessPhase.IDLE, hotspotBlockingWifiDirect = false, suggestion = null, target = mergedCar)
        }
        wirelessLog.log("streaming to '${mergedCar.name}' -- remembered (hotspotIp=$viaNonP2p)")
    }

    /** The car closed its connections; a group that is still up gets a fresh session and one more hello. */
    private fun onWirelessSessionEnded(reason: String) {
        session = null
        if (stopping || wirelessLink == null) return
        wirelessLog.log("wireless session ended: $reason")
        val host = carHost ?: return
        startWirelessSession()
        sendHello(host.first, host.second)
    }

    private fun endWireless(phase: WirelessPhase) {
        wirelessLog.log("wireless ended: $phase")
        ConnectionStateHolder.update {
            it.copy(
                wireless = phase,
                hotspotBlockingWifiDirect = phase == WirelessPhase.HOTSPOT_CONFLICT,
            )
        }
        stopping = true
        stopSelfCleanly()
    }

    private fun closeWireless(disconnect: Boolean) {
        cancelWirelessTimeout()
        helloThread?.interrupt()
        helloThread = null
        wirelessLink?.let {
            if (disconnect) it.disconnect()
            it.close()
        }
        wirelessLink = null
        wirelessTarget = null
        connectingTo = null
        carHost = null
        reconnectUntil = 0L
        hotspotBlockingActive = false
    }

    private fun armWirelessTimeout(ms: Long, onTimeout: () -> Unit) {
        cancelWirelessTimeout()
        val r = Runnable { wirelessTimeout = null; onTimeout() }
        wirelessTimeout = r
        handler.postDelayed(r, ms)
    }

    private fun cancelWirelessTimeout() {
        wirelessTimeout?.let { handler.removeCallbacks(it) }
        wirelessTimeout = null
    }

    private fun notifyOpenToReconnect() {
        val name = wirelessTarget?.name ?: return
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(getString(R.string.app_name))
            .setSubText(getString(R.string.made_by))
            .setContentText(getString(R.string.wireless_open_to_reconnect, name))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(OPEN_TO_RECONNECT_ID, n) }
    }

    /** Reconnects pass fresh=false, so a drive that's already going never gets the page. */
    private fun supportPageDue(fresh: Boolean): Boolean = fresh && dev.caraalink.aa.AaSessionProbe.active == null &&
        dev.caraalink.support.SupportAsk.isDue(AppSettings.supportHelped(this), AppSettings.supported(this),
            AppSettings.supportCarPageShownAt(this), System.currentTimeMillis(), dev.caraalink.support.SupportAsk.CAR_PAGE_INTERVAL_MS)

    /** Transport-level read/write failure, as opposed to a clean close or a real unplug. */
    private fun isTransportIoFailure(reason: String): Boolean =
        reason.contains("read failed", ignoreCase = true) || reason.contains("write failed", ignoreCase = true) ||
            reason.startsWith("watchdog")

    private fun scheduleTransportReconnect(reason: String? = null) {
        if (stopping || usbPhysicallyDetached) {
            stopSelfCleanly()
            return
        }
        if (!AppSettings.autoReconnectUsb(this)) {
            Log.i(TAG, "scheduleTransportReconnect: disabled in settings, stopping")
            if (reason != null) {
                ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = reason) }
            }
            stopSelfCleanly()
            return
        }
        val accessory = pendingAccessory ?: run {
            stopSelfCleanly()
            return
        }
        val qd = QdTransport.matchesAccessory(accessory)
        // QDLink keeps trying while plugged in; an unplug still stops the service through detachReceiver.
        if (!qd && transportReconnectAttempts >= MAX_TRANSPORT_RECONNECT_ATTEMPTS) {
            Log.w(TAG, "scheduleTransportReconnect: giving up after $transportReconnectAttempts attempts")
            ConnectionStateHolder.update {
                it.copy(
                    phase = ConnectionPhase.ERROR,
                    lastError = reason ?: it.lastError ?: "USB reconnect limit reached",
                )
            }
            stopSelfCleanly()
            return
        }
        transportReconnectAttempts++
        val delayMs = if (qd) QD_RECONNECT_DELAYS_MS[minOf(transportReconnectAttempts, QD_RECONNECT_DELAYS_MS.size) - 1]
            else minOf(TRANSPORT_RECONNECT_BASE_DELAY_MS * (1L shl (transportReconnectAttempts - 1)), 15_000L)
        Log.i(TAG, "scheduleTransportReconnect: attempt $transportReconnectAttempts in ${delayMs}ms")
        ConnectionStateHolder.update {
            it.copy(
                phase = ConnectionPhase.RECONNECTING,
                reconnectAttempts = transportReconnectAttempts,
                lastError = reason ?: it.lastError,
            )
        }
        val runnable = Runnable {
            transportReconnectRunnable = null
            if (!stopping && !usbPhysicallyDetached) {
                val usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager
                val accessories = runCatching { usbManager?.accessoryList?.toList().orEmpty() }.getOrDefault(emptyList())
                val liveAccessory = accessories.firstOrNull {
                    dev.caraalink.usb.UsbAccessoryHelper.sameAccessory(it, accessory)
                } ?: accessories.firstOrNull()
                if (liveAccessory == null) {
                    Log.i(TAG, "scheduleTransportReconnect: accessory no longer listed, stopping retry")
                    ConnectionStateHolder.update {
                        it.copy(phase = ConnectionPhase.ERROR, lastError = "USB accessory detached")
                    }
                    stopSelfCleanly()
                    return@Runnable
                }
                if (runCatching { usbManager?.hasPermission(liveAccessory) == true }.getOrDefault(false).not()) {
                    Log.i(TAG, "scheduleTransportReconnect: accessory lacks permission, stopping retry")
                    ConnectionStateHolder.update {
                        it.copy(phase = ConnectionPhase.ERROR, lastError = "No USB accessory permission")
                    }
                    dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
                    stopSelfCleanly()
                    return@Runnable
                }
                pendingAccessory = liveAccessory
                beginSession(liveAccessory, fresh = false)
            }
        }
        transportReconnectRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private var cleaningUp = false

    private fun stopSelfCleanly() {
        // A session stopped in here reports ERROR, which reaches maybeScheduleReconnect and calls back in.
        if (cleaningUp) return
        cleaningUp = true
        try {
            cleanUp()
        } finally {
            cleaningUp = false
        }
    }

    private fun cleanUp() {
        // Remove listener & queued callbacks BEFORE updating ConnectionStateHolder so our own reset
        // cannot re-enqueue a sticky ongoing notification via updateNotification().
        ConnectionStateHolder.removeListener(stateListener)
        handler.removeCallbacksAndMessages(null)
        transportReconnectRunnable = null
        detachStopRunnable = null
        reattachPollRunnable = null
        pendingAccessory = null
        usbPhysicallyDetached = false
        transportReconnectAttempts = 0
        dev.caraalink.obd.ObdConnectionManager.disconnect()
        closeWireless(disconnect = true)
        session?.stop()
        session = null
        // Wireless sessions leave Android Auto running for a handover; the service ending is the last owner.
        dev.caraalink.aa.AaSessionProbe.active?.stop()
        dev.caraalink.aa.AndroidAutoServer.cancelNeedsTap(this)
        // Searching phases end with the service; NOT_FOUND, FAILED, WIFI_OFF and HOTSPOT_CONFLICT stay for Home unless user stopped.
        ConnectionStateHolder.update {
            val active = it.wireless == WirelessPhase.SEARCHING || it.wireless == WirelessPhase.CONNECTING || it.wireless == WirelessPhase.RECONNECTING
            val nextPhase = when {
                userStoppedService -> ConnectionPhase.DISCONNECTED
                it.phase.isCarConnected() -> ConnectionPhase.DISCONNECTED
                else -> it.phase
            }
            val nextWireless = if (active || userStoppedService) WirelessPhase.IDLE else it.wireless
            it.copy(
                link = CarLink.NONE,
                phase = nextPhase,
                lastError = if (userStoppedService) null else it.lastError,
                reconnectAttempts = 0,
                accessoryManufacturer = if (userStoppedService) null else it.accessoryManufacturer,
                accessoryModel = if (userStoppedService) null else it.accessoryModel,
                wireless = nextWireless,
                hotspotBlockingWifiDirect = if (nextWireless == WirelessPhase.HOTSPOT_CONFLICT) true else false,
                target = if (userStoppedService) null else it.target,
            )
        }
        sniffer?.stop()
        adbProbe?.stop()
        adbProbe = null
        releaseWakeLock()
        hasMicrophoneForegroundType = false
        hasLocationForegroundType = false
        isServiceRunning = false
        clearUsbStartPending()
        stopForeground(STOP_FOREGROUND_REMOVE)
        runCatching {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.cancel(NOTIFICATION_ID)
            mgr?.cancel(OPEN_TO_RECONNECT_ID)
        }
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "carbeam:usb-link").apply {
            setReferenceCounted(false)
            acquire(/* no timeout — released explicitly on stop/destroy */)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            runCatching { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.fgs_channel), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun updateNotification(snapshot: ConnectionSnapshot) {
        if (destroyed || stopping || cleaningUp) return
        maybeScheduleReconnect(snapshot)
        if (destroyed || stopping || cleaningUp) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
    }

    private fun buildNotification(snapshot: ConnectionSnapshot): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getBroadcast(
            this,
            101,
            Intent(this, AppActionReceiver::class.java).setAction(AppActionReceiver.ACTION_NOTIFICATION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val exitIntent = PendingIntent.getBroadcast(
            this,
            102,
            Intent(this, AppActionReceiver::class.java).setAction(AppActionReceiver.ACTION_NOTIFICATION_EXIT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        // Drivers see this on every drive, so plain words; the raw error stays in the logs.
        val carName = wirelessTarget?.name ?: snapshot.carName ?: snapshot.target?.name ?: ""
        val statusText = when {
            snapshot.link == CarLink.WIRELESS &&
                (snapshot.wireless == WirelessPhase.SEARCHING || snapshot.wireless == WirelessPhase.CONNECTING) &&
                snapshot.hotspotBlockingWifiDirect ->
                getString(R.string.fgs_hotspot_searching, carName.ifBlank { getString(R.string.row_car) })
            snapshot.link == CarLink.WIRELESS &&
                (snapshot.wireless == WirelessPhase.SEARCHING || snapshot.wireless == WirelessPhase.CONNECTING) ->
                getString(R.string.fgs_searching_wireless, carName.ifBlank { getString(R.string.row_car) })
            snapshot.link == CarLink.WIRELESS && snapshot.wireless == WirelessPhase.RECONNECTING ->
                getString(R.string.fgs_reconnecting_wireless, carName)
            snapshot.link == CarLink.WIRELESS && snapshot.phase == ConnectionPhase.STREAMING ->
                getString(R.string.fgs_connected_wireless, carName)
            else -> cableStatus(snapshot)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(getString(R.string.app_name))
            .setSubText(getString(R.string.made_by))
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.fgs_stop), stopIntent)
            .addAction(0, getString(R.string.fgs_exit_app), exitIntent)
            .build()
    }

    private fun cableStatus(snapshot: ConnectionSnapshot): String = when (snapshot.phase) {
        ConnectionPhase.STREAMING -> getString(R.string.fgs_connected)
        ConnectionPhase.ERROR -> getString(R.string.fgs_problem)
        ConnectionPhase.SNIFFING -> "Diagnostic sniffer running (${snapshot.bytesRead} bytes)"
        else -> getString(R.string.fgs_connecting)
    }

    companion object {
        private const val TAG = "UsbLinkForegroundService"
        private const val CHANNEL_ID = "usb_link"
        private const val NOTIFICATION_ID = 1
        private const val MAX_TRANSPORT_RECONNECT_ATTEMPTS = 6
        private const val TRANSPORT_RECONNECT_BASE_DELAY_MS = 2_000L
        /** QDLink ignores a cable session within 6 s of the last one (Shams-eldin's Emgrand Auto, from QDLink's code). */
        private val QD_RECONNECT_DELAYS_MS = longArrayOf(6_000, 6_000, 10_000, 30_000, 60_000)
        private const val OPEN_TO_RECONNECT_ID = 4
        private const val SEARCH_TIMEOUT_MS = 30_000L
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val RECONNECT_WINDOW_MS = 120_000L
        private const val HELLO_WAIT_MS = 3_000L

        const val ACTION_START_SNIFFER = "dev.caraalink.service.action.START_SNIFFER"
        const val ACTION_START_ADB_PROBE = "dev.caraalink.service.action.START_ADB_PROBE"
        const val ACTION_STOP = "dev.caraalink.service.action.STOP"
        const val ACTION_START_SESSION = "dev.caraalink.service.action.START_SESSION"
        const val EXTRA_FORCE_RESTART = "force_restart"
        /** A session that just failed stops the service; a leftover ERROR seen by a later update must not. */
        internal fun shouldStopOnError(previous: ConnectionPhase?, snapshot: ConnectionSnapshot): Boolean =
            snapshot.phase == ConnectionPhase.ERROR && previous != ConnectionPhase.ERROR && snapshot.link != CarLink.WIRELESS

        /** Only stop the service if no live cable session, backoff retry, or 30s detach grace window is active. */
        internal fun shouldStopServiceForCableError(
            previous: ConnectionPhase?,
            snapshot: ConnectionSnapshot,
            hasSession: Boolean,
            hasPendingReconnect: Boolean,
            physicallyDetached: Boolean,
        ): Boolean = shouldStopOnError(previous, snapshot) && !hasSession && !hasPendingReconnect && !physicallyDetached

        /** Null keeps trying: inside the mid-drive window a failed attempt goes back to scanning. */
        internal fun afterFailedAttempt(
            reconnectUntil: Long,
            now: Long,
            hotspotBlocking: Boolean = false,
        ): WirelessPhase? =
            when {
                now < reconnectUntil -> null
                hotspotBlocking -> WirelessPhase.HOTSPOT_CONFLICT
                else -> WirelessPhase.FAILED
            }

        internal fun shouldIgnoreDuplicateAutoStart(
            forceRestart: Boolean,
            physicallyDetached: Boolean,
            stopping: Boolean,
            sameTarget: Boolean,
            link: CarLink,
            phase: ConnectionPhase,
            hasSession: Boolean,
            hasPendingReconnect: Boolean,
        ): Boolean {
            if (forceRestart || physicallyDetached || stopping || !sameTarget || link != CarLink.CABLE) return false
            return (hasSession && phase.isCarConnected()) || hasPendingReconnect
        }

        const val ACTION_START_WIRELESS = "dev.caraalink.service.action.START_WIRELESS"
        const val ACTION_UPGRADE_MICROPHONE = "dev.caraalink.service.action.UPGRADE_MICROPHONE"
        const val ACTION_UPGRADE_LOCATION = "dev.caraalink.service.action.UPGRADE_LOCATION"
        const val EXTRA_CAR_ADDRESS = "car_address"
        const val EXTRA_CAR_NAME = "car_name"

        private const val USB_START_PENDING_WINDOW_MS = 2_000L

        @Volatile
        private var isServiceRunning = false

        @Volatile
        private var usbStartPendingUntilElapsedMs = 0L

        @Volatile
        private var userStoppedWireless = false

        internal fun markUsbStartPending() {
            usbStartPendingUntilElapsedMs = android.os.SystemClock.elapsedRealtime() + USB_START_PENDING_WINDOW_MS
        }

        internal fun clearUsbStartPending() {
            usbStartPendingUntilElapsedMs = 0L
        }

        fun markUserStoppedWireless() {
            userStoppedWireless = true
        }

        fun clearUserStoppedWireless() {
            userStoppedWireless = false
        }

        fun isUserStoppedWireless(): Boolean = userStoppedWireless

        fun isServiceActive(): Boolean = isServiceRunning

        fun isActivelyStreamingCable(accessory: UsbAccessory): Boolean {
            if (!isServiceRunning) return false
            val snap = ConnectionStateHolder.snapshot
            if (snap.link != CarLink.CABLE || snap.phase != ConnectionPhase.STREAMING) return false
            return dev.caraalink.usb.UsbAccessoryHelper.sameAccessoryIdentity(
                mfgA = snap.accessoryManufacturer,
                modA = snap.accessoryModel,
                descA = null,
                uriA = null,
                mfgB = accessory.manufacturer,
                modB = accessory.model,
                descB = accessory.description,
                uriB = accessory.uri,
            )
        }

        fun isUsbSessionActiveOrStarting(): Boolean {
            if (android.os.SystemClock.elapsedRealtime() < usbStartPendingUntilElapsedMs) return true
            if (!isServiceRunning) return false
            val snap = ConnectionStateHolder.snapshot
            return snap.link == CarLink.CABLE && snap.phase.isCarConnected()
        }

        fun stopIfRunning(context: Context) {
            val ctx = context.applicationContext
            val snap = ConnectionStateHolder.snapshot
            if (snap.link == CarLink.CABLE) {
                val usbManager = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager
                val firstAcc = runCatching { usbManager?.accessoryList?.firstOrNull() }.getOrNull()
                if (firstAcc != null) {
                    dev.caraalink.usb.UsbAccessoryHelper.markUserStopped(firstAcc)
                }
            }
            if (snap.link == CarLink.WIRELESS || dev.caraalink.ui.isWirelessSearchingOrConnecting(snap)) {
                markUserStoppedWireless()
            }
            clearUsbStartPending()
            val intent = Intent(ctx, UsbLinkForegroundService::class.java)
            if (!isServiceRunning) {
                cancelStaleServiceNotifications(ctx)
                runCatching { ctx.stopService(intent) }
                ConnectionStateHolder.update {
                    it.copy(
                        link = CarLink.NONE,
                        phase = ConnectionPhase.DISCONNECTED,
                        wireless = WirelessPhase.IDLE,
                        lastError = null,
                        target = null,
                    )
                }
                dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
                return
            }
            runCatching {
                ctx.startService(intent.setAction(ACTION_STOP))
            }.onFailure {
                cancelStaleServiceNotifications(ctx)
                runCatching { ctx.stopService(intent) }
            }
        }

        fun forceStopNotificationsAndService(context: Context) {
            val ctx = context.applicationContext
            markUserStoppedWireless()
            val usbManager = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager
            val firstAcc = runCatching { usbManager?.accessoryList?.firstOrNull() }.getOrNull()
            if (firstAcc != null) {
                dev.caraalink.usb.UsbAccessoryHelper.markUserStopped(firstAcc)
            }
            clearUsbStartPending()
            val intent = Intent(ctx, UsbLinkForegroundService::class.java)
            if (isServiceRunning) {
                runCatching { ctx.startService(intent.setAction(ACTION_STOP)) }
            }
            runCatching { ctx.stopService(intent) }
            cancelStaleServiceNotifications(ctx)
            dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
        }

        private fun cancelStaleServiceNotifications(context: Context) {
            runCatching {
                val mgr = context.getSystemService(NotificationManager::class.java)
                mgr?.cancel(NOTIFICATION_ID)
                mgr?.cancel(OPEN_TO_RECONNECT_ID)
            }
            runCatching { dev.caraalink.aa.AndroidAutoServer.cancelNeedsTap(context) }
        }

        fun requestMicrophoneUpgradeIfRunning(context: Context) {
            if (!isServiceRunning) return
            val ctx = context.applicationContext
            val micGranted = ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!micGranted) return
            runCatching {
                ctx.startService(
                    Intent(ctx, UsbLinkForegroundService::class.java).setAction(ACTION_UPGRADE_MICROPHONE),
                )
            }
        }

        fun requestLocationUpgradeIfRunning(context: Context) {
            if (!isServiceRunning) return
            val ctx = context.applicationContext
            val locGranted =
                ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED ||
                    ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!locGranted) return
            runCatching {
                ctx.startService(
                    Intent(ctx, UsbLinkForegroundService::class.java).setAction(ACTION_UPGRADE_LOCATION),
                )
            }
        }
    }
}
