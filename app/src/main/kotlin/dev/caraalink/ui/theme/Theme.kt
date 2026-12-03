package dev.caraalink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.caraalink.R

/** CarBeam Apex Carbon palette: obsidian indigo surfaces with electric cobalt, violet, emerald, and solar coral accents. */
object Dash {
    val Background = Color(0xFF0A0C15)
    val BackgroundBottom = Color(0xFF121629)
    val Tile = Color(0xFF161B2E)
    val TileElevated = Color(0xFF1E253D)
    val TileBorder = Color(0xFF2D3759)
    val Track = Color(0xFF222942)
    val Teal = Color(0xFF5EA8FF)
    val Cyan = Color(0xFFA78BFA)
    val Blue = Color(0xFF38E8A2)
    val Amber = Color(0xFFFF8A4C)
    val Orange = Color(0xFFFF5E6C)
    val Text = Color(0xFFF4F6FC)
    val Muted = Color(0xFF98A4C7)
    val GlowTeal = Color(0xFF18294F)
    val GlowAmber = Color(0xFF3A1B16)
    val GlowIdle = Color(0xFF141936)
}

val DisplayFontFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Normal),
    Font(R.font.outfit, FontWeight.SemiBold),
    Font(R.font.outfit, FontWeight.Bold),
    Font(R.font.outfit, FontWeight.ExtraBold),
)

val BodyFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
)

private val Scheme = darkColorScheme(
    primary = Dash.Teal,
    onPrimary = Color(0xFF07132B),
    primaryContainer = Dash.GlowTeal,
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Dash.Cyan,
    onSecondary = Color(0xFF1A0F36),
    secondaryContainer = Color(0xFF251E4A),
    onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = Dash.Amber,
    onTertiary = Color(0xFF240D04),
    tertiaryContainer = Dash.GlowAmber,
    onTertiaryContainer = Color(0xFFFFD8C2),
    error = Dash.Amber,
    onError = Color(0xFF240D04),
    background = Dash.Background,
    onBackground = Dash.Text,
    surface = Dash.Background,
    onSurface = Dash.Text,
    surfaceVariant = Dash.Track,
    onSurfaceVariant = Dash.Muted,
    surfaceContainerLowest = Color(0xFF080A12),
    surfaceContainerLow = Color(0xFF0E1220),
    surfaceContainer = Dash.Tile,
    surfaceContainerHigh = Dash.TileElevated,
    surfaceContainerHighest = Color(0xFF27304D),
    outline = Dash.TileBorder,
    outlineVariant = Dash.Track,
)

private val Base = Typography()
private val Type = Typography(
    displayLarge = Base.displayLarge.copy(fontFamily = DisplayFontFamily, fontWeight = FontWeight.ExtraBold),
    displayMedium = Base.displayMedium.copy(fontFamily = DisplayFontFamily, fontWeight = FontWeight.ExtraBold),
    displaySmall = Base.displaySmall.copy(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold),
    headlineLarge = Base.headlineLarge.copy(fontFamily = DisplayFontFamily, fontWeight = FontWeight.ExtraBold),
    headlineMedium = Base.headlineMedium.copy(fontFamily = DisplayFontFamily, fontWeight = FontWeight.ExtraBold),
    headlineSmall = Base.headlineSmall.copy(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold),
    titleLarge = Base.titleLarge.copy(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold),
    titleMedium = Base.titleMedium.copy(fontFamily = BodyFontFamily, fontWeight = FontWeight.Bold),
    titleSmall = Base.titleSmall.copy(fontFamily = BodyFontFamily, fontWeight = FontWeight.SemiBold),
    bodyLarge = Base.bodyLarge.copy(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal),
    bodyMedium = Base.bodyMedium.copy(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal),
    bodySmall = Base.bodySmall.copy(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal),
    labelLarge = Base.labelLarge.copy(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold),
    labelMedium = Base.labelMedium.copy(fontFamily = BodyFontFamily, fontWeight = FontWeight.SemiBold),
    labelSmall = Base.labelSmall.copy(fontFamily = BodyFontFamily, fontWeight = FontWeight.Medium),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun AaBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Scheme,
        typography = Type,
        shapes = AppShapes,
        content = content,
    )
}
