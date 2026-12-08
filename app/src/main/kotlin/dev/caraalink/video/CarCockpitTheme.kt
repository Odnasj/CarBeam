package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.ProgressBar
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.aa.NightMode
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitAccentStyle
import dev.caraalink.settings.CockpitAppearancePrefs
import dev.caraalink.settings.CockpitCornerStyle
import dev.caraalink.settings.CockpitDayNightOverride
import dev.caraalink.settings.CockpitGlassLevel
import dev.caraalink.settings.CockpitThemeId
import dev.caraalink.settings.CockpitWallpaperStyle
import dev.caraalink.ui.car3d.CarPaintColor

enum class CockpitVisualTheme(
    val themeId: CockpitThemeId,
    val settingsKey: AppSettings.CockpitTheme,
    val labelRes: Int,
) {
    CLARITY_LIGHT(CockpitThemeId.CLARITY_LIGHT, AppSettings.CockpitTheme.CLARITY_LIGHT, R.string.cockpit_theme_clarity_light),
    NORDIC_FROST(CockpitThemeId.NORDIC_FROST, AppSettings.CockpitTheme.CLARITY_LIGHT, R.string.cockpit_theme_nordic_frost),
    WARM_SAND(CockpitThemeId.WARM_SAND, AppSettings.CockpitTheme.CLARITY_LIGHT, R.string.cockpit_theme_warm_sand),
    DAYLIGHT_MINT(CockpitThemeId.DAYLIGHT_MINT, AppSettings.CockpitTheme.CLARITY_LIGHT, R.string.cockpit_theme_daylight_mint),

    OBSIDIAN_DARK(CockpitThemeId.OBSIDIAN_DARK, AppSettings.CockpitTheme.OBSIDIAN_DARK, R.string.cockpit_theme_obsidian_dark),
    COBALT_PRO(CockpitThemeId.COBALT_PRO, AppSettings.CockpitTheme.COBALT_PRO, R.string.cockpit_theme_cobalt_pro),
    CARBON_EMERALD_PRO(CockpitThemeId.CARBON_EMERALD, AppSettings.CockpitTheme.CARBON_EMERALD_PRO, R.string.cockpit_theme_carbon_emerald_pro),
    MIDNIGHT_CRIMSON(CockpitThemeId.MIDNIGHT_CRIMSON, AppSettings.CockpitTheme.OBSIDIAN_DARK, R.string.cockpit_theme_midnight_crimson),
    TITANIUM_MONO(CockpitThemeId.TITANIUM_MONO, AppSettings.CockpitTheme.OBSIDIAN_DARK, R.string.cockpit_theme_titanium_mono),
    ;

    fun stepped(delta: Int): CockpitVisualTheme {
        val list = entries
        val idx = ((ordinal + delta) % list.size + list.size) % list.size
        return list[idx]
    }

    companion object {
        fun fromThemeId(id: CockpitThemeId): CockpitVisualTheme =
            entries.firstOrNull { it.themeId == id } ?: OBSIDIAN_DARK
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
    val cornerStyle: CockpitCornerStyle = CockpitCornerStyle.ROUNDED,
    val glassLevel: CockpitGlassLevel = CockpitGlassLevel.FROSTED,
    val wallpaperStyle: CockpitWallpaperStyle = CockpitWallpaperStyle.STUDIO_HORIZON,
    val accentStyle: CockpitAccentStyle = CockpitAccentStyle.THEME_DEFAULT,
) {
    val cardCornerDp: Int get() = cornerStyle.cardRadiusDp
    val pillCornerDp: Int get() = cornerStyle.pillRadiusDp

    fun rippleColor(): Int =
        Color.argb(if (isLight) 36 else 56, Color.red(accent), Color.green(accent), Color.blue(accent))

    fun hairlineColor(): Int =
        if (isLight) Color.argb(145, Color.red(cardBorder), Color.green(cardBorder), Color.blue(cardBorder))
        else cardBorder

    fun recessedTrackColor(): Int =
        if (isLight) Color.argb(38, 15, 23, 42) else Color.argb(115, 4, 8, 18)

    fun glassCardDrawable(cornerRadiusPx: Float, elevated: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (elevated) cardElevated else cardSurface)
            setStroke(2, cardBorder)
            cornerRadius = cornerRadiusPx
        }

    fun nativeCardDrawable(
        context: Context,
        cornerRadiusPx: Float,
        elevated: Boolean = false,
        strokeColor: Int = cardBorder,
        strokeDp: Int = 1,
    ): Drawable {
        val strokePx = CockpitUiToolkit.dp(context, strokeDp).coerceAtLeast(1)
        val base = GradientDrawable().apply {
            setColor(if (elevated) cardElevated else cardSurface)
            setStroke(strokePx, strokeColor)
            cornerRadius = cornerRadiusPx
        }
        val specularTop = if (isLight) Color.argb(110, 255, 255, 255) else Color.argb(24, 255, 255, 255)
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(specularTop, Color.TRANSPARENT),
        ).apply {
            cornerRadius = cornerRadiusPx
        }
        return LayerDrawable(arrayOf(base, sheen)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, 0)
        }
    }

    fun interactiveSurfaceDrawable(
        context: Context,
        bgColor: Int,
        strokeColor: Int,
        cornerRadiusPx: Float,
        strokeDp: Int = 1,
        withSpecular: Boolean = true,
    ): Drawable {
        val strokePx = if (strokeDp <= 0) 0 else CockpitUiToolkit.dp(context, strokeDp).coerceAtLeast(1)
        val base = GradientDrawable().apply {
            setColor(bgColor)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
            cornerRadius = cornerRadiusPx
        }
        val content: Drawable = if (withSpecular) {
            val topHighlight = if (isLight) Color.argb(72, 255, 255, 255) else Color.argb(20, 255, 255, 255)
            val sheen = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(topHighlight, Color.TRANSPARENT),
            ).apply {
                cornerRadius = cornerRadiusPx
            }
            LayerDrawable(arrayOf(base, sheen))
        } else {
            base
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = cornerRadiusPx
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor()), content, mask)
    }

    fun primaryCtaDrawable(
        context: Context,
        cornerRadiusPx: Float,
        bgBase: Int = ctaBg,
    ): Drawable {
        val topTint = blendColor(bgBase, Color.WHITE, if (isLight) 0.16f else 0.12f)
        val bottomTint = blendColor(bgBase, Color.BLACK, 0.10f)
        val strokePx = CockpitUiToolkit.dp(context, 1).coerceAtLeast(1)
        val base = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(topTint, bgBase, bottomTint),
        ).apply {
            cornerRadius = cornerRadiusPx
            setStroke(strokePx, Color.argb(if (isLight) 50 else 75, 255, 255, 255))
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(if (isLight) 42 else 36, 255, 255, 255), Color.TRANSPARENT),
        ).apply {
            cornerRadius = cornerRadiusPx
        }
        val layered = LayerDrawable(arrayOf(base, sheen)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, 0)
        }
        val pressColor = Color.argb(72, Color.red(ctaText), Color.green(ctaText), Color.blue(ctaText))
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = cornerRadiusPx
        }
        return RippleDrawable(ColorStateList.valueOf(pressColor), layered, mask)
    }

    fun tonalIconButtonDrawable(
        context: Context,
        cornerRadiusPx: Float,
        active: Boolean = false,
        circular: Boolean = false,
    ): Drawable {
        val bg = when {
            active -> accentSoft
            isLight -> Color.argb(22, 15, 23, 42)
            else -> Color.argb(38, 255, 255, 255)
        }
        val stroke = if (active) accent else Color.argb(if (isLight) 38 else 32, Color.red(textSecondary), Color.green(textSecondary), Color.blue(textSecondary))
        val strokePx = CockpitUiToolkit.dp(context, 1).coerceAtLeast(1)
        val base = GradientDrawable().apply {
            if (circular) shape = GradientDrawable.OVAL else cornerRadius = cornerRadiusPx
            setColor(bg)
            setStroke(strokePx, stroke)
        }
        val mask = GradientDrawable().apply {
            if (circular) shape = GradientDrawable.OVAL else cornerRadius = cornerRadiusPx
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor()), base, mask)
    }

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val r = (Color.red(c1) * (1f - ratio) + Color.red(c2) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(c1) * (1f - ratio) + Color.green(c2) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(c1) * (1f - ratio) + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(c1), r, g, b)
    }

    fun recessedTrackDrawable(context: Context, cornerRadiusPx: Float): Drawable =
        GradientDrawable().apply {
            setColor(recessedTrackColor())
            setStroke(CockpitUiToolkit.dp(context, 1).coerceAtLeast(1), hairlineColor())
            cornerRadius = cornerRadiusPx
        }

    fun capsuleProgressDrawable(cornerRadiusPx: Float): Drawable {
        val bg = GradientDrawable().apply {
            setColor(recessedTrackColor())
            cornerRadius = cornerRadiusPx
        }
        val prog = GradientDrawable().apply {
            setColor(accent)
            cornerRadius = cornerRadiusPx
        }
        val clip = ClipDrawable(prog, Gravity.START, ClipDrawable.HORIZONTAL)
        return LayerDrawable(arrayOf(bg, clip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }
}

object CockpitUiToolkit {
    private val decelerate = DecelerateInterpolator()

    fun dp(context: Context, v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    fun dpF(context: Context, v: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics,
    )

    fun makeTabular(vararg views: TextView) {
        for (tv in views) {
            tv.fontFeatureSettings = "tnum"
        }
    }

    fun styleCapsuleProgressBar(bar: ProgressBar, palette: CockpitPalette, context: Context) {
        val radius = dpF(context, 4f)
        val currentProgress = bar.progress
        val currentMax = bar.max
        bar.progressDrawable = palette.capsuleProgressDrawable(radius)
        bar.max = currentMax
        bar.progress = currentProgress
    }

    fun applyCardDepth(view: View, context: Context, elevationDp: Int = 3) {
        view.clipToOutline = true
        view.outlineProvider = ViewOutlineProvider.BACKGROUND
        view.elevation = dpF(context, elevationDp.toFloat())
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachPressFeedback(view: View, pressScale: Float = 0.965f) {
        view.outlineProvider = ViewOutlineProvider.BACKGROUND
        val baseElevation = view.elevation
        view.setOnFocusChangeListener { v, hasFocus ->
            v.animate().cancel()
            v.animate()
                .scaleX(if (hasFocus) 1.03f else 1f)
                .scaleY(if (hasFocus) 1.03f else 1f)
                .setDuration(110L)
                .setInterpolator(decelerate)
                .start()
            v.elevation = if (hasFocus) maxOf(baseElevation + dpF(v.context, 4f), dpF(v.context, 6f)) else baseElevation
            v.foreground = if (hasFocus) {
                GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(v.context, 2).coerceAtLeast(2), 0xCC38BDF8.toInt())
                    cornerRadius = dpF(v.context, 16f)
                }
            } else {
                null
            }
        }
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(pressScale)
                        .scaleY(pressScale)
                        .alpha(0.92f)
                        .setDuration(85L)
                        .setInterpolator(decelerate)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    val restScale = if (v.hasFocus()) 1.03f else 1f
                    v.animate()
                        .scaleX(restScale)
                        .scaleY(restScale)
                        .alpha(1f)
                        .setDuration(140L)
                        .setInterpolator(decelerate)
                        .start()
                }
            }
            false
        }
    }

    fun animateViewReveal(view: View, slideDp: Float = 8f, durationMs: Long = 175L) {
        view.animate().cancel()
        view.alpha = 0.65f
        view.translationY = dpF(view.context, slideDp)
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(durationMs)
            .setInterpolator(decelerate)
            .start()
    }

    fun animateModalReveal(card: View, durationMs: Long = 180L) {
        card.animate().cancel()
        card.alpha = 0.5f
        card.scaleX = 0.95f
        card.scaleY = 0.95f
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(durationMs)
            .setInterpolator(decelerate)
            .start()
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

    val NORDIC_FROST = CockpitPalette(
        theme = CockpitVisualTheme.NORDIC_FROST,
        isLight = true,
        bgTop = 0xFFEEF5F9.toInt(),
        bgBottom = 0xFFDDE8F0.toInt(),
        cardSurface = 0xF2F8FCFF.toInt(),
        cardElevated = 0xFFFFFFFF.toInt(),
        cardBorder = 0xFFBFD3E2.toInt(),
        headerSurface = 0xF7F9FCFF.toInt(),
        accent = 0xFF0284C7.toInt(),
        accentSoft = 0x220284C7,
        textPrimary = 0xFF0B1F33.toInt(),
        textSecondary = 0xFF4A647B.toInt(),
        ctaBg = 0xFF0284C7.toInt(),
        ctaText = 0xFFFFFFFF.toInt(),
        success = 0xFF0D9488.toInt(),
        warning = 0xFFD97706.toInt(),
        danger = 0xFFE11D48.toInt(),
        roadAsphalt = 0xFFCFE0EC.toInt(),
        roadShoulder = 0xFF5D7A93.toInt(),
        roadLaneDash = 0xFF0284C7.toInt(),
        roadGlow = 0x2E0284C7,
    )

    val WARM_SAND = CockpitPalette(
        theme = CockpitVisualTheme.WARM_SAND,
        isLight = true,
        bgTop = 0xFFFBF7F0.toInt(),
        bgBottom = 0xFFF0E7D8.toInt(),
        cardSurface = 0xF5FFFDF9.toInt(),
        cardElevated = 0xFFFFFFFF.toInt(),
        cardBorder = 0xFFDFD3BF.toInt(),
        headerSurface = 0xFAFFFDF9.toInt(),
        accent = 0xFFB45309.toInt(),
        accentSoft = 0x24B45309,
        textPrimary = 0xFF23180D.toInt(),
        textSecondary = 0xFF6B5843.toInt(),
        ctaBg = 0xFF23180D.toInt(),
        ctaText = 0xFFFFFBF2.toInt(),
        success = 0xFF15803D.toInt(),
        warning = 0xFFD97706.toInt(),
        danger = 0xFFDC2626.toInt(),
        roadAsphalt = 0xFFE4DAC8.toInt(),
        roadShoulder = 0xFF836F58.toInt(),
        roadLaneDash = 0xFFB45309.toInt(),
        roadGlow = 0x2EB45309,
    )

    val DAYLIGHT_MINT = CockpitPalette(
        theme = CockpitVisualTheme.DAYLIGHT_MINT,
        isLight = true,
        bgTop = 0xFFF0FAF6.toInt(),
        bgBottom = 0xFFDCEEE7.toInt(),
        cardSurface = 0xF5F9FFFC.toInt(),
        cardElevated = 0xFFFFFFFF.toInt(),
        cardBorder = 0xFFBBDCD0.toInt(),
        headerSurface = 0xFAF9FFFC.toInt(),
        accent = 0xFF059669.toInt(),
        accentSoft = 0x22059669,
        textPrimary = 0xFF08261C.toInt(),
        textSecondary = 0xFF3E6357.toInt(),
        ctaBg = 0xFF065F46.toInt(),
        ctaText = 0xFFFFFFFF.toInt(),
        success = 0xFF059669.toInt(),
        warning = 0xFFD97706.toInt(),
        danger = 0xFFDC2626.toInt(),
        roadAsphalt = 0xFFCDE3DA.toInt(),
        roadShoulder = 0xFF4B7566.toInt(),
        roadLaneDash = 0xFF059669.toInt(),
        roadGlow = 0x2B059669,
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

    val MIDNIGHT_CRIMSON = CockpitPalette(
        theme = CockpitVisualTheme.MIDNIGHT_CRIMSON,
        isLight = false,
        bgTop = 0xFF181014.toInt(),
        bgBottom = 0xFF0B0709.toInt(),
        cardSurface = 0xF023151B.toInt(),
        cardElevated = 0xFF2E1B23.toInt(),
        cardBorder = 0x3DF97316,
        headerSurface = 0xF01C1116.toInt(),
        accent = 0xFFFB7185.toInt(),
        accentSoft = 0x2EFB7185,
        textPrimary = 0xFFFFF5F6.toInt(),
        textSecondary = 0xFFD4AEB7.toInt(),
        ctaBg = 0xFFFB7185.toInt(),
        ctaText = 0xFF1F060B.toInt(),
        success = 0xFF34D399.toInt(),
        warning = 0xFFFBBF24.toInt(),
        danger = 0xFFFF5A5F.toInt(),
        roadAsphalt = 0xFF130B0F.toInt(),
        roadShoulder = 0x70FB7185,
        roadLaneDash = 0xE6FFE4E6.toInt(),
        roadGlow = 0x3DFB7185,
    )

    val TITANIUM_MONO = CockpitPalette(
        theme = CockpitVisualTheme.TITANIUM_MONO,
        isLight = false,
        bgTop = 0xFF121316.toInt(),
        bgBottom = 0xFF050507.toInt(),
        cardSurface = 0xF21B1D22.toInt(),
        cardElevated = 0xFF25282F.toInt(),
        cardBorder = 0x33E2E8F0,
        headerSurface = 0xF216181C.toInt(),
        accent = 0xFFEAB308.toInt(),
        accentSoft = 0x26EAB308,
        textPrimary = 0xFFF8FAFC.toInt(),
        textSecondary = 0xFF9CA3AF.toInt(),
        ctaBg = 0xFFF8FAFC.toInt(),
        ctaText = 0xFF090A0D.toInt(),
        success = 0xFF4ADE80.toInt(),
        warning = 0xFFFACC15.toInt(),
        danger = 0xFFF87171.toInt(),
        roadAsphalt = 0xFF0C0D10.toInt(),
        roadShoulder = 0x66CBD5E1,
        roadLaneDash = 0xD9F8FAFC.toInt(),
        roadGlow = 0x33EAB308,
    )

    fun paletteFor(visual: CockpitVisualTheme): CockpitPalette = when (visual) {
        CockpitVisualTheme.CLARITY_LIGHT -> CLARITY_LIGHT
        CockpitVisualTheme.NORDIC_FROST -> NORDIC_FROST
        CockpitVisualTheme.WARM_SAND -> WARM_SAND
        CockpitVisualTheme.DAYLIGHT_MINT -> DAYLIGHT_MINT
        CockpitVisualTheme.OBSIDIAN_DARK -> OBSIDIAN_DARK
        CockpitVisualTheme.COBALT_PRO -> COBALT_PRO
        CockpitVisualTheme.CARBON_EMERALD_PRO -> CARBON_EMERALD_PRO
        CockpitVisualTheme.MIDNIGHT_CRIMSON -> MIDNIGHT_CRIMSON
        CockpitVisualTheme.TITANIUM_MONO -> TITANIUM_MONO
    }

    fun paletteForId(themeId: CockpitThemeId): CockpitPalette =
        paletteFor(CockpitVisualTheme.fromThemeId(themeId))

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

    fun resolvePalette(
        prefs: CockpitAppearancePrefs,
        systemDark: Boolean,
        solarNight: Boolean?,
        carPaintArgb: Int? = null,
    ): CockpitPalette {
        val isNight = when (prefs.dayNightOverride) {
            CockpitDayNightOverride.DAY -> false
            CockpitDayNightOverride.NIGHT -> true
            CockpitDayNightOverride.AUTO -> systemDark || (solarNight == true)
        }
        val base = paletteForId(prefs.resolveThemeId(isNight))
        return applyModifiers(
            base = base,
            accentStyle = prefs.accentOverride,
            glassLevel = prefs.glassLevel,
            cornerStyle = prefs.cornerStyle,
            wallpaperStyle = prefs.wallpaperStyle,
            carPaintArgb = carPaintArgb,
        )
    }

    fun applyModifiers(
        base: CockpitPalette,
        accentStyle: CockpitAccentStyle,
        glassLevel: CockpitGlassLevel,
        cornerStyle: CockpitCornerStyle,
        wallpaperStyle: CockpitWallpaperStyle,
        carPaintArgb: Int? = null,
    ): CockpitPalette {
        val effectiveAccent = when (accentStyle) {
            CockpitAccentStyle.THEME_DEFAULT -> base.accent
            CockpitAccentStyle.CAR_PAINT -> normalizeAccentForContrast(carPaintArgb ?: base.accent, base.isLight)
            else -> normalizeAccentForContrast(accentStyle.swatchArgb, base.isLight)
        }
        val effectiveAccentSoft = withAlpha(effectiveAccent, if (base.isLight) 34 else 46)
        val effectiveRoadGlow = withAlpha(effectiveAccent, if (base.isLight) 48 else 64)
        val effectiveRoadLane = withAlpha(effectiveAccent, 224)

        val surfAlpha = glassLevel.surfaceAlpha
        val elevAlpha = glassLevel.elevatedAlpha
        val headAlpha = (surfAlpha + 14).coerceAtMost(250)

        val effectiveCtaBg = if (accentStyle == CockpitAccentStyle.THEME_DEFAULT) base.ctaBg else effectiveAccent
        val effectiveCtaText = if (accentStyle == CockpitAccentStyle.THEME_DEFAULT) {
            base.ctaText
        } else {
            contrastingForeground(effectiveCtaBg)
        }

        return base.copy(
            cardSurface = withAlpha(base.cardSurface, surfAlpha),
            cardElevated = withAlpha(base.cardElevated, elevAlpha),
            headerSurface = withAlpha(base.headerSurface, headAlpha),
            accent = effectiveAccent,
            accentSoft = effectiveAccentSoft,
            ctaBg = effectiveCtaBg,
            ctaText = effectiveCtaText,
            roadGlow = effectiveRoadGlow,
            roadLaneDash = effectiveRoadLane,
            cornerStyle = cornerStyle,
            glassLevel = glassLevel,
            wallpaperStyle = wallpaperStyle,
            accentStyle = accentStyle,
        )
    }

    fun resolvePalette(context: Context): CockpitPalette {
        val appearance = CockpitAppearancePrefs.load(context)
        val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val systemDark = nightMask == Configuration.UI_MODE_NIGHT_YES
        val carPaint = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context)).argb
        return resolvePalette(
            prefs = appearance,
            systemDark = systemDark,
            solarNight = NightMode.current(context),
            carPaintArgb = carPaint,
        )
    }

    fun labelForSetting(context: Context, setting: AppSettings.CockpitTheme): String = when (setting) {
        AppSettings.CockpitTheme.AUTO -> context.getString(R.string.cockpit_theme_auto)
        AppSettings.CockpitTheme.CLARITY_LIGHT -> context.getString(R.string.cockpit_theme_clarity_light)
        AppSettings.CockpitTheme.OBSIDIAN_DARK -> context.getString(R.string.cockpit_theme_obsidian_dark)
        AppSettings.CockpitTheme.COBALT_PRO -> context.getString(R.string.cockpit_theme_cobalt_pro)
        AppSettings.CockpitTheme.CARBON_EMERALD_PRO -> context.getString(R.string.cockpit_theme_carbon_emerald_pro)
    }

    private fun normalizeAccentForContrast(color: Int, isLightSurface: Boolean): Int {
        val hsl = FloatArray(3)
        colorToHsl(color, hsl)
        // Guarantee vivid automotive readability on light vs dark backgrounds even if car paint is White/Black
        if (hsl[1] < 0.12f) {
            hsl[0] = 212f
            hsl[1] = 0.65f
        }
        hsl[2] = if (isLightSurface) hsl[2].coerceIn(0.28f, 0.44f) else hsl[2].coerceIn(0.56f, 0.72f)
        return hslToColor(hsl)
    }

    private fun contrastingForeground(bg: Int): Int {
        val luma = (0.299 * argbRed(bg) + 0.587 * argbGreen(bg) + 0.114 * argbBlue(bg)) / 255.0
        return if (luma > 0.60) 0xFF090E1A.toInt() else 0xFFFFFFFF.toInt()
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        ((alpha.coerceIn(0, 255)) shl 24) or (color and 0x00FFFFFF)

    private fun argbRed(color: Int): Int = (color ushr 16) and 0xFF
    private fun argbGreen(color: Int): Int = (color ushr 8) and 0xFF
    private fun argbBlue(color: Int): Int = color and 0xFF
    private fun argbColor(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun colorToHsl(color: Int, hsl: FloatArray) {
        val r = argbRed(color) / 255f
        val g = argbGreen(color) / 255f
        val b = argbBlue(color) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        val l = (max + min) / 2f
        val s = if (d == 0f) 0f else d / (1f - kotlin.math.abs(2f * l - 1f))
        val h = when {
            d == 0f -> 0f
            max == r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
            max == g -> ((b - r) / d + 2f) * 60f
            else -> ((r - g) / d + 4f) * 60f
        }
        hsl[0] = h
        hsl[1] = s
        hsl[2] = l
    }

    private fun hslToColor(hsl: FloatArray): Int {
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]
        val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
        val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return argbColor(
            ((r1 + m) * 255f).toInt(),
            ((g1 + m) * 255f).toInt(),
            ((b1 + m) * 255f).toInt(),
        )
    }
}

/**
 * Adaptive EV/Automotive backdrop canvas behind Dock/Cluster shells and the Hero 360° studio:
 * renders the active [CockpitWallpaperStyle] with ambient accent glow and clean depth separation.
 */
class CockpitBackdropView(context: Context) : View(context) {

    var palette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var studioHorizonLine: Boolean = true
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
        fillPaint.shader = null

        when (palette.wallpaperStyle) {
            CockpitWallpaperStyle.STUDIO_HORIZON -> {
                val floorY = h * 0.68f
                fillPaint.shader = RadialGradient(
                    w * 0.5f, floorY, w * 0.62f,
                    palette.roadGlow, Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, fillPaint)
                fillPaint.shader = null

                if (studioHorizonLine) {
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

            CockpitWallpaperStyle.MESH_AURORA -> {
                val glow1 = Color.argb(
                    if (palette.isLight) 75 else 95,
                    Color.red(palette.accent),
                    Color.green(palette.accent),
                    Color.blue(palette.accent),
                )
                val glow2 = Color.argb(
                    if (palette.isLight) 48 else 65,
                    Color.red(palette.success),
                    Color.green(palette.success),
                    Color.blue(palette.success),
                )
                fillPaint.shader = RadialGradient(
                    w * 0.18f, h * 0.22f, maxOf(w, h) * 0.55f,
                    glow1, Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, fillPaint)

                fillPaint.shader = RadialGradient(
                    w * 0.84f, h * 0.78f, maxOf(w, h) * 0.58f,
                    glow2, Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, fillPaint)
                fillPaint.shader = null
            }

            CockpitWallpaperStyle.CARBON_GRID -> {
                val step = maxOf(28f, w * 0.038f)
                strokePaint.color = Color.argb(
                    if (palette.isLight) 24 else 28,
                    Color.red(palette.accent),
                    Color.green(palette.accent),
                    Color.blue(palette.accent),
                )
                strokePaint.strokeWidth = 1f
                var x = step
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, strokePaint)
                    x += step
                }
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, strokePaint)
                    y += step
                }
                fillPaint.shader = RadialGradient(
                    w * 0.5f, h * 0.35f, w * 0.65f,
                    palette.roadGlow, Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, fillPaint)
                fillPaint.shader = null
            }

            CockpitWallpaperStyle.MINIMAL_SOLID -> {
                // Deliberately clean solid gradient with ultra-subtle accent zenith glow
                fillPaint.shader = RadialGradient(
                    w * 0.5f, 0f, w * 0.75f,
                    Color.argb(if (palette.isLight) 18 else 28, Color.red(palette.accent), Color.green(palette.accent), Color.blue(palette.accent)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, fillPaint)
                fillPaint.shader = null
            }
        }
    }
}
