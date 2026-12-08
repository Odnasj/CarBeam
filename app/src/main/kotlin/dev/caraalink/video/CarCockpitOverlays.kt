package dev.caraalink.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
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
import android.widget.SeekBar
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.media.CarMediaSessionStore
import dev.caraalink.media.NowPlayingMetadata
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitAccentStyle
import dev.caraalink.settings.CockpitAppearancePrefs
import dev.caraalink.settings.CockpitCornerStyle
import dev.caraalink.settings.CockpitDayNightOverride
import dev.caraalink.settings.CockpitGlassLevel
import dev.caraalink.settings.CockpitShellStyle
import dev.caraalink.settings.CockpitThemeId
import dev.caraalink.settings.CockpitWallpaperStyle
import dev.caraalink.ui.car3d.CarPaintColor
import kotlin.math.roundToInt

/**
 * Modular Quick Control Center overlay for the car display:
 * projection brightness dimmer (25..100%), 1-tap Auto/Day/Night switcher,
 * Bluetooth audio route pill, enriched mini media card with album art & progress,
 * 5s Screen Clean Mode launcher, and shortcut into the full Visual Studio.
 */
class CarControlCenterOverlay(
    private val context: Context,
    private val outfitTypeface: Typeface,
    private val jakartaTypeface: Typeface,
    private val onAppearanceChanged: (CockpitAppearancePrefs) -> Unit,
    private val onToggleAudioRoute: () -> Unit,
    private val onStartScreenClean: () -> Unit,
    private val onOpenThemeStudio: () -> Unit,
    private val onToggleEditLayout: (() -> Unit)? = null,
) {
    val rootView: FrameLayout
    private val card: LinearLayout
    private val titleView: TextView
    private val themeSummaryBadge: TextView
    private val closeBtn: FrameLayout
    private val closeBtnIcon: ImageView

    private val brightnessCard: LinearLayout
    private val brightnessIcon: ImageView
    private val brightnessLabel: TextView
    private val brightnessPctView: TextView
    private val brightnessSeek: SeekBar

    private val dayNightChips = LinkedHashMap<CockpitDayNightOverride, TextView>()
    private val audioRouteBtn: LinearLayout
    private val audioRouteIcon: ImageView
    private val audioRouteText: TextView

    private val mediaCard: LinearLayout
    private val mediaArtImage: ImageView
    private val mediaTitleView: TextView
    private val mediaArtistView: TextView
    private val progressRow: LinearLayout
    private val elapsedText: TextView
    private val progressBar: ProgressBar
    private val durationText: TextView
    private val prevBtnFrame: FrameLayout
    private val prevBtnIcon: ImageView
    private val playPauseBtnFrame: FrameLayout
    private val playPauseBtnIcon: ImageView
    private val nextBtnFrame: FrameLayout
    private val nextBtnIcon: ImageView

    private val screenCleanBtn: LinearLayout
    private val screenCleanIcon: ImageView
    private val screenCleanText: TextView
    private val editLayoutBtn: LinearLayout
    private val editLayoutIcon: ImageView
    private val editLayoutText: TextView
    private val openStudioBtn: LinearLayout
    private val openStudioIcon: ImageView
    private val openStudioText: TextView

    private var palette: CockpitPalette = CockpitThemes.resolvePalette(context)
    private var prefs: CockpitAppearancePrefs = CockpitAppearancePrefs.load(context)

    val isVisible: Boolean
        get() = rootView.visibility == View.VISIBLE

    init {
        rootView = FrameLayout(context).apply {
            setBackgroundColor(0x99040812.toInt())
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { hide() }
        }

        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 8)
        }

        // Top Bar
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleView = TextView(context).apply {
            text = context.getString(R.string.cockpit_control_center_title)
            textSize = 17f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        themeSummaryBadge = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(titleView)
        titleCol.addView(themeSummaryBadge)

        closeBtnIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_close)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.action_close)
        }
        closeBtn = FrameLayout(context).apply {
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            contentDescription = context.getString(R.string.action_close)
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.attachPressFeedback(this, pressScale = 0.92f)
            setOnClickListener { hide() }
            addView(closeBtnIcon, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }
        topRow.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        topRow.addView(closeBtn, LinearLayout.LayoutParams(dp(48), dp(48)))

        // Brightness Slider Row
        brightnessCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val brightTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brightnessIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_brightness)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        brightnessLabel = TextView(context).apply {
            text = context.getString(R.string.cockpit_brightness_label)
            textSize = 13f
            typeface = outfitTypeface
        }
        brightnessPctView = TextView(context).apply {
            text = "100%"
            textSize = 13f
            typeface = outfitTypeface
            CockpitUiToolkit.makeTabular(this)
        }
        brightTop.addView(brightnessIcon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(8) })
        brightTop.addView(brightnessLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        brightTop.addView(brightnessPctView)

        brightnessSeek = SeekBar(context).apply {
            max = 75 // 25..100
            progress = (prefs.brightnessPercent - 25).coerceIn(0, 75)
            minimumHeight = dp(48)
            splitTrack = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val pct = (25 + progress).coerceIn(25, 100)
                    brightnessPctView.text = "$pct%"
                    prefs = prefs.copy(brightnessPercent = pct)
                    CockpitAppearancePrefs.save(context, prefs)
                    onAppearanceChanged(prefs)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    CarMediaBridge.notifyDisplayPrefsChanged()
                }
            })
        }
        brightnessCard.addView(brightTop)
        brightnessCard.addView(brightnessSeek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        // Auto / Day / Night + Audio Row
        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        dayNightChips.clear()
        for ((idx, mode) in CockpitDayNightOverride.entries.withIndex()) {
            val chip = TextView(context).apply {
                text = context.getString(mode.labelRes)
                textSize = 12f
                typeface = outfitTypeface
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                isClickable = true
                isFocusable = true
                CockpitUiToolkit.attachPressFeedback(this)
                setOnClickListener {
                    prefs = prefs.copy(dayNightOverride = mode)
                    CockpitAppearancePrefs.save(context, prefs)
                    onAppearanceChanged(prefs)
                    CarMediaBridge.notifyDisplayPrefsChanged()
                }
            }
            dayNightChips[mode] = chip
            modeRow.addView(
                chip,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < CockpitDayNightOverride.entries.lastIndex) rightMargin = dp(6)
                },
            )
        }

        audioRouteIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_headphones)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        audioRouteText = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        audioRouteBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener { onToggleAudioRoute() }
            addView(audioRouteIcon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(8) })
            addView(audioRouteText)
        }

        // Enriched Mini Media Player
        mediaCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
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
        mediaTitleView = TextView(context).apply {
            textSize = 13f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaArtistView = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaTitles.addView(mediaTitleView)
        mediaTitles.addView(mediaArtistView)

        val btnGroup = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val (pF, pI) = transportBtn(R.drawable.ic_skip_previous, context.getString(R.string.cockpit_media_prev)) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
        prevBtnFrame = pF
        prevBtnIcon = pI

        val (plF, plI) = transportBtn(R.drawable.ic_play_arrow, context.getString(R.string.cockpit_media_play_pause)) {
            if (!CarMediaBridge.sendWebCommand(WebMediaCommand.PLAY_PAUSE)) {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            }
        }
        playPauseBtnFrame = plF
        playPauseBtnIcon = plI

        val (nF, nI) = transportBtn(R.drawable.ic_skip_next, context.getString(R.string.cockpit_media_next)) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT)
        }
        nextBtnFrame = nF
        nextBtnIcon = nI

        btnGroup.addView(prevBtnFrame, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(8) })
        btnGroup.addView(playPauseBtnFrame, LinearLayout.LayoutParams(dp(54), dp(54)).apply { rightMargin = dp(8) })
        btnGroup.addView(nextBtnFrame, LinearLayout.LayoutParams(dp(48), dp(48)))

        mediaTop.addView(mediaArtImage, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(10) })
        mediaTop.addView(mediaTitles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        mediaTop.addView(btnGroup)

        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
        }
        elapsedText = TextView(context).apply {
            text = "00:00"
            textSize = 10f
            typeface = jakartaTypeface
            CockpitUiToolkit.makeTabular(this)
        }
        durationText = TextView(context).apply {
            text = "00:00"
            textSize = 10f
            typeface = jakartaTypeface
            CockpitUiToolkit.makeTabular(this)
        }
        progressRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(elapsedText)
            addView(progressBar, LinearLayout.LayoutParams(0, dp(5), 1f).apply {
                leftMargin = dp(6)
                rightMargin = dp(6)
            })
            addView(durationText)
        }

        mediaCard.addView(mediaTop)
        mediaCard.addView(progressRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        // Footer Buttons: Screen Clean (5s) + Visual Theme Studio
        val footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val (cleanBtn, cleanIc, cleanTxt) = actionPill(R.drawable.ic_clean_screen, context.getString(R.string.cockpit_screen_clean_btn)) {
            hide()
            onStartScreenClean()
        }
        screenCleanBtn = cleanBtn
        screenCleanIcon = cleanIc
        screenCleanText = cleanTxt

        val (editBtn, editIc, editTxt) = actionPill(R.drawable.ic_edit_layout, context.getString(R.string.cockpit_edit_layout)) {
            hide()
            onToggleEditLayout?.invoke()
        }
        editLayoutBtn = editBtn
        editLayoutIcon = editIc
        editLayoutText = editTxt
        editLayoutBtn.visibility = if (onToggleEditLayout != null) View.VISIBLE else View.GONE

        val (studioBtn, studioIc, studioTxt) = actionPill(R.drawable.ic_palette, context.getString(R.string.cockpit_open_studio_btn)) {
            hide()
            onOpenThemeStudio()
        }
        openStudioBtn = studioBtn
        openStudioIcon = studioIc
        openStudioText = studioTxt

        footerRow.addView(screenCleanBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        footerRow.addView(editLayoutBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        footerRow.addView(openStudioBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f))

        card.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        card.addView(brightnessCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        card.addView(modeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        card.addView(audioRouteBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        card.addView(mediaCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        card.addView(footerRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val cardScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(card, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val cardWidth = minOf(dp(560), (context.resources.displayMetrics.widthPixels * 0.88f).toInt())
        rootView.addView(
            cardScroll,
            FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(dp(16), dp(16), dp(16), dp(16))
            },
        )
    }

    fun show(currentPrefs: CockpitAppearancePrefs, currentPalette: CockpitPalette) {
        prefs = currentPrefs
        brightnessSeek.progress = (prefs.brightnessPercent - 25).coerceIn(0, 75)
        brightnessPctView.text = "${prefs.brightnessPercent}%"
        applyPalette(currentPalette, currentPrefs)
        rootView.visibility = View.VISIBLE
        CockpitUiToolkit.animateModalReveal(card)
    }

    fun hide() {
        rootView.visibility = View.GONE
    }

    fun applyPalette(newPalette: CockpitPalette, currentPrefs: CockpitAppearancePrefs = CockpitAppearancePrefs.load(context)) {
        palette = newPalette
        prefs = currentPrefs
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()

        card.background = palette.nativeCardDrawable(context, cardRadius, elevated = true)
        titleView.setTextColor(palette.textPrimary)
        themeSummaryBadge.text = "${context.getString(prefs.shellStyle.labelRes)} · ${context.getString(palette.theme.labelRes)}"
        themeSummaryBadge.setTextColor(palette.accent)
        closeBtn.background = palette.tonalIconButtonDrawable(context, dp(24).toFloat(), circular = true)
        closeBtnIcon.imageTintList = ColorStateList.valueOf(palette.textPrimary)

        brightnessCard.background = palette.nativeCardDrawable(context, pillRadius, elevated = false)
        brightnessIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        brightnessLabel.setTextColor(palette.textPrimary)
        brightnessPctView.setTextColor(palette.accent)
        brightnessPctView.text = "${prefs.brightnessPercent}%"
        brightnessSeek.progressTintList = ColorStateList.valueOf(palette.accent)
        brightnessSeek.thumbTintList = ColorStateList.valueOf(palette.accent)
        brightnessSeek.progressBackgroundTintList = ColorStateList.valueOf(palette.recessedTrackColor())

        for ((mode, chip) in dayNightChips) {
            styleChip(chip, selected = mode == prefs.dayNightOverride, pillRadius = pillRadius)
        }

        mediaCard.background = palette.nativeCardDrawable(context, pillRadius, elevated = false)
        mediaArtImage.background = GradientDrawable().apply {
            setColor(palette.accentSoft)
            setStroke(dp(1).coerceAtLeast(1), palette.cardBorder)
            cornerRadius = dp(10).toFloat()
        }
        mediaTitleView.setTextColor(palette.textPrimary)
        mediaArtistView.setTextColor(palette.textSecondary)
        elapsedText.setTextColor(palette.textSecondary)
        durationText.setTextColor(palette.textSecondary)
        CockpitUiToolkit.styleCapsuleProgressBar(progressBar, palette, context)
        styleTransportBtn(prevBtnFrame, prevBtnIcon, primary = false)
        styleTransportBtn(playPauseBtnFrame, playPauseBtnIcon, primary = true)
        styleTransportBtn(nextBtnFrame, nextBtnIcon, primary = false)

        screenCleanBtn.background = palette.tonalIconButtonDrawable(context, pillRadius)
        screenCleanIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        screenCleanText.setTextColor(palette.textPrimary)

        editLayoutBtn.background = palette.tonalIconButtonDrawable(context, pillRadius)
        editLayoutIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        editLayoutText.setTextColor(palette.textPrimary)

        openStudioBtn.background = palette.primaryCtaDrawable(context, pillRadius)
        CockpitUiToolkit.applyCardDepth(openStudioBtn, context, elevationDp = 3)
        openStudioIcon.imageTintList = ColorStateList.valueOf(palette.ctaText)
        openStudioText.setTextColor(palette.ctaText)
    }

    fun refreshDynamicValues(
        trackTitle: String,
        trackArtist: String,
        isPlaying: Boolean,
        audioTarget: AudioOutputTarget,
        btDeviceName: String?,
        mediaMeta: NowPlayingMetadata = CarMediaSessionStore.state.value,
    ) {
        mediaTitleView.text = trackTitle
        mediaArtistView.text = trackArtist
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
            val p = dp(6)
            mediaArtImage.setPadding(p, p, p, p)
        }
        if (mediaMeta.durationMs > 0L) {
            progressRow.visibility = View.VISIBLE
            elapsedText.text = NowPlayingMetadata.formatDurationMs(mediaMeta.currentPositionMs())
            durationText.text = NowPlayingMetadata.formatDurationMs(mediaMeta.durationMs)
            progressBar.progress = (mediaMeta.currentProgressFraction() * 1000f).roundToInt().coerceIn(0, 1000)
        } else {
            progressRow.visibility = View.GONE
        }
        playPauseBtnIcon.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow)

        val btActive = audioTarget == AudioOutputTarget.BLUETOOTH_A2DP || audioTarget == AudioOutputTarget.BLUETOOTH_BLE
        val btLabel = if (btActive) {
            "${context.getString(R.string.cockpit_bt_audio_label)} · ${(btDeviceName ?: "Auto").take(18)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        val btTint = if (btActive) palette.success else palette.warning
        audioRouteText.text = btLabel
        audioRouteText.setTextColor(btTint)
        audioRouteIcon.imageTintList = ColorStateList.valueOf(btTint)
        audioRouteBtn.contentDescription = btLabel
        audioRouteBtn.background = palette.tonalIconButtonDrawable(
            context = context,
            cornerRadiusPx = dp(palette.pillCornerDp).toFloat(),
            active = btActive,
        )
    }

    private fun styleChip(view: TextView, selected: Boolean, pillRadius: Float) {
        view.background = if (selected) {
            palette.primaryCtaDrawable(context, pillRadius)
        } else {
            palette.tonalIconButtonDrawable(context, pillRadius)
        }
        view.setTextColor(if (selected) palette.ctaText else palette.textPrimary)
    }

    private fun actionPill(iconRes: Int, label: String, onClick: () -> Unit): Triple<LinearLayout, ImageView, TextView> {
        val ic = ImageView(context).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val txt = TextView(context).apply {
            text = label
            textSize = 13f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener { onClick() }
            addView(ic, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(6) })
            addView(txt)
        }
        return Triple(row, ic, txt)
    }

    private fun transportBtn(iconRes: Int, desc: String, onClick: () -> Unit): Pair<FrameLayout, ImageView> {
        val ic = ImageView(context).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = desc
        }
        val fr = FrameLayout(context).apply {
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            isClickable = true
            isFocusable = true
            contentDescription = desc
            CockpitUiToolkit.attachPressFeedback(this, pressScale = 0.92f)
            setOnClickListener { onClick() }
            addView(ic, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        return fr to ic
    }

    private fun styleTransportBtn(frame: FrameLayout, icon: ImageView, primary: Boolean) {
        if (primary) {
            frame.background = palette.primaryCtaDrawable(context, dp(27).toFloat())
            CockpitUiToolkit.applyCardDepth(frame, context, elevationDp = 3)
            icon.imageTintList = ColorStateList.valueOf(palette.ctaText)
        } else {
            frame.background = palette.tonalIconButtonDrawable(context, dp(24).toFloat(), circular = true)
            icon.imageTintList = ColorStateList.valueOf(palette.textPrimary)
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}

/**
 * Full-featured Visual Theme & Automotive OS Studio overlay directly on the car head unit:
 * Shell Style, Day/Night mode, 4 Light + 5 Dark Themes with live color preview tiles,
 * 8 Accent Overrides (including synced Car Paint), 4 Wallpapers, 3 Glass Levels, 3 Corner Radii,
 * and Projection Brightness slider — updating live behind the overlay with 0ms reconnects.
 */
class CarThemeStudioOverlay(
    private val context: Context,
    private val outfitTypeface: Typeface,
    private val jakartaTypeface: Typeface,
    private val onAppearanceChanged: (CockpitAppearancePrefs, shellJustClicked: CockpitShellStyle?) -> Unit,
) {
    val rootView: FrameLayout
    private val card: LinearLayout
    private val titleView: TextView
    private val resetBtn: LinearLayout
    private val resetBtnIcon: ImageView
    private val resetBtnLabel: TextView
    private val doneBtn: LinearLayout
    private val doneBtnIcon: ImageView
    private val doneBtnLabel: TextView

    private val sectionLabels = ArrayList<TextView>()
    private val shellButtons = LinkedHashMap<CockpitShellStyle, Triple<LinearLayout, TextView, TextView>>()
    private val dayNightButtons = LinkedHashMap<CockpitDayNightOverride, TextView>()
    private val dayThemeCards = LinkedHashMap<CockpitThemeId, Pair<LinearLayout, TextView>>()
    private val nightThemeCards = LinkedHashMap<CockpitThemeId, Pair<LinearLayout, TextView>>()
    private val accentButtons = LinkedHashMap<CockpitAccentStyle, Triple<LinearLayout, View, TextView>>()
    private val wallpaperButtons = LinkedHashMap<CockpitWallpaperStyle, TextView>()
    private val glassButtons = LinkedHashMap<CockpitGlassLevel, TextView>()
    private val cornerButtons = LinkedHashMap<CockpitCornerStyle, TextView>()

    private lateinit var brightnessLabel: TextView
    private lateinit var brightnessPct: TextView
    private lateinit var brightnessSeek: SeekBar

    private var palette: CockpitPalette = CockpitThemes.resolvePalette(context)
    private var prefs: CockpitAppearancePrefs = CockpitAppearancePrefs.load(context)

    val isVisible: Boolean
        get() = rootView.visibility == View.VISIBLE

    init {
        rootView = FrameLayout(context).apply {
            setBackgroundColor(0xA6040812.toInt())
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { hide() }
        }

        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 8)
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleView = TextView(context).apply {
            text = context.getString(R.string.cockpit_studio_title)
            textSize = 17f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        resetBtnIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_refresh)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        resetBtnLabel = TextView(context).apply {
            text = context.getString(R.string.cockpit_edit_reset)
            textSize = 12f
            typeface = outfitTypeface
        }
        resetBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(14), dp(8))
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(R.string.cockpit_edit_reset)
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener {
                commitPrefs(CockpitAppearancePrefs.default(), shellClicked = CockpitAppearancePrefs.default().shellStyle)
            }
            addView(resetBtnIcon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
            addView(resetBtnLabel)
        }

        doneBtnIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_check)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        doneBtnLabel = TextView(context).apply {
            text = context.getString(R.string.cockpit_edit_done)
            textSize = 12f
            typeface = outfitTypeface
        }
        doneBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(14), dp(8), dp(16), dp(8))
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(R.string.cockpit_edit_done)
            CockpitUiToolkit.attachPressFeedback(this)
            setOnClickListener { hide() }
            addView(doneBtnIcon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
            addView(doneBtnLabel)
        }
        topBar.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        topBar.addView(resetBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        topBar.addView(doneBtn)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // 1. OS Shell Style (2x2 grid)
        body.addView(sectionHeader(context.getString(R.string.cockpit_studio_shell_section)))
        val shellEntries = CockpitShellStyle.entries
        for (i in shellEntries.indices step 2) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                val style = shellEntries[i + c]
                val title = TextView(context).apply {
                    text = context.getString(style.labelRes)
                    textSize = 13f
                    typeface = outfitTypeface
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val desc = TextView(context).apply {
                    text = context.getString(style.descRes)
                    textSize = 10f
                    typeface = jakartaTypeface
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val box = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    minimumHeight = dp(48)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    isClickable = true
                    isFocusable = true
                    CockpitUiToolkit.attachPressFeedback(this)
                    setOnClickListener {
                        commitPrefs(prefs.copy(shellStyle = style), shellClicked = style)
                    }
                    addView(title)
                    addView(desc)
                }
                shellButtons[style] = Triple(box, title, desc)
                row.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (c == 0) rightMargin = dp(8)
                })
            }
            body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }

        // 2. Day / Night Override
        body.addView(sectionHeader(context.getString(R.string.settings_day_night_title)))
        val dnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((idx, dn) in CockpitDayNightOverride.entries.withIndex()) {
            val pill = optionChip(context.getString(dn.labelRes)) {
                commitPrefs(prefs.copy(dayNightOverride = dn))
            }
            dayNightButtons[dn] = pill
            dnRow.addView(pill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < CockpitDayNightOverride.entries.lastIndex) rightMargin = dp(6)
            })
        }
        body.addView(dnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        // 3. Light / Day Themes
        body.addView(sectionHeader(context.getString(R.string.cockpit_studio_day_themes)))
        body.addView(buildThemeSwatchRow(CockpitThemeId.lightThemes, dayThemeCards) { themeId ->
            commitPrefs(prefs.copy(dayTheme = themeId))
        })

        // 4. Dark / Night Themes
        body.addView(sectionHeader(context.getString(R.string.cockpit_studio_night_themes)))
        body.addView(buildThemeSwatchRow(CockpitThemeId.darkThemes, nightThemeCards) { themeId ->
            commitPrefs(prefs.copy(nightTheme = themeId))
        })

        // 5. Accent Color Override
        body.addView(sectionHeader(context.getString(R.string.cockpit_studio_accent_section)))
        val accentScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val accentRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for ((idx, acc) in CockpitAccentStyle.entries.withIndex()) {
            val dot = View(context)
            val txt = TextView(context).apply {
                text = context.getString(acc.labelRes)
                textSize = 11f
                typeface = outfitTypeface
                maxLines = 1
            }
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(10), dp(8), dp(12), dp(8))
                isClickable = true
                isFocusable = true
                CockpitUiToolkit.attachPressFeedback(this)
                setOnClickListener { commitPrefs(prefs.copy(accentOverride = acc)) }
                addView(dot, LinearLayout.LayoutParams(dp(14), dp(14)).apply { rightMargin = dp(6) })
                addView(txt)
            }
            accentButtons[acc] = Triple(pill, dot, txt)
            accentRow.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (idx < CockpitAccentStyle.entries.lastIndex) rightMargin = dp(6)
            })
        }
        accentScroll.addView(accentRow)
        body.addView(accentScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        // 6. Ambient Wallpaper
        body.addView(sectionHeader(context.getString(R.string.cockpit_studio_wallpaper_section)))
        val wallRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((idx, wp) in CockpitWallpaperStyle.entries.withIndex()) {
            val pill = optionChip(context.getString(wp.labelRes)) {
                commitPrefs(prefs.copy(wallpaperStyle = wp))
            }
            wallpaperButtons[wp] = pill
            wallRow.addView(pill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < CockpitWallpaperStyle.entries.lastIndex) rightMargin = dp(6)
            })
        }
        body.addView(wallRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        // 7. Glass & Corner Radius
        val glassCornerRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val glassCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        glassCol.addView(sectionHeader(context.getString(R.string.cockpit_studio_glass_section)))
        val glassRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((idx, gl) in CockpitGlassLevel.entries.withIndex()) {
            val pill = optionChip(context.getString(gl.labelRes)) {
                commitPrefs(prefs.copy(glassLevel = gl))
            }
            glassButtons[gl] = pill
            glassRow.addView(pill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < CockpitGlassLevel.entries.lastIndex) rightMargin = dp(4)
            })
        }
        glassCol.addView(glassRow)

        val cornerCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        cornerCol.addView(sectionHeader(context.getString(R.string.cockpit_studio_corners_section)))
        val cornerRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((idx, cr) in CockpitCornerStyle.entries.withIndex()) {
            val pill = optionChip(context.getString(cr.labelRes)) {
                commitPrefs(prefs.copy(cornerStyle = cr))
            }
            cornerButtons[cr] = pill
            cornerRow.addView(pill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < CockpitCornerStyle.entries.lastIndex) rightMargin = dp(4)
            })
        }
        cornerCol.addView(cornerRow)

        glassCornerRow.addView(glassCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        glassCornerRow.addView(cornerCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(glassCornerRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        // 8. Brightness Slider
        val brightTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brightnessLabel = TextView(context).apply {
            text = context.getString(R.string.cockpit_brightness_label)
            textSize = 12f
            typeface = outfitTypeface
        }
        brightnessPct = TextView(context).apply {
            text = "100%"
            textSize = 12f
            typeface = outfitTypeface
            CockpitUiToolkit.makeTabular(this)
        }
        brightTop.addView(brightnessLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        brightTop.addView(brightnessPct)
        brightnessSeek = SeekBar(context).apply {
            max = 75
            progress = (prefs.brightnessPercent - 25).coerceIn(0, 75)
            minimumHeight = dp(48)
            splitTrack = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val pct = (25 + progress).coerceIn(25, 100)
                    brightnessPct.text = "$pct%"
                    commitPrefs(prefs.copy(brightnessPercent = pct), notifyBridge = false)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    CarMediaBridge.notifyDisplayPrefsChanged()
                }
            })
        }
        body.addView(brightTop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        body.addView(brightnessSeek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        scroll.addView(body)
        card.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        card.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val cardW = minOf(dp(660), (context.resources.displayMetrics.widthPixels * 0.92f).toInt())
        val cardH = minOf(dp(560), (context.resources.displayMetrics.heightPixels * 0.90f).toInt())
        rootView.addView(
            card,
            FrameLayout.LayoutParams(cardW, cardH, Gravity.CENTER).apply {
                setMargins(dp(14), dp(14), dp(14), dp(14))
            },
        )
    }

    fun show(currentPrefs: CockpitAppearancePrefs, currentPalette: CockpitPalette) {
        prefs = currentPrefs
        brightnessSeek.progress = (prefs.brightnessPercent - 25).coerceIn(0, 75)
        applyPalette(currentPalette, currentPrefs)
        rootView.visibility = View.VISIBLE
        CockpitUiToolkit.animateModalReveal(card)
    }

    fun hide() {
        rootView.visibility = View.GONE
    }

    private fun commitPrefs(
        updated: CockpitAppearancePrefs,
        shellClicked: CockpitShellStyle? = null,
        notifyBridge: Boolean = true,
    ) {
        prefs = updated
        CockpitAppearancePrefs.save(context, updated)
        onAppearanceChanged(updated, shellClicked)
        if (notifyBridge) {
            CarMediaBridge.notifyDisplayPrefsChanged()
        }
    }

    fun applyPalette(newPalette: CockpitPalette, currentPrefs: CockpitAppearancePrefs = CockpitAppearancePrefs.load(context)) {
        palette = newPalette
        prefs = currentPrefs
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()

        card.background = palette.nativeCardDrawable(context, cardRadius, elevated = true)
        titleView.setTextColor(palette.textPrimary)
        resetBtn.background = palette.tonalIconButtonDrawable(context, pillRadius)
        resetBtnIcon.imageTintList = ColorStateList.valueOf(palette.textPrimary)
        resetBtnLabel.setTextColor(palette.textPrimary)
        doneBtn.background = palette.primaryCtaDrawable(context, pillRadius)
        CockpitUiToolkit.applyCardDepth(doneBtn, context, elevationDp = 3)
        doneBtnIcon.imageTintList = ColorStateList.valueOf(palette.ctaText)
        doneBtnLabel.setTextColor(palette.ctaText)

        for (lbl in sectionLabels) {
            lbl.setTextColor(palette.textSecondary)
        }

        for ((style, triple) in shellButtons) {
            val (box, title, desc) = triple
            val selected = prefs.shellStyle == style
            box.background = palette.interactiveSurfaceDrawable(
                context = context,
                bgColor = if (selected) palette.accentSoft else palette.cardElevated,
                strokeColor = if (selected) palette.accent else palette.cardBorder,
                cornerRadiusPx = pillRadius,
            )
            title.setTextColor(if (selected) palette.accent else palette.textPrimary)
            desc.setTextColor(palette.textSecondary)
        }

        for ((dn, btn) in dayNightButtons) {
            stylePill(btn, selected = prefs.dayNightOverride == dn, pillRadius = pillRadius)
        }
        for ((id, pair) in dayThemeCards) {
            styleThemeCard(pair.first, pair.second, id, selected = prefs.dayTheme == id, pillRadius = pillRadius)
        }
        for ((id, pair) in nightThemeCards) {
            styleThemeCard(pair.first, pair.second, id, selected = prefs.nightTheme == id, pillRadius = pillRadius)
        }

        val activePaintArgb = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context)).argb
        for ((acc, triple) in accentButtons) {
            val (pill, dot, txt) = triple
            val selected = prefs.accentOverride == acc
            pill.background = palette.interactiveSurfaceDrawable(
                context = context,
                bgColor = if (selected) palette.accentSoft else palette.cardElevated,
                strokeColor = if (selected) palette.accent else palette.cardBorder,
                cornerRadiusPx = pillRadius,
            )
            val dotColor = when (acc) {
                CockpitAccentStyle.CAR_PAINT -> activePaintArgb
                CockpitAccentStyle.THEME_DEFAULT -> palette.accent
                else -> acc.swatchArgb
            }
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(dotColor)
                setStroke(dp(1).coerceAtLeast(1), palette.cardBorder)
            }
            txt.setTextColor(if (selected) palette.accent else palette.textPrimary)
        }

        for ((wp, btn) in wallpaperButtons) {
            stylePill(btn, selected = prefs.wallpaperStyle == wp, pillRadius = pillRadius)
        }
        for ((gl, btn) in glassButtons) {
            stylePill(btn, selected = prefs.glassLevel == gl, pillRadius = pillRadius)
        }
        for ((cr, btn) in cornerButtons) {
            stylePill(btn, selected = prefs.cornerStyle == cr, pillRadius = pillRadius)
        }

        brightnessLabel.setTextColor(palette.textSecondary)
        brightnessPct.setTextColor(palette.accent)
        brightnessPct.text = "${prefs.brightnessPercent}%"
        brightnessSeek.progressTintList = ColorStateList.valueOf(palette.accent)
        brightnessSeek.thumbTintList = ColorStateList.valueOf(palette.accent)
        brightnessSeek.progressBackgroundTintList = ColorStateList.valueOf(palette.recessedTrackColor())
    }

    private fun styleThemeCard(
        container: LinearLayout,
        label: TextView,
        themeId: CockpitThemeId,
        selected: Boolean,
        pillRadius: Float,
    ) {
        val sample = CockpitThemes.paletteForId(themeId)
        container.background = palette.interactiveSurfaceDrawable(
            context = context,
            bgColor = sample.cardSurface,
            strokeColor = if (selected) palette.accent else palette.cardBorder,
            cornerRadiusPx = pillRadius,
            strokeDp = if (selected) 2 else 1,
        )
        label.setTextColor(sample.textPrimary)
    }

    private fun buildThemeSwatchRow(
        themes: List<CockpitThemeId>,
        map: LinkedHashMap<CockpitThemeId, Pair<LinearLayout, TextView>>,
        onSelect: (CockpitThemeId) -> Unit,
    ): HorizontalScrollView {
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for ((idx, themeId) in themes.withIndex()) {
            val sample = CockpitThemes.paletteForId(themeId)
            val previewStrip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val bgSwatch = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(sample.bgTop)
                    setStroke(1, sample.cardBorder)
                }
            }
            val accentSwatch = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(sample.accent)
                }
            }
            previewStrip.addView(bgSwatch, LinearLayout.LayoutParams(dp(12), dp(12)).apply { rightMargin = dp(4) })
            previewStrip.addView(accentSwatch, LinearLayout.LayoutParams(dp(12), dp(12)))

            val title = TextView(context).apply {
                text = context.getString(themeId.labelRes)
                textSize = 11f
                typeface = outfitTypeface
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val cardTile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                minimumWidth = dp(104)
                minimumHeight = dp(48)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                isClickable = true
                isFocusable = true
                CockpitUiToolkit.attachPressFeedback(this)
                setOnClickListener { onSelect(themeId) }
                addView(previewStrip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
                addView(title)
            }
            map[themeId] = cardTile to title
            row.addView(cardTile, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (idx < themes.lastIndex) rightMargin = dp(6)
            })
        }
        scroll.addView(row)
        return scroll.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
    }

    private fun sectionHeader(label: String): TextView = TextView(context).apply {
        text = label
        textSize = 11f
        typeface = outfitTypeface
        letterSpacing = 0.06f
        setPadding(0, dp(4), 0, dp(4))
        sectionLabels += this
    }

    private fun optionChip(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 11f
        typeface = outfitTypeface
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(8), dp(6), dp(8), dp(6))
        isClickable = true
        isFocusable = true
        CockpitUiToolkit.attachPressFeedback(this)
        setOnClickListener { onClick() }
    }

    private fun stylePill(btn: TextView, selected: Boolean, pillRadius: Float) {
        btn.background = if (selected) {
            palette.primaryCtaDrawable(context, pillRadius)
        } else {
            palette.tonalIconButtonDrawable(context, pillRadius)
        }
        btn.setTextColor(if (selected) palette.ctaText else palette.textPrimary)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}

/**
 * Fullscreen touch-blocking Screen Clean Mode overlay: locks touches on the car display for 5s
 * while wiping the screen, with a long-press early unlock button.
 */
class CarScreenCleanOverlay(
    private val context: Context,
    outfitTypeface: Typeface,
    jakartaTypeface: Typeface,
) {
    private val handler = Handler(Looper.getMainLooper())
    val rootView: FrameLayout
    private val cleanCard: LinearLayout
    private val iconView: ImageView
    private val titleView: TextView
    private lateinit var countdownView: TextView
    private val unlockHintView: TextView

    private var palette: CockpitPalette = CockpitThemes.resolvePalette(context)
    private var secondsLeft = 0

    private val tickRunnable = object : Runnable {
        override fun run() {
            secondsLeft--
            if (secondsLeft <= 0) {
                stop()
            } else {
                countdownView.text = "${secondsLeft}s"
                handler.postDelayed(this, 1_000L)
            }
        }
    }

    init {
        rootView = FrameLayout(context).apply {
            setBackgroundColor(0xEB020611.toInt())
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            // Consume all taps so nothing leaks through while wiping screen
            setOnClickListener { }
        }

        cleanCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(28), dp(32), dp(28))
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 8)
        }
        iconView = ImageView(context).apply {
            setImageResource(R.drawable.ic_clean_screen)
            imageTintList = ColorStateList.valueOf(palette.accent)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        titleView = TextView(context).apply {
            text = context.getString(R.string.cockpit_screen_clean_title)
            textSize = 20f
            typeface = outfitTypeface
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
        }
        countdownView = TextView(context).apply {
            text = "5s"
            textSize = 40f
            typeface = outfitTypeface
            setTextColor(palette.accent)
            gravity = Gravity.CENTER
            CockpitUiToolkit.makeTabular(this)
        }
        unlockHintView = TextView(context).apply {
            text = context.getString(R.string.cockpit_screen_clean_unlock_hint)
            textSize = 13f
            typeface = jakartaTypeface
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            minimumHeight = dp(52)
            setPadding(dp(20), dp(10), dp(20), dp(10))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.attachPressFeedback(this)
            setOnLongClickListener {
                stop()
                true
            }
        }

        cleanCard.addView(iconView, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(12) })
        cleanCard.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        cleanCard.addView(countdownView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(18) })
        cleanCard.addView(unlockHintView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        rootView.addView(cleanCard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        applyPalette(palette)
    }

    fun applyPalette(newPalette: CockpitPalette) {
        palette = newPalette
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()
        cleanCard.background = palette.nativeCardDrawable(context, cardRadius, elevated = true)
        iconView.imageTintList = ColorStateList.valueOf(palette.accent)
        titleView.setTextColor(palette.textPrimary)
        countdownView.setTextColor(palette.accent)
        unlockHintView.setTextColor(palette.textPrimary)
        unlockHintView.background = palette.tonalIconButtonDrawable(context, pillRadius)
    }

    fun start(seconds: Int = 5) {
        handler.removeCallbacks(tickRunnable)
        secondsLeft = seconds.coerceAtLeast(1)
        countdownView.text = "${secondsLeft}s"
        applyPalette(CockpitThemes.resolvePalette(context))
        rootView.visibility = View.VISIBLE
        CockpitUiToolkit.animateModalReveal(cleanCard)
        handler.postDelayed(tickRunnable, 1_000L)
    }

    fun stop() {
        handler.removeCallbacks(tickRunnable)
        rootView.visibility = View.GONE
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
