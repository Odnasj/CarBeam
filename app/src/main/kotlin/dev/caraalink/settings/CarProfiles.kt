package dev.caraalink.settings

import android.content.Context
import org.json.JSONObject

data class CarProfileMeta(
    val name: String,
    val summary: String,
    val linkedCarAddress: String? = null,
    val linkedCarName: String? = null,
    val imageMode: String = "auto",
    val imagePath: String? = null,
)

/**
 * Named snapshots of per-car video/AA settings (orientation, resolution, FPS,
 * bitrate, DPI, fill mode, audio route), plus optional wireless car binding for
 * automatic profile switching when connecting wirelessly.
 */
object CarProfiles {
    private const val PREFS_FILE = "car_profiles"
    private const val KEY_LINKED_ADDRESS = "_linked_car_address"
    private const val KEY_LINKED_NAME = "_linked_car_name"
    private const val KEY_IMAGE_MODE = "_car_image_mode"
    private const val KEY_IMAGE_PATH = "_car_image_path"

    private val PROFILE_KEYS = listOf(
        "car_orientation",
        "video_resolution_mode",
        "video_resolution_custom_width",
        "video_resolution_custom_height",
        "video_frame_rate",
        "video_bitrate_kbps",
        "video_dpi_auto",
        "video_dpi_manual",
        "aa_fill_mode",
        "aa_audio_route",
        "video_downscale_720p",
        "aa_auto_crop",
        "car_overscan_top",
        "car_overscan_bottom",
        "car_overscan_left",
        "car_overscan_right",
        "aa_audio_low_latency",
        "cockpit_theme",
        "cockpit_appearance_prefs_json",
        "cockpit_layout_prefs_json",
        "car_paint_color",
        "geely_model_key",
        "prefer_official_geely_360",
    )

    data class GeelyScreenPreset(
        val id: String,
        val profileName: String,
        val subtitle: String,
        val orientation: String,
        val resolutionMode: String,
        val customWidth: String = "",
        val customHeight: String = "",
        val downscale720p: Boolean = true,
        val frameRate: String = "30",
        val dpiAuto: Boolean = false,
        val dpiManual: String = "180",
        val fillMode: String = "fit",
        val autoCrop: Boolean = true,
        val geelyModelKey: String? = null,
    )

    val GEELY_PRESETS = listOf(
        GeelyScreenPreset(
            id = "coolray",
            profileName = "Geely Coolray",
            subtitle = "720p · 30fps · 180 dpi · Fit",
            orientation = "landscape",
            resolutionMode = "auto",
            downscale720p = true,
            frameRate = "30",
            dpiAuto = false,
            dpiManual = "180",
            fillMode = "fit",
            autoCrop = true,
            geelyModelKey = "coolray",
        ),
        GeelyScreenPreset(
            id = "coolray_lite",
            profileName = "Geely Coolray Lite",
            subtitle = "720p · 30fps · 170 dpi · Fill",
            orientation = "landscape",
            resolutionMode = "auto",
            downscale720p = true,
            frameRate = "30",
            dpiAuto = false,
            dpiManual = "170",
            fillMode = "fill",
            autoCrop = true,
            geelyModelKey = "coolray-lite",
        ),
        GeelyScreenPreset(
            id = "emgrand",
            profileName = "Geely Emgrand",
            subtitle = "720p · 30fps · 180 dpi · Fit",
            orientation = "landscape",
            resolutionMode = "auto",
            downscale720p = true,
            frameRate = "30",
            dpiAuto = false,
            dpiManual = "180",
            fillMode = "fit",
            autoCrop = true,
            geelyModelKey = "emgrand",
        ),
        GeelyScreenPreset(
            id = "gx3",
            profileName = "Geely GX3 Pro",
            subtitle = "720p · 30fps · 160 dpi · Fill",
            orientation = "landscape",
            resolutionMode = "auto",
            downscale720p = true,
            frameRate = "30",
            dpiAuto = false,
            dpiManual = "160",
            fillMode = "fill",
            autoCrop = true,
            geelyModelKey = "gx3-pro",
        ),
        GeelyScreenPreset(
            id = "cityray",
            profileName = "Geely Cityray",
            subtitle = "1080p · 30fps · 200 dpi · Fit",
            orientation = "landscape",
            resolutionMode = "auto",
            downscale720p = false,
            frameRate = "30",
            dpiAuto = false,
            dpiManual = "200",
            fillMode = "fit",
            autoCrop = true,
            geelyModelKey = "cityray",
        ),
        GeelyScreenPreset(
            id = "starray",
            profileName = "Geely Starray (Vertical)",
            subtitle = "1080×1920 · 30fps · 220 dpi",
            orientation = "portrait",
            resolutionMode = "custom",
            customWidth = "1080",
            customHeight = "1920",
            downscale720p = false,
            frameRate = "30",
            dpiAuto = false,
            dpiManual = "220",
            fillMode = "fit",
            autoCrop = true,
            geelyModelKey = "starray",
        ),
        GeelyScreenPreset(
            id = "ex5",
            profileName = "Geely EX5 / Geometry",
            subtitle = "1080p · 60fps · 200 dpi · Fill",
            orientation = "landscape",
            resolutionMode = "custom",
            customWidth = "1920",
            customHeight = "1080",
            downscale720p = false,
            frameRate = "60",
            dpiAuto = false,
            dpiManual = "200",
            fillMode = "fill",
            autoCrop = false,
            geelyModelKey = "ex5",
        ),
    )

    fun applyPreset(context: Context, preset: GeelyScreenPreset): String {
        val defaults = PreferenceManagerCompat.default(context)
        val editor = defaults.edit()
            .putString("car_orientation", preset.orientation)
            .putString("video_resolution_mode", preset.resolutionMode)
            .putString("video_resolution_custom_width", preset.customWidth)
            .putString("video_resolution_custom_height", preset.customHeight)
            .putBoolean("video_downscale_720p", preset.downscale720p)
            .putString("video_frame_rate", preset.frameRate)
            .putBoolean("video_dpi_auto", preset.dpiAuto)
            .putString("video_dpi_manual", preset.dpiManual)
            .putString("aa_fill_mode", preset.fillMode)
            .putBoolean("aa_auto_crop", preset.autoCrop)
            .putString("aa_audio_route", "bt_preferred")
        if (!preset.geelyModelKey.isNullOrBlank()) {
            editor.putString("geely_model_key", preset.geelyModelKey)
            editor.putBoolean("prefer_official_geely_360", true)
        }
        editor.apply()
        saveProfile(context, preset.profileName)
        logger(context).log("applied Geely preset '${preset.id}' -> profile '${preset.profileName}'")
        return preset.profileName
    }

    private fun store(context: Context) = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
    private fun logger(context: Context) = dev.caraalink.diagnostics.DiagnosticLogger(context, "car-profiles")

    fun listProfiles(context: Context): List<String> =
        store(context).all.keys.sorted()

    fun listProfileMetas(context: Context): List<CarProfileMeta> =
        listProfiles(context).mapNotNull { describeProfile(context, it) }

    fun describeProfile(context: Context, name: String): CarProfileMeta? {
        val raw = store(context).getString(name, null) ?: return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val resMode = json.optString("video_resolution_mode", "auto")
        val resLabel = if (resMode == "custom") {
            val w = json.optString("video_resolution_custom_width", "")
            val h = json.optString("video_resolution_custom_height", "")
            if (w.isNotBlank() && h.isNotBlank()) "${w}x$h" else "Custom"
        } else if (json.optBoolean("video_downscale_720p", true)) {
            "720p"
        } else {
            "Auto"
        }
        val fps = json.optString("video_frame_rate", "30").ifBlank { "30" }
        val fill = json.optString("aa_fill_mode", "fit").replaceFirstChar { it.uppercase() }
        val orientation = json.optString("car_orientation", "auto")
        val orientLabel = when (orientation) {
            "landscape" -> "Landscape"
            "portrait" -> "Portrait"
            else -> null
        }
        val summary = listOfNotNull(resLabel, "${fps}fps", fill, orientLabel).joinToString(" · ")
        val linkedAddr = json.optString(KEY_LINKED_ADDRESS).takeIf { it.isNotBlank() }
        val linkedName = json.optString(KEY_LINKED_NAME).takeIf { it.isNotBlank() }
        val imageMode = json.optString(KEY_IMAGE_MODE).takeIf { it.isNotBlank() } ?: "auto"
        val imagePath = json.optString(KEY_IMAGE_PATH).takeIf { it.isNotBlank() }
        return CarProfileMeta(
            name = name,
            summary = summary,
            linkedCarAddress = linkedAddr,
            linkedCarName = linkedName,
            imageMode = imageMode,
            imagePath = imagePath,
        )
    }

    fun currentSummary(context: Context): String {
        val resLabel = if (AppSettings.resolutionMode(context) == AppSettings.ResolutionMode.CUSTOM) {
            val custom = AppSettings.customResolution(context)
            if (custom != null) "${custom.first}x${custom.second}" else "Custom"
        } else if (AppSettings.videoDownscale720p(context)) {
            "720p"
        } else {
            "Auto"
        }
        val fps = AppSettings.frameRate(context)
        val fill = when (AppSettings.aaFillMode(context)) {
            AppSettings.AaFillMode.FILL -> "Fill"
            AppSettings.AaFillMode.FIT -> "Fit"
        }
        return "$resLabel · ${fps}fps · $fill"
    }

    fun saveProfile(context: Context, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val existingRaw = store(context).getString(clean, null)
        val existingJson = existingRaw?.let { runCatching { JSONObject(it) }.getOrNull() }
        val defaults = PreferenceManagerCompat.default(context)
        val snapshot = JSONObject()
        for (key in PROFILE_KEYS) {
            when (val value = defaults.all[key]) {
                is Boolean -> snapshot.put(key, value)
                is Int -> snapshot.put(key, value)
                is String -> snapshot.put(key, value)
                null -> {}
                else -> snapshot.put(key, value.toString())
            }
        }
        existingJson?.optString(KEY_LINKED_ADDRESS)?.takeIf { it.isNotBlank() }?.let {
            snapshot.put(KEY_LINKED_ADDRESS, it)
        }
        existingJson?.optString(KEY_LINKED_NAME)?.takeIf { it.isNotBlank() }?.let {
            snapshot.put(KEY_LINKED_NAME, it)
        }
        existingJson?.optString(KEY_IMAGE_MODE)?.takeIf { it.isNotBlank() }?.let {
            snapshot.put(KEY_IMAGE_MODE, it)
        }
        existingJson?.optString(KEY_IMAGE_PATH)?.takeIf { it.isNotBlank() }?.let {
            snapshot.put(KEY_IMAGE_PATH, it)
        }
        store(context).edit().putString(clean, snapshot.toString()).apply()
        AppSettings.setActiveCarProfile(context, clean)
        logger(context).log("saved profile '$clean': $snapshot")
    }

    fun setProfileImage(context: Context, profileName: String, imageMode: String, imagePath: String?) {
        val prefs = store(context)
        val raw = prefs.getString(profileName, null) ?: return
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        json.put(KEY_IMAGE_MODE, imageMode)
        if (imagePath.isNullOrBlank()) {
            json.remove(KEY_IMAGE_PATH)
        } else {
            json.put(KEY_IMAGE_PATH, imagePath)
        }
        prefs.edit().putString(profileName, json.toString()).apply()
        logger(context).log("updated image for profile '$profileName': mode=$imageMode")
    }

    fun renameProfile(context: Context, oldName: String, newName: String): Boolean {
        val cleanNew = newName.trim()
        if (cleanNew.isEmpty() || cleanNew == oldName) return false
        val prefs = store(context)
        val raw = prefs.getString(oldName, null) ?: return false
        prefs.edit().remove(oldName).putString(cleanNew, raw).apply()
        if (AppSettings.activeCarProfile(context) == oldName) {
            AppSettings.setActiveCarProfile(context, cleanNew)
        }
        logger(context).log("renamed profile '$oldName' -> '$cleanNew'")
        return true
    }

    fun linkWirelessCar(context: Context, profileName: String, address: String?, carName: String?) {
        val prefs = store(context)
        val editor = prefs.edit()
        if (!address.isNullOrBlank()) {
            // Keep 1:1 association per wireless car address.
            for ((otherName, rawValue) in prefs.all) {
                if (otherName == profileName) continue
                val json = (rawValue as? String)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: continue
                if (json.optString(KEY_LINKED_ADDRESS) == address) {
                    json.remove(KEY_LINKED_ADDRESS)
                    json.remove(KEY_LINKED_NAME)
                    editor.putString(otherName, json.toString())
                }
            }
        }
        val raw = prefs.getString(profileName, null) ?: return
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (address.isNullOrBlank()) {
            json.remove(KEY_LINKED_ADDRESS)
            json.remove(KEY_LINKED_NAME)
        } else {
            json.put(KEY_LINKED_ADDRESS, address)
            json.put(KEY_LINKED_NAME, carName?.ifBlank { address } ?: address)
        }
        editor.putString(profileName, json.toString()).apply()
        logger(context).log("linked profile '$profileName' to car=${carName ?: "none"} ($address)")
    }

    fun findAndApplyForCar(context: Context, address: String): String? {
        if (address.isBlank()) return null
        val prefs = store(context)
        for ((name, rawValue) in prefs.all) {
            val json = (rawValue as? String)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: continue
            if (json.optString(KEY_LINKED_ADDRESS) == address) {
                if (loadProfile(context, name)) {
                    logger(context).log("auto-applied profile '$name' for wireless car $address")
                    return name
                }
            }
        }
        return null
    }

    /** Returns false if [name] isn't a saved profile. */
    fun loadProfile(context: Context, name: String): Boolean {
        val json = store(context).getString(name, null) ?: return false
        val snapshot = JSONObject(json)
        val defaults = PreferenceManagerCompat.default(context)
        val editor = defaults.edit()
        for (key in PROFILE_KEYS) {
            if (!snapshot.has(key)) continue
            when (val value = snapshot.get(key)) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                else -> editor.putString(key, value.toString())
            }
        }
        editor.apply()
        AppSettings.setActiveCarProfile(context, name)
        logger(context).log("loaded profile '$name': $snapshot")
        return true
    }

    fun deleteProfile(context: Context, name: String) {
        store(context).edit().remove(name).apply()
        if (AppSettings.activeCarProfile(context) == name) {
            AppSettings.setActiveCarProfile(context, "")
        }
        logger(context).log("deleted profile '$name'")
    }
}

/** Thin wrapper so CarProfiles doesn't need an androidx.preference import for one call. */
private object PreferenceManagerCompat {
    fun default(context: Context) = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
}
