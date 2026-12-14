package dev.caraalink.service

import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.link.AdbTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LinkPolicyTest {
    private val error = ConnectionSnapshot(phase = ConnectionPhase.ERROR)

    @Test
    fun stopsOnlyOnTheChangeIntoError() {
        assertTrue(UsbLinkForegroundService.shouldStopOnError(ConnectionPhase.STREAMING, error))
        // A leftover ERROR must not stop a new cable session's first update.
        assertFalse(UsbLinkForegroundService.shouldStopOnError(ConnectionPhase.ERROR, error.copy(link = CarLink.CABLE)))
        assertFalse(UsbLinkForegroundService.shouldStopOnError(ConnectionPhase.STREAMING, error.copy(link = CarLink.WIRELESS)))
        assertFalse(UsbLinkForegroundService.shouldStopOnError(ConnectionPhase.ATTACHED, ConnectionSnapshot(phase = ConnectionPhase.STREAMING)))
    }

    @Test
    fun neverStopsCableServiceWhileSessionReconnectOrDetachWindowActive() {
        val cableError = error.copy(link = CarLink.CABLE)
        assertTrue(
            UsbLinkForegroundService.shouldStopServiceForCableError(
                previous = ConnectionPhase.STREAMING,
                snapshot = cableError,
                hasSession = false,
                hasPendingReconnect = false,
                physicallyDetached = false,
            ),
        )
        assertFalse(
            UsbLinkForegroundService.shouldStopServiceForCableError(
                previous = ConnectionPhase.STREAMING,
                snapshot = cableError,
                hasSession = true,
                hasPendingReconnect = false,
                physicallyDetached = false,
            ),
        )
        assertFalse(
            UsbLinkForegroundService.shouldStopServiceForCableError(
                previous = ConnectionPhase.STREAMING,
                snapshot = cableError,
                hasSession = false,
                hasPendingReconnect = true,
                physicallyDetached = false,
            ),
        )
        assertFalse(
            UsbLinkForegroundService.shouldStopServiceForCableError(
                previous = ConnectionPhase.STREAMING,
                snapshot = cableError,
                hasSession = false,
                hasPendingReconnect = false,
                physicallyDetached = true,
            ),
        )
    }

    @Test
    fun adbPayloadBoundsAndReadFailureMessages() {
        assertTrue(AdbTransport.isPayloadLengthValid(0))
        assertTrue(AdbTransport.isPayloadLengthValid(4096))
        assertTrue(AdbTransport.isPayloadLengthValid(AdbTransport.MAX_PAYLOAD_BYTES))
        assertFalse(AdbTransport.isPayloadLengthValid(-1))
        assertFalse(AdbTransport.isPayloadLengthValid(AdbTransport.MAX_PAYLOAD_BYTES + 1))

        assertEquals("read failed: EIO", AdbTransport.formatReadFailure(IOException("EIO")))
        assertEquals("read failed: io error", AdbTransport.formatReadFailure(IOException("")))
        assertEquals("read failed: io error", AdbTransport.formatReadFailure(null))
    }

    @Test
    fun failedAttemptsKeepTryingInsideTheReconnectWindow() {
        assertEquals(null, UsbLinkForegroundService.afterFailedAttempt(reconnectUntil = 120_000, now = 60_000))
        assertEquals(dev.caraalink.connection.WirelessPhase.FAILED, UsbLinkForegroundService.afterFailedAttempt(reconnectUntil = 120_000, now = 120_001))
        assertEquals(
            dev.caraalink.connection.WirelessPhase.HOTSPOT_CONFLICT,
            UsbLinkForegroundService.afterFailedAttempt(reconnectUntil = 120_000, now = 120_001, hotspotBlocking = true),
        )
        assertEquals(dev.caraalink.connection.WirelessPhase.FAILED, UsbLinkForegroundService.afterFailedAttempt(reconnectUntil = 0, now = 5_000))
    }

    @Test
    fun adbMaxDataNegotiationClampsInvalidAndOversizedValues() {
        assertEquals(0x4000, AdbTransport.negotiateMaxData(version = 0x01000001, peerMaxData = 0x4000))
        assertEquals(4096, AdbTransport.negotiateMaxData(version = 0x01000000, peerMaxData = 0x1000))
        assertEquals(4096, AdbTransport.negotiateMaxData(version = 0x01000001, peerMaxData = 0))
        assertEquals(4096, AdbTransport.negotiateMaxData(version = 0x01000001, peerMaxData = -1024))
        assertEquals(512, AdbTransport.negotiateMaxData(version = 0x01000001, peerMaxData = 128))
        assertEquals(
            AdbTransport.MAX_PAYLOAD_BYTES,
            AdbTransport.negotiateMaxData(version = 0x01000001, peerMaxData = AdbTransport.MAX_PAYLOAD_BYTES * 2),
        )
    }

    @Test
    fun duplicateAutoStartIgnoredDuringActiveOrRetryingCableSession() {
        assertTrue(
            UsbLinkForegroundService.shouldIgnoreDuplicateAutoStart(
                forceRestart = false,
                physicallyDetached = false,
                stopping = false,
                sameTarget = true,
                link = CarLink.CABLE,
                phase = ConnectionPhase.STREAMING,
                hasSession = true,
                hasPendingReconnect = false,
            ),
        )
        assertTrue(
            UsbLinkForegroundService.shouldIgnoreDuplicateAutoStart(
                forceRestart = false,
                physicallyDetached = false,
                stopping = false,
                sameTarget = true,
                link = CarLink.CABLE,
                phase = ConnectionPhase.RECONNECTING,
                hasSession = false,
                hasPendingReconnect = true,
            ),
        )
        assertFalse(
            UsbLinkForegroundService.shouldIgnoreDuplicateAutoStart(
                forceRestart = true,
                physicallyDetached = false,
                stopping = false,
                sameTarget = true,
                link = CarLink.CABLE,
                phase = ConnectionPhase.STREAMING,
                hasSession = true,
                hasPendingReconnect = false,
            ),
        )
        assertFalse(
            UsbLinkForegroundService.shouldIgnoreDuplicateAutoStart(
                forceRestart = false,
                physicallyDetached = false,
                stopping = false,
                sameTarget = false,
                link = CarLink.CABLE,
                phase = ConnectionPhase.STREAMING,
                hasSession = true,
                hasPendingReconnect = false,
            ),
        )
    }

    @Test
    fun qdIdentityMatchesNeusoftAndQdVariantsOnly() {
        assertTrue(dev.caraalink.link.QdTransport.isQdIdentity("Neusoft", "QDriveLink"))
        assertTrue(dev.caraalink.link.QdTransport.isQdIdentity("QDLink", "Android"))
        assertTrue(dev.caraalink.link.QdTransport.isQdIdentity("Vendor", "QDriveLink"))
        assertFalse(dev.caraalink.link.QdTransport.isQdIdentity("Carbit", "CarbitDriverOversea"))
        assertFalse(dev.caraalink.link.QdTransport.isQdIdentity("EasyConnection", "PhoneLink"))
    }
}
