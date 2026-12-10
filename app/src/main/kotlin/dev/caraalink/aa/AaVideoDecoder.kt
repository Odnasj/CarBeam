package dev.caraalink.aa

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Surface
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * H.264 Annex-B decoder for the AA video channel's raw NAL bytes, rendering straight
 * to a [Surface]. Enforces clean keyframe (IDR) synchronization so missed buffers or
 * mid-stream reattaches never feed orphaned P-frames into an uninitialized reference state.
 */
class AaVideoDecoder(private val width: Int, private val height: Int) {

    data class NalSummary(
        val hasSpsOrPps: Boolean,
        val hasIdr: Boolean,
        val hasNonIdrSlice: Boolean,
    ) {
        val isConfigOnly: Boolean get() = hasSpsOrPps && !hasIdr && !hasNonIdrSlice
    }

    private val codecLock = Any()
    private var codec: MediaCodec? = null
    private var thread: HandlerThread? = null
    private var freeInputs = LinkedBlockingQueue<Int>()
    private var boundSurface: Surface? = null

    @Volatile private var waitingForKey = true
    @Volatile private var codecConfigSent = false
    @Volatile private var needsRestart = false
    @Volatile private var lastCodecConfig: ByteArray? = null

    fun start(surface: Surface) {
        synchronized(codecLock) {
            boundSurface = surface
            startLocked(surface)
        }
    }

    private fun startLocked(surface: Surface) {
        stopCodecLocked()
        waitingForKey = true
        codecConfigSent = false
        needsRestart = false

        val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val t = HandlerThread("AaVideoDecoder", Process.THREAD_PRIORITY_URGENT_DISPLAY).also { it.start() }
        val inputs = LinkedBlockingQueue<Int>()
        val callback = object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
                inputs.offer(index)
            }

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                runCatching { codec.releaseOutputBuffer(index, true) }
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                Log.w(TAG, "decoder error recoverable=${e.isRecoverable} transient=${e.isTransient}", e)
                waitingForKey = true
                if (!e.isTransient) {
                    needsRestart = true
                }
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {}
        }
        val handler = Handler(t.looper)

        try {
            val format = buildVideoFormat(c, allowLowLatency = true)
            c.setCallback(callback, handler)
            try {
                c.configure(format, surface, null, 0)
            } catch (e: Exception) {
                Log.w(TAG, "decoder configure with low-latency failed, retrying plain", e)
                val plainFormat = buildVideoFormat(c, allowLowLatency = false)
                c.reset()
                c.setCallback(callback, handler)
                c.configure(plainFormat, surface, null, 0)
            }
            c.start()
            codec = c
            thread = t
            freeInputs = inputs
        } catch (e: Exception) {
            runCatching { c.stop() }
            runCatching { c.release() }
            t.quitSafely()
            throw e
        }
    }

    private fun buildVideoFormat(codec: MediaCodec, allowLowLatency: Boolean): MediaFormat {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        if (allowLowLatency && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val lowLatency = runCatching {
                codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
            }.getOrDefault(false)
            if (lowLatency) {
                format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
        }
        return format
    }

    fun feed(timestampUs: Long, nal: ByteArray) {
        if (nal.isEmpty()) return
        if (needsRestart) {
            synchronized(codecLock) {
                if (needsRestart) {
                    val s = boundSurface ?: return
                    if (s.isValid) {
                        runCatching { startLocked(s) }
                            .onFailure { Log.w(TAG, "decoder restart failed", it) }
                    } else {
                        return
                    }
                }
            }
        }

        val info = inspectAnnexBNal(nal)
        if (info.isConfigOnly) {
            lastCodecConfig = nal.copyOf()
            waitingForKey = true
            if (queueNal(timestampUs, nal, MediaCodec.BUFFER_FLAG_CODEC_CONFIG, KEY_INPUT_WAIT_MS)) {
                codecConfigSent = true
            }
            return
        }

        if (waitingForKey && !info.hasIdr) {
            // Never feed orphaned P-frames before an IDR or after a dropped reference frame;
            // doing so smears corrupted macroblocks until the next keyframe.
            return
        }

        if (info.hasIdr && !info.hasSpsOrPps && !codecConfigSent) {
            lastCodecConfig?.let { cfg ->
                if (queueNal(0L, cfg, MediaCodec.BUFFER_FLAG_CODEC_CONFIG, KEY_INPUT_WAIT_MS)) {
                    codecConfigSent = true
                }
            }
        }

        val waitMs = if (info.hasIdr) KEY_INPUT_WAIT_MS else FRAME_INPUT_WAIT_MS
        val flags = if (info.hasIdr) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
        if (queueNal(timestampUs, nal, flags, waitMs)) {
            if (info.hasIdr) {
                waitingForKey = false
                if (info.hasSpsOrPps) codecConfigSent = true
            }
        } else {
            dev.caraalink.diagnostics.PerfStats.aaDecoderMisses++
            // Any dropped frame breaks the H.264 reference chain: resync cleanly on the next IDR.
            waitingForKey = true
        }
    }

    private fun queueNal(timestampUs: Long, nal: ByteArray, flags: Int, waitMs: Long): Boolean {
        val c: MediaCodec
        val inputs: LinkedBlockingQueue<Int>
        synchronized(codecLock) {
            c = codec ?: return false
            inputs = freeInputs
        }
        if (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
            dev.caraalink.diagnostics.PerfStats.recordAaFrame(nal.size)
        }
        var queued = false
        var index = -1
        try {
            index = inputs.poll(waitMs, TimeUnit.MILLISECONDS) ?: return false
            synchronized(codecLock) {
                if (codec !== c) return false
                val buffer = c.getInputBuffer(index)
                if (buffer == null) {
                    runCatching { c.queueInputBuffer(index, 0, 0, timestampUs, 0) }
                    queued = true
                    return false
                }
                buffer.clear()
                if (nal.size > buffer.remaining()) {
                    Log.w(TAG, "dropping oversized NAL (${nal.size} > ${buffer.remaining()})")
                    c.queueInputBuffer(index, 0, 0, timestampUs, 0)
                    queued = true
                    return false
                }
                buffer.put(nal)
                c.queueInputBuffer(index, 0, nal.size, timestampUs, flags)
                queued = true
                return true
            }
        } catch (e: Exception) {
            if (!queued && index >= 0) {
                synchronized(codecLock) {
                    if (codec === c) {
                        runCatching { c.queueInputBuffer(index, 0, 0, timestampUs, 0) }
                    }
                }
            }
            if (e is MediaCodec.CodecException && !e.isTransient) {
                needsRestart = true
            }
            Log.w(TAG, "feed failed", e)
            return false
        }
    }

    fun stop() {
        synchronized(codecLock) {
            boundSurface = null
            lastCodecConfig = null
            stopCodecLocked()
        }
    }

    private fun stopCodecLocked() {
        codec?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        codec = null
        freeInputs.clear()
        thread?.quitSafely()
        thread = null
        waitingForKey = true
        codecConfigSent = false
        needsRestart = false
    }

    companion object {
        private const val TAG = "AaVideoDecoder"
        private const val FRAME_INPUT_WAIT_MS = 40L
        private const val KEY_INPUT_WAIT_MS = 120L

        /** Parses Annex-B NAL unit headers inside [nal] to identify SPS/PPS, IDR keyframes, and slice frames. */
        internal fun inspectAnnexBNal(nal: ByteArray): NalSummary {
            var hasSpsOrPps = false
            var hasIdr = false
            var hasNonIdrSlice = false
            var i = 0
            while (i < nal.size - 3) {
                val startLen = when {
                    nal[i] == 0.toByte() && nal[i + 1] == 0.toByte() && nal[i + 2] == 1.toByte() -> 3
                    i + 3 < nal.size && nal[i] == 0.toByte() && nal[i + 1] == 0.toByte() &&
                        nal[i + 2] == 0.toByte() && nal[i + 3] == 1.toByte() -> 4
                    else -> 0
                }
                if (startLen > 0) {
                    val headerAt = i + startLen
                    if (headerAt < nal.size) {
                        when (nal[headerAt].toInt() and 0x1F) {
                            1 -> hasNonIdrSlice = true
                            5 -> hasIdr = true
                            7, 8 -> hasSpsOrPps = true
                        }
                    }
                    i = headerAt + 1
                } else {
                    i++
                }
            }
            return NalSummary(hasSpsOrPps = hasSpsOrPps, hasIdr = hasIdr, hasNonIdrSlice = hasNonIdrSlice)
        }
    }
}

