package dev.caraalink.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import dev.caraalink.cockpit.DrivingMotionMath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hardware Canvas Tesla-inspired perspective highway visualization for the Car Display `Inicio` screen:
 * - Renders ONLY the driver's lane/road horizon (no surrounding traffic cars).
 * - Animates perspective dashed lane markings proportional to real GPS speed (or parked Preview mode).
 * - Curves the cubic-Bézier road spline cleanly left/right only when turn rate exceeds deadzone threshold.
 */
class CarTeslaRoadView(context: Context) : View(context) {

    var palette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var liveSpeedKmh: Int? = null
        set(value) {
            if (field != value) {
                field = value
                ensureAnimatingIfNeeded()
                invalidate()
            }
        }

    var liveCurvature: Float = 0f
        set(value) {
            val clamped = value.coerceIn(-1f, 1f)
            if (abs(field - clamped) > 0.005f || (clamped == 0f && field != 0f)) {
                field = clamped
                ensureAnimatingIfNeeded()
                invalidate()
            }
        }

    var previewEnabled: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                previewElapsedSec = 0f
                lastFrameNanos = 0L
                ensureAnimatingIfNeeded()
                invalidate()
            }
        }

    var onMotionFrameListener: ((effectiveSpeedKmh: Int, smoothedCurvature: Float, isMoving: Boolean) -> Unit)? = null

    private var smoothedSpeedKmh: Float = 0f
    private var smoothedCurvature: Float = 0f
    private var lanePhase: Float = 0f
    private var previewElapsedSec: Float = 0f
    private var lastFrameNanos: Long = 0L
    private var animationScheduled: Boolean = false

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val roadPath = Path()
    private val leftEdgePath = Path()
    private val rightEdgePath = Path()
    private val beamPath = Path()

    private val frameTick = object : Runnable {
        override fun run() {
            animationScheduled = false
            val now = SystemClock.elapsedRealtimeNanos()
            val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.005f, 0.05f)
            lastFrameNanos = now

            val targetSpeed: Float
            val targetCurve: Float
            if (previewEnabled && (liveSpeedKmh ?: 0) < DrivingMotionMath.MOVING_SPEED_THRESHOLD_KMH) {
                previewElapsedSec += dt
                targetSpeed = 68f
                // Cycle: straight cruise -> smooth right curve -> straight -> smooth left curve
                val cycle = (previewElapsedSec % 12f)
                targetCurve = when {
                    cycle < 2.4f -> 0f
                    cycle < 5.4f -> sin(((cycle - 2.4f) / 3.0f) * PI).toFloat() * 0.78f
                    cycle < 7.6f -> 0f
                    cycle < 10.6f -> -sin(((cycle - 7.6f) / 3.0f) * PI).toFloat() * 0.78f
                    else -> 0f
                }
            } else {
                targetSpeed = (liveSpeedKmh ?: 0).toFloat()
                targetCurve = liveCurvature
            }

            smoothedSpeedKmh += (targetSpeed - smoothedSpeedKmh) * 0.14f
            if (abs(smoothedSpeedKmh) < 0.25f && targetSpeed == 0f) smoothedSpeedKmh = 0f

            smoothedCurvature = DrivingMotionMath.smoothCurvature(smoothedCurvature, targetCurve, alpha = 0.14f)

            val moving = smoothedSpeedKmh >= DrivingMotionMath.MOVING_SPEED_THRESHOLD_KMH.toFloat()
            if (moving) {
                val cyclesPerSec = (smoothedSpeedKmh / 48f).coerceIn(0.25f, 2.4f)
                lanePhase = (lanePhase + cyclesPerSec * dt) % 1f
            }

            onMotionFrameListener?.invoke(
                smoothedSpeedKmh.toInt(),
                smoothedCurvature,
                moving,
            )

            invalidate()

            val needsMoreFrames = previewEnabled ||
                moving ||
                abs(smoothedSpeedKmh - targetSpeed) > 0.4f ||
                abs(smoothedCurvature - targetCurve) > 0.01f
            if (needsMoreFrames) {
                animationScheduled = true
                postOnAnimation(this)
            } else {
                lastFrameNanos = 0L
            }
        }
    }

    private fun ensureAnimatingIfNeeded() {
        val targetSpeed = (liveSpeedKmh ?: 0).toFloat()
        val needsAnim = previewEnabled ||
            targetSpeed >= DrivingMotionMath.MOVING_SPEED_THRESHOLD_KMH ||
            abs(smoothedSpeedKmh - targetSpeed) > 0.4f ||
            abs(smoothedCurvature - liveCurvature) > 0.01f
        if (needsAnim && !animationScheduled) {
            lastFrameNanos = 0L
            animationScheduled = true
            postOnAnimation(frameTick)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ensureAnimatingIfNeeded()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frameTick)
        animationScheduled = false
        lastFrameNanos = 0L
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 8f || h <= 8f) return

        // 1. Clean automotive backdrop gradient
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            palette.bgTop, palette.bgBottom,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        fillPaint.shader = null

        val horizonY = h * 0.28f
        val vanishX = w * 0.5f + smoothedCurvature * w * 0.29f
        val roadTopHalfW = w * 0.048f
        val roadBottomHalfW = w * 0.44f

        // Atmospheric horizon glow anchored cleanly above vanishing center
        fillPaint.shader = RadialGradient(
            vanishX, horizonY, w * 0.56f,
            palette.roadGlow, Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h * 0.72f, fillPaint)
        fillPaint.shader = null

        // Subtle horizon line
        strokePaint.color = palette.cardBorder
        strokePaint.strokeWidth = 1.5f
        canvas.drawLine(w * 0.04f, horizonY, w * 0.96f, horizonY, strokePaint)

        // Cubic Bézier coordinates for left, center, right highway splines
        val topLeftX = vanishX - roadTopHalfW
        val topRightX = vanishX + roadTopHalfW
        val botLeftX = w * 0.5f - roadBottomHalfW
        val botRightX = w * 0.5f + roadBottomHalfW
        val botCenterX = w * 0.5f

        val c1Y = horizonY + (h - horizonY) * 0.34f
        val c2Y = horizonY + (h - horizonY) * 0.68f
        // Pull control points cleanly inside turn radius so curves look like Tesla's perspective spline
        val bendShift1 = -smoothedCurvature * w * 0.10f
        val bendShift2 = -smoothedCurvature * w * 0.04f

        val lC1X = topLeftX + (botLeftX - topLeftX) * 0.28f + bendShift1
        val lC2X = topLeftX + (botLeftX - topLeftX) * 0.68f + bendShift2
        val rC1X = topRightX + (botRightX - topRightX) * 0.28f + bendShift1
        val rC2X = topRightX + (botRightX - topRightX) * 0.68f + bendShift2
        val cC1X = vanishX + (botCenterX - vanishX) * 0.28f + bendShift1
        val cC2X = vanishX + (botCenterX - vanishX) * 0.68f + bendShift2

        // 2. Road asphalt ribbon
        roadPath.reset()
        roadPath.moveTo(topLeftX, horizonY)
        roadPath.lineTo(topRightX, horizonY)
        roadPath.cubicTo(rC1X, c1Y, rC2X, c2Y, botRightX, h)
        roadPath.lineTo(botLeftX, h)
        roadPath.cubicTo(lC2X, c2Y, lC1X, c1Y, topLeftX, horizonY)
        roadPath.close()

        fillPaint.shader = LinearGradient(
            0f, horizonY, 0f, h,
            Color.argb(60, Color.red(palette.roadAsphalt), Color.green(palette.roadAsphalt), Color.blue(palette.roadAsphalt)),
            palette.roadAsphalt,
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(roadPath, fillPaint)
        fillPaint.shader = null

        // 3. Forward drive corridor / subtle headlight beam along curved center path
        val carY = h * 0.62f
        val beamStartY = carY - h * 0.06f
        beamPath.reset()
        beamPath.moveTo(w * 0.5f - w * 0.08f, beamStartY)
        beamPath.lineTo(w * 0.5f + w * 0.08f, beamStartY)
        beamPath.cubicTo(
            cC2X + roadBottomHalfW * 0.30f, c2Y * 0.85f,
            cC1X + roadTopHalfW * 1.1f, c1Y,
            vanishX + roadTopHalfW * 0.55f, horizonY + 4f,
        )
        beamPath.lineTo(vanishX - roadTopHalfW * 0.55f, horizonY + 4f)
        beamPath.cubicTo(
            cC1X - roadTopHalfW * 1.1f, c1Y,
            cC2X - roadBottomHalfW * 0.30f, c2Y * 0.85f,
            w * 0.5f - w * 0.08f, beamStartY,
        )
        beamPath.close()

        fillPaint.shader = LinearGradient(
            0f, beamStartY, 0f, horizonY,
            palette.roadGlow, Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(beamPath, fillPaint)
        fillPaint.shader = null

        // 4. Outer highway boundary lines (left & right shoulders)
        leftEdgePath.reset()
        leftEdgePath.moveTo(topLeftX, horizonY)
        leftEdgePath.cubicTo(lC1X, c1Y, lC2X, c2Y, botLeftX, h)

        rightEdgePath.reset()
        rightEdgePath.moveTo(topRightX, horizonY)
        rightEdgePath.cubicTo(rC1X, c1Y, rC2X, c2Y, botRightX, h)

        strokePaint.shader = LinearGradient(
            0f, horizonY, 0f, h,
            Color.TRANSPARENT, palette.roadShoulder,
            Shader.TileMode.CLAMP,
        )
        strokePaint.strokeWidth = maxOf(2.5f, w * 0.0055f)
        canvas.drawPath(leftEdgePath, strokePaint)
        canvas.drawPath(rightEdgePath, strokePaint)
        strokePaint.shader = null

        // 5. Perspective animated dashed lane markings (left-inner, center, right-inner)
        val dashCount = 8
        for (i in 0 until dashCount) {
            val u0 = ((i.toFloat() / dashCount) + lanePhase) % 1f
            val u1 = (u0 + 0.058f).coerceAtMost(0.995f)
            if (u1 <= u0) continue

            // Perspective foreshortening p = u^2.1
            val p0 = u0 * u0
            val p1 = u1 * u1
            val fadeAlpha = (smoothStep(0.03f, 0.25f, u0) * (1f - smoothStep(0.86f, 0.99f, u0)))
            if (fadeAlpha <= 0.02f) continue

            val cx0 = cubicAt(p0, vanishX, cC1X, cC2X, botCenterX)
            val cy0 = cubicAt(p0, horizonY, c1Y, c2Y, h)
            val cx1 = cubicAt(p1, vanishX, cC1X, cC2X, botCenterX)
            val cy1 = cubicAt(p1, horizonY, c1Y, c2Y, h)

            val lx0 = cubicAt(p0, topLeftX, lC1X, lC2X, botLeftX)
            val lx1 = cubicAt(p1, topLeftX, lC1X, lC2X, botLeftX)
            val rx0 = cubicAt(p0, topRightX, rC1X, rC2X, botRightX)
            val rx1 = cubicAt(p1, topRightX, rC1X, rC2X, botRightX)

            // Subtle inner lane divider ticks at ±42% lane width
            val baseAlpha = (Color.alpha(palette.roadLaneDash) * fadeAlpha).toInt().coerceIn(0, 255)
            dashPaint.color = Color.argb(
                baseAlpha,
                Color.red(palette.roadLaneDash),
                Color.green(palette.roadLaneDash),
                Color.blue(palette.roadLaneDash),
            )
            dashPaint.strokeWidth = maxOf(1.6f, (1.6f + p0 * 5.0f))
            canvas.drawLine(cx0, cy0, cx1, cy1, dashPaint)

            // Secondary subtle road edge guide markers
            val tickAlpha = (baseAlpha * 0.45f).toInt().coerceIn(0, 255)
            dashPaint.color = Color.argb(
                tickAlpha,
                Color.red(palette.roadShoulder),
                Color.green(palette.roadShoulder),
                Color.blue(palette.roadShoulder),
            )
            dashPaint.strokeWidth = maxOf(1.2f, (1.2f + p0 * 2.8f))
            val innerL0 = lx0 + (cx0 - lx0) * 0.28f
            val innerL1 = lx1 + (cx1 - lx1) * 0.28f
            val innerR0 = rx0 + (cx0 - rx0) * 0.28f
            val innerR1 = rx1 + (cx1 - rx1) * 0.28f
            canvas.drawLine(innerL0, cy0, innerL1, cy1, dashPaint)
            canvas.drawLine(innerR0, cy0, innerR1, cy1, dashPaint)
        }
    }

    private fun cubicAt(t: Float, p0: Float, p1: Float, p2: Float, p3: Float): Float {
        val u = 1f - t
        return (u * u * u) * p0 +
            (3f * u * u * t) * p1 +
            (3f * u * t * t) * p2 +
            (t * t * t) * p3
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
