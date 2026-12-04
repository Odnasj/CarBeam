package dev.caraalink.auto

import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.AudioRouteSnapshot
import dev.caraalink.cockpit.CarWeatherSnapshot
import dev.caraalink.cockpit.CockpitTelemetryState
import dev.caraalink.cockpit.SpeedSource
import dev.caraalink.obd.ObdConnectionState
import dev.caraalink.obd.ObdLiveSnapshot
import dev.caraalink.settings.AppSettings
import dev.caraalink.voice.VoiceUiState
import java.util.Locale
import kotlin.math.roundToInt

data class CarPaneRowModel(
    val title: String,
    val subtitle: String? = null,
)

data class CarMotorLabels(
    val noObdTitle: String,
    val noObdBody: String,
    val standbyStatus: String,
    val connectingStatus: String,
    val initializingStatus: String,
    val errorStatus: String,
    val liveStatus: String,
    val speedLabel: String,
    val ecuSource: String,
    val gpsSource: String,
    val coolantLabel: String,
    val loadLabel: String,
    val fuelLabel: String,
    val dtcNoneText: String,
    val dtcWarningPrefix: String,
    val speedUnitKmh: String,
    val speedUnitMph: String,
)

data class CarTripLabels(
    val speedLabel: String,
    val distanceLabel: String,
    val durationLabel: String,
    val avgLabel: String,
    val maxLabel: String,
    val clockLabel: String,
    val ecuSource: String,
    val gpsSource: String,
    val gpsMissingPerm: String,
    val gpsOff: String,
    val gpsReady: String,
    val speedUnitKmh: String,
    val speedUnitMph: String,
)

data class CarWeatherLabels(
    val currentTitle: String,
    val loadingText: String,
    val unavailableText: String,
    val dayMode: String,
    val nightMode: String,
    val ambientLabel: String,
    val driveModeLabel: String,
    val speedUnitKmh: String,
    val speedUnitMph: String,
)

data class CarVoiceLabels(
    val readyTitle: String,
    val readyHint: String,
    val listeningTitle: String,
    val speakNowHint: String,
    val btMicLabel: String,
    val phoneMicLabel: String,
    val btAudioLabel: String,
    val phoneSpeakerLabel: String,
    val commandsHintTitle: String,
    val commandsHintBody: String,
)

/**
 * Pure Kotlin state-to-PaneRow mapper for native Android Auto (`CarAppService`) templates.
 * Always enforces Android Auto's Pane limits (1..4 rows).
 */
object CarBeamCarStateMapper {

    const val MAX_PANE_ROWS = 4

    fun formatSpeed(
        speedKmh: Int?,
        unit: AppSettings.SpeedUnit,
        kmhLabel: String = "km/h",
        mphLabel: String = "mph",
    ): String {
        if (speedKmh == null) {
            val unitSuffix = if (unit == AppSettings.SpeedUnit.MPH) mphLabel else kmhLabel
            return "-- $unitSuffix"
        }
        return if (unit == AppSettings.SpeedUnit.MPH) {
            "${(speedKmh * 0.621371f).roundToInt()} $mphLabel"
        } else {
            "$speedKmh $kmhLabel"
        }
    }

    fun formatTempCelsius(tempC: Int, unit: AppSettings.SpeedUnit): String =
        if (unit == AppSettings.SpeedUnit.MPH) {
            "${((tempC * 9.0 / 5.0) + 32.0).roundToInt()}°F"
        } else {
            "$tempC°C"
        }

    fun formatTripDistance(distanceKm: Double, unit: AppSettings.SpeedUnit): String =
        if (unit == AppSettings.SpeedUnit.MPH) {
            val miles = distanceKm * 0.621371
            String.format(Locale.US, "%.1f mi", miles)
        } else {
            String.format(Locale.US, "%.1f km", distanceKm)
        }

    fun formatDuration(durationSec: Long): String {
        val total = durationSec.coerceAtLeast(0L)
        val hours = total / 3600L
        val mins = (total % 3600L) / 60L
        val secs = total % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%dh %02dm", hours, mins)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun buildMotorRows(
        obd: ObdLiveSnapshot,
        telemetry: CockpitTelemetryState,
        unit: AppSettings.SpeedUnit,
        labels: CarMotorLabels,
    ): List<CarPaneRowModel> {
        val effectiveSpeed = telemetry.speedKmh ?: obd.speedKmh
        val speedStr = formatSpeed(effectiveSpeed, unit, labels.speedUnitKmh, labels.speedUnitMph)
        val sourceText = when (telemetry.speedSource) {
            SpeedSource.ECU -> labels.ecuSource
            SpeedSource.GPS -> labels.gpsSource
            SpeedSource.NONE -> if (obd.isConnected) labels.ecuSource else labels.gpsSource
        }

        if (!obd.isConnected) {
            val statusSub = when (obd.connectionState) {
                ObdConnectionState.CONNECTING -> labels.connectingStatus
                ObdConnectionState.INITIALIZING -> labels.initializingStatus
                ObdConnectionState.ERROR -> obd.statusMessage ?: labels.errorStatus
                ObdConnectionState.DISCONNECTED -> obd.deviceName?.let { "$it · ${labels.standbyStatus}" } ?: labels.standbyStatus
                ObdConnectionState.CONNECTED -> labels.liveStatus
            }
            return listOf(
                CarPaneRowModel(
                    title = labels.noObdTitle,
                    subtitle = labels.noObdBody,
                ),
                CarPaneRowModel(
                    title = "${labels.speedLabel}: $speedStr",
                    subtitle = "$sourceText · $statusSub",
                ),
            ).take(MAX_PANE_ROWS)
        }

        val rows = ArrayList<CarPaneRowModel>(4)
        val rpmText = obd.rpm?.let { "$it RPM" } ?: "-- RPM"
        val deviceHeader = listOfNotNull(obd.deviceName, obd.protocolName).joinToString(" · ")
            .ifBlank { labels.liveStatus }
        rows += CarPaneRowModel(
            title = "$rpmText · $speedStr",
            subtitle = "$sourceText · $deviceHeader",
        )

        val tempText = obd.coolantTempC?.let { formatTempCelsius(it, unit) } ?: "--"
        val voltText = obd.voltageV?.let { String.format(Locale.US, "%.1fV", it) } ?: "--V"
        val secondaryParts = buildList {
            obd.engineLoadPct?.let { add("${labels.loadLabel} ${it.roundToInt()}%") }
            obd.fuelLevelPct?.let { add("${labels.fuelLabel} ${it.roundToInt()}%") }
        }.joinToString(" · ")
        rows += CarPaneRowModel(
            title = "${labels.coolantLabel}: $tempText · $voltText",
            subtitle = secondaryParts.ifBlank { null },
        )

        val dtcTitle = if (obd.milOn || obd.dtcs.isNotEmpty() || obd.ecuDtcCount > 0) {
            val count = maxOf(obd.ecuDtcCount, obd.dtcs.size)
            val preview = obd.dtcs.take(3).joinToString(", ") { it.code }
            if (preview.isNotBlank()) "${labels.dtcWarningPrefix} ($count): $preview" else "${labels.dtcWarningPrefix} ($count)"
        } else {
            labels.dtcNoneText
        }
        rows += CarPaneRowModel(title = dtcTitle)

        val extraParts = buildList {
            obd.oilTempC?.let { add("Oil ${formatTempCelsius(it, unit)}") }
            obd.hybridBatterySocPct?.let { add("HV ${it.roundToInt()}%") }
            obd.ambientTempC?.let { add("${formatTempCelsius(it, unit)}") }
        }
        if (extraParts.isNotEmpty()) {
            rows += CarPaneRowModel(title = extraParts.joinToString(" · "))
        }
        return rows.take(MAX_PANE_ROWS)
    }

    fun buildTripRows(
        telemetry: CockpitTelemetryState,
        unit: AppSettings.SpeedUnit,
        labels: CarTripLabels,
    ): List<CarPaneRowModel> {
        val speedStr = formatSpeed(telemetry.speedKmh, unit, labels.speedUnitKmh, labels.speedUnitMph)
        val sourceText = when (telemetry.speedSource) {
            SpeedSource.ECU -> labels.ecuSource
            SpeedSource.GPS -> labels.gpsSource
            SpeedSource.NONE -> when {
                !telemetry.hasLocationPermission -> labels.gpsMissingPerm
                !telemetry.gpsEnabled -> labels.gpsOff
                else -> labels.gpsReady
            }
        }
        val distStr = formatTripDistance(telemetry.tripDistanceKm, unit)
        val durStr = formatDuration(telemetry.tripDurationSec)
        val avgStr = formatSpeed(telemetry.tripAvgSpeedKmh, unit, labels.speedUnitKmh, labels.speedUnitMph)
        val maxStr = formatSpeed(telemetry.tripMaxSpeedKmh, unit, labels.speedUnitKmh, labels.speedUnitMph)
        val clockStr = listOf(telemetry.clockText, telemetry.dateText)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifBlank { "--:--" }

        return listOf(
            CarPaneRowModel(
                title = "${labels.speedLabel}: $speedStr",
                subtitle = sourceText,
            ),
            CarPaneRowModel(
                title = "${labels.distanceLabel}: $distStr · $durStr",
                subtitle = labels.durationLabel,
            ),
            CarPaneRowModel(
                title = "${labels.avgLabel}: $avgStr · ${labels.maxLabel}: $maxStr",
            ),
            CarPaneRowModel(
                title = "${labels.clockLabel}: $clockStr",
            ),
        ).take(MAX_PANE_ROWS)
    }

    fun buildWeatherRows(
        weather: CarWeatherSnapshot,
        telemetry: CockpitTelemetryState,
        obd: ObdLiveSnapshot,
        unit: AppSettings.SpeedUnit,
        conditionText: String?,
        labels: CarWeatherLabels,
    ): List<CarPaneRowModel> {
        val tempStr = weather.formatTemperature(unit)
        val primaryTitle = if (tempStr != null) {
            listOfNotNull(tempStr, conditionText).joinToString(" · ")
        } else if (weather.isLoading) {
            labels.loadingText
        } else {
            labels.unavailableText
        }

        val modeText = if (weather.isDay) labels.dayMode else labels.nightMode
        val ambientText = obd.ambientTempC?.let {
            "${labels.ambientLabel}: ${formatTempCelsius(it, unit)}"
        }

        val rows = ArrayList<CarPaneRowModel>(3)
        rows += CarPaneRowModel(
            title = "${labels.currentTitle}: $primaryTitle",
            subtitle = "${labels.driveModeLabel}: $modeText",
        )
        if (ambientText != null) {
            rows += CarPaneRowModel(title = ambientText)
        }
        val speedStr = formatSpeed(telemetry.speedKmh ?: obd.speedKmh, unit, labels.speedUnitKmh, labels.speedUnitMph)
        rows += CarPaneRowModel(title = speedStr)
        return rows.take(MAX_PANE_ROWS)
    }

    fun buildVoiceRows(
        voiceState: VoiceUiState,
        audioRoute: AudioRouteSnapshot,
        labels: CarVoiceLabels,
    ): List<CarPaneRowModel> {
        val statusRow = when (voiceState) {
            VoiceUiState.Idle -> CarPaneRowModel(
                title = labels.readyTitle,
                subtitle = labels.readyHint,
            )
            is VoiceUiState.Listening -> CarPaneRowModel(
                title = labels.listeningTitle,
                subtitle = voiceState.partialTranscript.ifBlank { labels.speakNowHint },
            )
            is VoiceUiState.Executed -> CarPaneRowModel(
                title = voiceState.feedbackMessage,
                subtitle = voiceState.transcript,
            )
            is VoiceUiState.Error -> CarPaneRowModel(
                title = voiceState.message,
                subtitle = voiceState.transcript,
            )
        }

        val audioTargetLabel = when (audioRoute.activeTarget) {
            AudioOutputTarget.BLUETOOTH_A2DP,
            AudioOutputTarget.BLUETOOTH_BLE,
            -> audioRoute.bluetoothDeviceName ?: labels.btAudioLabel
            AudioOutputTarget.WIRED_HEADSET,
            AudioOutputTarget.PHONE_SPEAKER,
            -> labels.phoneSpeakerLabel
        }
        val micLabel = if (audioRoute.bluetoothMicAvailable) labels.btMicLabel else labels.phoneMicLabel

        return listOf(
            statusRow,
            CarPaneRowModel(
                title = "${labels.btAudioLabel}: $audioTargetLabel",
                subtitle = micLabel,
            ),
            CarPaneRowModel(
                title = labels.commandsHintTitle,
                subtitle = labels.commandsHintBody,
            ),
        ).take(MAX_PANE_ROWS)
    }
}
