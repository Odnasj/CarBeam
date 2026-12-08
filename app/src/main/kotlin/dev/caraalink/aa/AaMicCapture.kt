package dev.caraalink.aa

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

data class AaMicDiagnostics(
    val active: Boolean = false,
    val label: String = "idle",
    val permissionMissing: Boolean = false,
    val silencedBySystem: Boolean = false,
    val lastPeak: Int = 0,
    val fallbackToPhone: Boolean = false,
)

object AaMicStatusStore {
    private val _state = MutableStateFlow(AaMicDiagnostics())
    val state: StateFlow<AaMicDiagnostics> = _state.asStateFlow()

    fun update(transform: (AaMicDiagnostics) -> AaMicDiagnostics) {
        _state.value = transform(_state.value)
    }
}

/**
 * Captures microphone audio and streams it to [onChunk] as raw PCM, in the
 * 16kHz/16-bit/mono format advertised in [AaServiceDiscovery]'s mic service.
 *
 * Runs Bluetooth HFP/SCO/BLE negotiation off the caller thread so AA protocol
 * framing never blocks, guards against missing `RECORD_AUDIO` permissions, and
 * automatically falls back to the built-in phone mic if Bluetooth SCO or Android 14+
 * background restrictions produce pure silence or fail to initialize.
 */
class AaMicCapture(private val context: Context, private val onChunk: (ByteArray) -> Unit) {

    companion object {
        private const val SAMPLE_RATE = 16_000
        // 20ms per chunk at 16kHz/16-bit/mono.
        private const val CHUNK_BYTES = (SAMPLE_RATE / 50) * 2
        private const val BT_SILENCE_FALLBACK_CHUNKS = 60 // ~1.2s of pure zero samples

        internal fun hasRecordAudioPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        internal fun shouldFallbackToPhoneMic(
            usingBtMic: Boolean,
            alreadySwitched: Boolean,
            zeroPeakChunks: Int,
            isClientSilenced: Boolean,
            thresholdChunks: Int = BT_SILENCE_FALLBACK_CHUNKS,
        ): Boolean {
            if (!usingBtMic || alreadySwitched) return false
            return isClientSilenced || zeroPeakChunks >= thresholdChunks
        }
    }

    private val appContext = context.applicationContext
    private val logger = DiagnosticLogger(appContext, "aa-mic")
    private val running = AtomicBoolean(false)

    @Volatile
    private var thread: Thread? = null

    @Volatile
    private var record: AudioRecord? = null

    fun start(): Boolean {
        if (!hasRecordAudioPermission(appContext)) {
            logger.log("RECORD_AUDIO permission missing -- AA mic cannot start")
            AaMicStatusStore.update {
                it.copy(
                    active = false,
                    permissionMissing = true,
                    label = "permission_missing",
                )
            }
            return false
        }
        if (!running.compareAndSet(false, true)) return true

        AaMicStatusStore.update {
            AaMicDiagnostics(active = true, label = "starting", permissionMissing = false)
        }

        val worker = Thread({
            runCaptureLoop()
        }, "AaMicCapture").apply { isDaemon = true }
        thread = worker
        worker.start()
        return true
    }

    @SuppressLint("MissingPermission")
    private fun runCaptureLoop() {
        var currentRec: AudioRecord? = null
        try {
            val useBtSetting = AppSettings.aaAudioRoute(appContext) != AppSettings.AaAudioRoute.DEVICE_ONLY &&
                AppSettings.useCarBluetoothMic(appContext)

            val btResult = if (useBtSetting) {
                CarAudioRouter.activateCarBluetoothMicBlocking(appContext, timeoutMs = 850L)
            } else {
                CarAudioRouter.ensureMediaRoutingReady(appContext)
                null
            }

            if (!running.get()) return

            var usingBtMic = btResult?.usedBluetoothMic == true
            var switchedToPhoneFallback = false

            currentRec = if (usingBtMic) {
                openRecorder(preferredDevice = btResult?.inputDevice)
            } else {
                openRecorder(preferredDevice = CarAudioRouter.findBuiltInMicInput(appContext))
            }

            if (currentRec == null && usingBtMic && running.get()) {
                logger.log("BT AudioRecord failed (${btResult?.reason}) -> falling back to phone mic")
                CarAudioRouter.ensureMediaRoutingReady(appContext)
                usingBtMic = false
                switchedToPhoneFallback = true
                currentRec = openRecorder(preferredDevice = CarAudioRouter.findBuiltInMicInput(appContext))
            }

            if (!running.get()) {
                releaseRecorder(currentRec)
                currentRec = null
                return
            }

            if (currentRec == null) {
                logger.log("AudioRecord failed to initialize on all mic routes")
                AaMicStatusStore.update {
                    it.copy(active = false, label = "init_failed", fallbackToPhone = switchedToPhoneFallback)
                }
                return
            }

            record = currentRec
            AaMicStatusStore.update {
                it.copy(
                    active = true,
                    permissionMissing = false,
                    fallbackToPhone = switchedToPhoneFallback,
                    label = when {
                        usingBtMic -> "bt_mic"
                        switchedToPhoneFallback -> "phone_fallback"
                        else -> "phone_mic"
                    },
                )
            }
            logger.log(
                "AA mic capture active usingBt=$usingBtMic fallback=$switchedToPhoneFallback " +
                    "routed=${runCatching { currentRec?.routedDevice?.type }.getOrNull()}",
            )

            val buf = ByteArray(CHUNK_BYTES)
            var chunks = 0
            var periodPeak = 0
            var consecutiveZeroChunks = 0

            while (running.get()) {
                val activeRec = currentRec ?: break
                val n = runCatching { activeRec.read(buf, 0, buf.size) }.getOrDefault(-1)
                if (n <= 0) {
                    if (usingBtMic && !switchedToPhoneFallback) {
                        consecutiveZeroChunks += 10
                    }
                    if (!running.get()) break
                    if (shouldFallbackToPhoneMic(
                            usingBtMic = usingBtMic,
                            alreadySwitched = switchedToPhoneFallback,
                            zeroPeakChunks = consecutiveZeroChunks,
                            isClientSilenced = false,
                        )
                    ) {
                        currentRec = switchToPhoneFallback(activeRec)
                        usingBtMic = false
                        switchedToPhoneFallback = true
                        consecutiveZeroChunks = 0
                        if (currentRec == null) break
                    }
                    continue
                }

                var chunkPeak = 0
                for (i in 0 until n - 1 step 2) {
                    val sample = abs((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF))
                    if (sample > chunkPeak) chunkPeak = sample
                }
                if (chunkPeak > periodPeak) periodPeak = chunkPeak
                if (chunkPeak == 0) {
                    consecutiveZeroChunks++
                } else {
                    consecutiveZeroChunks = 0
                }

                val silenced = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching { activeRec.activeRecordingConfiguration?.isClientSilenced == true }.getOrDefault(false)
                } else {
                    false
                }

                if (shouldFallbackToPhoneMic(
                        usingBtMic = usingBtMic,
                        alreadySwitched = switchedToPhoneFallback,
                        zeroPeakChunks = consecutiveZeroChunks,
                        isClientSilenced = silenced,
                    )
                ) {
                    logger.log("BT mic silent/silenced (zeros=$consecutiveZeroChunks silenced=$silenced) -> switching to phone mic")
                    currentRec = switchToPhoneFallback(activeRec)
                    usingBtMic = false
                    switchedToPhoneFallback = true
                    consecutiveZeroChunks = 0
                    if (currentRec == null) break
                }

                // Once a second: log peak and silence diagnostics.
                if (++chunks % 50 == 0) {
                    val lastPeak = periodPeak
                    runCatching {
                        logger.log(
                            "peak=$lastPeak silenced=$silenced device=${activeRec.routedDevice?.type} bt=$usingBtMic",
                        )
                    }
                    AaMicStatusStore.update {
                        it.copy(
                            active = true,
                            lastPeak = lastPeak,
                            silencedBySystem = silenced,
                            fallbackToPhone = switchedToPhoneFallback,
                        )
                    }
                    periodPeak = 0
                }

                onChunk(if (n == buf.size) buf.copyOf() else buf.copyOf(n))
            }
        } catch (t: Throwable) {
            logger.log("AaMicCapture loop aborted: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
            thread = null
            val activeRecord = record
            record = null
            releaseRecorder(currentRec)
            if (activeRecord !== currentRec) {
                releaseRecorder(activeRecord)
            }
            CarAudioRouter.resetAfterMicCapture(appContext)
            AaMicStatusStore.update { it.copy(active = false) }
        }
    }

    private fun switchToPhoneFallback(oldRec: AudioRecord): AudioRecord? {
        releaseRecorder(oldRec)
        record = null
        CarAudioRouter.ensureMediaRoutingReady(appContext)
        val fallbackRec = openRecorder(preferredDevice = CarAudioRouter.findBuiltInMicInput(appContext))
        record = fallbackRec
        AaMicStatusStore.update {
            it.copy(
                active = fallbackRec != null,
                fallbackToPhone = true,
                label = if (fallbackRec != null) "phone_fallback" else "fallback_failed",
            )
        }
        return fallbackRec
    }

    @SuppressLint("MissingPermission")
    private fun openRecorder(preferredDevice: AudioDeviceInfo?): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) {
            logger.log("getMinBufferSize failed: $minBuf")
            return null
        }
        val bufSize = minBuf.coerceAtLeast(CHUNK_BYTES * 4)
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        for (source in sources) {
            val rec = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize,
                )
            }.getOrNull() ?: continue

            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { rec.release() }
                continue
            }

            if (preferredDevice != null) {
                val preferredOk = runCatching { rec.setPreferredDevice(preferredDevice) }.getOrDefault(false)
                logger.log("setPreferredDevice(${preferredDevice.productName}, type=${preferredDevice.type}) -> $preferredOk (src=$source)")
            }

            val started = runCatching {
                rec.startRecording()
                rec.recordingState == AudioRecord.RECORDSTATE_RECORDING
            }.getOrDefault(false)

            if (started) return rec
            logger.log("startRecording failed on source=$source")
            runCatching { rec.release() }
        }
        return null
    }

    private fun releaseRecorder(rec: AudioRecord?) {
        if (rec == null) return
        runCatching { rec.stop() }
        runCatching { rec.release() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        val activeRec = record
        val worker = thread
        // Only stop() here so a blocked AudioRecord.read() returns cleanly;
        // runCaptureLoop()'s finally owns release() so native memory isn't freed mid-read.
        runCatching { activeRec?.stop() }
        worker?.interrupt()
        if (worker == null) {
            releaseRecorder(activeRec)
            record = null
            CarAudioRouter.resetAfterMicCapture(appContext)
        }
        AaMicStatusStore.update { it.copy(active = false) }
    }
}
