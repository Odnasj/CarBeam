package dev.caraalink.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import dev.caraalink.R
import dev.caraalink.aa.NightMode
import dev.caraalink.settings.AppSettings

/**
 * Display font family backed by bundled `res/font/outfit.ttf`.
 * Used for large automotive metrics, digital clock, speed readouts, and primary titles.
 */
val OutfitFontFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Normal),
    Font(R.font.outfit, FontWeight.Medium),
    Font(R.font.outfit, FontWeight.SemiBold),
    Font(R.font.outfit, FontWeight.Bold),
    Font(R.font.outfit, FontWeight.ExtraBold),
)

/**
 * Body font family backed by bundled `res/font/plus_jakarta_sans.ttf`.
 * Used for descriptive copy, status labels, list rows, and secondary controls.
 */
val PlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
)

/** Compatibility aliases for existing call sites. */
val DisplayFontFamily: FontFamily = OutfitFontFamily
val BodyFontFamily: FontFamily = PlusJakartaSansFontFamily

/**
 * Semantic CarBeam automotive color tokens (gradients, Bento card surfaces, subtle borders,
 * and semantic status alerts) shared across both Mobile Day and Car Display Night modes.
 */
@Immutable
data class CarBeamColors(
    val isDark: Boolean,
    val heroGradientTop: Color,
    val heroGradientMid: Color,
    val canvas: Color,
    val heroContent: Color,
    val heroContentMuted: Color,
    val cardSurface: Color,
    val cardElevated: Color,
    val cardBorder: Color,
    val pillSurface: Color,
    val pillBorder: Color,
    val quickActionSurface: Color,
    val quickActionShadow: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentSoft: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val scrimBadge: Color,
    val scrimOverlay: Color,
) {
    /** Top atmospheric header gradient fading smoothly into the main canvas. */
    val heroVerticalBrush: Brush
        get() = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to heroGradientTop,
                0.52f to heroGradientMid,
                1.0f to canvas,
            ),
        )
}

/** Mobile / Day EV light tokens: crisp deep-navy-slate hero fading smoothly to clean alabaster and white Bento cards. */
val CarBeamLightColors = CarBeamColors(
    isDark = false,
    heroGradientTop = Color(0xFF1E3A5F),
    heroGradientMid = Color(0xFF476C92),
    canvas = Color(0xFFF3F6FA),
    heroContent = Color(0xFFFFFFFF),
    heroContentMuted = Color(0xFFDCE7F3),
    cardSurface = Color(0xFFFFFFFF),
    cardElevated = Color(0xFFFFFFFF),
    cardBorder = Color(0xFFD5DFEB),
    pillSurface = Color(0xFFFFFFFF),
    pillBorder = Color(0xFFD5DFEB),
    quickActionSurface = Color(0xFFFFFFFF),
    quickActionShadow = Color(0x1C0F172A),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    accent = Color(0xFF1D4ED8),
    accentSoft = Color(0xFFDBEAFE),
    success = Color(0xFF059669),
    successContainer = Color(0xFFD1FAE5),
    warning = Color(0xFFD97706),
    onWarning = Color(0xFF1F1300),
    warningContainer = Color(0xFFFEF3C7),
    danger = Color(0xFFDC2626),
    dangerContainer = Color(0xFFFEE2E2),
    info = Color(0xFF1D4ED8),
    infoContainer = Color(0xFFDBEAFE),
    scrimBadge = Color(0xB80F172A),
    scrimOverlay = Color(0xF504060D),
)

/** Car Display / Night automotive dark tokens: deep Obsidian canvas, dark Bento surfaces, cyan-blue highlight & crisp hairline borders. */
val CarBeamDarkColors = CarBeamColors(
    isDark = true,
    heroGradientTop = Color(0xFF13223D),
    heroGradientMid = Color(0xFF0D172B),
    canvas = Color(0xFF080E1B),
    heroContent = Color(0xFFF8FAFC),
    heroContentMuted = Color(0xFF94A3B8),
    cardSurface = Color(0xFF121C30),
    cardElevated = Color(0xFF1A2742),
    cardBorder = Color.White.copy(alpha = 0.11f),
    pillSurface = Color(0xFF121C30),
    pillBorder = Color.White.copy(alpha = 0.14f),
    quickActionSurface = Color(0xFF1A2742),
    quickActionShadow = Color(0x73000000),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFF94A3B8),
    accent = Color(0xFF38BDF8),
    accentSoft = Color(0xFF15344D),
    success = Color(0xFF34D399),
    successContainer = Color(0xFF064E3B),
    warning = Color(0xFFFBBF24),
    onWarning = Color(0xFF1F1300),
    warningContainer = Color(0xFF451A03),
    danger = Color(0xFFF87171),
    dangerContainer = Color(0xFF450A0A),
    info = Color(0xFF38BDF8),
    infoContainer = Color(0xFF15344D),
    scrimBadge = Color(0xC2090E1A),
    scrimOverlay = Color(0xF504060D),
)

/** Material 3 Light ColorScheme for CarBeam Mobile (EV Day aesthetic). */
val CarBeamLightScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF1E3A5F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0ECF5),
    onSecondaryContainer = Color(0xFF163245),
    tertiary = Color(0xFF476C92),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE6EFF7),
    onTertiaryContainer = Color(0xFF1E3A52),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = Color(0xFFF3F6FA),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1F5F9),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = Color(0xFFD5DFEB),
    outlineVariant = Color(0xFFCBD5E1),
)

/** Material 3 Dark ColorScheme for CarBeam Car Display (Obsidian infotainment aesthetic). */
val CarBeamDarkScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF051B2C),
    primaryContainer = Color(0xFF15344D),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF07152E),
    secondaryContainer = Color(0xFF1D3557),
    onSecondaryContainer = Color(0xFFDBEAFE),
    tertiary = Color(0xFF34D399),
    onTertiary = Color(0xFF052E1E),
    tertiaryContainer = Color(0xFF064E3B),
    onTertiaryContainer = Color(0xFFD1FAE5),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
    background = Color(0xFF080E1B),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF121C30),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1A2742),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = Color(0xFF050811),
    surfaceContainerLow = Color(0xFF0B1120),
    surfaceContainer = Color(0xFF121C30),
    surfaceContainerHigh = Color(0xFF1A2742),
    surfaceContainerHighest = Color(0xFF243352),
    outline = Color.White.copy(alpha = 0.11f),
    outlineVariant = Color.White.copy(alpha = 0.18f),
)

val CarBeamTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 52.sp,
        lineHeight = 58.sp,
        letterSpacing = (-1.0).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.5).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp,
    ),
)

val CarBeamShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val LocalCarBeamColors = staticCompositionLocalOf { CarBeamLightColors }

object CarBeamThemeTokens {
    val colors: CarBeamColors
        @Composable
        @ReadOnlyComposable
        get() = LocalCarBeamColors.current
}

/**
 * Controls which surface theme [CarBeamTheme] applies:
 * - [PHONE_LIGHT]: EV daylight companion scheme ([CarBeamLightScheme]).
 * - [CAR_DARK]: Automotive dark infotainment scheme ([CarBeamDarkScheme]).
 * - [AUTO_NIGHT_MODE]: Resolves dynamically using [NightMode.current].
 */
enum class CarBeamSurfaceMode {
    PHONE_LIGHT,
    CAR_DARK,
    AUTO_NIGHT_MODE,
}

fun AppSettings.DayNightMode.toSurfaceMode(): CarBeamSurfaceMode = when (this) {
    AppSettings.DayNightMode.AUTO -> CarBeamSurfaceMode.AUTO_NIGHT_MODE
    AppSettings.DayNightMode.DAY -> CarBeamSurfaceMode.PHONE_LIGHT
    AppSettings.DayNightMode.NIGHT -> CarBeamSurfaceMode.CAR_DARK
}

/** Observes `day_night_mode` in SharedPreferences and immediately emits updated [CarBeamSurfaceMode]. */
@Composable
fun rememberAppSurfaceMode(
    context: Context = LocalContext.current,
): CarBeamSurfaceMode {
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var mode by remember(prefs) { mutableStateOf(AppSettings.dayNightMode(context)) }
    DisposableEffect(prefs, context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "day_night_mode") {
                mode = AppSettings.dayNightMode(context)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        mode = AppSettings.dayNightMode(context)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return mode.toSurfaceMode()
}

/** Resolves whether dark mode should be active for the given [surfaceMode], respecting system dark mode and [NightMode]. */
@Composable
fun rememberCarBeamDarkTheme(
    surfaceMode: CarBeamSurfaceMode,
    context: Context = LocalContext.current,
): Boolean {
    val systemDark = isSystemInDarkTheme()
    return remember(surfaceMode, systemDark, context) {
        when (surfaceMode) {
            CarBeamSurfaceMode.PHONE_LIGHT -> false
            CarBeamSurfaceMode.CAR_DARK -> true
            CarBeamSurfaceMode.AUTO_NIGHT_MODE -> systemDark || (NightMode.current(context) == true)
        }
    }
}

@Composable
fun CarBeamTheme(
    surfaceMode: CarBeamSurfaceMode = CarBeamSurfaceMode.PHONE_LIGHT,
    content: @Composable () -> Unit,
) {
    val useDark = rememberCarBeamDarkTheme(surfaceMode)
    val colorScheme = if (useDark) CarBeamDarkScheme else CarBeamLightScheme
    val extendedColors = if (useDark) CarBeamDarkColors else CarBeamLightColors

    CompositionLocalProvider(LocalCarBeamColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CarBeamTypography,
            shapes = CarBeamShapes,
            content = content,
        )
    }
}
