package dev.caraalink.ui.car3d

import kotlin.math.abs
import kotlin.math.exp

/**
 * Framerate-independent exponential rotational inertia physics for 360° car showcases.
 * Uses the exact analytical integral of `v(t) = v0 * exp(-damping * t)` so coast distance
 * and deceleration feel identical across 60Hz, 90Hz, and 120Hz displays.
 */
object AngularInertiaPhysics {

    /** Exponential friction coefficient (1/s). ~2.4 gives a weighted, silky automotive turntable coast. */
    const val DEFAULT_DAMPING_PER_SEC = 2.4f

    /** Minimum release speed (deg/s) required to engage inertial coasting. */
    const val MIN_FLING_VELOCITY_DEG_PER_SEC = 24f

    /** Maximum angular velocity cap (deg/s) (~2 full turns per second). */
    const val MAX_VELOCITY_DEG_PER_SEC = 760f

    /** Stop threshold (deg/s) where coasting settles cleanly to rest. */
    const val STOP_VELOCITY_DEG_PER_SEC = 4.5f

    data class StepResult(
        val deltaAngleDeg: Float,
        val nextVelocityDegPerSec: Float,
    )

    fun step(
        velocityDegPerSec: Float,
        dtSec: Float,
        dampingPerSec: Float = DEFAULT_DAMPING_PER_SEC,
    ): StepResult {
        if (abs(velocityDegPerSec) <= STOP_VELOCITY_DEG_PER_SEC || dtSec <= 0f) {
            return StepResult(deltaAngleDeg = 0f, nextVelocityDegPerSec = 0f)
        }
        val safeDt = dtSec.coerceIn(0f, 0.05f)
        val decay = exp((-dampingPerSec * safeDt).toDouble()).toFloat()
        val delta = velocityDegPerSec * (1f - decay) / dampingPerSec
        val nextVelocity = velocityDegPerSec * decay
        return if (abs(nextVelocity) <= STOP_VELOCITY_DEG_PER_SEC) {
            StepResult(deltaAngleDeg = delta, nextVelocityDegPerSec = 0f)
        } else {
            StepResult(deltaAngleDeg = delta, nextVelocityDegPerSec = nextVelocity)
        }
    }

    fun normalizeDeg(deg: Float): Float {
        val mod = deg % 360f
        return if (mod < 0f) mod + 360f else mod
    }
}

/**
 * Sliding-window angular velocity tracker (lock-free, allocation-free circular buffer).
 * Avoids the "lastDx == 0" finger-lift drop that kills inertia on mobile touchscreens.
 */
class SwipeVelocitySampler {

    private val capacity = 20
    private val timesNs = LongArray(capacity)
    private val deltasDeg = FloatArray(capacity)
    private var writeIdx = 0
    private var count = 0

    fun reset() {
        writeIdx = 0
        count = 0
    }

    fun addSample(timeNanos: Long, deltaAngleDeg: Float) {
        timesNs[writeIdx] = timeNanos
        deltasDeg[writeIdx] = deltaAngleDeg
        writeIdx = (writeIdx + 1) % capacity
        if (count < capacity) count++
    }

    /**
     * Computes release angular velocity in degrees/second from the most recent ~100ms of swipe
     * activity before [releaseTimeNanos]. Returns 0f if the user paused before lifting.
     */
    fun computeVelocityDegPerSec(releaseTimeNanos: Long): Float {
        if (count == 0) return 0f

        val windowNs = 110_000_000L // 110ms window
        val pauseCutoffNs = 75_000_000L // Holding still >75ms before release cancels fling

        var totalDelta = 0f
        var oldestTime = Long.MAX_VALUE
        var newestTime = Long.MIN_VALUE
        var samplesInWindow = 0

        for (n in 0 until count) {
            val idx = (writeIdx - 1 - n + capacity) % capacity
            val t = timesNs[idx]
            if (releaseTimeNanos - t > windowNs) break
            totalDelta += deltasDeg[idx]
            if (t < oldestTime) oldestTime = t
            if (t > newestTime) newestTime = t
            samplesInWindow++
        }

        if (samplesInWindow == 0 || newestTime == Long.MIN_VALUE) return 0f
        val idleBeforeLiftNs = (releaseTimeNanos - newestTime).coerceAtLeast(0L)
        if (idleBeforeLiftNs > pauseCutoffNs) return 0f

        // Time span covering the trailing drag + lift gap (min 20ms to guard single-sample spikes)
        val spanNs = (releaseTimeNanos - oldestTime).coerceAtLeast(20_000_000L)
        val spanSec = spanNs / 1_000_000_000f
        val rawVel = totalDelta / spanSec

        // Gentle attenuation if the finger slowed down in the final 35..75ms
        val holdAttenuation = if (idleBeforeLiftNs > 35_000_000L) {
            1f - ((idleBeforeLiftNs - 35_000_000f) / (pauseCutoffNs - 35_000_000f)) * 0.65f
        } else {
            1f
        }

        val finalVel = rawVel * holdAttenuation
        if (abs(finalVel) < AngularInertiaPhysics.MIN_FLING_VELOCITY_DEG_PER_SEC) return 0f
        return finalVel.coerceIn(
            -AngularInertiaPhysics.MAX_VELOCITY_DEG_PER_SEC,
            AngularInertiaPhysics.MAX_VELOCITY_DEG_PER_SEC,
        )
    }
}
