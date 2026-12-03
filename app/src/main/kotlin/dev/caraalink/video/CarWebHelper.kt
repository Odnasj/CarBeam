package dev.caraalink.video

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/**
 * Shared hardened HTTPS WebView setup for virtual Car Display presentations:
 * - Cookie & 3rd-party cookie support for YouTube / Twitch / Plex HTML5 players
 * - Clean modern Chrome mobile User-Agent (stripping "; wv)") so sites don't serve broken legacy players
 * - 1x1 transparent default video poster Bitmap (eliminating Android's broken gray filmstrip icon)
 * - Hardware layer acceleration & strict HTTPS-only navigation guard
 * - WebRemoteCommand JavaScript/Touch dispatch for phone Remote & Keyboard control
 */
object CarWebHelper {

    private val transparentPoster: Bitmap by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
            setPixel(0, 0, 0x00000000)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(
        webView: WebView,
        backgroundColor: Int,
        onProgress: (Int) -> Unit,
        onPageFinished: (String?) -> Unit,
        onMainFrameError: () -> Unit,
    ) {
        webView.setBackgroundColor(backgroundColor)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(webView, true)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            val defaultUa = WebSettings.getDefaultUserAgent(webView.context)
            userAgentString = defaultUa.replace("; wv)", ")").replace("; wv ", " ")
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap = transparentPoster

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgress(newProgress)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase()
                return scheme != "https"
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                onPageFinished(url)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    onMainFrameError()
                }
            }
        }
    }

    fun togglePlayPause(webView: WebView?, muted: Boolean, onResult: (title: String?, playing: Boolean) -> Unit) {
        val wv = webView ?: return
        val js = "(function(){var m=document.querySelector('video,audio');if(m){if(m.paused){m.play();}else{m.pause();}m.muted=$muted;return !m.paused;}return false;})();"
        wv.evaluateJavascript(js) { res ->
            onResult(wv.title, res == "true")
        }
    }

    fun applyMuteState(webView: WebView?, muted: Boolean) {
        val js = "document.querySelectorAll('video,audio').forEach(function(m){m.muted=$muted;});"
        webView?.evaluateJavascript(js, null)
    }

    fun queryPlayingState(webView: WebView?, onResult: (title: String?, playing: Boolean) -> Unit) {
        val wv = webView ?: return
        val title = wv.title
        wv.evaluateJavascript("(function(){var m=document.querySelector('video,audio');return m?!m.paused:false;})();") { res ->
            onResult(title, res == "true")
        }
    }

    fun dispatchRemoteCommand(
        webView: WebView?,
        cmd: WebRemoteCommand,
        onToggleFullscreen: () -> Unit,
    ) {
        val wv = webView ?: return
        when (cmd) {
            is WebRemoteCommand.Tap -> {
                val x = (cmd.xNorm.coerceIn(0f, 1f) * wv.width.coerceAtLeast(1))
                val y = (cmd.yNorm.coerceIn(0f, 1f) * wv.height.coerceAtLeast(1))
                val now = android.os.SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
                val up = MotionEvent.obtain(now, now + 40L, MotionEvent.ACTION_UP, x, y, 0)
                wv.dispatchTouchEvent(down)
                wv.dispatchTouchEvent(up)
                down.recycle()
                up.recycle()
            }
            is WebRemoteCommand.Scroll -> {
                val dx = (cmd.dxNorm * wv.width).toInt()
                val dy = (cmd.dyNorm * wv.height).toInt()
                wv.scrollBy(dx, dy)
            }
            is WebRemoteCommand.TypeText -> {
                val quoted = JSONObject.quote(cmd.text)
                val submitFlag = cmd.submit
                val js = """
                    (function(){
                      var txt = $quoted;
                      var el = document.activeElement;
                      if (!el || (el.tagName !== 'INPUT' && el.tagName !== 'TEXTAREA')) {
                        el = document.querySelector('input[type="search"],input[name="search_query"],input[type="text"],textarea');
                        if (el) el.focus();
                      }
                      if (!el) return false;
                      el.value = txt;
                      el.dispatchEvent(new Event('input', {bubbles:true}));
                      el.dispatchEvent(new Event('change', {bubbles:true}));
                      if ($submitFlag) {
                        var form = el.form;
                        if (form) { form.submit(); }
                        else {
                          el.dispatchEvent(new KeyboardEvent('keydown', {key:'Enter',keyCode:13,which:13,bubbles:true}));
                          el.dispatchEvent(new KeyboardEvent('keyup', {key:'Enter',keyCode:13,which:13,bubbles:true}));
                        }
                      }
                      return true;
                    })();
                """.trimIndent()
                wv.evaluateJavascript(js, null)
            }
            is WebRemoteCommand.SeekSeconds -> {
                val delta = cmd.deltaSeconds
                val js = "(function(){var m=document.querySelector('video,audio');if(m&&isFinite(m.currentTime)){m.currentTime=Math.max(0,m.currentTime+($delta));}})();"
                wv.evaluateJavascript(js, null)
            }
            WebRemoteCommand.ToggleFullscreen -> onToggleFullscreen()
        }
    }
}
