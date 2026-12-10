package dev.caraalink.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.R
import dev.caraalink.settings.CockpitElementSize
import dev.caraalink.settings.CockpitLayoutPrefs
import dev.caraalink.settings.CockpitWidgetSlot
import dev.caraalink.settings.InicioSplitPreset
import dev.caraalink.settings.WidgetsSplitPreset
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.video.CarMediaBridge

private enum class LayoutPreviewTab { INICIO, WIDGETS }
private enum class InicioFocusTarget { SPLIT, HUD, CAR }

/**
 * Direct visual layout & size editor with proportional live wireframe previews of
 * both `Inicio` and `Widgets`. Every change persists immediately and updates the
 * active head unit presentation without dropping the link.
 */
@Composable
fun CockpitLayoutEditorCard(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val bridgeState by CarMediaBridge.state.collectAsStateWithLifecycle()
    var prefs by remember(bridgeState.displayPrefsVersion) {
        mutableStateOf(CockpitLayoutPrefs.load(context))
    }
    var activeTab by rememberSaveable { mutableStateOf(LayoutPreviewTab.INICIO) }
    var selectedInicioTarget by rememberSaveable { mutableStateOf(InicioFocusTarget.SPLIT) }
    var selectedWidget by rememberSaveable { mutableStateOf(CockpitWidgetSlot.CLOCK) }

    fun commit(updated: CockpitLayoutPrefs) {
        prefs = updated
        CockpitLayoutPrefs.save(context, updated)
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.canvas)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    painter = painterResource(R.drawable.ic_edit_layout),
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.cockpit_layout_title),
                    fontFamily = OutfitFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
            }
            TextButton(
                onClick = { commit(CockpitLayoutPrefs.default()) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("layout_editor_reset_btn"),
            ) {
                Text(
                    stringResource(R.string.cockpit_edit_reset),
                    color = colors.warning,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        Text(
            stringResource(R.string.cockpit_layout_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )

        // Sub-tab switcher: Home View vs Widgets View
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LayoutTabButton(
                label = stringResource(R.string.cockpit_layout_inicio_section),
                selected = activeTab == LayoutPreviewTab.INICIO,
                onClick = { activeTab = LayoutPreviewTab.INICIO },
                modifier = Modifier
                    .weight(1f)
                    .testTag("layout_tab_inicio"),
            )
            LayoutTabButton(
                label = stringResource(R.string.cockpit_layout_widgets_section),
                selected = activeTab == LayoutPreviewTab.WIDGETS,
                onClick = { activeTab = LayoutPreviewTab.WIDGETS },
                modifier = Modifier
                    .weight(1f)
                    .testTag("layout_tab_widgets"),
            )
        }

        if (activeTab == LayoutPreviewTab.INICIO) {
            // Live miniature proportional Inicio preview
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.cardSurface)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .weight(prefs.inicioSplit.roadWeight)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.accentSoft.copy(alpha = 0.45f))
                        .border(
                            width = if (selectedInicioTarget == InicioFocusTarget.SPLIT) 2.dp else 1.dp,
                            color = if (selectedInicioTarget == InicioFocusTarget.SPLIT) colors.accent else colors.cardBorder,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { selectedInicioTarget = InicioFocusTarget.SPLIT }
                        .padding(6.dp),
                ) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.cardSurface)
                            .border(
                                width = if (selectedInicioTarget == InicioFocusTarget.HUD) 2.dp else 1.dp,
                                color = if (selectedInicioTarget == InicioFocusTarget.HUD) colors.accent else colors.cardBorder,
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable { selectedInicioTarget = InicioFocusTarget.HUD }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            "HUD ${prefs.inicioHudSize.badge}",
                            fontSize = (10f * prefs.inicioHudSize.scale).sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                        )
                    }

                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.cardSurface)
                            .border(
                                width = if (selectedInicioTarget == InicioFocusTarget.CAR) 2.dp else 1.dp,
                                color = if (selectedInicioTarget == InicioFocusTarget.CAR) colors.accent else colors.cardBorder,
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable { selectedInicioTarget = InicioFocusTarget.CAR }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            "360° ${prefs.inicioCarSize.badge}",
                            fontSize = (10f * prefs.inicioCarSize.scale).sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.accent,
                        )
                    }
                }

                Column(
                    Modifier
                        .weight(prefs.inicioSplit.stackWeight)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MiniPreviewBlock(
                        label = stringResource(R.string.cockpit_widget_clock),
                        selected = false,
                        modifier = Modifier.weight(0.9f),
                    )
                    MiniPreviewBlock(
                        label = stringResource(R.string.cockpit_widget_music),
                        selected = false,
                        modifier = Modifier.weight(1.2f),
                    )
                    MiniPreviewBlock(
                        label = stringResource(R.string.cockpit_tab_aa),
                        selected = false,
                        accentTint = true,
                        modifier = Modifier.weight(0.7f),
                    )
                }
            }

            SettingPillGroup(
                label = stringResource(R.string.cockpit_layout_road_split),
                options = InicioSplitPreset.entries.map { preset ->
                    Triple(preset.ratioLabel, prefs.inicioSplit == preset) {
                        commit(prefs.copy(inicioSplit = preset))
                    }
                },
            )
            SettingPillGroup(
                label = stringResource(R.string.cockpit_layout_car_size),
                options = CockpitElementSize.entries.map { sz ->
                    Triple("${sz.badge} · ${sizeFullLabel(sz)}", prefs.inicioCarSize == sz) {
                        commit(prefs.copy(inicioCarSize = sz))
                    }
                },
            )
            SettingPillGroup(
                label = stringResource(R.string.cockpit_layout_hud_size),
                options = CockpitElementSize.entries.map { sz ->
                    Triple("${sz.badge} · ${sizeFullLabel(sz)}", prefs.inicioHudSize == sz) {
                        commit(prefs.copy(inicioHudSize = sz))
                    }
                },
            )
        } else {
            val (w1L, w1R) = prefs.row1CardWeights()
            val (w2L, w2R) = prefs.row2CardWeights()
            val (r1W, r2W) = prefs.rowWeights()

            // Live miniature proportional Bento Widgets preview
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.cardSurface)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    Modifier
                        .weight(prefs.widgetsSplit.bentoWeight)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .weight(r1W),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MiniPreviewBlock(
                            label = "${stringResource(R.string.cockpit_widget_clock)} (${prefs.clockSize.badge})",
                            selected = selectedWidget == CockpitWidgetSlot.CLOCK,
                            onClick = { selectedWidget = CockpitWidgetSlot.CLOCK },
                            modifier = Modifier
                                .weight(w1L)
                                .fillMaxHeight(),
                        )
                        MiniPreviewBlock(
                            label = "${stringResource(R.string.cockpit_widget_weather)} (${prefs.weatherSize.badge})",
                            selected = selectedWidget == CockpitWidgetSlot.WEATHER,
                            onClick = { selectedWidget = CockpitWidgetSlot.WEATHER },
                            modifier = Modifier
                                .weight(w1R)
                                .fillMaxHeight(),
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .weight(r2W),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MiniPreviewBlock(
                            label = "${stringResource(R.string.cockpit_widget_music)} (${prefs.musicSize.badge})",
                            selected = selectedWidget == CockpitWidgetSlot.MUSIC,
                            onClick = { selectedWidget = CockpitWidgetSlot.MUSIC },
                            modifier = Modifier
                                .weight(w2L)
                                .fillMaxHeight(),
                        )
                        MiniPreviewBlock(
                            label = "${stringResource(R.string.cockpit_widget_drive)} (${prefs.driveSize.badge})",
                            selected = selectedWidget == CockpitWidgetSlot.DRIVE,
                            onClick = { selectedWidget = CockpitWidgetSlot.DRIVE },
                            modifier = Modifier
                                .weight(w2R)
                                .fillMaxHeight(),
                        )
                    }
                }
                MiniPreviewBlock(
                    label = "360°",
                    selected = false,
                    accentTint = true,
                    modifier = Modifier
                        .weight(prefs.widgetsSplit.studioWeight)
                        .fillMaxHeight(),
                )
            }

            SettingPillGroup(
                label = widgetLabel(selectedWidget),
                options = CockpitElementSize.entries.map { sz ->
                    Triple("${sz.badge} · ${sizeFullLabel(sz)}", prefs.sizeOf(selectedWidget) == sz) {
                        commit(prefs.withWidgetSize(selectedWidget, sz))
                    }
                },
            )
            SettingPillGroup(
                label = stringResource(R.string.cockpit_layout_bento_split),
                options = WidgetsSplitPreset.entries.map { preset ->
                    Triple(preset.ratioLabel, prefs.widgetsSplit == preset) {
                        commit(prefs.copy(widgetsSplit = preset))
                    }
                },
            )
        }
    }
}

@Composable
fun CockpitLayoutEditorDialog(
    onDismiss: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = { Text(stringResource(R.string.cockpit_layout_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CockpitLayoutEditorCard()
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun LayoutTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.cardBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) colors.accent else colors.cardSurface,
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else colors.textPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = modifier.height(48.dp),
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MiniPreviewBlock(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    accentTint: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = CarBeamThemeTokens.colors
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    selected -> colors.accentSoft
                    accentTint -> colors.accentSoft.copy(alpha = 0.35f)
                    else -> colors.canvas
                },
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.accent else colors.cardBorder,
                shape = shape,
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = if (selected) colors.accent else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingPillGroup(
    label: String,
    options: List<Triple<String, Boolean, () -> Unit>>,
) {
    val colors = CarBeamThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((optLabel, selected, onClick) in options) {
                OutlinedButton(
                    onClick = onClick,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (selected) colors.accent else colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selected) colors.accentSoft else colors.cardSurface,
                        contentColor = if (selected) colors.accent else colors.textPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(
                        optLabel,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun sizeFullLabel(size: CockpitElementSize): String = stringResource(
    when (size) {
        CockpitElementSize.SMALL -> R.string.cockpit_size_small_full
        CockpitElementSize.MEDIUM -> R.string.cockpit_size_medium_full
        CockpitElementSize.LARGE -> R.string.cockpit_size_large_full
    },
)

@Composable
private fun widgetLabel(slot: CockpitWidgetSlot): String = stringResource(
    when (slot) {
        CockpitWidgetSlot.CLOCK -> R.string.cockpit_widget_clock
        CockpitWidgetSlot.WEATHER -> R.string.cockpit_widget_weather
        CockpitWidgetSlot.MUSIC -> R.string.cockpit_widget_music
        CockpitWidgetSlot.DRIVE -> R.string.cockpit_widget_drive
    },
)
