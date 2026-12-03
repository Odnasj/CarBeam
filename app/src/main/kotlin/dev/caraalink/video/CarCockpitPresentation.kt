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
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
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
import dev.caraalink.cockpit.DrivingMotionMath
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.media.CarMediaListenerService
import dev.caraalink.media.CarMediaSessionStore
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.car3d.Car3DStageView
import dev.caraalink.ui.car3d.CarPaintColor
import dev.caraalink.ui.car3d.GeelyOfficial360View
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
 * Re-architected Car Display Cockpit rendered on the head unit:
 * - Clean single header: Vehicle identity + link FPS on left; Voice, single Theme switcher,
 *   and segmented `Inicio | Widgets | Apps` tabs on right (zero duplicated theme bars).
 * - `Inicio` tab (default): Left Tesla-inspired perspective highway & curved-lane visualization
 *   (only the driver's own vehicle, zero other cars, thresholded turn curvature + parked Preview toggle);
 *   Right stacked quick cards (Time+Weather, Media+BT Audio, Open Android Auto CTA).
 * - `Widgets` tab: Re-proportioned Bento cards with bold readable typography & 360° Vehicle Studio.
 * - `Apps` tab: Symmetrical 5x2 grid eliminating orphan blank cells, plus embedded web player.
 */
class CarCockpitPresentation(
    context: Context,
    display: Display,
    private val onOpenAa: () -> Unit,
    private val onOpenWeb: (String) -> Unit,
) : Presentation(context, display) {

    private enum class CockpitTab { INICIO, WIDGETS, APPS }

    private val main = Handler(Looper.getMainLooper())
    private val presentationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val telemetryMonitor = CockpitTelemetryMonitor(context)
    private var activeTab = CockpitTab.INICIO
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
    private lateinit var tabSegmentContainer: LinearLayout
    private lateinit var tabInicioBtn: TextView
    private lateinit var tabWidgetsBtn: TextView
    private lateinit var tabAppsBtn: TextView

    private lateinit var inicioPane: View
    private lateinit var widgetsPane: View
    private lateinit var appsPane: CarCockpitAppsPane

    // Inicio Pane Views (Tesla-style Road Stage + Right Quick Stack)
    private lateinit var inicioRoadCard: FrameLayout
    private lateinit var inicioRoadView: CarTeslaRoadView
    private lateinit var inicioCar3dView: Car3DStageView
    private lateinit var inicioOfficial360View: GeelyOfficial360View
    private lateinit var inicioCarImage: ImageView
    private lateinit var inicioSpeedValue: TextView
    private lateinit var inicioSpeedUnit: TextView
    private lateinit var inicioMotionBadge: TextView
    private lateinit var inicioPreviewBadge: TextView
    private lateinit var inicioCarModelChip: TextView
    private lateinit var inicioPreviewBtn: TextView

    // In-cockpit Vehicle Model Picker Overlay
    private lateinit var modelPickerOverlay: FrameLayout
    private lateinit var modelPickerCard: LinearLayout
    private lateinit var modelPickerTitle: TextView
    private lateinit var modelPickerCloseBtn: TextView
    private val modelPickerButtons = LinkedHashMap<String, TextView>()

    // In-cockpit Voice Status Banner
    private lateinit var voiceBannerCard: LinearLayout
    private lateinit var voiceBannerBadge: TextView
    private lateinit var voiceBannerTitle: TextView
    private lateinit var voiceBannerSubtitle: TextView
    private lateinit var voiceBannerCloseBtn: TextView
    private var latestVoiceState: VoiceUiState = VoiceUiState.Idle

    private lateinit var inicioSummaryCard: LinearLayout
    private lateinit var inicioClockView: TextView
    private lateinit var inicioDateView: TextView
    private lateinit var inicioWeatherEmblem: WeatherEmblemView
    private lateinit var inicioWeatherTemp: TextView
    private lateinit var inicioWeatherDesc: TextView

    private lateinit var inicioMediaCard: LinearLayout
    private lateinit var inicioMediaTitle: TextView
    private lateinit var inicioMediaArtist: TextView
    private lateinit var inicioEqualizer: EqualizerBarsView
    private lateinit var inicioPrevBtn: TextView
    private lateinit var inicioPlayPauseBtn: TextView
    private lateinit var inicioNextBtn: TextView
    private lateinit var inicioBtPill: TextView
    private lateinit var inicioOpenAaBtn: TextView

    // Widgets Bento cards & live readouts
    private lateinit var clockCard: LinearLayout
    private lateinit var clockTimeView: TextView
    private lateinit var clockDateView: TextView
    private lateinit var analogClockView: AnalogClockView

    private lateinit var weatherCard: LinearLayout
    private lateinit var weatherEmblemView: WeatherEmblemView
    private lateinit var weatherTempView: TextView
    private lateinit var weatherDescView: TextView

    private lateinit var musicCard: LinearLayout
    private lateinit var musicTitleView: TextView
    private lateinit var musicArtistView: TextView
    private lateinit var equalizerView: EqualizerBarsView
    private lateinit var prevBtn: TextView
    private lateinit var playPauseBtn: TextView
    private lateinit var nextBtn: TextView

    private lateinit var driveCard: LinearLayout
    private lateinit var speedValueView: TextView
    private lateinit var speedUnitView: TextView
    private lateinit var speedLimitBadge: TextView
    private lateinit var linkStateView: TextView
    private lateinit var btAudioPill: TextView

    // Widgets Hero Car Studio (clean header, no duplicated theme switcher)
    private lateinit var heroCard: FrameLayout
    private lateinit var heroBackdrop: CockpitBackdropView
    private lateinit var heroStudioBadge: TextView
    private lateinit var heroCarTitle: TextView
    private lateinit var heroCar3dView: Car3DStageView
    private lateinit var heroOfficial360View: GeelyOfficial360View
    private lateinit var heroLoadingContainer: LinearLayout
    private lateinit var heroLoadingSpinner: ProgressBar
    private lateinit var heroLoadingLabel: TextView
    private lateinit var heroCarImage: ImageView
    private lateinit var heroColorNameView: TextView
    private lateinit var heroOpenAaBtn: TextView
    private val paintSwatchViews = LinkedHashMap<CarPaintColor, Pair<FrameLayout, View>>()
    private var cachedCustomPath: String? = null
    private var cachedCustomBitmap: Bitmap? = null

    private var previewDriveActive = false

    private val refreshTick = object : Runnable {
        override fun run() {
            analogClockView.tick()
            equalizerView.stepAnimation()
            inicioEqualizer.stepAnimation()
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
        inicioPane = buildInicioPane(portrait = portrait)
        widgetsPane = buildWidgetsPane(portrait = portrait, ultraWide = ultraWide)
        appsPane = CarCockpitAppsPane(
            context = context,
            columns = if (portrait) 3 else 5,
            onOpenAa = onOpenAa,
            onExpandFullscreen = { url -> onOpenWeb(url) },
            onAudioRouteChanged = { refreshDynamicValues() },
        )

        modelPickerOverlay = buildModelPickerOverlay()
        voiceBannerCard = buildVoiceBannerCard()
        contentFrame.addView(inicioPane, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(widgetsPane, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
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
                heroOfficial360View.invalidate()
                inicioOfficial360View.invalidate()
                updateHeroStageVisibility()
            }
        }
        presentationScope.launch {
            telemetryMonitor.state.collectLatest { telemetry ->
                inicioRoadView.liveSpeedKmh = telemetry.speedKmh
                inicioRoadView.liveCurvature = telemetry.turnCurvature
                if (!previewDriveActive) {
                    updateInicioMotionHud(
                        speedKmh = telemetry.speedKmh,
                        curvature = telemetry.turnCurvature,
                        moving = telemetry.isMoving,
                        isPreview = false,
                    )
                    updateInicioCarMotion(telemetry.turnCurvature)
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
            setOnClickListener { triggerVoiceFromCar() }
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

        tabSegmentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabInicioBtn = segmentTabButton(context.getString(R.string.cockpit_tab_inicio)) { switchTab(CockpitTab.INICIO) }
        tabWidgetsBtn = segmentTabButton(context.getString(R.string.cockpit_tab_widgets)) { switchTab(CockpitTab.WIDGETS) }
        tabAppsBtn = segmentTabButton(context.getString(R.string.cockpit_tab_apps)) { switchTab(CockpitTab.APPS) }

        val gap = if (compact) dp(6) else dp(8)
        tabSegmentContainer.addView(tabInicioBtn)
        tabSegmentContainer.addView(tabWidgetsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })
        tabSegmentContainer.addView(tabAppsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })

        bar.addView(leftCluster, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        bar.addView(voiceBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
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
        minimumWidth = dp(74)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun buildInicioPane(portrait: Boolean): View {
        val roadCard = buildInicioRoadCard()
        val quickStack = buildInicioRightQuickStack()

        if (portrait) {
            val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
            val stack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            stack.addView(roadCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250)).apply { bottomMargin = dp(10) })
            stack.addView(quickStack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            scroll.addView(stack)
            return scroll
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(roadCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.58f).apply { rightMargin = dp(12) })
            addView(quickStack, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.42f))
        }
    }

    private fun buildInicioRoadCard(): FrameLayout {
        inicioRoadCard = FrameLayout(context).apply {
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }

        inicioRoadView = CarTeslaRoadView(context).apply {
            onMotionFrameListener = { effSpeed, smoothedCurve, moving ->
                val showSpeed = if (previewDriveActive && !telemetryMonitor.state.value.isMoving) {
                    effSpeed
                } else {
                    telemetryMonitor.state.value.speedKmh
                }
                updateInicioMotionHud(
                    speedKmh = showSpeed,
                    curvature = smoothedCurve,
                    moving = moving,
                    isPreview = previewDriveActive && !telemetryMonitor.state.value.isMoving,
                )
                updateInicioCarMotion(smoothedCurve)
            }
        }
        inicioRoadCard.addView(inicioRoadView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Selected vehicle centered cleanly on the perspective lane (zero surrounding traffic cars)
        val initialPaint = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context))
        inicioCar3dView = Car3DStageView(context).apply {
            paintColor = initialPaint
            lightsOn = true
            drivingChaseMode = true
            isClickable = false
            isFocusable = false
        }
        inicioOfficial360View = GeelyOfficial360View(context).apply {
            paintColor = initialPaint
            chaseDriveMode = true
            showBadge = false
            visibility = View.GONE
        }
        inicioCarImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        val carSlot = FrameLayout(context)
        carSlot.addView(inicioCar3dView, FrameLayout.LayoutParams(dp(230), dp(148), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        carSlot.addView(inicioOfficial360View, FrameLayout.LayoutParams(dp(256), dp(164), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        carSlot.addView(inicioCarImage, FrameLayout.LayoutParams(dp(226), dp(144), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        inicioRoadCard.addView(
            carSlot,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                bottomMargin = dp(38)
            },
        )

        // Top HUD Strip: Large Speed + Motion Status + Vehicle Model Pill
        val topHud = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }
        val speedCluster = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val speedNumRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        inicioSpeedValue = TextView(context).apply {
            text = "--"
            textSize = 40f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
        }
        inicioSpeedUnit = TextView(context).apply {
            text = context.getString(R.string.cockpit_speed_unit_kmh)
            textSize = 12f
            typeface = jakartaTypeface
        }
        speedNumRow.addView(inicioSpeedValue)
        speedNumRow.addView(inicioSpeedUnit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(5)
            bottomMargin = dp(5)
        })

        val badgeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        inicioMotionBadge = TextView(context).apply {
            text = context.getString(R.string.cockpit_road_parked)
            textSize = 11f
            typeface = outfitTypeface
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        inicioPreviewBadge = TextView(context).apply {
            text = context.getString(R.string.cockpit_road_preview_badge)
            textSize = 10f
            typeface = outfitTypeface
            setPadding(dp(7), dp(3), dp(7), dp(3))
            visibility = View.GONE
        }
        badgeRow.addView(inicioMotionBadge)
        badgeRow.addView(inicioPreviewBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(6)
        })

        speedCluster.addView(speedNumRow)
        speedCluster.addView(badgeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })

        inicioCarModelChip = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minHeight = dp(38)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { openModelPicker() }
        }

        topHud.addView(speedCluster, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topHud.addView(inicioCarModelChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        inicioRoadCard.addView(topHud, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // Bottom-left Preview Drive / Stop Preview Pill
        inicioPreviewBtn = TextView(context).apply {
            text = context.getString(R.string.cockpit_preview_drive)
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { toggleDrivePreview() }
        }
        inicioRoadCard.addView(
            inicioPreviewBtn,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                leftMargin = dp(14)
                bottomMargin = dp(12)
            },
        )

        return inicioRoadCard
    }

    private fun buildInicioRightQuickStack(): LinearLayout {
        val stack = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // 1. Compact Time & Weather Bento Strip (dense, clear, zero empty vertical void)
        inicioSummaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarWeatherRepository.refreshIfNeeded(context, force = true)
                refreshDynamicValues()
            }
        }
        val clockCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        inicioClockView = TextView(context).apply {
            text = "--:--"
            textSize = 30f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
        }
        inicioDateView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        clockCol.addView(inicioClockView)
        clockCol.addView(inicioDateView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })

        val weatherCluster = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        inicioWeatherEmblem = WeatherEmblemView(context)
        val weatherTextCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        inicioWeatherTemp = TextView(context).apply {
            text = "--°"
            textSize = 22f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
        }
        inicioWeatherDesc = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        weatherTextCol.addView(inicioWeatherTemp)
        weatherTextCol.addView(inicioWeatherDesc)

        weatherCluster.addView(inicioWeatherEmblem, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(8) })
        weatherCluster.addView(weatherTextCol)

        inicioSummaryCard.addView(clockCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        inicioSummaryCard.addView(weatherCluster)

        // 2. Compact Media + BT Audio Quick Control Card
        inicioMediaCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val mediaTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mediaTitles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        inicioMediaTitle = TextView(context).apply {
            textSize = 14f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        inicioMediaArtist = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaTitles.addView(inicioMediaTitle)
        mediaTitles.addView(inicioMediaArtist)

        inicioEqualizer = EqualizerBarsView(context)
        mediaTop.addView(mediaTitles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        mediaTop.addView(inicioEqualizer, LinearLayout.LayoutParams(dp(26), dp(20)))

        val mediaBtns = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        inicioPrevBtn = transportBtn("⏮") { CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        inicioPlayPauseBtn = transportBtn("⏯") {
            if (!CarMediaBridge.sendWebCommand(WebMediaCommand.PLAY_PAUSE)) {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            }
        }
        inicioNextBtn = transportBtn("⏭") { CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT) }
        mediaBtns.addView(inicioPrevBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        mediaBtns.addView(inicioPlayPauseBtn, LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { rightMargin = dp(6) })
        mediaBtns.addView(inicioNextBtn, LinearLayout.LayoutParams(0, dp(48), 1f))

        inicioBtPill = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minHeight = dp(38)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshDynamicValues()
            }
        }

        inicioMediaCard.addView(mediaTop)
        inicioMediaCard.addView(mediaBtns, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        })
        inicioMediaCard.addView(inicioBtPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 3. Prominent Open Android Auto CTA
        inicioOpenAaBtn = TextView(context).apply {
            text = context.getString(R.string.cockpit_open_aa_cta)
            textSize = 15f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minHeight = dp(52)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpenAa() }
        }

        stack.addView(inicioSummaryCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        stack.addView(inicioMediaCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(10) })
        stack.addView(inicioOpenAaBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return stack
    }

    private fun toggleDrivePreview() {
        previewDriveActive = !previewDriveActive
        inicioRoadView.previewEnabled = previewDriveActive
        applyPreviewButtonStyle()
        if (!previewDriveActive) {
            val t = telemetryMonitor.state.value
            updateInicioMotionHud(t.speedKmh, t.turnCurvature, t.isMoving, isPreview = false)
            updateInicioCarMotion(t.turnCurvature)
        }
    }

    private fun updateInicioCarMotion(curvature: Float) {
        val clamped = curvature.coerceIn(-1f, 1f)
        inicioCar3dView.updateDrivingTurn(clamped)
        inicioOfficial360View.updateDrivingTurn(clamped)
        inicioCarImage.translationX = clamped * dp(10).toFloat()
        inicioCarImage.rotationY = clamped * 8f
    }

    private fun updateInicioMotionHud(
        speedKmh: Int?,
        curvature: Float,
        moving: Boolean,
        isPreview: Boolean,
    ) {
        val speedUnit = AppSettings.speedUnit(context)
        val convertedSpeed = speedKmh?.let { kmh ->
            if (speedUnit == AppSettings.SpeedUnit.MPH) (kmh * 0.621371f).toInt() else kmh
        }
        val unitLabel = context.getString(
            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit_kmh,
        )
        inicioSpeedValue.text = convertedSpeed?.toString() ?: "--"
        inicioSpeedUnit.text = unitLabel

        val curveThresh = 0.14f
        val statusRes = when {
            curvature <= -curveThresh -> R.string.cockpit_road_turning_left
            curvature >= curveThresh -> R.string.cockpit_road_turning_right
            moving -> R.string.cockpit_road_cruising
            else -> R.string.cockpit_road_parked
        }
        inicioMotionBadge.text = context.getString(statusRes)
        inicioPreviewBadge.visibility = if (isPreview) View.VISIBLE else View.GONE
    }

    private fun buildWidgetsPane(portrait: Boolean, ultraWide: Boolean): View {
        val gridColumn = buildBentoGridColumn(compact = portrait)
        val hero = buildHeroCarCard()

        if (portrait) {
            val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
            val stack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            stack.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250)).apply { bottomMargin = dp(10) })
            stack.addView(gridColumn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            scroll.addView(stack)
            return scroll
        }

        val leftWeight = if (ultraWide) 0.56f else 0.54f
        val rightWeight = 1f - leftWeight
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(
                gridColumn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, leftWeight).apply { rightMargin = dp(12) },
            )
            addView(
                hero,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, rightWeight),
            )
        }
    }

    private fun buildBentoGridColumn(compact: Boolean): LinearLayout {
        clockCard = buildClockCard()
        weatherCard = buildWeatherCard()
        musicCard = buildMusicCard()
        driveCard = buildDriveCard()

        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(clockCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.12f).apply { rightMargin = dp(10) })
            addView(weatherCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.88f))
        }
        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(musicCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.12f).apply { rightMargin = dp(10) })
            addView(driveCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.88f))
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val hParam = if (compact) ViewGroup.LayoutParams.WRAP_CONTENT else 0
            addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hParam, if (compact) 0f else 1f).apply {
                bottomMargin = dp(10)
            })
            addView(row2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hParam, if (compact) 0f else 1f))
        }
    }

    private fun buildClockCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        clockTimeView = TextView(context).apply {
            textSize = 38f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
        }
        clockDateView = TextView(context).apply {
            textSize = 13f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        left.addView(clockTimeView)
        left.addView(clockDateView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        analogClockView = AnalogClockView(context)
        card.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        card.addView(analogClockView, LinearLayout.LayoutParams(dp(66), dp(66)))
        return card
    }

    private fun buildWeatherCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarWeatherRepository.refreshIfNeeded(context, force = true)
                refreshDynamicValues()
            }
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weatherEmblemView = WeatherEmblemView(context)
        weatherTempView = TextView(context).apply {
            text = "--°"
            textSize = 30f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
        }
        top.addView(weatherEmblemView, LinearLayout.LayoutParams(dp(46), dp(46)).apply { rightMargin = dp(10) })
        top.addView(weatherTempView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        weatherDescView = TextView(context).apply {
            textSize = 13f
            typeface = jakartaTypeface
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(top)
        card.addView(weatherDescView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        return card
    }

    private fun buildMusicCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        musicTitleView = TextView(context).apply {
            textSize = 15f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        musicArtistView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(musicTitleView)
        textCol.addView(musicArtistView)

        equalizerView = EqualizerBarsView(context)
        top.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        top.addView(equalizerView, LinearLayout.LayoutParams(dp(28), dp(22)))

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        prevBtn = transportBtn("⏮") { CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        playPauseBtn = transportBtn("⏯") {
            if (!CarMediaBridge.sendWebCommand(WebMediaCommand.PLAY_PAUSE)) {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            }
        }
        nextBtn = transportBtn("⏭") { CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT) }

        controls.addView(prevBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(8) })
        controls.addView(playPauseBtn, LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { rightMargin = dp(8) })
        controls.addView(nextBtn, LinearLayout.LayoutParams(0, dp(48), 1f))

        card.addView(top)
        card.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        return card
    }

    private fun buildDriveCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshDynamicValues()
            }
        }
        val speedRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        speedValueView = TextView(context).apply {
            text = "--"
            textSize = 32f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
        }
        speedUnitView = TextView(context).apply {
            text = context.getString(R.string.cockpit_speed_unit_kmh)
            textSize = 12f
            typeface = jakartaTypeface
        }
        speedLimitBadge = TextView(context).apply {
            textSize = 10f
            typeface = outfitTypeface
            visibility = View.GONE
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        speedRow.addView(speedValueView)
        speedRow.addView(speedUnitView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(4)
            bottomMargin = dp(4)
        })
        speedRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        speedRow.addView(speedLimitBadge)

        linkStateView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        btAudioPill = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(40)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        card.addView(speedRow)
        card.addView(linkStateView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        card.addView(btAudioPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        return card
    }

    private fun buildHeroCarCard(): FrameLayout {
        heroCard = FrameLayout(context).apply {
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        heroBackdrop = CockpitBackdropView(context)
        heroCard.addView(heroBackdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val overlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }

        // Top row: Studio badge + clickable vehicle model label (removed duplicated theme bar)
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroStudioBadge = TextView(context).apply {
            text = "360° STUDIO"
            textSize = 10f
            typeface = outfitTypeface
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        heroCarTitle = TextView(context).apply {
            textSize = 13f
            typeface = outfitTypeface
            minimumHeight = dp(40)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isClickable = true
            isFocusable = true
            setOnClickListener { openModelPicker() }
        }
        topRow.addView(heroStudioBadge)
        topRow.addView(heroCarTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })

        val stageFrame = FrameLayout(context)
        val initialPaint = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context))
        heroCar3dView = Car3DStageView(context).apply {
            paintColor = initialPaint
            lightsOn = true
            visibility = View.GONE
        }
        heroOfficial360View = GeelyOfficial360View(context).apply {
            paintColor = initialPaint
            visibility = View.GONE
        }
        heroLoadingContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        heroLoadingSpinner = ProgressBar(context).apply { isIndeterminate = true }
        heroLoadingLabel = TextView(context).apply {
            text = context.getString(R.string.car_360_official_btn)
            textSize = 11f
            typeface = jakartaTypeface
            gravity = Gravity.CENTER
        }
        heroLoadingContainer.addView(heroLoadingSpinner, LinearLayout.LayoutParams(dp(40), dp(40)))
        heroLoadingContainer.addView(
            heroLoadingLabel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) },
        )
        heroCarImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        stageFrame.addView(heroCar3dView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stageFrame.addView(heroOfficial360View, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stageFrame.addView(heroLoadingContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stageFrame.addView(heroCarImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val colorSection = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val swatchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val swatchScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        paintSwatchViews.clear()
        for (paint in CarPaintColor.entries) {
            val outer = FrameLayout(context).apply {
                minimumWidth = dp(38)
                minimumHeight = dp(38)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                contentDescription = context.getString(paint.labelRes)
                isClickable = true
                isFocusable = true
                setOnClickListener { selectPaintFromCar(paint) }
            }
            val dot = View(context)
            outer.addView(dot, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            paintSwatchViews[paint] = outer to dot
            swatchRow.addView(outer, LinearLayout.LayoutParams(dp(38), dp(38)))
        }
        swatchScroll.addView(swatchRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        heroColorNameView = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
        }
        colorSection.addView(swatchScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        colorSection.addView(heroColorNameView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })

        heroOpenAaBtn = TextView(context).apply {
            text = context.getString(R.string.cockpit_open_aa_cta)
            textSize = 15f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpenAa() }
        }

        overlay.addView(topRow)
        overlay.addView(stageFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(4)
            bottomMargin = dp(4)
        })
        overlay.addView(colorSection, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })
        overlay.addView(heroOpenAaBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        heroCard.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return heroCard
    }

    private fun selectPaintFromCar(paint: CarPaintColor) {
        AppSettings.setCarPaintColorKey(context, paint.key)
        val activeProfile = AppSettings.activeCarProfile(context)
        val conn = ConnectionStateHolder.snapshot
        val visual = CarImageStore.resolve(context, activeProfile, conn)
        if (visual.hasCustomPhoto) {
            CarImageStore.saveSelection(context, activeProfile, ResolvedCarVisual.MODE_AUTO)
        }
        heroCar3dView.paintColor = paint
        heroOfficial360View.paintColor = paint
        inicioCar3dView.paintColor = paint
        inicioOfficial360View.paintColor = paint
        if (AppSettings.preferOfficialGeely360(context)) {
            heroOfficial360View.requestActiveGallery()
        }
        updatePaintSwatches(paint)
        updateHeroStageVisibility()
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
        modelPickerCard.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })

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
        styleSegmentChip(modelPickerCloseBtn, selected = false)

        val currentKey = AppSettings.geelyModelKey(context)
        for ((key, btn) in modelPickerButtons) {
            val isSelected = key.equals(currentKey, ignoreCase = true)
            styleSegmentChip(btn, selected = isSelected)
        }
    }

    private fun updateHeroStageVisibility(visualOverride: ResolvedCarVisual? = null) {
        val visual = visualOverride ?: CarImageStore.resolve(
            context,
            AppSettings.activeCarProfile(context),
            ConnectionStateHolder.snapshot,
        )
        val preferOfficial = AppSettings.preferOfficialGeely360(context)
        val expectedKey = Geely360Repository.galleryKey(heroOfficial360View.model, heroOfficial360View.paintColor)
        val repoState = Geely360Repository.state.value
        val isOfficialLoading = preferOfficial && (
            repoState.key != expectedKey ||
                repoState.status == Geely360Status.IDLE ||
                repoState.status == Geely360Status.LOADING
            )
        val loadedCustom = cachedCustomBitmap
        val hasHeroOfficialFrame = preferOfficial && heroOfficial360View.currentFrameBitmap() != null
        val hasInicioOfficialFrame = preferOfficial && inicioOfficial360View.currentFrameBitmap() != null

        if (visual.hasCustomPhoto && loadedCustom != null) {
            heroCarImage.setImageBitmap(loadedCustom)
            heroCarImage.visibility = View.VISIBLE
            heroOfficial360View.visibility = View.GONE
            heroLoadingContainer.visibility = View.GONE
            heroCar3dView.visibility = View.GONE

            inicioCarImage.setImageBitmap(loadedCustom)
            inicioCarImage.visibility = View.VISIBLE
            inicioOfficial360View.visibility = View.GONE
            inicioCar3dView.visibility = View.GONE
        } else {
            // Widgets Studio Hero
            if (hasHeroOfficialFrame) {
                heroCarImage.visibility = View.GONE
                heroOfficial360View.visibility = View.VISIBLE
                heroLoadingContainer.visibility = View.GONE
                heroCar3dView.visibility = View.GONE
            } else if (isOfficialLoading) {
                heroCarImage.visibility = View.GONE
                heroOfficial360View.visibility = View.GONE
                heroLoadingContainer.visibility = View.VISIBLE
                heroCar3dView.visibility = View.GONE
            } else {
                heroCarImage.visibility = View.GONE
                heroOfficial360View.visibility = View.GONE
                heroLoadingContainer.visibility = View.GONE
                heroCar3dView.visibility = View.VISIBLE
            }

            // Inicio Road Stage: show selected Geely official vehicle on the road whenever available
            if (hasInicioOfficialFrame) {
                inicioCarImage.visibility = View.GONE
                inicioOfficial360View.visibility = View.VISIBLE
                inicioCar3dView.visibility = View.GONE
            } else {
                inicioCarImage.visibility = View.GONE
                inicioOfficial360View.visibility = View.GONE
                inicioCar3dView.visibility = View.VISIBLE
            }
        }
    }

    private fun switchTab(tab: CockpitTab) {
        closeModelPicker()
        if (activeTab == tab) return
        activeTab = tab
        applyActiveTab()
    }

    private fun applyActiveTab() {
        inicioPane.visibility = if (activeTab == CockpitTab.INICIO) View.VISIBLE else View.GONE
        widgetsPane.visibility = if (activeTab == CockpitTab.WIDGETS) View.VISIBLE else View.GONE
        appsPane.rootView.visibility = if (activeTab == CockpitTab.APPS) View.VISIBLE else View.GONE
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

        themeBtn.background = palette.glassCardDrawable(dp(14).toFloat(), elevated = true)
        themeBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        themeBtnText.setTextColor(palette.textPrimary)
        themeBtnText.text = context.getString(palette.theme.labelRes)

        tabSegmentContainer.background = null
        applyTabChipStyles()

        // Inicio Pane
        inicioRoadCard.background = GradientDrawable().apply {
            setColor(palette.cardSurface)
            setStroke(2, palette.cardBorder)
            cornerRadius = dp(24).toFloat()
        }
        inicioRoadView.palette = palette
        inicioSpeedValue.setTextColor(palette.textPrimary)
        inicioSpeedUnit.setTextColor(palette.textSecondary)
        inicioMotionBadge.setTextColor(palette.accent)
        inicioMotionBadge.background = GradientDrawable().apply {
            setColor(palette.accentSoft)
            setStroke(1, palette.accent)
            cornerRadius = dp(10).toFloat()
        }
        inicioPreviewBadge.setTextColor(palette.ctaText)
        inicioPreviewBadge.background = GradientDrawable().apply {
            setColor(palette.warning)
            cornerRadius = dp(8).toFloat()
        }
        inicioCarModelChip.setTextColor(palette.textPrimary)
        inicioCarModelChip.background = palette.glassCardDrawable(dp(14).toFloat(), elevated = true)
        applyPreviewButtonStyle()

        inicioSummaryCard.background = palette.glassCardDrawable(dp(22).toFloat())
        inicioClockView.setTextColor(palette.textPrimary)
        inicioDateView.setTextColor(palette.textSecondary)
        inicioWeatherEmblem.palette = palette
        inicioWeatherTemp.setTextColor(palette.textPrimary)
        inicioWeatherDesc.setTextColor(palette.textSecondary)

        inicioMediaCard.background = palette.glassCardDrawable(dp(22).toFloat())
        inicioMediaTitle.setTextColor(palette.textPrimary)
        inicioMediaArtist.setTextColor(palette.textSecondary)
        inicioEqualizer.palette = palette
        styleTransportBtn(inicioPrevBtn, highlighted = false)
        styleTransportBtn(inicioPlayPauseBtn, highlighted = true)
        styleTransportBtn(inicioNextBtn, highlighted = false)

        inicioOpenAaBtn.background = GradientDrawable().apply {
            setColor(palette.ctaBg)
            cornerRadius = dp(18).toFloat()
        }
        inicioOpenAaBtn.setTextColor(palette.ctaText)

        // Widgets Bento Cards
        clockCard.background = palette.glassCardDrawable(dp(22).toFloat())
        clockTimeView.setTextColor(palette.textPrimary)
        clockDateView.setTextColor(palette.textSecondary)
        analogClockView.palette = palette

        weatherCard.background = palette.glassCardDrawable(dp(22).toFloat())
        weatherEmblemView.palette = palette
        weatherTempView.setTextColor(palette.textPrimary)
        weatherDescView.setTextColor(palette.textSecondary)

        musicCard.background = palette.glassCardDrawable(dp(22).toFloat())
        musicTitleView.setTextColor(palette.textPrimary)
        musicArtistView.setTextColor(palette.textSecondary)
        equalizerView.palette = palette
        styleTransportBtn(prevBtn, highlighted = false)
        styleTransportBtn(playPauseBtn, highlighted = true)
        styleTransportBtn(nextBtn, highlighted = false)

        driveCard.background = palette.glassCardDrawable(dp(22).toFloat())
        speedUnitView.setTextColor(palette.textSecondary)
        linkStateView.setTextColor(palette.textSecondary)

        // Hero Car Studio
        heroCard.background = GradientDrawable().apply {
            setColor(palette.cardSurface)
            setStroke(2, palette.cardBorder)
            cornerRadius = dp(24).toFloat()
        }
        heroBackdrop.palette = palette
        heroStudioBadge.setTextColor(palette.accent)
        heroStudioBadge.background = GradientDrawable().apply {
            setColor(palette.accentSoft)
            setStroke(1, palette.accent)
            cornerRadius = dp(10).toFloat()
        }
        heroCarTitle.setTextColor(palette.textPrimary)
        heroLoadingSpinner.indeterminateTintList = ColorStateList.valueOf(palette.accent)
        heroLoadingLabel.setTextColor(palette.textSecondary)
        heroColorNameView.setTextColor(palette.textPrimary)
        updatePaintSwatches(CarPaintColor.fromKey(AppSettings.carPaintColorKey(context)))

        heroOpenAaBtn.background = GradientDrawable().apply {
            setColor(palette.ctaBg)
            cornerRadius = dp(16).toFloat()
        }
        heroOpenAaBtn.setTextColor(palette.ctaText)

        appsPane.applyPalette(palette)
        applyModelPickerStyles()
    }

    private fun applyPreviewButtonStyle() {
        inicioPreviewBtn.text = context.getString(
            if (previewDriveActive) R.string.cockpit_preview_stop else R.string.cockpit_preview_drive,
        )
        inicioPreviewBtn.background = GradientDrawable().apply {
            setColor(if (previewDriveActive) palette.accent else palette.cardElevated)
            setStroke(2, if (previewDriveActive) palette.accent else palette.cardBorder)
            cornerRadius = dp(14).toFloat()
        }
        inicioPreviewBtn.setTextColor(if (previewDriveActive) palette.ctaText else palette.textPrimary)
    }

    private fun updatePaintSwatches(selected: CarPaintColor) {
        heroColorNameView.text = context.getString(selected.labelRes)
        for ((paint, pair) in paintSwatchViews) {
            val (outer, dot) = pair
            val isSelected = paint == selected
            outer.background = if (isSelected) {
                val ringColor = if (paint == CarPaintColor.BLACK || paint == CarPaintColor.DARK_BLUE) {
                    palette.accent
                } else {
                    paint.argb
                }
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

    private fun applyTabChipStyles() {
        styleSegmentChip(tabInicioBtn, selected = activeTab == CockpitTab.INICIO)
        styleSegmentChip(tabWidgetsBtn, selected = activeTab == CockpitTab.WIDGETS)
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

    private fun styleTransportBtn(btn: TextView, highlighted: Boolean) {
        btn.background = GradientDrawable().apply {
            setColor(if (highlighted) palette.accentSoft else palette.cardElevated)
            setStroke(2, if (highlighted) palette.accent else palette.cardBorder)
            cornerRadius = dp(14).toFloat()
        }
        btn.setTextColor(if (highlighted) palette.accent else palette.textPrimary)
    }

    fun refreshDynamicValues() {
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
        val preferOfficial = AppSettings.preferOfficialGeely360(context)
        val activeModel = GeelyOfficialModel.resolve(visual.detected, AppSettings.geelyModelKey(context))
        val activePaint = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context))
        val activeStyle = if (preferOfficial && !visual.hasCustomPhoto) activeModel.preferredBodyStyle else visual.style
        val modelDisplay = if (preferOfficial && !visual.hasCustomPhoto) activeModel.displayName else carLabel

        carHeaderTitle.text = carLabel
        carHeaderLink.text = if (connected && fps > 0) "$linkKind · $fps fps" else linkKind
        heroCarTitle.text = "$modelDisplay ▾"
        inicioCarModelChip.text = "$modelDisplay · ${context.getString(activePaint.labelRes)} ▾"

        heroCar3dView.style = activeStyle
        heroCar3dView.paintColor = activePaint
        inicioCar3dView.style = activeStyle
        inicioCar3dView.paintColor = activePaint

        heroOfficial360View.model = activeModel
        heroOfficial360View.paintColor = activePaint
        inicioOfficial360View.model = activeModel
        inicioOfficial360View.paintColor = activePaint
        if (preferOfficial && !visual.hasCustomPhoto) {
            heroOfficial360View.requestActiveGallery()
        }
        updatePaintSwatches(activePaint)

        val customPath = visual.customImagePath
        if (customPath != cachedCustomPath) {
            cachedCustomPath = customPath
            cachedCustomBitmap = customPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
        }
        updateHeroStageVisibility(visual)

        // Clock (both Inicio & Widgets)
        val clockStr = telemetry.clockText.ifBlank { "--:--" }
        clockTimeView.text = clockStr
        clockDateView.text = telemetry.dateText
        inicioClockView.text = clockStr
        inicioDateView.text = telemetry.dateText

        // Weather (both Inicio & Widgets)
        val speedUnit = AppSettings.speedUnit(context)
        val weather = CarWeatherRepository.state.value
        val tempText = weather.formatTemperature(speedUnit) ?: "--°"
        val descText = when {
            weather.isLoading && weather.temperatureCelsius == null -> context.getString(R.string.cockpit_weather_loading)
            weather.condition != null -> context.getString(weather.condition.labelRes)
            else -> context.getString(R.string.cockpit_weather_unavailable)
        }
        weatherEmblemView.condition = weather.condition
        weatherTempView.text = tempText
        weatherDescView.text = descText
        inicioWeatherEmblem.condition = weather.condition
        inicioWeatherTemp.text = tempText
        inicioWeatherDesc.text = descText

        // Music + Equalizer (both Inicio & Widgets)
        val mediaMeta = CarMediaSessionStore.state.value
        val bridgeMedia = CarMediaBridge.state.value
        val hasNotifAccess = CarMediaListenerService.hasNotificationAccess(context)
        val isPlaying = bridgeMedia.webPlaying || mediaMeta.isPlaying || CarAudioRouter.isSystemMusicActive(context)
        equalizerView.isPlaying = isPlaying
        inicioEqualizer.isPlaying = isPlaying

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
        val playSymbol = if (isPlaying) "⏸" else "▶"

        musicTitleView.text = trackTitle
        musicArtistView.text = trackArtist
        playPauseBtn.text = playSymbol
        inicioMediaTitle.text = trackTitle
        inicioMediaArtist.text = trackArtist
        inicioPlayPauseBtn.text = playSymbol

        // Speed + Link + BT Audio
        val convertedSpeed = telemetry.speedKmh?.let { kmh ->
            if (speedUnit == AppSettings.SpeedUnit.MPH) (kmh * 0.621371f).toInt() else kmh
        }
        val unitLabel = context.getString(
            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit_kmh,
        )
        val speedLimit = AppSettings.speedAlertLimit(context)
        val overLimit = convertedSpeed != null && speedLimit > 0 && convertedSpeed > speedLimit
        speedValueView.text = convertedSpeed?.toString() ?: "--"
        speedValueView.setTextColor(if (overLimit) palette.danger else palette.textPrimary)
        speedUnitView.text = unitLabel

        if (!previewDriveActive) {
            updateInicioMotionHud(telemetry.speedKmh, telemetry.turnCurvature, telemetry.isMoving, isPreview = false)
        }

        if (overLimit) {
            speedLimitBadge.visibility = View.VISIBLE
            speedLimitBadge.text = context.getString(R.string.cockpit_speed_limit_over, speedLimit, unitLabel)
            speedLimitBadge.setTextColor(palette.ctaText)
            speedLimitBadge.background = GradientDrawable().apply {
                setColor(palette.danger)
                cornerRadius = dp(8).toFloat()
            }
        } else {
            speedLimitBadge.visibility = View.GONE
        }

        linkStateView.text = if (connected && fps > 0) "$linkKind · $fps fps" else linkKind

        val btActive = audio.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
            audio.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
        val btLabel = if (btActive) {
            "BT · ${(audio.bluetoothDeviceName ?: "Auto").take(14)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        val btTint = if (btActive) palette.success else palette.warning
        val btBg = GradientDrawable().apply {
            setColor(palette.cardElevated)
            setStroke(2, btTint)
            cornerRadius = dp(12).toFloat()
        }
        btAudioPill.text = btLabel
        btAudioPill.setTextColor(btTint)
        btAudioPill.background = btBg

        inicioBtPill.text = btLabel
        inicioBtPill.setTextColor(btTint)
        inicioBtPill.background = GradientDrawable().apply {
            setColor(palette.cardElevated)
            setStroke(2, btTint)
            cornerRadius = dp(12).toFloat()
        }
    }

    private fun buildVoiceBannerCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
            elevation = dp(10).toFloat()
            visibility = View.GONE
        }

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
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

    private fun triggerVoiceFromCar() {
        VoiceSessionHost.toggleFromCar(context)
    }

    private fun transportBtn(symbol: String, onClick: () -> Unit) = TextView(context).apply {
        text = symbol
        textSize = 15f
        typeface = outfitTypeface
        gravity = Gravity.CENTER
        minHeight = dp(48)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    override fun dismiss() {
        main.removeCallbacks(refreshTick)
        presentationScope.cancel()
        telemetryMonitor.stop()
        appsPane.destroy()
        super.dismiss()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
