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

    private val codecLock = Any()
    private var codec: MediaCodec? = null
    private var track: AudioTrack? = null
    @Volatile
    private var trackRef: AudioTrack? = null
    private var trackStarted = false
    private val bufferInfo = MediaCodec.BufferInfo()
    private var lastCsd0: ByteArray? = null
    @Volatile
    private var audioFocusRequest: AudioFocusRequest? = null
    private val logger = dev.caraalink.diagnostics.DiagnosticLogger(context, "aa-audio")
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val t = trackRef ?: return@OnAudioFocusChangeListener
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> runCatching { t.setVolume(0.25f) }
            AudioManager.AUDIOFOCUS_GAIN -> runCatching { t.setVolume(1.0f) }
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> Unit
        }
    }
    private val routeListener: () -> Unit = {
        applyPreferredRoute()
    }

    private fun applyPreferredRoute() {
        val t = trackRef ?: return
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
    fun setCodecConfig(csd0: ByteArray) {
        synchronized(codecLock) {
            if (codec != null && track != null && csd0.contentEquals(lastCsd0)) return
        }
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
            .coerceAtLeast(1024)
        val lowLatency = dev.caraalink.settings.AppSettings.btAudioLowLatency(context)
        val bufSize = if (lowLatency) minBuf.coerceAtLeast(2048) else minBuf.coerceAtLeast(4096) * 2
        val t = buildAudioTrack(channelMask, bufSize, tryLowLatency = lowLatency)
            ?: if (lowLatency) buildAudioTrack(channelMask, bufSize, tryLowLatency = false) else null

        if (t == null) {
            runCatching { c.stop() }
            runCatching { c.release() }
            logger.log("AudioTrack init failed -- released AAC decoder")
            return
        }

        synchronized(codecLock) {
            codec = c
            track = t
            trackRef = t
            trackStarted = false
            lastCsd0 = csd0.copyOf()
        }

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

    private fun buildAudioTrack(
        channelMask: Int,
        bufSize: Int,
        tryLowLatency: Boolean,
    ): AudioTrack? = runCatching {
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
        if (tryLowLatency && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        builder.build()
    }.onFailure {
        Log.w(TAG, "AudioTrack build failed (lowLatency=$tryLowLatency)", it)
    }.getOrNull()

    fun feed(aacFrame: ByteArray) {
        val pcmChunks = mutableListOf<ByteArray>()
        val t: AudioTrack
        var needsPlay = false
        synchronized(codecLock) {
            val c = codec ?: return
            t = track ?: return
            try {
                val inIndex = c.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val buffer = c.getInputBuffer(inIndex)
                    if (buffer != null) {
                        buffer.clear()
                        if (aacFrame.size <= buffer.remaining()) {
                            buffer.put(aacFrame)
                            c.queueInputBuffer(inIndex, 0, aacFrame.size, 0, 0)
                        } else {
                            c.queueInputBuffer(inIndex, 0, 0, 0, 0)
                        }
                    }
                }
                var outIndex = c.dequeueOutputBuffer(bufferInfo, 0)
                while (outIndex >= 0) {
                    val out = c.getOutputBuffer(outIndex)
                    if (out != null && bufferInfo.size > 0) {
                        val pcm = ByteArray(bufferInfo.size)
                        out.get(pcm)
                        pcmChunks.add(pcm)
                        if (!trackStarted) {
                            trackStarted = true
                            needsPlay = true
                        }
                    }
                    c.releaseOutputBuffer(outIndex, false)
                    outIndex = c.dequeueOutputBuffer(bufferInfo, 0)
                }
            } catch (e: Exception) {
                Log.w(TAG, "feed failed", e)
            }
        }
        if (pcmChunks.isEmpty()) return
        try {
            if (needsPlay) {
                if (!preview) {
                    audioFocusRequest = CarAudioRouter.requestMediaAudioFocus(context, focusListener)
                }
                t.play()
            }
            for (pcm in pcmChunks) {
                if (trackRef !== t) break
                t.write(pcm, 0, pcm.size)
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack write failed", e)
        }
    }

    fun stop() {
        CarAudioRouter.unregisterRouteListener(routeListener)
        val staleTrack = trackRef
        trackRef = null
        // Pause/flush before acquiring codecLock so any blocking AudioTrack.write() returns promptly.
        staleTrack?.let {
            runCatching { it.pause() }
            runCatching { it.flush() }
            runCatching { it.stop() }
        }
        synchronized(codecLock) {
            CarAudioRouter.abandonMediaAudioFocus(context, audioFocusRequest)
            audioFocusRequest = null
            codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
            codec = null
            track?.let { runCatching { it.release() } }
            track = null
            trackStarted = false
            lastCsd0 = null
        }
    }
}
