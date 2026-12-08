package dev.caraalink.auto

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Tab
import androidx.car.app.model.TabContents
import androidx.car.app.model.TabTemplate
import androidx.car.app.model.Template
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.caraalink.R
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.cockpit.CarWeatherRepository
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.obd.ObdConnectionManager
import dev.caraalink.settings.AppSettings
import dev.caraalink.voice.VoiceSessionHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Native Android Auto template screen presenting a 4-tab `TabTemplate` (Motor, Trip, Weather,
 * Voice) when the car host supports Car App API Level 6+, with a unified 4-row `PaneTemplate`
 * fallback for older Android Auto hosts.
 */
class CarBeamCarScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var telemetryMonitor: CockpitTelemetryMonitor? = null
    private var observersJob: Job? = null

    private var activeTabId: String = TAB_MOTOR
    private var lastInvalidateElapsedMs: Long = 0L
    private var pendingInvalidateRunnable: Runnable? = null

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        val monitor = telemetryMonitor ?: CockpitTelemetryMonitor(carContext).also { telemetryMonitor = it }
        monitor.start()
        CarAudioRouter.startMonitoring(carContext)
        CarWeatherRepository.refreshIfNeeded(carContext)
        ObdConnectionManager.startIfAutoConnectEnabled(carContext)

        observersJob?.cancel()
        observersJob = scope.launch {
            launch { ObdConnectionManager.state.collectLatest { scheduleThrottledInvalidate() } }
            launch { monitor.state.collectLatest { scheduleThrottledInvalidate() } }
            launch { CarWeatherRepository.state.collectLatest { scheduleThrottledInvalidate() } }
            launch { VoiceSessionHost.state.collectLatest { scheduleThrottledInvalidate() } }
            launch { CarAudioRouter.state.collectLatest { scheduleThrottledInvalidate() } }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        observersJob?.cancel()
        observersJob = null
        pendingInvalidateRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingInvalidateRunnable = null
        telemetryMonitor?.stop()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        mainHandler.removeCallbacksAndMessages(null)
        pendingInvalidateRunnable = null
        observersJob = null
        telemetryMonitor?.stop()
        telemetryMonitor = null
        scope.cancel()
    }

    override fun onGetTemplate(): Template {
        if (carContext.carAppApiLevel < CarAppApiLevels.LEVEL_6) {
            return buildLegacySummaryTemplate()
        }

        val callback = object : TabTemplate.TabCallback {
            override fun onTabSelected(tabContentId: String) {
                activeTabId = tabContentId
                if (tabContentId == TAB_WEATHER) {
                    CarWeatherRepository.refreshIfNeeded(carContext)
                }
                invalidateImmediate()
            }
        }

        val embeddedPane = buildPaneTemplateForTab(activeTabId, forTabContainer = true)
        return TabTemplate.Builder(callback)
            .setHeaderAction(Action.APP_ICON)
            .addTab(
                Tab.Builder()
                    .setContentId(TAB_MOTOR)
                    .setTitle(carContext.getString(R.string.aa_native_tab_motor))
                    .setIcon(carIcon(R.drawable.ic_engine_obd))
                    .build(),
            )
            .addTab(
                Tab.Builder()
                    .setContentId(TAB_TRIP)
                    .setTitle(carContext.getString(R.string.aa_native_tab_trip))
                    .setIcon(carIcon(R.drawable.ic_speed))
                    .build(),
            )
            .addTab(
                Tab.Builder()
                    .setContentId(TAB_WEATHER)
                    .setTitle(carContext.getString(R.string.aa_native_tab_weather))
                    .setIcon(carIcon(R.drawable.ic_lightbulb))
                    .build(),
            )
            .addTab(
                Tab.Builder()
                    .setContentId(TAB_VOICE)
                    .setTitle(carContext.getString(R.string.aa_native_tab_voice))
                    .setIcon(carIcon(R.drawable.ic_mic))
                    .build(),
            )
            .setActiveTabContentId(activeTabId)
            .setTabContents(TabContents.Builder(embeddedPane).build())
            .build()
    }

    private fun buildPaneTemplateForTab(tabId: String, forTabContainer: Boolean): PaneTemplate {
        val unit = AppSettings.speedUnit(carContext)
        val obd = ObdConnectionManager.state.value
        val telemetry = telemetryMonitor?.state?.value ?: CockpitTelemetryMonitor.initialSnapshot(carContext)
        val weather = CarWeatherRepository.state.value
        val voice = VoiceSessionHost.state.value
        val audio = CarAudioRouter.state.value

        val rows: List<CarPaneRowModel>
        val actions: List<Action>

        when (tabId) {
            TAB_TRIP -> {
                rows = CarBeamCarStateMapper.buildTripRows(telemetry, unit, tripLabels())
                actions = listOf(
                    primaryAction(
                        title = carContext.getString(R.string.aa_native_reset_trip),
                        iconRes = R.drawable.ic_speed,
                    ) {
                        CockpitTelemetryMonitor.resetTrip(carContext)
                        CarToast.makeText(carContext, carContext.getString(R.string.adv_trip_reset_done), CarToast.LENGTH_SHORT).show()
                        invalidateImmediate()
                    },
                    secondaryAction(
                        title = carContext.getString(R.string.aa_native_bt_route),
                        iconRes = R.drawable.ic_headphones,
                    ) {
                        toggleBtRouteWithToast()
                    },
                )
            }
            TAB_WEATHER -> {
                val conditionText = weather.condition?.let { carContext.getString(it.labelRes) }
                rows = CarBeamCarStateMapper.buildWeatherRows(weather, telemetry, obd, unit, conditionText, weatherLabels())
                actions = listOf(
                    primaryAction(
                        title = carContext.getString(R.string.action_reload),
                        iconRes = R.drawable.ic_lightbulb,
                    ) {
                        CarWeatherRepository.refreshIfNeeded(carContext, force = true)
                        invalidateImmediate()
                    },
                    secondaryAction(
                        title = carContext.getString(R.string.aa_native_bt_route),
                        iconRes = R.drawable.ic_headphones,
                    ) {
                        toggleBtRouteWithToast()
                    },
                )
            }
            TAB_VOICE -> {
                rows = CarBeamCarStateMapper.buildVoiceRows(voice, audio, voiceLabels())
                actions = listOf(
                    primaryAction(
                        title = carContext.getString(R.string.aa_native_voice_trigger),
                        iconRes = R.drawable.ic_mic,
                    ) {
                        VoiceSessionHost.toggleFromCar(carContext)
                        invalidateImmediate()
                    },
                    secondaryAction(
                        title = carContext.getString(R.string.aa_native_bt_route),
                        iconRes = R.drawable.ic_headphones,
                    ) {
                        toggleBtRouteWithToast()
                    },
                )
            }
            else -> {
                rows = CarBeamCarStateMapper.buildMotorRows(obd, telemetry, unit, motorLabels())
                actions = when {
                    obd.isConnected -> listOf(
                        primaryAction(
                            title = carContext.getString(R.string.obd_dtc_scan_btn),
                            iconRes = R.drawable.ic_diagnostics,
                        ) {
                            ObdConnectionManager.requestDtcScan(carContext)
                            CarToast.makeText(carContext, carContext.getString(R.string.obd_dtc_scanning), CarToast.LENGTH_SHORT).show()
                            invalidateImmediate()
                        },
                        secondaryAction(
                            title = carContext.getString(R.string.aa_native_open_diag),
                            iconRes = R.drawable.ic_bluetooth_obd,
                        ) {
                            ObdConnectionManager.reconnectNow(carContext)
                            invalidateImmediate()
                        },
                    )
                    ObdConnectionManager.isConfigured(carContext) -> listOf(
                        primaryAction(
                            title = carContext.getString(R.string.aa_native_open_diag),
                            iconRes = R.drawable.ic_bluetooth_obd,
                        ) {
                            ObdConnectionManager.reconnectNow(carContext)
                            CarToast.makeText(carContext, carContext.getString(R.string.obd_state_connecting), CarToast.LENGTH_SHORT).show()
                            invalidateImmediate()
                        },
                        secondaryAction(
                            title = carContext.getString(R.string.aa_native_bt_route),
                            iconRes = R.drawable.ic_headphones,
                        ) {
                            toggleBtRouteWithToast()
                        },
                    )
                    else -> listOf(
                        primaryAction(
                            title = carContext.getString(R.string.aa_native_bt_route),
                            iconRes = R.drawable.ic_headphones,
                        ) {
                            toggleBtRouteWithToast()
                        },
                    )
                }
            }
        }

        val paneBuilder = Pane.Builder()
        rows.take(CarBeamCarStateMapper.MAX_PANE_ROWS).forEach { model ->
            paneBuilder.addRow(buildRow(model))
        }
        actions.take(2).forEach { paneBuilder.addAction(it) }

        val templateBuilder = PaneTemplate.Builder(paneBuilder.build())
        if (!forTabContainer) {
            templateBuilder
                .setTitle(carContext.getString(R.string.app_name))
                .setHeaderAction(Action.APP_ICON)
        }
        return templateBuilder.build()
    }

    private fun buildLegacySummaryTemplate(): Template {
        val unit = AppSettings.speedUnit(carContext)
        val obd = ObdConnectionManager.state.value
        val telemetry = telemetryMonitor?.state?.value ?: CockpitTelemetryMonitor.initialSnapshot(carContext)
        val weather = CarWeatherRepository.state.value
        val audio = CarAudioRouter.state.value
        val voice = VoiceSessionHost.state.value

        val motorRow = CarBeamCarStateMapper.buildMotorRows(obd, telemetry, unit, motorLabels()).first()
        val tripRow = CarBeamCarStateMapper.buildTripRows(telemetry, unit, tripLabels())[1]
        val conditionText = weather.condition?.let { carContext.getString(it.labelRes) }
        val weatherRow = CarBeamCarStateMapper.buildWeatherRows(weather, telemetry, obd, unit, conditionText, weatherLabels()).first()
        val voiceRow = CarBeamCarStateMapper.buildVoiceRows(voice, audio, voiceLabels()).first()

        val pane = Pane.Builder()
            .addRow(buildRow(motorRow))
            .addRow(buildRow(tripRow))
            .addRow(buildRow(weatherRow))
            .addRow(buildRow(voiceRow))
            .addAction(
                primaryAction(carContext.getString(R.string.aa_native_voice_trigger), R.drawable.ic_mic) {
                    VoiceSessionHost.toggleFromCar(carContext)
                    invalidateImmediate()
                },
            )
            .addAction(
                secondaryAction(carContext.getString(R.string.aa_native_reset_trip), R.drawable.ic_speed) {
                    CockpitTelemetryMonitor.resetTrip(carContext)
                    invalidateImmediate()
                },
            )
            .build()

        return PaneTemplate.Builder(pane)
            .setTitle(carContext.getString(R.string.app_name))
            .setHeaderAction(Action.APP_ICON)
            .build()
    }

    private fun buildRow(model: CarPaneRowModel): Row {
        val builder = Row.Builder().setTitle(model.title)
        model.subtitle?.takeIf { it.isNotBlank() }?.let { builder.addText(it) }
        return builder.build()
    }

    private fun primaryAction(
        title: String,
        @DrawableRes iconRes: Int,
        onClick: () -> Unit,
    ): Action = Action.Builder()
        .setTitle(title)
        .setIcon(carIcon(iconRes))
        .setFlags(Action.FLAG_PRIMARY)
        .setOnClickListener(onClick)
        .build()

    private fun secondaryAction(
        title: String,
        @DrawableRes iconRes: Int,
        onClick: () -> Unit,
    ): Action = Action.Builder()
        .setTitle(title)
        .setIcon(carIcon(iconRes))
        .setOnClickListener(onClick)
        .build()

    private fun carIcon(@DrawableRes resId: Int): CarIcon =
        CarIcon.Builder(IconCompat.createWithResource(carContext, resId)).build()

    private fun toggleBtRouteWithToast() {
        val next = CarAudioRouter.toggleQuickBluetoothRoute(carContext)
        val audio = CarAudioRouter.state.value
        val msg = when {
            next == AppSettings.AaAudioRoute.DEVICE_ONLY ->
                carContext.getString(R.string.cockpit_audio_switched_phone)
            audio.bluetoothConnected ->
                carContext.getString(
                    R.string.cockpit_audio_switched_bt,
                    audio.bluetoothDeviceName ?: carContext.getString(R.string.cockpit_audio_bt_generic),
                )
            else -> carContext.getString(R.string.cockpit_audio_bt_waiting)
        }
        CarToast.makeText(carContext, msg, CarToast.LENGTH_SHORT).show()
        invalidateImmediate()
    }

    private fun scheduleThrottledInvalidate() {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastInvalidateElapsedMs
        if (elapsed >= MIN_INVALIDATE_INTERVAL_MS) {
            pendingInvalidateRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingInvalidateRunnable = null
            lastInvalidateElapsedMs = now
            invalidate()
        } else if (pendingInvalidateRunnable == null) {
            val waitMs = (MIN_INVALIDATE_INTERVAL_MS - elapsed).coerceAtLeast(100L)
            val runnable = Runnable {
                pendingInvalidateRunnable = null
                lastInvalidateElapsedMs = SystemClock.elapsedRealtime()
                invalidate()
            }
            pendingInvalidateRunnable = runnable
            mainHandler.postDelayed(runnable, waitMs)
        }
    }

    private fun invalidateImmediate() {
        pendingInvalidateRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingInvalidateRunnable = null
        lastInvalidateElapsedMs = SystemClock.elapsedRealtime()
        invalidate()
    }

    private fun motorLabels() = CarMotorLabels(
        noObdTitle = carContext.getString(R.string.aa_native_motor_no_obd_title),
        noObdBody = carContext.getString(R.string.aa_native_motor_no_obd_body),
        standbyStatus = carContext.getString(R.string.obd_state_disconnected),
        connectingStatus = carContext.getString(R.string.obd_state_connecting),
        initializingStatus = carContext.getString(R.string.obd_state_initializing),
        errorStatus = carContext.getString(R.string.obd_state_error),
        liveStatus = carContext.getString(R.string.obd_state_connected),
        speedLabel = carContext.getString(R.string.obd_metric_speed),
        ecuSource = carContext.getString(R.string.cockpit_source_ecu),
        gpsSource = carContext.getString(R.string.cockpit_source_gps),
        coolantLabel = carContext.getString(R.string.obd_metric_coolant),
        loadLabel = carContext.getString(R.string.obd_metric_load),
        fuelLabel = carContext.getString(R.string.obd_metric_fuel),
        dtcNoneText = carContext.getString(R.string.obd_dtc_none),
        dtcWarningPrefix = carContext.getString(R.string.obd_dtc_found_title, 1).substringBefore(" ("),
        speedUnitKmh = carContext.getString(R.string.cockpit_speed_unit_kmh),
        speedUnitMph = carContext.getString(R.string.cockpit_speed_unit_mph),
    )

    private fun tripLabels() = CarTripLabels(
        speedLabel = carContext.getString(R.string.obd_metric_speed),
        distanceLabel = carContext.getString(R.string.cockpit_trip_label),
        durationLabel = carContext.getString(R.string.aa_native_tab_trip),
        avgLabel = "Avg",
        maxLabel = "Max",
        clockLabel = carContext.getString(R.string.cockpit_clock_label),
        ecuSource = carContext.getString(R.string.cockpit_source_ecu),
        gpsSource = carContext.getString(R.string.cockpit_source_gps),
        gpsMissingPerm = carContext.getString(R.string.cockpit_gps_no_perm),
        gpsOff = carContext.getString(R.string.cockpit_gps_off),
        gpsReady = carContext.getString(R.string.cockpit_gps_live),
        speedUnitKmh = carContext.getString(R.string.cockpit_speed_unit_kmh),
        speedUnitMph = carContext.getString(R.string.cockpit_speed_unit_mph),
    )

    private fun weatherLabels() = CarWeatherLabels(
        currentTitle = carContext.getString(R.string.cockpit_weather_label),
        loadingText = carContext.getString(R.string.cockpit_weather_loading),
        unavailableText = carContext.getString(R.string.cockpit_weather_unavailable),
        dayMode = carContext.getString(R.string.cockpit_day_label),
        nightMode = carContext.getString(R.string.cockpit_night_label),
        ambientLabel = carContext.getString(R.string.obd_metric_ambient),
        driveModeLabel = carContext.getString(R.string.cockpit_tab_inicio),
        speedUnitKmh = carContext.getString(R.string.cockpit_speed_unit_kmh),
        speedUnitMph = carContext.getString(R.string.cockpit_speed_unit_mph),
    )

    private fun voiceLabels() = CarVoiceLabels(
        readyTitle = carContext.getString(R.string.voice_btn_label),
        readyHint = carContext.getString(R.string.voice_btn_speak_now),
        listeningTitle = carContext.getString(R.string.voice_btn_listening),
        speakNowHint = carContext.getString(R.string.voice_btn_speak_now),
        btMicLabel = carContext.getString(R.string.voice_mic_car_bt),
        phoneMicLabel = carContext.getString(R.string.voice_mic_phone),
        btAudioLabel = carContext.getString(R.string.cockpit_bt_audio_label),
        phoneSpeakerLabel = carContext.getString(R.string.cockpit_audio_speaker_short),
        commandsHintTitle = carContext.getString(R.string.voice_presets_title),
        commandsHintBody = carContext.getString(R.string.voice_presets_list),
    )

    companion object {
        private const val TAB_MOTOR = "motor"
        private const val TAB_TRIP = "trip"
        private const val TAB_WEATHER = "weather"
        private const val TAB_VOICE = "voice"
        private const val MIN_INVALIDATE_INTERVAL_MS = 950L
    }
}
