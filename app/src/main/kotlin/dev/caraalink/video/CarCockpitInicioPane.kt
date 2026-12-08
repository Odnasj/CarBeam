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
import dev.caraalink.media.CarMediaSessionStore
import dev.caraalink.media.NowPlayingMetadata
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitElementSize
import dev.caraalink.settings.CockpitLayoutPrefs
import dev.caraalink.settings.InicioSplitPreset
import dev.caraalink.ui.car3d.Car3DStageView
import dev.caraalink.ui.car3d.CarPaintColor
import dev.caraalink.ui.car3d.GeelyOfficial360View
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Modular car-display `Inicio` pane:
 * - Tesla-inspired perspective highway & curved-lane visualization with rear-chase official Geely car
 * - Live speed HUD with ECU/GPS source indicator, red speed-limit alert, and compact live trip pill
 * - Right stacked quick cards (Time+Weather, album-art Media+Progress+BT Audio, Open Android Auto CTA)
 * - Direct on-car size & split editor (`setEditMode`) synced live with phone customizer
 */
class CarCockpitInicioPane(
    private val context: Context,
    private val portrait: Boolean,
    private val onOpenModelPicker: () -> Unit,
    private val onRefreshWeather: () -> Unit,
    private val onToggleAudioRoute: () -> Unit,
    private val onOpenAa: () -> Unit,
    private val onTogglePreview: (Boolean) -> Unit,
    private val onMotionFrame: (effSpeed: Int, smoothedCurve: Float, moving: Boolean) -> Unit,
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
    val roadView: CarTeslaRoadView
    val car3dView: Car3DStageView
    val official360View: GeelyOfficial360View
    val carImage: ImageView
    private val loadingContainer: LinearLayout
    private val loadingSpinner: ProgressBar

    private val roadCard: FrameLayout
    private val quickStack: LinearLayout
    private val carSlot: FrameLayout
    private val speedValue: TextView
    private val speedUnitView: TextView
    private val speedLimitBadge: TextView
    private val sourceBadge: TextView
    private val motionBadge: TextView
    private val previewBadge: TextView
    private val carModelChip: LinearLayout
    private val carModelLabel: TextView
    private val carModelChevron: ImageView
    private lateinit var previewBtn: LinearLayout
    private lateinit var previewBtnIcon: ImageView
    private lateinit var previewBtnLabel: TextView
    private val tripBadge: TextView

    private val summaryCard: LinearLayout
    private val clockView: TextView
    private val dateView: TextView
    private val weatherEmblem: WeatherEmblemView
    private val weatherTemp: TextView
    private val weatherDesc: TextView

    private val mediaCard: LinearLayout
    private val mediaArtImage: ImageView
    private val mediaTitle: TextView
    private val mediaArtist: TextView
    private val equalizer: EqualizerBarsView
    private val mediaProgressBar: ProgressBar
    private val mediaElapsedText: TextView
    private val mediaDurationText: TextView
    private val mediaProgressRow: LinearLayout
    private val prevBtnFrame: FrameLayout
    private val prevBtnIcon: ImageView
    private val playPauseBtnFrame: FrameLayout
    private val playPauseBtnIcon: ImageView
    private val nextBtnFrame: FrameLayout
    private val nextBtnIcon: ImageView
    private lateinit var btPill: LinearLayout
    private lateinit var btPillIcon: ImageView
    private lateinit var btPillLabel: TextView
    private val openAaBtn: LinearLayout
    private val openAaLabel: TextView

    // Direct visual layout editor bar
    private val editorOverlayScroll: HorizontalScrollView
    private val editorBar: LinearLayout
    private val editSplitChip: TextView
    private val editCarSizeChip: TextView
    private val editHudSizeChip: TextView
    private val editResetChip: TextView
    private val editDoneChip: TextView

    private var previewActive = false

    init {
        roadCard = FrameLayout(context).apply {
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 3)
        }

        roadView = CarTeslaRoadView(context).apply {
            onMotionFrameListener = { effSpeed, smoothedCurve, moving ->
                onMotionFrame(effSpeed, smoothedCurve, moving)
            }
        }
        roadCard.addView(roadView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val initialPaint = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context))
        car3dView = Car3DStageView(context).apply {
            paintColor = initialPaint
            lightsOn = true
            drivingChaseMode = true
            isClickable = false
            isFocusable = false
            visibility = View.GONE
        }
        official360View = GeelyOfficial360View(context).apply {
            paintColor = initialPaint
            chaseDriveMode = true
            showBadge = false
            visibility = View.GONE
        }
        carImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        loadingContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        loadingSpinner = ProgressBar(context).apply { isIndeterminate = true }
        loadingContainer.addView(loadingSpinner, LinearLayout.LayoutParams(dp(40), dp(40)))

        carSlot = FrameLayout(context)
        carSlot.addView(car3dView, FrameLayout.LayoutParams(dp(230), dp(148), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        carSlot.addView(official360View, FrameLayout.LayoutParams(dp(256), dp(164), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        carSlot.addView(carImage, FrameLayout.LayoutParams(dp(226), dp(144), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        carSlot.addView(loadingContainer, FrameLayout.LayoutParams(dp(230), dp(148), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        roadCard.addView(
            carSlot,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                bottomMargin = dp(38)
            },
        )

        // Top HUD Strip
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
        speedValue = TextView(context).apply {
            text = "--"
            textSize = 40f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
            CockpitUiToolkit.makeTabular(this)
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
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }
        speedNumRow.addView(speedValue)
        speedNumRow.addView(speedUnitView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(5)
            bottomMargin = dp(5)
        })
        speedNumRow.addView(speedLimitBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(8)
            bottomMargin = dp(6)
        })

        val badgeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        motionBadge = TextView(context).apply {
            text = context.getString(R.string.cockpit_road_parked)
            textSize = 11f
            typeface = outfitTypeface
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        sourceBadge = TextView(context).apply {
            textSize = 10f
            typeface = outfitTypeface
            setPadding(dp(7), dp(3), dp(7), dp(3))
            visibility = View.GONE
        }
        previewBadge = TextView(context).apply {
            text = context.getString(R.string.cockpit_road_preview_badge)
            textSize = 10f
            typeface = outfitTypeface
            setPadding(dp(7), dp(3), dp(7), dp(3))
            visibility = View.GONE
        }
        badgeRow.addView(motionBadge)
        badgeRow.addView(sourceBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(6)
        })
        badgeRow.addView(previewBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(6)
        })

        speedCluster.addView(speedNumRow)
        speedCluster.addView(badgeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })

        carModelLabel = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        carModelChevron = ImageView(context).apply {
            setImageResource(R.drawable.ic_expand_more)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        carModelChip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(10), dp(8))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 3)
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener { onOpenModelPicker() }
            addView(carModelLabel)
            addView(carModelChevron, LinearLayout.LayoutParams(dp(16), dp(16)).apply { leftMargin = dp(4) })
        }

        topHud.addView(speedCluster, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topHud.addView(carModelChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        roadCard.addView(topHud, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // Bottom-left Preview button & Bottom-right Live Trip pill
        previewBtnIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_play_arrow)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        previewBtnLabel = TextView(context).apply {
            text = context.getString(R.string.cockpit_preview_drive)
            textSize = 12f
            typeface = outfitTypeface
            maxLines = 1
        }
        previewBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(14), dp(8))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 3)
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener {
                previewActive = !previewActive
                roadView.previewEnabled = previewActive
                applyPreviewButtonStyle()
                onTogglePreview(previewActive)
            }
            addView(previewBtnIcon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
            addView(previewBtnLabel)
        }
        roadCard.addView(
            previewBtn,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                leftMargin = dp(14)
                bottomMargin = dp(12)
            },
        )

        tripBadge = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(6), dp(10), dp(6))
            CockpitUiToolkit.makeTabular(this)
        }
        roadCard.addView(
            tripBadge,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(14)
                bottomMargin = dp(14)
            },
        )

        // Right Quick Stack
        quickStack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        summaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 3)
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener { onRefreshWeather() }
        }
        val clockCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        clockView = TextView(context).apply {
            text = "--:--"
            textSize = 30f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
            CockpitUiToolkit.makeTabular(this)
        }
        dateView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        clockCol.addView(clockView)
        clockCol.addView(dateView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })

        val weatherCluster = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weatherEmblem = WeatherEmblemView(context)
        val weatherTextCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        weatherTemp = TextView(context).apply {
            text = "--°"
            textSize = 22f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
            CockpitUiToolkit.makeTabular(this)
        }
        weatherDesc = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        weatherTextCol.addView(weatherTemp)
        weatherTextCol.addView(weatherDesc)
        weatherCluster.addView(weatherEmblem, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(8) })
        weatherCluster.addView(weatherTextCol)

        summaryCard.addView(clockCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        summaryCard.addView(weatherCluster)

        // Media + Album Art + Progress + BT Audio Card
        mediaCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 3)
        }
        val mediaTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        mediaArtImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            setImageResource(R.drawable.ic_music_note)
            contentDescription = context.getString(R.string.cockpit_media_art_desc)
        }
        val mediaTitles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        mediaTitle = TextView(context).apply {
            textSize = 14f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaArtist = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaTitles.addView(mediaTitle)
        mediaTitles.addView(mediaArtist)

        equalizer = EqualizerBarsView(context)
        mediaTop.addView(mediaArtImage, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
        mediaTop.addView(mediaTitles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        mediaTop.addView(equalizer, LinearLayout.LayoutParams(dp(26), dp(20)))

        mediaProgressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
        }
        mediaElapsedText = TextView(context).apply {
            text = "00:00"
            textSize = 10f
            typeface = jakartaTypeface
            maxLines = 1
            CockpitUiToolkit.makeTabular(this)
        }
        mediaDurationText = TextView(context).apply {
            text = "00:00"
            textSize = 10f
            typeface = jakartaTypeface
            maxLines = 1
            CockpitUiToolkit.makeTabular(this)
        }
        mediaProgressRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(mediaElapsedText)
            addView(mediaProgressBar, LinearLayout.LayoutParams(0, dp(5), 1f).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
            })
            addView(mediaDurationText)
        }

        val mediaBtns = LinearLayout(context).apply {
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

        mediaBtns.addView(prevBtnFrame, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(12) })
        mediaBtns.addView(playPauseBtnFrame, LinearLayout.LayoutParams(dp(64), dp(48)).apply { rightMargin = dp(12) })
        mediaBtns.addView(nextBtnFrame, LinearLayout.LayoutParams(dp(48), dp(48)))

        btPillIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_headphones)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        btPillLabel = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        btPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener { onToggleAudioRoute() }
            addView(btPillIcon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
            addView(btPillLabel)
        }

        mediaCard.addView(mediaTop)
        mediaCard.addView(mediaProgressRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        mediaCard.addView(mediaBtns, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        })
        mediaCard.addView(btPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val openAaIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_brand_aa)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        openAaLabel = TextView(context).apply {
            text = context.getString(R.string.cockpit_open_aa_cta)
            textSize = 15f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        openAaBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(52)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 4)
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener { onOpenAa() }
            addView(openAaIcon, LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(8) })
            addView(openAaLabel)
        }

        quickStack.addView(summaryCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        quickStack.addView(mediaCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(10) })
        quickStack.addView(openAaBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val mainContent: View = if (portrait) {
            val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
            val stack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            stack.addView(roadCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250)).apply { bottomMargin = dp(10) })
            stack.addView(quickStack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            scroll.addView(stack)
            scroll
        } else {
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(roadCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, layoutPrefs.inicioSplit.roadWeight).apply { rightMargin = dp(12) })
                addView(quickStack, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, layoutPrefs.inicioSplit.stackWeight))
            }
        }

        // Direct on-car floating size & split editor toolbar
        editorBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 6)
        }
        editSplitChip = editorActionChip {
            val list = InicioSplitPreset.entries
            val next = list[(layoutPrefs.inicioSplit.ordinal + 1) % list.size]
            updateLayoutPrefs(layoutPrefs.copy(inicioSplit = next))
        }
        editCarSizeChip = editorActionChip {
            val list = CockpitElementSize.entries
            val next = list[(layoutPrefs.inicioCarSize.ordinal + 1) % list.size]
            updateLayoutPrefs(layoutPrefs.copy(inicioCarSize = next))
        }
        editHudSizeChip = editorActionChip {
            val list = CockpitElementSize.entries
            val next = list[(layoutPrefs.inicioHudSize.ordinal + 1) % list.size]
            updateLayoutPrefs(layoutPrefs.copy(inicioHudSize = next))
        }
        editResetChip = editorActionChip {
            updateLayoutPrefs(
                layoutPrefs.copy(
                    inicioSplit = InicioSplitPreset.BALANCED,
                    inicioCarSize = CockpitElementSize.MEDIUM,
                    inicioHudSize = CockpitElementSize.MEDIUM,
                ),
            )
        }
        editDoneChip = editorActionChip {
            setEditMode(false)
            onExitEditMode()
        }

        editorBar.addView(editSplitChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        editorBar.addView(editCarSizeChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        editorBar.addView(editHudSizeChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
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

    fun setEditMode(enabled: Boolean) {
        if (editMode == enabled) return
        editMode = enabled
        editorOverlayScroll.visibility = if (enabled) View.VISIBLE else View.GONE
        previewBtn.visibility = if (enabled) View.GONE else View.VISIBLE
        tripBadge.visibility = if (enabled) View.GONE else View.VISIBLE
        applyPalette(palette)
        refreshEditorLabels()
    }

    fun applyLayoutPrefs(prefs: CockpitLayoutPrefs = CockpitLayoutPrefs.load(context)) {
        layoutPrefs = prefs
        val carScale = prefs.inicioCarSize.scale
        val hudScale = prefs.inicioHudSize.scale

        if (portrait) {
            val roadLp = roadCard.layoutParams as? LinearLayout.LayoutParams
            if (roadLp != null) {
                roadLp.height = when (prefs.inicioSplit) {
                    InicioSplitPreset.COMPACT_ROAD -> dp(215)
                    InicioSplitPreset.BALANCED -> dp(250)
                    InicioSplitPreset.WIDE_ROAD -> dp(295)
                }
                roadCard.layoutParams = roadLp
            }
        } else {
            val roadLp = roadCard.layoutParams as? LinearLayout.LayoutParams
            val stackLp = quickStack.layoutParams as? LinearLayout.LayoutParams
            if (roadLp != null && stackLp != null) {
                roadLp.weight = prefs.inicioSplit.roadWeight
                stackLp.weight = prefs.inicioSplit.stackWeight
                roadCard.layoutParams = roadLp
                quickStack.layoutParams = stackLp
            }
        }

        resizeCarStageChild(car3dView, (230 * carScale).roundToInt(), (148 * carScale).roundToInt())
        resizeCarStageChild(official360View, (256 * carScale).roundToInt(), (164 * carScale).roundToInt())
        resizeCarStageChild(carImage, (226 * carScale).roundToInt(), (144 * carScale).roundToInt())
        resizeCarStageChild(loadingContainer, (230 * carScale).roundToInt(), (148 * carScale).roundToInt())

        speedValue.textSize = 40f * hudScale
        speedUnitView.textSize = 12f * hudScale
        motionBadge.textSize = 11f * hudScale
        refreshEditorLabels()
    }

    private fun updateLayoutPrefs(updated: CockpitLayoutPrefs) {
        CockpitLayoutPrefs.save(context, updated)
        applyLayoutPrefs(updated)
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    private fun refreshEditorLabels() {
        editSplitChip.text = "${context.getString(R.string.cockpit_layout_road_split)}: ${layoutPrefs.inicioSplit.ratioLabel}"
        editCarSizeChip.text = "${context.getString(R.string.cockpit_layout_car_size)}: ${layoutPrefs.inicioCarSize.badge}"
        editHudSizeChip.text = "${context.getString(R.string.cockpit_layout_hud_size)}: ${layoutPrefs.inicioHudSize.badge}"
        editResetChip.text = context.getString(R.string.cockpit_edit_reset)
        editDoneChip.text = context.getString(R.string.cockpit_edit_done)
    }

    private fun resizeCarStageChild(child: View, widthDp: Int, heightDp: Int) {
        val lp = child.layoutParams as? FrameLayout.LayoutParams ?: return
        val newW = dp(widthDp)
        val newH = dp(heightDp)
        if (lp.width != newW || lp.height != newH) {
            lp.width = newW
            lp.height = newH
            child.layoutParams = lp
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
        CockpitUiToolkit.attachPressFeedback(this)
        setOnClickListener { onClick() }
    }

    fun applyPalette(newPalette: CockpitPalette) {
        palette = newPalette
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()

        roadCard.background = palette.nativeCardDrawable(
            context = context,
            cornerRadiusPx = cardRadius,
            elevated = false,
            strokeColor = if (editMode) palette.accent else palette.cardBorder,
            strokeDp = if (editMode) 2 else 1,
        )
        roadView.palette = palette
        loadingSpinner.indeterminateTintList = ColorStateList.valueOf(palette.accent)
        speedUnitView.setTextColor(palette.textSecondary)
        motionBadge.setTextColor(palette.accent)
        motionBadge.background = GradientDrawable().apply {
            setColor(palette.accentSoft)
            setStroke(dp(1).coerceAtLeast(1), palette.accent)
            cornerRadius = dp(10).toFloat()
        }
        previewBadge.setTextColor(palette.ctaText)
        previewBadge.background = GradientDrawable().apply {
            setColor(palette.warning)
            cornerRadius = dp(8).toFloat()
        }
        carModelLabel.setTextColor(palette.textPrimary)
        carModelChevron.imageTintList = ColorStateList.valueOf(palette.accent)
        carModelChip.background = palette.interactiveSurfaceDrawable(context, palette.cardElevated, palette.cardBorder, pillRadius)
        tripBadge.setTextColor(palette.textSecondary)
        tripBadge.background = palette.nativeCardDrawable(context, pillRadius, elevated = true)
        applyPreviewButtonStyle()

        summaryCard.background = palette.interactiveSurfaceDrawable(context, palette.cardSurface, palette.cardBorder, cardRadius)
        clockView.setTextColor(palette.textPrimary)
        dateView.setTextColor(palette.textSecondary)
        weatherEmblem.palette = palette
        weatherTemp.setTextColor(palette.textPrimary)
        weatherDesc.setTextColor(palette.textSecondary)

        mediaCard.background = palette.nativeCardDrawable(context, cardRadius)
        mediaArtImage.background = GradientDrawable().apply {
            setColor(palette.accentSoft)
            setStroke(dp(1).coerceAtLeast(1), palette.cardBorder)
            cornerRadius = dp(12).toFloat()
        }
        mediaTitle.setTextColor(palette.textPrimary)
        mediaArtist.setTextColor(palette.textSecondary)
        mediaElapsedText.setTextColor(palette.textSecondary)
        mediaDurationText.setTextColor(palette.textSecondary)
        CockpitUiToolkit.styleCapsuleProgressBar(mediaProgressBar, palette, context)
        equalizer.palette = palette
        styleTransportBtn(prevBtnFrame, prevBtnIcon, highlighted = false)
        styleTransportBtn(playPauseBtnFrame, playPauseBtnIcon, highlighted = true)
        styleTransportBtn(nextBtnFrame, nextBtnIcon, highlighted = false)

        openAaBtn.background = palette.primaryCtaDrawable(context, pillRadius)
        openAaLabel.setTextColor(palette.ctaText)

        editorBar.background = palette.nativeCardDrawable(context, cardRadius, elevated = true, strokeColor = palette.accent)
        styleEditorChip(editSplitChip, primary = false)
        styleEditorChip(editCarSizeChip, primary = false)
        styleEditorChip(editHudSizeChip, primary = false)
        styleEditorChip(editResetChip, primary = false)
        styleEditorChip(editDoneChip, primary = true)
    }

    private fun styleEditorChip(view: TextView, primary: Boolean) {
        view.background = if (primary) {
            palette.primaryCtaDrawable(context, dp(palette.pillCornerDp).toFloat())
        } else {
            palette.tonalIconButtonDrawable(context, dp(palette.pillCornerDp).toFloat(), active = false)
        }
        view.setTextColor(if (primary) palette.ctaText else palette.textPrimary)
    }

    fun setPreviewActive(active: Boolean) {
        if (previewActive != active) {
            previewActive = active
            roadView.previewEnabled = active
            applyPreviewButtonStyle()
        }
    }

    fun applyPreviewButtonStyle() {
        previewBtnIcon.setImageResource(if (previewActive) R.drawable.ic_pause else R.drawable.ic_play_arrow)
        previewBtnLabel.text = context.getString(
            if (previewActive) R.string.cockpit_preview_stop else R.string.cockpit_preview_drive,
        )
        val pillRadius = dp(palette.pillCornerDp).toFloat()
        previewBtn.background = if (previewActive) {
            palette.primaryCtaDrawable(context, pillRadius, bgBase = palette.accent)
        } else {
            palette.tonalIconButtonDrawable(context, pillRadius, active = false)
        }
        val fg = if (previewActive) palette.ctaText else palette.textPrimary
        previewBtnIcon.imageTintList = ColorStateList.valueOf(if (previewActive) palette.ctaText else palette.accent)
        previewBtnLabel.setTextColor(fg)
    }

    fun updateCarVisualStage(
        hasCustomPhoto: Boolean,
        customBitmap: Bitmap?,
        hasOfficialFrame: Boolean,
        isOfficialLoading: Boolean,
    ) {
        if (hasCustomPhoto && customBitmap != null) {
            carImage.setImageBitmap(customBitmap)
            carImage.visibility = View.VISIBLE
            official360View.visibility = View.GONE
            loadingContainer.visibility = View.GONE
            car3dView.visibility = View.GONE
        } else if (hasOfficialFrame) {
            carImage.visibility = View.GONE
            official360View.visibility = View.VISIBLE
            loadingContainer.visibility = View.GONE
            car3dView.visibility = View.GONE
        } else if (isOfficialLoading) {
            carImage.visibility = View.GONE
            official360View.visibility = View.GONE
            loadingContainer.visibility = View.VISIBLE
            car3dView.visibility = View.GONE
        } else {
            carImage.visibility = View.GONE
            official360View.visibility = View.GONE
            loadingContainer.visibility = View.GONE
            car3dView.visibility = View.VISIBLE
        }
    }

    fun updateCarMotion(curvature: Float) {
        val clamped = curvature.coerceIn(-1f, 1f)
        car3dView.updateDrivingTurn(clamped)
        official360View.updateDrivingTurn(clamped)
        carImage.translationX = clamped * dp(10).toFloat()
        carImage.rotationY = clamped * 8f
    }

    fun updateMotionHud(
        speedKmh: Int?,
        speedSource: SpeedSource,
        curvature: Float,
        moving: Boolean,
        isPreview: Boolean,
        hasLocationPermission: Boolean,
        gpsEnabled: Boolean,
    ) {
        val speedUnit = AppSettings.speedUnit(context)
        val convertedSpeed = speedKmh?.let { kmh ->
            if (speedUnit == AppSettings.SpeedUnit.MPH) (kmh * 0.621371f).roundToInt() else kmh
        }
        val unitLabel = context.getString(
            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit_kmh,
        )
        val speedLimit = AppSettings.speedAlertLimit(context)
        val overLimit = !isPreview && convertedSpeed != null && speedLimit > 0 && convertedSpeed > speedLimit

        speedValue.text = convertedSpeed?.toString() ?: "--"
        speedValue.setTextColor(if (overLimit) palette.danger else palette.textPrimary)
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

        if (!isPreview && speedSource != SpeedSource.NONE) {
            sourceBadge.visibility = View.VISIBLE
            sourceBadge.text = context.getString(
                if (speedSource == SpeedSource.ECU) R.string.cockpit_source_ecu else R.string.cockpit_source_gps,
            )
            val srcTint = if (speedSource == SpeedSource.ECU) palette.success else palette.textSecondary
            sourceBadge.setTextColor(srcTint)
            sourceBadge.background = GradientDrawable().apply {
                setColor(palette.cardElevated)
                setStroke(1, srcTint)
                cornerRadius = dp(8).toFloat()
            }
        } else {
            sourceBadge.visibility = View.GONE
        }

        val curveThresh = 0.14f
        val statusRes = when {
            !isPreview && speedSource != SpeedSource.ECU && !hasLocationPermission -> R.string.cockpit_gps_no_perm
            !isPreview && speedSource != SpeedSource.ECU && !gpsEnabled -> R.string.cockpit_gps_off
            curvature <= -curveThresh -> R.string.cockpit_road_turning_left
            curvature >= curveThresh -> R.string.cockpit_road_turning_right
            moving -> R.string.cockpit_road_cruising
            else -> R.string.cockpit_road_parked
        }
        motionBadge.text = context.getString(statusRes)
        previewBadge.visibility = if (isPreview) View.VISIBLE else View.GONE
    }

    fun refreshDynamicValues(
        telemetry: CockpitTelemetryState,
        modelChipText: String,
        tempText: String,
        weatherDescText: String,
        weatherCondition: dev.caraalink.cockpit.WeatherCondition?,
        trackTitle: String,
        trackArtist: String,
        isPlaying: Boolean,
        audioTarget: AudioOutputTarget,
        btDeviceName: String?,
        mediaMeta: NowPlayingMetadata = CarMediaSessionStore.state.value,
    ) {
        carModelLabel.text = modelChipText
        clockView.text = telemetry.clockText.ifBlank { "--:--" }
        dateView.text = telemetry.dateText
        weatherEmblem.condition = weatherCondition
        weatherTemp.text = tempText
        weatherDesc.text = weatherDescText

        mediaTitle.text = trackTitle
        mediaArtist.text = trackArtist
        val art = mediaMeta.albumArt
        if (art != null) {
            mediaArtImage.setImageBitmap(art)
            mediaArtImage.imageTintList = null
            mediaArtImage.scaleType = ImageView.ScaleType.CENTER_CROP
            mediaArtImage.setPadding(0, 0, 0, 0)
        } else {
            mediaArtImage.setImageResource(R.drawable.ic_music_note)
            mediaArtImage.imageTintList = ColorStateList.valueOf(palette.accent)
            mediaArtImage.scaleType = ImageView.ScaleType.FIT_CENTER
            val p = dp(8)
            mediaArtImage.setPadding(p, p, p, p)
        }
        if (mediaMeta.durationMs > 0L) {
            mediaProgressRow.visibility = View.VISIBLE
            val posMs = mediaMeta.currentPositionMs()
            mediaElapsedText.text = NowPlayingMetadata.formatDurationMs(posMs)
            mediaDurationText.text = NowPlayingMetadata.formatDurationMs(mediaMeta.durationMs)
            mediaProgressBar.progress = (mediaMeta.currentProgressFraction() * 1000f).roundToInt().coerceIn(0, 1000)
        } else {
            mediaProgressRow.visibility = View.GONE
        }

        equalizer.isPlaying = isPlaying
        playPauseBtnIcon.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow)
        equalizer.stepAnimation()

        val speedUnit = AppSettings.speedUnit(context)
        val distVal = if (speedUnit == AppSettings.SpeedUnit.MPH) telemetry.tripDistanceKm * 0.621371 else telemetry.tripDistanceKm
        val distUnit = if (speedUnit == AppSettings.SpeedUnit.MPH) "mi" else "km"
        val distStr = String.format(Locale.US, "%.1f %s", distVal, distUnit)
        val dur = telemetry.tripDurationSec
        val durStr = if (dur >= 3600L) {
            String.format(Locale.US, "%dh %02dm", dur / 3600L, (dur % 3600L) / 60L)
        } else {
            String.format(Locale.US, "%02d:%02d", dur / 60L, dur % 60L)
        }
        val avgVal = if (speedUnit == AppSettings.SpeedUnit.MPH) (telemetry.tripAvgSpeedKmh * 0.621371f).roundToInt() else telemetry.tripAvgSpeedKmh
        tripBadge.text = context.getString(R.string.cockpit_trip_summary, distStr, durStr, avgVal)

        val btActive = audioTarget == AudioOutputTarget.BLUETOOTH_A2DP || audioTarget == AudioOutputTarget.BLUETOOTH_BLE
        val btLabel = if (btActive) {
            "BT · ${(btDeviceName ?: "Auto").take(14)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        val btTint = if (btActive) palette.success else palette.warning
        btPillLabel.text = btLabel
        btPillLabel.setTextColor(btTint)
        btPillIcon.imageTintList = ColorStateList.valueOf(btTint)
        btPill.background = palette.interactiveSurfaceDrawable(
            context = context,
            bgColor = palette.cardElevated,
            strokeColor = btTint,
            cornerRadiusPx = dp(palette.pillCornerDp).toFloat(),
        )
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
            minimumWidth = dp(48)
            isClickable = true
            isFocusable = true
            contentDescription = desc
            CockpitUiToolkit.attachPressFeedback(this, pressScale = 0.92f)
            setOnClickListener { onClick() }
            addView(icon, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        return frame to icon
    }

    private fun styleTransportBtn(frame: FrameLayout, icon: ImageView, highlighted: Boolean) {
        if (highlighted) {
            frame.background = palette.primaryCtaDrawable(context, dp(24).toFloat())
            frame.elevation = dp(3).toFloat()
            icon.imageTintList = ColorStateList.valueOf(palette.ctaText)
        } else {
            frame.background = palette.tonalIconButtonDrawable(context, dp(24).toFloat(), circular = true)
            frame.elevation = 0f
            icon.imageTintList = ColorStateList.valueOf(palette.textPrimary)
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
