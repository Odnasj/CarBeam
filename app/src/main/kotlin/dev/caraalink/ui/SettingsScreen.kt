package dev.caraalink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.settings.AppLanguage
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitAppearancePrefs
import dev.caraalink.settings.CockpitDayNightOverride
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.update.UpdateChecker

/** Page with a framed back button and a title; Settings, Help, About and Nearby share it. */
@Composable
fun SubScreen(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = CarBeamThemeTokens.colors
    Surface(
        Modifier.fillMaxSize().background(colors.canvas),
        color = colors.canvas,
        contentColor = colors.textPrimary,
    ) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.fillMaxSize().widthIn(max = 600.dp)) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.cardSurface)
                            .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                            .testTag("subscreen_back_button"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = colors.textPrimary,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        title,
                        color = colors.textPrimary,
                        fontFamily = OutfitFontFamily,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    LocalVoiceUiBridge.current?.let { voice ->
                        Spacer(Modifier.width(8.dp))
                        VoiceHeaderButton(
                            isListening = voice.isListening,
                            onClick = voice.onTriggerVoice,
                        )
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = content)
            }
        }
    }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLanguage: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
    onSupport: () -> Unit,
    onOpenTutorial: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenBugReport: () -> Unit = {},
    onOpenAdvanced: () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val currentLanguage = remember { AppLanguage.activeLanguage(context) }
    var dayNightMode by remember { mutableStateOf(AppSettings.dayNightMode(context)) }
    var pureAaMode by remember { mutableStateOf(AppSettings.pureAndroidAutoMode(context)) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showExitAppDialog by remember { mutableStateOf(false) }
    val configuredPaypal = dev.caraalink.support.SupportAsk.DEFAULT_PAYPAL_URL
    val themeLabel = when (dayNightMode) {
        AppSettings.DayNightMode.AUTO -> stringResource(R.string.settings_theme_auto)
        AppSettings.DayNightMode.DAY -> stringResource(R.string.settings_theme_day)
        AppSettings.DayNightMode.NIGHT -> stringResource(R.string.settings_theme_night)
    }
    fun togglePureAa(enabled: Boolean) {
        pureAaMode = enabled
        AppSettings.setPureAndroidAutoMode(context, enabled)
        dev.caraalink.video.CarMediaBridge.setPureAaMode(enabled)
        dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
        if (enabled) {
            dev.caraalink.obd.ObdConnectionManager.disconnect()
        }
    }
    SubScreen(stringResource(R.string.settings), onBack) {
        WirelessCarRow()
        DashGroup {
            SettingsRow(
                icon = painterResource(R.drawable.ic_brand_aa),
                label = stringResource(R.string.pure_aa_mode_title),
                supporting = stringResource(R.string.pure_aa_mode_desc),
                trailing = {
                    Switch(
                        checked = pureAaMode,
                        onCheckedChange = ::togglePureAa,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.canvas,
                            uncheckedBorderColor = colors.cardBorder,
                        ),
                        modifier = Modifier.testTag("settings_pure_aa_switch"),
                    )
                },
                modifier = Modifier.testTag("settings_pure_aa_row"),
                onClick = { togglePureAa(!pureAaMode) },
            )
        }
        DashGroup {
            SettingsRow(
                icon = painterResource(R.drawable.ic_language),
                label = stringResource(R.string.settings_language),
                supporting = currentLanguage.nativeName,
                trailing = {
                    Text(
                        currentLanguage.badge,
                        color = colors.accent,
                        fontFamily = OutfitFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(colors.accentSoft, RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                },
                modifier = Modifier.testTag("settings_language_row"),
                onClick = onLanguage,
            )
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_dim_mode),
                label = stringResource(R.string.settings_day_night_title),
                supporting = themeLabel,
                modifier = Modifier.testTag("settings_theme_row"),
                onClick = { showThemeDialog = true },
            )
            LocalVoiceUiBridge.current?.let { voice ->
                DashDivider()
                SettingsRow(
                    icon = painterResource(R.drawable.ic_mic),
                    label = stringResource(R.string.voice_dialog_title),
                    supporting = stringResource(R.string.voice_dialog_subtitle),
                    modifier = Modifier.testTag("settings_voice_row"),
                    onClick = voice.onOpenVoiceSettings,
                )
            }
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_school),
                label = stringResource(R.string.tutorial_open),
                supporting = stringResource(R.string.tutorial_card_subtitle),
                modifier = Modifier.testTag("settings_tutorial_row"),
                onClick = onOpenTutorial,
            )
        }

        DashGroup {
            SettingsRow(
                icon = painterResource(R.drawable.ic_diagnostics),
                label = stringResource(R.string.diagnostics_title),
                supporting = stringResource(R.string.diagnostics_subtitle),
                modifier = Modifier.testTag("settings_diagnostics_row"),
                onClick = onOpenDiagnostics,
            )
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_bug_report),
                label = stringResource(R.string.bug_report_title),
                supporting = stringResource(R.string.bug_report_subtitle),
                modifier = Modifier.testTag("settings_bug_report_row"),
                onClick = onOpenBugReport,
            )
            DashDivider()
            SettingsRow(
                icon = rememberVectorPainter(Icons.Rounded.Refresh),
                label = stringResource(R.string.settings_updates),
                modifier = Modifier.testTag("settings_updates_row"),
            ) {
                UpdateChecker.checkNow(context, manual = true)
            }
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_tune),
                label = stringResource(R.string.settings_advanced),
                modifier = Modifier.testTag("settings_advanced_row"),
                onClick = onOpenAdvanced,
            )
        }

        DashGroup {
            SettingsRow(
                icon = painterResource(R.drawable.ic_help),
                label = stringResource(R.string.help),
                modifier = Modifier.testTag("settings_help_row"),
                onClick = onHelp,
            )
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_coffee),
                label = stringResource(R.string.settings_paypal),
                supporting = dev.caraalink.support.SupportAsk.paypalDisplayLabel(configuredPaypal),
                modifier = Modifier.testTag("settings_paypal_row"),
                onClick = onSupport,
            )
            DashDivider()
            SettingsRow(
                icon = rememberVectorPainter(Icons.Rounded.Info),
                label = stringResource(R.string.settings_about),
                modifier = Modifier.testTag("settings_about_row"),
                onClick = onAbout,
            )
        }
        DashGroup {
            SettingsRow(
                icon = rememberVectorPainter(Icons.Rounded.Close),
                label = stringResource(R.string.action_exit_app_short),
                supporting = stringResource(R.string.action_exit_app_desc),
                accentTint = colors.warning,
                modifier = Modifier.testTag("settings_exit_app_row"),
                onClick = { showExitAppDialog = true },
            )
        }
        Byline(Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
    }

    if (showThemeDialog) {
        val options = listOf(
            AppSettings.DayNightMode.AUTO to stringResource(R.string.settings_theme_auto),
            AppSettings.DayNightMode.DAY to stringResource(R.string.settings_theme_day),
            AppSettings.DayNightMode.NIGHT to stringResource(R.string.settings_theme_night),
        )
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = colors.cardSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textPrimary,
            title = {
                Text(
                    stringResource(R.string.settings_day_night_title),
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    options.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    CockpitAppearancePrefs.save(
                                        context,
                                        CockpitAppearancePrefs.load(context).copy(
                                            dayNightOverride = CockpitDayNightOverride.fromLegacy(mode),
                                        ),
                                    )
                                    dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                                    dayNightMode = mode
                                    showThemeDialog = false
                                }
                                .padding(vertical = 4.dp)
                                .testTag("theme_option_${mode.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = dayNightMode == mode,
                                onClick = {
                                    CockpitAppearancePrefs.save(
                                        context,
                                        CockpitAppearancePrefs.load(context).copy(
                                            dayNightOverride = CockpitDayNightOverride.fromLegacy(mode),
                                        ),
                                    )
                                    dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                                    dayNightMode = mode
                                    showThemeDialog = false
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = colors.accent,
                                    unselectedColor = colors.textSecondary,
                                ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                }
            },
        )
    }

    if (showExitAppDialog) {
        ExitAppConfirmDialog(
            onDismiss = { showExitAppDialog = false },
            onConfirmExit = {
                showExitAppDialog = false
                dev.caraalink.service.AppShutdownController.shutdownAllServicesAndCloseApp(
                    context = context,
                    activity = context as? android.app.Activity,
                )
            },
        )
    }
}

/** The remembered car, with Forget; hidden when there is none. */
@Composable
private fun WirelessCarRow() {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    var car by remember { mutableStateOf(AppSettings.wirelessCar(context)) }
    val name = car?.name ?: return
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(R.string.settings_wireless_car), style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary) },
            supportingContent = { Text(name, color = colors.textSecondary) },
            leadingContent = {
                Box(
                    Modifier.size(40.dp).background(colors.accentSoft, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                }
            },
            trailingContent = {
                TextButton(onClick = {
                    AppSettings.setWirelessCar(context, null)
                    car = null
                }) { Text(stringResource(R.string.settings_forget), fontWeight = FontWeight.Bold, color = colors.warning) }
            },
        )
    }
}

/** A Bento card group holding a few rows. */
@Composable
fun DashGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .bentoCard(cornerRadius = 22.dp),
        content = content,
    )
}

@Composable
fun DashDivider() {
    val colors = CarBeamThemeTokens.colors
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 1.dp,
        color = colors.cardBorder,
    )
}

@Composable
private fun SettingsRow(
    icon: Painter,
    label: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    accentTint: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    val rowTint = accentTint ?: colors.accent
    val rowBg = accentTint?.copy(alpha = 0.14f) ?: colors.accentSoft.copy(alpha = 0.7f)
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
    val own = TextStyle(textDirection = TextDirection.Content, textAlign = side)
    ListItem(
        headlineContent = {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge.merge(own),
                color = accentTint ?: colors.textPrimary,
                fontWeight = FontWeight.Medium,
            )
        },
        supportingContent = supporting?.let { { Text(it, color = colors.textSecondary, style = LocalTextStyle.current.merge(own)) } },
        leadingContent = {
            Box(
                Modifier.size(40.dp).background(rowBg, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = rowTint, modifier = Modifier.size(20.dp))
            }
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.clickable(onClick = onClick),
    )
}
