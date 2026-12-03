package dev.caraalink.video

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.View
import dev.caraalink.R
import dev.caraalink.aa.NightMode
import dev.caraalink.settings.AppSettings

enum class CockpitVisualTheme(
    val settingsKey: AppSettings.CockpitTheme,
    val labelRes: Int,
) {
    CLARITY_LIGHT(AppSettings.CockpitTheme.CLARITY_LIGHT, R.string.cockpit_theme_clarity_light),
    OBSIDIAN_DARK(AppSettings.CockpitTheme.OBSIDIAN_DARK, R.string.cockpit_theme_obsidian_dark),
    COBALT_PRO(AppSettings.CockpitTheme.COBALT_PRO, R.string.cockpit_theme_cobalt_pro),
    CARBON_EMERALD_PRO(AppSettings.CockpitTheme.CARBON_EMERALD_PRO, R.string.cockpit_theme_carbon_emerald_pro),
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
    val roadAsphalt: Int,
    val roadShoulder: Int,
    val roadLaneDash: Int,
    val roadGlow: Int,
) {
    fun glassCardDrawable(cornerRadiusPx: Float, elevated: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (elevated) cardElevated else cardSurface)
            setStroke(2, cardBorder)
            cornerRadius = cornerRadiusPx
        }
}

object CockpitThemes {

    val CLARITY_LIGHT = CockpitPalette(
        theme = CockpitVisualTheme.CLARITY_LIGHT,
        isLight = true,
        bgTop = 0xFFF4F7FB.toInt(),
        bgBottom = 0xFFE6EDF5.toInt(),
        cardSurface = 0xF7FFFFFF.toInt(),
        cardElevated = 0xFFFFFFFF.toInt(),
        cardBorder = 0xFFCBD5E1.toInt(),
        headerSurface = 0xFAFFFFFF.toInt(),
        accent = 0xFF1D4ED8.toInt(),
        accentSoft = 0x1F1D4ED8,
        textPrimary = 0xFF0F172A.toInt(),
        textSecondary = 0xFF475569.toInt(),
        ctaBg = 0xFF0F172A.toInt(),
        ctaText = 0xFFFFFFFF.toInt(),
        success = 0xFF059669.toInt(),
        warning = 0xFFD97706.toInt(),
        danger = 0xFFDC2626.toInt(),
        roadAsphalt = 0xFFDCE4EF.toInt(),
        roadShoulder = 0xFF64748B.toInt(),
        roadLaneDash = 0xFF1D4ED8.toInt(),
        roadGlow = 0x2E1D4ED8,
    )

    val OBSIDIAN_DARK = CockpitPalette(
        theme = CockpitVisualTheme.OBSIDIAN_DARK,
        isLight = false,
        bgTop = 0xFF0B1120.toInt(),
        bgBottom = 0xFF050811.toInt(),
        cardSurface = 0xF2121B2E.toInt(),
        cardElevated = 0xFF1A2640.toInt(),
        cardBorder = 0x29FFFFFF,
        headerSurface = 0xF20F172A.toInt(),
        accent = 0xFF38BDF8.toInt(),
        accentSoft = 0x2638BDF8,
        textPrimary = 0xFFF8FAFC.toInt(),
        textSecondary = 0xFF94A3B8.toInt(),
        ctaBg = 0xFFF8FAFC.toInt(),
        ctaText = 0xFF090E1A.toInt(),
        success = 0xFF34D399.toInt(),
        warning = 0xFFFBBF24.toInt(),
        danger = 0xFFF87171.toInt(),
        roadAsphalt = 0xFF0D1526.toInt(),
        roadShoulder = 0x7394A3B8,
        roadLaneDash = 0xD938BDF8.toInt(),
        roadGlow = 0x3838BDF8,
    )

    val COBALT_PRO = CockpitPalette(
        theme = CockpitVisualTheme.COBALT_PRO,
        isLight = false,
        bgTop = 0xFF11233E.toInt(),
        bgBottom = 0xFF081322.toInt(),
        cardSurface = 0xF0172D4B.toInt(),
        cardElevated = 0xFF1E385C.toInt(),
        cardBorder = 0x3D60A5FA,
        headerSurface = 0xF0132641.toInt(),
        accent = 0xFF60A5FA.toInt(),
        accentSoft = 0x2E60A5FA,
        textPrimary = 0xFFF8FAFC.toInt(),
        textSecondary = 0xFFBDD4F0.toInt(),
        ctaBg = 0xFF60A5FA.toInt(),
        ctaText = 0xFF061326.toInt(),
        success = 0xFF34D399.toInt(),
        warning = 0xFFFBBF24.toInt(),
        danger = 0xFFF87171.toInt(),
        roadAsphalt = 0xFF0A182B.toInt(),
        roadShoulder = 0x7560A5FA,
        roadLaneDash = 0xE6E0F2FE.toInt(),
        roadGlow = 0x4260A5FA,
    )

    val CARBON_EMERALD_PRO = CockpitPalette(
        theme = CockpitVisualTheme.CARBON_EMERALD_PRO,
        isLight = false,
        bgTop = 0xFF0E1618.toInt(),
        bgBottom = 0xFF060B0C.toInt(),
        cardSurface = 0xF0152124.toInt(),
        cardElevated = 0xFF1C2C30.toInt(),
        cardBorder = 0x3834D399,
        headerSurface = 0xF0111B1E.toInt(),
        accent = 0xFF34D399.toInt(),
        accentSoft = 0x2B34D399,
        textPrimary = 0xFFF0FDF8.toInt(),
        textSecondary = 0xFFA2C7BC.toInt(),
        ctaBg = 0xFF34D399.toInt(),
        ctaText = 0xFF041A13.toInt(),
        success = 0xFF34D399.toInt(),
        warning = 0xFFFBBF24.toInt(),
        danger = 0xFFF87171.toInt(),
        roadAsphalt = 0xFF091214.toInt(),
        roadShoulder = 0x7034D399,
        roadLaneDash = 0xE6D1FAE5.toInt(),
        roadGlow = 0x3B34D399,
    )

    fun paletteFor(visual: CockpitVisualTheme): CockpitPalette = when (visual) {
        CockpitVisualTheme.CLARITY_LIGHT -> CLARITY_LIGHT
        CockpitVisualTheme.OBSIDIAN_DARK -> OBSIDIAN_DARK
        CockpitVisualTheme.COBALT_PRO -> COBALT_PRO
        CockpitVisualTheme.CARBON_EMERALD_PRO -> CARBON_EMERALD_PRO
    }

    fun resolveVisualTheme(
        setting: AppSettings.CockpitTheme,
        dayNight: AppSettings.DayNightMode,
        systemDark: Boolean,
        solarNight: Boolean?,
    ): CockpitVisualTheme = when (setting) {
        AppSettings.CockpitTheme.CLARITY_LIGHT -> CockpitVisualTheme.CLARITY_LIGHT
        AppSettings.CockpitTheme.OBSIDIAN_DARK -> CockpitVisualTheme.OBSIDIAN_DARK
        AppSettings.CockpitTheme.COBALT_PRO -> CockpitVisualTheme.COBALT_PRO
        AppSettings.CockpitTheme.CARBON_EMERALD_PRO -> CockpitVisualTheme.CARBON_EMERALD_PRO
        AppSettings.CockpitTheme.AUTO -> {
            val isNight = when (dayNight) {
                AppSettings.DayNightMode.DAY -> false
                AppSettings.DayNightMode.NIGHT -> true
                AppSettings.DayNightMode.AUTO -> systemDark || (solarNight == true)
            }
            if (isNight) CockpitVisualTheme.OBSIDIAN_DARK else CockpitVisualTheme.CLARITY_LIGHT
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
        AppSettings.CockpitTheme.CLARITY_LIGHT -> context.getString(R.string.cockpit_theme_clarity_light)
        AppSettings.CockpitTheme.OBSIDIAN_DARK -> context.getString(R.string.cockpit_theme_obsidian_dark)
        AppSettings.CockpitTheme.COBALT_PRO -> context.getString(R.string.cockpit_theme_cobalt_pro)
        AppSettings.CockpitTheme.CARBON_EMERALD_PRO -> context.getString(R.string.cockpit_theme_carbon_emerald_pro)
    }
}

/**
 * Clean EV studio backdrop behind the Hero 360° Vehicle showcase—subtle overhead radial glow
 * and sleek horizon floor reflection without cartoon planets, hills, or glare.
 */
class CockpitBackdropView(context: Context) : View(context) {

    var palette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Base studio vertical gradient
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            palette.bgTop, palette.bgBottom,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)

        // Subtle overhead/floor automotive spotlight
        val floorY = h * 0.68f
        fillPaint.shader = RadialGradient(
            w * 0.5f, floorY, w * 0.62f,
            palette.roadGlow, Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        fillPaint.shader = null

        // Clean horizon hairline & subtle floor gradient
        strokePaint.color = palette.cardBorder
        strokePaint.strokeWidth = 1.5f
        canvas.drawLine(w * 0.06f, floorY, w * 0.94f, floorY, strokePaint)

        fillPaint.shader = LinearGradient(
            0f, floorY, 0f, h,
            palette.accentSoft, Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, floorY, w, h, fillPaint)
        fillPaint.shader = null
    }
}
