package dev.caraalink.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import dev.caraalink.cockpit.WeatherCondition
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Live analog clock bezel drawn on Canvas with hour, minute, and smooth second hand.
 */
class AnalogClockView(context: Context) : View(context) {

    var palette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    fun tick() = invalidate()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 4f) return
        val cx = width / 2f
        val cy = height / 2f
        val r = size * 0.44f

        facePaint.color = palette.cardElevated
        canvas.drawCircle(cx, cy, r, facePaint)

        ringPaint.color = palette.cardBorder
        ringPaint.strokeWidth = maxOf(2f, r * 0.06f)
        canvas.drawCircle(cx, cy, r, ringPaint)

        // 12 dial ticks
        handPaint.color = palette.textSecondary
        handPaint.strokeWidth = maxOf(1.5f, r * 0.045f)
        for (i in 0 until 12) {
            val ang = (i * 30.0) * PI / 180.0
            val inner = if (i % 3 == 0) r * 0.74f else r * 0.82f
            val outer = r * 0.90f
            canvas.drawLine(
                cx + (sin(ang) * inner).toFloat(),
                cy - (cos(ang) * inner).toFloat(),
                cx + (sin(ang) * outer).toFloat(),
                cy - (cos(ang) * outer).toFloat(),
                handPaint,
            )
        }

        val cal = Calendar.getInstance()
        val sec = cal.get(Calendar.SECOND)
        val min = cal.get(Calendar.MINUTE) + sec / 60f
        val hr = (cal.get(Calendar.HOUR) % 12) + min / 60f

        // Hour hand
        val hrAngle = (hr * 30f) * PI / 180.0
        handPaint.color = palette.textPrimary
        handPaint.strokeWidth = maxOf(2.5f, r * 0.11f)
        canvas.drawLine(
            cx,
            cy,
            cx + (sin(hrAngle) * r * 0.48f).toFloat(),
            cy - (cos(hrAngle) * r * 0.48f).toFloat(),
            handPaint,
        )

        // Minute hand
        val minAngle = (min * 6f) * PI / 180.0
        handPaint.color = palette.textPrimary
        handPaint.strokeWidth = maxOf(2f, r * 0.075f)
        canvas.drawLine(
            cx,
            cy,
            cx + (sin(minAngle) * r * 0.68f).toFloat(),
            cy - (cos(minAngle) * r * 0.68f).toFloat(),
            handPaint,
        )

        // Second hand
        val secAngle = (sec * 6f) * PI / 180.0
        handPaint.color = palette.accent
        handPaint.strokeWidth = maxOf(1.5f, r * 0.04f)
        canvas.drawLine(
            cx - (sin(secAngle) * r * 0.16f).toFloat(),
            cy + (cos(secAngle) * r * 0.16f).toFloat(),
            cx + (sin(secAngle) * r * 0.76f).toFloat(),
            cy - (cos(secAngle) * r * 0.76f).toFloat(),
            handPaint,
        )

        facePaint.color = palette.accent
        canvas.drawCircle(cx, cy, maxOf(2.5f, r * 0.08f), facePaint)
    }
}

/**
 * Lightweight 5-bar frequency equalizer animated exclusively while media is actively playing.
 */
class EqualizerBarsView(context: Context) : View(context) {

    var palette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var isPlaying: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private var phase = 0
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun stepAnimation() {
        if (isPlaying) {
            phase = (phase + 1) % 60
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 4f || h <= 4f) return

        val count = 5
        val gap = w * 0.08f
        val barW = ((w - gap * (count - 1)) / count).coerceAtLeast(3f)
        val factors = if (isPlaying) {
            FloatArray(count) { i ->
                val wave = sin((phase * 0.7f) + i * 1.15f).toFloat()
                (0.45f + 0.45f * ((wave + 1f) * 0.5f)).coerceIn(0.22f, 0.96f)
            }
        } else {
            floatArrayOf(0.24f, 0.36f, 0.28f, 0.40f, 0.24f)
        }

        for (i in 0 until count) {
            val x = i * (barW + gap)
            val barH = h * factors[i]
            val top = h - barH
            barPaint.color = if (isPlaying) palette.accent else palette.textSecondary
            barPaint.alpha = if (isPlaying) 235 else 110
            rect.set(x, top, x + barW, h)
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, barPaint)
        }
        barPaint.alpha = 255
    }
}

/**
 * Circular vector weather emblem so temperature cards never show inconsistent system emojis.
 */
class WeatherEmblemView(context: Context) : View(context) {

    var palette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK
        set(value) {
            field = value
            invalidate()
        }

    var condition: WeatherCondition? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val boltPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 4f) return
        val cx = width / 2f
        val cy = height / 2f
        val r = size * 0.46f

        fillPaint.color = palette.accentSoft
        canvas.drawCircle(cx, cy, r, fillPaint)

        when (condition ?: WeatherCondition.CLOUDY) {
            WeatherCondition.CLEAR -> drawSun(canvas, cx, cy, r * 0.58f)
            WeatherCondition.CLOUDY -> {
                drawSun(canvas, cx + r * 0.16f, cy - r * 0.16f, r * 0.34f)
                drawCloud(canvas, cx - r * 0.05f, cy + r * 0.10f, r * 0.48f)
            }
            WeatherCondition.FOG -> {
                strokePaint.color = palette.accent
                strokePaint.strokeWidth = maxOf(2.5f, r * 0.12f)
                for (dy in listOf(-0.24f, 0f, 0.24f)) {
                    canvas.drawLine(cx - r * 0.42f, cy + r * dy, cx + r * 0.42f, cy + r * dy, strokePaint)
                }
            }
            WeatherCondition.DRIZZLE, WeatherCondition.RAIN -> {
                drawCloud(canvas, cx, cy - r * 0.10f, r * 0.46f)
                strokePaint.color = palette.accent
                strokePaint.strokeWidth = maxOf(2f, r * 0.10f)
                for (dx in listOf(-0.22f, 0f, 0.22f)) {
                    canvas.drawLine(cx + r * dx, cy + r * 0.24f, cx + r * (dx - 0.08f), cy + r * 0.46f, strokePaint)
                }
            }
            WeatherCondition.SNOW -> {
                drawCloud(canvas, cx, cy - r * 0.10f, r * 0.45f)
                fillPaint.color = palette.textPrimary
                for (dx in listOf(-0.22f, 0f, 0.22f)) {
                    canvas.drawCircle(cx + r * dx, cy + r * 0.36f, r * 0.07f, fillPaint)
                }
            }
            WeatherCondition.STORM -> {
                drawCloud(canvas, cx, cy - r * 0.12f, r * 0.45f)
                fillPaint.color = palette.warning
                boltPath.reset()
                boltPath.moveTo(cx + r * 0.05f, cy + r * 0.10f)
                boltPath.lineTo(cx - r * 0.14f, cy + r * 0.34f)
                boltPath.lineTo(cx + r * 0.02f, cy + r * 0.34f)
                boltPath.lineTo(cx - r * 0.08f, cy + r * 0.56f)
                boltPath.lineTo(cx + r * 0.18f, cy + r * 0.26f)
                boltPath.lineTo(cx + r * 0.02f, cy + r * 0.26f)
                boltPath.close()
                canvas.drawPath(boltPath, fillPaint)
            }
        }
    }

    private fun drawSun(canvas: Canvas, cx: Float, cy: Float, sr: Float) {
        fillPaint.color = palette.warning
        canvas.drawCircle(cx, cy, sr * 0.52f, fillPaint)
        strokePaint.color = palette.warning
        strokePaint.strokeWidth = maxOf(2f, sr * 0.14f)
        for (i in 0 until 8) {
            val a = i * 45.0 * PI / 180.0
            canvas.drawLine(
                cx + (cos(a) * sr * 0.70f).toFloat(),
                cy + (sin(a) * sr * 0.70f).toFloat(),
                cx + (cos(a) * sr * 0.94f).toFloat(),
                cy + (sin(a) * sr * 0.94f).toFloat(),
                strokePaint,
            )
        }
    }

    private fun drawCloud(canvas: Canvas, cx: Float, cy: Float, cr: Float) {
        fillPaint.color = if (palette.isLight) Color.parseColor("#FFFFFF") else palette.textPrimary
        canvas.drawCircle(cx - cr * 0.34f, cy + cr * 0.10f, cr * 0.36f, fillPaint)
        canvas.drawCircle(cx + cr * 0.30f, cy + cr * 0.14f, cr * 0.32f, fillPaint)
        canvas.drawCircle(cx - cr * 0.04f, cy - cr * 0.12f, cr * 0.44f, fillPaint)
        canvas.drawRect(cx - cr * 0.34f, cy + cr * 0.04f, cx + cr * 0.32f, cy + cr * 0.46f, fillPaint)
    }
}
