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
            CockpitVisualTheme.DAYLIGHT,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.AUTO,
                dayNight = AppSettings.DayNightMode.DAY,
                systemDark = true,
                solarNight = true,
            ),
        )
        assertEquals(
            CockpitVisualTheme.BLUEPRINT,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.AUTO,
                dayNight = AppSettings.DayNightMode.NIGHT,
                systemDark = false,
                solarNight = false,
            ),
        )
        assertEquals(
            CockpitVisualTheme.BLUEPRINT,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.AUTO,
                dayNight = AppSettings.DayNightMode.AUTO,
                systemDark = false,
                solarNight = true,
            ),
        )
        assertEquals(
            CockpitVisualTheme.DAYLIGHT,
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
            CockpitVisualTheme.COSMOS,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.COSMOS,
                dayNight = AppSettings.DayNightMode.DAY,
                systemDark = false,
                solarNight = false,
            ),
        )
        assertEquals(
            CockpitVisualTheme.SUNSET,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.SUNSET,
                dayNight = AppSettings.DayNightMode.NIGHT,
                systemDark = true,
                solarNight = true,
            ),
        )
        assertEquals(
            CockpitVisualTheme.AURORA,
            CockpitThemes.resolveVisualTheme(
                setting = AppSettings.CockpitTheme.AURORA,
                dayNight = AppSettings.DayNightMode.DAY,
                systemDark = false,
                solarNight = false,
            ),
        )
    }

    @Test
    fun cyclesVisualThemesForwardAndBackwardWithWrapAround() {
        assertEquals(CockpitVisualTheme.COSMOS, CockpitVisualTheme.BLUEPRINT.stepped(1))
        assertEquals(CockpitVisualTheme.DAYLIGHT, CockpitVisualTheme.BLUEPRINT.stepped(-1))
        assertEquals(CockpitVisualTheme.BLUEPRINT, CockpitVisualTheme.DAYLIGHT.stepped(1))

        assertTrue(CockpitThemes.paletteFor(CockpitVisualTheme.DAYLIGHT).isLight)
        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.AURORA).isLight)
    }
}
