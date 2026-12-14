package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.preference.PreferenceManager
import dev.caraalink.R
import dev.caraalink.aa.AaReconnectBus
import dev.caraalink.aa.AaServiceDiscovery
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.diagnostics.DeveloperToolsActivity
import dev.caraalink.obd.ObdConnectionManager
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.update.UpdateChecker

private data class ChoiceOption(val value: String, val label: String)

private sealed interface ActivePicker {
    data class Choice(
        val key: String,
        val title: String,
        val options: List<ChoiceOption>,
        val current: String,
        val triggersReconnect: Boolean,
    ) : ActivePicker

    data class Number(
        val key: String,
        val title: String,
        val current: String,
        val triggersReconnect: Boolean,
    ) : ActivePicker
}

/**
 * Full Jetpack Compose replacement for the legacy XML PreferenceScreen, matching
 * CarBeam's Obsidian/Cobalt palette and full multi-language localization while keeping
 * exact SharedPreferences keys for [AppSettings] and [dev.caraalink.settings.CarProfiles].
 */
@Composable
fun AdvancedSettingsScreen(onBack: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    var version by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    val expandedSections = remember {
        mutableStateMapOf(
            "video" to true,
            "aa" to true,
            "audio" to true,
            "connection" to false,
            "debug" to false,
        )
    }
    var picker by remember { mutableStateOf<ActivePicker?>(null) }
    var showProfilesSheet by remember { mutableStateOf(false) }
    var showOverscanDialog by remember { mutableStateOf(false) }
    var showHomeWorkDialog by remember { mutableStateOf(false) }
    var showBtAutoDialog by remember { mutableStateOf(false) }
    var showObdSheet by remember { mutableStateOf(false) }
    var showLayoutEditor by remember { mutableStateOf(false) }
    var showAppearanceStudio by remember { mutableStateOf(false) }
    val obdState by ObdConnectionManager.state.collectAsStateWithLifecycle()

    fun notifyVideoChanged() {
        val reconnect = AaReconnectBus.onVideoSettingsChanged
        if (reconnect != null) {
            Toast.makeText(context, R.string.adv_reconnecting, Toast.LENGTH_SHORT).show()
            reconnect()
        }
    }

    fun putString(key: String, value: String, triggersReconnect: Boolean) {
        if (key == "speed_alert_limit") {
            val parsed = value.toIntOrNull()?.coerceIn(0, 260) ?: 0
            prefs.edit().putInt(key, parsed).apply()
        } else {
            prefs.edit().putString(key, value).apply()
        }
        if (key == "aa_audio_route") {
            dev.caraalink.audio.CarAudioRouter.ensureMediaRoutingReady(context)
            dev.caraalink.audio.CarAudioRouter.refresh(context)
        }
        if (key == "day_night_mode") {
            val curApp = dev.caraalink.settings.CockpitAppearancePrefs.load(context)
            dev.caraalink.settings.CockpitAppearancePrefs.save(
                context,
                curApp.copy(dayNightOverride = dev.caraalink.settings.CockpitDayNightOverride.fromKey(value)),
            )
            dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
        } else if (key == "cockpit_theme") {
            dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
        }
        version++
        if (triggersReconnect) notifyVideoChanged()
    }

    fun putBool(key: String, value: Boolean, triggersReconnect: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        if (key == "pure_android_auto_mode") {
            dev.caraalink.video.CarMediaBridge.setPureAaMode(value)
            dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
            if (value) {
                ObdConnectionManager.disconnect()
            }
        }
        version++
        if (triggersReconnect) notifyVideoChanged()
    }

    val activeConfig = remember(version) { AaServiceDiscovery.configFromSettings(context) }
    val activeProfile = remember(version) { AppSettings.activeCarProfile(context) }
    val carOrient = remember(version) { prefs.getString("car_orientation", "auto") ?: "auto" }
    val resMode = remember(version) { prefs.getString("video_resolution_mode", "auto") ?: "auto" }
    val customW = remember(version) { prefs.getString("video_resolution_custom_width", "") ?: "" }
    val customH = remember(version) { prefs.getString("video_resolution_custom_height", "") ?: "" }
    val fps = remember(version) { prefs.getString("video_frame_rate", "30") ?: "30" }
    val bitrate = remember(version) { prefs.getString("video_bitrate_kbps", "6000") ?: "6000" }
    val dpiAuto = remember(version) { prefs.getBoolean("video_dpi_auto", true) }
    val dpiManual = remember(version) { prefs.getString("video_dpi_manual", "160") ?: "160" }

    val sampleRate = remember(version) { prefs.getString("audio_sample_rate", "48000") ?: "48000" }
    val stereo = remember(version) { prefs.getBoolean("audio_stereo", true) }
    val carBtMic = remember(version) { prefs.getBoolean("use_car_bluetooth_mic", true) }
    val btLowLatency = remember(version) { prefs.getBoolean("aa_audio_low_latency", false) }

    val downscale720 = remember(version) { prefs.getBoolean("video_downscale_720p", true) }
    val fillMode = remember(version) { prefs.getString("aa_fill_mode", "fit") ?: "fit" }
    val audioRoute = remember(version) { prefs.getString("aa_audio_route", "bt_preferred") ?: "bt_preferred" }
    val autoCrop = remember(version) { prefs.getBoolean("aa_auto_crop", true) }
    val appearancePrefs = remember(version) { dev.caraalink.settings.CockpitAppearancePrefs.load(context) }
    val speedUnit = remember(version) { AppSettings.speedUnit(context) }
    val speedAlert = remember(version) { AppSettings.speedAlertLimit(context) }
    val overscan = remember(version) { AppSettings.carOverscan(context) }
    val homeDest = remember(version) { AppSettings.homeDestination(context) }
    val workDest = remember(version) { AppSettings.workDestination(context) }
    val btAutoName = remember(version) { AppSettings.autoConnectBtName(context) }

    val pureAaMode = remember(version) { prefs.getBoolean("pure_android_auto_mode", false) }
    val autoReconnect = remember(version) { prefs.getBoolean("auto_reconnect_usb", true) }
    val drivingDimAuto = remember(version) { prefs.getBoolean("driving_dim_auto", false) }
    val usbRole = remember(version) { prefs.getString("usb_role_override", "auto") ?: "auto" }

    val autoUpdate = remember(version) { prefs.getBoolean("update_auto_check", true) }
    val verboseLog = remember(version) { prefs.getBoolean("debug_verbose_logging", false) }
    val debugOverlay = remember(version) { prefs.getBoolean("debug_overlay", false) }
    val autoCrashLog = remember(version) { prefs.getBoolean("auto_save_crash_log", true) }

    val orientOpts = listOf(
        ChoiceOption("auto", stringResource(R.string.adv_orient_auto)),
        ChoiceOption("landscape", stringResource(R.string.adv_orient_landscape)),
        ChoiceOption("portrait", stringResource(R.string.adv_orient_portrait)),
    )
    val resModeOpts = listOf(
        ChoiceOption("auto", stringResource(R.string.adv_res_auto)),
        ChoiceOption("custom", stringResource(R.string.adv_res_custom)),
    )
    val fpsOpts = listOf(
        ChoiceOption("24", "24 fps"),
        ChoiceOption("30", "30 fps"),
        ChoiceOption("60", "60 fps"),
    )
    val sampleOpts = listOf(
        ChoiceOption("44100", "44.1 kHz"),
        ChoiceOption("48000", "48 kHz"),
    )
    val fillOpts = listOf(
        ChoiceOption("fit", stringResource(R.string.adv_fill_fit)),
        ChoiceOption("fill", stringResource(R.string.adv_fill_fill)),
    )
    val routeOpts = listOf(
        ChoiceOption("bt_preferred", stringResource(R.string.adv_audio_route_bt)),
        ChoiceOption("device_only", stringResource(R.string.adv_audio_route_phone)),
        ChoiceOption("phone_direct", stringResource(R.string.adv_audio_route_direct)),
    )
    val usbOpts = listOf(
        ChoiceOption("auto", stringResource(R.string.adv_usb_auto)),
        ChoiceOption("accessory", stringResource(R.string.adv_usb_accessory)),
        ChoiceOption("host", stringResource(R.string.adv_usb_host)),
    )
    val themeOpts = listOf(
        ChoiceOption("auto", stringResource(R.string.settings_theme_auto)),
        ChoiceOption("day", stringResource(R.string.settings_theme_day)),
        ChoiceOption("night", stringResource(R.string.settings_theme_night)),
    )
    val speedUnitOpts = listOf(
        ChoiceOption("kmh", stringResource(R.string.cockpit_speed_unit_kmh)),
        ChoiceOption("mph", stringResource(R.string.cockpit_speed_unit_mph)),
    )

    val obdAddr = remember(version) { AppSettings.obdDeviceAddress(context) }
    val obdName = remember(version) { AppSettings.obdDeviceName(context) }
    val obdTransport = remember(version) { AppSettings.obdTransportType(context) }
    val telemetryMonitor = remember(context) { CockpitTelemetryMonitor(context) }
    val telemetryState by telemetryMonitor.state.collectAsStateWithLifecycle()

    val q = searchQuery.trim().lowercase()
    fun matches(vararg labels: String): Boolean =
        q.isEmpty() || labels.any { it.lowercase().contains(q) }
    fun sectionVisible(key: String, vararg labels: String): Boolean =
        if (q.isNotEmpty()) labels.any { it.lowercase().contains(q) } else expandedSections[key] != false

    SubScreen(stringResource(R.string.settings_advanced), onBack) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            placeholder = {
                Text(stringResource(R.string.adv_search_hint), color = colors.textSecondary)
            },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.accent)
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close), tint = colors.textSecondary)
                    }
                }
            },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.cardSurface,
                unfocusedContainerColor = colors.cardSurface,
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.cardBorder,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("adv_search_input"),
        )

        val videoTitle = stringResource(R.string.adv_cat_video)
        val orientTitle = stringResource(R.string.adv_car_orientation)
        val resTitle = stringResource(R.string.adv_resolution_mode)
        val wTitle = stringResource(R.string.adv_custom_width)
        val hTitle = stringResource(R.string.adv_custom_height)
        val fpsTitle = stringResource(R.string.adv_frame_rate)
        val bitrateTitle = stringResource(R.string.adv_bitrate)
        val dpiAutoTitle = stringResource(R.string.adv_dpi_auto)
        val dpiManualTitle = stringResource(R.string.adv_dpi_manual)
        if (matches(videoTitle, orientTitle, resTitle, wTitle, hTitle, fpsTitle, bitrateTitle, dpiAutoTitle, dpiManualTitle)) {
            CollapsibleSectionLabel(
                text = videoTitle,
                expanded = sectionVisible("video", orientTitle, resTitle, fpsTitle, bitrateTitle, dpiAutoTitle),
                onToggle = { expandedSections["video"] = !(expandedSections["video"] ?: true) },
            )
            AnimatedVisibility(visible = sectionVisible("video", orientTitle, resTitle, wTitle, hTitle, fpsTitle, bitrateTitle, dpiAutoTitle, dpiManualTitle)) {
                DashGroup {
                    ChoiceRow(
                        title = orientTitle,
                        valueLabel = orientOpts.firstOrNull { it.value == carOrient }?.label ?: carOrient,
                        onClick = { picker = ActivePicker.Choice("car_orientation", orientTitle, orientOpts, carOrient, true) },
                    )
                    DashDivider()
                    ChoiceRow(
                        title = resTitle,
                        valueLabel = resModeOpts.firstOrNull { it.value == resMode }?.label ?: resMode,
                        onClick = { picker = ActivePicker.Choice("video_resolution_mode", resTitle, resModeOpts, resMode, true) },
                    )
                    if (resMode == "custom") {
                        DashDivider()
                        ChoiceRow(
                            title = wTitle,
                            valueLabel = customW.ifBlank { "1920" },
                            onClick = { picker = ActivePicker.Number("video_resolution_custom_width", wTitle, customW, true) },
                        )
                        DashDivider()
                        ChoiceRow(
                            title = hTitle,
                            valueLabel = customH.ifBlank { "720" },
                            onClick = { picker = ActivePicker.Number("video_resolution_custom_height", hTitle, customH, true) },
                        )
                    }
                    DashDivider()
                    ChoiceRow(
                        title = fpsTitle,
                        valueLabel = "$fps fps",
                        onClick = { picker = ActivePicker.Choice("video_frame_rate", fpsTitle, fpsOpts, fps, true) },
                    )
                    DashDivider()
                    ChoiceRow(
                        title = bitrateTitle,
                        valueLabel = "$bitrate kbps",
                        onClick = { picker = ActivePicker.Number("video_bitrate_kbps", bitrateTitle, bitrate, false) },
                    )
                    DashDivider()
                    SwitchRow(
                        title = dpiAutoTitle,
                        subtitle = stringResource(R.string.adv_dpi_current, activeConfig.density),
                        checked = dpiAuto,
                        onCheckedChange = { putBool("video_dpi_auto", it, true) },
                    )
                    if (!dpiAuto) {
                        DashDivider()
                        ChoiceRow(
                            title = dpiManualTitle,
                            valueLabel = "$dpiManual dpi",
                            onClick = { picker = ActivePicker.Number("video_dpi_manual", dpiManualTitle, dpiManual, true) },
                        )
                    }
                }
            }
        }

        val aaCatTitle = stringResource(R.string.adv_cat_aa)
        val obdRowTitle = stringResource(R.string.obd_settings_title)
        val resetTripTitle = stringResource(R.string.adv_trip_reset_title)
        if (matches(
                aaCatTitle,
                obdRowTitle,
                resetTripTitle,
                stringResource(R.string.settings_day_night_title),
                stringResource(R.string.cockpit_theme_title),
                stringResource(R.string.cockpit_studio_title),
                stringResource(R.string.settings_speed_unit_title),
                stringResource(R.string.settings_speed_alert_title),
                stringResource(R.string.overscan_open),
                stringResource(R.string.settings_home_work_title),
                stringResource(R.string.bt_auto_title),
                stringResource(R.string.profiles_title),
                stringResource(R.string.adv_downscale_720p),
                stringResource(R.string.adv_fill_mode),
                stringResource(R.string.adv_audio_route),
                stringResource(R.string.adv_auto_crop),
            )
        ) {
            CollapsibleSectionLabel(
                text = aaCatTitle,
                expanded = sectionVisible("aa", obdRowTitle, resetTripTitle, stringResource(R.string.settings_day_night_title), stringResource(R.string.cockpit_theme_title), stringResource(R.string.cockpit_studio_title), stringResource(R.string.settings_speed_unit_title), stringResource(R.string.settings_speed_alert_title), stringResource(R.string.overscan_open), stringResource(R.string.settings_home_work_title), stringResource(R.string.bt_auto_title), stringResource(R.string.profiles_title), stringResource(R.string.adv_downscale_720p), stringResource(R.string.adv_fill_mode), stringResource(R.string.adv_audio_route), stringResource(R.string.adv_auto_crop)),
                onToggle = { expandedSections["aa"] = !(expandedSections["aa"] ?: true) },
            )
            AnimatedVisibility(visible = sectionVisible("aa", obdRowTitle, resetTripTitle, stringResource(R.string.settings_day_night_title), stringResource(R.string.cockpit_theme_title), stringResource(R.string.cockpit_studio_title), stringResource(R.string.settings_speed_unit_title), stringResource(R.string.settings_speed_alert_title), stringResource(R.string.overscan_open), stringResource(R.string.settings_home_work_title), stringResource(R.string.bt_auto_title), stringResource(R.string.profiles_title), stringResource(R.string.adv_downscale_720p), stringResource(R.string.adv_fill_mode), stringResource(R.string.adv_audio_route), stringResource(R.string.adv_auto_crop))) {
                DashGroup {
                    val obdLabel = when {
                        obdAddr == null -> stringResource(R.string.obd_settings_none)
                        obdState.isConnected -> stringResource(
                            R.string.obd_settings_connected_fmt,
                            obdName ?: obdAddr,
                            obdState.transportUsed.name,
                        )
                        else -> stringResource(
                            R.string.obd_settings_configured_fmt,
                            obdName ?: obdAddr,
                            obdTransport.name,
                        )
                    }
                    ChoiceRow(
                        title = obdRowTitle,
                        valueLabel = obdLabel,
                        onClick = { showObdSheet = true },
                        modifier = Modifier.testTag("adv_obd_row"),
                    )
                    DashDivider()
                    val themeTitle = stringResource(R.string.settings_day_night_title)
                    ChoiceRow(
                        title = themeTitle,
                        valueLabel = themeOpts.firstOrNull { it.value == appearancePrefs.dayNightOverride.key }?.label ?: appearancePrefs.dayNightOverride.key,
                        onClick = { picker = ActivePicker.Choice("day_night_mode", themeTitle, themeOpts, appearancePrefs.dayNightOverride.key, false) },
                        modifier = Modifier.testTag("adv_theme_row"),
                    )
                    DashDivider()
                    val cockpitThemeTitle = stringResource(R.string.cockpit_studio_title)
                    ChoiceRow(
                        title = cockpitThemeTitle,
                        valueLabel = "${stringResource(appearancePrefs.shellStyle.labelRes)} · ${stringResource(appearancePrefs.nightTheme.labelRes)}",
                        onClick = { showAppearanceStudio = true },
                        modifier = Modifier.testTag("adv_cockpit_theme_row"),
                    )
                    DashDivider()
                    val unitLabel = stringResource(if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit_kmh)
                    val speedUnitTitle = stringResource(R.string.settings_speed_unit_title)
                    ChoiceRow(
                        title = speedUnitTitle,
                        valueLabel = unitLabel,
                        onClick = {
                            val cur = if (speedUnit == AppSettings.SpeedUnit.MPH) "mph" else "kmh"
                            picker = ActivePicker.Choice("speed_unit", speedUnitTitle, speedUnitOpts, cur, false)
                        },
                    )
                    DashDivider()
                    val speedAlertTitle = stringResource(R.string.settings_speed_alert_title)
                    ChoiceRow(
                        title = speedAlertTitle,
                        valueLabel = if (speedAlert <= 0) stringResource(R.string.settings_speed_alert_off) else stringResource(R.string.settings_speed_alert_val, speedAlert, unitLabel),
                        onClick = { picker = ActivePicker.Number("speed_alert_limit", speedAlertTitle, speedAlert.toString(), false) },
                    )
                    DashDivider()
                    ChoiceRow(
                        title = stringResource(R.string.cockpit_layout_title),
                        valueLabel = stringResource(R.string.cockpit_edit_layout),
                        onClick = { showLayoutEditor = true },
                        modifier = Modifier.testTag("adv_layout_editor_row"),
                    )
                    DashDivider()
                    ChoiceRow(
                        title = stringResource(R.string.overscan_open),
                        valueLabel = if (overscan.hasAny) "${overscan.top}/${overscan.right}/${overscan.bottom}/${overscan.left} px" else "0 px",
                        onClick = { showOverscanDialog = true },
                    )
                    DashDivider()
                    ChoiceRow(
                        title = stringResource(R.string.settings_home_work_title),
                        valueLabel = if (homeDest.isNotBlank() || workDest.isNotBlank()) {
                            stringResource(
                                R.string.settings_home_work_desc,
                                homeDest.ifBlank { stringResource(R.string.common_unset) },
                                workDest.ifBlank { stringResource(R.string.common_unset) },
                            )
                        } else {
                            stringResource(R.string.settings_home_work_unset)
                        },
                        onClick = { showHomeWorkDialog = true },
                    )
                    DashDivider()
                    ChoiceRow(
                        title = stringResource(R.string.bt_auto_title),
                        valueLabel = if (btAutoName != null) stringResource(R.string.bt_auto_desc_set, btAutoName) else stringResource(R.string.bt_auto_desc_none),
                        onClick = { showBtAutoDialog = true },
                    )
                    DashDivider()
                    ChoiceRow(
                        title = stringResource(R.string.profiles_title),
                        valueLabel = activeProfile.ifBlank { stringResource(R.string.profiles_default) },
                        onClick = { showProfilesSheet = true },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_downscale_720p),
                        subtitle = stringResource(R.string.adv_downscale_720p_desc),
                        checked = downscale720,
                        onCheckedChange = { putBool("video_downscale_720p", it, true) },
                    )
                    DashDivider()
                    val fillTitle = stringResource(R.string.adv_fill_mode)
                    ChoiceRow(
                        title = fillTitle,
                        valueLabel = fillOpts.firstOrNull { it.value == fillMode }?.label ?: fillMode,
                        onClick = { picker = ActivePicker.Choice("aa_fill_mode", fillTitle, fillOpts, fillMode, false) },
                    )
                    DashDivider()
                    val routeTitle = stringResource(R.string.adv_audio_route)
                    ChoiceRow(
                        title = routeTitle,
                        valueLabel = routeOpts.firstOrNull { it.value == audioRoute }?.label ?: audioRoute,
                        onClick = { picker = ActivePicker.Choice("aa_audio_route", routeTitle, routeOpts, audioRoute, false) },
                    )
                    DashDivider()
                    val distUnit = if (speedUnit == AppSettings.SpeedUnit.MPH) "mi" else "km"
                    val distVal = if (speedUnit == AppSettings.SpeedUnit.MPH) {
                        telemetryState.tripDistanceKm * 0.621371
                    } else {
                        telemetryState.tripDistanceKm
                    }
                    ChoiceRow(
                        title = resetTripTitle,
                        valueLabel = String.format(java.util.Locale.US, "%.1f %s", distVal, distUnit),
                        onClick = {
                            CockpitTelemetryMonitor.resetTrip(context)
                            Toast.makeText(context, R.string.adv_trip_reset_done, Toast.LENGTH_SHORT).show()
                        },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_auto_crop),
                        subtitle = stringResource(R.string.adv_auto_crop_desc),
                        checked = autoCrop,
                        onCheckedChange = { putBool("aa_auto_crop", it, true) },
                    )
                }
            }
        }

        val audioCatTitle = stringResource(R.string.adv_cat_audio)
        if (matches(audioCatTitle, stringResource(R.string.adv_sample_rate), stringResource(R.string.adv_stereo), stringResource(R.string.adv_car_bt_mic_title), stringResource(R.string.adv_bt_low_latency_title))) {
            CollapsibleSectionLabel(
                text = audioCatTitle,
                expanded = sectionVisible("audio", stringResource(R.string.adv_sample_rate), stringResource(R.string.adv_stereo), stringResource(R.string.adv_car_bt_mic_title), stringResource(R.string.adv_bt_low_latency_title)),
                onToggle = { expandedSections["audio"] = !(expandedSections["audio"] ?: true) },
            )
            AnimatedVisibility(visible = sectionVisible("audio", stringResource(R.string.adv_sample_rate), stringResource(R.string.adv_stereo), stringResource(R.string.adv_car_bt_mic_title), stringResource(R.string.adv_bt_low_latency_title))) {
                DashGroup {
                    val srTitle = stringResource(R.string.adv_sample_rate)
                    ChoiceRow(
                        title = srTitle,
                        valueLabel = sampleOpts.firstOrNull { it.value == sampleRate }?.label ?: sampleRate,
                        onClick = { picker = ActivePicker.Choice("audio_sample_rate", srTitle, sampleOpts, sampleRate, false) },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_stereo),
                        subtitle = null,
                        checked = stereo,
                        onCheckedChange = { putBool("audio_stereo", it, false) },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_car_bt_mic_title),
                        subtitle = stringResource(R.string.adv_car_bt_mic_desc),
                        checked = carBtMic,
                        onCheckedChange = {
                            putBool("use_car_bluetooth_mic", it, false)
                            dev.caraalink.audio.CarAudioRouter.refresh(context)
                        },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_bt_low_latency_title),
                        subtitle = stringResource(R.string.adv_bt_low_latency_desc),
                        checked = btLowLatency,
                        onCheckedChange = { putBool("aa_audio_low_latency", it, true) },
                    )
                }
            }
        }

        val connCatTitle = stringResource(R.string.adv_cat_connection)
        val pureAaTitle = stringResource(R.string.pure_aa_mode_title)
        if (matches(connCatTitle, pureAaTitle, stringResource(R.string.adv_auto_reconnect), stringResource(R.string.driving_dim_auto_title), stringResource(R.string.adv_usb_role))) {
            CollapsibleSectionLabel(
                text = connCatTitle,
                expanded = sectionVisible("connection", pureAaTitle, stringResource(R.string.adv_auto_reconnect), stringResource(R.string.driving_dim_auto_title), stringResource(R.string.adv_usb_role)),
                onToggle = { expandedSections["connection"] = !(expandedSections["connection"] ?: true) },
            )
            AnimatedVisibility(visible = sectionVisible("connection", pureAaTitle, stringResource(R.string.adv_auto_reconnect), stringResource(R.string.driving_dim_auto_title), stringResource(R.string.adv_usb_role))) {
                DashGroup {
                    SwitchRow(
                        title = pureAaTitle,
                        subtitle = stringResource(R.string.pure_aa_mode_desc),
                        checked = pureAaMode,
                        onCheckedChange = { putBool("pure_android_auto_mode", it, false) },
                        modifier = Modifier.testTag("adv_pure_aa_row"),
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_auto_reconnect),
                        subtitle = stringResource(R.string.adv_auto_reconnect_desc),
                        checked = autoReconnect,
                        onCheckedChange = { putBool("auto_reconnect_usb", it, false) },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.driving_dim_auto_title),
                        subtitle = stringResource(R.string.driving_dim_auto_desc),
                        checked = drivingDimAuto,
                        onCheckedChange = { putBool("driving_dim_auto", it, false) },
                    )
                    DashDivider()
                    val usbTitle = stringResource(R.string.adv_usb_role)
                    ChoiceRow(
                        title = usbTitle,
                        valueLabel = usbOpts.firstOrNull { it.value == usbRole }?.label ?: usbRole,
                        onClick = { picker = ActivePicker.Choice("usb_role_override", usbTitle, usbOpts, usbRole, false) },
                    )
                }
            }
        }

        val debugCatTitle = stringResource(R.string.adv_cat_debug)
        if (matches(debugCatTitle, stringResource(R.string.adv_update_auto), stringResource(R.string.settings_updates), stringResource(R.string.adv_verbose_log), stringResource(R.string.adv_debug_overlay), stringResource(R.string.adv_auto_crash_log), stringResource(R.string.adv_dev_tools))) {
            CollapsibleSectionLabel(
                text = debugCatTitle,
                expanded = sectionVisible("debug", stringResource(R.string.adv_update_auto), stringResource(R.string.settings_updates), stringResource(R.string.adv_verbose_log), stringResource(R.string.adv_debug_overlay), stringResource(R.string.adv_auto_crash_log), stringResource(R.string.adv_dev_tools)),
                onToggle = { expandedSections["debug"] = !(expandedSections["debug"] ?: true) },
            )
            AnimatedVisibility(visible = sectionVisible("debug", stringResource(R.string.adv_update_auto), stringResource(R.string.settings_updates), stringResource(R.string.adv_verbose_log), stringResource(R.string.adv_debug_overlay), stringResource(R.string.adv_auto_crash_log), stringResource(R.string.adv_dev_tools))) {
                DashGroup {
                    SwitchRow(
                        title = stringResource(R.string.adv_update_auto),
                        subtitle = null,
                        checked = autoUpdate,
                        onCheckedChange = { putBool("update_auto_check", it, false) },
                    )
                    DashDivider()
                    ChoiceRow(
                        title = stringResource(R.string.settings_updates),
                        valueLabel = stringResource(R.string.adv_check_now),
                        onClick = { UpdateChecker.checkNow(context, manual = true) },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_verbose_log),
                        subtitle = stringResource(R.string.adv_verbose_log_desc),
                        checked = verboseLog,
                        onCheckedChange = { putBool("debug_verbose_logging", it, false) },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_debug_overlay),
                        subtitle = stringResource(R.string.adv_debug_overlay_desc),
                        checked = debugOverlay,
                        onCheckedChange = { putBool("debug_overlay", it, false) },
                    )
                    DashDivider()
                    SwitchRow(
                        title = stringResource(R.string.adv_auto_crash_log),
                        subtitle = stringResource(R.string.adv_auto_crash_log_desc),
                        checked = autoCrashLog,
                        onCheckedChange = { putBool("auto_save_crash_log", it, false) },
                    )
                    DashDivider()
                    ChoiceRow(
                        title = stringResource(R.string.adv_dev_tools),
                        valueLabel = stringResource(R.string.adv_dev_tools_desc),
                        onClick = { context.startActivity(Intent(context, DeveloperToolsActivity::class.java)) },
                        modifier = Modifier.testTag("adv_dev_tools_row"),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    when (val current = picker) {
        is ActivePicker.Choice -> {
            AlertDialog(
                onDismissRequest = { picker = null },
                containerColor = colors.cardSurface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textPrimary,
                title = { Text(current.title, fontWeight = FontWeight.Bold) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        for (opt in current.options) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        putString(current.key, opt.value, current.triggersReconnect)
                                        picker = null
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = opt.value == current.current,
                                    onClick = {
                                        putString(current.key, opt.value, current.triggersReconnect)
                                        picker = null
                                    },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = colors.accent,
                                        unselectedColor = colors.textSecondary,
                                    ),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(opt.label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { picker = null }) {
                        Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                    }
                },
            )
        }
        is ActivePicker.Number -> {
            var draft by remember(current.key) { mutableStateOf(current.current) }
            AlertDialog(
                onDismissRequest = { picker = null },
                containerColor = colors.cardSurface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textPrimary,
                title = { Text(current.title, fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.filter(Char::isDigit) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.cardBorder,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (draft.isNotBlank()) {
                            putString(current.key, draft, current.triggersReconnect)
                        }
                        picker = null
                    }) {
                        Text(stringResource(R.string.action_save), color = colors.accent, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { picker = null }) {
                        Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                    }
                },
            )
        }
        null -> Unit
    }

    if (showProfilesSheet) {
        CarProfilesSheet(
            onDismiss = { showProfilesSheet = false },
            onProfileChanged = { version++ },
        )
    }
    if (showOverscanDialog) {
        OverscanCalibrationDialog(
            onDismiss = { showOverscanDialog = false },
            onSaved = { version++ },
        )
    }
    if (showHomeWorkDialog) {
        HomeWorkNavDialog(
            onDismiss = { showHomeWorkDialog = false },
            onSaved = { version++ },
        )
    }
    if (showBtAutoDialog) {
        BtAutoConnectDialog(
            onDismiss = { showBtAutoDialog = false },
            onSaved = { version++ },
        )
    }
    if (showObdSheet) {
        ObdSettingsSheet(
            onDismiss = { showObdSheet = false },
            onSaved = { version++ },
        )
    }
    if (showLayoutEditor) {
        CockpitLayoutEditorDialog(
            onDismiss = {
                showLayoutEditor = false
                version++
            },
        )
    }
    if (showAppearanceStudio) {
        CockpitAppearanceStudioDialog(
            onDismiss = {
                showAppearanceStudio = false
                version++
            },
        )
    }
}

@Composable
private fun CollapsibleSectionLabel(
    text: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onToggle)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text.uppercase(),
            color = colors.accent,
            fontFamily = OutfitFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.4.sp,
        )
        Icon(
            if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = colors.accent,
        )
    }
}

@Composable
private fun ChoiceRow(
    title: String,
    valueLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    Row(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(valueLabel, style = MaterialTheme.typography.bodySmall, color = colors.accent)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    Row(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.canvas,
                uncheckedBorderColor = colors.cardBorder,
            ),
        )
    }
}
