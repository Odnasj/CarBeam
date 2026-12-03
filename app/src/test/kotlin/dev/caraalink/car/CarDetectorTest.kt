package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarDetectorTest {

    @Test
    fun detectsBrandModelAndSuvStyleFromProtocol() {
        val detected = CarDetector.detect(
            carBrand = "Toyota",
            carModel = "RAV4 Hybrid",
            headUnitName = "Android_6f01",
        )
        assertEquals("Toyota", detected.brand)
        assertEquals("Toyota RAV4 Hybrid", detected.displayName)
        assertEquals(CarBodyStyle.SUV, detected.suggestedStyle)
        assertEquals(DetectionSource.CAR_PROTOCOL, detected.source)
    }

    @Test
    fun detectsPickupFromWirelessName() {
        val detected = CarDetector.detect(
            wirelessName = "Ford Ranger XLT",
            accessoryManufacturer = "Carbit",
            accessoryModel = "CarbitDriverOversea",
        )
        assertEquals("Ford", detected.brand)
        assertEquals("Ford Ranger XLT", detected.displayName)
        assertEquals(CarBodyStyle.PICKUP, detected.suggestedStyle)
        assertEquals(DetectionSource.WIRELESS, detected.source)
    }

    @Test
    fun detectsHatchbackAndSportModels() {
        assertEquals(CarBodyStyle.HATCHBACK, CarDetector.detect(carBrand = "VW", carModel = "Golf").suggestedStyle)
        assertEquals(CarBodyStyle.SPORT, CarDetector.detect(carBrand = "Ford", carModel = "Mustang GT").suggestedStyle)
        assertEquals(CarBodyStyle.SEDAN, CarDetector.detect(carBrand = "Honda", carModel = "Civic").suggestedStyle)
    }

    @Test
    fun ignoresGenericHeadUnitAndUsbBridgeIdentifiers() {
        val detected = CarDetector.detect(
            carBrand = "",
            headUnitName = "Android_6f01",
            accessoryManufacturer = "Carbit",
            accessoryModel = "CarbitDriverOversea",
        )
        assertNull(detected.brand)
        assertNull(detected.displayName)
        assertEquals(CarBodyStyle.SEDAN, detected.suggestedStyle)
        assertEquals(DetectionSource.USB_PROTOCOL, detected.source)
    }
}
