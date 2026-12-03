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
import dev.caraalink.car.GeelyOfficialModel
import dev.caraalink.car.ResolvedCarVisual
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.CarBeamDarkColors
import dev.caraalink.ui.theme.OutfitFontFamily
import kotlin.math.roundToInt

/**
 * Full-screen interactive 360° Showroom modal displaying Geely's official exterior 360°
 * WebP galleries (or the built-in 3D vehicle fallback) with 8 Geely paint swatches,
 * model/style chips, and real-time sync with the projected car display.
 */
@Composable
fun Car3DShowroomDialog(
    visual: ResolvedCarVisual,
    activeProfileName: String,
    initialPaint: CarPaintColor = CarPaintColor.DARK_BLUE,
    onPaintSelected: (CarPaintColor) -> Unit = {},
    onStyleUpdated: () -> Unit,
    onOpenProfiles: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val dark = CarBeamDarkColors

    var preferOfficial by remember { mutableStateOf(AppSettings.preferOfficialGeely360(context)) }
    var selectedModelKey by remember { mutableStateOf(AppSettings.geelyModelKey(context)) }
    val resolvedModel = remember(visual.detected, selectedModelKey) {
        GeelyOfficialModel.resolve(visual.detected, selectedModelKey)
    }
    var selectedStyle by remember(visual.style) { mutableStateOf(visual.style) }
    var selectedPaint by remember(initialPaint) { mutableStateOf(initialPaint) }
    var lightsOn by remember { mutableStateOf(true) }
    var autoRotate by remember { mutableStateOf(false) }
    var yawReadout by remember { mutableFloatStateOf(210f) }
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
                            text = if (preferOfficial) {
                                if (!selectedModelKey.equals("auto", ignoreCase = true)) {
                                    resolvedModel.displayName
                                } else {
                                    visual.detected.displayName ?: resolvedModel.displayName
                                }
                            } else {
                                visual.detected.displayName ?: stringResource(selectedStyle.labelRes)
                            },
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
                        GeelyOfficial360Stage(
                            model = resolvedModel,
                            paintColor = selectedPaint,
                            fallbackBodyStyle = if (preferOfficial) resolvedModel.preferredBodyStyle else selectedStyle,
                            preferOfficial = preferOfficial,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("showroom_3d_stage"),
                            lightsOn = lightsOn,
                            autoRotate = autoRotate,
                            allowFreePitch = true,
                            allowPinchZoom = true,
                            showOrbitRing = !preferOfficial,
                            show360Badge = false,
                            onAngleReadout = { yaw ->
                                yawReadout = ((yaw % 360f) + 360f) % 360f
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
                            label = stringResource(if (preferOfficial) R.string.car_360_official_btn else R.string.car_3d_use_3d_btn),
                            painter = painterResource(R.drawable.ic_car),
                            active = preferOfficial,
                            onClick = {
                                preferOfficial = !preferOfficial
                                AppSettings.setPreferOfficialGeely360(context, preferOfficial)
                                onStyleUpdated()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("showroom_mode_toggle"),
                        )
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
                            label = if (preferOfficial) stringResource(R.string.profiles_title) else stringResource(R.string.car_3d_lights),
                            painter = painterResource(if (preferOfficial) R.drawable.ic_tune else R.drawable.ic_lightbulb),
                            active = !preferOfficial && lightsOn,
                            onClick = {
                                if (preferOfficial) {
                                    onDismiss()
                                    onOpenProfiles()
                                } else {
                                    lightsOn = !lightsOn
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("showroom_secondary_toggle"),
                        )
                    }

                    // Geely 8-Color Paint Swatches + Active Color Name
                    GeelyColorSelectorBar(
                        selected = selectedPaint,
                        labelColor = dark.textPrimary,
                        ringAccentColor = dark.info,
                        onSelect = { paint ->
                            selectedPaint = paint
                            onPaintSelected(paint)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        tagPrefix = "showroom_paint",
                    )

                    // Geely Model Selector (when Official 360° is active) or Body Style Selector (3D fallback)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (preferOfficial) {
                            val isAutoModel = selectedModelKey.equals("auto", ignoreCase = true)
                            FilterChip(
                                selected = isAutoModel,
                                onClick = {
                                    selectedModelKey = "auto"
                                    AppSettings.setGeelyModelKey(context, "auto")
                                    onStyleUpdated()
                                },
                                leadingIcon = if (isAutoModel) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                label = { Text(stringResource(R.string.car_360_model_auto)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = dark.cardElevated,
                                    labelColor = dark.textSecondary,
                                    selectedContainerColor = dark.accentSoft,
                                    selectedLabelColor = dark.info,
                                    selectedLeadingIconColor = dark.info,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isAutoModel,
                                    borderColor = dark.cardBorder,
                                    selectedBorderColor = dark.info.copy(alpha = 0.6f),
                                ),
                                modifier = Modifier.testTag("showroom_model_auto"),
                            )
                            for (m in GeelyOfficialModel.entries) {
                                val selected = !isAutoModel && resolvedModel == m
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        selectedModelKey = m.slug
                                        AppSettings.setGeelyModelKey(context, m.slug)
                                        onStyleUpdated()
                                    },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    label = { Text(m.displayName) },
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
                                    modifier = Modifier.testTag("showroom_model_${m.slug}"),
                                )
                            }
                        } else {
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
