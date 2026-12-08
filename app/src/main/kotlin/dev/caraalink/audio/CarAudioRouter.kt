package dev.caraalink.audio

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class AudioOutputTarget {
    BLUETOOTH_A2DP,
    BLUETOOTH_BLE,
    WIRED_HEADSET,
    PHONE_SPEAKER,
}

data class AudioRouteSnapshot(
    val setting: AppSettings.AaAudioRoute = AppSettings.AaAudioRoute.BT_PREFERRED,
    val bluetoothConnected: Boolean = false,
    val bluetoothDeviceName: String? = null,
    val activeTarget: AudioOutputTarget = AudioOutputTarget.PHONE_SPEAKER,
    val bluetoothMicAvailable: Boolean = false,
    val lastSteeringKey: String? = null,
    val lastSteeringKeyAt: Long = 0L,
)

data class BtMicActivationResult(
    val inputDevice: AudioDeviceInfo?,
    val usedBluetoothMic: Boolean,
    val reason: String,
)

/**
 * Central Bluetooth & media audio router.
 *
 * Monitors live audio output devices via [AudioDeviceCallback] so connecting or disconnecting
 * a car Bluetooth A2DP / BLE Audio link hot-switches playback immediately, provides a 1-tap
 * route toggle between Bluetooth-preferred and phone speaker, and safely negotiates HFP/SCO/BLE
 * car microphone routing with automatic phone-mic fallback.
 */
object CarAudioRouter {

    private val _state = MutableStateFlow(AudioRouteSnapshot())
    val state: StateFlow<AudioRouteSnapshot> = _state.asStateFlow()

    private val monitoring = AtomicBoolean(false)
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var lastSteeringKeyLabel: String? = null

    @Volatile
    private var lastSteeringKeyTimestamp: Long = 0L

    private var deviceCallback: AudioDeviceCallback? = null

    fun startMonitoring(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        refresh(ctx)
        if (!monitoring.compareAndSet(false, true)) return

        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                refresh(ctx)
                notifyListeners()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                refresh(ctx)
                notifyListeners()
            }
        }
        deviceCallback = cb
        am.registerAudioDeviceCallback(cb, mainHandler)
    }

    fun shutdown(context: Context) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am != null) {
            deviceCallback?.let { runCatching { am.unregisterAudioDeviceCallback(it) } }
            runCatching {
                @Suppress("DEPRECATION")
                if (am.isBluetoothScoOn) {
                    am.stopBluetoothSco()
                    am.isBluetoothScoOn = false
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { am.clearCommunicationDevice() }
            }
            runCatching {
                if (am.mode != AudioManager.MODE_NORMAL) {
                    am.mode = AudioManager.MODE_NORMAL
                }
            }
        }
        deviceCallback = null
        monitoring.set(false)
        listeners.clear()
        mainHandler.removeCallbacksAndMessages(null)
    }

    fun registerRouteListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun unregisterRouteListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        listeners.forEach { listener -> runCatching { listener() } }
    }

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun hasRealBluetoothMic(context: Context): Boolean {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AudioManager::class.java) ?: return false
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
        val hasScoOrBleInput = findBluetoothMicInput(inputs) != null
        val hasCommDevice = hasBluetoothConnectPermission(ctx) && findBluetoothCommDevice(am) != null
        val hasHfp = hasConnectedHandsFreeProfile(ctx)
        return hasRealBluetoothMicDevice(
            hasScoOrBleInput = hasScoOrBleInput,
            hasScoOrBleCommDevice = hasCommDevice,
            hasHfpHeadset = hasHfp,
        )
    }

    internal fun hasRealBluetoothMicDevice(
        hasScoOrBleInput: Boolean,
        hasScoOrBleCommDevice: Boolean,
        hasHfpHeadset: Boolean,
    ): Boolean = hasScoOrBleInput || hasScoOrBleCommDevice || hasHfpHeadset

    fun findBuiltInMicInput(context: Context): AudioDeviceInfo? {
        val am = context.applicationContext.getSystemService(AudioManager::class.java) ?: return null
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        return inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            ?: inputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
    }

    fun refresh(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val setting = AppSettings.aaAudioRoute(ctx)
        val am = ctx.getSystemService(AudioManager::class.java)
        val outputs = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()
        val btDevice = findBluetoothMediaDevice(outputs)
        val wiredDevice = findWiredHeadsetDevice(outputs)
        val btName = btDevice?.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: readConnectedA2dpProfileName(ctx)
            ?: readConnectedHeadsetProfileName(ctx)
        val btConnected = btDevice != null || btName != null

        val activeTarget = resolveTarget(
            setting = setting,
            hasBtA2dp = outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP },
            hasBtBle = outputs.any { isBleMediaDevice(it.type) },
            hasWired = wiredDevice != null,
        )
        val inputs = am?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.toList().orEmpty()
        val hasBtMic = hasRealBluetoothMicDevice(
            hasScoOrBleInput = findBluetoothMicInput(inputs) != null,
            hasScoOrBleCommDevice = am != null && hasBluetoothConnectPermission(ctx) && findBluetoothCommDevice(am) != null,
            hasHfpHeadset = hasConnectedHandsFreeProfile(ctx),
        )

        _state.value = AudioRouteSnapshot(
            setting = setting,
            bluetoothConnected = btConnected,
            bluetoothDeviceName = btName,
            activeTarget = activeTarget,
            bluetoothMicAvailable = hasBtMic,
            lastSteeringKey = lastSteeringKeyLabel,
            lastSteeringKeyAt = lastSteeringKeyTimestamp,
        )
    }

    fun preferredMediaOutputDevice(context: Context): AudioDeviceInfo? {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AudioManager::class.java) ?: return null
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        val setting = AppSettings.aaAudioRoute(ctx)
        val bt = findBluetoothMediaDevice(outputs)
        val wired = findWiredHeadsetDevice(outputs)
        val speaker = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        return when (setting) {
            AppSettings.AaAudioRoute.BT_PREFERRED, AppSettings.AaAudioRoute.PHONE_DIRECT ->
                bt ?: wired ?: speaker
            AppSettings.AaAudioRoute.DEVICE_ONLY ->
                speaker ?: wired
        }
    }

    /**
     * Toggles between prioritizing car Bluetooth (`BT_PREFERRED`) and forcing the phone speaker
     * (`DEVICE_ONLY`), updating active audio tracks immediately.
     */
    fun toggleQuickBluetoothRoute(context: Context): AppSettings.AaAudioRoute {
        val ctx = context.applicationContext
        val current = AppSettings.aaAudioRoute(ctx)
        val next = if (current == AppSettings.AaAudioRoute.DEVICE_ONLY) {
            AppSettings.AaAudioRoute.BT_PREFERRED
        } else {
            AppSettings.AaAudioRoute.DEVICE_ONLY
        }
        AppSettings.setAaAudioRoute(ctx, next)
        ensureMediaRoutingReady(ctx)
        refresh(ctx)
        notifyListeners()
        DiagnosticLogger(ctx, "aa-audio").log("Quick audio route toggled -> $next")
        return next
    }

    /**
     * Blocking Bluetooth HFP/SCO/BLE mic negotiation for background capture threads (such as
     * `AaMicCapture` and the live mic diagnostic test). Waits up to [timeoutMs] for the SCO/BLE
     * communication link to come up; if the car is A2DP-only, permission is missing, or SCO fails
     * to connect within the timeout, resets audio routing back to [AudioManager.MODE_NORMAL] so
     * callers can fall back immediately to the built-in phone mic.
     */
    fun activateCarBluetoothMicBlocking(
        context: Context,
        timeoutMs: Long = 900L,
    ): BtMicActivationResult {
        val ctx = context.applicationContext
        val log = DiagnosticLogger(ctx, "aa-audio")
        val am = ctx.getSystemService(AudioManager::class.java)
            ?: return BtMicActivationResult(null, false, "no_audio_manager")

        if (AppSettings.aaAudioRoute(ctx) == AppSettings.AaAudioRoute.DEVICE_ONLY ||
            !AppSettings.useCarBluetoothMic(ctx)
        ) {
            ensureMediaRoutingReady(ctx)
            return BtMicActivationResult(null, false, "phone_only")
        }

        if (!hasBluetoothConnectPermission(ctx)) {
            log.log("activateCarBluetoothMicBlocking: BLUETOOTH_CONNECT missing -> phone mic")
            return BtMicActivationResult(null, false, "bt_permission_missing")
        }

        val initialInputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
        val initialBtInput = findBluetoothMicInput(initialInputs)
        val commDev = findBluetoothCommDevice(am)
        val hfpConnected = hasConnectedHandsFreeProfile(ctx)
        if (initialBtInput == null && commDev == null && !hfpConnected) {
            log.log("activateCarBluetoothMicBlocking: no HFP/SCO/BLE mic connected -> phone mic")
            return BtMicActivationResult(null, false, "no_hfp_or_sco_mic")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && commDev != null) {
            val result = activateViaCommunicationDevice(ctx, am, commDev, timeoutMs, log)
            if (result != null) return result
        }

        @Suppress("DEPRECATION")
        val scoSupported = runCatching { am.isBluetoothScoAvailableOffCall }.getOrDefault(false)
        if (scoSupported && (hfpConnected || initialBtInput != null)) {
            val legacyResult = activateViaLegacySco(ctx, am, timeoutMs, log)
            if (legacyResult != null) return legacyResult
        }

        ensureMediaRoutingReady(ctx)
        return BtMicActivationResult(null, false, "bt_sco_unavailable")
    }

    private fun activateViaCommunicationDevice(
        ctx: Context,
        am: AudioManager,
        commDev: AudioDeviceInfo,
        timeoutMs: Long,
        log: DiagnosticLogger,
    ): BtMicActivationResult? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val latch = CountDownLatch(1)
        val listener = AudioManager.OnCommunicationDeviceChangedListener { device ->
            if (device != null && (device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || isBleMediaDevice(device.type))) {
                latch.countDown()
            }
        }
        val directExecutor = Executor { it.run() }
        var registered = false
        try {
            runCatching {
                am.addOnCommunicationDeviceChangedListener(directExecutor, listener)
                registered = true
            }
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            val setOk = runCatching { am.setCommunicationDevice(commDev) }.getOrDefault(false)
            if (!setOk) {
                log.log("setCommunicationDevice(${commDev.productName}) returned false")
                ensureMediaRoutingReady(ctx)
                return null
            }

            val deadline = SystemClock.uptimeMillis() + timeoutMs
            while (SystemClock.uptimeMillis() < deadline) {
                val activeComm = runCatching { am.communicationDevice }.getOrNull()
                val btInput = findBluetoothMicInput(am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList())
                val activeMatches = activeComm != null &&
                    (activeComm.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || isBleMediaDevice(activeComm.type))
                if (activeMatches && btInput != null) {
                    log.log("activateViaCommunicationDevice: ready btInput=${btInput.productName} type=${btInput.type}")
                    return BtMicActivationResult(btInput, true, "bt_comm_active")
                }
                val remaining = (deadline - SystemClock.uptimeMillis()).coerceIn(1L, 80L)
                latch.await(remaining, TimeUnit.MILLISECONDS)
            }

            val activeComm = runCatching { am.communicationDevice }.getOrNull()
            val btInput = findBluetoothMicInput(am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList())
            val activeMatches = activeComm != null &&
                (activeComm.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || isBleMediaDevice(activeComm.type))
            return if (activeMatches || btInput != null) {
                log.log("activateViaCommunicationDevice: settled btInput=${btInput?.productName} comm=${activeComm?.type}")
                BtMicActivationResult(btInput, true, "bt_comm_settled")
            } else {
                log.log("activateViaCommunicationDevice: timed out waiting for SCO/BLE comm device")
                ensureMediaRoutingReady(ctx)
                null
            }
        } catch (t: Throwable) {
            log.log("activateViaCommunicationDevice failed: ${t.message}")
            ensureMediaRoutingReady(ctx)
            return null
        } finally {
            if (registered) {
                runCatching { am.removeOnCommunicationDeviceChangedListener(listener) }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun activateViaLegacySco(
        ctx: Context,
        am: AudioManager,
        timeoutMs: Long,
        log: DiagnosticLogger,
    ): BtMicActivationResult? {
        val latch = CountDownLatch(1)
        var scoState = AudioManager.SCO_AUDIO_STATE_DISCONNECTED
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val state = intent?.getIntExtra(
                    AudioManager.EXTRA_SCO_AUDIO_STATE,
                    AudioManager.SCO_AUDIO_STATE_ERROR,
                ) ?: return
                scoState = state
                if (state == AudioManager.SCO_AUDIO_STATE_CONNECTED ||
                    state == AudioManager.SCO_AUDIO_STATE_ERROR
                ) {
                    latch.countDown()
                }
            }
        }
        var registered = false
        try {
            ContextCompat.registerReceiver(
                ctx,
                receiver,
                IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED),
                ContextCompat.RECEIVER_EXPORTED,
            )
            registered = true
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.startBluetoothSco()
            am.isBluetoothScoOn = true

            if (!am.isBluetoothScoOn || scoState != AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            }
            val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
            val btInput = findBluetoothMicInput(inputs)
            return if (scoState == AudioManager.SCO_AUDIO_STATE_CONNECTED ||
                (scoState != AudioManager.SCO_AUDIO_STATE_ERROR && (am.isBluetoothScoOn || btInput != null))
            ) {
                log.log("activateViaLegacySco: connected state=$scoState btInput=${btInput?.productName}")
                BtMicActivationResult(btInput, true, "bt_sco_connected")
            } else {
                log.log("activateViaLegacySco: timeout/error state=$scoState")
                ensureMediaRoutingReady(ctx)
                null
            }
        } catch (t: Throwable) {
            log.log("activateViaLegacySco failed: ${t.message}")
            ensureMediaRoutingReady(ctx)
            return null
        } finally {
            if (registered) {
                runCatching { ctx.unregisterReceiver(receiver) }
            }
        }
    }

    /**
     * Non-blocking Bluetooth mic activation for main-thread callers (e.g. [dev.caraalink.voice.VoiceControlManager]).
     * Only activates communication mode when [BLUETOOTH_CONNECT] is granted and a real HFP/SCO/BLE
     * voice device exists, so A2DP-only stereos never lock [AudioManager] in `MODE_IN_COMMUNICATION`.
     */
    fun activateCarBluetoothMic(context: Context): AudioDeviceInfo? {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AudioManager::class.java) ?: return null
        if (AppSettings.aaAudioRoute(ctx) == AppSettings.AaAudioRoute.DEVICE_ONLY ||
            !AppSettings.useCarBluetoothMic(ctx)
        ) {
            ensureMediaRoutingReady(ctx)
            return null
        }
        if (!hasBluetoothConnectPermission(ctx)) {
            return null
        }

        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
        val initialBtInput = findBluetoothMicInput(inputs)
        val commDev = findBluetoothCommDevice(am)
        val hfpConnected = hasConnectedHandsFreeProfile(ctx)
        if (initialBtInput == null && commDev == null && !hfpConnected) {
            return null
        }

        var activated = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && commDev != null) {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                activated = am.setCommunicationDevice(commDev)
            }
            if (!activated && (hfpConnected || initialBtInput != null)) {
                @Suppress("DEPRECATION")
                if (am.isBluetoothScoAvailableOffCall) {
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    @Suppress("DEPRECATION")
                    am.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    am.isBluetoothScoOn = true
                    activated = true
                }
            }
        }
        if (!activated) {
            ensureMediaRoutingReady(ctx)
            return null
        }
        val btInput = findBluetoothMicInput(am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList())
        DiagnosticLogger(ctx, "aa-audio").log(
            "activateCarBluetoothMic: activated=$activated btInput=${btInput?.productName} type=${btInput?.type}",
        )
        return btInput ?: commDev
    }

    /** Ensures SCO / communication lock is cleared so A2DP/BLE media playback reaches the car. */
    fun ensureMediaRoutingReady(context: Context) {
        val am = context.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            }
            @Suppress("DEPRECATION")
            if (am.isBluetoothScoOn) {
                am.stopBluetoothSco()
                am.isBluetoothScoOn = false
            }
            if (am.mode != AudioManager.MODE_NORMAL) {
                am.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    fun resetAfterMicCapture(context: Context) {
        ensureMediaRoutingReady(context)
        refresh(context)
        notifyListeners()
    }

    fun requestMediaAudioFocus(
        context: Context,
        listener: AudioManager.OnAudioFocusChangeListener,
    ): AudioFocusRequest? {
        val am = context.getSystemService(AudioManager::class.java) ?: return null
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(listener, mainHandler)
            .build()
        runCatching { am.requestAudioFocus(req) }
        return req
    }

    fun abandonMediaAudioFocus(context: Context, request: AudioFocusRequest?) {
        val req = request ?: return
        val am = context.getSystemService(AudioManager::class.java) ?: return
        runCatching { am.abandonAudioFocusRequest(req) }
    }

    fun requestVoiceAudioFocus(
        context: Context,
        listener: AudioManager.OnAudioFocusChangeListener = AudioManager.OnAudioFocusChangeListener {},
    ): AudioFocusRequest? {
        val am = context.getSystemService(AudioManager::class.java) ?: return null
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener(listener, mainHandler)
            .build()
        runCatching { am.requestAudioFocus(req) }
        return req
    }

    fun abandonVoiceAudioFocus(context: Context, request: AudioFocusRequest?) {
        val req = request ?: return
        val am = context.getSystemService(AudioManager::class.java) ?: return
        runCatching { am.abandonAudioFocusRequest(req) }
    }

    fun dispatchMediaKey(context: Context, keyCode: Int) {
        val am = context.getSystemService(AudioManager::class.java) ?: return
        val now = SystemClock.uptimeMillis()
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        }
    }

    fun recordSteeringKey(label: String) {
        lastSteeringKeyLabel = label
        lastSteeringKeyTimestamp = System.currentTimeMillis()
        _state.value = _state.value.copy(
            lastSteeringKey = label,
            lastSteeringKeyAt = lastSteeringKeyTimestamp,
        )
    }

    fun triggerVoiceAssistant(context: Context): Boolean {
        val voiceIntent = Intent(Intent.ACTION_VOICE_COMMAND)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(voiceIntent) }.isSuccess) return true
        val speechIntent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(speechIntent) }.isSuccess
    }

    fun isSystemMusicActive(context: Context): Boolean {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        return runCatching { am.isMusicActive }.getOrDefault(false)
    }

    internal fun resolveTarget(
        setting: AppSettings.AaAudioRoute,
        hasBtA2dp: Boolean,
        hasBtBle: Boolean,
        hasWired: Boolean,
    ): AudioOutputTarget = when (setting) {
        AppSettings.AaAudioRoute.DEVICE_ONLY -> AudioOutputTarget.PHONE_SPEAKER
        AppSettings.AaAudioRoute.BT_PREFERRED, AppSettings.AaAudioRoute.PHONE_DIRECT -> when {
            hasBtA2dp -> AudioOutputTarget.BLUETOOTH_A2DP
            hasBtBle -> AudioOutputTarget.BLUETOOTH_BLE
            hasWired -> AudioOutputTarget.WIRED_HEADSET
            else -> AudioOutputTarget.PHONE_SPEAKER
        }
    }

    private fun findBluetoothMediaDevice(outputs: List<AudioDeviceInfo>): AudioDeviceInfo? =
        outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            ?: outputs.firstOrNull { isBleMediaDevice(it.type) }

    private fun findBluetoothMicInput(inputs: List<AudioDeviceInfo>): AudioDeviceInfo? =
        inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            ?: inputs.firstOrNull { isBleMediaDevice(it.type) }

    private fun findBluetoothCommDevice(am: AudioManager): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return runCatching {
            am.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || isBleMediaDevice(it.type)
            }
        }.getOrNull()
    }

    private fun findWiredHeadsetDevice(outputs: List<AudioDeviceInfo>): AudioDeviceInfo? =
        outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }

    private fun isBleMediaDevice(type: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)

    private fun hasConnectedHandsFreeProfile(context: Context): Boolean {
        if (!hasBluetoothConnectPermission(context)) return false
        return try {
            val bm = context.getSystemService(BluetoothManager::class.java) ?: return false
            val adapter = bm.adapter ?: return false
            if (!adapter.isEnabled) return false
            bm.getConnectedDevices(BluetoothProfile.HEADSET).isNotEmpty()
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun readConnectedHeadsetProfileName(context: Context): String? {
        if (!hasBluetoothConnectPermission(context)) return null
        return try {
            val bm = context.getSystemService(BluetoothManager::class.java) ?: return null
            val adapter = bm.adapter ?: return null
            if (!adapter.isEnabled) return null
            bm.getConnectedDevices(BluetoothProfile.HEADSET)
                .firstOrNull()?.name?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun readConnectedA2dpProfileName(context: Context): String? {
        if (!hasBluetoothConnectPermission(context)) return null
        return try {
            val bm = context.getSystemService(BluetoothManager::class.java) ?: return null
            val adapter = bm.adapter ?: return null
            if (!adapter.isEnabled) return null
            val connected = bm.getConnectedDevices(BluetoothProfile.A2DP)
            connected.firstOrNull()?.name?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }
}
