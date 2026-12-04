package dev.caraalink.settings

import android.content.Context
import dev.caraalink.R
import org.json.JSONObject

enum class CockpitShellStyle(
    val key: String,
    val labelRes: Int,
    val descRes: Int,
) {
    AUTO_DOCK("auto_dock", R.string.cockpit_shell_auto_dock, R.string.cockpit_shell_auto_dock_desc),
    TESLA_DRIVE("tesla_drive", R.string.cockpit_shell_tesla_drive, R.string.cockpit_shell_tesla_drive_desc),
    BENTO_STUDIO("bento_studio", R.string.cockpit_shell_bento_studio, R.string.cockpit_shell_bento_studio_desc),
    OEM_CLUSTER("oem_cluster", R.string.cockpit_shell_oem_cluster, R.string.cockpit_shell_oem_cluster_desc),
    ;

    fun stepped(delta: Int): CockpitShellStyle {
        val list = entries
        return list[((ordinal + delta) % list.size + list.size) % list.size]
    }

    companion object {
        fun fromKey(raw: String?): CockpitShellStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: AUTO_DOCK
    }
}

enum class CockpitDayNightOverride(
    val key: String,
    val labelRes: Int,
) {
    AUTO("auto", R.string.settings_theme_auto),
    DAY("day", R.string.settings_theme_day),
    NIGHT("night", R.string.settings_theme_night),
    ;

    fun stepped(delta: Int): CockpitDayNightOverride {
        val list = entries
        return list[((ordinal + delta) % list.size + list.size) % list.size]
    }

    companion object {
        fun fromKey(raw: String?): CockpitDayNightOverride =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: AUTO

        fun fromLegacy(mode: AppSettings.DayNightMode): CockpitDayNightOverride = when (mode) {
            AppSettings.DayNightMode.AUTO -> AUTO
            AppSettings.DayNightMode.DAY -> DAY
            AppSettings.DayNightMode.NIGHT -> NIGHT
        }
    }

    fun toLegacy(): AppSettings.DayNightMode = when (this) {
        AUTO -> AppSettings.DayNightMode.AUTO
        DAY -> AppSettings.DayNightMode.DAY
        NIGHT -> AppSettings.DayNightMode.NIGHT
    }
}

enum class CockpitThemeId(
    val key: String,
    val isLight: Boolean,
    val labelRes: Int,
) {
    CLARITY_LIGHT("clarity_light", true, R.string.cockpit_theme_clarity_light),
    NORDIC_FROST("nordic_frost", true, R.string.cockpit_theme_nordic_frost),
    WARM_SAND("warm_sand", true, R.string.cockpit_theme_warm_sand),
    DAYLIGHT_MINT("daylight_mint", true, R.string.cockpit_theme_daylight_mint),

    OBSIDIAN_DARK("obsidian_dark", false, R.string.cockpit_theme_obsidian_dark),
    COBALT_PRO("cobalt_pro", false, R.string.cockpit_theme_cobalt_pro),
    CARBON_EMERALD("carbon_emerald_pro", false, R.string.cockpit_theme_carbon_emerald_pro),
    MIDNIGHT_CRIMSON("midnight_crimson", false, R.string.cockpit_theme_midnight_crimson),
    TITANIUM_MONO("titanium_mono", false, R.string.cockpit_theme_titanium_mono),
    ;

    companion object {
        val lightThemes: List<CockpitThemeId> = entries.filter { it.isLight }
        val darkThemes: List<CockpitThemeId> = entries.filter { !it.isLight }

        fun fromKey(raw: String?, fallback: CockpitThemeId = OBSIDIAN_DARK): CockpitThemeId {
            val clean = raw?.trim()?.lowercase() ?: return fallback
            return when (clean) {
                "daylight", "clarity_light" -> CLARITY_LIGHT
                "nordic_frost" -> NORDIC_FROST
                "warm_sand" -> WARM_SAND
                "daylight_mint" -> DAYLIGHT_MINT
                "cosmos", "sunset", "obsidian_dark" -> OBSIDIAN_DARK
                "blueprint", "cobalt_pro" -> COBALT_PRO
                "aurora", "carbon_emerald", "carbon_emerald_pro" -> CARBON_EMERALD
                "midnight_crimson" -> MIDNIGHT_CRIMSON
                "titanium_mono" -> TITANIUM_MONO
                else -> fallback
            }
        }
    }
}

enum class CockpitAccentStyle(
    val key: String,
    val labelRes: Int,
    val swatchArgb: Int,
) {
    THEME_DEFAULT("theme_default", R.string.cockpit_accent_default, 0xFF38BDF8.toInt()),
    CAR_PAINT("car_paint", R.string.cockpit_accent_car_paint, 0xFF60A5FA.toInt()),
    BLUE("blue", R.string.cockpit_accent_blue, 0xFF2563EB.toInt()),
    CYAN("cyan", R.string.cockpit_accent_cyan, 0xFF06B6D4.toInt()),
    EMERALD("emerald", R.string.cockpit_accent_emerald, 0xFF10B981.toInt()),
    AMBER("amber", R.string.cockpit_accent_amber, 0xFFF59E0B.toInt()),
    CRIMSON("crimson", R.string.cockpit_accent_crimson, 0xFFEF4444.toInt()),
    VIOLET("violet", R.string.cockpit_accent_violet, 0xFF8B5CF6.toInt()),
    ;

    companion object {
        fun fromKey(raw: String?): CockpitAccentStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: THEME_DEFAULT
    }
}

enum class CockpitGlassLevel(
    val key: String,
    val labelRes: Int,
    val surfaceAlpha: Int,
    val elevatedAlpha: Int,
) {
    SOLID("solid", R.string.cockpit_glass_solid, 248, 255),
    FROSTED("frosted", R.string.cockpit_glass_frosted, 220, 236),
    ULTRA_GLASS("ultra_glass", R.string.cockpit_glass_ultra, 178, 204),
    ;

    companion object {
        fun fromKey(raw: String?): CockpitGlassLevel =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: FROSTED
    }
}

enum class CockpitCornerStyle(
    val key: String,
    val labelRes: Int,
    val cardRadiusDp: Int,
    val pillRadiusDp: Int,
) {
    SHARP("sharp", R.string.cockpit_corner_sharp, 14, 10),
    ROUNDED("rounded", R.string.cockpit_corner_rounded, 22, 14),
    PILL("pill", R.string.cockpit_corner_pill, 28, 18),
    ;

    companion object {
        fun fromKey(raw: String?): CockpitCornerStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: ROUNDED
    }
}

enum class CockpitWallpaperStyle(
    val key: String,
    val labelRes: Int,
) {
    STUDIO_HORIZON("studio_horizon", R.string.cockpit_wallpaper_studio_horizon),
    MESH_AURORA("mesh_aurora", R.string.cockpit_wallpaper_mesh_aurora),
    CARBON_GRID("carbon_grid", R.string.cockpit_wallpaper_carbon_grid),
    MINIMAL_SOLID("minimal_solid", R.string.cockpit_wallpaper_minimal_solid),
    ;

    companion object {
        fun fromKey(raw: String?): CockpitWallpaperStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: STUDIO_HORIZON
    }
}

/**
 * Full customizable automotive OS appearance & layout style configuration synchronized
 * live between the phone Compose studio and the projected car virtual display.
 */
data class CockpitAppearancePrefs(
    val shellStyle: CockpitShellStyle = CockpitShellStyle.AUTO_DOCK,
    val dayNightOverride: CockpitDayNightOverride = CockpitDayNightOverride.AUTO,
    val dayTheme: CockpitThemeId = CockpitThemeId.CLARITY_LIGHT,
    val nightTheme: CockpitThemeId = CockpitThemeId.OBSIDIAN_DARK,
    val accentOverride: CockpitAccentStyle = CockpitAccentStyle.THEME_DEFAULT,
    val glassLevel: CockpitGlassLevel = CockpitGlassLevel.FROSTED,
    val cornerStyle: CockpitCornerStyle = CockpitCornerStyle.ROUNDED,
    val wallpaperStyle: CockpitWallpaperStyle = CockpitWallpaperStyle.STUDIO_HORIZON,
    val brightnessPercent: Int = 100,
) {
    fun resolveThemeId(isNight: Boolean): CockpitThemeId =
        if (isNight) nightTheme else dayTheme

    fun toJson(): String = JSONObject().apply {
        put("shellStyle", shellStyle.key)
        put("dayNightOverride", dayNightOverride.key)
        put("dayTheme", dayTheme.key)
        put("nightTheme", nightTheme.key)
        put("accentOverride", accentOverride.key)
        put("glassLevel", glassLevel.key)
        put("cornerStyle", cornerStyle.key)
        put("wallpaperStyle", wallpaperStyle.key)
        put("brightnessPercent", brightnessPercent.coerceIn(25, 100))
    }.toString()

    companion object {
        fun default(): CockpitAppearancePrefs = CockpitAppearancePrefs()

        fun fromJson(raw: String?): CockpitAppearancePrefs {
            if (raw.isNullOrBlank()) return default()
            return runCatching {
                val obj = JSONObject(raw)
                CockpitAppearancePrefs(
                    shellStyle = CockpitShellStyle.fromKey(obj.optString("shellStyle")),
                    dayNightOverride = CockpitDayNightOverride.fromKey(obj.optString("dayNightOverride")),
                    dayTheme = CockpitThemeId.fromKey(obj.optString("dayTheme"), CockpitThemeId.CLARITY_LIGHT),
                    nightTheme = CockpitThemeId.fromKey(obj.optString("nightTheme"), CockpitThemeId.OBSIDIAN_DARK),
                    accentOverride = CockpitAccentStyle.fromKey(obj.optString("accentOverride")),
                    glassLevel = CockpitGlassLevel.fromKey(obj.optString("glassLevel")),
                    cornerStyle = CockpitCornerStyle.fromKey(obj.optString("cornerStyle")),
                    wallpaperStyle = CockpitWallpaperStyle.fromKey(obj.optString("wallpaperStyle")),
                    brightnessPercent = obj.optInt("brightnessPercent", 100).coerceIn(25, 100),
                )
            }.getOrDefault(default())
        }

        fun load(context: Context): CockpitAppearancePrefs {
            val json = AppSettings.cockpitAppearanceJson(context)
            if (json.isNotBlank()) return fromJson(json)
            // First-time seamless migration from legacy theme / day-night settings
            val legacyTheme = AppSettings.cockpitTheme(context)
            val legacyDayNight = CockpitDayNightOverride.fromLegacy(AppSettings.dayNightMode(context))
            return when (legacyTheme) {
                AppSettings.CockpitTheme.AUTO -> default().copy(dayNightOverride = legacyDayNight)
                AppSettings.CockpitTheme.CLARITY_LIGHT -> default().copy(
                    dayNightOverride = CockpitDayNightOverride.DAY,
                    dayTheme = CockpitThemeId.CLARITY_LIGHT,
                )
                AppSettings.CockpitTheme.OBSIDIAN_DARK -> default().copy(
                    dayNightOverride = CockpitDayNightOverride.NIGHT,
                    nightTheme = CockpitThemeId.OBSIDIAN_DARK,
                )
                AppSettings.CockpitTheme.COBALT_PRO -> default().copy(
                    dayNightOverride = CockpitDayNightOverride.NIGHT,
                    nightTheme = CockpitThemeId.COBALT_PRO,
                )
                AppSettings.CockpitTheme.CARBON_EMERALD_PRO -> default().copy(
                    dayNightOverride = CockpitDayNightOverride.NIGHT,
                    nightTheme = CockpitThemeId.CARBON_EMERALD,
                )
            }
        }

        fun save(context: Context, prefs: CockpitAppearancePrefs) {
            val clean = prefs.copy(brightnessPercent = prefs.brightnessPercent.coerceIn(25, 100))
            AppSettings.setCockpitAppearanceJson(context, clean.toJson())
            AppSettings.setDayNightMode(context, clean.dayNightOverride.toLegacy())
            val legacyTheme = when (clean.dayNightOverride) {
                CockpitDayNightOverride.AUTO -> AppSettings.CockpitTheme.AUTO
                CockpitDayNightOverride.DAY -> AppSettings.CockpitTheme.CLARITY_LIGHT
                CockpitDayNightOverride.NIGHT -> when (clean.nightTheme) {
                    CockpitThemeId.COBALT_PRO -> AppSettings.CockpitTheme.COBALT_PRO
                    CockpitThemeId.CARBON_EMERALD -> AppSettings.CockpitTheme.CARBON_EMERALD_PRO
                    else -> AppSettings.CockpitTheme.OBSIDIAN_DARK
                }
            }
            AppSettings.setCockpitTheme(context, legacyTheme)
        }
    }
}
