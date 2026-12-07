package dev.caraalink.media

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.min

data class NowPlayingMetadata(
    val title: String? = null,
    val artist: String? = null,
    val appName: String? = null,
    val packageName: String? = null,
    val isPlaying: Boolean = false,
    val albumArt: Bitmap? = null,
    val hasPermission: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val positionTimestampMs: Long = 0L,
) {
    fun interpolatedPositionMs(nowElapsedRealtimeMs: Long): Long {
        if (durationMs <= 0L) return positionMs.coerceAtLeast(0L)
        if (!isPlaying || positionTimestampMs <= 0L) {
            return positionMs.coerceIn(0L, durationMs)
        }
        val deltaMs = (nowElapsedRealtimeMs - positionTimestampMs).coerceAtLeast(0L)
        val effectiveSpeed = if (playbackSpeed > 0f) playbackSpeed else 1f
        return (positionMs + (deltaMs * effectiveSpeed).toLong()).coerceIn(0L, durationMs)
    }

    fun currentPositionMs(): Long = interpolatedPositionMs(SystemClock.elapsedRealtime())

    fun progressFraction(nowElapsedRealtimeMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (interpolatedPositionMs(nowElapsedRealtimeMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun currentProgressFraction(): Float = progressFraction(SystemClock.elapsedRealtime())

    companion object {
        fun formatDurationMs(ms: Long): String {
            val totalSec = (ms.coerceAtLeast(0L) / 1000L)
            val hours = totalSec / 3600L
            val mins = (totalSec % 3600L) / 60L
            val secs = totalSec % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
        }
    }
}

/**
 * Media playback metadata helper without NotificationListenerService so sideloaded
 * APKs do not trigger Google Play Protect's restricted notification-listener block.
 */
object CarMediaListenerService {

    fun hasNotificationAccess(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = false

    internal fun downscaleArt(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val scale = min(maxDim.toFloat() / w.coerceAtLeast(1), maxDim.toFloat() / h.coerceAtLeast(1))
        return Bitmap.createScaledBitmap(
            src,
            (w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1),
            true,
        )
    }
}

object CarMediaSessionStore {
    private val _state = MutableStateFlow(NowPlayingMetadata())
    val state: StateFlow<NowPlayingMetadata> = _state.asStateFlow()

    fun refreshPermission(@Suppress("UNUSED_PARAMETER") context: Context) = Unit

    internal fun update(meta: NowPlayingMetadata) {
        _state.value = meta
    }
}
