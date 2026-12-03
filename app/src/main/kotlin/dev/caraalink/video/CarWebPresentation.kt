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

/**
 * Car-screen Presentation showing an HTTPS-only WebView with:
 * - Touch-friendly playback controls (Back, Play/Pause, Reload, Mute)
 * - Quick web-player switcher pills (YouTube, YT Music, Twitch, Plex)
 * - Slim top loading progress bar + error recovery banner
 * - Parked/passenger safety notice + Return-to-Android-Auto action
 */
class CarWebPresentation(
    context: Context,
    display: Display,
    private val initialUrl: String,
    private val onReturnAa: () -> Unit,
) : Presentation(context, display) {

    private var webView: WebView? = null
    private var muted = false
    private lateinit var muteButton: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorBanner: TextView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

        val backBtn = pillButton(context.getString(R.string.action_back), TRACK, TEXT) {
            val wv = webView ?: return@pillButton
            if (wv.canGoBack()) wv.goBack() else onReturnAa()
        }
        val playPauseBtn = pillButton("⏯", TRACK, TEXT, bold = true) {
            togglePlayPause()
        }
        val reloadBtn = pillButton(context.getString(R.string.action_reload), TRACK, TEXT) {
            errorBanner.visibility = View.GONE
            webView?.reload()
        }
        muteButton = pillButton(context.getString(R.string.action_mute), TRACK, TEXT) {
            muted = !muted
            applyMuteState()
            muteButton.text = context.getString(if (muted) R.string.action_unmute else R.string.action_mute)
        }

        controlsRow.addView(backBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(playPauseBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(reloadBtn, spacedMargin(right = dp(6)))
        controlsRow.addView(muteButton, spacedMargin(right = dp(10)))

        for ((label, url) in QUICK_WEB_PRESETS) {
            val presetBtn = pillButton(label, PRESET_BG, CYAN) {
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

        bar.addView(controlsScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
        bar.addView(noticeView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f))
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

        loadSafeUrl(initialUrl)
    }

    private fun loadSafeUrl(raw: String) {
        val safeUri = runCatching { Uri.parse(raw) }.getOrNull()
        if (safeUri?.scheme?.equals("https", ignoreCase = true) == true) {
            errorBanner.visibility = View.GONE
            webView?.loadUrl(safeUri.toString())
        }
    }

    private fun togglePlayPause() {
        val js = "(function(){var m=document.querySelector('video,audio');if(m){if(m.paused){m.play();}else{m.pause();}}})();"
        webView?.evaluateJavascript(js, null)
    }

    private fun applyMuteState() {
        val js = "document.querySelectorAll('video,audio').forEach(function(m){m.muted=$muted;});"
        webView?.evaluateJavascript(js, null)
    }

    override fun dismiss() {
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
        val TEXT = Color.parseColor("#F4F6FC")
        val AMBER = Color.parseColor("#FF8A4C")
        val ERROR_BG = Color.parseColor("#2B1A12")
    }
}
