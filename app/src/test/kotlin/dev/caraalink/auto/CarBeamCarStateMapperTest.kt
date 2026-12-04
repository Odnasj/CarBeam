package dev.caraalink.auto

import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.AudioRouteSnapshot
import dev.caraalink.cockpit.CarWeatherSnapshot
import dev.caraalink.cockpit.CockpitTelemetryState
import dev.caraalink.cockpit.SpeedSource
import dev.caraalink.cockpit.WeatherCondition
import dev.caraalink.obd.ObdConnectionState
import dev.caraalink.obd.ObdDtcCode
import dev.caraalink.obd.ObdLiveSnapshot
import dev.caraalink.settings.AppSettings
import dev.caraalink.voice.VoiceActionType
import dev.caraalink.voice.VoiceUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarBeamCarStateMapperTest {

    private val motorLabels = CarMotorLabels(
        noObdTitle = "No OBD-II adapter connected",
        noObdBody = "Pair an ELM327 adapter on your phone.",
        standbyStatus = "Standby",
        connectingStatus = "Connecting OBD",
        initializingStatus = "Initializing ECU",
        errorStatus = "Adapter error",
        liveStatus = "ECU Live",
        speedLabel = "Speed",
        ecuSource = "ECU OBD",
        gpsSource = "GPS",
        coolantLabel = "Coolant",
        loadLabel = "Load",
        fuelLabel = "Fuel",
        dtcNoneText = "0 faults detected (MIL Off)",
        dtcWarningPrefix = "Check Engine",
        speedUnitKmh = "km/h",
        speedUnitMph = "mph",
    )

    private val tripLabels = CarTripLabels(
        speedLabel = "Speed",
        distanceLabel = "Trip",
        durationLabel = "Duration",
        avgLabel = "Avg",
        maxLabel = "Max",
        clockLabel = "Time",
        ecuSource = "ECU OBD",
        gpsSource = "GPS",
        gpsMissingPerm = "NO GPS PERM",
        gpsOff = "GPS off",
        gpsReady = "GPS live",
        speedUnitKmh = "km/h",
        speedUnitMph = "mph",
    )

    private val weatherLabels = CarWeatherLabels(
        currentTitle = "Weather",
        loadingText = "Updating...",
        unavailableText = "GPS for weather",
        dayMode = "Day",
        nightMode = "Night",
        ambientLabel = "Ambient",
        driveModeLabel = "Mode",
        speedUnitKmh = "km/h",
        speedUnitMph = "mph",
    )

    private val voiceLabels = CarVoiceLabels(
        readyTitle = "Voice",
        readyHint = "Speak a command",
        listeningTitle = "Listening...",
        speakNowHint = "Listening now",
        btMicLabel = "BT Auto Mic",
        phoneMicLabel = "Phone Mic",
        btAudioLabel = "Audio BT",
        phoneSpeakerLabel = "Speaker",
        commandsHintTitle = "Commands",
        commandsHintBody = "Go home · Next track · Day mode",
    )

    @Test
    fun `motor rows show graceful fallback with gps speed when obd disconnected`() {
        val obd = ObdLiveSnapshot(connectionState = ObdConnectionState.DISCONNECTED)
        val telemetry = CockpitTelemetryState(speedKmh = 68, speedSource = SpeedSource.GPS)

        val rows = CarBeamCarStateMapper.buildMotorRows(obd, telemetry, AppSettings.SpeedUnit.KMH, motorLabels)
        assertTrue(rows.size in 1..CarBeamCarStateMapper.MAX_PANE_ROWS)
        assertEquals("No OBD-II adapter connected", rows[0].title)
        assertTrue(rows[1].title.contains("68 km/h"))
        assertTrue(rows[1].subtitle.orEmpty().contains("GPS"))
    }

    @Test
    fun `motor rows cap at 4 rows and format live ecu metrics with dtcs`() {
        val obd = ObdLiveSnapshot(
            connectionState = ObdConnectionState.CONNECTED,
            deviceName = "Veepeak BLE",
            protocolName = "ISO 15765-4",
            rpm = 2350,
            speedKmh = 84,
            coolantTempC = 90,
            voltageV = 14.2f,
            engineLoadPct = 41.3f,
            fuelLevelPct = 76.2f,
            oilTempC = 94,
            milOn = true,
            ecuDtcCount = 1,
            dtcs = listOf(ObdDtcCode("P0420", ObdDtcCode.Category.POWERTRAIN)),
        )
        val telemetry = CockpitTelemetryState(speedKmh = 84, speedSource = SpeedSource.ECU)

        val rows = CarBeamCarStateMapper.buildMotorRows(obd, telemetry, AppSettings.SpeedUnit.KMH, motorLabels)
        assertEquals(4, rows.size)
        assertTrue(rows[0].title.contains("2350 RPM"))
        assertTrue(rows[0].title.contains("84 km/h"))
        assertTrue(rows[1].title.contains("90°C"))
        assertTrue(rows[1].title.contains("14.2V"))
        assertTrue(rows[2].title.contains("P0420"))
        assertTrue(rows[3].title.contains("94°C"))
    }

    @Test
    fun `trip rows respect mph conversion and remain within pane limit`() {
        val telemetry = CockpitTelemetryState(
            clockText = "14:35",
            dateText = "Fri, 4 Dec",
            speedKmh = 100,
            speedSource = SpeedSource.GPS,
            tripDistanceKm = 16.0934,
            tripDurationSec = 3725L,
            tripAvgSpeedKmh = 80,
            tripMaxSpeedKmh = 110,
            hasLocationPermission = true,
            gpsEnabled = true,
        )

        val rows = CarBeamCarStateMapper.buildTripRows(telemetry, AppSettings.SpeedUnit.MPH, tripLabels)
        assertEquals(4, rows.size)
        assertTrue(rows[0].title.contains("62 mph"))
        assertTrue(rows[1].title.contains("10.0 mi"))
        assertTrue(rows[1].title.contains("1h 02m"))
    }

    @Test
    fun `weather and voice rows respect 4 row cap and format status`() {
        val weather = CarWeatherSnapshot(temperatureCelsius = 22.0, condition = WeatherCondition.CLEAR, isDay = false)
        val obd = ObdLiveSnapshot(ambientTempC = 21)
        val telemetry = CockpitTelemetryState(speedKmh = 50)
        val weatherRows = CarBeamCarStateMapper.buildWeatherRows(weather, telemetry, obd, AppSettings.SpeedUnit.KMH, "Clear", weatherLabels)
        assertTrue(weatherRows.size in 1..4)
        assertTrue(weatherRows[0].title.contains("22°C"))
        assertTrue(weatherRows[1].title.contains("21°C"))

        val voiceRows = CarBeamCarStateMapper.buildVoiceRows(
            VoiceUiState.Executed("go home", VoiceActionType.NAVIGATE_HOME, "Navigating home"),
            AudioRouteSnapshot(bluetoothConnected = true, bluetoothDeviceName = "Geely BT", activeTarget = AudioOutputTarget.BLUETOOTH_A2DP, bluetoothMicAvailable = true),
            voiceLabels,
        )
        assertTrue(voiceRows.size in 1..4)
        assertEquals("Navigating home", voiceRows[0].title)
        assertTrue(voiceRows[1].title.contains("Geely BT"))
        assertEquals("BT Auto Mic", voiceRows[1].subtitle)
    }
}
