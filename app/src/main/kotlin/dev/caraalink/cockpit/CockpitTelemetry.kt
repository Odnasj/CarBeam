package dev.caraalink.cockpit

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class CockpitTelemetryState(
    val clockText: String = "",
    val dateText: String = "",
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val speedKmh: Int? = null,
    val hasLocationPermission: Boolean = false,
    val gpsEnabled: Boolean = false,
)

/**
 * Collects real device and vehicle drive telemetry: digital clock, battery level/charging state,
 * and live GPS speed when foreground location permission is granted (never simulated data).
 */
class CockpitTelemetryMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(initialSnapshot(appContext))
    val state: StateFlow<CockpitTelemetryState> = _state.asStateFlow()

    private var started = false
    private var locationActive = false
    private var batteryReceiver: BroadcastReceiver? = null

    private val clockTick = object : Runnable {
        override fun run() {
            if (!started) return
            val now = Date()
            val locale = Locale.getDefault()
            val clockFmt = SimpleDateFormat("HH:mm", locale)
            val dateFmt = SimpleDateFormat("EEE, d MMM", locale)
            _state.value = _state.value.copy(
                clockText = clockFmt.format(now),
                dateText = dateFmt.format(now),
            )
            main.postDelayed(this, 10_000L)
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val kmh = if (location.hasSpeed()) {
                (location.speed * 3.6f).roundToInt().coerceAtLeast(0)
            } else {
                null
            }
            _state.value = _state.value.copy(
                speedKmh = kmh,
                gpsEnabled = true,
            )
        }

        override fun onProviderEnabled(provider: String) {
            _state.value = _state.value.copy(gpsEnabled = true)
        }

        override fun onProviderDisabled(provider: String) {
            _state.value = _state.value.copy(gpsEnabled = false, speedKmh = null)
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    fun start() {
        if (started) {
            refreshLocationTracking()
            return
        }
        started = true
        main.post(clockTick)
        registerBatteryReceiver()
        refreshLocationTracking()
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

    private fun registerBatteryReceiver() {
        if (batteryReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val (pct, charging) = readBatteryFromIntent(intent)
                _state.value = _state.value.copy(batteryPercent = pct, isCharging = charging)
            }
        }
        batteryReceiver = receiver
        val sticky = appContext.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val (pct, charging) = readBatteryFromIntent(sticky)
        _state.value = _state.value.copy(batteryPercent = pct, isCharging = charging)
    }

    fun stop() {
        if (!started) return
        started = false
        main.removeCallbacks(clockTick)
        batteryReceiver?.let { runCatching { appContext.unregisterReceiver(it) } }
        batteryReceiver = null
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
            val bm = context.getSystemService(BatteryManager::class.java)
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: 100
            val charging = bm?.isCharging ?: false
            val granted = hasLocationPermission(context)
            val lm = context.getSystemService(LocationManager::class.java)
            val gpsEnabled = runCatching { lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true }.getOrDefault(false)
            return CockpitTelemetryState(
                clockText = SimpleDateFormat("HH:mm", locale).format(now),
                dateText = SimpleDateFormat("EEE, d MMM", locale).format(now),
                batteryPercent = pct,
                isCharging = charging,
                speedKmh = null,
                hasLocationPermission = granted,
                gpsEnabled = gpsEnabled,
            )
        }

        private fun readBatteryFromIntent(intent: Intent?): Pair<Int, Boolean> {
            if (intent == null) return 100 to false
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else 100
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            return pct to charging
        }
    }
}
