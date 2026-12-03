package dev.caraalink.ui.car3d

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.caraalink.R
import dev.caraalink.car.CarBodyStyle
import dev.caraalink.car.CarImageStore
import dev.caraalink.car.ResolvedCarVisual
import dev.caraalink.ui.theme.CarBeamDarkColors
import dev.caraalink.ui.theme.OutfitFontFamily
import kotlin.math.roundToInt

/**
 * Full-screen interactive 360° 3D EV Showroom modal allowing free 2-axis orbit,
 * pinch-to-zoom, turntable auto-rotation, LED lightbars toggle, paint finishes,
 * and instant CarBodyStyle selection synced to the active CarProfile.
 */
@Composable
fun Car3DShowroomDialog(
    visual: ResolvedCarVisual,
    activeProfileName: String,
    initialPaint: CarPaintColor = CarPaintColor.GLACIER_SILVER,
    onPaintSelected: (CarPaintColor) -> Unit = {},
    onStyleUpdated: () -> Unit,
    onOpenProfiles: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val dark = CarBeamDarkColors

    var selectedStyle by remember(visual.style) { mutableStateOf(visual.style) }
    var selectedPaint by remember(initialPaint) { mutableStateOf(initialPaint) }
    var lightsOn by remember { mutableStateOf(true) }
    var autoRotate by remember { mutableStateOf(true) }
    var yawReadout by remember { mutableFloatStateOf(38f) }
    var zoomReadout by remember { mutableFloatStateOf(1f) }
    var resetSignal by remember { mutableStateOf(0) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF1A2D4A),
                            dark.heroGradientMid,
                            dark.canvas,
                        ),
                    ),
                )
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Column(Modifier.fillMaxSize()) {
                // Top Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = visual.detected.displayName ?: stringResource(selectedStyle.labelRes),
                            fontFamily = OutfitFontFamily,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = dark.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${activeProfileName.ifBlank { stringResource(R.string.profiles_default) }} · ${stringResource(R.string.car_3d_showroom_subtitle)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = dark.info,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                autoRotate = false
                                resetSignal++
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("showroom_reset_camera_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.car_3d_reset_camera),
                                tint = dark.textPrimary,
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("showroom_close_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.common_close),
                                tint = dark.textPrimary,
                            )
                        }
                    }
                }

                // Main Interactive 3D Viewport
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    androidx.compose.runtime.key(resetSignal) {
                        InteractiveCar3DStage(
                            style = selectedStyle,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("showroom_3d_stage"),
                            paintColor = selectedPaint,
                            lightsOn = lightsOn,
                            autoRotate = autoRotate,
                            allowFreePitch = true,
                            allowPinchZoom = true,
                            showOrbitRing = true,
                            show360Badge = false,
                            initialYawDeg = 38f,
                            initialPitchDeg = 15f,
                            onCameraChanged = { yaw, _, zoom ->
                                yawReadout = ((yaw % 360f) + 360f) % 360f
                                zoomReadout = zoom
                            },
                            onUserRotated = {
                                if (autoRotate) autoRotate = false
                            },
                        )
                    }

                    // Live telemetry angle pill
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                            .clip(CircleShape)
                            .background(dark.cardSurface.copy(alpha = 0.78f))
                            .border(1.dp, dark.cardBorder, CircleShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_3d_rotation),
                            contentDescription = null,
                            tint = dark.info,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${yawReadout.roundToInt()}° · ${String.format(java.util.Locale.US, "%.1fx", zoomReadout)}",
                            fontFamily = OutfitFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = dark.textPrimary,
                        )
                    }

                    Text(
                        text = stringResource(R.string.car_3d_orbit_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = dark.textSecondary,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp),
                    )
                }

                // Bottom Bento Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(dark.cardSurface)
                        .border(1.dp, dark.cardBorder, RoundedCornerShape(24.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Toggle controls + Profile sheet jump
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ShowroomTogglePill(
                            label = stringResource(R.string.car_3d_auto_spin),
                            painter = painterResource(R.drawable.ic_3d_rotation),
                            active = autoRotate,
                            onClick = { autoRotate = !autoRotate },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("showroom_spin_toggle"),
                        )
                        ShowroomTogglePill(
                            label = stringResource(R.string.car_3d_lights),
                            painter = painterResource(R.drawable.ic_lightbulb),
                            active = lightsOn,
                            onClick = { lightsOn = !lightsOn },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("showroom_lights_toggle"),
                        )
                        ShowroomTogglePill(
                            label = stringResource(R.string.profiles_title),
                            painter = painterResource(R.drawable.ic_tune),
                            active = false,
                            onClick = {
                                onDismiss()
                                onOpenProfiles()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("showroom_profiles_btn"),
                        )
                    }

                    // EV Paint Swatches
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.car_3d_paint_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = dark.textSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (paint in CarPaintColor.entries) {
                                val selected = paint == selectedPaint
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color(paint.argb))
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) dark.info else Color.White.copy(alpha = 0.28f),
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            selectedPaint = paint
                                            onPaintSelected(paint)
                                        }
                                        .testTag("showroom_paint_${paint.key}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = paint.labelResName,
                                            tint = if (paint == CarPaintColor.MIDNIGHT_SLATE) Color.White else Color(0xFF0F172A),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Body Style Selector (persisted to active CarProfile)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (style in CarBodyStyle.entries) {
                            val selected = selectedStyle == style
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedStyle = style
                                    CarImageStore.saveSelection(context, activeProfileName, style.key)
                                    onStyleUpdated()
                                },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else null,
                                label = { Text(stringResource(style.labelRes)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = dark.cardElevated,
                                    labelColor = dark.textSecondary,
                                    selectedContainerColor = dark.accentSoft,
                                    selectedLabelColor = dark.info,
                                    selectedLeadingIconColor = dark.info,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = dark.cardBorder,
                                    selectedBorderColor = dark.info.copy(alpha = 0.6f),
                                ),
                                modifier = Modifier.testTag("showroom_style_${style.key}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowroomTogglePill(
    label: String,
    painter: Painter,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = CarBeamDarkColors
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) dark.accentSoft else dark.cardElevated)
            .border(
                width = 1.dp,
                color = if (active) dark.info.copy(alpha = 0.7f) else dark.cardBorder,
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painter,
            contentDescription = null,
            tint = if (active) dark.info else dark.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            fontFamily = OutfitFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) dark.textPrimary else dark.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
