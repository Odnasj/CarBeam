package dev.caraalink.cockpit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingMotionMathTest {

    @Test
    fun gyroDeadzoneSuppressesStraightRoadJitterAndMapsLeftRightTurns() {
        assertEquals(0f, DrivingMotionMath.applyTurnDeadzone(0f), 0.0001f)
        assertEquals(0f, DrivingMotionMath.applyTurnDeadzone(0.06f), 0.0001f)
        assertEquals(0f, DrivingMotionMath.applyTurnDeadzone(-0.085f), 0.0001f)

        // Positive CCW yaw = turning left -> negative screen road curve
        val leftCurve = DrivingMotionMath.applyTurnDeadzone(0.32f)
        assertTrue(leftCurve < 0f && leftCurve > -1f)

        // Negative CW yaw = turning right -> positive screen road curve
        val rightCurve = DrivingMotionMath.applyTurnDeadzone(-0.32f)
        assertTrue(rightCurve > 0f && rightCurve < 1f)

        // Clamps cleanly at max yaw rate
        assertEquals(-1f, DrivingMotionMath.applyTurnDeadzone(1.5f), 0.0001f)
        assertEquals(1f, DrivingMotionMath.applyTurnDeadzone(-1.5f), 0.0001f)
    }

    @Test
    fun bearingDeltaWrapsCleanlyAcrossNorthAndAppliesRateDeadzone() {
        assertEquals(10f, DrivingMotionMath.computeBearingDeltaDegrees(355f, 5f), 0.001f)
        assertEquals(-10f, DrivingMotionMath.computeBearingDeltaDegrees(5f, 355f), 0.001f)

        assertEquals(0f, DrivingMotionMath.applyBearingRateDeadzone(3.0f), 0.0001f)
        assertEquals(0f, DrivingMotionMath.applyBearingRateDeadzone(-4.5f), 0.0001f)
        assertTrue(DrivingMotionMath.applyBearingRateDeadzone(16f) > 0f)
        assertTrue(DrivingMotionMath.applyBearingRateDeadzone(-16f) < 0f)
    }

    @Test
    fun smoothCurvatureSnapsTinyResidualBackToZero() {
        assertEquals(0f, DrivingMotionMath.smoothCurvature(0.01f, 0f, alpha = 0.2f), 0.0001f)
        val mid = DrivingMotionMath.smoothCurvature(0f, 0.8f, alpha = 0.25f)
        assertEquals(0.2f, mid, 0.001f)
    }

    @Test
    fun resolveSpeedUsesDopplerOrDisplacementFallbackAndRejectsNoise() {
        // Direct Doppler speed converts m/s -> km/h and clamps tiny drift to 0
        assertEquals(
            0,
            DrivingMotionMath.resolveSpeedKmh(
                hasSpeed = true,
                rawSpeedMps = 0.2f,
                distanceMeters = null,
                deltaTimeMs = null,
                maxAccuracyMeters = 5f,
                previousSpeedKmh = null,
            ),
        )
        assertEquals(
            54,
            DrivingMotionMath.resolveSpeedKmh(
                hasSpeed = true,
                rawSpeedMps = 15.0f,
                distanceMeters = null,
                deltaTimeMs = null,
                maxAccuracyMeters = 5f,
                previousSpeedKmh = 0,
            ),
        )

        // When provider omits speed (hasSpeed = false), compute from displacement / dt
        assertEquals(
            43,
            DrivingMotionMath.resolveSpeedKmh(
                hasSpeed = false,
                rawSpeedMps = 0f,
                distanceMeters = 24.0f,
                deltaTimeMs = 2_000L,
                maxAccuracyMeters = 8f,
                previousSpeedKmh = 0,
            ),
        )

        // Sub-noise jitter resolves to 0 km/h instead of null or phantom speed
        assertEquals(
            0,
            DrivingMotionMath.resolveSpeedKmh(
                hasSpeed = false,
                rawSpeedMps = 0f,
                distanceMeters = 4.0f,
                deltaTimeMs = 2_000L,
                maxAccuracyMeters = 10f,
                previousSpeedKmh = 12,
            ),
        )

        // Coarse cell/Wi-Fi accuracy (>45m) without Doppler speed preserves previous reading
        assertEquals(
            20,
            DrivingMotionMath.resolveSpeedKmh(
                hasSpeed = false,
                rawSpeedMps = 0f,
                distanceMeters = 80.0f,
                deltaTimeMs = 2_000L,
                maxAccuracyMeters = 120f,
                previousSpeedKmh = 20,
            ),
        )
    }

    @Test
    fun resolveEffectiveSpeedPrefersFreshEcuAndFallsBackToGps() {
        assertEquals(
            72 to SpeedSource.ECU,
            DrivingMotionMath.resolveEffectiveSpeed(ecuSpeedKmh = 72, ecuSpeedFresh = true, gpsSpeedKmh = 70),
        )
        assertEquals(
            70 to SpeedSource.GPS,
            DrivingMotionMath.resolveEffectiveSpeed(ecuSpeedKmh = 72, ecuSpeedFresh = false, gpsSpeedKmh = 70),
        )
        assertEquals(
            65 to SpeedSource.GPS,
            DrivingMotionMath.resolveEffectiveSpeed(ecuSpeedKmh = null, ecuSpeedFresh = true, gpsSpeedKmh = 65),
        )
        assertEquals(
            null to SpeedSource.NONE,
            DrivingMotionMath.resolveEffectiveSpeed(ecuSpeedKmh = null, ecuSpeedFresh = false, gpsSpeedKmh = null),
        )
    }

    @Test
    fun accumulateTripDistanceKmIntegratesMovingSpeedAndIgnoresIdleOrSpikes() {
        // 72 km/h for 10 seconds = 0.2 km
        val dist1 = DrivingMotionMath.accumulateTripDistanceKm(1.0, speedKmh = 72, deltaMs = 10_000L)
        assertEquals(1.2, dist1, 0.0001)

        // 0 km/h or null speed leaves distance unchanged
        assertEquals(1.2, DrivingMotionMath.accumulateTripDistanceKm(1.2, speedKmh = 0, deltaMs = 5_000L), 0.0001)
        assertEquals(1.2, DrivingMotionMath.accumulateTripDistanceKm(1.2, speedKmh = null, deltaMs = 5_000L), 0.0001)

        // Unreasonable jump (>15s sample gap) is clamped/ignored
        assertEquals(1.2, DrivingMotionMath.accumulateTripDistanceKm(1.2, speedKmh = 90, deltaMs = 60_000L), 0.0001)
    }
}
