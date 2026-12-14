package dev.caraalink.video

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class WebMediaCommand {
    PLAY_PAUSE,
    TOGGLE_MUTE,
    RELOAD,
    BACK,
}

sealed interface WebRemoteCommand {
    data class Tap(val xNorm: Float, val yNorm: Float) : WebRemoteCommand
    data class Scroll(val dxNorm: Float, val dyNorm: Float) : WebRemoteCommand
    data class TypeText(val text: String, val submit: Boolean = true) : WebRemoteCommand
    data class SeekSeconds(val deltaSeconds: Int) : WebRemoteCommand
    data object ToggleFullscreen : WebRemoteCommand
}

data class CarMediaState(
    val hasCarDisplay: Boolean = false,
    val mode: CarDisplay.Mode = CarDisplay.Mode.STATUS,
    val pureAaMode: Boolean = false,
    val activeWebUrl: String? = null,
    val activeWebTitle: String? = null,
    val webPlaying: Boolean = false,
    val webMuted: Boolean = false,
    val displayPrefsVersion: Int = 0,
)

/**
 * Process-wide bridge between an active [dev.caraalink.link.CarSession], the phone Cockpit UI,
 * and the projected car virtual display ([CarCockpitPresentation] / [CarWebPresentation]).
 */
object CarMediaBridge {
    private val _state = MutableStateFlow(CarMediaState())
    val state: StateFlow<CarMediaState> = _state.asStateFlow()

    @Volatile
    private var openWebHandler: ((String) -> Unit)? = null

    @Volatile
    private var returnAaHandler: (() -> Unit)? = null

    @Volatile
    private var openCockpitHandler: (() -> Unit)? = null

    @Volatile
    private var webCommandHandler: ((WebMediaCommand) -> Unit)? = null

    @Volatile
    private var webRemoteHandler: ((WebRemoteCommand) -> Unit)? = null

    @Volatile
    private var displayPrefsHandler: (() -> Unit)? = null

    fun bind(
        onOpenWeb: (String) -> Unit,
        onReturnAa: () -> Unit,
        onOpenCockpit: () -> Unit,
        onDisplayPrefsChanged: (() -> Unit)? = null,
        mode: CarDisplay.Mode,
        webUrl: String?,
        pureAaMode: Boolean = false,
    ) {
        openWebHandler = onOpenWeb
        returnAaHandler = onReturnAa
        openCockpitHandler = onOpenCockpit
        displayPrefsHandler = onDisplayPrefsChanged
        _state.value = CarMediaState(
            hasCarDisplay = true,
            mode = mode,
            pureAaMode = pureAaMode,
            activeWebUrl = if (mode == CarDisplay.Mode.MEDIA_WEB) webUrl else null,
        )
    }

    fun setPureAaMode(enabled: Boolean) {
        _state.value = _state.value.copy(pureAaMode = enabled)
    }

    fun updateMode(mode: CarDisplay.Mode, webUrl: String? = null) {
        _state.value = _state.value.copy(
            mode = mode,
            activeWebUrl = if (mode == CarDisplay.Mode.MEDIA_WEB) webUrl else null,
            activeWebTitle = if (mode == CarDisplay.Mode.MEDIA_WEB) _state.value.activeWebTitle else null,
            webPlaying = if (mode == CarDisplay.Mode.MEDIA_WEB) _state.value.webPlaying else false,
        )
    }

    fun updateWebStatus(title: String?, playing: Boolean, muted: Boolean) {
        if (_state.value.mode != CarDisplay.Mode.MEDIA_WEB) return
        _state.value = _state.value.copy(
            activeWebTitle = title?.trim()?.takeIf { it.isNotEmpty() },
            webPlaying = playing,
            webMuted = muted,
        )
    }

    fun bindWebController(handler: (WebMediaCommand) -> Unit) {
        webCommandHandler = handler
    }

    fun bindWebRemoteController(handler: (WebRemoteCommand) -> Unit) {
        webRemoteHandler = handler
    }

    fun unbindWebController() {
        webCommandHandler = null
        webRemoteHandler = null
    }

    fun unbind() {
        openWebHandler = null
        returnAaHandler = null
        openCockpitHandler = null
        webCommandHandler = null
        webRemoteHandler = null
        displayPrefsHandler = null
        _state.value = CarMediaState()
    }

    fun hasActiveCarDisplay(): Boolean = openWebHandler != null && _state.value.hasCarDisplay

    fun openWebMedia(url: String): Boolean {
        val clean = normalizeHttpsUrl(url) ?: return false
        val handler = openWebHandler ?: return false
        handler(clean)
        return true
    }

    fun openCockpit(): Boolean {
        val handler = openCockpitHandler ?: return false
        handler()
        return true
    }

    fun returnToAndroidAuto(): Boolean {
        val handler = returnAaHandler ?: return false
        handler()
        return true
    }

    fun sendWebCommand(command: WebMediaCommand): Boolean {
        val handler = webCommandHandler ?: return false
        handler(command)
        return true
    }

    fun sendWebRemote(command: WebRemoteCommand): Boolean {
        val handler = webRemoteHandler ?: return false
        handler(command)
        return true
    }

    fun notifyDisplayPrefsChanged() {
        _state.value = _state.value.copy(displayPrefsVersion = _state.value.displayPrefsVersion + 1)
        displayPrefsHandler?.invoke()
    }

    fun normalizeHttpsUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val uri = runCatching { android.net.Uri.parse(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        val host = uri.host
        return if (scheme == "https" && !host.isNullOrBlank()) uri.toString() else null
    }
}
