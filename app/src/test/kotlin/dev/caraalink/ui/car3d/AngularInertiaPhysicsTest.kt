package dev.caraalink.ui.car3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AngularInertiaPhysicsTest {

    @Test
    fun analyticalStepIsFramerateIndependentAcross60HzAnd120Hz() {
        val initialVelocity = 420f
        var vel60 = initialVelocity
        var angle60 = 0f
        repeat(60) {
            val s = AngularInertiaPhysics.step(vel60, 1f / 60f)
            angle60 += s.deltaAngleDeg
            vel60 = s.nextVelocityDegPerSec
        }

        var vel120 = initialVelocity
        var angle120 = 0f
        repeat(120) {
            val s = AngularInertiaPhysics.step(vel120, 1f / 120f)
            angle120 += s.deltaAngleDeg
            vel120 = s.nextVelocityDegPerSec
        }

        assertEquals(angle60, angle120, 0.25f)
        assertEquals(vel60, vel120, 0.25f)
        assertTrue("Car must coast significantly over 1 second", angle60 > 120f)
        assertTrue("Velocity must decay monotonically", vel60 in 0f..initialVelocity)
    }

    @Test
    fun velocitySamplerKeepsMomentumEvenWhenFinalTouchEventHasZeroDelta() {
        val sampler = SwipeVelocitySampler()
        val t0 = 1_000_000_000L
        // Fast swipe across 4 samples (~64ms total), ending with a 0f lift frame 10ms later
        sampler.addSample(t0, -10f)
        sampler.addSample(t0 + 16_000_000L, -12f)
        sampler.addSample(t0 + 32_000_000L, -11f)
        sampler.addSample(t0 + 48_000_000L, -9f)

        val releaseVel = sampler.computeVelocityDegPerSec(t0 + 58_000_000L)
        assertTrue("Negative swipe should retain strong negative velocity (got $releaseVel)", releaseVel < -500f)
        assertTrue(
            "Velocity must be bounded within max cap",
            abs(releaseVel) <= AngularInertiaPhysics.MAX_VELOCITY_DEG_PER_SEC,
        )
    }

    @Test
    fun velocitySamplerCancelsFlingWhenUserHoldsStillBeforeLifting() {
        val sampler = SwipeVelocitySampler()
        val t0 = 2_000_000_000L
        sampler.addSample(t0, 15f)
        sampler.addSample(t0 + 16_000_000L, 14f)

        // Finger paused for 120ms before lifting -> should not spin unexpectedly
        val pausedVel = sampler.computeVelocityDegPerSec(t0 + 140_000_000L)
        assertEquals(0f, pausedVel, 0.001f)
    }
}
