package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import dev.caraalink.R
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.car.CarImageStore
import dev.caraalink.car.Geely360Repository
import dev.caraalink.car.Geely360Status
import dev.caraalink.car.GeelyOfficialModel
import dev.caraalink.car.ResolvedCarVisual
import dev.caraalink.cockpit.CarWeatherRepository
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.media.CarMediaListenerService
import dev.caraalink.media.CarMediaSessionStore
import dev.caraalink.obd.ObdConnectionManager
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.car3d.CarPaintColor
import dev.caraalink.ui.isCarConnected
import dev.caraalink.voice.VoiceSessionHost
import dev.caraalink.voice.VoiceUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Modular Car Display Cockpit coordinator rendered on the head unit:
 * - Single compact header: Vehicle identity + link FPS on left; Voice, Edit Layout, Theme switcher,
 *   and segmented `AA | Inicio | Widgets | [Motor] | Apps` tabs on right (`Motor` appears
 *   automatically when an ELM327 OBD-II adapter is configured/active or pinned).
 * - Delegates UI to [CarCockpitAaPane], [CarCockpitInicioPane], [CarCockpitWidgetsPane],
 *   [CarCockpitMotorPane], and [CarCockpitAppsPane], plus in-cockpit model+paint picker and
 *   hands-free voice banner.
 */
class CarCockpitPresentation(
    context: Context,
    display: Display,
    private val onOpenAa: () -> Unit,
    private val onOpenWeb: (String) -> Unit,
    private val onExpandAaFullscreen: () -> Unit = {},
    private val initialAaBinding: CarDisplay.AaVideoBinding? = null,
    private val startOnAaTab: Boolean = false,
) : Presentation(context, display) {

    private enum class CockpitTab { AA, INICIO, WIDGETS, MOTOR, APPS }

    private val main = Handler(Looper.getMainLooper())
    private val presentationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val telemetryMonitor = CockpitTelemetryMonitor(context)
    private var activeTab = if (startOnAaTab) CockpitTab.AA else CockpitTab.INICIO
    private var layoutEditActive = false
    private var palette: CockpitPalette = CockpitThemes.resolvePalette(context)

    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private lateinit var rootContainer: LinearLayout
    private lateinit var headerBar: LinearLayout
    private lateinit var carHeaderIcon: ImageView
    private lateinit var carHeaderTitle: TextView
    private lateinit var carHeaderLink: TextView
    private lateinit var voiceBtn: LinearLayout
    private lateinit var voiceBtnIcon: ImageView
    private lateinit var voiceBtnText: TextView
    private lateinit var themeBtn: LinearLayout
    private lateinit var themeBtnIcon: ImageView
    private lateinit var themeBtnText: TextView
    private lateinit var editLayoutBtn: LinearLayout
    private lateinit var editLayoutBtnIcon: ImageView
    private lateinit var tabSegmentContainer: LinearLayout
    private lateinit var tabAaBtn: TextView
    private lateinit var tabInicioBtn: TextView
    private lateinit var tabWidgetsBtn: TextView
    private lateinit var tabMotorBtn: TextView
    private lateinit var tabAppsBtn: TextView

    private lateinit var aaPane: CarCockpitAaPane
    private lateinit var inicioPane: CarCockpitInicioPane
    private lateinit var widgetsPane: CarCockpitWidgetsPane
    private lateinit var motorPane: CarCockpitMotorPane
    private lateinit var appsPane: CarCockpitAppsPane

    // In-cockpit Vehicle Model + Paint Picker Overlay
    private lateinit var modelPickerOverlay: FrameLayout
    private lateinit var modelPickerCard: LinearLayout
    private lateinit var modelPickerTitle: TextView
    private lateinit var modelPickerPaintTitle: TextView
    private lateinit var modelPickerCloseBtn: TextView
    private val modelPickerButtons = LinkedHashMap<String, TextView>()
    private val pickerPaintSwatches = LinkedHashMap<CarPaintColor, Pair<FrameLayout, View>>()

    // In-cockpit Voice Status Banner
    private lateinit var voiceBannerCard: LinearLayout
    private lateinit var voiceBannerBadge: TextView
    private lateinit var voiceBannerTitle: TextView
    private lateinit var voiceBannerSubtitle: TextView
    private lateinit var voiceBannerCloseBtn: TextView
    private var latestVoiceState: VoiceUiState = VoiceUiState.Idle

    private var cachedCustomPath: String? = null
    private var cachedCustomBitmap: Bitmap? = null
    private var previewDriveActive = false
    private var locationPollCounter = 0

    private val refreshTick = object : Runnable {
        override fun run() {
            widgetsPane.tickAnimations()
            locationPollCounter++
            val t = telemetryMonitor.state.value
            if (!t.hasLocationPermission || !t.gpsEnabled || locationPollCounter % 3 == 0) {
                telemetryMonitor.refreshLocationTracking()
            }
            refreshDynamicValues()
            if (activeTab == CockpitTab.APPS && appsPane.isWebOpen) {
                appsPane.syncWebStatus()
            }
            main.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CarAudioRouter.startMonitoring(context)
        telemetryMonitor.start()
        CarWeatherRepository.refreshIfNeeded(context)
        CarMediaSessionStore.refreshPermission(context)

        val metrics = context.resources.displayMetrics
        val aspect = metrics.widthPixels.toFloat() / metrics.heightPixels.coerceAtLeast(1)
        val portrait = aspect < 1.15f
        val ultraWide = aspect >= 2.25f

        val overscan = AppSettings.carOverscan(context)
        rootContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(14 + overscan.left),
                dp(10 + overscan.top),
                dp(14 + overscan.right),
                dp(10 + overscan.bottom),
            )
        }

        headerBar = buildHeaderBar(compact = metrics.widthPixels < 860)
        rootContainer.addView(
            headerBar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            },
        )

        val contentFrame = FrameLayout(context)
        aaPane = CarCockpitAaPane(
            context = context,
            onStartOrRetryAa = onOpenAa,
            onExpandFullscreen = onExpandAaFullscreen,
        )
        inicioPane = CarCockpitInicioPane(
            context = context,
            portrait = portrait,
            onOpenModelPicker = { openModelPicker() },
            onRefreshWeather = {
                CarWeatherRepository.refreshIfNeeded(context, force = true)
                refreshDynamicValues()
            },
            onToggleAudioRoute = {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshDynamicValues()
            },
            onOpenAa = onOpenAa,
            onTogglePreview = { active ->
                previewDriveActive = active
                if (!active) {
                    val t = telemetryMonitor.state.value
                    inicioPane.updateMotionHud(
                        speedKmh = t.speedKmh,
                        speedSource = t.speedSource,
                        curvature = t.turnCurvature,
                        moving = t.isMoving,
                        isPreview = false,
                        hasLocationPermission = t.hasLocationPermission,
                        gpsEnabled = t.gpsEnabled,
                    )
                    inicioPane.updateCarMotion(t.turnCurvature)
                }
            },
            onMotionFrame = { effSpeed, smoothedCurve, moving ->
                val t = telemetryMonitor.state.value
                val inPreview = previewDriveActive && !t.isMoving
                val showSpeed = if (inPreview) effSpeed else t.speedKmh
                inicioPane.updateMotionHud(
                    speedKmh = showSpeed,
                    speedSource = t.speedSource,
                    curvature = smoothedCurve,
                    moving = if (inPreview) moving else (t.isMoving || moving),
                    isPreview = inPreview,
                    hasLocationPermission = t.hasLocationPermission,
                    gpsEnabled = t.gpsEnabled,
                )
                inicioPane.updateCarMotion(smoothedCurve)
            },
            onExitEditMode = { setLayoutEditActive(false) },
        )
        widgetsPane = CarCockpitWidgetsPane(
            context = context,
            portrait = portrait,
            ultraWide = ultraWide,
            onOpenModelPicker = { openModelPicker() },
            onRefreshWeather = {
                CarWeatherRepository.refreshIfNeeded(context, force = true)
                refreshDynamicValues()
            },
            onToggleAudioRoute = {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshDynamicValues()
            },
            onSelectPaint = { paint -> selectPaintFromCar(paint) },
            onOpenAa = onOpenAa,
            onExitEditMode = { setLayoutEditActive(false) },
        )
        motorPane = CarCockpitMotorPane(
            context = context,
            portrait = portrait,
            onRequestDtcScan = { ObdConnectionManager.requestDtcScan(context) },
            onRequestReconnect = { ObdConnectionManager.reconnectNow(context) },
        )
        appsPane = CarCockpitAppsPane(
            context = context,
            columns = if (portrait) 3 else 5,
            onOpenAa = onOpenAa,
            onExpandFullscreen = { url -> onOpenWeb(url) },
            onAudioRouteChanged = { refreshDynamicValues() },
        )

        modelPickerOverlay = buildModelPickerOverlay()
        voiceBannerCard = buildVoiceBannerCard()
        contentFrame.addView(aaPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(inicioPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(widgetsPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(motorPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(appsPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(modelPickerOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val bannerW = minOf(dp(560), (metrics.widthPixels * 0.82f).toInt())
        contentFrame.addView(
            voiceBannerCard,
            FrameLayout.LayoutParams(bannerW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(4)
            },
        )

        rootContainer.addView(contentFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(rootContainer)

        initialAaBinding?.let { binding ->
            aaPane.bindAaStream(
                videoWidth = binding.videoWidth,
                videoHeight = binding.videoHeight,
                widthMargin = binding.widthMargin,
                heightMargin = binding.heightMargin,
                hasReceivedFrames = binding.hasReceivedFrames,
                onSurface = binding.onSurface,
                onTouch = binding.onTouch,
            )
        }

        syncMotorTabVisibility()
        applyActiveTab()
        applyThemePalette()
        refreshDynamicValues()

        presentationScope.launch {
            VoiceSessionHost.state.collectLatest { voiceState ->
                latestVoiceState = voiceState
                renderVoiceState(voiceState)
            }
        }
        presentationScope.launch {
            Geely360Repository.state.collectLatest {
                widgetsPane.heroOfficial360View.invalidate()
                inicioPane.official360View.invalidate()
                updateHeroStageVisibility()
            }
        }
        presentationScope.launch {
            ObdConnectionManager.state.collectLatest { obd ->
                syncMotorTabVisibility()
                motorPane.render(obd)
            }
        }
        presentationScope.launch {
            telemetryMonitor.state.collectLatest { telemetry ->
                if (telemetry.isMoving && previewDriveActive) {
                    previewDriveActive = false
                    inicioPane.setPreviewActive(false)
                }
                inicioPane.roadView.liveSpeedKmh = telemetry.speedKmh
                inicioPane.roadView.liveCurvature = telemetry.turnCurvature
                if (!previewDriveActive) {
                    inicioPane.updateMotionHud(
                        speedKmh = telemetry.speedKmh,
                        speedSource = telemetry.speedSource,
                        curvature = telemetry.turnCurvature,
                        moving = telemetry.isMoving,
                        isPreview = false,
                        hasLocationPermission = telemetry.hasLocationPermission,
                        gpsEnabled = telemetry.gpsEnabled,
                    )
                    inicioPane.updateCarMotion(telemetry.turnCurvature)
                }
            }
        }
        main.postDelayed(refreshTick, 1_000L)
    }

    private fun buildHeaderBar(compact: Boolean): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(8), dp(6))
        }

        carHeaderIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_car)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        carHeaderTitle = TextView(context).apply {
            textSize = 15f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        carHeaderLink = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(carHeaderTitle)
        titleCol.addView(carHeaderLink)

        val leftCluster = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        leftCluster.addView(carHeaderIcon, LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(10) })
        leftCluster.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        voiceBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { VoiceSessionHost.toggleFromCar(context) }
        }
        voiceBtnIcon = ImageView(context).apply { setImageResource(R.drawable.ic_mic) }
        voiceBtnText = TextView(context).apply {
            text = context.getString(R.string.cockpit_voice_short)
            textSize = 12f
            typeface = outfitTypeface
            visibility = if (compact) View.GONE else View.VISIBLE
        }
        voiceBtn.addView(voiceBtnIcon, LinearLayout.LayoutParams(dp(18), dp(18)))
        voiceBtn.addView(voiceBtnText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(5) })

        themeBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { stepTheme(1) }
        }
        themeBtnIcon = ImageView(context).apply { setImageResource(R.drawable.ic_palette) }
        themeBtnText = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            maxLines = 1
            visibility = if (compact) View.GONE else View.VISIBLE
        }
        themeBtn.addView(themeBtnIcon, LinearLayout.LayoutParams(dp(18), dp(18)))
        themeBtn.addView(themeBtnText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(5) })

        editLayoutBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            contentDescription = context.getString(R.string.cockpit_edit_layout)
            isClickable = true
            isFocusable = true
            setOnClickListener { setLayoutEditActive(!layoutEditActive) }
        }
        editLayoutBtnIcon = ImageView(context).apply { setImageResource(R.drawable.ic_edit_layout) }
        editLayoutBtn.addView(editLayoutBtnIcon, LinearLayout.LayoutParams(dp(18), dp(18)))

        tabSegmentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabAaBtn = segmentTabButton(context.getString(R.string.cockpit_tab_aa)) { switchTab(CockpitTab.AA) }
        tabInicioBtn = segmentTabButton(context.getString(R.string.cockpit_tab_inicio)) { switchTab(CockpitTab.INICIO) }
        tabWidgetsBtn = segmentTabButton(context.getString(R.string.cockpit_tab_widgets)) { switchTab(CockpitTab.WIDGETS) }
        tabMotorBtn = segmentTabButton(context.getString(R.string.cockpit_tab_motor)) { switchTab(CockpitTab.MOTOR) }
        tabAppsBtn = segmentTabButton(context.getString(R.string.cockpit_tab_apps)) { switchTab(CockpitTab.APPS) }

        val gap = if (compact) dp(5) else dp(8)
        tabSegmentContainer.addView(tabAaBtn)
        tabSegmentContainer.addView(tabInicioBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })
        tabSegmentContainer.addView(tabWidgetsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })
        tabSegmentContainer.addView(tabMotorBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })
        tabSegmentContainer.addView(tabAppsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })

        bar.addView(leftCluster, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        bar.addView(voiceBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        bar.addView(editLayoutBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        bar.addView(themeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        bar.addView(tabSegmentContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return bar
    }

    private fun segmentTabButton(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 13f
        typeface = outfitTypeface
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        minimumWidth = dp(68)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun syncMotorTabVisibility() {
        if (!::tabMotorBtn.isInitialized) return
        val showMotor = ObdConnectionManager.shouldShowMotorTab(context)
        tabMotorBtn.visibility = if (showMotor) View.VISIBLE else View.GONE
        if (!showMotor && activeTab == CockpitTab.MOTOR) {
            activeTab = CockpitTab.INICIO
            applyActiveTab()
        }
    }

    private fun selectPaintFromCar(paint: CarPaintColor) {
        AppSettings.setCarPaintColorKey(context, paint.key)
        val activeProfile = AppSettings.activeCarProfile(context)
        val visual = CarImageStore.resolve(context, activeProfile, ConnectionStateHolder.snapshot)
        if (visual.hasCustomPhoto) {
            CarImageStore.saveSelection(context, activeProfile, ResolvedCarVisual.MODE_AUTO)
        }
        widgetsPane.heroCar3dView.paintColor = paint
        widgetsPane.heroOfficial360View.paintColor = paint
        inicioPane.car3dView.paintColor = paint
        inicioPane.official360View.paintColor = paint
        if (AppSettings.preferOfficialGeely360(context)) {
            widgetsPane.heroOfficial360View.requestActiveGallery()
            inicioPane.official360View.requestActiveGallery()
        }
        widgetsPane.updatePaintSwatches(paint)
        applyModelPickerStyles()
        updateHeroStageVisibility()
        refreshDynamicValues()
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    private fun buildModelPickerOverlay(): FrameLayout {
        val scrim = FrameLayout(context).apply {
            setBackgroundColor(0xA6040812.toInt())
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { closeModelPicker() }
        }

        modelPickerCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            isClickable = true
            isFocusable = true
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        modelPickerTitle = TextView(context).apply {
            text = context.getString(R.string.car_360_model_label)
            textSize = 16f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        modelPickerCloseBtn = TextView(context).apply {
            text = context.getString(R.string.action_close)
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(76)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { closeModelPicker() }
        }
        topBar.addView(modelPickerTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        topBar.addView(modelPickerCloseBtn)
        modelPickerCard.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

        // Paint swatch strip right inside model picker so Inicio can also change vehicle color in 1 tap
        modelPickerPaintTitle = TextView(context).apply {
            text = context.getString(R.string.cockpit_picker_paint_title)
            textSize = 12f
            typeface = outfitTypeface
        }
        modelPickerCard.addView(modelPickerPaintTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

        val swatchScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val swatchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pickerPaintSwatches.clear()
        for (paint in CarPaintColor.entries) {
            val outer = FrameLayout(context).apply {
                minimumWidth = dp(42)
                minimumHeight = dp(42)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                contentDescription = context.getString(paint.labelRes)
                isClickable = true
                isFocusable = true
                setOnClickListener { selectPaintFromCar(paint) }
            }
            val dot = View(context)
            outer.addView(dot, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            pickerPaintSwatches[paint] = outer to dot
            swatchRow.addView(outer, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(4) })
        }
        swatchScroll.addView(swatchRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        modelPickerCard.addView(swatchScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })

        val optionsScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val rowsContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val entries = mutableListOf<Pair<String, String>>()
        entries += "auto" to "${context.getString(R.string.car_360_model_auto)} (Auto)"
        for (m in GeelyOfficialModel.entries) {
            entries += m.slug to m.displayName
        }

        modelPickerButtons.clear()
        for (rowIdx in entries.indices step 2) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0 until 2) {
                val itemIdx = rowIdx + col
                if (itemIdx < entries.size) {
                    val (key, label) = entries[itemIdx]
                    val btn = TextView(context).apply {
                        text = label
                        textSize = 13f
                        typeface = outfitTypeface
                        gravity = Gravity.CENTER
                        minimumHeight = dp(48)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(12), dp(8), dp(12), dp(8))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { selectGeelyModelFromCar(key) }
                    }
                    modelPickerButtons[key] = btn
                    row.addView(
                        btn,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (col == 0) rightMargin = dp(8)
                        },
                    )
                } else {
                    row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            rowsContainer.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                },
            )
        }
        optionsScroll.addView(rowsContainer)
        modelPickerCard.addView(optionsScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val cardWidth = minOf(dp(560), (context.resources.displayMetrics.widthPixels * 0.86f).toInt())
        scrim.addView(
            modelPickerCard,
            FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(dp(16), dp(16), dp(16), dp(16))
            },
        )
        return scrim
    }

    private fun openModelPicker() {
        applyModelPickerStyles()
        modelPickerOverlay.visibility = View.VISIBLE
    }

    private fun closeModelPicker() {
        if (::modelPickerOverlay.isInitialized) {
            modelPickerOverlay.visibility = View.GONE
        }
    }

    private fun selectGeelyModelFromCar(modelKey: String) {
        val activeProfile = AppSettings.activeCarProfile(context)
        val visual = CarImageStore.resolve(context, activeProfile, ConnectionStateHolder.snapshot)
        if (visual.hasCustomPhoto) {
            CarImageStore.saveSelection(context, activeProfile, ResolvedCarVisual.MODE_AUTO)
        }
        AppSettings.setPreferOfficialGeely360(context, true)
        AppSettings.setGeelyModelKey(context, modelKey)
        closeModelPicker()
        refreshDynamicValues()
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    private fun applyModelPickerStyles() {
        if (!::modelPickerCard.isInitialized) return
        modelPickerCard.background = GradientDrawable().apply {
            setColor(palette.cardSurface)
            setStroke(2, palette.cardBorder)
            cornerRadius = dp(24).toFloat()
        }
        modelPickerTitle.setTextColor(palette.textPrimary)
        modelPickerPaintTitle.setTextColor(palette.textSecondary)
        styleSegmentChip(modelPickerCloseBtn, selected = false)

        val currentKey = AppSettings.geelyModelKey(context)
        for ((key, btn) in modelPickerButtons) {
            styleSegmentChip(btn, selected = key.equals(currentKey, ignoreCase = true))
        }
        val selectedPaint = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context))
        for ((paint, pair) in pickerPaintSwatches) {
            val (outer, dot) = pair
            outer.background = if (paint == selectedPaint) {
                val ringColor = if (paint == CarPaintColor.BLACK || paint == CarPaintColor.DARK_BLUE) palette.accent else paint.argb
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(android.graphics.Color.TRANSPARENT)
                    setStroke(dp(2), ringColor)
                }
            } else {
                null
            }
            val dotStroke = if (paint.isLightSwatch) 0x440F172A else 0x55FFFFFF
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(paint.argb)
                setStroke(dp(1), dotStroke)
            }
        }
    }

    private fun updateHeroStageVisibility(visualOverride: ResolvedCarVisual? = null) {
        val visual = visualOverride ?: CarImageStore.resolve(
            context,
            AppSettings.activeCarProfile(context),
            ConnectionStateHolder.snapshot,
        )
        val preferOfficial = AppSettings.preferOfficialGeely360(context)
        val expectedKey = Geely360Repository.galleryKey(widgetsPane.heroOfficial360View.model, widgetsPane.heroOfficial360View.paintColor)
        val repoState = Geely360Repository.state.value
        val isOfficialLoading = preferOfficial && (
            repoState.key != expectedKey ||
                repoState.status == Geely360Status.IDLE ||
                repoState.status == Geely360Status.LOADING
            )
        val loadedCustom = cachedCustomBitmap
        val hasHeroOfficialFrame = preferOfficial && widgetsPane.heroOfficial360View.currentFrameBitmap() != null
        val hasInicioOfficialFrame = preferOfficial && inicioPane.official360View.currentFrameBitmap() != null
        val hasCustomPhoto = visual.hasCustomPhoto && loadedCustom != null

        widgetsPane.updateCarVisualStage(
            hasCustomPhoto = hasCustomPhoto,
            customBitmap = loadedCustom,
            hasOfficialFrame = hasHeroOfficialFrame,
            isOfficialLoading = isOfficialLoading,
        )
        inicioPane.updateCarVisualStage(
            hasCustomPhoto = hasCustomPhoto,
            customBitmap = loadedCustom,
            hasOfficialFrame = hasInicioOfficialFrame,
            isOfficialLoading = isOfficialLoading,
        )
    }

    fun bindAaStream(binding: CarDisplay.AaVideoBinding, selectTab: Boolean = true) {
        if (!::aaPane.isInitialized) return
        aaPane.bindAaStream(
            videoWidth = binding.videoWidth,
            videoHeight = binding.videoHeight,
            widthMargin = binding.widthMargin,
            heightMargin = binding.heightMargin,
            hasReceivedFrames = binding.hasReceivedFrames,
            onSurface = binding.onSurface,
            onTouch = binding.onTouch,
        )
        if (selectTab) {
            switchTab(CockpitTab.AA)
        } else {
            applyActiveTab()
        }
    }

    fun showAaStatus(title: String, body: String, buttonLabel: String, selectTab: Boolean = true) {
        if (!::aaPane.isInitialized) return
        aaPane.showStatus(title, body, buttonLabel, keepSurface = false)
        if (selectTab) {
            switchTab(CockpitTab.AA)
        } else {
            applyActiveTab()
        }
    }

    fun clearAaStream() {
        if (!::aaPane.isInitialized) return
        aaPane.clearStream()
        applyActiveTab()
    }

    fun selectAaTab() {
        switchTab(CockpitTab.AA)
    }

    fun applyLayoutPrefs() {
        if (!::inicioPane.isInitialized || !::widgetsPane.isInitialized) return
        val prefs = dev.caraalink.settings.CockpitLayoutPrefs.load(context)
        inicioPane.applyLayoutPrefs(prefs)
        widgetsPane.applyLayoutPrefs(prefs)
    }

    private fun setLayoutEditActive(active: Boolean) {
        layoutEditActive = active
        if (::inicioPane.isInitialized) {
            inicioPane.setEditMode(active && activeTab == CockpitTab.INICIO)
        }
        if (::widgetsPane.isInitialized) {
            widgetsPane.setEditMode(active && activeTab == CockpitTab.WIDGETS)
        }
        applyEditButtonStyle()
    }

    private fun switchTab(tab: CockpitTab) {
        closeModelPicker()
        if (activeTab == tab) return
        setLayoutEditActive(false)
        activeTab = tab
        applyActiveTab()
    }

    private fun applyActiveTab() {
        // Keep TextureView surface warm via INVISIBLE when AA stream is active so switching tabs resumes in 0ms
        aaPane.rootView.visibility = when {
            activeTab == CockpitTab.AA -> View.VISIBLE
            aaPane.isStreamBound -> View.INVISIBLE
            else -> View.GONE
        }
        inicioPane.rootView.visibility = if (activeTab == CockpitTab.INICIO) View.VISIBLE else View.GONE
        widgetsPane.rootView.visibility = if (activeTab == CockpitTab.WIDGETS) View.VISIBLE else View.GONE
        motorPane.rootView.visibility = if (activeTab == CockpitTab.MOTOR) View.VISIBLE else View.GONE
        appsPane.rootView.visibility = if (activeTab == CockpitTab.APPS) View.VISIBLE else View.GONE

        val editableTab = activeTab == CockpitTab.INICIO || activeTab == CockpitTab.WIDGETS
        editLayoutBtn.visibility = if (editableTab) View.VISIBLE else View.GONE
        if (!editableTab && layoutEditActive) {
            layoutEditActive = false
        }
        applyEditButtonStyle()
        applyTabChipStyles()
    }

    private fun stepTheme(delta: Int) {
        val nextVisual = palette.theme.stepped(delta)
        AppSettings.setCockpitTheme(context, nextVisual.settingsKey)
        palette = CockpitThemes.paletteFor(nextVisual)
        applyThemePalette()
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    fun applyThemePalette() {
        palette = CockpitThemes.resolvePalette(context)
        rootContainer.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(palette.bgTop, palette.bgBottom),
        )
        headerBar.background = palette.glassCardDrawable(dp(20).toFloat(), elevated = true)
        carHeaderIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        carHeaderTitle.setTextColor(palette.textPrimary)
        carHeaderLink.setTextColor(palette.textSecondary)

        voiceBtn.background = palette.glassCardDrawable(dp(14).toFloat(), elevated = true)
        voiceBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        voiceBtnText.setTextColor(palette.textPrimary)
        renderVoiceState(latestVoiceState)

        applyEditButtonStyle()

        themeBtn.background = palette.glassCardDrawable(dp(14).toFloat(), elevated = true)
        themeBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        themeBtnText.setTextColor(palette.textPrimary)
        themeBtnText.text = context.getString(palette.theme.labelRes)

        tabSegmentContainer.background = null
        applyTabChipStyles()

        aaPane.applyPalette(palette)
        inicioPane.applyPalette(palette)
        widgetsPane.applyPalette(palette)
        motorPane.applyPalette(palette)
        motorPane.render(ObdConnectionManager.state.value)
        appsPane.applyPalette(palette)
        applyModelPickerStyles()
    }

    private fun applyEditButtonStyle() {
        if (!::editLayoutBtn.isInitialized) return
        editLayoutBtn.background = GradientDrawable().apply {
            setColor(if (layoutEditActive) palette.ctaBg else palette.cardElevated)
            setStroke(2, if (layoutEditActive) palette.ctaBg else palette.cardBorder)
            cornerRadius = dp(14).toFloat()
        }
        editLayoutBtnIcon.imageTintList = ColorStateList.valueOf(if (layoutEditActive) palette.ctaText else palette.accent)
    }

    private fun applyTabChipStyles() {
        styleSegmentChip(tabAaBtn, selected = activeTab == CockpitTab.AA)
        styleSegmentChip(tabInicioBtn, selected = activeTab == CockpitTab.INICIO)
        styleSegmentChip(tabWidgetsBtn, selected = activeTab == CockpitTab.WIDGETS)
        styleSegmentChip(tabMotorBtn, selected = activeTab == CockpitTab.MOTOR)
        styleSegmentChip(tabAppsBtn, selected = activeTab == CockpitTab.APPS)
    }

    private fun styleSegmentChip(btn: TextView, selected: Boolean) {
        val radius = dp(14).toFloat()
        val strokePx = dp(1).coerceAtLeast(2)
        val normalBg = GradientDrawable().apply {
            setColor(if (selected) palette.ctaBg else palette.cardElevated)
            setStroke(strokePx, if (selected) palette.ctaBg else palette.cardBorder)
            cornerRadius = radius
        }
        val pressedBg = GradientDrawable().apply {
            setColor(if (selected) palette.accent else palette.accentSoft)
            setStroke(strokePx, palette.accent)
            cornerRadius = radius
        }
        btn.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressedBg)
            addState(intArrayOf(), normalBg)
        }
        btn.setTextColor(if (selected) palette.ctaText else palette.textPrimary)
    }

    fun refreshDynamicValues() {
        syncMotorTabVisibility()

        val telemetry = telemetryMonitor.state.value
        val audio = CarAudioRouter.state.value
        val conn = ConnectionStateHolder.snapshot
        val connected = conn.phase.isCarConnected()
        val fps = maxOf(PerfStats.aaFps().toInt(), PerfStats.mirrorFps().toInt())

        val visual = CarImageStore.resolve(context, AppSettings.activeCarProfile(context), conn)
        val carLabel = visual.detected.displayName
            ?: AppSettings.activeCarProfile(context).takeIf { it.isNotBlank() }
            ?: context.getString(R.string.app_name)
        val linkKind = if (connected) {
            if (conn.link == CarLink.CABLE) "USB" else "Wi-Fi"
        } else {
            context.getString(R.string.cockpit_link_standby)
        }
        val linkStateStr = if (connected && fps > 0) "$linkKind · $fps fps" else linkKind
        val preferOfficial = AppSettings.preferOfficialGeely360(context)
        val activeModel = GeelyOfficialModel.resolve(visual.detected, AppSettings.geelyModelKey(context))
        val activePaint = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context))
        val activeStyle = if (preferOfficial && !visual.hasCustomPhoto) activeModel.preferredBodyStyle else visual.style
        val modelDisplay = if (preferOfficial && !visual.hasCustomPhoto) activeModel.displayName else carLabel

        carHeaderTitle.text = carLabel
        carHeaderLink.text = linkStateStr

        widgetsPane.heroCar3dView.style = activeStyle
        widgetsPane.heroCar3dView.paintColor = activePaint
        inicioPane.car3dView.style = activeStyle
        inicioPane.car3dView.paintColor = activePaint

        widgetsPane.heroOfficial360View.model = activeModel
        widgetsPane.heroOfficial360View.paintColor = activePaint
        inicioPane.official360View.model = activeModel
        inicioPane.official360View.paintColor = activePaint
        if (preferOfficial && !visual.hasCustomPhoto) {
            widgetsPane.heroOfficial360View.requestActiveGallery()
            inicioPane.official360View.requestActiveGallery()
        }
        widgetsPane.updatePaintSwatches(activePaint)

        val customPath = visual.customImagePath
        if (customPath != cachedCustomPath) {
            cachedCustomPath = customPath
            cachedCustomBitmap = customPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
        }
        updateHeroStageVisibility(visual)

        val speedUnit = AppSettings.speedUnit(context)
        val weather = CarWeatherRepository.state.value
        val tempText = weather.formatTemperature(speedUnit) ?: "--°"
        val descText = when {
            weather.isLoading && weather.temperatureCelsius == null -> context.getString(R.string.cockpit_weather_loading)
            weather.condition != null -> context.getString(weather.condition.labelRes)
            else -> context.getString(R.string.cockpit_weather_unavailable)
        }

        val mediaMeta = CarMediaSessionStore.state.value
        val bridgeMedia = CarMediaBridge.state.value
        val hasNotifAccess = CarMediaListenerService.hasNotificationAccess(context)
        val isPlaying = bridgeMedia.webPlaying || mediaMeta.isPlaying || CarAudioRouter.isSystemMusicActive(context)
        val trackTitle = when {
            bridgeMedia.mode == CarDisplay.Mode.MEDIA_WEB && !bridgeMedia.activeWebTitle.isNullOrBlank() ->
                bridgeMedia.activeWebTitle
            !mediaMeta.title.isNullOrBlank() -> mediaMeta.title
            isPlaying -> context.getString(R.string.cockpit_media_playing)
            else -> context.getString(R.string.cockpit_media_ready)
        }
        val trackArtist = when {
            !mediaMeta.artist.isNullOrBlank() -> mediaMeta.artist
            !mediaMeta.appName.isNullOrBlank() -> mediaMeta.appName
            !hasNotifAccess && audio.bluetoothConnected ->
                audio.bluetoothDeviceName ?: context.getString(R.string.cockpit_media_subtitle)
            else -> context.getString(R.string.cockpit_media_subtitle)
        }

        inicioPane.refreshDynamicValues(
            telemetry = telemetry,
            modelChipText = "$modelDisplay · ${context.getString(activePaint.labelRes)} ▾",
            tempText = tempText,
            weatherDescText = descText,
            weatherCondition = weather.condition,
            trackTitle = trackTitle,
            trackArtist = trackArtist,
            isPlaying = isPlaying,
            audioTarget = audio.activeTarget,
            btDeviceName = audio.bluetoothDeviceName,
        )
        if (!previewDriveActive) {
            inicioPane.updateMotionHud(
                speedKmh = telemetry.speedKmh,
                speedSource = telemetry.speedSource,
                curvature = telemetry.turnCurvature,
                moving = telemetry.isMoving,
                isPreview = false,
                hasLocationPermission = telemetry.hasLocationPermission,
                gpsEnabled = telemetry.gpsEnabled,
            )
        }

        widgetsPane.refreshDynamicValues(
            telemetry = telemetry,
            modelTitleText = "$modelDisplay ▾",
            linkStateText = linkStateStr,
            tempText = tempText,
            weatherDescText = descText,
            weatherCondition = weather.condition,
            trackTitle = trackTitle,
            trackArtist = trackArtist,
            isPlaying = isPlaying,
            audioTarget = audio.activeTarget,
            btDeviceName = audio.bluetoothDeviceName,
        )
    }

    private fun buildVoiceBannerCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
            elevation = dp(10).toFloat()
            visibility = View.GONE
        }

        val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        voiceBannerTitle = TextView(context).apply {
            textSize = 14f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        voiceBannerBadge = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            setPadding(dp(8), dp(2), dp(8), dp(2))
            maxLines = 1
        }
        topRow.addView(voiceBannerTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        topRow.addView(voiceBannerBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })

        voiceBannerSubtitle = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(topRow)
        textCol.addView(voiceBannerSubtitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })

        voiceBannerCloseBtn = TextView(context).apply {
            text = "✕"
            textSize = 15f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val mgr = VoiceSessionHost.getOrCreate(context)
                if (latestVoiceState is VoiceUiState.Listening) {
                    mgr.cancelListening()
                } else {
                    mgr.dismissBanner()
                }
            }
        }

        card.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        card.addView(voiceBannerCloseBtn)
        return card
    }

    private fun renderVoiceState(state: VoiceUiState) {
        if (!::voiceBannerCard.isInitialized) return
        val listening = state is VoiceUiState.Listening
        voiceBtn.background = GradientDrawable().apply {
            setColor(if (listening) palette.danger else palette.cardElevated)
            setStroke(2, if (listening) palette.danger else palette.cardBorder)
            cornerRadius = dp(14).toFloat()
        }
        voiceBtnIcon.imageTintList = ColorStateList.valueOf(if (listening) palette.ctaText else palette.accent)
        voiceBtnText.setTextColor(if (listening) palette.ctaText else palette.textPrimary)
        voiceBtnText.text = context.getString(
            if (listening) R.string.voice_btn_listening else R.string.cockpit_voice_short,
        )

        if (state is VoiceUiState.Idle) {
            voiceBannerCard.visibility = View.GONE
            return
        }

        voiceBannerCard.visibility = View.VISIBLE
        val accent = when (state) {
            is VoiceUiState.Listening -> palette.accent
            is VoiceUiState.Executed -> palette.success
            is VoiceUiState.Error -> palette.warning
            VoiceUiState.Idle -> palette.accent
        }
        voiceBannerCard.background = GradientDrawable().apply {
            setColor(palette.cardElevated)
            setStroke(dp(1).coerceAtLeast(2), accent)
            cornerRadius = dp(18).toFloat()
        }
        voiceBannerCloseBtn.setTextColor(palette.textSecondary)

        when (state) {
            is VoiceUiState.Listening -> {
                voiceBannerTitle.text = context.getString(R.string.voice_btn_listening)
                voiceBannerTitle.setTextColor(palette.textPrimary)
                voiceBannerBadge.visibility = View.VISIBLE
                voiceBannerBadge.text = context.getString(
                    when {
                        state.usingCarBtMic -> R.string.voice_mic_car_bt
                        state.isPhoneFallback -> R.string.voice_mic_phone_fallback
                        else -> R.string.voice_mic_phone
                    },
                )
                voiceBannerBadge.setTextColor(accent)
                voiceBannerBadge.background = GradientDrawable().apply {
                    setColor(palette.accentSoft)
                    cornerRadius = dp(8).toFloat()
                }
                voiceBannerSubtitle.visibility = View.VISIBLE
                voiceBannerSubtitle.text = state.partialTranscript.ifBlank {
                    context.getString(R.string.voice_btn_speak_now)
                }
                voiceBannerSubtitle.setTextColor(palette.textSecondary)
            }
            is VoiceUiState.Executed -> {
                voiceBannerTitle.text = state.feedbackMessage
                voiceBannerTitle.setTextColor(palette.success)
                voiceBannerBadge.visibility = View.GONE
                voiceBannerSubtitle.visibility = View.VISIBLE
                voiceBannerSubtitle.text = "“${state.transcript}”"
                voiceBannerSubtitle.setTextColor(palette.textSecondary)
            }
            is VoiceUiState.Error -> {
                voiceBannerTitle.text = state.message
                voiceBannerTitle.setTextColor(palette.warning)
                voiceBannerBadge.visibility = View.GONE
                if (!state.transcript.isNullOrBlank()) {
                    voiceBannerSubtitle.visibility = View.VISIBLE
                    voiceBannerSubtitle.text = "“${state.transcript}”"
                    voiceBannerSubtitle.setTextColor(palette.textSecondary)
                } else {
                    voiceBannerSubtitle.visibility = View.GONE
                }
            }
            VoiceUiState.Idle -> Unit
        }
    }

    override fun dismiss() {
        main.removeCallbacks(refreshTick)
        presentationScope.cancel()
        telemetryMonitor.stop()
        if (::aaPane.isInitialized) aaPane.clearStream()
        appsPane.destroy()
        super.dismiss()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
