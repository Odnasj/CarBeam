package dev.caraalink.ui.car3d

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.caraalink.car.CarBodyStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max

/**
 * Hardware-accelerated Android [View] rendering the interactive 360° 3D vehicle
 * mesh on the car head-unit presentation ([dev.caraalink.video.CarCockpitPresentation]).
 * Shares [Car3DMeshFactory] and [Car3DProjector] with the phone's Compose 3D stage.
 */
class Car3DStageView(context: Context) : View(context) {

    var style: CarBodyStyle = CarBodyStyle.SEDAN
        set(value) {
            if (field != value) {
                field = value
                mesh = Car3DMeshFactory.getMesh(value)
                buffers = Car3DRenderBuffers(mesh)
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

    var lightsOn: Boolean = true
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

    var drivingChaseMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value) {
                    yawDeg = 180f
                    pitchDeg = 18f
                    zoom = 1.10f
                    showBadge = false
                } else {
                    yawDeg = 38f
                    pitchDeg = 13f
                    zoom = 1.08f
                    showBadge = true
                }
                invalidate()
            }
        }

    fun updateDrivingTurn(curvature: Float) {
        if (!drivingChaseMode) return
        val targetYaw = AngularInertiaPhysics.normalizeDeg(180f + curvature.coerceIn(-1f, 1f) * 13f)
        if (abs(targetYaw - yawDeg) > 0.15f) {
            yawDeg = targetYaw
            invalidate()
        }
    }

    private var mesh: Car3DMesh = Car3DMeshFactory.getMesh(style)
    private var buffers: Car3DRenderBuffers = Car3DRenderBuffers(mesh)

    private var yawDeg = 38f
    private var pitchDeg = 13f
    private var zoom = 1.08f
    private var angularVelocityDegPerSec = 0f
    private var isDragging = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var totalMoved = 0f
    private var lastFlingNanos = 0L
    private val velocitySampler = SwipeVelocitySampler()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private val vertexPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isDither = true
        this.style = Paint.Style.FILL
    }
    private val effectPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAA0F172A.toInt()
        this.style = Paint.Style.FILL
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x44FFFFFF
        strokeWidth = 2f
        this.style = Paint.Style.STROKE
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF8FAFC.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val flingStep = object : Runnable {
        override fun run() {
            if (isDragging || abs(angularVelocityDegPerSec) <= AngularInertiaPhysics.STOP_VELOCITY_DEG_PER_SEC) {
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (drivingChaseMode) {
            return super.onTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isDragging = true
                angularVelocityDegPerSec = 0f
                lastFlingNanos = 0L
                removeCallbacks(flingStep)
                velocitySampler.reset()
                lastTouchX = event.x
                lastTouchY = event.y
                totalMoved = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                lastTouchX = event.x
                lastTouchY = event.y
                totalMoved += abs(dx) + abs(dy)
                if (abs(dx) > 0.2f || abs(dy) > 0.2f) {
                    val deltaDeg = -dx * 0.45f
                    yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + deltaDeg)
                    pitchDeg = (pitchDeg + dy * 0.16f).coerceIn(3f, 34f)
                    velocitySampler.addSample(event.eventTime * 1_000_000L, deltaDeg)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (totalMoved > touchSlop) {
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
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 4f || h <= 4f) return

        // 1. Dynamic ground contact shadow
        drawContactShadow(canvas, w, h)

        // 2. Project and shade 3D vehicle triangles
        val visibleCount = Car3DProjector.projectAndShade(
            mesh = mesh,
            buffers = buffers,
            width = w,
            height = h,
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            zoom = zoom,
            paintArgb = paintColor.argb,
            lightsOn = lightsOn,
        )

        if (visibleCount > 0) {
            canvas.drawVertices(
                Canvas.VertexMode.TRIANGLES,
                visibleCount * 6,
                buffers.outVerts,
                0,
                null,
                0,
                buffers.outColors,
                0,
                null,
                0,
                0,
                vertexPaint,
            )
        }

        // 3. LED headlight / taillight glow blooms
        if (lightsOn) {
            drawLightGlows(canvas, w, h)
        }

        // 4. Subtle 360° hint pill in bottom-right corner
        if (showBadge) {
            draw360HintBadge(canvas, w, h)
        }
    }

    private fun drawContactShadow(canvas: Canvas, w: Float, h: Float) {
        val c = Car3DProjector.projectFloorPoint(0f, 0f, w, h, yawDeg, pitchDeg, zoom)
        val f = Car3DProjector.projectFloorPoint(0f, -mesh.halfLength * 1.12f, w, h, yawDeg, pitchDeg, zoom)
        val s = Car3DProjector.projectFloorPoint(mesh.halfWidth * 1.18f, 0f, w, h, yawDeg, pitchDeg, zoom)

        val rx = max(abs(f.x - c.x), abs(s.x - c.x)).coerceAtLeast(36f)
        val ry = max(abs(f.y - c.y), abs(s.y - c.y)).coerceAtLeast(16f)
        val radius = max(rx, ry) * 1.15f

        effectPaint.shader = RadialGradient(
            c.x,
            c.y,
            radius,
            intArrayOf(0x520B1120, 0x280B1120, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawOval(c.x - rx * 1.05f, c.y - ry * 0.82f, c.x + rx * 1.05f, c.y + ry * 0.82f, effectPaint)
        effectPaint.shader = null
    }

    private fun drawLightGlows(canvas: Canvas, w: Float, h: Float) {
        val yawRad = (yawDeg * (PI / 180.0)).toFloat()
        val fwdZ = cos(yawRad)

        if (fwdZ > -0.15f) {
            val pLeft = Car3DProjector.projectFloorPoint(-mesh.halfWidth * 0.65f, -mesh.halfLength, w, h, yawDeg, pitchDeg, zoom)
            val pRight = Car3DProjector.projectFloorPoint(mesh.halfWidth * 0.65f, -mesh.halfLength, w, h, yawDeg, pitchDeg, zoom)
            val cx = (pLeft.x + pRight.x) * 0.5f
            val cy = (pLeft.y + pRight.y) * 0.5f - h * 0.14f
            val radius = max(abs(pRight.x - pLeft.x) * 0.65f, 38f)
            effectPaint.shader = RadialGradient(
                cx,
                cy,
                radius,
                intArrayOf(0x457DD3FC, 0x1838BDF8, 0x00000000),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, radius, effectPaint)
            effectPaint.shader = null
        }

        if (fwdZ < 0.20f) {
            val pLeft = Car3DProjector.projectFloorPoint(-mesh.halfWidth * 0.65f, mesh.halfLength, w, h, yawDeg, pitchDeg, zoom)
            val pRight = Car3DProjector.projectFloorPoint(mesh.halfWidth * 0.65f, mesh.halfLength, w, h, yawDeg, pitchDeg, zoom)
            val cx = (pLeft.x + pRight.x) * 0.5f
            val cy = (pLeft.y + pRight.y) * 0.5f - h * 0.16f
            val radius = max(abs(pRight.x - pLeft.x) * 0.60f, 34f)
            effectPaint.shader = RadialGradient(
                cx,
                cy,
                radius,
                intArrayOf(0x44FB7185, 0x18EF4444, 0x00000000),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, radius, effectPaint)
            effectPaint.shader = null
        }
    }

    private fun draw360HintBadge(canvas: Canvas, w: Float, h: Float) {
        val density = resources.displayMetrics.density
        val pad = 8f * density
        val bw = 48f * density
        val bh = 22f * density
        val right = w - pad
        val bottom = h - pad
        val left = right - bw
        val top = bottom - bh
        val r = bh * 0.5f
        canvas.drawRoundRect(left, top, right, bottom, r, r, badgeBgPaint)
        canvas.drawRoundRect(left, top, right, bottom, r, r, badgeStrokePaint)
        badgeTextPaint.textSize = 11f * density
        val baseline = (top + bottom) * 0.5f - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText("360°", (left + right) * 0.5f, baseline, badgeTextPaint)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(flingStep)
        super.onDetachedFromWindow()
    }
}
