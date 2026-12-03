package dev.caraalink.audio

import dev.caraalink.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class CarAudioRouterTest {

    @Test
    fun prioritizesBluetoothA2dpAndBleWhenBtPreferred() {
        assertEquals(
            AudioOutputTarget.BLUETOOTH_A2DP,
            CarAudioRouter.resolveTarget(
                setting = AppSettings.AaAudioRoute.BT_PREFERRED,
                hasBtA2dp = true,
                hasBtBle = false,
                hasWired = true,
            ),
        )
        assertEquals(
            AudioOutputTarget.BLUETOOTH_BLE,
            CarAudioRouter.resolveTarget(
                setting = AppSettings.AaAudioRoute.BT_PREFERRED,
                hasBtA2dp = false,
                hasBtBle = true,
                hasWired = true,
            ),
        )
    }

    @Test
    fun fallsBackToWiredOrSpeakerWhenNoBluetoothConnected() {
        assertEquals(
            AudioOutputTarget.WIRED_HEADSET,
            CarAudioRouter.resolveTarget(
                setting = AppSettings.AaAudioRoute.BT_PREFERRED,
                hasBtA2dp = false,
                hasBtBle = false,
                hasWired = true,
            ),
        )
        assertEquals(
            AudioOutputTarget.PHONE_SPEAKER,
            CarAudioRouter.resolveTarget(
                setting = AppSettings.AaAudioRoute.BT_PREFERRED,
                hasBtA2dp = false,
                hasBtBle = false,
                hasWired = false,
            ),
        )
    }

    @Test
    fun forcesSpeakerWhenDeviceOnlyIsSelected() {
        assertEquals(
            AudioOutputTarget.PHONE_SPEAKER,
            CarAudioRouter.resolveTarget(
                setting = AppSettings.AaAudioRoute.DEVICE_ONLY,
                hasBtA2dp = true,
                hasBtBle = true,
                hasWired = true,
            ),
        )
    }

    @Test
    fun detectsRealBluetoothMicIndependentlyOfA2dpOnlyMusic() {
        org.junit.Assert.assertFalse(
            CarAudioRouter.hasRealBluetoothMicDevice(
                hasScoOrBleInput = false,
                hasScoOrBleCommDevice = false,
                hasHfpHeadset = false,
            ),
        )
        org.junit.Assert.assertTrue(
            CarAudioRouter.hasRealBluetoothMicDevice(
                hasScoOrBleInput = true,
                hasScoOrBleCommDevice = false,
                hasHfpHeadset = false,
            ),
        )
        org.junit.Assert.assertTrue(
            CarAudioRouter.hasRealBluetoothMicDevice(
                hasScoOrBleInput = false,
                hasScoOrBleCommDevice = true,
                hasHfpHeadset = false,
            ),
        )
        org.junit.Assert.assertTrue(
            CarAudioRouter.hasRealBluetoothMicDevice(
                hasScoOrBleInput = false,
                hasScoOrBleCommDevice = false,
                hasHfpHeadset = true,
            ),
        )
    }
}
