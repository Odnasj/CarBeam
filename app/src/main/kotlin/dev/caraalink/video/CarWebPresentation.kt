package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import dev.caraalink.R
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.settings.AppSettings

/**
 * Full-screen HTTPS-only WebView Presentation with native automotive icon+CTA control bar,
 * Brave-style Ad & Tracker Shield (`CarWebShield`), dynamic Chrome Mobile/Desktop UA routing
 * for `m.youtube.com` and `music.youtube.com`, HTML5 fullscreen video layer, and WebRemote handling.
 */
class CarWebPresentation(
    context: Context,
    display: Display,
    private val initialUrl: String,
    private val onReturnAa: () -> Unit,
    private val onOpenCockpit: (() -> Unit)? = null,
) : Presentation(context, display) {

    private val main = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var muted = false
    private var shieldEnabled = true
    private var blockedAdsCount = 0

    private lateinit var playPauseIcon: ImageView
    private lateinit var muteIcon: ImageView
    private lateinit var muteBtnFrame: FrameLayout
    private lateinit var shieldBtn: LinearLayout
    private lateinit var shieldIcon: ImageView
    private lateinit var shieldLabel: TextView
    private lateinit var audioBtn: LinearLayout
    private lateinit var audioIcon: ImageView
    private lateinit var audioLabel: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var customVideoOverlay: FrameLayout
    private var activeCustomViewCallback: WebChromeClient.CustomViewCallback? = null
    private lateinit var errorOverlay: FrameLayout
    private lateinit var errorCard: LinearLayout
    private lateinit var palette: CockpitPalette

    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private val statusSyncTick = object : Runnable {
        override fun run() {
            syncWebMediaStatus()
            updateAudioPill()
            main.postDelayed(this, 2_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CarAudioRouter.startMonitoring(context)
        palette = CockpitThemes.resolvePalette(context)
        val overscan = AppSettings.carOverscan(context)
        val pillRadius = dp(palette.pillCornerDp).toFloat()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bgBottom)
            if (overscan.hasAny) {
                setPadding(dp(overscan.left), dp(overscan.top), dp(overscan.right), dp(overscan.bottom))
            }
        }

        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = palette.nativeCardDrawable(
                context = context,
                cornerRadiusPx = 0f,
                strokeColor = palette.hairlineColor(),
            )
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        CockpitUiToolkit.applyCardDepth(bar, context, elevationDp = 4)

        val controlsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val cockpitBtn = onOpenCockpit?.let { openCockpit ->
            iconLabelPill(
                iconRes = R.drawable.ic_apps_grid,
                label = context.getString(R.string.cockpit_tab_apps),
                bg = palette.tonalIconButtonDrawable(context, pillRadius, active = true),
                iconTint = palette.accent,
                fg = palette.textPrimary,
                bold = true,
            ) {
                openCockpit()
            }.first
        }
        val (backBtn, _) = compactIconBtn(
            iconRes = R.drawable.ic_arrow_back,
            desc = context.getString(R.string.action_back),
            bg = palette.tonalIconButtonDrawable(context, pillRadius, circular = true),
            tint = palette.textPrimary,
        ) {
            goBackOrCockpit()
        }
        val (playBtn, playIc) = compactIconBtn(
            iconRes = R.drawable.ic_play_arrow,
            desc = context.getString(R.string.cockpit_media_play_pause),
            bg = palette.primaryCtaDrawable(context, dp(24).toFloat()),
            tint = palette.ctaText,
            elevationDp = 3,
        ) {
            togglePlayPause()
        }
        playPauseIcon = playIc

        val (reloadBtn, _) = compactIconBtn(
            iconRes = R.drawable.ic_refresh,
            desc = context.getString(R.string.action_reload),
            bg = palette.tonalIconButtonDrawable(context, pillRadius, circular = true),
            tint = palette.textPrimary,
        ) {
            errorOverlay.visibility = View.GONE
            webView?.reload()
        }
        val (mFrame, mIc) = compactIconBtn(
            iconRes = R.drawable.ic_volume_up,
            desc = context.getString(R.string.action_mute),
            bg = palette.tonalIconButtonDrawable(context, pillRadius, circular = true),
            tint = palette.textPrimary,
        ) {
            toggleMute()
        }
        muteBtnFrame = mFrame
        muteIcon = mIc

        val (sBtn, sIc, sLbl) = iconLabelPill(
            iconRes = R.drawable.ic_shield,
            label = context.getString(R.string.cockpit_shield_on),
            desc = context.getString(R.string.cockpit_shield_desc),
            bg = palette.tonalIconButtonDrawable(context, pillRadius, active = true),
            iconTint = palette.success,
            fg = palette.textPrimary,
            bold = true,
        ) {
            toggleShield()
        }
        shieldBtn = sBtn
        shieldIcon = sIc
        shieldLabel = sLbl

        val (aBtn, aIc, aLbl) = iconLabelPill(
            iconRes = R.drawable.ic_headphones,
            label = "BT",
            bg = palette.interactiveSurfaceDrawable(context, palette.cardElevated, palette.success, pillRadius),
            iconTint = palette.success,
            fg = palette.success,
            bold = true,
        ) {
            CarAudioRouter.toggleQuickBluetoothRoute(context)
            updateAudioPill()
        }
        audioBtn = aBtn
        audioIcon = aIc
        audioLabel = aLbl

        if (cockpitBtn != null) {
            controlsRow.addView(cockpitBtn, spacedMargin(right = dp(6)))
        }
        controlsRow.addView(backBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(playBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(reloadBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(muteBtnFrame, spacedMargin(right = dp(6)))
        controlsRow.addView(shieldBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(audioBtn, spacedMargin(right = dp(10)))

        for (preset in QUICK_WEB_PRESETS) {
            val (presetBtn, _, _) = iconLabelPill(
                iconRes = preset.iconRes,
                label = preset.label,
                bg = palette.interactiveSurfaceDrawable(context, palette.cardElevated, palette.hairlineColor(), pillRadius),
                iconTint = null,
                fg = palette.textPrimary,
                bold = false,
            ) {
                loadSafeUrl(preset.url)
            }
            controlsRow.addView(presetBtn, spacedMargin(right = dp(6)))
        }
        controlsScroll.addView(controlsRow)

        val (returnAaBtn, _, _) = iconLabelPill(
            iconRes = R.drawable.ic_brand_aa,
            label = context.getString(R.string.streaming_return_aa),
            bg = palette.primaryCtaDrawable(context, pillRadius),
            iconTint = null,
            fg = palette.ctaText,
            bold = true,
            elevationDp = 3,
        ) {
            onReturnAa()
        }

        bar.addView(controlsScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(8)
        })
        bar.addView(returnAaBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        CockpitUiToolkit.styleCapsuleProgressBar(progressBar, palette, context)

        val webFrame = FrameLayout(context)
        val wv = WebView(context)
        customVideoOverlay = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }

        CarWebHelper.configure(
            webView = wv,
            backgroundColor = palette.bgBottom,
            onProgress = { newProgress ->
                if (webView == null) return@configure
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            },
            onPageFinished = {
                if (webView == null) return@configure
                progressBar.visibility = View.GONE
                if (muted) CarWebHelper.applyMuteState(webView, true)
                syncWebMediaStatus()
            },
            onMainFrameError = {
                progressBar.visibility = View.GONE
                errorOverlay.visibility = View.VISIBLE
            },
            onBlockedCountChanged = { count ->
                blockedAdsCount = count
                refreshShieldButton()
            },
            onShowCustomView = { view, callback ->
                activeCustomViewCallback?.onCustomViewHidden()
                activeCustomViewCallback = callback
                customVideoOverlay.removeAllViews()
                customVideoOverlay.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                customVideoOverlay.visibility = View.VISIBLE
            },
            onHideCustomView = {
                customVideoOverlay.removeAllViews()
                customVideoOverlay.visibility = View.GONE
                activeCustomViewCallback?.onCustomViewHidden()
                activeCustomViewCallback = null
            },
        )
        webView = wv

        errorOverlay = FrameLayout(context).apply {
            setBackgroundColor(
                Color.argb(
                    if (palette.isLight) 170 else 190,
                    Color.red(palette.bgBottom),
                    Color.green(palette.bgBottom),
                    Color.blue(palette.bgBottom),
                ),
            )
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        errorCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(22), dp(26), dp(22))
            background = palette.nativeCardDrawable(
                context = context,
                cornerRadiusPx = dp(palette.cardCornerDp).toFloat(),
                elevated = true,
                strokeColor = palette.hairlineColor(),
            )
        }
        CockpitUiToolkit.applyCardDepth(errorCard, context, elevationDp = 8)
        val errTitle = TextView(context).apply {
            text = context.getString(R.string.cockpit_web_error_title)
            textSize = 18f
            typeface = outfitTypeface
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
        }
        val errHint = TextView(context).apply {
            text = context.getString(R.string.cockpit_web_error_hint)
            textSize = 13f
            typeface = jakartaTypeface
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            maxWidth = dp(360)
        }
        val errButtons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val (retryBtn, _, _) = iconLabelPill(
            iconRes = R.drawable.ic_refresh,
            label = context.getString(R.string.cockpit_web_retry),
            bg = palette.primaryCtaDrawable(context, pillRadius),
            iconTint = palette.ctaText,
            fg = palette.ctaText,
            bold = true,
            elevationDp = 3,
        ) {
            errorOverlay.visibility = View.GONE
            webView?.reload()
        }
        val (backAppsBtn, _, _) = if (onOpenCockpit != null) {
            iconLabelPill(
                iconRes = R.drawable.ic_apps_grid,
                label = context.getString(R.string.cockpit_web_back_apps),
                bg = palette.tonalIconButtonDrawable(context, pillRadius),
                iconTint = palette.accent,
                fg = palette.textPrimary,
                bold = true,
            ) {
                onOpenCockpit.invoke()
            }
        } else {
            iconLabelPill(
                iconRes = R.drawable.ic_brand_aa,
                label = context.getString(R.string.streaming_return_aa),
                bg = palette.tonalIconButtonDrawable(context, pillRadius),
                iconTint = palette.accent,
                fg = palette.textPrimary,
                bold = true,
            ) {
                onReturnAa()
            }
        }
        errButtons.addView(retryBtn, spacedMargin(right = dp(10)))
        errButtons.addView(backAppsBtn)
        errorCard.addView(errTitle)
        errorCard.addView(errHint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(16)
        })
        errorCard.addView(errButtons)
        errorOverlay.addView(
            errorCard,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )

        webFrame.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        webFrame.addView(errorOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        webFrame.addView(customVideoOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)))
        root.addView(webFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        CarMediaBridge.bindWebController { cmd ->
            main.post {
                when (cmd) {
                    WebMediaCommand.PLAY_PAUSE -> togglePlayPause()
                    WebMediaCommand.TOGGLE_MUTE -> toggleMute()
                    WebMediaCommand.RELOAD -> {
                        errorOverlay.visibility = View.GONE
                        webView?.reload()
                    }
                    WebMediaCommand.BACK -> goBackOrCockpit()
                }
            }
        }
        CarMediaBridge.bindWebRemoteController { cmd ->
            main.post {
                CarWebHelper.dispatchRemoteCommand(webView, cmd) {
                    (onOpenCockpit ?: onReturnAa).invoke()
                }
            }
        }

        refreshShieldButton()
        updateAudioPill()
        loadSafeUrl(initialUrl)
        main.postDelayed(statusSyncTick, 1_500L)
    }

    private fun goBackOrCockpit() {
        val wv = webView ?: return
        if (wv.canGoBack()) wv.goBack() else (onOpenCockpit ?: onReturnAa).invoke()
    }

    private fun loadSafeUrl(raw: String) {
        val safeUri = runCatching { Uri.parse(raw) }.getOrNull()
        if (safeUri?.scheme?.equals("https", ignoreCase = true) == true) {
            errorOverlay.visibility = View.GONE
            CarMediaBridge.updateMode(CarDisplay.Mode.MEDIA_WEB, safeUri.toString())
            CarWebHelper.prepareAndLoadUrl(webView, safeUri.toString())
        }
    }

    private fun togglePlayPause() {
        CarWebHelper.togglePlayPause(webView, muted) { title, playing ->
            playPauseIcon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow)
            CarMediaBridge.updateWebStatus(title, playing, muted)
        }
    }

    private fun toggleMute() {
        muted = !muted
        CarWebHelper.applyMuteState(webView, muted)
        muteIcon.setImageResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up)
        val pillRadius = dp(palette.pillCornerDp).toFloat()
        muteBtnFrame.background = palette.tonalIconButtonDrawable(context, pillRadius, active = muted, circular = true)
        muteIcon.imageTintList = ColorStateList.valueOf(if (muted) palette.accent else palette.textPrimary)
        CarMediaBridge.updateWebStatus(
            title = webView?.title,
            playing = CarMediaBridge.state.value.webPlaying,
            muted = muted,
        )
        syncWebMediaStatus()
    }

    private fun toggleShield() {
        shieldEnabled = !shieldEnabled
        CarWebHelper.setAdShieldEnabled(webView, shieldEnabled)
        refreshShieldButton()
        webView?.reload()
    }

    private fun refreshShieldButton() {
        val baseLabel = context.getString(
            if (shieldEnabled) R.string.cockpit_shield_on else R.string.cockpit_shield_off,
        )
        shieldLabel.text = if (shieldEnabled && blockedAdsCount > 0) {
            "$baseLabel · $blockedAdsCount"
        } else {
            baseLabel
        }
        val tint = if (shieldEnabled) palette.success else palette.textSecondary
        shieldBtn.background = palette.tonalIconButtonDrawable(
            context = context,
            cornerRadiusPx = dp(palette.pillCornerDp).toFloat(),
            active = shieldEnabled,
        )
        shieldIcon.imageTintList = ColorStateList.valueOf(tint)
        shieldLabel.setTextColor(if (shieldEnabled) palette.textPrimary else palette.textSecondary)
    }

    private fun syncWebMediaStatus() {
        CarWebHelper.queryPlayingState(webView) { title, playing ->
            playPauseIcon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow)
            CarMediaBridge.updateWebStatus(title, playing, muted)
        }
    }

    private fun updateAudioPill() {
        val audio = CarAudioRouter.state.value
        val btActive = audio.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
            audio.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
        audioLabel.text = if (btActive) {
            "BT · ${(audio.bluetoothDeviceName ?: "Auto").take(12)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        val tint = if (btActive) palette.success else palette.warning
        audioLabel.setTextColor(tint)
        audioIcon.imageTintList = ColorStateList.valueOf(tint)
        audioBtn.background = palette.interactiveSurfaceDrawable(
            context = context,
            bgColor = palette.cardElevated,
            strokeColor = tint,
            cornerRadiusPx = dp(palette.pillCornerDp).toFloat(),
        )
    }

    override fun dismiss() {
        main.removeCallbacksAndMessages(null)
        CarMediaBridge.unbindWebController()
        customVideoOverlay.removeAllViews()
        runCatching { activeCustomViewCallback?.onCustomViewHidden() }
        activeCustomViewCallback = null
        val wv = webView
        webView = null
        wv?.let {
            it.stopLoading()
            it.loadUrl("about:blank")
            it.destroy()
        }
        super.dismiss()
    }

    private fun compactIconBtn(
        iconRes: Int,
        desc: String,
        bg: android.graphics.drawable.Drawable,
        tint: Int,
        elevationDp: Int = 0,
        onClick: () -> Unit,
    ): Pair<FrameLayout, ImageView> {
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(tint)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = desc
        }
        val frame = FrameLayout(context).apply {
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            background = bg
            if (elevationDp > 0) elevation = dp(elevationDp).toFloat()
            isClickable = true
            isFocusable = true
            contentDescription = desc
            setOnClickListener { onClick() }
            addView(icon, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        CockpitUiToolkit.attachPressFeedback(frame, pressScale = 0.92f)
        return frame to icon
    }

    private fun iconLabelPill(
        iconRes: Int,
        label: String,
        bg: android.graphics.drawable.Drawable,
        iconTint: Int?,
        fg: Int,
        bold: Boolean = false,
        desc: String = label,
        elevationDp: Int = 0,
        onClick: () -> Unit,
    ): Triple<LinearLayout, ImageView, TextView> {
        val ic = ImageView(context).apply {
            setImageResource(iconRes)
            if (iconTint != null) imageTintList = ColorStateList.valueOf(iconTint)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        val txt = TextView(context).apply {
            text = label
            textSize = 12.5f
            setTextColor(fg)
            typeface = if (bold) outfitTypeface else jakartaTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(14), dp(8))
            background = bg
            if (elevationDp > 0) elevation = dp(elevationDp).toFloat()
            contentDescription = desc
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            addView(ic, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(6) })
            addView(txt)
        }
        CockpitUiToolkit.attachPressFeedback(pill)
        return Triple(pill, ic, txt)
    }

    private fun spacedMargin(right: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = right
        }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private data class WebPreset(val label: String, val url: String, val iconRes: Int)

    private companion object {
        val QUICK_WEB_PRESETS = listOf(
            WebPreset("YouTube", "https://m.youtube.com", R.drawable.ic_brand_youtube),
            WebPreset("YT Music", "https://music.youtube.com", R.drawable.ic_brand_yt_music),
            WebPreset("Maps", "https://maps.google.com", R.drawable.ic_brand_maps),
            WebPreset("Waze", "https://www.waze.com/live-map", R.drawable.ic_brand_waze),
            WebPreset("Twitch", "https://m.twitch.tv", R.drawable.ic_brand_twitch),
            WebPreset("Plex", "https://app.plex.tv", R.drawable.ic_brand_plex),
        )
    }
}
