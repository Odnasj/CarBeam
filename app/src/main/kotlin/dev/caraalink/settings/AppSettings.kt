package dev.caraalink.settings

import dev.caraalink.wireless.RememberedCar
import android.content.Context
import androidx.preference.PreferenceManager

/**
 * Typed reads over the preferences declared in res/xml/root_preferences.xml.
 * Nothing in the capture/protocol pipeline consumes these yet — they're wired
 * up as that code lands (see claude/roadmap.md Phase 2/3). Keys here must
 * stay in sync with root_preferences.xml.
 */
object AppSettings {

    enum class ResolutionMode { AUTO, CUSTOM }
    enum class UsbRoleOverride { AUTO, FORCE_ACCESSORY, FORCE_HOST }
    enum class AaAudioRoute { BT_PREFERRED, DEVICE_ONLY, PHONE_DIRECT }
    enum class CarOrientation { AUTO, LANDSCAPE, PORTRAIT }
    enum class AaFillMode { FIT, FILL }

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    fun languageSelected(context: Context): Boolean = prefs(context).getBoolean("language_selected", false)
    fun setLanguageSelected(context: Context, value: Boolean) = prefs(context).edit().putBoolean("language_selected", value).apply()
    fun languageTag(context: Context): String = prefs(context).getString("app_language_tag", "") ?: ""
    fun setLanguageTag(context: Context, tag: String) = prefs(context).edit().putString("app_language_tag", tag).apply()

    fun setupComplete(context: Context): Boolean = prefs(context).getBoolean("setup_complete", false)
    fun setSetupComplete(context: Context, value: Boolean) = prefs(context).edit().putBoolean("setup_complete", value).apply()
    fun devModeConfirmed(context: Context): Boolean = prefs(context).getBoolean("dev_mode_confirmed", false)
    fun setDevModeConfirmed(context: Context, value: Boolean) = prefs(context).edit().putBoolean("dev_mode_confirmed", value).apply()
    fun carConnectedOnce(context: Context): Boolean = prefs(context).getBoolean("car_connected_once", false)
    fun setCarConnectedOnce(context: Context) = prefs(context).edit().putBoolean("car_connected_once", true).apply()

    fun tutorialCompleted(context: Context): Boolean = prefs(context).getBoolean("tutorial_completed", false)
    fun setTutorialCompleted(context: Context, value: Boolean) = prefs(context).edit().putBoolean("tutorial_completed", value).apply()
    fun activeCarProfile(context: Context): String = prefs(context).getString("active_car_profile", "") ?: ""
    fun setActiveCarProfile(context: Context, name: String) = prefs(context).edit().putString("active_car_profile", name).apply()
    fun defaultCarImageMode(context: Context): String = prefs(context).getString("default_car_image_mode", "auto") ?: "auto"
    fun setDefaultCarImageMode(context: Context, mode: String) = prefs(context).edit().putString("default_car_image_mode", mode).apply()
    fun defaultCarImagePath(context: Context): String = prefs(context).getString("default_car_image_path", "") ?: ""
    fun setDefaultCarImagePath(context: Context, path: String) = prefs(context).edit().putString("default_car_image_path", path).apply()
    fun dashboardConfigJson(context: Context): String = prefs(context).getString("dashboard_config_json", "") ?: ""
    fun setDashboardConfigJson(context: Context, json: String) = prefs(context).edit().putString("dashboard_config_json", json).apply()

    fun supportHelped(context: Context): Boolean = prefs(context).getBoolean("support_helped", false)
    fun setSupportHelped(context: Context) = prefs(context).edit().putBoolean("support_helped", true).apply()
    fun supported(context: Context): Boolean = prefs(context).getBoolean("support_supported", false)
    fun setSupported(context: Context) = prefs(context).edit().putBoolean("support_supported", true).apply()
    fun supportPaypalUrl(context: Context): String = prefs(context).getString("support_paypal_url", "") ?: ""
    fun setSupportPaypalUrl(context: Context, url: String) = prefs(context).edit().putString("support_paypal_url", url.trim()).apply()
    fun supportPopupShownAt(context: Context): Long = prefs(context).getLong("support_popup_shown_at", 0L)
    fun setSupportPopupShownAt(context: Context, at: Long) = prefs(context).edit().putLong("support_popup_shown_at", at).apply()
    fun supportCarPageShownAt(context: Context): Long = prefs(context).getLong("support_car_page_shown_at", 0L)
    fun setSupportCarPageShownAt(context: Context, at: Long) = prefs(context).edit().putLong("support_car_page_shown_at", at).apply()

    /** Developer tools: as if Android Auto just worked and no ask was ever shown. */
    fun resetSupportAsks(context: Context) = prefs(context).edit()
        .putBoolean("support_helped", true).putBoolean("support_supported", false)
        .putLong("support_popup_shown_at", 0L).putLong("support_car_page_shown_at", 0L).apply()

    fun wirelessCar(context: Context): RememberedCar? {
        val p = prefs(context)
        val address = p.getString("wireless_car_address", null) ?: return null
        return RememberedCar(p.getString("wireless_car_name", null) ?: address, address)
    }

    fun setWirelessCar(context: Context, car: RememberedCar?) = prefs(context).edit()
        .putString("wireless_car_name", car?.name).putString("wireless_car_address", car?.address).apply()

    fun lastHotspotCarIp(context: Context): String? =
        prefs(context).getString("wireless_last_hotspot_ip", null)?.trim()?.takeIf { it.isNotEmpty() }

    fun setLastHotspotCarIp(context: Context, ip: String?) =
        prefs(context).edit().putString("wireless_last_hotspot_ip", ip?.trim()?.takeIf { it.isNotEmpty() }).apply()

    fun resolutionMode(context: Context): ResolutionMode =
        when (prefs(context).getString("video_resolution_mode", "auto")) {
            "custom" -> ResolutionMode.CUSTOM
            else -> ResolutionMode.AUTO
        }

    /** Only meaningful when [resolutionMode] is CUSTOM; null falls back to AUTO behavior. */
    fun customResolution(context: Context): Pair<Int, Int>? {
        val w = prefs(context).getString("video_resolution_custom_width", null)?.toIntOrNull()
        val h = prefs(context).getString("video_resolution_custom_height", null)?.toIntOrNull()
        return if (w != null && h != null) w to h else null
    }

    /**
     * Shape of the actual head unit panel -- picks which AA resolution set
     * is valid. Defaults to AUTO, which goes by what the car itself reported
     * in its `CONFIG_CAPTURE` ([dev.caraalink.link.CarScreenInfo]); the
     * manual landscape/portrait options stay for when that hasn't happened
     * yet (e.g. the on-phone preview before ever connecting to a car) or the
     * car is wrong/unavailable.
     */
    fun carOrientation(context: Context): CarOrientation =
        when (prefs(context).getString("car_orientation", "auto")) {
            "landscape" -> CarOrientation.LANDSCAPE
            "portrait" -> CarOrientation.PORTRAIT
            else -> CarOrientation.AUTO
        }

    fun frameRate(context: Context): Int =
        prefs(context).getString("video_frame_rate", "30")?.toIntOrNull() ?: 30

    fun videoBitrateKbps(context: Context): Int =
        prefs(context).getString("video_bitrate_kbps", "6000")?.toIntOrNull() ?: 6000

    /**
     * Auto-detect replicates the exact formula CarDisplay.attach() already
     * uses for the car's own virtual display -- scaled off the video's own
     * [width]x[height], not the phone's screen density (that sized the car
     * home screen correctly; the phone's own density has nothing to do with
     * how big things render on the car's panel). Manual is a straight AA
     * `density` value.
     */
    fun videoDpi(context: Context, width: Int, height: Int): Int {
        if (videoDpiAuto(context)) {
            return (minOf(width, height) / 720f * 213).toInt().coerceIn(120, 320)
        }
        return manualVideoDpi(context)
    }

    /** True if the auto-DPI formula is in use; false means a manual value was set. */
    fun videoDpiAuto(context: Context): Boolean = prefs(context).getBoolean("video_dpi_auto", true)

    fun manualVideoDpi(context: Context): Int =
        prefs(context).getString("video_dpi_manual", "160")?.toIntOrNull() ?: 160

    fun audioSampleRateHz(context: Context): Int =
        prefs(context).getString("audio_sample_rate", "48000")?.toIntOrNull() ?: 48000

    fun audioStereo(context: Context): Boolean =
        prefs(context).getBoolean("audio_stereo", true)

    fun autoReconnectUsb(context: Context): Boolean =
        prefs(context).getBoolean("auto_reconnect_usb", true)

    /** Debug-only. USB role is CONFIRMED (phone = accessory) — see claude/roadmap.md. */
    fun usbRoleOverride(context: Context): UsbRoleOverride =
        when (prefs(context).getString("usb_role_override", "auto")) {
            "accessory" -> UsbRoleOverride.FORCE_ACCESSORY
            "host" -> UsbRoleOverride.FORCE_HOST
            else -> UsbRoleOverride.AUTO
        }

    fun verboseLogging(context: Context): Boolean =
        prefs(context).getBoolean("debug_verbose_logging", false)

    fun debugOverlay(context: Context): Boolean =
        prefs(context).getBoolean("debug_overlay", false)

    fun autoSaveCrashLog(context: Context): Boolean =
        prefs(context).getBoolean("auto_save_crash_log", true)

    /**
     * When on (default), `AaServiceDiscovery.configFromSettings()` computes
     * `width_margin`/`height_margin` automatically from the car's real
     * reported screen size (CarScreenInfo) vs. the chosen AA resolution's
     * aspect ratio, instead of leaving it at 0 (plain letterbox/pillarbox)
     * or requiring a manually-typed debug value. The per-side-vs-total
     * semantics of the wire field are still unconfirmed (claude/roadmap.md)
     * -- turn this off if a live test shows the crop going the wrong way.
     */
    fun aaAutoCrop(context: Context): Boolean =
        prefs(context).getBoolean("aa_auto_crop", true)

    /**
     * Separate from Custom resolution (which is an exact owner-typed WxH):
     * a one-tap "send AA a smaller frame" toggle. AA's own adaptive bitrate
     * is out of our control (confirmed: no bitrate field in its
     * VideoConfiguration proto at all -- see AaServiceDiscovery docs), so
     * the one lever left for blockiness is fewer pixels per frame at the
     * same bitrate. Only applies to the plain auto-resolution path --
     * Custom resolution still wins outright when it's set.
     */
    fun videoDownscale720p(context: Context): Boolean =
        prefs(context).getBoolean("video_downscale_720p", true)

    /** Moves every install once onto 720p at 30 fps, which tested much faster than 1080p at 60. */
    fun applyFastVideoDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("fast_video_defaults", false)) return
        p.edit().putBoolean("video_downscale_720p", true).putString("video_frame_rate", "30")
            .putBoolean("fast_video_defaults", true).apply()
    }

    /**
     * AA only offers 9 fixed resolutions (see AaServiceDiscovery), none of
     * which matches CarbitLink's own 2.67:1 panel (confirmed: 1920x720) --
     * so AA's video can never exactly fill that screen no matter which of
     * the 9 is picked. FIT (default) letterboxes/pillarboxes so nothing is
     * ever cropped; FILL scales up to cover the whole panel at the cost of
     * clipping some of AA's UI off the top/bottom or sides.
     */
    fun aaFillMode(context: Context): AaFillMode =
        when (prefs(context).getString("aa_fill_mode", "fit")) {
            "fill" -> AaFillMode.FILL
            else -> AaFillMode.FIT
        }

    fun aaAudioRoute(context: Context): AaAudioRoute =
        when (prefs(context).getString("aa_audio_route", "bt_preferred")) {
            "device_only" -> AaAudioRoute.DEVICE_ONLY
            "phone_direct" -> AaAudioRoute.PHONE_DIRECT
            else -> AaAudioRoute.BT_PREFERRED
        }

    fun setAaAudioRoute(context: Context, route: AaAudioRoute) {
        val raw = when (route) {
            AaAudioRoute.BT_PREFERRED -> "bt_preferred"
            AaAudioRoute.DEVICE_ONLY -> "device_only"
            AaAudioRoute.PHONE_DIRECT -> "phone_direct"
        }
        prefs(context).edit().putString("aa_audio_route", raw).apply()
    }

    /** Moves installs onto Bluetooth-preferred routing once so car Bluetooth receives AA/media audio automatically. */
    fun applyAudioRoutingDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("bt_audio_default_v2", false)) return
        val existing = p.getString("aa_audio_route", null)
        val editor = p.edit().putBoolean("bt_audio_default_v2", true)
        if (existing == null || existing == "phone_direct") {
            editor.putString("aa_audio_route", "bt_preferred")
        }
        editor.apply()
    }

    fun updateAutoCheck(context: Context): Boolean =
        prefs(context).getBoolean("update_auto_check", true)

    fun drivingDimAuto(context: Context): Boolean =
        prefs(context).getBoolean("driving_dim_auto", false)

    fun setDrivingDimAuto(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("driving_dim_auto", value).apply()

    enum class AutoLaunchTarget { ANDROID_AUTO, COCKPIT, PHONE_STAY }
    enum class SpeedUnit { KMH, MPH }
    enum class DayNightMode { AUTO, DAY, NIGHT }
    enum class PreferredNavApp { SYSTEM, MAPS, WAZE }

    data class OverscanInsets(
        val top: Int = 0,
        val bottom: Int = 0,
        val left: Int = 0,
        val right: Int = 0,
    ) {
        val hasAny: Boolean get() = top > 0 || bottom > 0 || left > 0 || right > 0
    }

    fun autoConnectBtAddress(context: Context): String? =
        prefs(context).getString("auto_connect_bt_address", null)?.takeIf { it.isNotBlank() }

    fun autoConnectBtName(context: Context): String? =
        prefs(context).getString("auto_connect_bt_name", null)?.takeIf { it.isNotBlank() }

    fun setAutoConnectBt(context: Context, address: String?, name: String?) {
        prefs(context).edit()
            .putString("auto_connect_bt_address", address?.trim()?.takeIf { it.isNotEmpty() })
            .putString("auto_connect_bt_name", name?.trim()?.takeIf { it.isNotEmpty() })
            .apply()
    }

    fun pureAndroidAutoMode(context: Context): Boolean =
        prefs(context).getBoolean("pure_android_auto_mode", false)

    fun setPureAndroidAutoMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("pure_android_auto_mode", enabled).apply()
    }

    internal fun resolveLaunchTarget(
        pureAaMode: Boolean,
        configuredTarget: AutoLaunchTarget,
    ): AutoLaunchTarget = if (pureAaMode) AutoLaunchTarget.ANDROID_AUTO else configuredTarget

    fun effectiveAutoLaunchTarget(context: Context): AutoLaunchTarget =
        resolveLaunchTarget(pureAndroidAutoMode(context), autoLaunchTarget(context))

    internal fun isCockpitLauncherAllowed(pureAaMode: Boolean): Boolean = !pureAaMode

    internal fun shouldRunBackgroundTelemetry(pureAaMode: Boolean, carConnected: Boolean): Boolean =
        !(pureAaMode && carConnected)

    internal fun shouldStartObdAutoConnect(pureAaMode: Boolean): Boolean = !pureAaMode

    fun autoLaunchTarget(context: Context): AutoLaunchTarget =
        when (prefs(context).getString("auto_launch_target", "android_auto")) {
            "cockpit" -> AutoLaunchTarget.COCKPIT
            "phone_stay" -> AutoLaunchTarget.PHONE_STAY
            else -> AutoLaunchTarget.ANDROID_AUTO
        }

    fun setAutoLaunchTarget(context: Context, target: AutoLaunchTarget) {
        val raw = when (target) {
            AutoLaunchTarget.ANDROID_AUTO -> "android_auto"
            AutoLaunchTarget.COCKPIT -> "cockpit"
            AutoLaunchTarget.PHONE_STAY -> "phone_stay"
        }
        prefs(context).edit().putString("auto_launch_target", raw).apply()
    }

    fun useCarBluetoothMic(context: Context): Boolean =
        prefs(context).getBoolean("use_car_bluetooth_mic", true)

    fun setUseCarBluetoothMic(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean("use_car_bluetooth_mic", enabled).apply()

    fun btAudioLowLatency(context: Context): Boolean =
        prefs(context).getBoolean("aa_audio_low_latency", false)

    fun setBtAudioLowLatency(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean("aa_audio_low_latency", enabled).apply()

    fun voiceFeedbackTts(context: Context): Boolean =
        prefs(context).getBoolean("voice_feedback_tts", true)

    fun setVoiceFeedbackTts(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean("voice_feedback_tts", enabled).apply()

    fun customVoiceCommandsJson(context: Context): String =
        prefs(context).getString("custom_voice_commands_json", "") ?: ""

    fun setCustomVoiceCommandsJson(context: Context, json: String) =
        prefs(context).edit().putString("custom_voice_commands_json", json).apply()

    fun speedUnit(context: Context): SpeedUnit =
        when (prefs(context).getString("speed_unit", "kmh")) {
            "mph" -> SpeedUnit.MPH
            else -> SpeedUnit.KMH
        }

    fun setSpeedUnit(context: Context, unit: SpeedUnit) {
        prefs(context).edit().putString("speed_unit", if (unit == SpeedUnit.MPH) "mph" else "kmh").apply()
    }

    /** Alert limit in the currently selected [speedUnit] (`0` disables speed alert). */
    fun speedAlertLimit(context: Context): Int =
        prefs(context).getInt("speed_alert_limit", 0).coerceIn(0, 260)

    fun setSpeedAlertLimit(context: Context, limit: Int) =
        prefs(context).edit().putInt("speed_alert_limit", limit.coerceIn(0, 260)).apply()

    fun dayNightMode(context: Context): DayNightMode =
        when (prefs(context).getString("day_night_mode", "auto")) {
            "day" -> DayNightMode.DAY
            "night" -> DayNightMode.NIGHT
            else -> DayNightMode.AUTO
        }

    fun setDayNightMode(context: Context, mode: DayNightMode) {
        val raw = when (mode) {
            DayNightMode.AUTO -> "auto"
            DayNightMode.DAY -> "day"
            DayNightMode.NIGHT -> "night"
        }
        prefs(context).edit().putString("day_night_mode", raw).apply()
    }

    fun homeDestination(context: Context): String =
        prefs(context).getString("nav_home_destination", "") ?: ""

    fun setHomeDestination(context: Context, query: String) =
        prefs(context).edit().putString("nav_home_destination", query.trim()).apply()

    fun workDestination(context: Context): String =
        prefs(context).getString("nav_work_destination", "") ?: ""

    fun setWorkDestination(context: Context, query: String) =
        prefs(context).edit().putString("nav_work_destination", query.trim()).apply()

    fun preferredNavApp(context: Context): PreferredNavApp =
        when (prefs(context).getString("nav_preferred_app", "system")) {
            "maps" -> PreferredNavApp.MAPS
            "waze" -> PreferredNavApp.WAZE
            else -> PreferredNavApp.SYSTEM
        }

    fun setPreferredNavApp(context: Context, app: PreferredNavApp) {
        val raw = when (app) {
            PreferredNavApp.SYSTEM -> "system"
            PreferredNavApp.MAPS -> "maps"
            PreferredNavApp.WAZE -> "waze"
        }
        prefs(context).edit().putString("nav_preferred_app", raw).apply()
    }

    enum class CockpitTheme(val key: String) {
        AUTO("auto"),
        CLARITY_LIGHT("clarity_light"),
        OBSIDIAN_DARK("obsidian_dark"),
        COBALT_PRO("cobalt_pro"),
        CARBON_EMERALD_PRO("carbon_emerald_pro"),
        ;

        companion object {
            fun fromKey(raw: String?): CockpitTheme = when (raw?.trim()?.lowercase()) {
                "clarity_light", "daylight" -> CLARITY_LIGHT
                "obsidian_dark", "cosmos", "sunset" -> OBSIDIAN_DARK
                "cobalt_pro", "blueprint" -> COBALT_PRO
                "carbon_emerald_pro", "aurora" -> CARBON_EMERALD_PRO
                else -> AUTO
            }
        }
    }

    fun cockpitTheme(context: Context): CockpitTheme =
        CockpitTheme.fromKey(prefs(context).getString("cockpit_theme", "auto"))

    fun setCockpitTheme(context: Context, theme: CockpitTheme) {
        prefs(context).edit().putString("cockpit_theme", theme.key).apply()
    }

    fun carPaintColorKey(context: Context): String =
        prefs(context).getString("car_paint_color", "dark_blue") ?: "dark_blue"

    fun setCarPaintColorKey(context: Context, key: String) {
        prefs(context).edit().putString("car_paint_color", key).apply()
    }

    fun geelyModelKey(context: Context): String =
        prefs(context).getString("geely_model_key", "auto") ?: "auto"

    fun setGeelyModelKey(context: Context, key: String) {
        prefs(context).edit().putString("geely_model_key", key).apply()
    }

    fun preferOfficialGeely360(context: Context): Boolean =
        prefs(context).getBoolean("prefer_official_geely_360", true)

    fun setPreferOfficialGeely360(context: Context, preferOfficial: Boolean) {
        prefs(context).edit().putBoolean("prefer_official_geely_360", preferOfficial).apply()
    }

    fun carOverscan(context: Context): OverscanInsets {
        val p = prefs(context)
        return OverscanInsets(
            top = p.getInt("car_overscan_top", 0).coerceIn(0, 120),
            bottom = p.getInt("car_overscan_bottom", 0).coerceIn(0, 120),
            left = p.getInt("car_overscan_left", 0).coerceIn(0, 120),
            right = p.getInt("car_overscan_right", 0).coerceIn(0, 120),
        )
    }

    fun setCarOverscan(context: Context, insets: OverscanInsets) {
        prefs(context).edit()
            .putInt("car_overscan_top", insets.top.coerceIn(0, 120))
            .putInt("car_overscan_bottom", insets.bottom.coerceIn(0, 120))
            .putInt("car_overscan_left", insets.left.coerceIn(0, 120))
            .putInt("car_overscan_right", insets.right.coerceIn(0, 120))
            .apply()
    }

    enum class ObdTransportType(val key: String) {
        AUTO("auto"),
        CLASSIC("classic"),
        BLE("ble"),
        ;

        companion object {
            fun fromKey(raw: String?): ObdTransportType = when (raw?.trim()?.lowercase()) {
                "classic" -> CLASSIC
                "ble" -> BLE
                else -> AUTO
            }
        }
    }

    fun obdDeviceAddress(context: Context): String? =
        prefs(context).getString("obd_device_address", null)?.trim()?.takeIf { it.isNotEmpty() }

    fun obdDeviceName(context: Context): String? =
        prefs(context).getString("obd_device_name", null)?.trim()?.takeIf { it.isNotEmpty() }

    fun setObdDevice(context: Context, address: String?, name: String?, transport: ObdTransportType = ObdTransportType.AUTO) {
        prefs(context).edit()
            .putString("obd_device_address", address?.trim()?.takeIf { it.isNotEmpty() })
            .putString("obd_device_name", name?.trim()?.takeIf { it.isNotEmpty() })
            .putString("obd_transport_type", transport.key)
            .apply()
    }

    fun obdTransportType(context: Context): ObdTransportType =
        ObdTransportType.fromKey(prefs(context).getString("obd_transport_type", "auto"))

    fun setObdTransportType(context: Context, transport: ObdTransportType) {
        prefs(context).edit().putString("obd_transport_type", transport.key).apply()
    }

    fun obdAutoConnect(context: Context): Boolean =
        prefs(context).getBoolean("obd_auto_connect", true)

    fun setObdAutoConnect(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("obd_auto_connect", enabled).apply()
    }

    fun obdKeepMotorTabVisible(context: Context): Boolean =
        prefs(context).getBoolean("obd_keep_motor_tab_visible", false)

    fun setObdKeepMotorTabVisible(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("obd_keep_motor_tab_visible", enabled).apply()
    }

    fun cockpitLayoutJson(context: Context): String =
        prefs(context).getString("cockpit_layout_prefs_json", "") ?: ""

    fun setCockpitLayoutJson(context: Context, json: String) {
        prefs(context).edit().putString("cockpit_layout_prefs_json", json).apply()
    }

    fun cockpitAppearanceJson(context: Context): String =
        prefs(context).getString("cockpit_appearance_prefs_json", "") ?: ""

    fun setCockpitAppearanceJson(context: Context, json: String) {
        prefs(context).edit().putString("cockpit_appearance_prefs_json", json).apply()
    }
}
