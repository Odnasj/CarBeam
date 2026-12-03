package dev.caraalink.cockpit

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

enum class WeatherCondition(val labelRes: Int, val symbol: String) {
    CLEAR(R.string.weather_clear, "☀"),
    CLOUDY(R.string.weather_partly_cloudy, "⛅"),
    FOG(R.string.weather_fog, "🌫"),
    DRIZZLE(R.string.weather_drizzle, "🌦"),
    RAIN(R.string.weather_rain, "🌧"),
    SNOW(R.string.weather_snow, "❄"),
    STORM(R.string.weather_storm, "⛈"),
}

data class CarWeatherSnapshot(
    val temperatureCelsius: Double? = null,
    val condition: WeatherCondition? = null,
    val isDay: Boolean = true,
    val updatedAtMs: Long = 0L,
    val isLoading: Boolean = false,
) {
    fun formatTemperature(unit: AppSettings.SpeedUnit): String? {
        val c = temperatureCelsius ?: return null
        return if (unit == AppSettings.SpeedUnit.MPH) {
            "${((c * 9.0 / 5.0) + 32.0).roundToInt()}°F"
        } else {
            "${c.roundToInt()}°C"
        }
    }
}

/**
 * Fetches live local weather from Open-Meteo (zero API key, HTTPS) using the device's real
 * last known GPS/network coordinates, cached for 20 minutes. Never returns simulated weather.
 */
object CarWeatherRepository {

    private const val CACHE_TTL_MS = 20 * 60 * 1000L
    private val _state = MutableStateFlow(CarWeatherSnapshot())
    val state: StateFlow<CarWeatherSnapshot> = _state.asStateFlow()

    private val inFlight = AtomicBoolean(false)

    fun refreshIfNeeded(context: Context, force: Boolean = false) {
        val current = _state.value
        val now = System.currentTimeMillis()
        if (!force && current.temperatureCelsius != null && (now - current.updatedAtMs) < CACHE_TTL_MS) {
            return
        }
        val loc = lastKnownLocation(context) ?: return
        if (!inFlight.compareAndSet(false, true)) return

        _state.value = current.copy(isLoading = true)
        Thread({
            var conn: HttpURLConnection? = null
            try {
                val urlStr = String.format(
                    java.util.Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,is_day",
                    loc.latitude,
                    loc.longitude,
                )
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000
                    readTimeout = 6_000
                    requestMethod = "GET"
                }
                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val cur = JSONObject(body).optJSONObject("current")
                    if (cur != null && cur.has("temperature_2m")) {
                        val temp = cur.getDouble("temperature_2m")
                        val code = cur.optInt("weather_code", 0)
                        val isDay = cur.optInt("is_day", 1) == 1
                        _state.value = CarWeatherSnapshot(
                            temperatureCelsius = temp,
                            condition = mapWmoCode(code),
                            isDay = isDay,
                            updatedAtMs = System.currentTimeMillis(),
                            isLoading = false,
                        )
                        return@Thread
                    }
                }
                _state.value = _state.value.copy(isLoading = false)
            } catch (_: Throwable) {
                _state.value = _state.value.copy(isLoading = false)
            } finally {
                runCatching { conn?.disconnect() }
                inFlight.set(false)
            }
        }, "CarWeatherFetch").start()
    }

    @SuppressLint("MissingPermission")
    private fun lastKnownLocation(context: Context): Location? {
        val hasPerm = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return runCatching {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        }.getOrNull()
    }

    internal fun mapWmoCode(code: Int): WeatherCondition = when (code) {
        0 -> WeatherCondition.CLEAR
        1, 2, 3 -> WeatherCondition.CLOUDY
        45, 48 -> WeatherCondition.FOG
        51, 53, 55, 56, 57 -> WeatherCondition.DRIZZLE
        61, 63, 65, 66, 67, 80, 81, 82 -> WeatherCondition.RAIN
        71, 73, 75, 77, 85, 86 -> WeatherCondition.SNOW
        95, 96, 99 -> WeatherCondition.STORM
        else -> WeatherCondition.CLOUDY
    }
}
