package dev.caraalink.video

import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitAccentStyle
import dev.caraalink.settings.CockpitAppearancePrefs
import dev.caraalink.settings.CockpitCornerStyle
import dev.caraalink.settings.CockpitDayNightOverride
import dev.caraalink.settings.CockpitGlassLevel
import dev.caraalink.settings.CockpitThemeId
import dev.caraalink.settings.CockpitWallpaperStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    fun cyclesAllNineVisualThemesWithWrapAroundAndProperLuminanceFlags() {
        assertEquals(9, CockpitVisualTheme.entries.size)
        assertEquals(CockpitVisualTheme.NORDIC_FROST, CockpitVisualTheme.CLARITY_LIGHT.stepped(1))
        assertEquals(CockpitVisualTheme.TITANIUM_MONO, CockpitVisualTheme.CLARITY_LIGHT.stepped(-1))
        assertEquals(CockpitVisualTheme.CLARITY_LIGHT, CockpitVisualTheme.TITANIUM_MONO.stepped(1))

        assertTrue(CockpitThemes.paletteFor(CockpitVisualTheme.CLARITY_LIGHT).isLight)
        assertTrue(CockpitThemes.paletteFor(CockpitVisualTheme.NORDIC_FROST).isLight)
        assertTrue(CockpitThemes.paletteFor(CockpitVisualTheme.WARM_SAND).isLight)
        assertTrue(CockpitThemes.paletteFor(CockpitVisualTheme.DAYLIGHT_MINT).isLight)

        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.OBSIDIAN_DARK).isLight)
        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.COBALT_PRO).isLight)
        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.CARBON_EMERALD_PRO).isLight)
        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.MIDNIGHT_CRIMSON).isLight)
        assertFalse(CockpitThemes.paletteFor(CockpitVisualTheme.TITANIUM_MONO).isLight)
    }

    @Test
    fun resolvePaletteRespectsDayNightThemesGlassCornersWallpaperAndAccentContrast() {
        val prefs = CockpitAppearancePrefs(
            dayNightOverride = CockpitDayNightOverride.AUTO,
            dayTheme = CockpitThemeId.WARM_SAND,
            nightTheme = CockpitThemeId.MIDNIGHT_CRIMSON,
            accentOverride = CockpitAccentStyle.CAR_PAINT,
            glassLevel = CockpitGlassLevel.ULTRA_GLASS,
            cornerStyle = CockpitCornerStyle.PILL,
            wallpaperStyle = CockpitWallpaperStyle.MESH_AURORA,
        )

        // Pure white car paint should normalize into readable saturated accent on both light & dark themes
        val pureWhiteCarPaint = 0xFFFFFFFF.toInt()

        val dayPalette = CockpitThemes.resolvePalette(
            prefs = prefs,
            systemDark = false,
            solarNight = false,
            carPaintArgb = pureWhiteCarPaint,
        )
        assertEquals(CockpitVisualTheme.WARM_SAND, dayPalette.theme)
        assertTrue(dayPalette.isLight)
        assertEquals(CockpitGlassLevel.ULTRA_GLASS.surfaceAlpha, (dayPalette.cardSurface ushr 24) and 0xFF)
        assertEquals(28, dayPalette.cardCornerDp)
        assertEquals(18, dayPalette.pillCornerDp)
        assertEquals(CockpitWallpaperStyle.MESH_AURORA, dayPalette.wallpaperStyle)
        assertNotEquals(pureWhiteCarPaint, dayPalette.accent)

        val nightPalette = CockpitThemes.resolvePalette(
            prefs = prefs,
            systemDark = true,
            solarNight = false,
            carPaintArgb = pureWhiteCarPaint,
        )
        assertEquals(CockpitVisualTheme.MIDNIGHT_CRIMSON, nightPalette.theme)
        assertFalse(nightPalette.isLight)
        assertNotEquals(pureWhiteCarPaint, nightPalette.accent)
        assertEquals(dayPalette.cornerStyle, nightPalette.cornerStyle)
    }
}
