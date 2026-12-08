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
 * Minimal H.264 Annex-B decoder for the AA video channel's raw NAL bytes,
 * rendering straight to a [Surface]. Standard [MediaCodec] usage (not part
 * of any reverse-engineered protocol) -- each [feed] call is one AA
 * `MEDIA_MESSAGE_DATA` frame's payload after the 8-byte timestamp is
 * stripped (see [AaSessionProbe.videoSink]). A frame containing inline
 * SPS/PPS + IDR NALs (AA's first frame) initializes the decoder without
 * needing CSD buffers, same as any Annex-B keyframe.
 */
class AaVideoDecoder(private val width: Int, private val height: Int) {

    private val codecLock = Any()
    private var codec: MediaCodec? = null
    private var thread: HandlerThread? = null
    private var freeInputs = LinkedBlockingQueue<Int>()

    fun start(surface: Surface) {
        synchronized(codecLock) {
            stopLocked()
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val t = HandlerThread("AaVideoDecoder", Process.THREAD_PRIORITY_URGENT_DISPLAY).also { it.start() }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    c.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                        .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
                ) {
                    format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
                val inputs = LinkedBlockingQueue<Int>()
                // Async mode shows each frame as soon as it's decoded, instead of when the next frame is fed in.
                c.setCallback(object : MediaCodec.Callback() {
                    override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
                        inputs.offer(index)
                    }

                    override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                        runCatching { codec.releaseOutputBuffer(index, true) }
                    }

                    override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                        Log.w(TAG, "decoder error", e)
                    }

                    override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {}
                }, Handler(t.looper))
                c.configure(format, surface, null, 0)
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
    }

    fun feed(timestampUs: Long, nal: ByteArray) {
        val c: MediaCodec
        val inputs: LinkedBlockingQueue<Int>
        synchronized(codecLock) {
            c = codec ?: return
            inputs = freeInputs
        }
        dev.caraalink.diagnostics.PerfStats.recordAaFrame(nal.size)
        var queued = false
        var index = -1
        try {
            index = inputs.poll(10, TimeUnit.MILLISECONDS) ?: run {
                dev.caraalink.diagnostics.PerfStats.aaDecoderMisses++
                return
            }
            synchronized(codecLock) {
                if (codec !== c) return
                val buffer = c.getInputBuffer(index)
                if (buffer == null) {
                    runCatching { c.queueInputBuffer(index, 0, 0, timestampUs, 0) }
                    queued = true
                    return
                }
                buffer.clear()
                if (nal.size > buffer.remaining()) {
                    Log.w(TAG, "dropping oversized NAL (${nal.size} > ${buffer.remaining()})")
                    c.queueInputBuffer(index, 0, 0, timestampUs, 0)
                    queued = true
                    return
                }
                buffer.put(nal)
                c.queueInputBuffer(index, 0, nal.size, timestampUs, 0)
                queued = true
            }
        } catch (e: Exception) {
            if (!queued && index >= 0) {
                synchronized(codecLock) {
                    if (codec === c) {
                        runCatching { c.queueInputBuffer(index, 0, 0, timestampUs, 0) }
                    }
                }
            }
            Log.w(TAG, "feed failed", e)
        }
    }

    fun stop() {
        synchronized(codecLock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        codec?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        codec = null
        freeInputs.clear()
        thread?.quitSafely()
        thread = null
    }

    private companion object {
        const val TAG = "AaVideoDecoder"
    }
}
