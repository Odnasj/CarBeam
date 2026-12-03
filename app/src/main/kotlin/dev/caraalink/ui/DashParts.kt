package dev.caraalink.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.ui.theme.Dash
import dev.caraalink.ui.theme.DisplayFontFamily
import kotlin.math.cos
import kotlin.math.sin

enum class RingMode { IDLE, SPIN, FULL, ALERT }

/** Atmospheric cockpit backdrop: vertical obsidian depth with a smoothly animated radial spotlight. */
fun Modifier.dashGlow(glow: Color): Modifier = composed {
    val animatedGlow by animateColorAsState(
        targetValue = glow,
        animationSpec = tween(durationMillis = 450),
        label = "dashGlow",
    )
    background(
        Brush.verticalGradient(listOf(Dash.Background, Dash.BackgroundBottom)),
    ).drawBehind {
        drawRect(
            Brush.radialGradient(
                colors = listOf(animatedGlow.copy(alpha = 0.9f), animatedGlow.copy(alpha = 0.25f), Color.Transparent),
                center = Offset(size.width / 2f, size.height * 0.28f),
                radius = size.width * 1.15f,
            ),
        )
    }
}

/** Automotive instrument cluster gauge ring: spins while searching, breathes when connected, warns in amber. */
@Composable
fun StatusRing(
    mode: RingMode,
    icon: Painter,
    label: String,
    modifier: Modifier = Modifier,
    heroVisual: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val motion = rememberInfiniteTransition(label = "ring")
    val angle by motion.animateFloat(0f, 360f, infiniteRepeatable(tween(1350, easing = LinearEasing)), label = "spin")
    val breath by motion.animateFloat(0.55f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "breath")
    val colors = if (mode == RingMode.ALERT) {
        listOf(Dash.Amber, Dash.Orange, Dash.Amber)
    } else {
        listOf(Dash.Teal, Dash.Cyan, Dash.Blue, Dash.Teal)
    }
    val labelColor = when (mode) {
        RingMode.IDLE -> Dash.Muted
        RingMode.ALERT -> Dash.Amber
        else -> Dash.Teal
    }
    val innerGlowColor = when (mode) {
        RingMode.IDLE -> Dash.Cyan.copy(alpha = 0.08f)
        RingMode.ALERT -> Dash.Amber.copy(alpha = 0.16f * breath)
        else -> Dash.Teal.copy(alpha = 0.16f * breath)
    }
    val ringModifier = modifier
        .size(192.dp)
        .clip(CircleShape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
    Box(ringModifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = 10.dp.toPx()
            val inset = 18.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            val center = Offset(size.width / 2f, size.height / 2f)

            // Subtle inner cockpit aura behind the icon
            drawCircle(
                Brush.radialGradient(listOf(innerGlowColor, Color.Transparent), center = center, radius = arcSize.width * 0.52f),
                center = center,
                radius = arcSize.width * 0.52f,
            )

            // Precision outer instrument dial ticks
            val outerRadius = size.width / 2f - 4.dp.toPx()
            val tickLength = 4.dp.toPx()
            for (i in 0 until 24) {
                val rad = Math.toRadians((i * 15).toDouble())
                val startR = outerRadius - if (i % 3 == 0) tickLength * 1.4f else tickLength
                val sx = center.x + (startR * cos(rad)).toFloat()
                val sy = center.y + (startR * sin(rad)).toFloat()
                val ex = center.x + (outerRadius * cos(rad)).toFloat()
                val ey = center.y + (outerRadius * sin(rad)).toFloat()
                drawLine(
                    color = if (i % 3 == 0) Dash.TileBorder.copy(alpha = 0.9f) else Dash.Track.copy(alpha = 0.7f),
                    start = Offset(sx, sy),
                    end = Offset(ex, ey),
                    strokeWidth = if (i % 3 == 0) 1.6.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // Base gauge track
            drawArc(Dash.Track, 0f, 360f, false, topLeft, arcSize, style = Stroke(strokeWidth))
            if (mode == RingMode.IDLE) {
                // Subtle resting arc highlight
                drawArc(
                    color = Dash.Teal.copy(alpha = 0.22f),
                    startAngle = -140f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(strokeWidth * 0.55f, cap = StrokeCap.Round),
                )
                return@Canvas
            }
            val brush = Brush.sweepGradient(colors)
            val sweep = if (mode == RingMode.SPIN) 105f else 360f
            val glowAlpha = if (mode == RingMode.SPIN) 0.4f else 0.34f * breath
            rotate(if (mode == RingMode.SPIN) angle else -90f) {
                drawArc(brush, 0f, sweep, false, topLeft, arcSize, alpha = glowAlpha * 0.45f, style = Stroke(strokeWidth * 3.1f, cap = StrokeCap.Round))
                drawArc(brush, 0f, sweep, false, topLeft, arcSize, alpha = glowAlpha, style = Stroke(strokeWidth * 1.85f, cap = StrokeCap.Round))
                drawArc(brush, 0f, sweep, false, topLeft, arcSize, style = Stroke(strokeWidth, cap = StrokeCap.Round))
            }
        }
        if (heroVisual != null) {
            Box(
                Modifier
                    .size(134.dp)
                    .clip(CircleShape),
                contentAlignment = Alignment.BottomCenter,
            ) {
                heroVisual()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Dash.Background.copy(alpha = 0.88f)),
                            ),
                        )
                        .padding(top = 12.dp, bottom = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label.uppercase(),
                        color = labelColor,
                        fontFamily = DisplayFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.6.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 24.dp)) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (mode == RingMode.IDLE) Dash.Muted else Dash.Text,
                    modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    label.uppercase(),
                    color = labelColor,
                    fontFamily = DisplayFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

enum class Lamp { ON, OFF, ALERT }

/** Compact cockpit instrument indicator card for Server, Link, and Car status. */
@Composable
fun Telltale(icon: Painter, label: String, lamp: Lamp, modifier: Modifier = Modifier) {
    val accent = when (lamp) {
        Lamp.ON -> Dash.Teal
        Lamp.ALERT -> Dash.Amber
        Lamp.OFF -> Color(0xFF4F5D82)
    }
    val borderColor = when (lamp) {
        Lamp.ON -> Dash.Teal.copy(alpha = 0.45f)
        Lamp.ALERT -> Dash.Amber.copy(alpha = 0.55f)
        Lamp.OFF -> Dash.TileBorder
    }
    val containerColor = when (lamp) {
        Lamp.ON -> Dash.GlowTeal.copy(alpha = 0.65f)
        Lamp.ALERT -> Dash.GlowAmber.copy(alpha = 0.65f)
        Lamp.OFF -> Dash.Tile
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(34.dp).drawBehind {
                if (lamp != Lamp.OFF) drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.35f), Color.Transparent)))
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label.uppercase(),
            color = if (lamp == Lamp.OFF) Dash.Muted.copy(alpha = 0.7f) else Dash.Text,
            fontFamily = DisplayFontFamily,
            fontSize = 10.sp,
            letterSpacing = 0.9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Primary action button with luminous cyan-teal rim and soft surface glow. */
@Composable
fun GlowButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .height(54.dp)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(Dash.Teal.copy(alpha = 0.18f), Dash.Cyan.copy(alpha = 0.10f))))
            .border(BorderStroke(1.5.dp, Brush.horizontalGradient(listOf(Dash.Teal, Dash.Cyan))), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = Dash.Teal,
            fontFamily = DisplayFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
    }
}

/** High-priority attention button when driver action is required. */
@Composable
fun AmberButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .height(54.dp)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(Dash.Amber, Dash.Orange)))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = Color(0xFF240D04),
            fontFamily = DisplayFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
    }
}

/** Secondary action link under the primary button. */
@Composable
fun DashLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = Dash.Cyan,
        fontFamily = DisplayFontFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/** Author attribution and build stamp under the wordmark and in Settings. */
@Composable
fun Byline(modifier: Modifier = Modifier) {
    Text(
        "${stringResource(R.string.made_by)} · v${dev.caraalink.BuildConfig.VERSION_NAME} (${dev.caraalink.BuildConfig.GIT_SHA})",
        modifier,
        color = Dash.Muted,
        fontSize = 11.sp,
    )
}

/** Small CarBeam emblem used in the top brand headers. */
@Composable
fun CarBeamLogoMark(size: Dp = 38.dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(11.dp)
    Image(
        painter = painterResource(R.drawable.img_carbeam_logo),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(shape)
            .border(1.dp, Dash.Teal.copy(alpha = 0.45f), shape),
    )
}

/** "CARBEAM" wordmark with logo and a pill-framed settings gear button. */
@Composable
fun DashTopBar(onOpenSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            CarBeamLogoMark()
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    stringResource(R.string.app_name).uppercase(),
                    color = Dash.Teal,
                    fontFamily = DisplayFontFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.6.sp,
                )
                Byline()
            }
        }
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Dash.Tile)
                .border(1.dp, Dash.TileBorder, RoundedCornerShape(14.dp)),
        ) {
            Icon(
                Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.settings),
                tint = Dash.Teal,
            )
        }
    }
}
