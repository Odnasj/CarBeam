package dev.caraalink.voice

import dev.caraalink.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandMatcherTest {

    @Test
    fun matchesDarkModeToggleAndExplicitDayNightVariants() {
        val toggleEn = VoiceCommandMatcher.match("Toggle Dark Mode", emptyList())
        assertEquals(VoiceActionType.TOGGLE_DARK_MODE, toggleEn?.actionType)

        val plainDark = VoiceCommandMatcher.match("dark mode", emptyList())
        assertEquals(VoiceActionType.TOGGLE_DARK_MODE, plainDark?.actionType)

        val toggleEs = VoiceCommandMatcher.match("Cambiar modo oscuro", emptyList())
        assertEquals(VoiceActionType.TOGGLE_DARK_MODE, toggleEs?.actionType)

        val enableDark = VoiceCommandMatcher.match("turn on dark mode", emptyList())
        assertEquals(VoiceActionType.NIGHT_MODE, enableDark?.actionType)

        val disableDark = VoiceCommandMatcher.match("turn off dark mode", emptyList())
        assertEquals(VoiceActionType.DAY_MODE, disableDark?.actionType)

        val lightMode = VoiceCommandMatcher.match("modo claro", emptyList())
        assertEquals(VoiceActionType.DAY_MODE, lightMode?.actionType)
    }

    @Test
    fun matchesMultimediaNavigationWithoutBreakingYouTubeShortcuts() {
        val multimedia = VoiceCommandMatcher.match("Navigate to the multimedia screen", emptyList())
        assertEquals(VoiceActionType.OPEN_MULTIMEDIA, multimedia?.actionType)

        val multimediaEs = VoiceCommandMatcher.match("Abrir pantalla multimedia", emptyList())
        assertEquals(VoiceActionType.OPEN_MULTIMEDIA, multimediaEs?.actionType)

        val youtube = VoiceCommandMatcher.match("Open YouTube", emptyList())
        assertEquals(VoiceActionType.OPEN_WEB_URL, youtube?.actionType)
        assertEquals("https://m.youtube.com", youtube?.target)
    }

    @Test
    fun matchesDiagnosticReportCommandsInEnglishAndSpanish() {
        val trigger = VoiceCommandMatcher.match("Trigger a diagnostic report", emptyList())
        assertEquals(VoiceActionType.TRIGGER_DIAGNOSTIC_REPORT, trigger?.actionType)

        val es = VoiceCommandMatcher.match("Generar reporte de diagnóstico", emptyList())
        assertEquals(VoiceActionType.TRIGGER_DIAGNOSTIC_REPORT, es?.actionType)

        val bug = VoiceCommandMatcher.match("open bug report", emptyList())
        assertEquals(VoiceActionType.TRIGGER_DIAGNOSTIC_REPORT, bug?.actionType)
    }

    @Test
    fun resolveDarkToggleTargetFlipsCorrectlyForAllModes() {
        assertEquals(
            AppSettings.DayNightMode.DAY,
            VoiceCommandExecutor.resolveDarkToggleTarget(
                currentMode = AppSettings.DayNightMode.NIGHT,
                systemInDarkMode = false,
                carNightMode = false,
            ),
        )
        assertEquals(
            AppSettings.DayNightMode.NIGHT,
            VoiceCommandExecutor.resolveDarkToggleTarget(
                currentMode = AppSettings.DayNightMode.DAY,
                systemInDarkMode = true,
                carNightMode = true,
            ),
        )
        assertEquals(
            AppSettings.DayNightMode.DAY,
            VoiceCommandExecutor.resolveDarkToggleTarget(
                currentMode = AppSettings.DayNightMode.AUTO,
                systemInDarkMode = true,
                carNightMode = null,
            ),
        )
        assertEquals(
            AppSettings.DayNightMode.DAY,
            VoiceCommandExecutor.resolveDarkToggleTarget(
                currentMode = AppSettings.DayNightMode.AUTO,
                systemInDarkMode = false,
                carNightMode = true,
            ),
        )
        assertEquals(
            AppSettings.DayNightMode.NIGHT,
            VoiceCommandExecutor.resolveDarkToggleTarget(
                currentMode = AppSettings.DayNightMode.AUTO,
                systemInDarkMode = false,
                carNightMode = false,
            ),
        )
    }

    @Test
    fun customCommandsOverridePresetsAndRoundTripThroughJson() {
        val custom = listOf(
            CustomVoiceCommand(
                id = "1",
                phrase = "cinema mode",
                actionType = VoiceActionType.OPEN_MULTIMEDIA,
            ),
            CustomVoiceCommand(
                id = "2",
                phrase = "dark mode cinema",
                actionType = VoiceActionType.TOGGLE_DARK_MODE,
            ),
        )
        val parsed = VoiceCommandMatcher.parseCustomJson(VoiceCommandMatcher.toJson(custom))
        assertEquals(custom, parsed)

        val hit = VoiceCommandMatcher.match("Please activate dark mode cinema", parsed)
        assertNotNull(hit)
        assertTrue(hit!!.isCustom)
        assertEquals(VoiceActionType.TOGGLE_DARK_MODE, hit.actionType)

        assertNull(VoiceCommandMatcher.match("completely unrelated sentence", parsed))
    }
}
