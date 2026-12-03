package dev.caraalink.video

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.View
import dev.caraalink.R
import dev.caraalink.aa.NightMode
import dev.caraalink.settings.AppSettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class CockpitVisualTheme(
    val settingsKey: AppSettings.CockpitTheme,
    val labelRes: Int,
) {
    BLUEPRINT(AppSettings.CockpitTheme.BLUEPRINT, R.string.cockpit_theme_blueprint),
    COSMOS(AppSettings.CockpitTheme.COSMOS, R.string.cockpit_theme_cosmos),
    SUNSET(AppSettings.CockpitTheme.SUNSET, R.string.cockpit_theme_sunset),
    AURORA(AppSettings.CockpitTheme.AURORA, R.string.cockpit_theme_aurora),
    DAYLIGHT(AppSettings.CockpitTheme.DAYLIGHT, R.string.cockpit_theme_daylight),
    ;

    fun stepped(delta: Int): CockpitVisualTheme {
        val list = entries
        val idx = ((ordinal + delta) % list.size + list.size) % list.size
        return list[idx]
    }
}

data class CockpitPalette(
    val theme: CockpitVisualTheme,
    val isLight: Boolean,
    val bgTop: Int,
    val bgBottom: Int,
    val cardSurface: Int,
    val cardElevated: Int,
    val cardBorder: Int,
    val headerSurface: Int,
    val accent: Int,
    val accentSoft: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val ctaBg: Int,
    val ctaText: Int,
    val success: Int,
    val warning: Int,
    val danger: Int,
) {
    fun glassCardDrawable(cornerRadiusPx: Float, elevated: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (elevated) cardElevated else cardSurface)
            setStroke(2, cardBorder)
            cornerRadius = cornerRadiusPx
        }
}

object CockpitThemes {

    val BLUEPRINT = CockpitPalette(
        theme = CockpitVisualTheme.BLUEPRINT,
        isLight = false,
        bgTop = 0xFF111827.toInt(),
        bgBottom = 0xFF0B1120.toInt(),
        cardSurface = 0xD11E293B.toInt(),
        cardElevated = 0xE60F172A.toInt(),
        cardBorder = 0x3338BDF8,
        headerSurface = 0xCC162032.toInt(),
        accent = 0xFF38BDF8.toInt(),
        accentSoft = 0x2938BDF8,
        textPrimary = 0xFFF8FAFC.toInt(),
        textSecondary = 0xFF94A3B8.toInt(),
        ctaBg = 0xFFF8FAFC.toInt(),
        ctaText = 0xFF0F172A.toInt(),
        success = 0xFF34D399.toInt(),
        warning = 0xFFFBBF24.toInt(),
        danger = 0xFFF87171.toInt(),
    )

    val COSMOS = CockpitPalette(
        theme = CockpitVisualTheme.COSMOS,
        isLight = false,
        bgTop = 0xFF1E1B4B.toInt(),
        bgBottom = 0xFF0F0A24.toInt(),
        cardSurface = 0xB3312E81.toInt(),
        cardElevated = 0xCC1E1B4B.toInt(),
        cardBorder = 0x40C4B5FD,
        headerSurface = 0xCC252162.toInt(),
        accent = 0xFFC4B5FD.toInt(),
        accentSoft = 0x2EC4B5FD,
        textPrimary = 0xFFF5F3FF.toInt(),
        textSecondary = 0xFFC4B5FD.toInt(),
        ctaBg = 0xFFF5F3FF.toInt(),
        ctaText = 0xFF1E1B4B.toInt(),
        success = 0xFF34D399.toInt(),
        warning = 0xFFFBBF24.toInt(),
        danger = 0xFFFB7185.toInt(),
    )

    val SUNSET = CockpitPalette(
        theme = CockpitVisualTheme.SUNSET,
        isLight = false,
        bgTop = 0xFF7C2D12.toInt(),
        bgBottom = 0xFF431407.toInt(),
        cardSurface = 0xBF5C1D0C.toInt(),
        cardElevated = 0xD9431407.toInt(),
        cardBorder = 0x45FDBA74,
        headerSurface = 0xCC4D180A.toInt(),
        accent = 0xFFFDBA74.toInt(),
        accentSoft = 0x2EFDBA74,
        textPrimary = 0xFFFFF7ED.toInt(),
        textSecondary = 0xFFFED7AA.toInt(),
        ctaBg = 0xFFFFEDD5.toInt(),
        ctaText = 0xFF431407.toInt(),
        success = 0xFF4ADE80.toInt(),
        warning = 0xFFFDE047.toInt(),
        danger = 0xFFFCA5A5.toInt(),
    )

    val AURORA = CockpitPalette(
        theme = CockpitVisualTheme.AURORA,
        isLight = false,
        bgTop = 0xFF0F292E.toInt(),
        bgBottom = 0xFF081C21.toInt(),
        cardSurface = 0xBF13373E.toInt(),
        cardElevated = 0xD90A2429.toInt(),
        cardBorder = 0x4034D399,
        headerSurface = 0xCC0D2E34.toInt(),
        accent = 0xFF34D399.toInt(),
        accentSoft = 0x2B34D399,
        textPrimary = 0xFFECFDF5.toInt(),
        textSecondary = 0xFF99F6E4.toInt(),
        ctaBg = 0xFFD9F99D.toInt(),
        ctaText = 0xFF081C21.toInt(),
        success = 0xFF34D399.toInt(),
        warning = 0xFFFCD34D.toInt(),
        danger = 0xFFFDA4AF.toInt(),
    )

    val DAYLIGHT = CockpitPalette(
        theme = CockpitVisualTheme.DAYLIGHT,
        isLight = true,
        bgTop = 0xFFE0F2FE.toInt(),
        bgBottom = 0xFFBAE6FD.toInt(),
        cardSurface = 0xBFFFFFFF.toInt(),
        cardElevated = 0xE6F8FAFC.toInt(),
        cardBorder = 0x330F172A,
        headerSurface = 0xCCFFFFFF.toInt(),
        accent = 0xFF0284C7.toInt(),
        accentSoft = 0x240284C7,
        textPrimary = 0xFF0F172A.toInt(),
        textSecondary = 0xFF475569.toInt(),
        ctaBg = 0xFFA3E635.toInt(),
        ctaText = 0xFF0F172A.toInt(),
        success = 0xFF059669.toInt(),
        warning = 0xFFD97706.toInt(),
        danger = 0xFFDC2626.toInt(),
    )

    fun paletteFor(visual: CockpitVisualTheme): CockpitPalette = when (visual) {
        CockpitVisualTheme.BLUEPRINT -> BLUEPRINT
        CockpitVisualTheme.COSMOS -> COSMOS
        CockpitVisualTheme.SUNSET -> SUNSET
        CockpitVisualTheme.AURORA -> AURORA
        CockpitVisualTheme.DAYLIGHT -> DAYLIGHT
    }

    fun resolveVisualTheme(
        setting: AppSettings.CockpitTheme,
        dayNight: AppSettings.DayNightMode,
        systemDark: Boolean,
        solarNight: Boolean?,
    ): CockpitVisualTheme = when (setting) {
        AppSettings.CockpitTheme.BLUEPRINT -> CockpitVisualTheme.BLUEPRINT
        AppSettings.CockpitTheme.COSMOS -> CockpitVisualTheme.COSMOS
        AppSettings.CockpitTheme.SUNSET -> CockpitVisualTheme.SUNSET
        AppSettings.CockpitTheme.AURORA -> CockpitVisualTheme.AURORA
        AppSettings.CockpitTheme.DAYLIGHT -> CockpitVisualTheme.DAYLIGHT
        AppSettings.CockpitTheme.AUTO -> {
            val isNight = when (dayNight) {
                AppSettings.DayNightMode.DAY -> false
                AppSettings.DayNightMode.NIGHT -> true
                AppSettings.DayNightMode.AUTO -> systemDark || (solarNight == true)
            }
            if (isNight) CockpitVisualTheme.BLUEPRINT else CockpitVisualTheme.DAYLIGHT
        }
    }

    fun resolvePalette(context: Context): CockpitPalette {
        val setting = AppSettings.cockpitTheme(context)
        val dayNight = AppSettings.dayNightMode(context)
        val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val systemDark = nightMask == Configuration.UI_MODE_NIGHT_YES
        val visual = resolveVisualTheme(setting, dayNight, systemDark, NightMode.current(context))
        return paletteFor(visual)
    }

    fun labelForSetting(context: Context, setting: AppSettings.CockpitTheme): String = when (setting) {
        AppSettings.CockpitTheme.AUTO -> context.getString(R.string.cockpit_theme_auto)
        AppSettings.CockpitTheme.BLUEPRINT -> context.getString(R.string.cockpit_theme_blueprint)
        AppSettings.CockpitTheme.COSMOS -> context.getString(R.string.cockpit_theme_cosmos)
        AppSettings.CockpitTheme.SUNSET -> context.getString(R.string.cockpit_theme_sunset)
        AppSettings.CockpitTheme.AURORA -> context.getString(R.string.cockpit_theme_aurora)
        AppSettings.CockpitTheme.DAYLIGHT -> context.getString(R.string.cockpit_theme_daylight)
    }
}

/**
 * Hardware-friendly vector Canvas backdrop drawn behind the Hero Car Card so every cockpit
 * theme scales cleanly to any car head-unit aspect ratio with zero bitmap memory overhead.
 */
class CockpitBackdropView(context: Context) : View(context) {

    var palette: CockpitPalette = CockpitThemes.BLUEPRINT
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Base sky/space gradient
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            palette.bgTop, palette.bgBottom,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        fillPaint.shader = null

        when (palette.theme) {
            CockpitVisualTheme.BLUEPRINT -> drawBlueprintScene(canvas, w, h)
            CockpitVisualTheme.COSMOS -> drawCosmosScene(canvas, w, h)
            CockpitVisualTheme.SUNSET -> drawSunsetScene(canvas, w, h)
            CockpitVisualTheme.AURORA -> drawAuroraScene(canvas, w, h)
            CockpitVisualTheme.DAYLIGHT -> drawDaylightScene(canvas, w, h)
        }
    }

    private fun drawBlueprintScene(canvas: Canvas, w: Float, h: Float) {
        val horizonY = h * 0.56f
        fillPaint.shader = RadialGradient(
            w * 0.5f, horizonY, w * 0.65f,
            Color.parseColor("#3838BDF8"), Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        fillPaint.shader = null

        strokePaint.color = Color.parseColor("#4D38BDF8")
        strokePaint.strokeWidth = 2f
        canvas.drawLine(0f, horizonY, w, horizonY, strokePaint)

        // Perspective grid floor
        strokePaint.color = Color.parseColor("#3038BDF8")
        strokePaint.strokeWidth = 1.5f
        val vanishX = w * 0.5f
        val rays = 10
        for (i in -rays..rays) {
            val bottomX = vanishX + (i.toFloat() / rays) * w * 1.15f
            canvas.drawLine(vanishX + i * w * 0.03f, horizonY, bottomX, h, strokePaint)
        }
        val rows = 6
        for (r in 1..rows) {
            val t = (r.toFloat() / rows)
            val y = horizonY + (t * t) * (h - horizonY)
            canvas.drawLine(0f, y, w, y, strokePaint)
        }
    }

    private fun drawCosmosScene(canvas: Canvas, w: Float, h: Float) {
        fillPaint.shader = RadialGradient(
            w * 0.72f, h * 0.28f, w * 0.5f,
            Color.parseColor("#44C4B5FD"), Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        fillPaint.shader = null

        // Stars
        fillPaint.color = Color.parseColor("#99EDE9FE")
        val starCoords = floatArrayOf(
            0.12f, 0.18f, 0.25f, 0.34f, 0.38f, 0.14f, 0.54f, 0.24f,
            0.86f, 0.16f, 0.90f, 0.42f, 0.18f, 0.52f, 0.44f, 0.44f,
        )
        for (i in starCoords.indices step 2) {
            canvas.drawCircle(w * starCoords[i], h * starCoords[i + 1], if (i % 4 == 0) 2.6f else 1.7f, fillPaint)
        }

        // Ringed planet top-right
        val px = w * 0.78f
        val py = h * 0.28f
        val pr = minOf(w, h) * 0.14f
        fillPaint.color = Color.parseColor("#668B5CF6")
        canvas.drawCircle(px, py, pr, fillPaint)

        strokePaint.color = Color.parseColor("#80DDD6FE")
        strokePaint.strokeWidth = 2.4f
        canvas.save()
        canvas.rotate(-18f, px, py)
        canvas.drawOval(px - pr * 1.85f, py - pr * 0.42f, px + pr * 1.85f, py + pr * 0.42f, strokePaint)
        canvas.restore()

        // Orbital horizon arc
        strokePaint.color = Color.parseColor("#33C4B5FD")
        strokePaint.strokeWidth = 2f
        canvas.drawCircle(w * 0.5f, h * 1.55f, h * 0.92f, strokePaint)
    }

    private fun drawSunsetScene(canvas: Canvas, w: Float, h: Float) {
        val sunX = w * 0.52f
        val sunY = h * 0.40f
        val sunR = minOf(w, h) * 0.22f
        fillPaint.shader = RadialGradient(
            sunX, sunY, sunR * 2.2f,
            Color.parseColor("#99FDBA74"), Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(sunX, sunY, sunR * 2.2f, fillPaint)
        fillPaint.shader = null

        fillPaint.color = Color.parseColor("#CCFB923C")
        canvas.drawCircle(sunX, sunY, sunR, fillPaint)

        // Back dune
        path.reset()
        path.moveTo(0f, h * 0.66f)
        path.quadTo(w * 0.30f, h * 0.54f, w * 0.62f, h * 0.65f)
        path.quadTo(w * 0.85f, h * 0.72f, w, h * 0.60f)
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        fillPaint.color = Color.parseColor("#999A3412")
        canvas.drawPath(path, fillPaint)

        // Front dune
        path.reset()
        path.moveTo(0f, h * 0.78f)
        path.quadTo(w * 0.42f, h * 0.68f, w, h * 0.80f)
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        fillPaint.color = Color.parseColor("#CC431407")
        canvas.drawPath(path, fillPaint)
    }

    private fun drawAuroraScene(canvas: Canvas, w: Float, h: Float) {
        // Soft aurora ribbons
        path.reset()
        path.moveTo(0f, h * 0.32f)
        path.cubicTo(w * 0.28f, h * 0.14f, w * 0.64f, h * 0.46f, w, h * 0.22f)
        path.lineTo(w, h * 0.48f)
        path.cubicTo(w * 0.62f, h * 0.62f, w * 0.30f, h * 0.32f, 0f, h * 0.50f)
        path.close()
        fillPaint.shader = LinearGradient(
            0f, h * 0.14f, w, h * 0.56f,
            Color.parseColor("#4434D399"), Color.parseColor("#3322D3EE"),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null

        // Silhouette forest ridge
        path.reset()
        path.moveTo(0f, h)
        path.lineTo(0f, h * 0.74f)
        val peaks = 14
        val step = w / peaks
        for (i in 0 until peaks) {
            val midX = i * step + step * 0.5f
            val peakH = h * (if (i % 2 == 0) 0.61f else 0.66f)
            path.lineTo(midX, peakH)
            path.lineTo((i + 1) * step, h * 0.74f)
        }
        path.lineTo(w, h)
        path.close()
        fillPaint.color = Color.parseColor("#CC051417")
        canvas.drawPath(path, fillPaint)
    }

    private fun drawDaylightScene(canvas: Canvas, w: Float, h: Float) {
        // Warm sun bokeh discs
        fillPaint.color = Color.parseColor("#55FFFFFF")
        canvas.drawCircle(w * 0.22f, h * 0.22f, minOf(w, h) * 0.16f, fillPaint)
        fillPaint.color = Color.parseColor("#44FEF08A")
        canvas.drawCircle(w * 0.76f, h * 0.26f, minOf(w, h) * 0.20f, fillPaint)
        fillPaint.color = Color.parseColor("#40FFFFFF")
        canvas.drawCircle(w * 0.64f, h * 0.36f, minOf(w, h) * 0.08f, fillPaint)

        // Rolling green hills
        path.reset()
        path.moveTo(0f, h * 0.68f)
        path.quadTo(w * 0.32f, h * 0.56f, w * 0.68f, h * 0.68f)
        path.quadTo(w * 0.86f, h * 0.73f, w, h * 0.64f)
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        fillPaint.color = Color.parseColor("#8886EFAC")
        canvas.drawPath(path, fillPaint)

        path.reset()
        path.moveTo(0f, h * 0.78f)
        path.quadTo(w * 0.45f, h * 0.68f, w, h * 0.78f)
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        fillPaint.color = Color.parseColor("#AA4ADE80")
        canvas.drawPath(path, fillPaint)
    }
}
