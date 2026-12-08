package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class CockpitAppearancePrefsTest {

    @Test
    fun roundTripSerializationPreservesAllFieldsAndClampsBrightness() {
        val original = CockpitAppearancePrefs(
            shellStyle = CockpitShellStyle.OEM_CLUSTER,
            dayNightOverride = CockpitDayNightOverride.NIGHT,
            dayTheme = CockpitThemeId.NORDIC_FROST,
            nightTheme = CockpitThemeId.MIDNIGHT_CRIMSON,
            accentOverride = CockpitAccentStyle.CAR_PAINT,
            glassLevel = CockpitGlassLevel.ULTRA_GLASS,
            cornerStyle = CockpitCornerStyle.SHARP,
            wallpaperStyle = CockpitWallpaperStyle.CARBON_GRID,
            brightnessPercent = 12, // clamped to 25
        )
        val decoded = CockpitAppearancePrefs.fromJson(original.toJson())
        assertEquals(original.copy(brightnessPercent = 25), decoded)
    }

    @Test
    fun malformedOrBlankJsonFallsBackToDefaults() {
        assertEquals(CockpitAppearancePrefs.default(), CockpitAppearancePrefs.fromJson(null))
        assertEquals(CockpitAppearancePrefs.default(), CockpitAppearancePrefs.fromJson("  "))
        assertEquals(CockpitAppearancePrefs.default(), CockpitAppearancePrefs.fromJson("{not-valid"))
    }

    @Test
    fun migratesLegacyThemeKeysAndResolvesDayNightThemeIds() {
        assertEquals(CockpitThemeId.CLARITY_LIGHT, CockpitThemeId.fromKey("daylight"))
        assertEquals(CockpitThemeId.OBSIDIAN_DARK, CockpitThemeId.fromKey("cosmos"))
        assertEquals(CockpitThemeId.COBALT_PRO, CockpitThemeId.fromKey("blueprint"))
        assertEquals(CockpitThemeId.CARBON_EMERALD, CockpitThemeId.fromKey("aurora"))
        assertEquals(CockpitThemeId.TITANIUM_MONO, CockpitThemeId.fromKey("titanium_mono"))
        assertEquals(CockpitThemeId.OBSIDIAN_DARK, CockpitThemeId.fromKey("missing_theme"))

        val prefs = CockpitAppearancePrefs(
            dayTheme = CockpitThemeId.DAYLIGHT_MINT,
            nightTheme = CockpitThemeId.COBALT_PRO,
        )
        assertEquals(CockpitThemeId.DAYLIGHT_MINT, prefs.resolveThemeId(isNight = false))
        assertEquals(CockpitThemeId.COBALT_PRO, prefs.resolveThemeId(isNight = true))
    }

    @Test
    fun shellAndDayNightEnumsStepCircularlyWithWrapAround() {
        assertEquals(CockpitShellStyle.TESLA_DRIVE, CockpitShellStyle.AUTO_DOCK.stepped(1))
        assertEquals(CockpitShellStyle.OEM_CLUSTER, CockpitShellStyle.AUTO_DOCK.stepped(-1))
        assertEquals(CockpitShellStyle.AUTO_DOCK, CockpitShellStyle.OEM_CLUSTER.stepped(1))

        assertEquals(CockpitDayNightOverride.DAY, CockpitDayNightOverride.AUTO.stepped(1))
        assertEquals(CockpitDayNightOverride.NIGHT, CockpitDayNightOverride.DAY.stepped(1))
        assertEquals(CockpitDayNightOverride.AUTO, CockpitDayNightOverride.NIGHT.stepped(1))
    }

    @Test
    fun legacyDayNightModesRoundTripWithCockpitOverride() {
        AppSettings.DayNightMode.entries.forEach { legacy ->
            val converted = CockpitDayNightOverride.fromLegacy(legacy)
            assertEquals(legacy, converted.toLegacy())
        }
    }
}
