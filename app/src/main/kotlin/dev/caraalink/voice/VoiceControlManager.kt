package dev.caraalink.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFocusRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

sealed interface VoiceUiState {
    data object Idle : VoiceUiState
    data class Listening(
        val partialTranscript: String = "",
        val usingCarBtMic: Boolean = false,
        val isPhoneFallback: Boolean = false,
    ) : VoiceUiState

    data class Executed(
        val transcript: String,
        val actionType: VoiceActionType,
        val feedbackMessage: String,
    ) : VoiceUiState

    data class Error(
        val message: String,
        val transcript: String? = null,
    ) : VoiceUiState
}

object VoiceTriggerBus {
    @Volatile
    private var handler: (() -> Boolean)? = null

    fun register(fn: () -> Boolean) {
        handler = fn
    }

    fun unregister() {
        handler = null
    }

    fun trigger(): Boolean = handler?.invoke() == true
}

/**
 * Process-wide host for [VoiceControlManager] so the car cockpit "Voz" button,
 * steering wheel voice keys, and phone Compose UI all share the exact same
 * active voice session and state — even when [MainActivity] is backgrounded or closed.
 */
object VoiceSessionHost {
    private val _sharedState = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
    val state: StateFlow<VoiceUiState> = _sharedState.asStateFlow()

    @Volatile
    private var manager: VoiceControlManager? = null

    @Volatile
    private var uiOwner: Any? = null

    @Volatile
    private var uiCallbacksProvider: (() -> VoiceExecutionCallbacks)? = null

    @Volatile
    private var uiPermissionRequester: (() -> Unit)? = null

    @Volatile
    private var appContext: Context? = null

    fun getOrCreate(context: Context): VoiceControlManager {
        val ctx = context.applicationContext
        appContext = ctx
        manager?.let { return it }
        return synchronized(this) {
            manager ?: VoiceControlManager(
                context = ctx,
                callbacksProvider = { uiCallbacksProvider?.invoke() ?: defaultBackgroundCallbacks(ctx) },
                onStateMirror = { _sharedState.value = it },
            ).also { mgr ->
                manager = mgr
                _sharedState.value = mgr.state.value
            }
        }
    }

    fun attachUi(
        owner: Any,
        context: Context,
        callbacksProvider: () -> VoiceExecutionCallbacks,
        onRequestMicPermission: () -> Unit,
    ): VoiceControlManager {
        uiOwner = owner
        uiCallbacksProvider = callbacksProvider
        uiPermissionRequester = onRequestMicPermission
        val mgr = getOrCreate(context)
        VoiceTriggerBus.register {
            triggerWithUi(context)
            true
        }
        return mgr
    }

    fun detachUi(owner: Any) {
        if (uiOwner !== owner) return
        uiOwner = null
        uiCallbacksProvider = null
        uiPermissionRequester = null
        val ctx = appContext
        if (ctx != null) {
            VoiceTriggerBus.register {
                toggleFromCar(ctx)
                true
            }
        } else {
            VoiceTriggerBus.unregister()
        }
    }

    fun shutdown() {
        VoiceTriggerBus.unregister()
        uiOwner = null
        uiCallbacksProvider = null
        uiPermissionRequester = null
        val mgr = synchronized(this) {
            manager.also { manager = null }
        }
        mgr?.destroy()
        _sharedState.value = VoiceUiState.Idle
    }

    fun triggerWithUi(context: Context) {
        val mgr = getOrCreate(context)
        if (!mgr.hasRecordAudioPermission()) {
            val requester = uiPermissionRequester
            if (requester != null) {
                requester()
            } else {
                mgr.reportPermissionMissing(fromCarDisplay = false)
            }
            return
        }
        UsbLinkForegroundService.requestMicrophoneUpgradeIfRunning(context)
        mgr.toggleListening(fromCarDisplay = false)
    }

    fun toggleFromCar(context: Context): Boolean {
        val mgr = getOrCreate(context)
        if (!mgr.hasRecordAudioPermission()) {
            val requester = uiPermissionRequester
            if (requester != null) {
                // Ask in phone UI while also displaying a clear notice on the car screen.
                requester()
            }
            mgr.reportPermissionMissing(fromCarDisplay = true)
            return true
        }
        UsbLinkForegroundService.requestMicrophoneUpgradeIfRunning(context)
        mgr.toggleListening(fromCarDisplay = true)
        return true
    }

    private fun defaultBackgroundCallbacks(ctx: Context): VoiceExecutionCallbacks =
        VoiceExecutionCallbacks(
            onOpenMultimedia = {
                runCatching {
                    ctx.startActivity(
                        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
            onOpenDiagnosticReport = {
                runCatching {
                    ctx.startActivity(
                        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
            onToggleDimScreen = {},
        )
}

/**
 * Main-thread [SpeechRecognizer] & [TextToSpeech] controller for hands-free voice control.
 * Supports Car Bluetooth SCO/BLE mic routing via [CarAudioRouter], automatic phone-mic fallback
 * and recognizer recreation on audio/client/busy errors, on-device speech fallback on Android 12+,
 * partial live transcripts, and spoken confirmation feedback.
 */
class VoiceControlManager(
    context: Context,
    private val callbacksProvider: () -> VoiceExecutionCallbacks,
    private val onStateMirror: ((VoiceUiState) -> Unit)? = null,
) {
    companion object {
        internal fun shouldRetryOnPhoneMic(
            errorCode: Int,
            attemptedBtMic: Boolean,
            alreadyRetried: Boolean,
        ): Boolean {
            if (!attemptedBtMic || alreadyRetried) return false
            return errorCode == SpeechRecognizer.ERROR_AUDIO ||
                errorCode == SpeechRecognizer.ERROR_CLIENT ||
                errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
        }

        internal fun shouldRecreateRecognizer(errorCode: Int): Boolean =
            errorCode == SpeechRecognizer.ERROR_AUDIO ||
                errorCode == SpeechRecognizer.ERROR_CLIENT ||
                errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                errorCode == SpeechRecognizer.ERROR_SERVER ||
                errorCode == SpeechRecognizer.ERROR_NETWORK ||
                errorCode == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val logger = DiagnosticLogger(appContext, "voice")

    private val _state = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var recognizer: SpeechRecognizer? = null
    private var recognizerOnDevice = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
    private var isActiveSession = false
    private var attemptedBtMic = false
    private var retriedOnPhoneMicThisTurn = false
    private var retriedOnDeviceThisTurn = false
    private var fromCarSession = false
    private var voiceAudioFocus: AudioFocusRequest? = null
    @Volatile
    private var destroyed = false

    private val autoResetRunnable = Runnable {
        if (!destroyed && _state.value !is VoiceUiState.Listening) {
            publishState(VoiceUiState.Idle)
        }
    }

    private fun publishState(next: VoiceUiState) {
        _state.value = next
        onStateMirror?.invoke(next)
    }

    fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun isOnDeviceRecognitionAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)

    fun isSpeechRecognitionAvailable(): Boolean =
        runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false) ||
            isOnDeviceRecognitionAvailable()

    fun reportPermissionMissing(fromCarDisplay: Boolean) {
        runOnMain {
            mainHandler.removeCallbacks(autoResetRunnable)
            val msg = appContext.getString(
                if (fromCarDisplay) R.string.voice_permission_needed_car else R.string.voice_permission_needed,
            )
            publishState(VoiceUiState.Error(msg))
            scheduleAutoReset(5_000L)
        }
    }

    fun toggleListening(fromCarDisplay: Boolean = false) {
        if (_state.value is VoiceUiState.Listening) {
            stopListening()
        } else {
            startListening(fromCarDisplay = fromCarDisplay)
        }
    }

    fun startListening(fromCarDisplay: Boolean = false) {
        runOnMain {
            retriedOnPhoneMicThisTurn = false
            retriedOnDeviceThisTurn = false
            fromCarSession = fromCarDisplay
            startListeningInternal(forcePhoneMic = false, preferOnDevice = false)
        }
    }

    private fun startListeningInternal(
        forcePhoneMic: Boolean,
        preferOnDevice: Boolean,
    ) {
        if (destroyed) return
        mainHandler.removeCallbacks(autoResetRunnable)
        if (!hasRecordAudioPermission()) {
            val msg = appContext.getString(
                if (fromCarSession) R.string.voice_permission_needed_car else R.string.voice_permission_needed,
            )
            publishState(VoiceUiState.Error(msg))
            scheduleAutoReset(5_000L)
            return
        }
        if (!isSpeechRecognitionAvailable()) {
            val msg = appContext.getString(R.string.voice_unavailable)
            publishState(VoiceUiState.Error(msg))
            speakIfEnabled(msg)
            scheduleAutoReset(4_500L)
            return
        }

        runCatching { tts?.stop() }
        CarAudioRouter.abandonVoiceAudioFocus(appContext, voiceAudioFocus)
        voiceAudioFocus = CarAudioRouter.requestVoiceAudioFocus(appContext)

        val shouldTryBt = !forcePhoneMic &&
            AppSettings.useCarBluetoothMic(appContext) &&
            CarAudioRouter.hasBluetoothConnectPermission(appContext) &&
            CarAudioRouter.hasRealBluetoothMic(appContext)

        val usingBtMic = if (shouldTryBt) {
            CarAudioRouter.activateCarBluetoothMic(appContext) != null
        } else {
            CarAudioRouter.ensureMediaRoutingReady(appContext)
            false
        }
        attemptedBtMic = usingBtMic

        val rec = ensureRecognizer(preferOnDevice = preferOnDevice)
        if (rec == null) {
            cleanupAudioAfterAttempt()
            val msg = appContext.getString(R.string.voice_unavailable)
            publishState(VoiceUiState.Error(msg))
            scheduleAutoReset(4_500L)
            return
        }

        isActiveSession = true
        publishState(
            VoiceUiState.Listening(
                partialTranscript = "",
                usingCarBtMic = usingBtMic,
                isPhoneFallback = forcePhoneMic && AppSettings.useCarBluetoothMic(appContext),
            ),
        )

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
        }
        runCatching {
            rec.startListening(intent)
            logger.log("SpeechRecognizer listening started (btMic=$usingBtMic onDevice=$recognizerOnDevice fallback=$forcePhoneMic)")
        }.onFailure { err ->
            isActiveSession = false
            releaseRecognizer()
            cleanupAudioAfterAttempt()
            logger.log("Failed to start SpeechRecognizer: ${err.message}")
            if (usingBtMic && !retriedOnPhoneMicThisTurn) {
                retriedOnPhoneMicThisTurn = true
                mainHandler.postDelayed(
                    { startListeningInternal(forcePhoneMic = true, preferOnDevice = preferOnDevice) },
                    140L,
                )
            } else {
                publishState(VoiceUiState.Error(appContext.getString(R.string.voice_err_audio)))
                scheduleAutoReset(4_000L)
            }
        }
    }

    fun stopListening() {
        runOnMain {
            if (destroyed) return@runOnMain
            isActiveSession = false
            val rec = recognizer
            if (rec != null) {
                // Let onResults/onError finish draining buffered speech before releasing BT SCO / focus.
                runCatching { rec.stopListening() }
            } else {
                cleanupAudioAfterAttempt()
            }
            if (_state.value is VoiceUiState.Listening) {
                publishState(VoiceUiState.Idle)
            }
        }
    }

    fun cancelListening() {
        runOnMain {
            isActiveSession = false
            mainHandler.removeCallbacks(autoResetRunnable)
            runCatching { recognizer?.cancel() }
            cleanupAudioAfterAttempt()
            publishState(VoiceUiState.Idle)
        }
    }

    fun dismissBanner() {
        runOnMain {
            mainHandler.removeCallbacks(autoResetRunnable)
            if (_state.value !is VoiceUiState.Listening) {
                publishState(VoiceUiState.Idle)
            }
        }
    }

    /**
     * Evaluates a recognized transcript (or direct utterance) against custom + built-in rules
     * and dispatches the matching action via [VoiceCommandExecutor].
     */
    fun processTranscript(transcript: String) {
        processCandidates(listOf(transcript))
    }

    private fun processCandidates(candidates: List<String>) {
        val cleaned = candidates.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) {
            val msg = appContext.getString(R.string.voice_err_timeout)
            publishState(VoiceUiState.Error(msg))
            speakIfEnabled(msg)
            scheduleAutoReset(3_500L)
            return
        }

        val customCommands = VoiceCommandMatcher.parseCustomJson(
            AppSettings.customVoiceCommandsJson(appContext),
        )
        var matched: MatchedVoiceCommand? = null
        var matchedSpoken = cleaned.first()
        for (candidate in cleaned) {
            val hit = VoiceCommandMatcher.match(candidate, customCommands)
            if (hit != null) {
                matched = hit
                matchedSpoken = candidate
                break
            }
        }

        if (matched == null) {
            val top = cleaned.first()
            val msg = appContext.getString(R.string.voice_not_recognized, top)
            logger.log("No voice command match for '$top'")
            publishState(VoiceUiState.Error(message = msg, transcript = top))
            speakIfEnabled(msg)
            scheduleAutoReset(3_800L)
            return
        }

        val result = VoiceCommandExecutor.execute(appContext, matched, callbacksProvider())
        publishState(
            if (result.succeeded) {
                VoiceUiState.Executed(
                    transcript = matchedSpoken,
                    actionType = result.actionType,
                    feedbackMessage = result.feedbackMessage,
                )
            } else {
                VoiceUiState.Error(
                    message = result.feedbackMessage,
                    transcript = matchedSpoken,
                )
            },
        )
        speakIfEnabled(result.feedbackMessage)
        scheduleAutoReset(3_400L)
    }

    private fun ensureRecognizer(preferOnDevice: Boolean): SpeechRecognizer? {
        if (recognizer != null && recognizerOnDevice == preferOnDevice) {
            return recognizer
        }
        releaseRecognizer()

        if (!preferOnDevice && runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)) {
            val standard = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }
                .onSuccess { rec -> rec.setRecognitionListener(recognitionListener) }
                .getOrNull()
            if (standard != null) {
                recognizer = standard
                recognizerOnDevice = false
                return standard
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isOnDeviceRecognitionAvailable()) {
            val onDevice = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext) }
                .onSuccess { rec -> rec.setRecognitionListener(recognitionListener) }
                .getOrNull()
            if (onDevice != null) {
                recognizer = onDevice
                recognizerOnDevice = true
                return onDevice
            }
        }

        return null
    }

    private fun releaseRecognizer() {
        runCatching { recognizer?.destroy() }
        recognizer = null
        recognizerOnDevice = false
    }

    private fun cleanupAudioAfterAttempt() {
        CarAudioRouter.abandonVoiceAudioFocus(appContext, voiceAudioFocus)
        voiceAudioFocus = null
        CarAudioRouter.resetAfterMicCapture(appContext)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            isActiveSession = false
        }

        override fun onError(error: Int) {
            val wasActive = isActiveSession
            isActiveSession = false
            cleanupAudioAfterAttempt()
            if (destroyed) return
            if (!wasActive && error == SpeechRecognizer.ERROR_CLIENT) return

            logger.log("SpeechRecognizer onError code=$error btMic=$attemptedBtMic onDevice=$recognizerOnDevice")

            if (shouldRecreateRecognizer(error)) {
                releaseRecognizer()
            }

            if (shouldRetryOnPhoneMic(error, attemptedBtMic, retriedOnPhoneMicThisTurn)) {
                retriedOnPhoneMicThisTurn = true
                logger.log("Retrying SpeechRecognizer on phone mic after BT error=$error")
                mainHandler.postDelayed(
                    {
                        if (!destroyed) startListeningInternal(forcePhoneMic = true, preferOnDevice = recognizerOnDevice)
                    },
                    140L,
                )
                return
            }

            val networkLike = error == SpeechRecognizer.ERROR_NETWORK ||
                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                error == SpeechRecognizer.ERROR_SERVER
            if (networkLike && !recognizerOnDevice && !retriedOnDeviceThisTurn && isOnDeviceRecognitionAvailable()) {
                retriedOnDeviceThisTurn = true
                logger.log("Retrying SpeechRecognizer with on-device engine after error=$error")
                mainHandler.postDelayed(
                    {
                        if (!destroyed) startListeningInternal(forcePhoneMic = true, preferOnDevice = true)
                    },
                    120L,
                )
                return
            }

            val message = mapSpeechErrorMessage(error)
            publishState(VoiceUiState.Error(message))
            scheduleAutoReset(4_000L)
        }

        override fun onResults(results: Bundle?) {
            isActiveSession = false
            cleanupAudioAfterAttempt()
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            processCandidates(list)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            val cur = _state.value
            if (cur is VoiceUiState.Listening && partial.isNotEmpty()) {
                publishState(cur.copy(partialTranscript = partial))
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun mapSpeechErrorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            appContext.getString(R.string.voice_permission_needed)
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            appContext.getString(R.string.voice_err_timeout)
        SpeechRecognizer.ERROR_AUDIO ->
            appContext.getString(R.string.voice_err_audio)
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        SpeechRecognizer.ERROR_SERVER ->
            appContext.getString(R.string.voice_err_network)
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            appContext.getString(R.string.voice_err_busy)
        SpeechRecognizer.ERROR_CLIENT ->
            appContext.getString(R.string.voice_err_client)
        else ->
            appContext.getString(R.string.voice_err_generic, error)
    }

    private fun speakIfEnabled(text: String) {
        if (destroyed || !AppSettings.voiceFeedbackTts(appContext) || text.isBlank()) return
        runOnMain {
            if (destroyed) return@runOnMain
            if (tts == null) {
                pendingSpeech = text
                tts = TextToSpeech(appContext) { status ->
                    if (destroyed) return@TextToSpeech
                    if (status == TextToSpeech.SUCCESS) {
                        tts?.language = Locale.getDefault()
                        ttsReady = true
                        pendingSpeech?.let { queued ->
                            pendingSpeech = null
                            tts?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "carbeam-voice-fb")
                        }
                    } else {
                        ttsReady = false
                        pendingSpeech = null
                    }
                }
            } else if (ttsReady) {
                tts?.language = Locale.getDefault()
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "carbeam-voice-fb")
            } else {
                pendingSpeech = text
            }
        }
    }

    private fun scheduleAutoReset(delayMs: Long) {
        if (destroyed) return
        mainHandler.removeCallbacks(autoResetRunnable)
        mainHandler.postDelayed(autoResetRunnable, delayMs)
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun destroy() {
        destroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        runOnMain {
            isActiveSession = false
            cleanupAudioAfterAttempt()
            releaseRecognizer()
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
            ttsReady = false
            pendingSpeech = null
        }
    }
}
