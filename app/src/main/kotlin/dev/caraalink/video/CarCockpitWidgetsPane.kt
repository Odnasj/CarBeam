package dev.caraalink.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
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
import dev.caraalink.cockpit.CockpitTelemetryState
import dev.caraalink.cockpit.SpeedSource
import dev.caraalink.cockpit.WeatherCondition
import dev.caraalink.media.CarMediaSessionStore
import dev.caraalink.media.NowPlayingMetadata
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitElementSize
import dev.caraalink.settings.CockpitLayoutPrefs
import dev.caraalink.settings.CockpitWidgetSlot
import dev.caraalink.settings.WidgetsSplitPreset
import dev.caraalink.ui.car3d.Car3DStageView
import dev.caraalink.ui.car3d.CarPaintColor
import dev.caraalink.ui.car3d.GeelyOfficial360View
import kotlin.math.roundToInt

/**
 * Modular car-display `Widgets` pane:
 * - Left 2x2 Bento cards (Clock + Analog dial, Weather, Music w/ album art, progress bar & vector transport buttons,
 *   Speed + ECU/GPS link + Speed-limit warning + BT Audio toggle)
 * - Right Hero 360° Vehicle Studio with Geely official 360° frames, spinner during load, and
 *   paint finish selector.
 * - Direct visual size & split editor (`setEditMode`) synced live with the phone app.
 */
class CarCockpitWidgetsPane(
    private val context: Context,
    private val portrait: Boolean,
    @Suppress("unused") private val ultraWide: Boolean,
    private val onOpenModelPicker: () -> Unit,
    private val onRefreshWeather: () -> Unit,
    private val onToggleAudioRoute: () -> Unit,
    private val onSelectPaint: (CarPaintColor) -> Unit,
    private val onOpenAa: () -> Unit,
    private val onExitEditMode: () -> Unit = {},
) {
    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private var palette: CockpitPalette = CockpitThemes.resolvePalette(context)
    private var layoutPrefs: CockpitLayoutPrefs = CockpitLayoutPrefs.load(context)
    private var editMode = false

    val rootView: FrameLayout
    lateinit var heroCar3dView: Car3DStageView
    lateinit var heroOfficial360View: GeelyOfficial360View

    private lateinit var gridColumn: LinearLayout
    private lateinit var row1: LinearLayout
    private lateinit var row2: LinearLayout

    private lateinit var clockCard: LinearLayout
    private lateinit var clockTimeView: TextView
    private lateinit var clockDateView: TextView
    private lateinit var analogClockView: AnalogClockView

    private lateinit var weatherCard: LinearLayout
    private lateinit var weatherEmblemView: WeatherEmblemView
    private lateinit var weatherTempView: TextView
    private lateinit var weatherDescView: TextView

    private lateinit var musicCard: LinearLayout
    private lateinit var musicArtImage: ImageView
    private lateinit var musicTitleView: TextView
    private lateinit var musicArtistView: TextView
    private lateinit var equalizerView: EqualizerBarsView
    private lateinit var musicProgressRow: LinearLayout
    private lateinit var musicProgressBar: ProgressBar
    private lateinit var musicElapsedText: TextView
    private lateinit var musicDurationText: TextView
    private lateinit var prevBtnFrame: FrameLayout
    private lateinit var prevBtnIcon: ImageView
    private lateinit var playPauseBtnFrame: FrameLayout
    private lateinit var playPauseBtnIcon: ImageView
    private lateinit var nextBtnFrame: FrameLayout
    private lateinit var nextBtnIcon: ImageView

    private lateinit var driveCard: LinearLayout
    private lateinit var speedValueView: TextView
    private lateinit var speedUnitView: TextView
    private lateinit var speedSourceBadge: TextView
    private lateinit var speedLimitBadge: TextView
    private lateinit var linkStateView: TextView
    private lateinit var btAudioPill: TextView

    private lateinit var heroCard: FrameLayout
    private lateinit var heroBackdrop: CockpitBackdropView
    private lateinit var heroStudioBadge: TextView
    private lateinit var heroCarTitle: TextView
    private lateinit var heroLoadingContainer: LinearLayout
    private lateinit var heroLoadingSpinner: ProgressBar
    private lateinit var heroLoadingLabel: TextView
    private lateinit var heroCarImage: ImageView
    private lateinit var heroColorNameView: TextView
    private lateinit var heroOpenAaBtn: TextView
    private val paintSwatchViews = LinkedHashMap<CarPaintColor, Pair<FrameLayout, View>>()

    private val slotEditBars = LinkedHashMap<CockpitWidgetSlot, Pair<LinearLayout, Map<CockpitElementSize, TextView>>>()
    private val editorOverlayScroll: HorizontalScrollView
    private val editorBar: LinearLayout
    private val editSplitChip: TextView
    private val editResetChip: TextView
    private val editDoneChip: TextView

    init {
        gridColumn = buildBentoGridColumn(compact = portrait)
        val hero = buildHeroCarCard()

        val mainContent: View = if (portrait) {
            val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
            val stack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            stack.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250)).apply { bottomMargin = dp(10) })
            stack.addView(gridColumn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            scroll.addView(stack)
            scroll
        } else {
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(
                    gridColumn,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, layoutPrefs.widgetsSplit.bentoWeight).apply { rightMargin = dp(12) },
                )
                addView(
                    hero,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, layoutPrefs.widgetsSplit.studioWeight),
                )
            }
        }

        editorBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        editSplitChip = editorActionChip {
            val list = WidgetsSplitPreset.entries
            val next = list[(layoutPrefs.widgetsSplit.ordinal + 1) % list.size]
            updateLayoutPrefs(layoutPrefs.copy(widgetsSplit = next))
        }
        editResetChip = editorActionChip {
            updateLayoutPrefs(
                layoutPrefs.copy(
                    widgetsSplit = WidgetsSplitPreset.BALANCED,
                    clockSize = CockpitElementSize.MEDIUM,
                    weatherSize = CockpitElementSize.MEDIUM,
                    musicSize = CockpitElementSize.MEDIUM,
                    driveSize = CockpitElementSize.MEDIUM,
                ),
            )
        }
        editDoneChip = editorActionChip {
            setEditMode(false)
            onExitEditMode()
        }
        editorBar.addView(editSplitChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        editorBar.addView(editResetChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        editorBar.addView(editDoneChip)

        editorOverlayScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            elevation = dp(10).toFloat()
            addView(editorBar, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        rootView = FrameLayout(context)
        rootView.addView(mainContent, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        rootView.addView(
            editorOverlayScroll,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(10)
            },
        )

        applyLayoutPrefs(layoutPrefs)
    }

    private fun buildBentoGridColumn(compact: Boolean): LinearLayout {
        clockCard = buildClockCard()
        weatherCard = buildWeatherCard()
        musicCard = buildMusicCard()
        driveCard = buildDriveCard()

        val (w1L, w1R) = layoutPrefs.row1CardWeights()
        val (w2L, w2R) = layoutPrefs.row2CardWeights()
        val (r1W, r2W) = layoutPrefs.rowWeights()

        row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(clockCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w1L).apply { rightMargin = dp(10) })
            addView(weatherCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w1R))
        }
        row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(musicCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w2L).apply { rightMargin = dp(10) })
            addView(driveCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w2R))
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val hParam = if (compact) ViewGroup.LayoutParams.WRAP_CONTENT else 0
            addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hParam, if (compact) 0f else r1W).apply {
                bottomMargin = dp(10)
            })
            addView(row2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hParam, if (compact) 0f else r2W))
        }
    }

    private fun buildSlotSizeStrip(slot: CockpitWidgetSlot): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        val chips = LinkedHashMap<CockpitElementSize, TextView>()
        for ((idx, size) in CockpitElementSize.entries.withIndex()) {
            val pill = TextView(context).apply {
                text = size.badge
                textSize = 11f
                typeface = outfitTypeface
                gravity = Gravity.CENTER
                minWidth = dp(40)
                minHeight = dp(36)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    updateLayoutPrefs(layoutPrefs.withWidgetSize(slot, size))
                }
            }
            chips[size] = pill
            bar.addView(
                pill,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) leftMargin = dp(4)
                },
            )
        }
        slotEditBars[slot] = bar to chips
        return bar
    }

    private fun buildClockCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val sizeBar = buildSlotSizeStrip(CockpitWidgetSlot.CLOCK)
        val contentRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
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
        contentRow.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        contentRow.addView(analogClockView, LinearLayout.LayoutParams(dp(66), dp(66)))

        card.addView(sizeBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        card.addView(contentRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return card
    }

    private fun buildWeatherCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (!editMode) onRefreshWeather()
            }
        }
        val sizeBar = buildSlotSizeStrip(CockpitWidgetSlot.WEATHER)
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
        card.addView(sizeBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        card.addView(top)
        card.addView(weatherDescView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        return card
    }

    private fun buildMusicCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val sizeBar = buildSlotSizeStrip(CockpitWidgetSlot.MUSIC)
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        musicArtImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            setImageResource(R.drawable.ic_music_note)
            contentDescription = context.getString(R.string.cockpit_media_art_desc)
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
        top.addView(musicArtImage, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(10) })
        top.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        top.addView(equalizerView, LinearLayout.LayoutParams(dp(28), dp(22)))

        musicProgressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
        }
        musicElapsedText = TextView(context).apply {
            text = "00:00"
            textSize = 10f
            typeface = jakartaTypeface
            maxLines = 1
        }
        musicDurationText = TextView(context).apply {
            text = "00:00"
            textSize = 10f
            typeface = jakartaTypeface
            maxLines = 1
        }
        musicProgressRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(musicElapsedText)
            addView(musicProgressBar, LinearLayout.LayoutParams(0, dp(4), 1f).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
            })
            addView(musicDurationText)
        }

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val (prevF, prevI) = vectorTransportBtn(R.drawable.ic_skip_previous, context.getString(R.string.cockpit_media_prev)) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
        prevBtnFrame = prevF
        prevBtnIcon = prevI

        val (playF, playI) = vectorTransportBtn(R.drawable.ic_play_arrow, context.getString(R.string.cockpit_media_play_pause)) {
            if (!CarMediaBridge.sendWebCommand(WebMediaCommand.PLAY_PAUSE)) {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            }
        }
        playPauseBtnFrame = playF
        playPauseBtnIcon = playI

        val (nextF, nextI) = vectorTransportBtn(R.drawable.ic_skip_next, context.getString(R.string.cockpit_media_next)) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT)
        }
        nextBtnFrame = nextF
        nextBtnIcon = nextI

        controls.addView(prevBtnFrame, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(8) })
        controls.addView(playPauseBtnFrame, LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { rightMargin = dp(8) })
        controls.addView(nextBtnFrame, LinearLayout.LayoutParams(0, dp(48), 1f))

        card.addView(sizeBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        card.addView(top)
        card.addView(musicProgressRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        card.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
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
                if (!editMode) onToggleAudioRoute()
            }
        }
        val sizeBar = buildSlotSizeStrip(CockpitWidgetSlot.DRIVE)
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
        speedSourceBadge = TextView(context).apply {
            textSize = 9f
            typeface = outfitTypeface
            visibility = View.GONE
            setPadding(dp(6), dp(2), dp(6), dp(2))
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
        speedRow.addView(speedSourceBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = dp(4)
            bottomMargin = dp(4)
        })
        speedRow.addView(speedLimitBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(4)
        })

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

        card.addView(sizeBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        card.addView(speedRow)
        card.addView(linkStateView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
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
            setOnClickListener { onOpenModelPicker() }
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
                setOnClickListener { onSelectPaint(paint) }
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

    fun setEditMode(enabled: Boolean) {
        if (editMode == enabled) return
        editMode = enabled
        editorOverlayScroll.visibility = if (enabled) View.VISIBLE else View.GONE
        for ((_, pair) in slotEditBars) {
            pair.first.visibility = if (enabled) View.VISIBLE else View.GONE
        }
        applyPalette(palette)
        refreshEditorStyles()
    }

    fun applyLayoutPrefs(prefs: CockpitLayoutPrefs = CockpitLayoutPrefs.load(context)) {
        layoutPrefs = prefs
        val (w1L, w1R) = prefs.row1CardWeights()
        val (w2L, w2R) = prefs.row2CardWeights()
        val (r1W, r2W) = prefs.rowWeights()

        updateWeight(clockCard, w1L)
        updateWeight(weatherCard, w1R)
        updateWeight(musicCard, w2L)
        updateWeight(driveCard, w2R)

        if (portrait) {
            val heroLp = heroCard.layoutParams as? LinearLayout.LayoutParams
            if (heroLp != null) {
                heroLp.height = when (prefs.widgetsSplit) {
                    WidgetsSplitPreset.COMPACT_BENTO -> dp(270)
                    WidgetsSplitPreset.BALANCED -> dp(245)
                    WidgetsSplitPreset.WIDE_BENTO -> dp(210)
                }
                heroCard.layoutParams = heroLp
            }
        } else {
            updateWeight(gridColumn, prefs.widgetsSplit.bentoWeight)
            updateWeight(heroCard, prefs.widgetsSplit.studioWeight)
            updateWeight(row1, r1W)
            updateWeight(row2, r2W)
        }

        val cScale = prefs.clockSize.scale
        clockTimeView.textSize = 38f * cScale
        clockDateView.textSize = 13f * cScale
        resizeView(analogClockView, (66 * cScale).roundToInt(), (66 * cScale).roundToInt())

        val wScale = prefs.weatherSize.scale
        weatherTempView.textSize = 30f * wScale
        weatherDescView.textSize = 13f * wScale
        resizeView(weatherEmblemView, (46 * wScale).roundToInt(), (46 * wScale).roundToInt())

        val mScale = prefs.musicSize.scale
        musicTitleView.textSize = 15f * mScale
        musicArtistView.textSize = 12f * mScale

        val dScale = prefs.driveSize.scale
        speedValueView.textSize = 32f * dScale
        speedUnitView.textSize = 12f * dScale

        refreshEditorStyles()
    }

    private fun updateLayoutPrefs(updated: CockpitLayoutPrefs) {
        CockpitLayoutPrefs.save(context, updated)
        applyLayoutPrefs(updated)
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    private fun refreshEditorStyles() {
        editSplitChip.text = "${context.getString(R.string.cockpit_layout_bento_split)}: ${layoutPrefs.widgetsSplit.ratioLabel}"
        editResetChip.text = context.getString(R.string.cockpit_edit_reset)
        editDoneChip.text = context.getString(R.string.cockpit_edit_done)
        for ((slot, pair) in slotEditBars) {
            val activeSize = layoutPrefs.sizeOf(slot)
            for ((size, chip) in pair.second) {
                val selected = size == activeSize
                chip.background = GradientDrawable().apply {
                    setColor(if (selected) palette.ctaBg else palette.cardElevated)
                    setStroke(2, if (selected) palette.ctaBg else palette.cardBorder)
                    cornerRadius = dp(10).toFloat()
                }
                chip.setTextColor(if (selected) palette.ctaText else palette.textPrimary)
            }
        }
    }

    private fun updateWeight(view: View, weight: Float) {
        val lp = view.layoutParams as? LinearLayout.LayoutParams ?: return
        if (lp.weight != weight) {
            lp.weight = weight
            view.layoutParams = lp
        }
    }

    private fun resizeView(view: View, widthDp: Int, heightDp: Int) {
        val lp = view.layoutParams as? LinearLayout.LayoutParams ?: return
        val newW = dp(widthDp)
        val newH = dp(heightDp)
        if (lp.width != newW || lp.height != newH) {
            lp.width = newW
            lp.height = newH
            view.layoutParams = lp
        }
    }

    private fun editorActionChip(onClick: () -> Unit): TextView = TextView(context).apply {
        textSize = 12f
        typeface = outfitTypeface
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun applyPalette(newPalette: CockpitPalette) {
        palette = newPalette
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()

        clockCard.background = cardDrawable()
        clockTimeView.setTextColor(palette.textPrimary)
        clockDateView.setTextColor(palette.textSecondary)
        analogClockView.palette = palette

        weatherCard.background = cardDrawable()
        weatherEmblemView.palette = palette
        weatherTempView.setTextColor(palette.textPrimary)
        weatherDescView.setTextColor(palette.textSecondary)

        musicCard.background = cardDrawable()
        musicArtImage.background = GradientDrawable().apply {
            setColor(palette.accentSoft)
            setStroke(1, palette.cardBorder)
            cornerRadius = dp(10).toFloat()
        }
        musicTitleView.setTextColor(palette.textPrimary)
        musicArtistView.setTextColor(palette.textSecondary)
        musicElapsedText.setTextColor(palette.textSecondary)
        musicDurationText.setTextColor(palette.textSecondary)
        musicProgressBar.progressTintList = ColorStateList.valueOf(palette.accent)
        musicProgressBar.progressBackgroundTintList = ColorStateList.valueOf(palette.cardBorder)
        equalizerView.palette = palette
        styleTransportBtn(prevBtnFrame, prevBtnIcon, highlighted = false)
        styleTransportBtn(playPauseBtnFrame, playPauseBtnIcon, highlighted = true)
        styleTransportBtn(nextBtnFrame, nextBtnIcon, highlighted = false)

        driveCard.background = cardDrawable()
        speedUnitView.setTextColor(palette.textSecondary)
        linkStateView.setTextColor(palette.textSecondary)

        heroCard.background = GradientDrawable().apply {
            setColor(palette.cardSurface)
            setStroke(if (editMode) dp(2) else 2, if (editMode) palette.accent else palette.cardBorder)
            cornerRadius = cardRadius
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
            cornerRadius = pillRadius
        }
        heroOpenAaBtn.setTextColor(palette.ctaText)

        editorBar.background = GradientDrawable().apply {
            setColor(palette.headerSurface)
            setStroke(2, palette.accent)
            cornerRadius = cardRadius
        }
        styleEditorChip(editSplitChip, primary = false)
        styleEditorChip(editResetChip, primary = false)
        styleEditorChip(editDoneChip, primary = true)
        refreshEditorStyles()
    }

    private fun cardDrawable(): GradientDrawable = GradientDrawable().apply {
        setColor(palette.cardSurface)
        setStroke(if (editMode) dp(2) else 2, if (editMode) palette.accent else palette.cardBorder)
        cornerRadius = dp(palette.cardCornerDp).toFloat()
    }

    private fun styleEditorChip(view: TextView, primary: Boolean) {
        view.background = GradientDrawable().apply {
            setColor(if (primary) palette.ctaBg else palette.cardElevated)
            setStroke(2, if (primary) palette.ctaBg else palette.cardBorder)
            cornerRadius = dp(palette.pillCornerDp).toFloat()
        }
        view.setTextColor(if (primary) palette.ctaText else palette.textPrimary)
    }

    fun updatePaintSwatches(selected: CarPaintColor) {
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

    fun updateCarVisualStage(
        hasCustomPhoto: Boolean,
        customBitmap: Bitmap?,
        hasOfficialFrame: Boolean,
        isOfficialLoading: Boolean,
    ) {
        if (hasCustomPhoto && customBitmap != null) {
            heroCarImage.setImageBitmap(customBitmap)
            heroCarImage.visibility = View.VISIBLE
            heroOfficial360View.visibility = View.GONE
            heroLoadingContainer.visibility = View.GONE
            heroCar3dView.visibility = View.GONE
        } else if (hasOfficialFrame) {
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

    fun tickAnimations() {
        analogClockView.tick()
        equalizerView.stepAnimation()
    }

    fun refreshDynamicValues(
        telemetry: CockpitTelemetryState,
        modelTitleText: String,
        linkStateText: String,
        tempText: String,
        weatherDescText: String,
        weatherCondition: WeatherCondition?,
        trackTitle: String,
        trackArtist: String,
        isPlaying: Boolean,
        audioTarget: AudioOutputTarget,
        btDeviceName: String?,
        mediaMeta: NowPlayingMetadata = CarMediaSessionStore.state.value,
    ) {
        heroCarTitle.text = modelTitleText
        clockTimeView.text = telemetry.clockText.ifBlank { "--:--" }
        clockDateView.text = telemetry.dateText
        weatherEmblemView.condition = weatherCondition
        weatherTempView.text = tempText
        weatherDescView.text = weatherDescText

        musicTitleView.text = trackTitle
        musicArtistView.text = trackArtist
        val art = mediaMeta.albumArt
        if (art != null) {
            musicArtImage.setImageBitmap(art)
            musicArtImage.imageTintList = null
            musicArtImage.scaleType = ImageView.ScaleType.CENTER_CROP
            musicArtImage.setPadding(0, 0, 0, 0)
        } else {
            musicArtImage.setImageResource(R.drawable.ic_music_note)
            musicArtImage.imageTintList = ColorStateList.valueOf(palette.accent)
            musicArtImage.scaleType = ImageView.ScaleType.FIT_CENTER
            val p = dp(7)
            musicArtImage.setPadding(p, p, p, p)
        }
        if (mediaMeta.durationMs > 0L) {
            musicProgressRow.visibility = View.VISIBLE
            val posMs = mediaMeta.currentPositionMs()
            musicElapsedText.text = NowPlayingMetadata.formatDurationMs(posMs)
            musicDurationText.text = NowPlayingMetadata.formatDurationMs(mediaMeta.durationMs)
            musicProgressBar.progress = (mediaMeta.currentProgressFraction() * 1000f).roundToInt().coerceIn(0, 1000)
        } else {
            musicProgressRow.visibility = View.GONE
        }

        equalizerView.isPlaying = isPlaying
        playPauseBtnIcon.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow)

        val speedUnit = AppSettings.speedUnit(context)
        val convertedSpeed = telemetry.speedKmh?.let { kmh ->
            if (speedUnit == AppSettings.SpeedUnit.MPH) (kmh * 0.621371f).roundToInt() else kmh
        }
        val unitLabel = context.getString(
            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit_kmh,
        )
        val speedLimit = AppSettings.speedAlertLimit(context)
        val overLimit = convertedSpeed != null && speedLimit > 0 && convertedSpeed > speedLimit
        speedValueView.text = convertedSpeed?.toString() ?: "--"
        speedValueView.setTextColor(if (overLimit) palette.danger else palette.textPrimary)
        speedUnitView.text = unitLabel

        if (telemetry.speedSource != SpeedSource.NONE) {
            speedSourceBadge.visibility = View.VISIBLE
            speedSourceBadge.text = context.getString(
                if (telemetry.speedSource == SpeedSource.ECU) R.string.cockpit_source_ecu else R.string.cockpit_source_gps,
            )
            val tint = if (telemetry.speedSource == SpeedSource.ECU) palette.success else palette.textSecondary
            speedSourceBadge.setTextColor(tint)
            speedSourceBadge.background = GradientDrawable().apply {
                setColor(palette.cardElevated)
                setStroke(1, tint)
                cornerRadius = dp(6).toFloat()
            }
        } else {
            speedSourceBadge.visibility = View.GONE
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

        linkStateView.text = linkStateText

        val btActive = audioTarget == AudioOutputTarget.BLUETOOTH_A2DP || audioTarget == AudioOutputTarget.BLUETOOTH_BLE
        val btLabel = if (btActive) {
            "BT · ${(btDeviceName ?: "Auto").take(14)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        val btTint = if (btActive) palette.success else palette.warning
        btAudioPill.text = btLabel
        btAudioPill.setTextColor(btTint)
        btAudioPill.background = GradientDrawable().apply {
            setColor(palette.cardElevated)
            setStroke(2, btTint)
            cornerRadius = dp(palette.pillCornerDp).toFloat()
        }
    }

    private fun vectorTransportBtn(
        iconRes: Int,
        desc: String,
        onClick: () -> Unit,
    ): Pair<FrameLayout, ImageView> {
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = desc
        }
        val frame = FrameLayout(context).apply {
            minimumHeight = dp(48)
            isClickable = true
            isFocusable = true
            contentDescription = desc
            setOnClickListener { onClick() }
            addView(icon, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        return frame to icon
    }

    private fun styleTransportBtn(frame: FrameLayout, icon: ImageView, highlighted: Boolean) {
        frame.background = GradientDrawable().apply {
            setColor(if (highlighted) palette.accentSoft else palette.cardElevated)
            setStroke(2, if (highlighted) palette.accent else palette.cardBorder)
            cornerRadius = dp(palette.pillCornerDp).toFloat()
        }
        icon.imageTintList = ColorStateList.valueOf(if (highlighted) palette.accent else palette.textPrimary)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
