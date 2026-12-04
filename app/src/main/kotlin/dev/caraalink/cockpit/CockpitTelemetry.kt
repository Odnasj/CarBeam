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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import dev.caraalink.obd.ObdConnectionManager
import dev.caraalink.obd.ObdLiveSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

enum class SpeedSource {
    NONE,
    GPS,
    ECU,
}

data class CockpitTelemetryState(
    val clockText: String = "",
    val dateText: String = "",
    val speedKmh: Int? = null,
    val speedSource: SpeedSource = SpeedSource.NONE,
    val isMoving: Boolean = false,
    /** Normalized signed road curve: negative = left turn, 0 = straight inside deadzone, positive = right turn. */
    val turnCurvature: Float = 0f,
    val hasLocationPermission: Boolean = false,
    val gpsEnabled: Boolean = false,
    val tripDistanceKm: Double = 0.0,
    val tripDurationSec: Long = 0L,
    val tripAvgSpeedKmh: Int = 0,
    val tripMaxSpeedKmh: Int = 0,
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
    private const val MAX_FALLBACK_ACCURACY_METERS = 45f

    /**
     * Prefers fresh ECU speed from OBD-II when available, transparently falling back to GPS speed
     * whenever no OBD adapter is connected or its speed frame becomes stale.
     */
    fun resolveEffectiveSpeed(
        ecuSpeedKmh: Int?,
        ecuSpeedFresh: Boolean,
        gpsSpeedKmh: Int?,
    ): Pair<Int?, SpeedSource> {
        if (ecuSpeedFresh && ecuSpeedKmh != null) {
            return ecuSpeedKmh.coerceIn(0, 300) to SpeedSource.ECU
        }
        if (gpsSpeedKmh != null) {
            return gpsSpeedKmh.coerceIn(0, 300) to SpeedSource.GPS
        }
        return null to SpeedSource.NONE
    }

    /** Integrates live speed (`km/h`) into cumulative trip distance (`km`), clamping unreasonable sample gaps. */
    fun accumulateTripDistanceKm(
        currentDistanceKm: Double,
        speedKmh: Int?,
        deltaMs: Long,
    ): Double {
        if (speedKmh == null || speedKmh < 1 || deltaMs !in 100L..15_000L) {
            return currentDistanceKm
        }
        val hours = deltaMs / 3_600_000.0
        return (currentDistanceKm + speedKmh * hours).coerceAtLeast(currentDistanceKm)
    }

    /**
     * Resolves integer speed in km/h from a location fix, falling back to displacement / elapsed
     * time when the device provider omits Doppler speed (`!hasSpeed`) while guarding against
     * low-accuracy cell/Wi-Fi jitter.
     */
    fun resolveSpeedKmh(
        hasSpeed: Boolean,
        rawSpeedMps: Float,
        distanceMeters: Float?,
        deltaTimeMs: Long?,
        maxAccuracyMeters: Float?,
        previousSpeedKmh: Int?,
    ): Int? {
        if (hasSpeed && rawSpeedMps.isFinite() && rawSpeedMps >= 0f) {
            if (rawSpeedMps < 0.45f) return 0
            return (rawSpeedMps * 3.6f).roundToInt().coerceIn(0, 280)
        }
        if (distanceMeters != null && distanceMeters.isFinite() && distanceMeters >= 0f &&
            deltaTimeMs != null && deltaTimeMs in 500L..12_000L
        ) {
            val acc = maxAccuracyMeters?.takeIf { it.isFinite() && it > 0f } ?: 12f
            if (acc > MAX_FALLBACK_ACCURACY_METERS) {
                return previousSpeedKmh
            }
            val noiseFloorM = maxOf(3.0f, acc * 0.65f)
            if (distanceMeters <= noiseFloorM) return 0
            val derivedKmh = (distanceMeters / (deltaTimeMs / 1_000f)) * 3.6f
            if (derivedKmh.isFinite()) {
                return derivedKmh.roundToInt().coerceIn(0, 280)
            }
        }
        return previousSpeedKmh
    }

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
 * Collects real device and vehicle drive telemetry: digital clock, fused OBD-II ECU + GPS/Fused speed,
 * trip computer metrics (distance/duration/avg/max), and thresholded turn curvature via gyroscope
 * with GPS bearing fallback.
 */
class CockpitTelemetryMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val engine = SharedTelemetryEngine.get(appContext)
    val state: StateFlow<CockpitTelemetryState> = engine.state
    private var clientStarted = false

    fun start() {
        if (clientStarted) {
            engine.refreshLocationTracking()
            return
        }
        clientStarted = true
        engine.acquire()
    }

    fun refreshLocationTracking() {
        engine.refreshLocationTracking()
    }

    fun resetTrip() {
        engine.resetTrip()
    }

    fun stop() {
        if (!clientStarted) return
        clientStarted = false
        engine.release()
    }

    companion object {
        fun resetTrip(context: Context) {
            SharedTelemetryEngine.get(context.applicationContext).resetTrip()
        }

        fun hasLocationPermission(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun initialSnapshot(context: Context): CockpitTelemetryState {
            val now = Date()
            val locale = Locale.getDefault()
            val granted = hasLocationPermission(context)
            val lm = context.getSystemService(LocationManager::class.java)
            val gpsEnabled = isAnySpeedProviderEnabled(lm)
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

        internal fun isAnySpeedProviderEnabled(lm: LocationManager?): Boolean {
            if (lm == null) return false
            val gps = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
            val fused = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
            } else {
                false
            }
            val net = runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
            return gps || fused || net
        }
    }
}

private class SharedTelemetryEngine private constructor(
    private val appContext: Context,
) {
    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(CockpitTelemetryMonitor.initialSnapshot(appContext))
    val state: StateFlow<CockpitTelemetryState> = _state.asStateFlow()

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var obdCollectJob: Job? = null
    private var refCount = 0
    private var started = false
    private val registeredProviders = LinkedHashSet<String>()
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

    private var lastPrecisionLocation: Location? = null
    private var lastPrecisionFixMs: Long = 0L
    private var latestGpsSpeedKmh: Int? = null
    private var latestObd: ObdLiveSnapshot = ObdConnectionManager.state.value

    private var tripStartElapsedMs: Long? = null
    private var lastTripSampleElapsedMs: Long = 0L
    private var tripDistanceKm: Double = 0.0
    private var tripMaxSpeedKmh: Int = 0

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
            publishFusedTelemetry(
                nowMs = nowMs,
                clockText = clockFmt.format(now),
                dateText = dateFmt.format(now),
            )
            main.postDelayed(this, 1_000L)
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
            val nowMs = System.currentTimeMillis()
            val provider = location.provider
            val isHighPrecision = provider == LocationManager.GPS_PROVIDER ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && provider == LocationManager.FUSED_PROVIDER)

            // Never let coarse network fixes clobber a recent GPS/Fused fix
            if (!isHighPrecision && lastPrecisionFixMs > 0L && nowMs - lastPrecisionFixMs < 8_000L) {
                return
            }

            val prev = if (isHighPrecision) lastPrecisionLocation else null
            val distanceM = if (prev != null) prev.distanceTo(location) else null
            val dtMs = if (prev != null) {
                val nanoDelta = location.elapsedRealtimeNanos - prev.elapsedRealtimeNanos
                if (nanoDelta > 0L) nanoDelta / 1_000_000L else (location.time - prev.time)
            } else {
                null
            }
            val maxAcc = when {
                location.hasAccuracy() && prev?.hasAccuracy() == true -> maxOf(location.accuracy, prev.accuracy)
                location.hasAccuracy() -> location.accuracy
                prev?.hasAccuracy() == true -> prev.accuracy
                else -> null
            }

            val kmh = DrivingMotionMath.resolveSpeedKmh(
                hasSpeed = location.hasSpeed(),
                rawSpeedMps = location.speed,
                distanceMeters = distanceM,
                deltaTimeMs = dtMs,
                maxAccuracyMeters = maxAcc,
                previousSpeedKmh = latestGpsSpeedKmh,
            )
            latestGpsSpeedKmh = kmh

            if (isHighPrecision) {
                lastPrecisionLocation = location
                lastPrecisionFixMs = nowMs
            }

            val effectiveForBearing = latestObd.takeIf { it.hasFreshSpeed(nowMs) }?.speedKmh ?: kmh ?: 0
            if (location.hasBearing() && effectiveForBearing >= 8) {
                val prevBearing = lastBearingDeg
                if (prevBearing != null && lastBearingTimeMs > 0L) {
                    val dtSec = ((nowMs - lastBearingTimeMs) / 1_000f).coerceIn(0.4f, 6f)
                    val deltaDeg = DrivingMotionMath.computeBearingDeltaDegrees(prevBearing, location.bearing)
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

            publishFusedTelemetry(nowMs = nowMs, gpsEnabledOverride = true)
        }

        override fun onProviderEnabled(provider: String) {
            if (started) refreshLocationTracking()
        }

        override fun onProviderDisabled(provider: String) {
            registeredProviders.remove(provider)
            val lm = appContext.getSystemService(LocationManager::class.java)
            val anyEnabled = CockpitTelemetryMonitor.isAnySpeedProviderEnabled(lm)
            if (!anyEnabled) {
                smoothedBearingCurvature = 0f
                lastPrecisionLocation = null
                latestGpsSpeedKmh = null
            }
            publishFusedTelemetry(nowMs = System.currentTimeMillis(), gpsEnabledOverride = anyEnabled)
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private fun publishFusedTelemetry(
        nowMs: Long,
        clockText: String? = null,
        dateText: String? = null,
        gpsEnabledOverride: Boolean? = null,
    ) {
        val elapsedMs = android.os.SystemClock.elapsedRealtime()
        val (effectiveSpeed, source) = DrivingMotionMath.resolveEffectiveSpeed(
            ecuSpeedKmh = latestObd.speedKmh,
            ecuSpeedFresh = latestObd.hasFreshSpeed(nowMs),
            gpsSpeedKmh = latestGpsSpeedKmh,
        )

        if (effectiveSpeed != null) {
            if (effectiveSpeed >= DrivingMotionMath.MOVING_SPEED_THRESHOLD_KMH && tripStartElapsedMs == null) {
                tripStartElapsedMs = elapsedMs
                lastTripSampleElapsedMs = elapsedMs
            }
            if (lastTripSampleElapsedMs > 0L) {
                val delta = elapsedMs - lastTripSampleElapsedMs
                if (delta >= 100L) {
                    tripDistanceKm = DrivingMotionMath.accumulateTripDistanceKm(tripDistanceKm, effectiveSpeed, delta)
                    lastTripSampleElapsedMs = elapsedMs
                }
            } else {
                lastTripSampleElapsedMs = elapsedMs
            }
            if (effectiveSpeed > tripMaxSpeedKmh) {
                tripMaxSpeedKmh = effectiveSpeed
            }
        } else {
            lastTripSampleElapsedMs = 0L
        }

        val durationSec = tripStartElapsedMs?.let { ((elapsedMs - it) / 1_000L).coerceAtLeast(0L) } ?: 0L
        val avgSpeed = if (durationSec >= 5L && tripDistanceKm > 0.01) {
            (tripDistanceKm / (durationSec / 3_600.0)).roundToInt().coerceIn(0, 300)
        } else {
            0
        }

        val current = _state.value
        _state.value = current.copy(
            clockText = clockText ?: current.clockText,
            dateText = dateText ?: current.dateText,
            speedKmh = effectiveSpeed,
            speedSource = source,
            isMoving = (effectiveSpeed ?: 0) >= DrivingMotionMath.MOVING_SPEED_THRESHOLD_KMH,
            turnCurvature = combinedCurvature(),
            gpsEnabled = gpsEnabledOverride ?: current.gpsEnabled,
            tripDistanceKm = tripDistanceKm,
            tripDurationSec = durationSec,
            tripAvgSpeedKmh = avgSpeed,
            tripMaxSpeedKmh = tripMaxSpeedKmh,
        )
    }

    fun resetTrip() {
        main.post {
            tripStartElapsedMs = null
            lastTripSampleElapsedMs = 0L
            tripDistanceKm = 0.0
            tripMaxSpeedKmh = 0
            publishFusedTelemetry(nowMs = System.currentTimeMillis())
        }
    }

    private fun combinedCurvature(): Float = when {
        hasGyroSensor && abs(smoothedGyroCurvature) > 0.01f -> smoothedGyroCurvature
        abs(smoothedBearingCurvature) > 0.01f -> smoothedBearingCurvature
        else -> 0f
    }

    fun acquire() {
        main.post {
            refCount++
            if (!started) {
                started = true
                main.post(clockTick)
                startMotionSensors()
                obdCollectJob?.cancel()
                obdCollectJob = engineScope.launch {
                    ObdConnectionManager.state.collectLatest { obd ->
                        latestObd = obd
                        publishFusedTelemetry(nowMs = System.currentTimeMillis())
                    }
                }
            }
            refreshLocationTracking()
        }
    }

    fun release() {
        main.post {
            if (refCount > 0) refCount--
            if (refCount == 0 && started) {
                started = false
                main.removeCallbacks(clockTick)
                obdCollectJob?.cancel()
                obdCollectJob = null
                stopMotionSensors()
                val lm = appContext.getSystemService(LocationManager::class.java)
                stopLocationUpdates(lm)
            }
        }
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
        val run = Runnable {
            val granted = CockpitTelemetryMonitor.hasLocationPermission(appContext)
            val lm = appContext.getSystemService(LocationManager::class.java)
            val gpsEnabled = CockpitTelemetryMonitor.isAnySpeedProviderEnabled(lm)
            _state.value = _state.value.copy(
                hasLocationPermission = granted,
                gpsEnabled = gpsEnabled,
            )
            if (!started || !granted || lm == null) {
                if (!granted || lm == null) stopLocationUpdates(lm)
                return@Runnable
            }
            requestLocationUpdates(lm)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            run.run()
        } else {
            main.post(run)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdates(lm: LocationManager) {
        val desired = buildList {
            add(LocationManager.GPS_PROVIDER to 1_000L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER to 1_000L)
            }
            add(LocationManager.NETWORK_PROVIDER to 2_500L)
        }

        val wasEmpty = registeredProviders.isEmpty()
        for ((provider, minTimeMs) in desired) {
            if (registeredProviders.contains(provider)) continue
            val enabled = runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
            if (!enabled) continue
            runCatching {
                lm.requestLocationUpdates(provider, minTimeMs, 0f, locationListener, Looper.getMainLooper())
                registeredProviders.add(provider)
            }
        }

        if (wasEmpty && latestGpsSpeedKmh == null) {
            seedFromLastKnownLocation(lm)
        }
    }

    @SuppressLint("MissingPermission")
    private fun seedFromLastKnownLocation(lm: LocationManager) {
        val candidates = buildList {
            add(LocationManager.GPS_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
        }
        var freshest: Location? = null
        for (provider in candidates) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (freshest == null || loc.time > freshest.time) {
                freshest = loc
            }
        }
        val fix = freshest ?: return
        val ageMs = System.currentTimeMillis() - fix.time
        if (ageMs in 0L..120_000L) {
            lastPrecisionLocation = fix
            lastPrecisionFixMs = fix.time
            val initialKmh = if (ageMs <= 15_000L && fix.hasSpeed()) {
                DrivingMotionMath.resolveSpeedKmh(
                    hasSpeed = true,
                    rawSpeedMps = fix.speed,
                    distanceMeters = null,
                    deltaTimeMs = null,
                    maxAccuracyMeters = if (fix.hasAccuracy()) fix.accuracy else null,
                    previousSpeedKmh = 0,
                )
            } else {
                0
            }
            latestGpsSpeedKmh = initialKmh
            publishFusedTelemetry(nowMs = System.currentTimeMillis(), gpsEnabledOverride = true)
        }
    }

    private fun stopLocationUpdates(lm: LocationManager?) {
        if (registeredProviders.isEmpty()) return
        runCatching { lm?.removeUpdates(locationListener) }
        registeredProviders.clear()
        lastPrecisionLocation = null
        lastPrecisionFixMs = 0L
        latestGpsSpeedKmh = null
    }

    companion object {
        @Volatile
        private var instance: SharedTelemetryEngine? = null

        fun get(appContext: Context): SharedTelemetryEngine =
            instance ?: synchronized(this) {
                instance ?: SharedTelemetryEngine(appContext).also { instance = it }
            }
    }
}

