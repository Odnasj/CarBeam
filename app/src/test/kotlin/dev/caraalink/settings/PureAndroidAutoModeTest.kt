package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PureAndroidAutoModeTest {

    @Test
    fun pureAaModeOverridesCockpitAndPhoneStayToAndroidAuto() {
        assertEquals(
            AppSettings.AutoLaunchTarget.ANDROID_AUTO,
            AppSettings.resolveLaunchTarget(
                pureAaMode = true,
                configuredTarget = AppSettings.AutoLaunchTarget.COCKPIT,
            ),
        )
        assertEquals(
            AppSettings.AutoLaunchTarget.ANDROID_AUTO,
            AppSettings.resolveLaunchTarget(
                pureAaMode = true,
                configuredTarget = AppSettings.AutoLaunchTarget.PHONE_STAY,
            ),
        )
        assertEquals(
            AppSettings.AutoLaunchTarget.COCKPIT,
            AppSettings.resolveLaunchTarget(
                pureAaMode = false,
                configuredTarget = AppSettings.AutoLaunchTarget.COCKPIT,
            ),
        )
        assertEquals(
            AppSettings.AutoLaunchTarget.PHONE_STAY,
            AppSettings.resolveLaunchTarget(
                pureAaMode = false,
                configuredTarget = AppSettings.AutoLaunchTarget.PHONE_STAY,
            ),
        )
    }

    @Test
    fun cockpitLauncherBlockedWhenPureAaModeIsEnabled() {
        assertFalse(AppSettings.isCockpitLauncherAllowed(pureAaMode = true))
        assertTrue(AppSettings.isCockpitLauncherAllowed(pureAaMode = false))
    }

    @Test
    fun backgroundTelemetryAndObdPausedWhileConnectedInPureAaMode() {
        assertFalse(AppSettings.shouldRunBackgroundTelemetry(pureAaMode = true, carConnected = true))
        assertTrue(AppSettings.shouldRunBackgroundTelemetry(pureAaMode = true, carConnected = false))
        assertTrue(AppSettings.shouldRunBackgroundTelemetry(pureAaMode = false, carConnected = true))

        assertFalse(AppSettings.shouldStartObdAutoConnect(pureAaMode = true))
        assertTrue(AppSettings.shouldStartObdAutoConnect(pureAaMode = false))
    }
}
