package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardConfigTest {

    @Test
    fun `default config enables all modules in default order`() {
        val cfg = DashboardConfig.default()
        assertEquals(HomeModule.entries.toList(), cfg.visibleModules())
        assertTrue(cfg.customShortcuts.isEmpty())
    }

    @Test
    fun `toggling and moving modules round-trips through JSON`() {
        val updated = DashboardConfig.default()
            .toggleModule(HomeModule.TUTORIAL_CARD, false)
            .moveModule(HomeModule.STREAMING, -1)
            .addShortcut("Pluto TV", ShortcutType.WEB, "https://pluto.tv")
            .addShortcut("My App", ShortcutType.APP, "com.example.media")

        val restored = DashboardConfig.fromJson(updated.toJson())

        assertFalse(HomeModule.TUTORIAL_CARD in restored.enabledModules)
        assertEquals(HomeModule.STREAMING, restored.visibleModules().first())
        assertEquals(2, restored.customShortcuts.size)
        assertEquals("Pluto TV", restored.customShortcuts[0].label)
        assertEquals(ShortcutType.WEB, restored.customShortcuts[0].type)
        assertEquals("https://pluto.tv", restored.customShortcuts[0].target)
        assertEquals(ShortcutType.APP, restored.customShortcuts[1].type)
    }

    @Test
    fun `malformed JSON falls back to default`() {
        val restored = DashboardConfig.fromJson("{not-json")
        assertEquals(DashboardConfig.default(), restored)
    }

    @Test
    fun `removing shortcut filters only matching id`() {
        val withShortcuts = DashboardConfig.default()
            .addShortcut("One", ShortcutType.WEB, "https://one.example")
            .addShortcut("Two", ShortcutType.WEB, "https://two.example")
        val idToRemove = withShortcuts.customShortcuts.first().id
        val after = withShortcuts.removeShortcut(idToRemove)
        assertEquals(1, after.customShortcuts.size)
        assertEquals("Two", after.customShortcuts.single().label)
    }
}
