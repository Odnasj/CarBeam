package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import dev.caraalink.R
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.settings.AppSettings

/**
 * Full-screen HTTPS-only WebView Presentation with non-overflowing automotive control bar,
 * hardware-accelerated WebView + transparent video poster via [CarWebHelper], overscan safe edges,
 * interactive error recovery overlay, and phone Remote & Keyboard command handling.
 */
class CarWebPresentation(
    context: Context,
    display: Display,
    private val initialUrl: String,
    private val onReturnAa: () -> Unit,
    private val onOpenCockpit: () -> Unit = {},
) : Presentation(context, display) {

    private val main = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var muted = false
    private lateinit var muteButton: TextView
    private lateinit var audioBtn: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorOverlay: LinearLayout
    private lateinit var palette: CockpitPalette

    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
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
            setBackgroundColor(palette.headerSurface)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        val controlsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val cockpitBtn = pillButton(context.getString(R.string.cockpit_tab_apps), palette.accentSoft, palette.accent, bold = true) {
            onOpenCockpit()
        }
        val backBtn = pillButton(context.getString(R.string.action_back), palette.cardSurface, palette.textPrimary) {
            goBackOrCockpit()
        }
        val playPauseBtn = pillButton("⏯", palette.cardSurface, palette.textPrimary, bold = true) {
            togglePlayPause()
        }
        val reloadBtn = pillButton(context.getString(R.string.action_reload), palette.cardSurface, palette.textPrimary) {
            errorOverlay.visibility = View.GONE
            webView?.reload()
        }
        muteButton = pillButton(context.getString(R.string.action_mute), palette.cardSurface, palette.textPrimary) {
            toggleMute()
        }
        audioBtn = pillButton("BT", palette.cardSurface, palette.success, bold = true) {
            CarAudioRouter.toggleQuickBluetoothRoute(context)
            updateAudioPill()
        }

        controlsRow.addView(cockpitBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(backBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(playPauseBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(reloadBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(muteButton, spacedMargin(right = dp(6)))
        controlsRow.addView(audioBtn, spacedMargin(right = dp(10)))

        for ((label, url) in QUICK_WEB_PRESETS) {
            val presetBtn = pillButton(label, palette.cardElevated, palette.textPrimary) {
                loadSafeUrl(url)
            }
            controlsRow.addView(presetBtn, spacedMargin(right = dp(6)))
        }
        controlsScroll.addView(controlsRow)

        val returnAaBtn = pillButton(context.getString(R.string.streaming_return_aa), palette.ctaBg, palette.ctaText, bold = true) {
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
            progressTintList = ColorStateList.valueOf(palette.accent)
            progressBackgroundTintList = ColorStateList.valueOf(palette.cardSurface)
        }

        val webFrame = FrameLayout(context)
        val wv = WebView(context)
        CarWebHelper.configure(
            webView = wv,
            backgroundColor = palette.bgBottom,
            onProgress = { newProgress ->
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            },
            onPageFinished = {
                progressBar.visibility = View.GONE
                if (muted) CarWebHelper.applyMuteState(webView, true)
                syncWebMediaStatus()
            },
            onMainFrameError = {
                progressBar.visibility = View.GONE
                errorOverlay.visibility = View.VISIBLE
            },
        )
        webView = wv

        errorOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(palette.bgBottom)
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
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
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
        }
        val errButtons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val retryBtn = pillButton(context.getString(R.string.cockpit_web_retry), palette.ctaBg, palette.ctaText, bold = true) {
            errorOverlay.visibility = View.GONE
            webView?.reload()
        }
        val backAppsBtn = pillButton(context.getString(R.string.cockpit_web_back_apps), palette.cardSurface, palette.textPrimary) {
            onOpenCockpit()
        }
        errButtons.addView(retryBtn, spacedMargin(right = dp(10)))
        errButtons.addView(backAppsBtn)
        errorOverlay.addView(errTitle)
        errorOverlay.addView(errHint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(16)
        })
        errorOverlay.addView(errButtons)

        webFrame.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        webFrame.addView(errorOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))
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
                    onOpenCockpit()
                }
            }
        }

        updateAudioPill()
        loadSafeUrl(initialUrl)
        main.postDelayed(statusSyncTick, 1_500L)
    }

    private fun goBackOrCockpit() {
        val wv = webView ?: return
        if (wv.canGoBack()) wv.goBack() else onOpenCockpit()
    }

    private fun loadSafeUrl(raw: String) {
        val safeUri = runCatching { Uri.parse(raw) }.getOrNull()
        if (safeUri?.scheme?.equals("https", ignoreCase = true) == true) {
            errorOverlay.visibility = View.GONE
            CarMediaBridge.updateMode(CarDisplay.Mode.MEDIA_WEB, safeUri.toString())
            webView?.loadUrl(safeUri.toString())
        }
    }

    private fun togglePlayPause() {
        CarWebHelper.togglePlayPause(webView, muted) { title, playing ->
            CarMediaBridge.updateWebStatus(title, playing, muted)
        }
    }

    private fun toggleMute() {
        muted = !muted
        CarWebHelper.applyMuteState(webView, muted)
        muteButton.text = context.getString(if (muted) R.string.action_unmute else R.string.action_mute)
        CarMediaBridge.updateWebStatus(
            title = webView?.title,
            playing = CarMediaBridge.state.value.webPlaying,
            muted = muted,
        )
        syncWebMediaStatus()
    }

    private fun syncWebMediaStatus() {
        CarWebHelper.queryPlayingState(webView) { title, playing ->
            CarMediaBridge.updateWebStatus(title, playing, muted)
        }
    }

    private fun updateAudioPill() {
        val audio = CarAudioRouter.state.value
        val btActive = audio.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
            audio.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
        audioBtn.text = if (btActive) {
            "BT · ${(audio.bluetoothDeviceName ?: "Auto").take(12)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        audioBtn.setTextColor(if (btActive) palette.success else palette.warning)
    }

    override fun dismiss() {
        main.removeCallbacks(statusSyncTick)
        CarMediaBridge.unbindWebController()
        webView?.let { wv ->
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.destroy()
        }
        webView = null
        super.dismiss()
    }

    private fun pillButton(
        label: String,
        bgColor: Int,
        fgColor: Int,
        bold: Boolean = false,
        onClick: () -> Unit,
    ) = TextView(context).apply {
        text = label
        textSize = 13f
        setTextColor(fgColor)
        typeface = if (bold) outfitTypeface else Typeface.DEFAULT
        setPadding(dp(14), dp(8), dp(14), dp(8))
        minHeight = dp(48)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(bgColor)
            setStroke(2, palette.cardBorder)
            cornerRadius = dp(12).toFloat()
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun spacedMargin(right: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = right
        }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        val QUICK_WEB_PRESETS = listOf(
            "YouTube" to "https://m.youtube.com",
            "YT Music" to "https://music.youtube.com",
            "Maps" to "https://maps.google.com",
            "Waze" to "https://www.waze.com/live-map",
            "Twitch" to "https://m.twitch.tv",
            "Plex" to "https://app.plex.tv",
        )
    }
}
