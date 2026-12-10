package dev.caraalink.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.settings.CockpitAppearancePrefs
import dev.caraalink.settings.CockpitLayoutPrefs
import dev.caraalink.settings.DashboardConfig
import dev.caraalink.settings.HomeModule
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.video.CarMediaBridge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardCustomizerSheet(
    config: DashboardConfig,
    onUpdateConfig: (DashboardConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeSection by rememberSaveable { mutableIntStateOf(0) } // 0 = Visual Studio, 1 = Modules & Layout

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.cardSurface,
        contentColor = colors.textPrimary,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_customize), contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.customize_title), style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.customize_subtitle), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
            Spacer(Modifier.height(14.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tabs = listOf(
                    stringResource(R.string.cockpit_studio_title),
                    stringResource(R.string.customize_modules),
                )
                tabs.forEachIndexed { idx, label ->
                    val selected = activeSection == idx
                    Row(
                        Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) colors.accent else colors.canvas)
                            .border(1.dp, if (selected) colors.accent else colors.cardBorder, RoundedCornerShape(14.dp))
                            .clickable { activeSection = idx }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            if (activeSection == 0) {
                CockpitAppearanceStudioCard()
            } else {
                Text(stringResource(R.string.customize_modules), style = MaterialTheme.typography.labelLarge, color = colors.accent)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    config.moduleOrder.forEachIndexed { idx, module ->
                        val enabled = module in config.enabledModules
                        val moduleTitle = moduleLabel(module)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(colors.canvas)
                                .border(1.dp, if (enabled) colors.accent.copy(alpha = 0.4f) else colors.cardBorder, RoundedCornerShape(16.dp))
                                .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                moduleTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onUpdateConfig(config.moveModule(module, -1)) },
                                enabled = idx > 0,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = "${stringResource(R.string.action_move_up)}: $moduleTitle",
                                    tint = if (idx > 0) colors.accent else colors.textSecondary.copy(alpha = 0.35f),
                                )
                            }
                            IconButton(
                                onClick = { onUpdateConfig(config.moveModule(module, 1)) },
                                enabled = idx < config.moduleOrder.lastIndex,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "${stringResource(R.string.action_move_down)}: $moduleTitle",
                                    tint = if (idx < config.moduleOrder.lastIndex) colors.accent else colors.textSecondary.copy(alpha = 0.35f),
                                )
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { onUpdateConfig(config.toggleModule(module, it)) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                    checkedTrackColor = colors.accent,
                                ),
                            )
                        }
                    }
                }

                if (config.customShortcuts.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.customize_shortcuts), style = MaterialTheme.typography.labelLarge, color = colors.accent)
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (shortcut in config.customShortcuts) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.canvas)
                                    .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(shortcut.label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                    Text(shortcut.target, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(
                                    onClick = { onUpdateConfig(config.removeShortcut(shortcut.id)) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.streaming_shortcut_remove), tint = colors.textSecondary)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                CockpitLayoutEditorCard()
            }

            Spacer(Modifier.height(18.dp))
            val context = androidx.compose.ui.platform.LocalContext.current
            OutlinedButton(
                onClick = {
                    CockpitAppearancePrefs.save(context, CockpitAppearancePrefs.default())
                    CockpitLayoutPrefs.save(context, CockpitLayoutPrefs.default())
                    CarMediaBridge.notifyDisplayPrefsChanged()
                    onUpdateConfig(DashboardConfig.default())
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(stringResource(R.string.customize_reset), color = colors.warning, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun moduleLabel(module: HomeModule): String = stringResource(
    when (module) {
        HomeModule.PROFILES -> R.string.module_profiles
        HomeModule.STREAMING -> R.string.module_streaming
        HomeModule.TELEMETRY -> R.string.module_telemetry
        HomeModule.QUICK_DIAGNOSTICS -> R.string.module_diagnostics
        HomeModule.TUTORIAL_CARD -> R.string.module_tutorial
    },
)
