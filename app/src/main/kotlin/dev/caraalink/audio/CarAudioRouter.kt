package dev.caraalink.audio

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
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
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet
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

/**
 * Central Bluetooth & media audio router.
 *
 * Monitors live audio output devices via [AudioDeviceCallback] so connecting or disconnecting
 * a car Bluetooth A2DP / BLE Audio link hot-switches playback immediately, provides a 1-tap
 * route toggle between Bluetooth-preferred and phone speaker, and dispatches media transport keys.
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

    fun startMonitoring(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        refresh(ctx)
        if (!monitoring.compareAndSet(false, true)) return

        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        am.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    refresh(ctx)
                    notifyListeners()
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    refresh(ctx)
                    notifyListeners()
                }
            },
            mainHandler,
        )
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
        val btConnected = btDevice != null || btName != null

        val activeTarget = resolveTarget(
            setting = setting,
            hasBtA2dp = outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP },
            hasBtBle = outputs.any { isBleMediaDevice(it.type) },
            hasWired = wiredDevice != null,
        )
        val inputs = am?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.toList().orEmpty()
        val hasBtMic = findBluetoothMicInput(inputs) != null || btConnected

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
     * Activates the connected car Bluetooth microphone (`SCO` / `BLE`) for voice capture
     * when `BT_PREFERRED` / car mic routing is enabled, returning the matching input
     * [AudioDeviceInfo] so [android.media.AudioRecord] can bind to it directly.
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

        var activated = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val commDev = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || isBleMediaDevice(it.type)
                }
                if (commDev != null) {
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    activated = am.setCommunicationDevice(commDev)
                }
            }
            if (!activated) {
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
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
        val btInput = findBluetoothMicInput(inputs)
        DiagnosticLogger(ctx, "aa-audio").log(
            "activateCarBluetoothMic: activated=$activated btInput=${btInput?.productName} type=${btInput?.type}",
        )
        return btInput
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
        am.requestAudioFocus(req)
        return req
    }

    fun abandonMediaAudioFocus(context: Context, request: AudioFocusRequest?) {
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
        val voiceIntent = android.content.Intent(android.content.Intent.ACTION_VOICE_COMMAND)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(voiceIntent) }.isSuccess) return true
        val speechIntent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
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

    private fun findWiredHeadsetDevice(outputs: List<AudioDeviceInfo>): AudioDeviceInfo? =
        outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }

    private fun isBleMediaDevice(type: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)

    private fun readConnectedA2dpProfileName(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return runCatching {
            val bm = context.getSystemService(BluetoothManager::class.java) ?: return null
            val adapter = bm.adapter ?: return null
            if (!adapter.isEnabled) return null
            val connected = bm.getConnectedDevices(BluetoothProfile.A2DP)
            connected.firstOrNull()?.name?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }
}
