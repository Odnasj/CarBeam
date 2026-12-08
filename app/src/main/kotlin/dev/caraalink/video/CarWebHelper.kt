package dev.caraalink.video

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared hardened HTTPS WebView setup for virtual Car Display presentations:
 * - Dynamic Chrome Mobile vs Desktop User-Agent switching (fixing `music.youtube.com` browser blocks
 *   and stripping `; wv` / `Version/4.0` WebView markers on `m.youtube.com`)
 * - EME Protected Media permission grant + HTML5 fullscreen video custom-view callbacks
 * - Database & IndexedDB storage enabled + touch focusability on VirtualDisplay
 * - Brave-inspired two-layer Ad & Tracker Shield (`CarWebShield`) with live blocked counter
 * - WebRemoteCommand JavaScript/Touch dispatch for phone Remote & Keyboard control
 */
object CarWebHelper {

    private val mainHandler = Handler(Looper.getMainLooper())

    private val transparentPoster: Bitmap by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
            setPixel(0, 0, 0x00000000)
        }
    }

    private class SessionState(
        val defaultUa: String,
        val mobileUa: String,
        val desktopUa: String,
        var shieldEnabled: Boolean = true,
        var userMuted: Boolean = false,
        val blockedCount: AtomicInteger = AtomicInteger(0),
        var currentHost: String? = null,
        var onBlockedCountChanged: ((Int) -> Unit)? = null,
    )

    private val sessions = java.util.WeakHashMap<WebView, SessionState>()

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(
        webView: WebView,
        backgroundColor: Int,
        onProgress: (Int) -> Unit,
        onPageFinished: (String?) -> Unit,
        onMainFrameError: () -> Unit,
        onBlockedCountChanged: ((Int) -> Unit)? = null,
        onShowCustomView: ((View, WebChromeClient.CustomViewCallback) -> Unit)? = null,
        onHideCustomView: (() -> Unit)? = null,
    ) {
        webView.setBackgroundColor(backgroundColor)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.isScrollbarFadingEnabled = true

        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(webView, true)
        }

        val defaultUa = WebSettings.getDefaultUserAgent(webView.context)
        val mobileUa = CarWebShield.buildMobileChromeUa(defaultUa)
        val desktopUa = CarWebShield.buildDesktopChromeUa(defaultUa)
        val session = SessionState(
            defaultUa = defaultUa,
            mobileUa = mobileUa,
            desktopUa = desktopUa,
            shieldEnabled = true,
            userMuted = false,
            onBlockedCountChanged = onBlockedCountChanged,
        )
        sessions[webView] = session

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = mobileUa
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap = transparentPoster

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgress(newProgress)
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                val req = request ?: return
                val allowed = req.resources.filter { res ->
                    res == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                }
                if (allowed.isNotEmpty()) {
                    mainHandler.post { req.grant(allowed.toTypedArray()) }
                } else {
                    mainHandler.post { req.deny() }
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view != null && callback != null && onShowCustomView != null) {
                    onShowCustomView(view, callback)
                } else {
                    callback?.onCustomViewHidden()
                }
            }

            override fun onHideCustomView() {
                onHideCustomView?.invoke()
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                val decision = CarWebShield.evaluateRequest(url, session.shieldEnabled)
                if (decision == CarWebShield.BlockDecision.NONE) return null

                val count = session.blockedCount.incrementAndGet()
                val cb = session.onBlockedCountChanged
                if (cb != null) {
                    mainHandler.post { cb(count) }
                }
                return when (decision) {
                    CarWebShield.BlockDecision.EMPTY_JSON -> WebResourceResponse(
                        "application/json",
                        "utf-8",
                        200,
                        "OK",
                        mapOf("Access-Control-Allow-Origin" to "*"),
                        ByteArrayInputStream("{}".toByteArray()),
                    )
                    CarWebShield.BlockDecision.EMPTY_TEXT -> WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        200,
                        "OK",
                        mapOf("Access-Control-Allow-Origin" to "*"),
                        ByteArrayInputStream(ByteArray(0)),
                    )
                    CarWebShield.BlockDecision.NONE -> null
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url ?: return true
                val isMainFrame = request.isForMainFrame
                val allowed = CarWebShield.isAllowedNavigationScheme(url.scheme, isMainFrame)
                if (!allowed) return true
                if (isMainFrame && view != null) {
                    val uaChanged = applyUserAgentForUrl(view, url.toString())
                    if (uaChanged) {
                        view.loadUrl(url.toString())
                        return true
                    }
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                val wv = view ?: return
                val host = CarWebShield.extractHost(url) ?: session.currentHost
                session.currentHost = host
                wv.evaluateJavascript(
                    CarWebShield.buildInjectedScript(
                        host = host,
                        shieldEnabled = session.shieldEnabled,
                        userMuted = session.userMuted,
                    ),
                    null,
                )
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val wv = view ?: return
                val host = CarWebShield.extractHost(url) ?: session.currentHost
                session.currentHost = host
                wv.evaluateJavascript(
                    CarWebShield.buildInjectedScript(
                        host = host,
                        shieldEnabled = session.shieldEnabled,
                        userMuted = session.userMuted,
                    ),
                    null,
                )
                onPageFinished(url)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame != true) return
                val desc = error?.description?.toString().orEmpty()
                if (desc.contains("ERR_ABORTED", ignoreCase = true) ||
                    error?.errorCode == ERROR_UNSUPPORTED_SCHEME
                ) {
                    return
                }
                onMainFrameError()
            }
        }
    }

    fun prepareAndLoadUrl(webView: WebView?, url: String) {
        val wv = webView ?: return
        val session = sessions[wv]
        if (session != null) {
            session.blockedCount.set(0)
            session.currentHost = CarWebShield.extractHost(url)
            session.onBlockedCountChanged?.let { cb -> mainHandler.post { cb(0) } }
        }
        applyUserAgentForUrl(wv, url)
        wv.onResume()
        wv.resumeTimers()
        wv.requestFocus()
        wv.loadUrl(url)
    }

    private fun applyUserAgentForUrl(webView: WebView, url: String): Boolean {
        val session = sessions[webView] ?: return false
        val targetUa = if (CarWebShield.needsDesktopUserAgent(url)) {
            session.desktopUa
        } else {
            session.mobileUa
        }
        val changed = webView.settings.userAgentString != targetUa
        if (changed) {
            webView.settings.userAgentString = targetUa
        }
        session.currentHost = CarWebShield.extractHost(url) ?: session.currentHost
        return changed
    }

    fun setAdShieldEnabled(webView: WebView?, enabled: Boolean) {
        val wv = webView ?: return
        val session = sessions[wv] ?: return
        session.shieldEnabled = enabled
        val script = CarWebShield.buildInjectedScript(
            host = session.currentHost ?: CarWebShield.extractHost(wv.url),
            shieldEnabled = enabled,
            userMuted = session.userMuted,
        )
        wv.evaluateJavascript(script, null)
    }

    fun isAdShieldEnabled(webView: WebView?): Boolean = sessions[webView]?.shieldEnabled ?: true

    fun blockedCount(webView: WebView?): Int = sessions[webView]?.blockedCount?.get() ?: 0

    private const val ACTIVE_MEDIA_JS =
        "(Array.from(document.querySelectorAll('video,audio')).find(function(e){return !e.paused||e.currentSrc||e.readyState>0;})||document.querySelector('video,audio'))"

    fun togglePlayPause(webView: WebView?, muted: Boolean, onResult: (title: String?, playing: Boolean) -> Unit) {
        val wv = webView ?: return
        val fallbackTitle = wv.title
        sessions[wv]?.userMuted = muted
        val js = "(function(){window.__cbUserMuted=$muted;var m=$ACTIVE_MEDIA_JS;if(m){if(m.paused){var p=m.play();if(p&&p.catch)p.catch(function(){});}else{m.pause();}m.muted=$muted;return JSON.stringify({playing:!m.paused,title:document.title||''});}return JSON.stringify({playing:false,title:document.title||''});})();"
        wv.evaluateJavascript(js) { res ->
            val parsed = parseMediaStatus(res, fallbackTitle)
            onResult(parsed.first, parsed.second)
        }
    }

    fun applyMuteState(webView: WebView?, muted: Boolean) {
        val wv = webView ?: return
        sessions[wv]?.userMuted = muted
        val js = "(function(){window.__cbUserMuted=$muted;document.querySelectorAll('video,audio').forEach(function(m){m.muted=$muted;});})();"
        wv.evaluateJavascript(js, null)
    }

    fun queryPlayingState(webView: WebView?, onResult: (title: String?, playing: Boolean) -> Unit) {
        val wv = webView ?: return
        val fallbackTitle = wv.title
        wv.evaluateJavascript("(function(){var m=$ACTIVE_MEDIA_JS;return JSON.stringify({playing:m?!m.paused:false,title:document.title||''});})();") { res ->
            val parsed = parseMediaStatus(res, fallbackTitle)
            onResult(parsed.first, parsed.second)
        }
    }

    private fun parseMediaStatus(rawJsonResult: String?, fallbackTitle: String?): Pair<String?, Boolean> {
        val trimmed = rawJsonResult?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
        if (trimmed != null) {
            val decoded = runCatching {
                val unquoted = if (trimmed.startsWith("\"")) org.json.JSONTokener(trimmed).nextValue() as? String else trimmed
                unquoted?.let { JSONObject(it) }
            }.getOrNull()
            if (decoded != null) {
                val title = decoded.optString("title").trim().takeIf { it.isNotEmpty() } ?: fallbackTitle
                val playing = decoded.optBoolean("playing", false)
                return title to playing
            }
        }
        return fallbackTitle to (trimmed == "true")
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
                val js = "(function(){var m=$ACTIVE_MEDIA_JS;if(m&&isFinite(m.currentTime)){m.currentTime=Math.max(0,m.currentTime+($delta));}})();"
                wv.evaluateJavascript(js, null)
            }
            WebRemoteCommand.ToggleFullscreen -> onToggleFullscreen()
        }
    }
}
