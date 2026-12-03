package dev.caraalink.video

import dev.caraalink.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitThemesTest {

    @Test
    fun resolvesAutoThemeAcrossDayNightPreferencesAndSolarState() {
        assertEquals(
            CockpitVisualTheme.CLARITY_LIGHT,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.AUTO,
                dayNight = AppSettings.DayNightMode.DAY,
                systemDark = true,
                solarNight = true,
            ),
        )
        assertEquals(
            CockpitVisualTheme.OBSIDIAN_DARK,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.AUTO,
                dayNight = AppSettings.DayNightMode.NIGHT,
                systemDark = false,
                solarNight = false,
            ),
        )
        assertEquals(
            CockpitVisualTheme.OBSIDIAN_DARK,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.AUTO,
                dayNight = AppSettings.DayNightMode.AUTO,
                systemDark = false,
                solarNight = true,
            ),
        )
        assertEquals(
            CockpitVisualTheme.CLARITY_LIGHT,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.AUTO,
                dayNight = AppSettings.DayNightMode.AUTO,
                systemDark = false,
                solarNight = false,
            ),
        )
    }

    @Test
    fun resolvesExplicitThemesRegardlessOfDayNightMode() {
        assertEquals(
            CockpitVisualTheme.OBSIDIAN_DARK,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.OBSIDIAN_DARK,
                dayNight = AppSettings.DayNightMode.DAY,
                systemDark = false,
                solarNight = false,
            ),
        )
        assertEquals(
            CockpitVisualTheme.COBALT_PRO,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.COBALT_PRO,
                dayNight = AppSettings.DayNightMode.DAY,
                systemDark = false,
                solarNight = false,
            ),
        )
        assertEquals(
            CockpitVisualTheme.CARBON_EMERALD_PRO,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.CARBON_EMERALD_PRO,
                dayNight = AppSettings.DayNightMode.DAY,
                systemDark = false,
                solarNight = false,
            ),
        )
    }

    @Test
    fun migratesLegacyThemeKeysToNewThemes() {
        assertEquals(AppSettings.CockpitTheme.CLARITY_LIGHT, AppSettings.CockpitTheme.fromKey("daylight"))
        assertEquals(AppSettings.CockpitTheme.OBSIDIAN_DARK, AppSettings.CockpitTheme.fromKey("cosmos"))
        assertEquals(AppSettings.CockpitTheme.OBSIDIAN_DARK, AppSettings.CockpitTheme.fromKey("sunset"))
        assertEquals(AppSettings.CockpitTheme.COBALT_PRO, AppSettings.CockpitTheme.fromKey("blueprint"))
        assertEquals(AppSettings.CockpitTheme.CARBON_EMERALD_PRO, AppSettings.CockpitTheme.fromKey("aurora"))
        assertEquals(AppSettings.CockpitTheme.AUTO, AppSettings.CockpitTheme.fromKey("unknown_key"))
    }

    @Test
    fun cyclesVisualThemesForwardAndBackwardWithWrapAround() {
        assertEquals(CockpitVisualTheme.OBSIDIAN_DARK, CockpitVisualTheme.CLARITY_LIGHT.stepped(1))
        assertEquals(CockpitVisualTheme.CARBON_EMERALD_PRO, CockpitVisualTheme.CLARITY_LIGHT.stepped(-1))
        assertEquals(CockpitVisualTheme.CLARITY_LIGHT, CockpitVisualTheme.CARBON_EMERALD_PRO.stepped(1))

        assertTrue(CockpitThemes.paletteFor(CockpitVisualTheme.CLARITY_LIGHT).isLight)
        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.OBSIDIAN_DARK).isLight)
        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.COBALT_PRO).isLight)
        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.CARBON_EMERALD_PRO).isLight)
    }
}
