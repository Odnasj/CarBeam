package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarIdentityTest {

    @Test
    fun detectsAndDeduplicatesGeelySx11AsSuv() {
        val detected = CarDetector.detect(
            carBrand = "GEELY",
            carModel = "SX11 SX11",
        )
        assertEquals("Geely", detected.brand)
        assertEquals("Geely SX11", detected.displayName)
        assertEquals(CarBodyStyle.SUV, detected.suggestedStyle)
        assertEquals(DetectionSource.CAR_PROTOCOL, detected.source)
    }

    @Test
    fun detectsGeelyModelsAndBodyStyles() {
        val coolray = CarDetector.detect(carBrand = "Geely", carModel = "Coolray")
        assertEquals("Geely Coolray", coolray.displayName)
        assertEquals(CarBodyStyle.SUV, coolray.suggestedStyle)

        val starray = CarDetector.detect(carBrand = "Geely", carModel = "Starray")
        assertEquals(CarBodyStyle.SUV, starray.suggestedStyle)

        val emgrand = CarDetector.detect(carBrand = "Geely", carModel = "Emgrand")
        assertEquals("Geely Emgrand", emgrand.displayName)
        assertEquals(CarBodyStyle.SEDAN, emgrand.suggestedStyle)
    }

    @Test
    fun ignoresGenericHeadUnitPrefixes() {
        val generic = CarDetector.detect(
            carBrand = "CarbitLink",
            carModel = "Android_HeadUnit",
            headUnitName = "Generic",
        )
        assertNull(generic.displayName)
        assertNull(generic.brand)
        assertEquals(DetectionSource.NONE, generic.source)
        assertTrue(CarDetector.isGenericIdentifier("android_1234"))
    }
}
