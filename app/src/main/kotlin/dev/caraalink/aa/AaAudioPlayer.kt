package dev.caraalink.aa

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import dev.caraalink.audio.CarAudioRouter
import java.nio.ByteBuffer

/**
 * Plays the AA media-sink audio channel's AAC-LC stream via [CarAudioRouter]
 * (preferring connected car Bluetooth A2DP / BLE Audio automatically, falling
 * back to the phone speaker instead of letting an active USB accessory sink audio).
 */
class AaAudioPlayer(
    private val context: Context,
    private val sampleRate: Int,
    private val channelCount: Int,
    /** True only for the on-phone Car Preview session -- see AaServiceDiscovery.configFromSettings(). */
    private val preview: Boolean = false,
) {

    companion object {
        private const val TAG = "AaAudioPlayer"
    }

    private var codec: MediaCodec? = null
    private var track: AudioTrack? = null
    private var trackStarted = false
    private val bufferInfo = MediaCodec.BufferInfo()
    private var lastCsd0: ByteArray? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val logger = dev.caraalink.diagnostics.DiagnosticLogger(context, "aa-audio")
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val t = track ?: return@OnAudioFocusChangeListener
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> runCatching { t.setVolume(0.25f) }
            AudioManager.AUDIOFOCUS_GAIN -> runCatching { t.setVolume(1.0f) }
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> Unit
        }
    }
    private val routeListener: () -> Unit = {
        applyPreferredRoute()
    }

    @Synchronized
    private fun applyPreferredRoute() {
        val t = track ?: return
        if (preview) {
            val am = context.getSystemService(AudioManager::class.java)
            val speaker = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            if (speaker != null) {
                runCatching { t.preferredDevice = speaker }
            }
            return
        }
        CarAudioRouter.ensureMediaRoutingReady(context)
        val preferred = CarAudioRouter.preferredMediaOutputDevice(context)
        if (preferred != null) {
            runCatching { t.preferredDevice = preferred }
            logger.log("AA audio route -> ${preferred.productName} (type=${preferred.type})")
        } else {
            logger.log("AA audio route -> system default (no output device matched)")
        }
    }

    /**
     * No-ops if [csd0] matches what's already configured and a decoder is
     * already running. AA can resend codec config defensively (e.g. a short
     * voice-prompt stream starting while music is already playing) even
     * when nothing actually changed; tearing down and recreating the
     * decoder/track every time that happens was killing whatever was
     * already mid-playback and never resuming it.
     */
    @Synchronized
    fun setCodecConfig(csd0: ByteArray) {
        if (codec != null && track != null && csd0.contentEquals(lastCsd0)) return
        lastCsd0 = csd0
        stop()
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(csd0))
        }
        val c = runCatching {
            MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, 0)
                start()
            }
        }.onFailure {
            Log.w(TAG, "decoder init failed", it)
            logger.log("AAC decoder init failed: $it")
        }.getOrNull() ?: return

        val channelMask = if (channelCount >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        val lowLatency = dev.caraalink.settings.AppSettings.btAudioLowLatency(context)
        val bufSize = if (lowLatency) minBuf.coerceAtLeast(2048) else minBuf.coerceAtLeast(4096) * 2
        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build(),
            )
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (lowLatency && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        val t = builder.build()

        codec = c
        track = t
        trackStarted = false

        CarAudioRouter.startMonitoring(context)
        CarAudioRouter.registerRouteListener(routeListener)
        applyPreferredRoute()

        runCatching {
            val am = context.getSystemService(AudioManager::class.java)
            val vol = am?.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            logger.log("AA audio: STREAM_MUSIC volume = $vol/$max")
        }
    }

    @Synchronized
    fun feed(aacFrame: ByteArray) {
        val c = codec ?: return
        val t = track ?: return
        try {
            val inIndex = c.dequeueInputBuffer(10_000)
            if (inIndex >= 0) {
                val buffer = c.getInputBuffer(inIndex) ?: return
                buffer.clear()
                buffer.put(aacFrame)
                c.queueInputBuffer(inIndex, 0, aacFrame.size, 0, 0)
            }
            var outIndex = c.dequeueOutputBuffer(bufferInfo, 0)
            while (outIndex >= 0) {
                val out = c.getOutputBuffer(outIndex)
                if (out != null && bufferInfo.size > 0) {
                    val pcm = ByteArray(bufferInfo.size)
                    out.get(pcm)
                    if (!trackStarted) {
                        if (!preview) {
                            audioFocusRequest = CarAudioRouter.requestMediaAudioFocus(context, focusListener)
                        }
                        t.play()
                        trackStarted = true
                    }
                    t.write(pcm, 0, pcm.size)
                }
                c.releaseOutputBuffer(outIndex, false)
                outIndex = c.dequeueOutputBuffer(bufferInfo, 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "feed failed", e)
        }
    }

    @Synchronized
    fun stop() {
        CarAudioRouter.unregisterRouteListener(routeListener)
        CarAudioRouter.abandonMediaAudioFocus(context, audioFocusRequest)
        audioFocusRequest = null
        codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
        codec = null
        track?.let { runCatching { it.stop() }; runCatching { it.release() } }
        track = null
        trackStarted = false
    }
}
