package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import android.graphics.Bitmap
import android.widget.HorizontalScrollView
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
import dev.caraalink.voice.VoiceTriggerBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Modular Bento Car Cockpit rendered on the car's display when Android Auto is minimized/unopened:
 * - Clean top header: cleaned Car Name + Link badge, compact Voice + Theme pills, segmented `Widgets | Apps`
 * - `Widgets` Bento grid (zero battery metric): Clock (Digital + live Canvas Analog), Live Weather,
 *   Music (title/artist + Canvas Equalizer + transport), GPS Speed + Link/FPS + BT Audio toggle,
 *   and Hero Car Showcase with scalable Canvas backdrop, `< Theme >` switcher, and `Open Android Auto` CTA
 * - `Apps` pane: crisp vector-icon app grid and hardened HTTPS embedded player
 */
class CarCockpitPresentation(
    context: Context,
    display: Display,
    private val onOpenAa: () -> Unit,
    private val onOpenWeb: (String) -> Unit,
) : Presentation(context, display) {

    private enum class CockpitTab { WIDGETS, APPS }

    private val main = Handler(Looper.getMainLooper())
    private val presentationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val telemetryMonitor = CockpitTelemetryMonitor(context)
    private var activeTab = CockpitTab.WIDGETS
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
    private lateinit var tabWidgetsBtn: TextView
    private lateinit var tabAppsBtn: TextView

    private lateinit var widgetsPane: View
    private lateinit var appsPane: CarCockpitAppsPane

    // Bento widget cards & live readouts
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

    // Hero Car Card
    private lateinit var heroCard: FrameLayout
    private lateinit var heroBackdrop: CockpitBackdropView
    private lateinit var heroThemeBar: LinearLayout
    private lateinit var heroThemePrevBtn: TextView
    private lateinit var heroThemeNameView: TextView
    private lateinit var heroThemeNextBtn: TextView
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

    private val refreshTick = object : Runnable {
        override fun run() {
            analogClockView.tick()
            equalizerView.stepAnimation()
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
                dp(12 + overscan.top),
                dp(14 + overscan.right),
                dp(12 + overscan.bottom),
            )
        }

        headerBar = buildHeaderBar(compact = metrics.widthPixels < 900)
        rootContainer.addView(
            headerBar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            },
        )

        val contentFrame = FrameLayout(context)
        widgetsPane = buildWidgetsPane(portrait = portrait, ultraWide = ultraWide)
        appsPane = CarCockpitAppsPane(
            context = context,
            columns = if (portrait) 3 else if (ultraWide) 5 else 4,
            onOpenAa = onOpenAa,
            onExpandFullscreen = { url -> onOpenWeb(url) },
            onAudioRouteChanged = { refreshDynamicValues() },
        )

        contentFrame.addView(widgetsPane, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.addView(appsPane.rootView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        rootContainer.addView(contentFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(rootContainer)

        applyActiveTab()
        applyThemePalette()
        refreshDynamicValues()
        presentationScope.launch {
            Geely360Repository.state.collectLatest {
                heroOfficial360View.invalidate()
                updateHeroStageVisibility()
            }
        }
        main.postDelayed(refreshTick, 1_000L)
    }

    private fun buildHeaderBar(compact: Boolean): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(8))
        }

        carHeaderIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_car)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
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
        leftCluster.addView(carHeaderIcon, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(10) })
        leftCluster.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Compact Voice Button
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

        // Compact Theme Button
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
            textSize = 11f
            typeface = outfitTypeface
            maxLines = 1
            visibility = if (compact) View.GONE else View.VISIBLE
        }
        themeBtn.addView(themeBtnIcon, LinearLayout.LayoutParams(dp(18), dp(18)))
        themeBtn.addView(themeBtnText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(5) })

        // Segmented Widgets | Apps Switcher
        tabSegmentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        tabWidgetsBtn = TextView(context).apply {
            text = context.getString(R.string.cockpit_tab_widgets)
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minimumHeight = dp(40)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { switchTab(CockpitTab.WIDGETS) }
        }
        tabAppsBtn = TextView(context).apply {
            text = context.getString(R.string.cockpit_tab_apps)
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minimumHeight = dp(40)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { switchTab(CockpitTab.APPS) }
        }
        tabSegmentContainer.addView(tabWidgetsBtn)
        tabSegmentContainer.addView(tabAppsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(4) })

        bar.addView(leftCluster, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        bar.addView(voiceBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        bar.addView(themeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        bar.addView(tabSegmentContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return bar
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
            setPadding(dp(14), dp(12), dp(12), dp(12))
        }
        val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        clockTimeView = TextView(context).apply {
            textSize = 30f
            typeface = outfitTypeface
            maxLines = 1
        }
        clockDateView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        left.addView(clockTimeView)
        left.addView(clockDateView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })

        analogClockView = AnalogClockView(context)
        card.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        card.addView(analogClockView, LinearLayout.LayoutParams(dp(58), dp(58)))
        return card
    }

    private fun buildWeatherCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
            textSize = 24f
            typeface = outfitTypeface
            maxLines = 1
        }
        top.addView(weatherEmblemView, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(10) })
        top.addView(weatherTempView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        weatherDescView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(top)
        card.addView(weatherDescView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        return card
    }

    private fun buildMusicCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        musicTitleView = TextView(context).apply {
            textSize = 13f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        musicArtistView = TextView(context).apply {
            textSize = 11f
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

        controls.addView(prevBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        controls.addView(playPauseBtn, LinearLayout.LayoutParams(0, dp(48), 1.15f).apply { rightMargin = dp(6) })
        controls.addView(nextBtn, LinearLayout.LayoutParams(0, dp(48), 1f))

        card.addView(top)
        card.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        return card
    }

    private fun buildDriveCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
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
            textSize = 26f
            typeface = outfitTypeface
            maxLines = 1
        }
        speedUnitView = TextView(context).apply {
            text = context.getString(R.string.cockpit_speed_unit_kmh)
            textSize = 11f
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
            bottomMargin = dp(3)
        })
        speedRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        speedRow.addView(speedLimitBadge)

        linkStateView = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        btAudioPill = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(36)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        card.addView(speedRow)
        card.addView(linkStateView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        card.addView(btAudioPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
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

        // Top row: < Theme > selector + clean car label
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroThemeBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        heroThemePrevBtn = TextView(context).apply {
            text = "‹"
            textSize = 16f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minimumWidth = dp(34)
            minimumHeight = dp(34)
            isClickable = true
            isFocusable = true
            setOnClickListener { stepTheme(-1) }
        }
        heroThemeNameView = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            maxLines = 1
            setPadding(dp(4), 0, dp(4), 0)
        }
        heroThemeNextBtn = TextView(context).apply {
            text = "›"
            textSize = 16f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minimumWidth = dp(34)
            minimumHeight = dp(34)
            isClickable = true
            isFocusable = true
            setOnClickListener { stepTheme(1) }
        }
        heroThemeBar.addView(heroThemePrevBtn)
        heroThemeBar.addView(heroThemeNameView)
        heroThemeBar.addView(heroThemeNextBtn)

        heroCarTitle = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            minimumHeight = dp(48)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isClickable = true
            isFocusable = true
            setOnClickListener { cycleGeelyModelFromCar() }
        }
        topRow.addView(heroThemeBar)
        topRow.addView(heroCarTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })

        // Center 360° Car Stage (Geely official 360° WebP sequence by default with 3D model fallback; optional custom photo)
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
        heroLoadingSpinner = ProgressBar(context).apply {
            isIndeterminate = true
        }
        heroLoadingLabel = TextView(context).apply {
            text = context.getString(R.string.car_360_official_btn)
            textSize = 11f
            typeface = jakartaTypeface
            gravity = Gravity.CENTER
        }
        heroLoadingContainer.addView(heroLoadingSpinner, LinearLayout.LayoutParams(dp(40), dp(40)))
        heroLoadingContainer.addView(
            heroLoadingLabel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )
        heroCarImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        stageFrame.addView(heroCar3dView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stageFrame.addView(heroOfficial360View, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stageFrame.addView(heroLoadingContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stageFrame.addView(heroCarImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Geely-style 8 circular color swatches + active color label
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

        // Bottom CTA: Open Android Auto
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
        if (AppSettings.preferOfficialGeely360(context)) {
            heroOfficial360View.requestActiveGallery()
        }
        updatePaintSwatches(paint)
        updateHeroStageVisibility()
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    private fun cycleGeelyModelFromCar() {
        val activeProfile = AppSettings.activeCarProfile(context)
        val conn = ConnectionStateHolder.snapshot
        val visual = CarImageStore.resolve(context, activeProfile, conn)
        if (visual.hasCustomPhoto) return
        if (!AppSettings.preferOfficialGeely360(context)) {
            AppSettings.setPreferOfficialGeely360(context, true)
        } else {
            val keys = listOf("auto") + GeelyOfficialModel.entries.map { it.slug }
            val currentKey = AppSettings.geelyModelKey(context)
            val idx = keys.indexOfFirst { it.equals(currentKey, ignoreCase = true) }
            val nextKey = keys[(idx + 1) % keys.size]
            AppSettings.setGeelyModelKey(context, nextKey)
        }
        refreshDynamicValues()
        CarMediaBridge.notifyDisplayPrefsChanged()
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
        if (visual.hasCustomPhoto && loadedCustom != null) {
            heroCarImage.setImageBitmap(loadedCustom)
            heroCarImage.visibility = View.VISIBLE
            heroOfficial360View.visibility = View.GONE
            heroLoadingContainer.visibility = View.GONE
            heroCar3dView.visibility = View.GONE
        } else if (preferOfficial && heroOfficial360View.currentFrameBitmap() != null) {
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
    }

    private fun switchTab(tab: CockpitTab) {
        if (activeTab == tab) return
        activeTab = tab
        applyActiveTab()
    }

    private fun applyActiveTab() {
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

        voiceBtn.background = palette.glassCardDrawable(dp(14).toFloat())
        voiceBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        voiceBtnText.setTextColor(palette.textPrimary)

        themeBtn.background = palette.glassCardDrawable(dp(14).toFloat())
        themeBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        themeBtnText.setTextColor(palette.textPrimary)
        themeBtnText.text = context.getString(palette.theme.labelRes)

        tabSegmentContainer.background = palette.glassCardDrawable(dp(16).toFloat())
        applyTabChipStyles()

        // Bento Cards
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

        // Hero Car Card
        heroCard.background = GradientDrawable().apply {
            setColor(palette.cardSurface)
            setStroke(2, palette.cardBorder)
            cornerRadius = dp(24).toFloat()
        }
        heroBackdrop.palette = palette
        heroThemeBar.background = palette.glassCardDrawable(dp(16).toFloat(), elevated = true)
        heroThemePrevBtn.setTextColor(palette.accent)
        heroThemeNameView.setTextColor(palette.textPrimary)
        heroThemeNameView.text = context.getString(palette.theme.labelRes)
        heroThemeNextBtn.setTextColor(palette.accent)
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
        val widgetsSelected = activeTab == CockpitTab.WIDGETS
        styleSegmentChip(tabWidgetsBtn, selected = widgetsSelected)
        styleSegmentChip(tabAppsBtn, selected = !widgetsSelected)
    }

    private fun styleSegmentChip(btn: TextView, selected: Boolean) {
        btn.background = GradientDrawable().apply {
            setColor(if (selected) palette.ctaBg else android.graphics.Color.TRANSPARENT)
            cornerRadius = dp(12).toFloat()
        }
        btn.setTextColor(if (selected) palette.ctaText else palette.textSecondary)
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

        // Vehicle Identity & Link Header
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

        carHeaderTitle.text = carLabel
        carHeaderLink.text = if (connected && fps > 0) "$linkKind · $fps fps" else linkKind
        heroCarTitle.text = if (preferOfficial && !visual.hasCustomPhoto) activeModel.displayName else carLabel

        heroCar3dView.style = if (preferOfficial && !visual.hasCustomPhoto) activeModel.preferredBodyStyle else visual.style
        heroCar3dView.paintColor = activePaint
        heroOfficial360View.model = activeModel
        heroOfficial360View.paintColor = activePaint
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

        // Clock
        clockTimeView.text = telemetry.clockText.ifBlank { "--:--" }
        clockDateView.text = telemetry.dateText

        // Weather
        val speedUnit = AppSettings.speedUnit(context)
        val weather = CarWeatherRepository.state.value
        weatherEmblemView.condition = weather.condition
        weatherTempView.text = weather.formatTemperature(speedUnit) ?: "--°"
        weatherDescView.text = when {
            weather.isLoading && weather.temperatureCelsius == null -> context.getString(R.string.cockpit_weather_loading)
            weather.condition != null -> context.getString(weather.condition.labelRes)
            else -> context.getString(R.string.cockpit_weather_unavailable)
        }

        // Music + Equalizer
        val mediaMeta = CarMediaSessionStore.state.value
        val bridgeMedia = CarMediaBridge.state.value
        val hasNotifAccess = CarMediaListenerService.hasNotificationAccess(context)
        val isPlaying = bridgeMedia.webPlaying || mediaMeta.isPlaying || CarAudioRouter.isSystemMusicActive(context)
        equalizerView.isPlaying = isPlaying

        musicTitleView.text = when {
            bridgeMedia.mode == CarDisplay.Mode.MEDIA_WEB && !bridgeMedia.activeWebTitle.isNullOrBlank() ->
                bridgeMedia.activeWebTitle
            !mediaMeta.title.isNullOrBlank() -> mediaMeta.title
            isPlaying -> context.getString(R.string.cockpit_media_playing)
            else -> context.getString(R.string.cockpit_media_ready)
        }
        musicArtistView.text = when {
            !mediaMeta.artist.isNullOrBlank() -> mediaMeta.artist
            !mediaMeta.appName.isNullOrBlank() -> mediaMeta.appName
            !hasNotifAccess && audio.bluetoothConnected ->
                audio.bluetoothDeviceName ?: context.getString(R.string.cockpit_media_subtitle)
            else -> context.getString(R.string.cockpit_media_subtitle)
        }
        playPauseBtn.text = if (isPlaying) "⏸" else "▶"

        // Speed + Link + BT Audio (zero battery metric)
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
        btAudioPill.text = if (btActive) {
            "BT · ${(audio.bluetoothDeviceName ?: "Auto").take(14)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        btAudioPill.setTextColor(if (btActive) palette.success else palette.warning)
        btAudioPill.background = GradientDrawable().apply {
            setColor(palette.cardElevated)
            setStroke(2, if (btActive) palette.success else palette.warning)
            cornerRadius = dp(12).toFloat()
        }
    }

    private fun triggerVoiceFromCar() {
        val handledByApp = VoiceTriggerBus.trigger()
        if (!handledByApp) {
            CarAudioRouter.triggerVoiceAssistant(context)
        }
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
