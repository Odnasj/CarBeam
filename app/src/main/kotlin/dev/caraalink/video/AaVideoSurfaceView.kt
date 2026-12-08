package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings

/**
 * Reusable Android Auto video + multi-touch remapping stage used both full-screen in
 * [AaCarPresentation] and framed inside [CarCockpitAaPane].
 */
@SuppressLint("ClickableViewAccessibility")
class AaVideoSurfaceView(context: Context) : FrameLayout(context) {

    private val touchLogger = DiagnosticLogger(context, "aa-touch")
    private val area = FrameLayout(context).apply { clipChildren = true }
    private val texture = TextureView(context)
    private val startingOverlay = FrameLayout(context).apply {
        setBackgroundColor(0xCC060911.toInt())
        visibility = View.GONE
    }
    private val startingLabel = TextView(context).apply {
        setText(R.string.car_starting)
        textSize = 20f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
    }
    private val startingSpinner = ProgressBar(context).apply { isIndeterminate = true }

    private var surface: Surface? = null
    private var videoWidth = 1280
    private var videoHeight = 720
    private var widthMargin = 0
    private var heightMargin = 0
    private var onSurfaceCallback: ((Surface?) -> Unit)? = null
    private var onTouchCallback: ((List<Triple<Int, Int, Int>>, Int, Int) -> Unit)? = null
    private var onFirstFrameCallback: (() -> Unit)? = null
    private var surfaceBound = false
    private var lastMoveAt = 0L

    init {
        setBackgroundColor(Color.BLACK)
        area.addView(texture, LayoutParams(0, 0, Gravity.CENTER))
        addView(area, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val loadingStack = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        loadingStack.addView(startingSpinner, android.widget.LinearLayout.LayoutParams(dp(36), dp(36)))
        loadingStack.addView(
            startingLabel,
            android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )
        startingOverlay.addView(loadingStack, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(startingOverlay, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(videoWidth, videoHeight)
                val s = Surface(st)
                surface = s
                if (surfaceBound) {
                    onSurfaceCallback?.invoke(s)
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(videoWidth, videoHeight)
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                onSurfaceCallback?.invoke(null)
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                if (startingOverlay.visibility != View.GONE) {
                    startingOverlay.visibility = View.GONE
                    onFirstFrameCallback?.invoke()
                }
            }
        }

        texture.setOnTouchListener { v, ev ->
            val touchCb = onTouchCallback ?: return@setOnTouchListener false
            val action = when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> 0
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> 1
                MotionEvent.ACTION_MOVE -> {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastMoveAt < 30) return@setOnTouchListener true
                    lastMoveAt = now
                    2
                }
                else -> return@setOnTouchListener true
            }
            val contentWidth = (videoWidth - widthMargin).coerceAtLeast(1)
            val contentHeight = (videoHeight - heightMargin).coerceAtLeast(1)
            val vw = v.width.coerceAtLeast(1)
            val vh = v.height.coerceAtLeast(1)
            val pointers = (0 until ev.pointerCount).map { i ->
                val fullX = (ev.getX(i) / vw * videoWidth).toInt()
                val fullY = (ev.getY(i) / vh * videoHeight).toInt()
                val x = (fullX - widthMargin / 2).coerceIn(0, contentWidth - 1)
                val y = (fullY - heightMargin / 2).coerceIn(0, contentHeight - 1)
                Triple(x, y, ev.getPointerId(i))
            }
            if (action == 0 && pointers.isNotEmpty()) {
                touchLogger.log(
                    "DOWN rawX=${ev.getX(0)} rawY=${ev.getY(0)} viewW=${v.width} viewH=${v.height} " +
                        "videoW=$videoWidth videoH=$videoHeight widthMargin=$widthMargin heightMargin=$heightMargin " +
                        "-> mappedX=${pointers[0].first} mappedY=${pointers[0].second}",
                )
            }
            touchCb(pointers, ev.actionIndex, action)
            true
        }

        area.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            layoutTextureForArea(r - l, b - t)
        }
    }

    fun configureVideo(
        videoWidth: Int,
        videoHeight: Int,
        widthMargin: Int,
        heightMargin: Int,
        showStartingPlaceholder: Boolean,
        onSurface: (Surface?) -> Unit,
        onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
        onFirstFrame: (() -> Unit)? = null,
    ) {
        val sizeChanged = this.videoWidth != videoWidth || this.videoHeight != videoHeight ||
            this.widthMargin != widthMargin || this.heightMargin != heightMargin
        this.videoWidth = videoWidth.coerceAtLeast(1)
        this.videoHeight = videoHeight.coerceAtLeast(1)
        this.widthMargin = widthMargin
        this.heightMargin = heightMargin
        this.onSurfaceCallback = onSurface
        this.onTouchCallback = onTouch
        this.onFirstFrameCallback = onFirstFrame
        this.surfaceBound = true

        if (showStartingPlaceholder) {
            startingOverlay.visibility = View.VISIBLE
        }
        if (sizeChanged || texture.layoutParams.width == 0) {
            layoutTextureForArea(area.width, area.height)
        }
        texture.surfaceTexture?.let { st ->
            st.setDefaultBufferSize(this.videoWidth, this.videoHeight)
            val s = surface ?: Surface(st).also { surface = it }
            onSurface(s)
        }
    }

    fun showStartingOverlay(show: Boolean) {
        startingOverlay.visibility = if (show) View.VISIBLE else View.GONE
    }

    fun detachVideo() {
        val cb = if (surfaceBound) onSurfaceCallback else null
        surfaceBound = false
        onTouchCallback = null
        onFirstFrameCallback = null
        onSurfaceCallback = null
        startingOverlay.visibility = View.GONE
        cb?.invoke(null)
    }

    fun refreshScaling() {
        layoutTextureForArea(area.width, area.height)
    }

    private fun layoutTextureForArea(aw: Int, ah: Int) {
        if (aw <= 0 || ah <= 0) return
        val contentWidth = (videoWidth - widthMargin).coerceAtLeast(1)
        val contentHeight = (videoHeight - heightMargin).coerceAtLeast(1)
        val scale = if (AppSettings.aaFillMode(context) == AppSettings.AaFillMode.FILL) {
            maxOf(aw.toFloat() / contentWidth, ah.toFloat() / contentHeight)
        } else {
            minOf(aw.toFloat() / contentWidth, ah.toFloat() / contentHeight)
        }
        val w = (videoWidth * scale).toInt()
        val h = (videoHeight * scale).toInt()
        val lp = texture.layoutParams as LayoutParams
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            texture.post { texture.layoutParams = lp }
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
