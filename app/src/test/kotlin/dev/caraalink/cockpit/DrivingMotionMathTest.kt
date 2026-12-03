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
}
