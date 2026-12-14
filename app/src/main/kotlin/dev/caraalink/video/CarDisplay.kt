package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import android.view.WindowManager
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings

/**
 * Owns what the car sees. One private virtual display (never seen by DeX)
 * renders into the encoder's surface and shows Android Auto (full-screen or framed
 * inside the Cockpit), the Car Cockpit, Web Streaming, or a status screen.
 */
class CarDisplay(
    private val context: Context,
    private val onOpenAa: () -> Unit,
    private val onOpenCockpit: () -> Unit = {},
    private val onScreenTransition: () -> Unit = {},
) {
    enum class Mode { STATUS, AA, COCKPIT, MEDIA_WEB }

    data class AaVideoBinding(
        val videoWidth: Int,
        val videoHeight: Int,
        val widthMargin: Int,
        val heightMargin: Int,
        val hasReceivedFrames: Boolean,
        val onSurface: (Surface?) -> Unit,
        val onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    )

    private val main = Handler(Looper.getMainLooper())
    private val logger = DiagnosticLogger(context, "car-display")
    private var carDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null

    @Volatile var mode = Mode.STATUS
        private set

    /** Last status screen shown; stays put while Android Auto is on screen. */
    @Volatile var screen = CarScreen.STARTING
        private set

    private var touchDownAt = 0L

    val isCockpitAaBound: Boolean
        get() = mode == Mode.COCKPIT && aaBinding != null

    val isCockpitAaVisible: Boolean
        get() = mode == Mode.COCKPIT && (presentation as? CarCockpitPresentation)?.isAaVisible() == true

    /** Point the car display at a (new) encoder surface of [w]x[h]. */
    fun attach(surface: Surface, w: Int, h: Int) = main.post {
        val dpi = (minOf(w, h) / 720f * 213).toInt().coerceIn(120, 320)
        val existing = carDisplay
        if (existing == null) {
            val dm = context.getSystemService(DisplayManager::class.java)
            carDisplay = dm.createVirtualDisplay("CarBeam", w, h, dpi, surface, 0)
            if (carDisplay == null) logger.log("createVirtualDisplay returned null -- the car gets no picture")
        } else {
            existing.resize(w, h, dpi)
            existing.surface = surface
        }
        showCurrent()
    }

    fun showStatus(screen: CarScreen) = main.post {
        aaBinding = null
        this.screen = screen
        mode = Mode.STATUS
        CarMediaBridge.updateMode(Mode.STATUS)
        showCurrent()
    }

    private val allowCockpit: Boolean
        get() = AppSettings.isCockpitLauncherAllowed(AppSettings.pureAndroidAutoMode(context))

    fun showCockpit(
        onOpenAa: () -> Unit,
        onOpenWeb: (String) -> Unit,
        onExpandAaFullscreen: () -> Unit = {},
        selectAaTab: Boolean = false,
        embeddedAa: AaVideoBinding? = null,
    ) = main.post {
        if (!allowCockpit) {
            logger.log("showCockpit blocked: 100% Android Auto mode active")
            onOpenAa()
            return@post
        }
        cockpitOnOpenAa = onOpenAa
        cockpitOnOpenWeb = onOpenWeb
        cockpitOnExpandAa = onExpandAaFullscreen
        cockpitSelectAaOnOpen = selectAaTab
        if (embeddedAa != null) {
            aaBinding = embeddedAa
        }
        val cur = presentation
        if (mode == Mode.COCKPIT && cur is CarCockpitPresentation) {
            if (embeddedAa != null) {
                cur.bindAaStream(embeddedAa, selectTab = selectAaTab)
            } else if (selectAaTab) {
                cur.selectAaTab()
            }
            CarMediaBridge.updateMode(Mode.COCKPIT)
            return@post
        }
        mode = Mode.COCKPIT
        CarMediaBridge.updateMode(Mode.COCKPIT)
        showCurrent()
    }

    fun bindCockpitAaStream(binding: AaVideoBinding, selectTab: Boolean = true) = main.post {
        aaBinding = binding
        val cur = presentation
        if (mode == Mode.COCKPIT && cur is CarCockpitPresentation) {
            cur.bindAaStream(binding, selectTab = selectTab)
            onScreenTransition()
        }
    }

    fun showCockpitAaStatus(title: String, body: String, buttonLabel: String, selectTab: Boolean = true) = main.post {
        val cur = presentation
        if (mode == Mode.COCKPIT && cur is CarCockpitPresentation) {
            cur.showAaStatus(title, body, buttonLabel, selectTab = selectTab)
            onScreenTransition()
        }
    }

    fun clearCockpitAaStream() = main.post {
        aaBinding = null
        val cur = presentation
        if (mode == Mode.COCKPIT && cur is CarCockpitPresentation) {
            cur.clearAaStream()
            onScreenTransition()
        }
    }

    fun showAa(
        videoWidth: Int,
        videoHeight: Int,
        widthMargin: Int = 0,
        heightMargin: Int = 0,
        hasReceivedFrames: Boolean = false,
        onSurface: (Surface?) -> Unit,
        onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
        onReturnCockpit: (() -> Unit)? = null,
    ) = main.post {
        aaBinding = AaVideoBinding(
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            widthMargin = widthMargin,
            heightMargin = heightMargin,
            hasReceivedFrames = hasReceivedFrames,
            onSurface = onSurface,
            onTouch = onTouch,
        )
        aaReturnCockpit = onReturnCockpit
        mode = Mode.AA
        CarMediaBridge.updateMode(Mode.AA)
        showCurrent()
    }

    fun showWebMedia(
        url: String,
        onReturnAa: () -> Unit,
        onOpenCockpit: () -> Unit = {},
    ) = main.post {
        val safe = CarMediaBridge.normalizeHttpsUrl(url) ?: return@post
        aaBinding = null
        webUrl = safe
        webOnReturnAa = onReturnAa
        webOnOpenCockpit = onOpenCockpit
        mode = Mode.MEDIA_WEB
        CarMediaBridge.updateMode(Mode.MEDIA_WEB, safe)
        showCurrent()
    }

    private var aaBinding: AaVideoBinding? = null
    private var aaReturnCockpit: (() -> Unit)? = null
    private var webUrl: String? = null
    private var webOnReturnAa: (() -> Unit)? = null
    private var webOnOpenCockpit: (() -> Unit)? = null
    private var cockpitOnOpenAa: (() -> Unit)? = null
    private var cockpitOnOpenWeb: ((String) -> Unit)? = null
    private var cockpitOnExpandAa: (() -> Unit)? = null
    private var cockpitSelectAaOnOpen: Boolean = false

    private fun showCurrent() {
        val display = carDisplay?.display ?: return
        val cockpitAllowed = allowCockpit
        appliedOverscan = AppSettings.carOverscan(context)
        appliedPureAaMode = !cockpitAllowed
        runCatching { presentation?.dismiss() }
        val binding = aaBinding
        val url = webUrl
        presentation = try {
            when {
                mode == Mode.AA && binding != null -> aaPresentation(display, binding, cockpitAllowed)
                mode == Mode.COCKPIT && cockpitAllowed -> CarCockpitPresentation(
                    context = context,
                    display = display,
                    onOpenAa = { (cockpitOnOpenAa ?: onOpenAa).invoke() },
                    onOpenWeb = { nextUrl -> cockpitOnOpenWeb?.invoke(nextUrl) },
                    onExpandAaFullscreen = { cockpitOnExpandAa?.invoke() },
                    initialAaBinding = binding,
                    startOnAaTab = cockpitSelectAaOnOpen,
                    onScreenTransition = onScreenTransition,
                ).also {
                    cockpitSelectAaOnOpen = false
                }
                mode == Mode.MEDIA_WEB && url != null -> CarWebPresentation(
                    context = context,
                    display = display,
                    initialUrl = url,
                    onReturnAa = { webOnReturnAa?.invoke() },
                    onOpenCockpit = if (cockpitAllowed) {
                        { (webOnOpenCockpit ?: onOpenCockpit).invoke() }
                    } else {
                        null
                    },
                )
                else -> {
                    mode = Mode.STATUS
                    CarStatusPresentation(
                        context = context,
                        display = display,
                        screen = screen,
                        onOpenAa = onOpenAa,
                        onOpenCockpit = if (cockpitAllowed) onOpenCockpit else null,
                    )
                }
            }.also {
                it.show()
                onScreenTransition()
            }
        } catch (e: Exception) {
            logger.log("presentation failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun aaPresentation(display: Display, b: AaVideoBinding, cockpitAllowed: Boolean): Presentation =
        AaCarPresentation(
            context = context,
            display = display,
            videoWidth = b.videoWidth,
            videoHeight = b.videoHeight,
            widthMargin = b.widthMargin,
            heightMargin = b.heightMargin,
            onSurface = b.onSurface,
            onTouch = b.onTouch,
            onReturnCockpit = if (cockpitAllowed) (aaReturnCockpit ?: onOpenCockpit) else null,
        )

    /** Car touch in car-display pixels, delivered to whatever is on screen. */
    fun touch(action: Int, x: Float, y: Float) = main.post {
        val view = presentation?.window?.decorView ?: return@post
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) touchDownAt = now
        val ev = MotionEvent.obtain(touchDownAt, now, action, x, y, 0)
        view.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private var appliedOverscan: AppSettings.OverscanInsets? = null
    private var appliedPureAaMode: Boolean? = null

    /** Draws the current screen again, so a still picture still gives the encoder a fresh frame. */
    fun redraw() = main.post { presentation?.window?.decorView?.invalidate() }

    /** Refreshes cockpit visual theme, layout sizes, and overscan margins live without tearing down the encoder. */
    fun refreshDisplayPrefs() = main.post {
        val currentOverscan = AppSettings.carOverscan(context)
        val currentPureAa = !allowCockpit
        val cur = presentation
        if (mode == Mode.COCKPIT && currentPureAa) {
            onOpenAa()
        } else if (mode == Mode.COCKPIT && cur is CarCockpitPresentation && appliedOverscan == currentOverscan) {
            cur.applyThemePalette()
            cur.applyLayoutPrefs()
            cur.refreshDynamicValues()
        } else if (appliedOverscan != currentOverscan || appliedPureAaMode != currentPureAa) {
            appliedOverscan = currentOverscan
            appliedPureAaMode = currentPureAa
            showCurrent()
        }
    }

    fun release() = main.post {
        runCatching { presentation?.dismiss() }
        presentation = null
        runCatching { carDisplay?.release() }
        carDisplay = null
    }
}
