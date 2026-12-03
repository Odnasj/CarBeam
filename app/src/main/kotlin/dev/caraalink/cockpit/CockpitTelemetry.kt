package dev.caraalink.cockpit

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

data class CockpitTelemetryState(
    val clockText: String = "",
    val dateText: String = "",
    val speedKmh: Int? = null,
    val isMoving: Boolean = false,
    /** Normalized signed road curve: negative = left turn, 0 = straight inside deadzone, positive = right turn. */
    val turnCurvature: Float = 0f,
    val hasLocationPermission: Boolean = false,
    val gpsEnabled: Boolean = false,
)

/**
 * Pure kinematic helper applying a Tesla-style stability deadzone threshold so straight highways
 * remain rock-steady while real vehicle turns smoothly curve the lane geometry.
 */
object DrivingMotionMath {
    const val GYRO_YAW_DEADZONE_RAD_PER_SEC = 0.085f
    const val GYRO_YAW_MAX_RAD_PER_SEC = 0.58f
    const val BEARING_DEADZONE_DEG_PER_SEC = 4.5f
    const val BEARING_MAX_DEG_PER_SEC = 28f
    const val MOVING_SPEED_THRESHOLD_KMH = 3

    /**
     * Converts raw signed yaw rate (rad/s, CCW-positive when viewed from above) into normalized
     * screen turn curvature (`-1f` left .. `0f` straight .. `+1f` right) using a deadzone threshold.
     */
    fun applyTurnDeadzone(
        rawYawRadPerSec: Float,
        deadzoneRadPerSec: Float = GYRO_YAW_DEADZONE_RAD_PER_SEC,
        maxTurnRadPerSec: Float = GYRO_YAW_MAX_RAD_PER_SEC,
    ): Float {
        val mag = abs(rawYawRadPerSec)
        if (mag <= deadzoneRadPerSec || maxTurnRadPerSec <= deadzoneRadPerSec) return 0f
        val normalized = ((mag - deadzoneRadPerSec) / (maxTurnRadPerSec - deadzoneRadPerSec)).coerceIn(0f, 1f)
        // Positive CCW yaw around Earth-up = turning left (screen curvature negative), CW = turning right (+)
        return -sign(rawYawRadPerSec) * normalized
    }

    /** Shortest signed angular delta from [prevBearingDeg] to [nextBearingDeg] in `[-180, 180]`. */
    fun computeBearingDeltaDegrees(prevBearingDeg: Float, nextBearingDeg: Float): Float {
        var delta = (nextBearingDeg - prevBearingDeg) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    /** Maps GPS bearing angular rate (`deg/s`, clockwise-positive) using a deadzone threshold. */
    fun applyBearingRateDeadzone(
        degPerSec: Float,
        deadzoneDegPerSec: Float = BEARING_DEADZONE_DEG_PER_SEC,
        maxDegPerSec: Float = BEARING_MAX_DEG_PER_SEC,
    ): Float {
        val mag = abs(degPerSec)
        if (mag <= deadzoneDegPerSec || maxDegPerSec <= deadzoneDegPerSec) return 0f
        val normalized = ((mag - deadzoneDegPerSec) / (maxDegPerSec - deadzoneDegPerSec)).coerceIn(0f, 1f)
        return sign(degPerSec) * normalized
    }

    fun smoothCurvature(current: Float, target: Float, alpha: Float = 0.22f): Float {
        val blended = current + (target - current) * alpha.coerceIn(0.01f, 1f)
        return if (abs(blended) < 0.012f && target == 0f) 0f else blended.coerceIn(-1f, 1f)
    }
}

/**
 * Collects real device and vehicle drive telemetry: digital clock, live GPS speed,
 * and thresholded vehicle turn curvature via gravity-aligned gyroscope with GPS bearing fallback.
 */
class CockpitTelemetryMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(initialSnapshot(appContext))
    val state: StateFlow<CockpitTelemetryState> = _state.asStateFlow()

    private var started = false
    private var locationActive = false
    private var sensorsActive = false
    private var cachedLocale: Locale = Locale.getDefault()
    private var clockFmt = SimpleDateFormat("HH:mm", cachedLocale)
    private var dateFmt = SimpleDateFormat("EEE, d MMM", cachedLocale)

    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 9.81f
    private var hasGravitySample = false
    private var hasGyroSensor = false
    private var smoothedGyroCurvature = 0f
    private var smoothedBearingCurvature = 0f
    private var lastBearingDeg: Float? = null
    private var lastBearingTimeMs: Long = 0L
    private var lastTurnEmitMs: Long = 0L

    private val clockTick = object : Runnable {
        override fun run() {
            if (!started) return
            val now = Date()
            val locale = Locale.getDefault()
            if (locale != cachedLocale) {
                cachedLocale = locale
                clockFmt = SimpleDateFormat("HH:mm", locale)
                dateFmt = SimpleDateFormat("EEE, d MMM", locale)
            }
            // Decay bearing curvature cleanly back to straight if GPS bearing hasn't updated recently
            val nowMs = System.currentTimeMillis()
            if (!hasGyroSensor && nowMs - lastBearingTimeMs > 2_000L && abs(smoothedBearingCurvature) > 0.01f) {
                smoothedBearingCurvature = DrivingMotionMath.smoothCurvature(smoothedBearingCurvature, 0f, alpha = 0.45f)
            }
            _state.value = _state.value.copy(
                clockText = clockFmt.format(now),
                dateText = dateFmt.format(now),
                turnCurvature = combinedCurvature(),
            )
            main.postDelayed(this, 10_000L)
        }
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                    val alpha = if (hasGravitySample) 0.12f else 1f
                    gravityX += (event.values[0] - gravityX) * alpha
                    gravityY += (event.values[1] - gravityY) * alpha
                    gravityZ += (event.values[2] - gravityZ) * alpha
                    hasGravitySample = true
                }
                Sensor.TYPE_GYROSCOPE -> {
                    val mag = sqrt(gravityX * gravityX + gravityY * gravityY + gravityZ * gravityZ)
                    val yawAroundUp = if (mag > 2.5f) {
                        (event.values[0] * gravityX + event.values[1] * gravityY + event.values[2] * gravityZ) / mag
                    } else {
                        event.values[2]
                    }
                    val target = DrivingMotionMath.applyTurnDeadzone(yawAroundUp)
                    val next = DrivingMotionMath.smoothCurvature(smoothedGyroCurvature, target, alpha = 0.22f)
                    if (abs(next - smoothedGyroCurvature) > 0.015f || (next == 0f && smoothedGyroCurvature != 0f)) {
                        smoothedGyroCurvature = next
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastTurnEmitMs >= 50L || next == 0f) {
                            lastTurnEmitMs = nowMs
                            _state.value = _state.value.copy(turnCurvature = combinedCurvature())
                        }
                    }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val kmh = if (location.hasSpeed()) {
                (location.speed * 3.6f).roundToInt().coerceAtLeast(0)
            } else {
                null
            }
            val nowMs = System.currentTimeMillis()
            if (location.hasBearing() && (kmh ?: 0) >= 8) {
                val prev = lastBearingDeg
                if (prev != null && lastBearingTimeMs > 0L) {
                    val dtSec = ((nowMs - lastBearingTimeMs) / 1_000f).coerceIn(0.4f, 6f)
                    val deltaDeg = DrivingMotionMath.computeBearingDeltaDegrees(prev, location.bearing)
                    val degPerSec = deltaDeg / dtSec
                    val target = DrivingMotionMath.applyBearingRateDeadzone(degPerSec)
                    smoothedBearingCurvature = DrivingMotionMath.smoothCurvature(smoothedBearingCurvature, target, alpha = 0.35f)
                }
                lastBearingDeg = location.bearing
                lastBearingTimeMs = nowMs
            } else {
                smoothedBearingCurvature = DrivingMotionMath.smoothCurvature(smoothedBearingCurvature, 0f, alpha = 0.45f)
                lastBearingDeg = null
                lastBearingTimeMs = nowMs
            }

            _state.value = _state.value.copy(
                speedKmh = kmh,
                isMoving = (kmh ?: 0) >= DrivingMotionMath.MOVING_SPEED_THRESHOLD_KMH,
                turnCurvature = combinedCurvature(),
                gpsEnabled = true,
            )
        }

        override fun onProviderEnabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                _state.value = _state.value.copy(gpsEnabled = true)
                if (started) refreshLocationTracking()
            }
        }

        override fun onProviderDisabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                locationActive = false
                smoothedBearingCurvature = 0f
                _state.value = _state.value.copy(
                    gpsEnabled = false,
                    speedKmh = null,
                    isMoving = false,
                    turnCurvature = combinedCurvature(),
                )
            }
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private fun combinedCurvature(): Float = when {
        hasGyroSensor && abs(smoothedGyroCurvature) > 0.01f -> smoothedGyroCurvature
        abs(smoothedBearingCurvature) > 0.01f -> smoothedBearingCurvature
        else -> 0f
    }

    fun start() {
        if (started) {
            refreshLocationTracking()
            return
        }
        started = true
        main.post(clockTick)
        startMotionSensors()
        refreshLocationTracking()
    }

    private fun startMotionSensors() {
        if (sensorsActive) return
        val sm = appContext.getSystemService(SensorManager::class.java) ?: return
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val gravity = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        hasGyroSensor = gyro != null
        if (gyro != null) {
            sm.registerListener(sensorListener, gyro, SensorManager.SENSOR_DELAY_UI, main)
        }
        if (gravity != null) {
            sm.registerListener(sensorListener, gravity, SensorManager.SENSOR_DELAY_NORMAL, main)
        }
        sensorsActive = gyro != null || gravity != null
    }

    private fun stopMotionSensors() {
        if (!sensorsActive) return
        runCatching { appContext.getSystemService(SensorManager::class.java)?.unregisterListener(sensorListener) }
        sensorsActive = false
        smoothedGyroCurvature = 0f
        smoothedBearingCurvature = 0f
    }

    fun refreshLocationTracking() {
        val granted = hasLocationPermission(appContext)
        val lm = appContext.getSystemService(LocationManager::class.java)
        val gpsEnabled = runCatching { lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true }.getOrDefault(false)
        _state.value = _state.value.copy(
            hasLocationPermission = granted,
            gpsEnabled = gpsEnabled,
        )
        if (!granted || lm == null) {
            stopLocationUpdates(lm)
            return
        }
        if (locationActive) return
        requestLocationUpdates(lm)
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdates(lm: LocationManager) {
        runCatching {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_500L, 1f, locationListener, Looper.getMainLooper())
                locationActive = true
            }
        }
    }

    private fun stopLocationUpdates(lm: LocationManager?) {
        if (!locationActive) return
        runCatching { lm?.removeUpdates(locationListener) }
        locationActive = false
    }

    fun stop() {
        if (!started) return
        started = false
        main.removeCallbacks(clockTick)
        stopMotionSensors()
        val lm = appContext.getSystemService(LocationManager::class.java)
        stopLocationUpdates(lm)
    }

    companion object {
        fun hasLocationPermission(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun initialSnapshot(context: Context): CockpitTelemetryState {
            val now = Date()
            val locale = Locale.getDefault()
            val granted = hasLocationPermission(context)
            val lm = context.getSystemService(LocationManager::class.java)
            val gpsEnabled = runCatching { lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true }.getOrDefault(false)
            return CockpitTelemetryState(
                clockText = SimpleDateFormat("HH:mm", locale).format(now),
                dateText = SimpleDateFormat("EEE, d MMM", locale).format(now),
                speedKmh = null,
                isMoving = false,
                turnCurvature = 0f,
                hasLocationPermission = granted,
                gpsEnabled = gpsEnabled,
            )
        }
    }
}
