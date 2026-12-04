package dev.caraalink.video

import android.content.Context
import android.content.res.ColorStateList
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
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Modular 38% side/bottom cockpit telemetry, enriched media player, clock & weather strip
 * rendered alongside live Android Auto or embedded Web/Maps in Dual-Zone Split View (`62% / 38%`).
 */
class CarCockpitSplitPane(
    private val context: Context,
    private val onSelectPrimarySource: (useWeb: Boolean) -> Unit,
    private val onRefreshWeather: () -> Unit,
    private val onToggleAudioRoute: () -> Unit,
) {
    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private var palette: CockpitPalette = CockpitThemes.resolvePalette(context)
    private var preferWebSource: Boolean = false

    val rootView: ScrollView

    private val sourceCard: LinearLayout
    private val srcAaBtn: TextView
    private val srcWebBtn: TextView

    private val driveCard: LinearLayout
    private val speedValueView: TextView
    private val speedUnitView: TextView
    private val speedSourceBadge: TextView
    private val speedLimitBadge: TextView
    private val tripSummaryView: TextView

    private val mediaCard: LinearLayout
    private val mediaArtImage: ImageView
    private val mediaTitleView: TextView
    private val mediaArtistView: TextView
    private val equalizerView: EqualizerBarsView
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
    private val btPill: TextView

    private val clockWeatherCard: LinearLayout
    private val clockView: TextView
    private val dateView: TextView
    private val weatherEmblem: WeatherEmblemView
    private val weatherTempView: TextView
    private val weatherDescView: TextView

    init {
        val stack = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Source Switcher Card (AA vs Web inside 62% main zone)
        sourceCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        srcAaBtn = sourceChip(context.getString(R.string.cockpit_tab_aa)) {
            preferWebSource = false
            applySourceStyles()
            onSelectPrimarySource(false)
        }
        srcWebBtn = sourceChip(context.getString(R.string.cockpit_split_web_source)) {
            preferWebSource = true
            applySourceStyles()
            onSelectPrimarySource(true)
        }
        sourceCard.addView(srcAaBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        sourceCard.addView(srcWebBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Compact Speed & Trip Card
        driveCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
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
            textSize = 11f
            typeface = jakartaTypeface
        }
        speedSourceBadge = TextView(context).apply {
            textSize = 9f
            typeface = outfitTypeface
            visibility = View.GONE
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        speedLimitBadge = TextView(context).apply {
            textSize = 9f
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

        tripSummaryView = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        driveCard.addView(speedRow)
        driveCard.addView(tripSummaryView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        // Enriched Media Player Card
        mediaCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
        equalizerView = EqualizerBarsView(context)
        mediaTop.addView(mediaArtImage, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(8) })
        mediaTop.addView(mediaTitles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        mediaTop.addView(equalizerView, LinearLayout.LayoutParams(dp(24), dp(18)))

        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
        }
        elapsedText = TextView(context).apply {
            text = "00:00"
            textSize = 10f
            typeface = jakartaTypeface
            maxLines = 1
        }
        durationText = TextView(context).apply {
            text = "00:00"
            textSize = 10f
            typeface = jakartaTypeface
            maxLines = 1
        }
        progressRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(elapsedText)
            addView(progressBar, LinearLayout.LayoutParams(0, dp(4), 1f).apply {
                leftMargin = dp(6)
                rightMargin = dp(6)
            })
            addView(durationText)
        }

        val mediaBtns = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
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

        mediaBtns.addView(prevBtnFrame, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        mediaBtns.addView(playPauseBtnFrame, LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { rightMargin = dp(6) })
        mediaBtns.addView(nextBtnFrame, LinearLayout.LayoutParams(0, dp(48), 1f))

        btPill = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minHeight = dp(38)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { onToggleAudioRoute() }
        }

        mediaCard.addView(mediaTop)
        mediaCard.addView(progressRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        mediaCard.addView(mediaBtns, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
        mediaCard.addView(btPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Compact Clock & Weather Card
        clockWeatherCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { onRefreshWeather() }
        }
        val clockCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        clockView = TextView(context).apply {
            text = "--:--"
            textSize = 24f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
        }
        dateView = TextView(context).apply {
            textSize = 11f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        clockCol.addView(clockView)
        clockCol.addView(dateView)

        val weatherCluster = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weatherEmblem = WeatherEmblemView(context)
        val wCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        weatherTempView = TextView(context).apply {
            text = "--°"
            textSize = 18f
            typeface = outfitTypeface
            includeFontPadding = false
            maxLines = 1
        }
        weatherDescView = TextView(context).apply {
            textSize = 10f
            typeface = jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        wCol.addView(weatherTempView)
        wCol.addView(weatherDescView)
        weatherCluster.addView(weatherEmblem, LinearLayout.LayoutParams(dp(32), dp(32)).apply { rightMargin = dp(6) })
        weatherCluster.addView(wCol)

        clockWeatherCard.addView(clockCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        clockWeatherCard.addView(weatherCluster)

        stack.addView(sourceCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        stack.addView(driveCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        stack.addView(mediaCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        stack.addView(clockWeatherCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        rootView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            visibility = View.GONE
            addView(stack, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    fun setPrimarySource(useWeb: Boolean) {
        if (preferWebSource != useWeb) {
            preferWebSource = useWeb
            applySourceStyles()
        }
    }

    fun applyPalette(newPalette: CockpitPalette) {
        palette = newPalette
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()

        sourceCard.background = palette.glassCardDrawable(pillRadius, elevated = true)
        applySourceStyles()

        driveCard.background = palette.glassCardDrawable(cardRadius)
        speedUnitView.setTextColor(palette.textSecondary)
        tripSummaryView.setTextColor(palette.textSecondary)

        mediaCard.background = palette.glassCardDrawable(cardRadius)
        mediaArtImage.background = GradientDrawable().apply {
            setColor(palette.accentSoft)
            setStroke(1, palette.cardBorder)
            cornerRadius = dp(10).toFloat()
        }
        mediaTitleView.setTextColor(palette.textPrimary)
        mediaArtistView.setTextColor(palette.textSecondary)
        elapsedText.setTextColor(palette.textSecondary)
        durationText.setTextColor(palette.textSecondary)
        progressBar.progressTintList = ColorStateList.valueOf(palette.accent)
        progressBar.progressBackgroundTintList = ColorStateList.valueOf(palette.cardBorder)
        equalizerView.palette = palette
        styleTransportBtn(prevBtnFrame, prevBtnIcon, highlighted = false)
        styleTransportBtn(playPauseBtnFrame, playPauseBtnIcon, highlighted = true)
        styleTransportBtn(nextBtnFrame, nextBtnIcon, highlighted = false)

        clockWeatherCard.background = palette.glassCardDrawable(cardRadius)
        clockView.setTextColor(palette.textPrimary)
        dateView.setTextColor(palette.textSecondary)
        weatherEmblem.palette = palette
        weatherTempView.setTextColor(palette.textPrimary)
        weatherDescView.setTextColor(palette.textSecondary)
    }

    fun tickAnimations() {
        equalizerView.stepAnimation()
    }

    fun refreshDynamicValues(
        telemetry: CockpitTelemetryState,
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
        tripSummaryView.text = context.getString(R.string.cockpit_trip_summary, distStr, durStr, avgVal)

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
            val posMs = mediaMeta.currentPositionMs()
            elapsedText.text = NowPlayingMetadata.formatDurationMs(posMs)
            durationText.text = NowPlayingMetadata.formatDurationMs(mediaMeta.durationMs)
            progressBar.progress = (mediaMeta.currentProgressFraction() * 1000f).roundToInt().coerceIn(0, 1000)
        } else {
            progressRow.visibility = View.GONE
        }
        equalizerView.isPlaying = isPlaying
        playPauseBtnIcon.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow)

        val btActive = audioTarget == AudioOutputTarget.BLUETOOTH_A2DP || audioTarget == AudioOutputTarget.BLUETOOTH_BLE
        val btLabel = if (btActive) {
            "BT · ${(btDeviceName ?: "Auto").take(12)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        val btTint = if (btActive) palette.success else palette.warning
        btPill.text = btLabel
        btPill.setTextColor(btTint)
        btPill.background = GradientDrawable().apply {
            setColor(palette.cardElevated)
            setStroke(2, btTint)
            cornerRadius = dp(palette.pillCornerDp).toFloat()
        }

        clockView.text = telemetry.clockText.ifBlank { "--:--" }
        dateView.text = telemetry.dateText
        weatherEmblem.condition = weatherCondition
        weatherTempView.text = tempText
        weatherDescView.text = weatherDescText
    }

    private fun applySourceStyles() {
        styleSourceChip(srcAaBtn, selected = !preferWebSource)
        styleSourceChip(srcWebBtn, selected = preferWebSource)
    }

    private fun styleSourceChip(chip: TextView, selected: Boolean) {
        chip.background = GradientDrawable().apply {
            setColor(if (selected) palette.ctaBg else palette.cardElevated)
            setStroke(2, if (selected) palette.ctaBg else palette.cardBorder)
            cornerRadius = dp(palette.pillCornerDp).toFloat()
        }
        chip.setTextColor(if (selected) palette.ctaText else palette.textPrimary)
    }

    private fun sourceChip(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 12f
        typeface = outfitTypeface
        gravity = Gravity.CENTER
        minHeight = dp(40)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun transportBtn(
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
            addView(icon, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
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
