package dev.caraalink.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import dev.caraalink.R
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.diagnostics.DiagnosticLogger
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
 * Main-thread on-device [SpeechRecognizer] & [TextToSpeech] controller for hands-free voice control.
 * Supports Car Bluetooth SCO/BLE mic routing via [CarAudioRouter], partial live transcripts,
 * bilingual built-in rules, user-defined custom commands, and spoken confirmation feedback.
 */
class VoiceControlManager(
    context: Context,
    private val callbacksProvider: () -> VoiceExecutionCallbacks,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val logger = DiagnosticLogger(appContext, "voice")

    private val _state = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
    private var isActiveSession = false

    private val autoResetRunnable = Runnable {
        if (_state.value !is VoiceUiState.Listening) {
            _state.value = VoiceUiState.Idle
        }
    }

    fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun isSpeechRecognitionAvailable(): Boolean =
        runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

    fun toggleListening() {
        if (_state.value is VoiceUiState.Listening) {
            stopListening()
        } else {
            startListening()
        }
    }

    fun startListening() {
        runOnMain {
            mainHandler.removeCallbacks(autoResetRunnable)
            if (!hasRecordAudioPermission()) {
                val msg = appContext.getString(R.string.voice_permission_needed)
                _state.value = VoiceUiState.Error(msg)
                scheduleAutoReset(4_000L)
                return@runOnMain
            }
            if (!isSpeechRecognitionAvailable()) {
                val msg = appContext.getString(R.string.voice_unavailable)
                _state.value = VoiceUiState.Error(msg)
                speakIfEnabled(msg)
                scheduleAutoReset(4_000L)
                return@runOnMain
            }

            runCatching { tts?.stop() }

            val usingBtMic = if (AppSettings.useCarBluetoothMic(appContext)) {
                CarAudioRouter.activateCarBluetoothMic(appContext) != null
            } else {
                false
            }

            val rec = ensureRecognizer()
            if (rec == null) {
                CarAudioRouter.resetAfterMicCapture(appContext)
                val msg = appContext.getString(R.string.voice_unavailable)
                _state.value = VoiceUiState.Error(msg)
                scheduleAutoReset(4_000L)
                return@runOnMain
            }

            isActiveSession = true
            _state.value = VoiceUiState.Listening(partialTranscript = "", usingCarBtMic = usingBtMic)

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }
            runCatching {
                rec.startListening(intent)
                logger.log("SpeechRecognizer listening started (btMic=$usingBtMic)")
            }.onFailure { err ->
                isActiveSession = false
                CarAudioRouter.resetAfterMicCapture(appContext)
                logger.log("Failed to start SpeechRecognizer: ${err.message}")
                _state.value = VoiceUiState.Error(appContext.getString(R.string.voice_unavailable))
                scheduleAutoReset(4_000L)
            }
        }
    }

    fun stopListening() {
        runOnMain {
            isActiveSession = false
            runCatching { recognizer?.stopListening() }
            CarAudioRouter.resetAfterMicCapture(appContext)
            if (_state.value is VoiceUiState.Listening) {
                _state.value = VoiceUiState.Idle
            }
        }
    }

    fun cancelListening() {
        runOnMain {
            isActiveSession = false
            mainHandler.removeCallbacks(autoResetRunnable)
            runCatching { recognizer?.cancel() }
            CarAudioRouter.resetAfterMicCapture(appContext)
            _state.value = VoiceUiState.Idle
        }
    }

    fun dismissBanner() {
        runOnMain {
            mainHandler.removeCallbacks(autoResetRunnable)
            if (_state.value !is VoiceUiState.Listening) {
                _state.value = VoiceUiState.Idle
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
            val msg = appContext.getString(R.string.voice_not_recognized, "")
            _state.value = VoiceUiState.Error(msg)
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
            _state.value = VoiceUiState.Error(message = msg, transcript = top)
            speakIfEnabled(msg)
            scheduleAutoReset(3_800L)
            return
        }

        val result = VoiceCommandExecutor.execute(appContext, matched, callbacksProvider())
        _state.value = if (result.succeeded) {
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
        }
        speakIfEnabled(result.feedbackMessage)
        scheduleAutoReset(3_400L)
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        if (recognizer == null) {
            recognizer = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }
                .onSuccess { rec -> rec.setRecognitionListener(recognitionListener) }
                .getOrNull()
        }
        return recognizer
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
            CarAudioRouter.resetAfterMicCapture(appContext)
            if (!wasActive && error == SpeechRecognizer.ERROR_CLIENT) return

            val message = when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    appContext.getString(R.string.voice_permission_needed)
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    appContext.getString(R.string.voice_not_recognized, "—")
                else -> appContext.getString(R.string.voice_err_generic, error)
            }
            logger.log("SpeechRecognizer onError code=$error")
            _state.value = VoiceUiState.Error(message)
            scheduleAutoReset(3_500L)
        }

        override fun onResults(results: Bundle?) {
            isActiveSession = false
            CarAudioRouter.resetAfterMicCapture(appContext)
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
                _state.value = cur.copy(partialTranscript = partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun speakIfEnabled(text: String) {
        if (!AppSettings.voiceFeedbackTts(appContext) || text.isBlank()) return
        runOnMain {
            if (tts == null) {
                pendingSpeech = text
                tts = TextToSpeech(appContext) { status ->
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
        mainHandler.removeCallbacksAndMessages(null)
        runOnMain {
            isActiveSession = false
            CarAudioRouter.resetAfterMicCapture(appContext)
            runCatching { recognizer?.destroy() }
            recognizer = null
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
