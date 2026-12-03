package dev.caraalink.diagnostics

import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.settings.CarProfiles
import dev.caraalink.usb.UsbPortStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityImprovementsTest {

    @Test
    fun geelyPresetsContainKeyModelsAndValidResolutions() {
        assertTrue(CarProfiles.GEELY_PRESETS.size >= 4)
        val ids = CarProfiles.GEELY_PRESETS.map { it.id }.toSet()
        assertTrue("coolray" in ids)
        assertTrue("starray" in ids)
        assertTrue("ex5" in ids)
        assertTrue("gx3" in ids)

        val starray = CarProfiles.GEELY_PRESETS.first { it.id == "starray" }
        assertEquals("portrait", starray.orientation)
        assertTrue(starray.customHeight.toInt() > starray.customWidth.toInt())
    }

    @Test
    fun detectsChargeOnlyUsbPortWhenPowerPresentWithoutDataOrDevices() {
        val chargeOnly = UsbPortStatus(
            accessories = emptyList(),
            usbDevicesCount = 0,
            hasPermissionForFirst = false,
            isUsbPowerConnected = true,
        )
        assertTrue(chargeOnly.isLikelyChargeOnlyOrBadCable)

        val hostDeviceAttached = UsbPortStatus(
            accessories = emptyList(),
            usbDevicesCount = 1,
            hasPermissionForFirst = false,
            isUsbPowerConnected = true,
        )
        assertFalse(hostDeviceAttached.isLikelyChargeOnlyOrBadCable)

        val disconnected = UsbPortStatus(
            accessories = emptyList(),
            usbDevicesCount = 0,
            hasPermissionForFirst = false,
            isUsbPowerConnected = false,
        )
        assertFalse(disconnected.isLikelyChargeOnlyOrBadCable)
    }

    @Test
    fun detectsChineseOemsAccurately() {
        assertEquals(AggressiveOem.XIAOMI, BackgroundKeepAliveHelper.detectOem("Xiaomi", "Redmi"))
        assertEquals(AggressiveOem.XIAOMI, BackgroundKeepAliveHelper.detectOem("POCO", "poco"))
        assertEquals(AggressiveOem.HUAWEI, BackgroundKeepAliveHelper.detectOem("HUAWEI", "HONOR"))
        assertEquals(AggressiveOem.OPPO, BackgroundKeepAliveHelper.detectOem("OnePlus", "OnePlus"))
        assertEquals(AggressiveOem.OPPO, BackgroundKeepAliveHelper.detectOem("realme", "realme"))
        assertEquals(AggressiveOem.VIVO, BackgroundKeepAliveHelper.detectOem("vivo", "iQOO"))
        assertEquals(AggressiveOem.GENERIC, BackgroundKeepAliveHelper.detectOem("Google", "Pixel"))
    }

    @Test
    fun recordsSteeringKeyInAudioRouterState() {
        CarAudioRouter.recordSteeringKey("NEXT")
        assertEquals("NEXT", CarAudioRouter.state.value.lastSteeringKey)
        assertTrue(CarAudioRouter.state.value.lastSteeringKeyAt > 0L)
    }
}
