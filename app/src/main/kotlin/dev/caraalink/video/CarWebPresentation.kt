package dev.caraalink.video

import android.annotation.SuppressLint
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
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.CarAudioRouter

/**
 * Car-screen Presentation showing an HTTPS-only WebView with an automotive control bar:
 * - Cockpit Home launcher button + Return-to-Android-Auto button
 * - Touch-friendly playback controls (Back, Play/Pause, Reload, Mute)
 * - Live Bluetooth audio output indicator & 1-tap toggle
 * - Quick web-player switcher pills (YouTube, YT Music, Twitch, Plex)
 * - Slim top loading progress bar + error recovery banner + phone Now Playing sync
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
    private lateinit var errorBanner: TextView

    private val statusSyncTick = object : Runnable {
        override fun run() {
            syncWebMediaStatus()
            updateAudioPill()
            main.postDelayed(this, 2_000L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CarAudioRouter.startMonitoring(context)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BACKGROUND)
        }

        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(SURFACE)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val controlsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val cockpitBtn = pillButton(context.getString(R.string.cockpit_split_mode), PRESET_BG, CYAN, bold = true) {
            onOpenCockpit()
        }
        val backBtn = pillButton(context.getString(R.string.action_back), TRACK, TEXT) {
            goBackOrCockpit()
        }
        val playPauseBtn = pillButton("⏯", TRACK, TEXT, bold = true) {
            togglePlayPause()
        }
        val reloadBtn = pillButton(context.getString(R.string.action_reload), TRACK, TEXT) {
            errorBanner.visibility = View.GONE
            webView?.reload()
        }
        muteButton = pillButton(context.getString(R.string.action_mute), TRACK, TEXT) {
            toggleMute()
        }
        audioBtn = pillButton("BT", TRACK, EMERALD, bold = true) {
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
            val presetBtn = pillButton(label, PRESET_BG, TEXT) {
                loadSafeUrl(url)
            }
            controlsRow.addView(presetBtn, spacedMargin(right = dp(6)))
        }
        controlsScroll.addView(controlsRow)

        val noticeView = TextView(context).apply {
            text = context.getString(R.string.streaming_parked_notice)
            textSize = 11f
            setTextColor(AMBER)
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }

        val returnAaBtn = pillButton(context.getString(R.string.streaming_return_aa), TEAL, ON_TEAL, bold = true) {
            onReturnAa()
        }

        bar.addView(controlsScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f))
        bar.addView(noticeView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.55f))
        bar.addView(returnAaBtn)

        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            progressTintList = ColorStateList.valueOf(TEAL)
            progressBackgroundTintList = ColorStateList.valueOf(SURFACE)
        }

        errorBanner = TextView(context).apply {
            text = context.getString(R.string.streaming_web_error)
            textSize = 13f
            setTextColor(AMBER)
            setBackgroundColor(ERROR_BG)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
            isClickable = true
            setOnClickListener {
                visibility = View.GONE
                webView?.reload()
            }
        }

        val wv = WebView(context).apply {
            setBackgroundColor(BACKGROUND)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar.progress = newProgress
                    progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val scheme = request?.url?.scheme?.lowercase()
                    return scheme != "https"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    progressBar.visibility = View.GONE
                    if (muted) applyMuteState()
                    syncWebMediaStatus()
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) {
                        errorBanner.visibility = View.VISIBLE
                    }
                }
            }
        }
        webView = wv

        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))
        root.addView(errorBanner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(wv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        CarMediaBridge.bindWebController { cmd ->
            main.post {
                when (cmd) {
                    WebMediaCommand.PLAY_PAUSE -> togglePlayPause()
                    WebMediaCommand.TOGGLE_MUTE -> toggleMute()
                    WebMediaCommand.RELOAD -> {
                        errorBanner.visibility = View.GONE
                        webView?.reload()
                    }
                    WebMediaCommand.BACK -> goBackOrCockpit()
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
            errorBanner.visibility = View.GONE
            CarMediaBridge.updateMode(CarDisplay.Mode.MEDIA_WEB, safeUri.toString())
            webView?.loadUrl(safeUri.toString())
        }
    }

    private fun togglePlayPause() {
        val js = "(function(){var m=document.querySelector('video,audio');if(m){if(m.paused){m.play();}else{m.pause();}return !m.paused;}return false;})();"
        webView?.evaluateJavascript(js) { res ->
            val playing = res == "true"
            CarMediaBridge.updateWebStatus(webView?.title, playing, muted)
        }
    }

    private fun toggleMute() {
        muted = !muted
        applyMuteState()
        muteButton.text = context.getString(if (muted) R.string.action_unmute else R.string.action_mute)
        CarMediaBridge.updateWebStatus(
            title = webView?.title,
            playing = CarMediaBridge.state.value.webPlaying,
            muted = muted,
        )
        syncWebMediaStatus()
    }

    private fun applyMuteState() {
        val js = "document.querySelectorAll('video,audio').forEach(function(m){m.muted=$muted;});"
        webView?.evaluateJavascript(js, null)
    }

    private fun syncWebMediaStatus() {
        val wv = webView ?: return
        val title = wv.title
        wv.evaluateJavascript("(function(){var m=document.querySelector('video,audio');return m?!m.paused:false;})();") { res ->
            val playing = res == "true"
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
        audioBtn.setTextColor(if (btActive) EMERALD else AMBER)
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
        textSize = 14f
        setTextColor(fgColor)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(16), dp(10), dp(16), dp(10))
        minHeight = dp(48)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(bgColor)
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
        val BACKGROUND = Color.parseColor("#0A0C15")
        val SURFACE = Color.parseColor("#161B2E")
        val TRACK = Color.parseColor("#222942")
        val PRESET_BG = Color.parseColor("#18294F")
        val TEAL = Color.parseColor("#5EA8FF")
        val ON_TEAL = Color.parseColor("#07132B")
        val CYAN = Color.parseColor("#A78BFA")
        val EMERALD = Color.parseColor("#38E8A2")
        val TEXT = Color.parseColor("#F4F6FC")
        val AMBER = Color.parseColor("#FF8A4C")
        val ERROR_BG = Color.parseColor("#2B1A12")
    }
}
