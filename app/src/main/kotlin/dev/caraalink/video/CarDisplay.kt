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

/**
 * Owns what the car sees. One private virtual display (never seen by DeX)
 * renders into the encoder's surface and shows Android Auto, the Car Cockpit,
 * Web Streaming, or a status screen. All work happens on the main thread.
 */
class CarDisplay(
    private val context: Context,
    private val onOpenAa: () -> Unit,
    private val onOpenCockpit: () -> Unit = {},
) {
    enum class Mode { STATUS, AA, COCKPIT, MEDIA_WEB }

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
        this.screen = screen
        mode = Mode.STATUS
        CarMediaBridge.updateMode(Mode.STATUS)
        showCurrent()
    }

    fun showCockpit(
        onOpenAa: () -> Unit,
        onOpenWeb: (String) -> Unit,
    ) = main.post {
        cockpitOnOpenAa = onOpenAa
        cockpitOnOpenWeb = onOpenWeb
        mode = Mode.COCKPIT
        CarMediaBridge.updateMode(Mode.COCKPIT)
        showCurrent()
    }

    fun showAa(
        videoWidth: Int,
        videoHeight: Int,
        widthMargin: Int = 0,
        heightMargin: Int = 0,
        onSurface: (Surface?) -> Unit,
        onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    ) = main.post {
        aaVideoSize = videoWidth to videoHeight
        aaMargin = widthMargin to heightMargin
        aaOnSurface = onSurface
        aaOnTouch = onTouch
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
        webUrl = safe
        webOnReturnAa = onReturnAa
        webOnOpenCockpit = onOpenCockpit
        mode = Mode.MEDIA_WEB
        CarMediaBridge.updateMode(Mode.MEDIA_WEB, safe)
        showCurrent()
    }

    private var aaVideoSize: Pair<Int, Int>? = null
    private var aaMargin: Pair<Int, Int> = 0 to 0
    private var aaOnSurface: ((Surface?) -> Unit)? = null
    private var aaOnTouch: ((pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit)? = null
    private var webUrl: String? = null
    private var webOnReturnAa: (() -> Unit)? = null
    private var webOnOpenCockpit: (() -> Unit)? = null
    private var cockpitOnOpenAa: (() -> Unit)? = null
    private var cockpitOnOpenWeb: ((String) -> Unit)? = null

    private fun showCurrent() {
        val display = carDisplay?.display ?: return
        appliedOverscan = dev.caraalink.settings.AppSettings.carOverscan(context)
        presentation?.dismiss()
        presentation = try {
            when {
                mode == Mode.AA && aaVideoSize != null -> aaPresentation(display)
                mode == Mode.COCKPIT -> CarCockpitPresentation(
                    context = context,
                    display = display,
                    onOpenAa = { (cockpitOnOpenAa ?: onOpenAa).invoke() },
                    onOpenWeb = { url -> cockpitOnOpenWeb?.invoke(url) },
                )
                mode == Mode.MEDIA_WEB && webUrl != null -> CarWebPresentation(
                    context = context,
                    display = display,
                    initialUrl = webUrl!!,
                    onReturnAa = { webOnReturnAa?.invoke() },
                    onOpenCockpit = { (webOnOpenCockpit ?: onOpenCockpit).invoke() },
                )
                else -> {
                    mode = Mode.STATUS
                    CarStatusPresentation(context, display, screen, onOpenAa, onOpenCockpit)
                }
            }.also { it.show() }
        } catch (e: WindowManager.InvalidDisplayException) {
            logger.log("presentation failed: $e")
            null
        }
    }

    private fun aaPresentation(display: Display): Presentation {
        val (w, h) = aaVideoSize!!
        val (wm, hm) = aaMargin
        return AaCarPresentation(
            context, display, w, h, wm, hm,
            onSurface = { s -> aaOnSurface?.invoke(s) },
            onTouch = { pointers, actionIndex, action -> aaOnTouch?.invoke(pointers, actionIndex, action) },
        )
    }

    /** Car touch in car-display pixels, delivered to whatever is on screen. */
    fun touch(action: Int, x: Float, y: Float) = main.post {
        val view = presentation?.window?.decorView ?: return@post
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) touchDownAt = now
        val ev = MotionEvent.obtain(touchDownAt, now, action, x, y, 0)
        view.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private var appliedOverscan: dev.caraalink.settings.AppSettings.OverscanInsets? = null

    /** Draws the current screen again, so a still picture still gives the encoder a fresh frame. */
    fun redraw() = main.post { presentation?.window?.decorView?.invalidate() }

    /** Refreshes cockpit visual theme and overscan margins live without tearing down the encoder. */
    fun refreshDisplayPrefs() = main.post {
        val currentOverscan = dev.caraalink.settings.AppSettings.carOverscan(context)
        val cur = presentation
        if (mode == Mode.COCKPIT && cur is CarCockpitPresentation && appliedOverscan == currentOverscan) {
            cur.applyThemePalette()
            cur.refreshDynamicValues()
        } else {
            appliedOverscan = currentOverscan
            showCurrent()
        }
    }

    fun release() = main.post {
        presentation?.dismiss()
        presentation = null
        carDisplay?.release()
        carDisplay = null
    }
}
