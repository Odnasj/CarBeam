package dev.caraalink.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UsbAccessoryHelperTest {

    @Before
    fun resetState() {
        UsbAccessoryHelper.clearUserStopped()
        UsbAccessoryHelper.resetAutoPrompt()
        UsbAccessoryHelper.consumePendingRetryOnResume()
    }

    @Test
    fun shouldAutoPromptPermission_promptsOncePerUnpermittedAccessory() {
        assertTrue(
            UsbAccessoryHelper.shouldAutoPromptPermission(
                hasAccessory = true,
                hasPermission = false,
                accessoryKey = "Carbit|CarbitLink|123",
                lastPromptedKey = null,
                userStopped = false,
                carConnected = false,
            ),
        )
        assertFalse(
            UsbAccessoryHelper.shouldAutoPromptPermission(
                hasAccessory = true,
                hasPermission = false,
                accessoryKey = "Carbit|CarbitLink|123",
                lastPromptedKey = "Carbit|CarbitLink|123",
                userStopped = false,
                carConnected = false,
            ),
        )
        assertTrue(
            UsbAccessoryHelper.shouldAutoPromptPermission(
                hasAccessory = true,
                hasPermission = false,
                accessoryKey = "Geely|Carbit|456",
                lastPromptedKey = "Carbit|CarbitLink|123",
                userStopped = false,
                carConnected = false,
            ),
        )
    }

    @Test
    fun shouldAutoPromptPermission_respectsPermissionUserStopAndConnectedState() {
        assertFalse(
            UsbAccessoryHelper.shouldAutoPromptPermission(
                hasAccessory = false,
                hasPermission = false,
                accessoryKey = "Carbit|CarbitLink|",
                lastPromptedKey = null,
                userStopped = false,
                carConnected = false,
            ),
        )
        assertFalse(
            UsbAccessoryHelper.shouldAutoPromptPermission(
                hasAccessory = true,
                hasPermission = true,
                accessoryKey = "Carbit|CarbitLink|",
                lastPromptedKey = null,
                userStopped = false,
                carConnected = false,
            ),
        )
        assertFalse(
            UsbAccessoryHelper.shouldAutoPromptPermission(
                hasAccessory = true,
                hasPermission = false,
                accessoryKey = "Carbit|CarbitLink|",
                lastPromptedKey = null,
                userStopped = true,
                carConnected = false,
            ),
        )
        assertFalse(
            UsbAccessoryHelper.shouldAutoPromptPermission(
                hasAccessory = true,
                hasPermission = false,
                accessoryKey = "Carbit|CarbitLink|",
                lastPromptedKey = null,
                userStopped = false,
                carConnected = true,
            ),
        )
    }

    @Test
    fun markUserStoppedWithNullDoesNotGloballySuppressUsb() {
        UsbAccessoryHelper.markUserStopped(null)
        assertFalse(UsbAccessoryHelper.isUserStoppedForAccessory(null))
        assertTrue(
            UsbAccessoryHelper.shouldAutoPromptPermission(
                hasAccessory = true,
                hasPermission = false,
                accessoryKey = "Carbit|CarbitLink|",
                lastPromptedKey = null,
                userStopped = UsbAccessoryHelper.isUserStoppedForAccessory(null),
                carConnected = false,
            ),
        )
    }

    @Test
    fun pendingRetryOnResumeConsumesOnce() {
        UsbAccessoryHelper.markPendingRetryOnResume()
        assertTrue(UsbAccessoryHelper.consumePendingRetryOnResume())
        assertFalse(UsbAccessoryHelper.consumePendingRetryOnResume())
    }

    @Test
    fun sameAccessoryIdentityHandlesEmptyManufacturerOrModelAndMetadataFallback() {
        assertTrue(
            UsbAccessoryHelper.sameAccessoryIdentity(
                mfgA = "Carbit",
                modA = "",
                descA = null,
                uriA = null,
                mfgB = "Carbit ",
                modB = "",
                descB = null,
                uriB = null,
            ),
        )
        assertTrue(
            UsbAccessoryHelper.sameAccessoryIdentity(
                mfgA = "",
                modA = "CarLink",
                descA = null,
                uriA = null,
                mfgB = "",
                modB = "CarLink",
                descB = null,
                uriB = null,
            ),
        )
        assertFalse(
            UsbAccessoryHelper.sameAccessoryIdentity(
                mfgA = "Carbit",
                modA = "",
                descA = null,
                uriA = null,
                mfgB = "Neusoft",
                modB = "",
                descB = null,
                uriB = null,
            ),
        )
        assertTrue(
            UsbAccessoryHelper.sameAccessoryIdentity(
                mfgA = "",
                modA = "",
                descA = "HeadUnit AOA",
                uriA = "https://car.local",
                mfgB = null,
                modB = null,
                descB = "HeadUnit AOA",
                uriB = "https://car.local",
            ),
        )
    }

    @Test
    fun buildAccessoryKeyFallsBackToDescriptionAndUriWhenPrimaryFieldsEmpty() {
        assertEquals(
            "Carbit||",
            UsbAccessoryHelper.buildAccessoryKey(manufacturer = "Carbit", model = "", serial = ""),
        )
        assertEquals(
            "meta|HeadUnit AOA|https://car.local",
            UsbAccessoryHelper.buildAccessoryKey(
                manufacturer = "",
                model = "",
                serial = null,
                description = "HeadUnit AOA",
                uri = "https://car.local",
            ),
        )
        assertEquals(
            "",
            UsbAccessoryHelper.buildAccessoryKey(manufacturer = "", model = "", serial = null),
        )
    }
}
