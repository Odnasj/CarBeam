package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.car.CarImageStore
import dev.caraalink.car.Geely360Repository
import dev.caraalink.car.Geely360Status
import dev.caraalink.car.GeelyOfficialModel
import dev.caraalink.car.ResolvedCarVisual
import dev.caraalink.cockpit.CarWeatherRepository
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.cockpit.SpeedSource
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.media.CarMediaListenerService
import dev.caraalink.media.CarMediaSessionStore
import dev.caraalink.obd.ObdConnectionManager
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitAppearancePrefs
import dev.caraalink.settings.CockpitLayoutPrefs
import dev.caraalink.settings.CockpitShellStyle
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
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Modular Automotive OS Coordinator rendered on the head unit:
 * - Adaptive 4-shell chrome driven by [CockpitAppearancePrefs.shellStyle]:
 *   1) [CockpitShellStyle.AUTO_DOCK] (persistent side/bottom dock rail + minimal top status capsule)
 *   2) [CockpitShellStyle.TESLA_DRIVE] (road + 360° hero stage header)
 *   3) [CockpitShellStyle.BENTO_STUDIO] (Bento studio grid header)
 *   4) [CockpitShellStyle.OEM_CLUSTER] (header + instrument cluster telemetry strip)
 * - Zero-detach Dual-Zone [CockpitTab.SPLIT] (`62%` Android Auto or Web alongside `38%` telemetry & media)
 * - Quick Control Center overlay, Live Visual Theme & OS Studio overlay, 5s Screen Clean Mode,
 *   and projection-only brightness dimmer veil.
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

    private enum class CockpitTab { INICIO, SPLIT, AA, WIDGETS, MOTOR, APPS }

    private data class DockButtonHolder(
        val container: LinearLayout,
        val icon: ImageView,
        val label: TextView,
    )

    private val main = Handler(Looper.getMainLooper())
    private val presentationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val telemetryMonitor = CockpitTelemetryMonitor(context)

    private var activeTab = if (startOnAaTab) CockpitTab.AA else CockpitTab.INICIO
    private var splitPreferWeb = false
    private var layoutEditActive = false
    private var isPortraitScreen = false
    private var isCompactScreen = false
    private var appearancePrefs: CockpitAppearancePrefs = CockpitAppearancePrefs.load(context)
    private var palette: CockpitPalette = CockpitThemes.resolvePalette(context)

    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private lateinit var outerRoot: FrameLayout
    private lateinit var backdropView: CockpitBackdropView
    private lateinit var shellContainer: LinearLayout

    // Classic Header Bar (TESLA_DRIVE, BENTO_STUDIO, OEM_CLUSTER)
    private lateinit var headerBar: LinearLayout
    private lateinit var carHeaderIcon: ImageView
    private lateinit var carHeaderTitle: TextView
    private lateinit var carHeaderLink: TextView
    private lateinit var voiceBtn: LinearLayout
    private lateinit var voiceBtnIcon: ImageView
    private lateinit var voiceBtnText: TextView
    private lateinit var editLayoutBtn: LinearLayout
    private lateinit var editLayoutBtnIcon: ImageView
    private lateinit var controlBtn: LinearLayout
    private lateinit var controlBtnIcon: ImageView
    private lateinit var themeBtn: LinearLayout
    private lateinit var themeBtnIcon: ImageView
    private lateinit var themeBtnText: TextView
    private lateinit var tabSegmentContainer: LinearLayout
    private lateinit var tabInicioBtn: TextView
    private lateinit var tabSplitBtn: TextView
    private lateinit var tabAaBtn: TextView
    private lateinit var tabWidgetsBtn: TextView
    private lateinit var tabMotorBtn: TextView
    private lateinit var tabAppsBtn: TextView

    // Auto Dock Minimal Status Capsule (AUTO_DOCK)
    private lateinit var statusCapsule: LinearLayout
    private lateinit var capsuleClockView: TextView
    private lateinit var capsuleIdentityView: TextView
    private lateinit var capsuleSpeedBadge: TextView
    private lateinit var capsuleVoiceBtn: LinearLayout
    private lateinit var capsuleVoiceIcon: ImageView
    private lateinit var capsuleEditBtn: LinearLayout
    private lateinit var capsuleEditIcon: ImageView
    private lateinit var capsuleControlBtn: LinearLayout
    private lateinit var capsuleControlIcon: ImageView
    private lateinit var capsuleThemeBtn: LinearLayout
    private lateinit var capsuleThemeIcon: ImageView

    // OEM Cluster Instrument Strip (OEM_CLUSTER)
    private lateinit var oemClusterStrip: LinearLayout
    private lateinit var oemSpeedVal: TextView
    private lateinit var oemRpmOrLinkVal: TextView
    private lateinit var oemTripVal: TextView
    private lateinit var oemTempOrVoltVal: TextView
    private lateinit var oemAudioVal: TextView

    // Persistent Dock Rail (AUTO_DOCK)
    private lateinit var bodyArea: LinearLayout
    private lateinit var dockRailScroll: ViewGroup
    private lateinit var dockRailContainer: LinearLayout
    private val dockTabButtons = LinkedHashMap<CockpitTab, DockButtonHolder>()
    private lateinit var dockControlHolder: DockButtonHolder
    private lateinit var dockThemeHolder: DockButtonHolder

    // Content Frame & Panes
    private lateinit var contentFrame: FrameLayout
    private lateinit var aaPane: CarCockpitAaPane
    private lateinit var inicioPane: CarCockpitInicioPane
    private lateinit var widgetsPane: CarCockpitWidgetsPane
    private lateinit var motorPane: CarCockpitMotorPane
    private lateinit var appsPane: CarCockpitAppsPane
    private lateinit var splitSidePane: CarCockpitSplitPane

    // Overlays
    private lateinit var modelPickerOverlay: FrameLayout
    private lateinit var modelPickerCard: LinearLayout
    private lateinit var modelPickerTitle: TextView
    private lateinit var modelPickerPaintTitle: TextView
    private lateinit var modelPickerCloseBtn: TextView
    private val modelPickerButtons = LinkedHashMap<String, TextView>()
    private val pickerPaintSwatches = LinkedHashMap<CarPaintColor, Pair<FrameLayout, View>>()

    private lateinit var voiceBannerCard: LinearLayout
    private lateinit var voiceBannerBadge: TextView
    private lateinit var voiceBannerTitle: TextView
    private lateinit var voiceBannerSubtitle: TextView
    private lateinit var voiceBannerCloseBtn: TextView
    private var latestVoiceState: VoiceUiState = VoiceUiState.Idle

    private lateinit var controlCenterOverlay: CarControlCenterOverlay
    private lateinit var themeStudioOverlay: CarThemeStudioOverlay
    private lateinit var screenCleanOverlay: CarScreenCleanOverlay
    private lateinit var brightnessDimmerView: View

    private var cachedCustomPath: String? = null
    private var cachedCustomBitmap: Bitmap? = null
    private var previewDriveActive = false
    private var locationPollCounter = 0

    private val refreshTick = object : Runnable {
        override fun run() {
            widgetsPane.tickAnimations()
            splitSidePane.tickAnimations()
            locationPollCounter++
            val t = telemetryMonitor.state.value
            if (!t.hasLocationPermission || !t.gpsEnabled || locationPollCounter % 3 == 0) {
                telemetryMonitor.refreshLocationTracking()
            }
            refreshDynamicValues()
            if ((activeTab == CockpitTab.APPS || (activeTab == CockpitTab.SPLIT && splitPreferWeb)) && appsPane.isWebOpen) {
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
        isPortraitScreen = aspect < 1.15f
        val ultraWide = aspect >= 2.25f
        isCompactScreen = metrics.widthPixels < 880

        appearancePrefs = CockpitAppearancePrefs.load(context)
        palette = CockpitThemes.resolvePalette(context)

        outerRoot = FrameLayout(context)
        backdropView = CockpitBackdropView(context).apply {
            studioHorizonLine = false
        }
        outerRoot.addView(backdropView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val overscan = AppSettings.carOverscan(context)
        shellContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(12 + overscan.left),
                dp(10 + overscan.top),
                dp(12 + overscan.right),
                dp(10 + overscan.bottom),
            )
        }

        headerBar = buildHeaderBar(compact = isCompactScreen)
        statusCapsule = buildStatusCapsule(compact = isCompactScreen)
        oemClusterStrip = buildOemClusterStrip()

        shellContainer.addView(
            headerBar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            },
        )
        shellContainer.addView(
            statusCapsule,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            },
        )
        shellContainer.addView(
            oemClusterStrip,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            },
        )

        bodyArea = LinearLayout(context).apply {
            orientation = if (isPortraitScreen) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        dockRailScroll = buildDockRail(portrait = isPortraitScreen)

        contentFrame = FrameLayout(context).apply {
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (activeTab == CockpitTab.SPLIT) {
                    applySplitLayoutBounds()
                }
            }
        }

        aaPane = CarCockpitAaPane(
            context = context,
            onStartOrRetryAa = onOpenAa,
            onExpandFullscreen = onExpandAaFullscreen,
        )
        inicioPane = CarCockpitInicioPane(
            context = context,
            portrait = isPortraitScreen,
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
            portrait = isPortraitScreen,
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
            portrait = isPortraitScreen,
            onRequestDtcScan = { ObdConnectionManager.requestDtcScan(context) },
            onRequestReconnect = { ObdConnectionManager.reconnectNow(context) },
        )
        appsPane = CarCockpitAppsPane(
            context = context,
            columns = if (isPortraitScreen) 3 else 5,
            onOpenAa = onOpenAa,
            onExpandFullscreen = { url -> onOpenWeb(url) },
            onAudioRouteChanged = { refreshDynamicValues() },
        )
        splitSidePane = CarCockpitSplitPane(
            context = context,
            onSelectPrimarySource = { useWeb ->
                splitPreferWeb = useWeb
                applyActiveTab()
            },
            onRefreshWeather = {
                CarWeatherRepository.refreshIfNeeded(context, force = true)
                refreshDynamicValues()
            },
            onToggleAudioRoute = {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshDynamicValues()
            },
        )

        modelPickerOverlay = buildModelPickerOverlay()
        voiceBannerCard = buildVoiceBannerCard()

        contentFrame.addView(aaPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(inicioPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(widgetsPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(motorPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(appsPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(splitSidePane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(modelPickerOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val bannerW = minOf(dp(560), (metrics.widthPixels * 0.80f).toInt())
        contentFrame.addView(
            voiceBannerCard,
            FrameLayout.LayoutParams(bannerW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(4)
            },
        )

        if (isPortraitScreen) {
            bodyArea.addView(contentFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            bodyArea.addView(
                dockRailScroll,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                },
            )
        } else {
            bodyArea.addView(
                dockRailScroll,
                LinearLayout.LayoutParams(dp(82), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    rightMargin = dp(10)
                },
            )
            bodyArea.addView(contentFrame, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }

        shellContainer.addView(bodyArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        outerRoot.addView(shellContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        controlCenterOverlay = CarControlCenterOverlay(
            context = context,
            outfitTypeface = outfitTypeface,
            jakartaTypeface = jakartaTypeface,
            onAppearanceChanged = { updated ->
                appearancePrefs = updated
                applyThemePalette()
                refreshDynamicValues()
            },
            onToggleAudioRoute = {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshDynamicValues()
            },
            onStartScreenClean = {
                screenCleanOverlay.start(5)
            },
            onOpenThemeStudio = {
                openThemeStudio()
            },
        )
        themeStudioOverlay = CarThemeStudioOverlay(
            context = context,
            outfitTypeface = outfitTypeface,
            jakartaTypeface = jakartaTypeface,
            onAppearanceChanged = { updated, shellClicked ->
                appearancePrefs = updated
                if (shellClicked == CockpitShellStyle.TESLA_DRIVE) {
                    activeTab = CockpitTab.INICIO
                } else if (shellClicked == CockpitShellStyle.BENTO_STUDIO) {
                    activeTab = CockpitTab.WIDGETS
                }
                applyThemePalette()
                applyActiveTab()
                refreshDynamicValues()
            },
        )
        screenCleanOverlay = CarScreenCleanOverlay(
            context = context,
            outfitTypeface = outfitTypeface,
            jakartaTypeface = jakartaTypeface,
        )
        brightnessDimmerView = View(context).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            isClickable = false
            isFocusable = false
        }

        outerRoot.addView(controlCenterOverlay.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        outerRoot.addView(themeStudioOverlay.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        outerRoot.addView(screenCleanOverlay.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        outerRoot.addView(brightnessDimmerView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        setContentView(outerRoot)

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
            textSize = 14f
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
        leftCluster.addView(carHeaderIcon, LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(8) })
        leftCluster.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        voiceBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { VoiceSessionHost.toggleFromCar(context) }
        }
        voiceBtnIcon = ImageView(context).apply { setImageResource(R.drawable.ic_mic) }
        voiceBtnText = TextView(context).apply {
            text = context.getString(R.string.cockpit_voice_short)
            textSize = 11f
            typeface = outfitTypeface
            visibility = if (compact) View.GONE else View.VISIBLE
        }
        voiceBtn.addView(voiceBtnIcon, LinearLayout.LayoutParams(dp(18), dp(18)))
        voiceBtn.addView(voiceBtnText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(4) })

        editLayoutBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            contentDescription = context.getString(R.string.cockpit_edit_layout)
            isClickable = true
            isFocusable = true
            setOnClickListener { setLayoutEditActive(!layoutEditActive) }
        }
        editLayoutBtnIcon = ImageView(context).apply { setImageResource(R.drawable.ic_edit_layout) }
        editLayoutBtn.addView(editLayoutBtnIcon, LinearLayout.LayoutParams(dp(18), dp(18)))

        controlBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            contentDescription = context.getString(R.string.cockpit_control_center_title)
            isClickable = true
            isFocusable = true
            setOnClickListener { openControlCenter() }
        }
        controlBtnIcon = ImageView(context).apply { setImageResource(R.drawable.ic_brightness) }
        controlBtn.addView(controlBtnIcon, LinearLayout.LayoutParams(dp(18), dp(18)))

        themeBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            contentDescription = context.getString(R.string.cockpit_studio_title)
            isClickable = true
            isFocusable = true
            setOnClickListener { openThemeStudio() }
        }
        themeBtnIcon = ImageView(context).apply { setImageResource(R.drawable.ic_palette) }
        themeBtnText = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            maxLines = 1
            visibility = if (compact) View.GONE else View.VISIBLE
        }
        themeBtn.addView(themeBtnIcon, LinearLayout.LayoutParams(dp(18), dp(18)))
        themeBtn.addView(themeBtnText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(4) })

        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        tabSegmentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabInicioBtn = segmentTabButton(context.getString(R.string.cockpit_tab_inicio)) { switchTab(CockpitTab.INICIO) }
        tabSplitBtn = segmentTabButton(context.getString(R.string.cockpit_tab_split)) { switchTab(CockpitTab.SPLIT) }
        tabAaBtn = segmentTabButton(context.getString(R.string.cockpit_tab_aa)) { switchTab(CockpitTab.AA) }
        tabWidgetsBtn = segmentTabButton(context.getString(R.string.cockpit_tab_widgets)) { switchTab(CockpitTab.WIDGETS) }
        tabMotorBtn = segmentTabButton(context.getString(R.string.cockpit_tab_motor)) { switchTab(CockpitTab.MOTOR) }
        tabAppsBtn = segmentTabButton(context.getString(R.string.cockpit_tab_apps)) { switchTab(CockpitTab.APPS) }

        val gap = if (compact) dp(4) else dp(6)
        tabSegmentContainer.addView(tabInicioBtn)
        tabSegmentContainer.addView(tabSplitBtn, wrapMargin(left = gap))
        tabSegmentContainer.addView(tabAaBtn, wrapMargin(left = gap))
        tabSegmentContainer.addView(tabWidgetsBtn, wrapMargin(left = gap))
        tabSegmentContainer.addView(tabMotorBtn, wrapMargin(left = gap))
        tabSegmentContainer.addView(tabAppsBtn, wrapMargin(left = gap))
        tabScroll.addView(tabSegmentContainer)

        bar.addView(leftCluster, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        bar.addView(voiceBtn, wrapMargin(right = dp(5)))
        bar.addView(editLayoutBtn, wrapMargin(right = dp(5)))
        bar.addView(controlBtn, wrapMargin(right = dp(5)))
        bar.addView(themeBtn, wrapMargin(right = dp(6)))
        bar.addView(tabScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return bar
    }

    private fun buildStatusCapsule(compact: Boolean): LinearLayout {
        val capsule = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(8), dp(6))
        }
        capsuleClockView = TextView(context).apply {
            text = "--:--"
            textSize = 15f
            typeface = outfitTypeface
            maxLines = 1
        }
        capsuleIdentityView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        capsuleSpeedBadge = TextView(context).apply {
            text = "-- km/h"
            textSize = 11f
            typeface = outfitTypeface
            setPadding(dp(10), dp(4), dp(10), dp(4))
            maxLines = 1
        }

        val (vBtn, vIc) = iconPillButton(R.drawable.ic_mic, context.getString(R.string.cockpit_voice_short)) {
            VoiceSessionHost.toggleFromCar(context)
        }
        capsuleVoiceBtn = vBtn
        capsuleVoiceIcon = vIc

        val (eBtn, eIc) = iconPillButton(R.drawable.ic_edit_layout, context.getString(R.string.cockpit_edit_layout)) {
            setLayoutEditActive(!layoutEditActive)
        }
        capsuleEditBtn = eBtn
        capsuleEditIcon = eIc

        val (cBtn, cIc) = iconPillButton(R.drawable.ic_brightness, context.getString(R.string.cockpit_control_center_title)) {
            openControlCenter()
        }
        capsuleControlBtn = cBtn
        capsuleControlIcon = cIc

        val (tBtn, tIc) = iconPillButton(R.drawable.ic_palette, context.getString(R.string.cockpit_studio_title)) {
            openThemeStudio()
        }
        capsuleThemeBtn = tBtn
        capsuleThemeIcon = tIc

        capsule.addView(capsuleClockView, wrapMargin(right = dp(10)))
        capsule.addView(capsuleIdentityView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        if (!compact) {
            capsule.addView(capsuleSpeedBadge, wrapMargin(right = dp(8)))
        } else {
            capsuleSpeedBadge.visibility = View.GONE
            capsule.addView(capsuleSpeedBadge)
        }
        capsule.addView(capsuleVoiceBtn, wrapMargin(right = dp(6)))
        capsule.addView(capsuleEditBtn, wrapMargin(right = dp(6)))
        capsule.addView(capsuleControlBtn, wrapMargin(right = dp(6)))
        capsule.addView(capsuleThemeBtn)
        return capsule
    }

    private fun buildOemClusterStrip(): LinearLayout {
        val strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        oemSpeedVal = clusterMetricText()
        oemRpmOrLinkVal = clusterMetricText()
        oemTripVal = clusterMetricText()
        oemTempOrVoltVal = clusterMetricText()
        oemAudioVal = clusterMetricText().apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshDynamicValues()
            }
        }
        strip.addView(oemSpeedVal, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        strip.addView(oemRpmOrLinkVal, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        strip.addView(oemTripVal, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
        strip.addView(oemTempOrVoltVal, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        strip.addView(oemAudioVal, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return strip
    }

    private fun clusterMetricText(): TextView = TextView(context).apply {
        textSize = 12f
        typeface = outfitTypeface
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun buildDockRail(portrait: Boolean): ViewGroup {
        dockRailContainer = LinearLayout(context).apply {
            orientation = if (portrait) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        dockTabButtons.clear()
        val tabSpecs = listOf(
            Triple(CockpitTab.INICIO, R.drawable.ic_home, context.getString(R.string.cockpit_tab_inicio)),
            Triple(CockpitTab.SPLIT, R.drawable.ic_split_screen, context.getString(R.string.cockpit_tab_split)),
            Triple(CockpitTab.AA, R.drawable.ic_brand_aa, context.getString(R.string.cockpit_tab_aa)),
            Triple(CockpitTab.WIDGETS, R.drawable.ic_widgets_bento, context.getString(R.string.cockpit_tab_widgets)),
            Triple(CockpitTab.MOTOR, R.drawable.ic_engine_obd, context.getString(R.string.cockpit_tab_motor)),
            Triple(CockpitTab.APPS, R.drawable.ic_apps_grid, context.getString(R.string.cockpit_tab_apps)),
        )
        for ((tab, iconRes, label) in tabSpecs) {
            val holder = dockRailItem(iconRes, label, portrait) { switchTab(tab) }
            dockTabButtons[tab] = holder
            dockRailContainer.addView(holder.container, dockItemLp(portrait))
        }

        val spacer = View(context)
        dockRailContainer.addView(
            spacer,
            if (portrait) LinearLayout.LayoutParams(dp(6), 1) else LinearLayout.LayoutParams(1, 0, 1f),
        )

        dockControlHolder = dockRailItem(R.drawable.ic_brightness, context.getString(R.string.cockpit_dock_control_short), portrait) {
            openControlCenter()
        }
        dockThemeHolder = dockRailItem(R.drawable.ic_palette, context.getString(R.string.cockpit_dock_theme_short), portrait) {
            openThemeStudio()
        }
        dockRailContainer.addView(dockControlHolder.container, dockItemLp(portrait))
        dockRailContainer.addView(dockThemeHolder.container, dockItemLp(portrait, last = true))

        return if (portrait) {
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                isFillViewport = true
                addView(dockRailContainer)
            }
        } else {
            ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                isFillViewport = true
                addView(dockRailContainer)
            }
        }
    }

    private fun dockItemLp(portrait: Boolean, last: Boolean = false): LinearLayout.LayoutParams =
        if (portrait) {
            LinearLayout.LayoutParams(dp(68), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (!last) rightMargin = dp(4)
            }
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (!last) bottomMargin = dp(6)
            }
        }

    private fun dockRailItem(
        iconRes: Int,
        labelText: String,
        portrait: Boolean,
        onClick: () -> Unit,
    ): DockButtonHolder {
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = labelText
        }
        val label = TextView(context).apply {
            text = labelText
            textSize = 10f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumWidth = dp(48)
            minimumHeight = if (portrait) dp(50) else dp(56)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            isClickable = true
            isFocusable = true
            contentDescription = labelText
            setOnClickListener { onClick() }
            addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)).apply { bottomMargin = dp(2) })
            addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return DockButtonHolder(container, icon, label)
    }

    private fun iconPillButton(iconRes: Int, desc: String, onClick: () -> Unit): Pair<LinearLayout, ImageView> {
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = desc
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            contentDescription = desc
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            addView(icon, LinearLayout.LayoutParams(dp(18), dp(18)))
        }
        return box to icon
    }

    private fun segmentTabButton(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 12f
        typeface = outfitTypeface
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        minimumWidth = dp(58)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun openControlCenter() {
        closeModelPicker()
        themeStudioOverlay.hide()
        controlCenterOverlay.show(appearancePrefs, palette)
        refreshDynamicValues()
    }

    private fun openThemeStudio() {
        closeModelPicker()
        controlCenterOverlay.hide()
        themeStudioOverlay.show(appearancePrefs, palette)
    }

    private fun syncMotorTabVisibility() {
        val showMotor = ObdConnectionManager.shouldShowMotorTab(context)
        if (::tabMotorBtn.isInitialized) {
            tabMotorBtn.visibility = if (showMotor) View.VISIBLE else View.GONE
        }
        dockTabButtons[CockpitTab.MOTOR]?.container?.visibility = if (showMotor) View.VISIBLE else View.GONE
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
        applyThemePalette()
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
            cornerRadius = dp(palette.cardCornerDp).toFloat()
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
                    setColor(Color.TRANSPARENT)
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
            if (activeTab == CockpitTab.SPLIT) {
                splitPreferWeb = false
                applyActiveTab()
            } else {
                switchTab(CockpitTab.AA)
            }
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
        val prefs = CockpitLayoutPrefs.load(context)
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
        if (tab == CockpitTab.SPLIT) {
            splitPreferWeb = appsPane.isWebOpen && !aaPane.isStreamBound
        }
        activeTab = tab
        applyActiveTab()
    }

    private fun applyActiveTab() {
        val isSplit = activeTab == CockpitTab.SPLIT
        val aaInSplit = isSplit && !splitPreferWeb
        val webInSplit = isSplit && splitPreferWeb

        // Never detach AA or WebView from contentFrame; only adjust visibility & LayoutParams bounds.
        aaPane.rootView.visibility = when {
            activeTab == CockpitTab.AA || aaInSplit -> View.VISIBLE
            aaPane.isStreamBound -> View.INVISIBLE
            else -> View.GONE
        }
        inicioPane.rootView.visibility = if (activeTab == CockpitTab.INICIO) View.VISIBLE else View.GONE
        widgetsPane.rootView.visibility = if (activeTab == CockpitTab.WIDGETS) View.VISIBLE else View.GONE
        motorPane.rootView.visibility = if (activeTab == CockpitTab.MOTOR) View.VISIBLE else View.GONE
        appsPane.rootView.visibility = if (activeTab == CockpitTab.APPS || webInSplit) View.VISIBLE else View.GONE
        splitSidePane.rootView.visibility = if (isSplit) View.VISIBLE else View.GONE
        splitSidePane.setPrimarySource(splitPreferWeb)

        if (isSplit) {
            applySplitLayoutBounds()
        } else {
            resetPaneToFullscreen(aaPane.rootView)
            resetPaneToFullscreen(appsPane.rootView)
        }

        val editableTab = activeTab == CockpitTab.INICIO || activeTab == CockpitTab.WIDGETS
        val editVis = if (editableTab) View.VISIBLE else View.GONE
        editLayoutBtn.visibility = editVis
        capsuleEditBtn.visibility = editVis
        if (!editableTab && layoutEditActive) {
            layoutEditActive = false
        }
        applyEditButtonStyle()
        applyTabChipStyles()
    }

    private fun resetPaneToFullscreen(view: View) {
        val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT ||
            lp.height != ViewGroup.LayoutParams.MATCH_PARENT ||
            lp.gravity != Gravity.NO_GRAVITY
        ) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            lp.gravity = Gravity.NO_GRAVITY
            view.layoutParams = lp
        }
    }

    private fun applySplitLayoutBounds() {
        val totalW = contentFrame.width
        val totalH = contentFrame.height
        if (totalW <= 0 || totalH <= 0) {
            contentFrame.post {
                if (activeTab == CockpitTab.SPLIT) applySplitLayoutBounds()
            }
            return
        }
        val gap = dp(10)
        val primaryView = if (splitPreferWeb) appsPane.rootView else aaPane.rootView
        val hiddenView = if (splitPreferWeb) aaPane.rootView else appsPane.rootView
        resetPaneToFullscreen(hiddenView)

        if (isPortraitScreen) {
            val primaryH = ((totalH - gap) * 0.60f).roundToInt().coerceAtLeast(dp(180))
            val sideH = (totalH - gap - primaryH).coerceAtLeast(dp(140))
            primaryView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, primaryH, Gravity.TOP)
            splitSidePane.rootView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, sideH, Gravity.BOTTOM)
        } else {
            val primaryW = ((totalW - gap) * 0.62f).roundToInt().coerceAtLeast(dp(260))
            val sideW = (totalW - gap - primaryW).coerceAtLeast(dp(200))
            primaryView.layoutParams = FrameLayout.LayoutParams(primaryW, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
            splitSidePane.rootView.layoutParams = FrameLayout.LayoutParams(sideW, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
        }
    }

    fun applyThemePalette() {
        appearancePrefs = CockpitAppearancePrefs.load(context)
        palette = CockpitThemes.resolvePalette(context)

        // Update background & projection brightness dimmer
        backdropView.palette = palette
        val dimFraction = ((100 - appearancePrefs.brightnessPercent.coerceIn(25, 100)) / 100f) * 0.72f
        brightnessDimmerView.alpha = dimFraction

        // Toggle adaptive OS Shell Visibility
        val shell = appearancePrefs.shellStyle
        val isAutoDock = shell == CockpitShellStyle.AUTO_DOCK
        headerBar.visibility = if (isAutoDock) View.GONE else View.VISIBLE
        statusCapsule.visibility = if (isAutoDock) View.VISIBLE else View.GONE
        dockRailScroll.visibility = if (isAutoDock) View.VISIBLE else View.GONE
        oemClusterStrip.visibility = if (shell == CockpitShellStyle.OEM_CLUSTER) View.VISIBLE else View.GONE

        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()

        headerBar.background = palette.glassCardDrawable(cardRadius, elevated = true)
        carHeaderIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        carHeaderTitle.setTextColor(palette.textPrimary)
        carHeaderLink.setTextColor(palette.textSecondary)

        statusCapsule.background = palette.glassCardDrawable(pillRadius, elevated = true)
        capsuleClockView.setTextColor(palette.textPrimary)
        capsuleIdentityView.setTextColor(palette.textSecondary)
        capsuleSpeedBadge.setTextColor(palette.accent)
        capsuleSpeedBadge.background = GradientDrawable().apply {
            setColor(palette.accentSoft)
            setStroke(1, palette.accent)
            cornerRadius = pillRadius
        }

        oemClusterStrip.background = palette.glassCardDrawable(pillRadius, elevated = false)
        oemSpeedVal.setTextColor(palette.accent)
        oemRpmOrLinkVal.setTextColor(palette.textPrimary)
        oemTripVal.setTextColor(palette.textSecondary)
        oemTempOrVoltVal.setTextColor(palette.textPrimary)

        dockRailContainer.background = palette.glassCardDrawable(cardRadius, elevated = true)
        styleDockActionButton(dockControlHolder, active = controlCenterOverlay.isVisible, pillRadius = pillRadius)
        styleDockActionButton(dockThemeHolder, active = themeStudioOverlay.isVisible, pillRadius = pillRadius)

        voiceBtn.background = palette.glassCardDrawable(pillRadius, elevated = true)
        voiceBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        voiceBtnText.setTextColor(palette.textPrimary)

        capsuleVoiceBtn.background = palette.glassCardDrawable(pillRadius, elevated = true)
        capsuleVoiceIcon.imageTintList = ColorStateList.valueOf(palette.accent)

        controlBtn.background = palette.glassCardDrawable(pillRadius, elevated = true)
        controlBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        capsuleControlBtn.background = palette.glassCardDrawable(pillRadius, elevated = true)
        capsuleControlIcon.imageTintList = ColorStateList.valueOf(palette.accent)

        themeBtn.background = palette.glassCardDrawable(pillRadius, elevated = true)
        themeBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        themeBtnText.setTextColor(palette.textPrimary)
        themeBtnText.text = context.getString(palette.theme.labelRes)
        capsuleThemeBtn.background = palette.glassCardDrawable(pillRadius, elevated = true)
        capsuleThemeIcon.imageTintList = ColorStateList.valueOf(palette.accent)

        renderVoiceState(latestVoiceState)
        applyEditButtonStyle()
        applyTabChipStyles()

        aaPane.applyPalette(palette)
        inicioPane.applyPalette(palette)
        widgetsPane.applyPalette(palette)
        motorPane.applyPalette(palette)
        motorPane.render(ObdConnectionManager.state.value)
        appsPane.applyPalette(palette)
        splitSidePane.applyPalette(palette)
        applyModelPickerStyles()
        if (::controlCenterOverlay.isInitialized) {
            controlCenterOverlay.applyPalette(palette, appearancePrefs)
        }
        if (::themeStudioOverlay.isInitialized) {
            themeStudioOverlay.applyPalette(palette, appearancePrefs)
        }
    }

    private fun styleDockActionButton(holder: DockButtonHolder, active: Boolean, pillRadius: Float) {
        holder.container.background = GradientDrawable().apply {
            setColor(if (active) palette.ctaBg else palette.cardElevated)
            setStroke(2, if (active) palette.ctaBg else palette.cardBorder)
            cornerRadius = pillRadius
        }
        val fg = if (active) palette.ctaText else palette.textPrimary
        holder.icon.imageTintList = ColorStateList.valueOf(if (active) palette.ctaText else palette.accent)
        holder.label.setTextColor(fg)
    }

    private fun applyEditButtonStyle() {
        val radius = dp(palette.pillCornerDp).toFloat()
        val bgColor = if (layoutEditActive) palette.ctaBg else palette.cardElevated
        val borderColor = if (layoutEditActive) palette.ctaBg else palette.cardBorder
        val tintColor = if (layoutEditActive) palette.ctaText else palette.accent
        if (::editLayoutBtn.isInitialized) {
            editLayoutBtn.background = GradientDrawable().apply {
                setColor(bgColor)
                setStroke(2, borderColor)
                cornerRadius = radius
            }
            editLayoutBtnIcon.imageTintList = ColorStateList.valueOf(tintColor)
        }
        if (::capsuleEditBtn.isInitialized) {
            capsuleEditBtn.background = GradientDrawable().apply {
                setColor(bgColor)
                setStroke(2, borderColor)
                cornerRadius = radius
            }
            capsuleEditIcon.imageTintList = ColorStateList.valueOf(tintColor)
        }
    }

    private fun applyTabChipStyles() {
        styleSegmentChip(tabInicioBtn, selected = activeTab == CockpitTab.INICIO)
        styleSegmentChip(tabSplitBtn, selected = activeTab == CockpitTab.SPLIT)
        styleSegmentChip(tabAaBtn, selected = activeTab == CockpitTab.AA)
        styleSegmentChip(tabWidgetsBtn, selected = activeTab == CockpitTab.WIDGETS)
        styleSegmentChip(tabMotorBtn, selected = activeTab == CockpitTab.MOTOR)
        styleSegmentChip(tabAppsBtn, selected = activeTab == CockpitTab.APPS)

        val pillRadius = dp(palette.pillCornerDp).toFloat()
        for ((tab, holder) in dockTabButtons) {
            val selected = activeTab == tab
            holder.container.background = GradientDrawable().apply {
                setColor(if (selected) palette.ctaBg else Color.TRANSPARENT)
                setStroke(if (selected) 2 else 0, if (selected) palette.ctaBg else Color.TRANSPARENT)
                cornerRadius = pillRadius
            }
            holder.icon.imageTintList = ColorStateList.valueOf(if (selected) palette.ctaText else palette.accent)
            holder.label.setTextColor(if (selected) palette.ctaText else palette.textPrimary)
        }
    }

    private fun styleSegmentChip(btn: TextView, selected: Boolean) {
        val radius = dp(palette.pillCornerDp).toFloat()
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

        val speedUnit = AppSettings.speedUnit(context)
        val unitLabel = context.getString(
            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit_kmh,
        )
        val convSpeed = telemetry.speedKmh?.let { kmh ->
            if (speedUnit == AppSettings.SpeedUnit.MPH) (kmh * 0.621371f).roundToInt() else kmh
        }
        val speedBadgeText = if (convSpeed != null) "$convSpeed $unitLabel" else "-- $unitLabel"

        capsuleClockView.text = telemetry.clockText.ifBlank { "--:--" }
        capsuleIdentityView.text = "$modelDisplay · $linkStateStr"
        capsuleSpeedBadge.text = speedBadgeText

        val weather = CarWeatherRepository.state.value
        val tempText = weather.formatTemperature(speedUnit) ?: "--°"
        val descText = when {
            weather.isLoading && weather.temperatureCelsius == null -> context.getString(R.string.cockpit_weather_loading)
            weather.condition != null -> context.getString(weather.condition.labelRes)
            else -> context.getString(R.string.cockpit_weather_unavailable)
        }

        // OEM Cluster telemetry strip update
        val obdSnap = ObdConnectionManager.state.value
        val distVal = if (speedUnit == AppSettings.SpeedUnit.MPH) telemetry.tripDistanceKm * 0.621371 else telemetry.tripDistanceKm
        val distUnit = if (speedUnit == AppSettings.SpeedUnit.MPH) "mi" else "km"
        val distStr = String.format(Locale.US, "%.1f %s", distVal, distUnit)
        val dur = telemetry.tripDurationSec
        val durStr = String.format(Locale.US, "%02d:%02d", dur / 60L, dur % 60L)
        oemSpeedVal.text = speedBadgeText
        oemRpmOrLinkVal.text = obdSnap.rpm?.let { "$it RPM" }
            ?: context.getString(if (telemetry.speedSource == SpeedSource.ECU) R.string.cockpit_source_ecu else R.string.cockpit_source_gps)
        oemTripVal.text = "$distStr · $durStr"
        oemTempOrVoltVal.text = when {
            obdSnap.voltageV != null -> String.format(Locale.US, "%.1f V", obdSnap.voltageV)
            obdSnap.coolantTempC != null -> "${obdSnap.coolantTempC}°C"
            else -> "$tempText · ${telemetry.clockText.ifBlank { "--:--" }}"
        }
        val btActive = audio.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP || audio.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
        oemAudioVal.text = if (btActive) "BT · ${(audio.bluetoothDeviceName ?: "Auto").take(8)}" else context.getString(R.string.cockpit_audio_speaker_short)
        oemAudioVal.setTextColor(if (btActive) palette.success else palette.warning)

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
            mediaMeta = mediaMeta,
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
            mediaMeta = mediaMeta,
        )

        splitSidePane.refreshDynamicValues(
            telemetry = telemetry,
            tempText = tempText,
            weatherDescText = descText,
            weatherCondition = weather.condition,
            trackTitle = trackTitle,
            trackArtist = trackArtist,
            isPlaying = isPlaying,
            audioTarget = audio.activeTarget,
            btDeviceName = audio.bluetoothDeviceName,
            mediaMeta = mediaMeta,
        )

        controlCenterOverlay.refreshDynamicValues(
            trackTitle = trackTitle,
            trackArtist = trackArtist,
            isPlaying = isPlaying,
            audioTarget = audio.activeTarget,
            btDeviceName = audio.bluetoothDeviceName,
            mediaMeta = mediaMeta,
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
        val radius = dp(palette.pillCornerDp).toFloat()
        voiceBtn.background = GradientDrawable().apply {
            setColor(if (listening) palette.danger else palette.cardElevated)
            setStroke(2, if (listening) palette.danger else palette.cardBorder)
            cornerRadius = radius
        }
        voiceBtnIcon.imageTintList = ColorStateList.valueOf(if (listening) palette.ctaText else palette.accent)
        voiceBtnText.setTextColor(if (listening) palette.ctaText else palette.textPrimary)
        voiceBtnText.text = context.getString(
            if (listening) R.string.voice_btn_listening else R.string.cockpit_voice_short,
        )

        capsuleVoiceBtn.background = GradientDrawable().apply {
            setColor(if (listening) palette.danger else palette.cardElevated)
            setStroke(2, if (listening) palette.danger else palette.cardBorder)
            cornerRadius = radius
        }
        capsuleVoiceIcon.imageTintList = ColorStateList.valueOf(if (listening) palette.ctaText else palette.accent)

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
            cornerRadius = dp(palette.cardCornerDp).toFloat()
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

    private fun wrapMargin(left: Int = 0, right: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = left
            rightMargin = right
        }

    override fun dismiss() {
        main.removeCallbacks(refreshTick)
        screenCleanOverlay.stop()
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
