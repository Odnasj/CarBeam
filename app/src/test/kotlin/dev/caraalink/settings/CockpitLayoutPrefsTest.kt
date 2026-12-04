package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitLayoutPrefsTest {

    @Test
    fun roundTripSerializationPreservesAllFields() {
        val original = CockpitLayoutPrefs(
            inicioSplit = InicioSplitPreset.WIDE_ROAD,
            inicioCarSize = CockpitElementSize.LARGE,
            inicioHudSize = CockpitElementSize.SMALL,
            widgetsSplit = WidgetsSplitPreset.COMPACT_BENTO,
            clockSize = CockpitElementSize.LARGE,
            weatherSize = CockpitElementSize.SMALL,
            musicSize = CockpitElementSize.MEDIUM,
            driveSize = CockpitElementSize.LARGE,
        )
        val decoded = CockpitLayoutPrefs.fromJson(original.toJson())
        assertEquals(original, decoded)
    }

    @Test
    fun malformedJsonFallsBackToDefaults() {
        val decoded = CockpitLayoutPrefs.fromJson("{not-valid")
        assertEquals(CockpitLayoutPrefs.default(), decoded)
    }

    @Test
    fun steppingClampsWithinBoundsAndRecalculatesRowWeights() {
        var prefs = CockpitLayoutPrefs.default()
        prefs = prefs.stepWidgetSize(CockpitWidgetSlot.WEATHER, 5)
        assertEquals(CockpitElementSize.LARGE, prefs.weatherSize)
        prefs = prefs.stepWidgetSize(CockpitWidgetSlot.CLOCK, -5)
        assertEquals(CockpitElementSize.SMALL, prefs.clockSize)

        val (leftW, rightW) = prefs.row1CardWeights()
        assertTrue("Larger weather card should outweigh smaller clock card", rightW > leftW)
    }
}
