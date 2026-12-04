package dev.caraalink.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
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
 * Optional notification listener that exposes active MediaSession metadata (title, artist,
 * playback state, live duration/position progress, and downscaled album art) to both Phone and Car Cockpits.
 */
class CarMediaListenerService : NotificationListenerService() {

    private var sessionManager: MediaSessionManager? = null
    private val activeCallbacks = mutableMapOf<MediaController, MediaController.Callback>()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        rebindControllers(controllers.orEmpty())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val mgr = getSystemService(MediaSessionManager::class.java) ?: return
        sessionManager = mgr
        val cn = ComponentName(this, CarMediaListenerService::class.java)
        runCatching {
            mgr.addOnActiveSessionsChangedListener(sessionsListener, cn)
            rebindControllers(mgr.getActiveSessions(cn))
        }
    }

    override fun onListenerDisconnected() {
        clearControllers()
        runCatching { sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        sessionManager = null
        CarMediaSessionStore.update(NowPlayingMetadata(hasPermission = hasNotificationAccess(this)))
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = Unit
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit

    private fun rebindControllers(controllers: List<MediaController>) {
        clearControllers()
        for (controller in controllers) {
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = publishBest(controllers)
                override fun onMetadataChanged(metadata: MediaMetadata?) = publishBest(controllers)
            }
            activeCallbacks[controller] = cb
            runCatching { controller.registerCallback(cb) }
        }
        publishBest(controllers)
    }

    private fun clearControllers() {
        for ((controller, cb) in activeCallbacks) {
            runCatching { controller.unregisterCallback(cb) }
        }
        activeCallbacks.clear()
    }

    private fun publishBest(controllers: List<MediaController>) {
        val chosen = controllers.firstOrNull {
            val s = it.playbackState?.state
            s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
        } ?: controllers.firstOrNull()

        if (chosen == null) {
            CarMediaSessionStore.update(NowPlayingMetadata(hasPermission = true))
            return
        }

        val meta = chosen.metadata
        val pb = chosen.playbackState
        val title = meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.takeIf { it.isNotBlank() }
        val rawArt = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val scaledArt = rawArt?.let { downscaleArt(it, 256) }
        val pkg = chosen.packageName
        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrNull()
        val playing = pb?.state == PlaybackState.STATE_PLAYING || pb?.state == PlaybackState.STATE_BUFFERING
        val durationMs = (meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L)
        val positionMs = (pb?.position ?: 0L).coerceAtLeast(0L)
        val speed = pb?.playbackSpeed ?: 1f
        val timestampMs = (pb?.lastPositionUpdateTime ?: 0L).coerceAtLeast(0L)

        CarMediaSessionStore.update(
            NowPlayingMetadata(
                title = title,
                artist = artist,
                appName = appLabel,
                packageName = pkg,
                isPlaying = playing,
                albumArt = scaledArt,
                hasPermission = true,
                durationMs = durationMs,
                positionMs = positionMs,
                playbackSpeed = speed,
                positionTimestampMs = timestampMs,
            ),
        )
    }

    companion object {
        fun hasNotificationAccess(context: Context): Boolean {
            val cn = ComponentName(context, CarMediaListenerService::class.java)
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            return flat.split(':').any { ComponentName.unflattenFromString(it) == cn }
        }

        fun openNotificationAccessSettings(context: Context) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }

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
}

object CarMediaSessionStore {
    private val _state = MutableStateFlow(NowPlayingMetadata())
    val state: StateFlow<NowPlayingMetadata> = _state.asStateFlow()

    fun refreshPermission(context: Context) {
        val granted = CarMediaListenerService.hasNotificationAccess(context)
        if (_state.value.hasPermission != granted) {
            _state.value = _state.value.copy(hasPermission = granted)
        }
        if (granted && _state.value.title == null) {
            val mgr = context.getSystemService(MediaSessionManager::class.java) ?: return
            val cn = ComponentName(context, CarMediaListenerService::class.java)
            runCatching {
                val active = mgr.getActiveSessions(cn).firstOrNull() ?: return
                val meta = active.metadata
                val pb = active.playbackState
                val title = meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                val playing = pb?.state == PlaybackState.STATE_PLAYING || pb?.state == PlaybackState.STATE_BUFFERING
                val art = (meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART))
                    ?.let { CarMediaListenerService.downscaleArt(it, 256) }
                val durationMs = (meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L)
                val positionMs = (pb?.position ?: 0L).coerceAtLeast(0L)
                val speed = pb?.playbackSpeed ?: 1f
                val timestampMs = (pb?.lastPositionUpdateTime ?: 0L).coerceAtLeast(0L)
                _state.value = _state.value.copy(
                    title = title,
                    artist = artist,
                    isPlaying = playing,
                    albumArt = art,
                    packageName = active.packageName,
                    hasPermission = true,
                    durationMs = durationMs,
                    positionMs = positionMs,
                    playbackSpeed = speed,
                    positionTimestampMs = timestampMs,
                )
            }
        }
    }

    internal fun update(meta: NowPlayingMetadata) {
        _state.value = meta
    }
}
