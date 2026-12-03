package dev.caraalink.video

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CarMediaState(
    val hasCarDisplay: Boolean = false,
    val mode: CarDisplay.Mode = CarDisplay.Mode.STATUS,
    val activeWebUrl: String? = null,
)

/**
 * Process-wide bridge between an active [dev.caraalink.link.CarSession] and the phone UI
 * so the user can project HTTPS web media onto the car's virtual display or switch back
 * to Android Auto at any time.
 */
object CarMediaBridge {
    private val _state = MutableStateFlow(CarMediaState())
    val state: StateFlow<CarMediaState> = _state.asStateFlow()

    @Volatile
    private var openWebHandler: ((String) -> Unit)? = null

    @Volatile
    private var returnAaHandler: (() -> Unit)? = null

    fun bind(
        onOpenWeb: (String) -> Unit,
        onReturnAa: () -> Unit,
        mode: CarDisplay.Mode,
        webUrl: String?,
    ) {
        openWebHandler = onOpenWeb
        returnAaHandler = onReturnAa
        _state.value = CarMediaState(
            hasCarDisplay = true,
            mode = mode,
            activeWebUrl = if (mode == CarDisplay.Mode.MEDIA_WEB) webUrl else null,
        )
    }

    fun updateMode(mode: CarDisplay.Mode, webUrl: String? = null) {
        _state.value = _state.value.copy(
            mode = mode,
            activeWebUrl = if (mode == CarDisplay.Mode.MEDIA_WEB) webUrl else null,
        )
    }

    fun unbind() {
        openWebHandler = null
        returnAaHandler = null
        _state.value = CarMediaState()
    }

    fun hasActiveCarDisplay(): Boolean = openWebHandler != null && _state.value.hasCarDisplay

    fun openWebMedia(url: String): Boolean {
        val clean = normalizeHttpsUrl(url) ?: return false
        val handler = openWebHandler ?: return false
        handler(clean)
        return true
    }

    fun returnToAndroidAuto(): Boolean {
        val handler = returnAaHandler ?: return false
        handler()
        return true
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
