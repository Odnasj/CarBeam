package dev.caraalink.ui.car3d

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.caraalink.car.Geely360Repository
import dev.caraalink.car.Geely360Status
import dev.caraalink.car.GeelyOfficialModel
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Android [View] for the projected car cockpit display ([dev.caraalink.video.CarCockpitPresentation])
 * rendering Geely's official 360° exterior WebP sequences with touch-drag + inertial spin
 * (in `Widgets` studio mode) or rear-chase driving view (in `Inicio` road mode).
 */
class GeelyOfficial360View(context: Context) : View(context) {

    var model: GeelyOfficialModel = GeelyOfficialModel.EMGRAND
        set(value) {
            if (field != value) {
                field = value
                angularVelocityDegPerSec = 0f
                lastFlingNanos = 0L
                removeCallbacks(flingStep)
                if (chaseDriveMode) {
                    baseChaseYawDeg = loadSavedChaseYaw(value)
                    yawDeg = baseChaseYawDeg
                } else {
                    yawDeg = defaultHeroYaw()
                }
                invalidate()
            }
        }

    var paintColor: CarPaintColor = CarPaintColor.DARK_BLUE
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var showBadge: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var chaseDriveMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                angularVelocityDegPerSec = 0f
                lastFlingNanos = 0L
                removeCallbacks(flingStep)
                if (value) {
                    showBadge = false
                    baseChaseYawDeg = loadSavedChaseYaw(model)
                    yawDeg = baseChaseYawDeg
                } else {
                    showBadge = true
                    yawDeg = defaultHeroYaw()
                }
                invalidate()
            }
        }

    fun updateDrivingTurn(curvature: Float) {
        if (!chaseDriveMode || isDragging) return
        val clamped = curvature.coerceIn(-1f, 1f)
        val targetYaw = AngularInertiaPhysics.normalizeDeg(baseChaseYawDeg + clamped * 18f)
        val targetShiftPx = clamped * 10f * resources.displayMetrics.density
        if (abs(targetYaw - yawDeg) > 0.25f || abs(targetShiftPx - translationX) > 0.5f) {
            yawDeg = targetYaw
            translationX = targetShiftPx
            invalidate()
        }
    }

    private var baseChaseYawDeg = DEFAULT_CHASE_YAW_DEG
    private var yawDeg = 210f
    private var angularVelocityDegPerSec = 0f
    private var isDragging = false
    private var lastTouchX = 0f
    private var totalMoved = 0f
    private var lastFlingNanos = 0L
    private val velocitySampler = SwipeVelocitySampler()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private val drawRect = RectF()
    private val shadowRect = RectF()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAA0F172A.toInt()
        style = Paint.Style.FILL
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x44FFFFFF
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF8FAFC.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val flingStep = object : Runnable {
        override fun run() {
            if (chaseDriveMode || isDragging || abs(angularVelocityDegPerSec) <= AngularInertiaPhysics.STOP_VELOCITY_DEG_PER_SEC) {
                angularVelocityDegPerSec = 0f
                lastFlingNanos = 0L
                return
            }
            val now = SystemClock.elapsedRealtimeNanos()
            val dt = if (lastFlingNanos == 0L) 0.016f else ((now - lastFlingNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
            lastFlingNanos = now
            val step = AngularInertiaPhysics.step(angularVelocityDegPerSec, dt)
            yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + step.deltaAngleDeg)
            angularVelocityDegPerSec = step.nextVelocityDegPerSec
            invalidate()
            if (abs(angularVelocityDegPerSec) > AngularInertiaPhysics.STOP_VELOCITY_DEG_PER_SEC) {
                postOnAnimation(this)
            } else {
                angularVelocityDegPerSec = 0f
                lastFlingNanos = 0L
            }
        }
    }

    init {
        isClickable = true
        isFocusable = true
    }

    fun requestActiveGallery() {
        Geely360Repository.requestGallery(context, model, paintColor)
    }

    fun currentFrameBitmap(): Bitmap? {
        val state = Geely360Repository.state.value
        val expectedKey = Geely360Repository.galleryKey(model, paintColor)
        if (state.key != expectedKey) return null
        val total = state.totalFrames.coerceAtLeast(1)
        val normalized = AngularInertiaPhysics.normalizeDeg(yawDeg)
        val idx = ((normalized / 360f) * total).roundToInt() % total
        return Geely360Repository.getNearestFrameBitmap(expectedKey, idx, total)
    }

    private fun defaultHeroYaw(): Float {
        val state = Geely360Repository.state.value
        val total = state.totalFrames.coerceAtLeast(1)
        return (state.defaultHeroFrameIndex.toFloat() / total) * 360f
    }

    private fun loadSavedChaseYaw(targetModel: GeelyOfficialModel): Float =
        context.getSharedPreferences(PREFS_CHASE_YAW, Context.MODE_PRIVATE)
            .getFloat(targetModel.slug, DEFAULT_CHASE_YAW_DEG)

    private fun saveChaseYaw(targetModel: GeelyOfficialModel, angleDeg: Float) {
        context.getSharedPreferences(PREFS_CHASE_YAW, Context.MODE_PRIVATE)
            .edit()
            .putFloat(targetModel.slug, AngularInertiaPhysics.normalizeDeg(angleDeg))
            .apply()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isDragging = true
                angularVelocityDegPerSec = 0f
                lastFlingNanos = 0L
                removeCallbacks(flingStep)
                velocitySampler.reset()
                lastTouchX = event.x
                totalMoved = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                lastTouchX = event.x
                totalMoved += abs(dx)
                if (abs(dx) > 0.2f) {
                    val deltaDeg = -dx * 0.45f
                    yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + deltaDeg)
                    if (chaseDriveMode) {
                        baseChaseYawDeg = yawDeg
                    } else {
                        velocitySampler.addSample(event.eventTime * 1_000_000L, deltaDeg)
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (chaseDriveMode) {
                    if (totalMoved > touchSlop) {
                        saveChaseYaw(model, baseChaseYawDeg)
                    }
                } else if (totalMoved > touchSlop) {
                    val releaseVel = velocitySampler.computeVelocityDegPerSec(event.eventTime * 1_000_000L)
                    if (abs(releaseVel) >= AngularInertiaPhysics.MIN_FLING_VELOCITY_DEG_PER_SEC) {
                        angularVelocityDegPerSec = releaseVel
                        lastFlingNanos = 0L
                        postOnAnimation(flingStep)
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = currentFrameBitmap() ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 4f || h <= 4f || bmp.isRecycled) return

        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = minOf(w / bw, h / bh) * if (chaseDriveMode) 1.06f else 1f
        val dw = bw * scale
        val dh = bh * scale
        val left = (w - dw) * 0.5f
        val top = (h - dh) * 0.5f

        if (chaseDriveMode) {
            val sx = w * 0.5f
            val sy = top + dh * 0.84f
            val sr = dw * 0.38f
            shadowPaint.shader = RadialGradient(
                sx, sy, sr.coerceAtLeast(1f),
                intArrayOf(0x88000000.toInt(), 0x33000000, Color.TRANSPARENT),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP,
            )
            shadowRect.set(sx - sr, sy - dh * 0.12f, sx + sr, sy + dh * 0.14f)
            canvas.drawOval(shadowRect, shadowPaint)
            shadowPaint.shader = null
        }

        drawRect.set(left, top, left + dw, top + dh)
        canvas.drawBitmap(bmp, null, drawRect, bitmapPaint)

        if (!showBadge) return

        // Subtle 360° badge + loading indicator if streaming
        val density = resources.displayMetrics.density
        val pad = 8f * density
        val badgeW = 48f * density
        val badgeH = 22f * density
        val br = w - pad
        val bb = h - pad
        val bl = br - badgeW
        val bt = bb - badgeH
        val radius = badgeH * 0.5f
        canvas.drawRoundRect(bl, bt, br, bb, radius, radius, badgeBgPaint)
        canvas.drawRoundRect(bl, bt, br, bb, radius, radius, badgeStrokePaint)
        badgeTextPaint.textSize = 11f * density
        val base = (bt + bb) * 0.5f - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText("360°", (bl + br) * 0.5f, base, badgeTextPaint)

        val state = Geely360Repository.state.value
        if (state.status == Geely360Status.LOADING && state.loadedFramesCount < state.totalFrames) {
            val label = "${state.loadedFramesCount}/${state.totalFrames}"
            val lw = 54f * density
            val lh = 20f * density
            val ll = w - pad - lw
            val lt = pad
            canvas.drawRoundRect(ll, lt, ll + lw, lt + lh, lh * 0.5f, lh * 0.5f, badgeBgPaint)
            canvas.drawRoundRect(ll, lt, ll + lw, lt + lh, lh * 0.5f, lh * 0.5f, badgeStrokePaint)
            badgeTextPaint.textSize = 10f * density
            val lBase = lt + lh * 0.5f - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
            canvas.drawText(label, ll + lw * 0.5f, lBase, badgeTextPaint)
        } else if (state.isGeneratedColor && state.status == Geely360Status.READY) {
            val lw = 64f * density
            val lh = 20f * density
            val ll = w - pad - lw
            val lt = pad
            canvas.drawRoundRect(ll, lt, ll + lw, lt + lh, lh * 0.5f, lh * 0.5f, badgeBgPaint)
            canvas.drawRoundRect(ll, lt, ll + lw, lt + lh, lh * 0.5f, lh * 0.5f, badgeStrokePaint)
            badgeTextPaint.textSize = 10f * density
            val lBase = lt + lh * 0.5f - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
            canvas.drawText("Color+", ll + lw * 0.5f, lBase, badgeTextPaint)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(flingStep)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val PREFS_CHASE_YAW = "geely_360_chase_yaw"
        private const val DEFAULT_CHASE_YAW_DEG = 120f
    }
}
