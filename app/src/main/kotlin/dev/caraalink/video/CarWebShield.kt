package dev.caraalink.video

import java.net.URI
import java.util.Locale

/**
 * Brave-inspired two-layer Ad & Tracker Shield + smart User-Agent router for [CarWebHelper]:
 * - Layer 1 (Network): blocks ad/analytics domains and YouTube ad-break endpoints while never
 *   blocking legitimate `googlevideo.com/videoplayback` media segments.
 * - Layer 2 (Scriptlets & Cosmetic): injects idempotent Brave-style `json-prune` hooks on
 *   `JSON.parse` / `Response.prototype.json` / `fetch` / `XMLHttpRequest` to strip `adPlacements`,
 *   `playerAds`, `adSlots`, and `adBreakHeartbeatParams` from `ytInitialPlayerResponse` and
 *   `/youtubei/v1/player` responses before playback starts, hides ad/promo slots via CSS,
 *   auto-skips/mutes any server-stitched ad fallback, and keeps `visibilityState === 'visible'`
 *   so YouTube Music & YouTube continue playing cleanly on VirtualDisplay presentations.
 */
object CarWebShield {

    enum class BlockDecision {
        NONE,
        EMPTY_TEXT,
        EMPTY_JSON,
    }

    private val DESKTOP_UA_HOSTS = setOf(
        "music.youtube.com",
        "www.youtube.com",
        "youtube.com",
        "app.plex.tv",
        "open.spotify.com",
    )

    private val AD_TRACKER_DOMAINS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "ads.youtube.com",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "moatads.com",
        "scorecardresearch.com",
        "taboola.com",
        "outbrain.com",
        "amazon-adsystem.com",
        "criteo.com",
        "pubmatic.com",
        "rubiconproject.com",
        "adnxs.com",
        "adsrvr.org",
        "app-measurement.com",
        "2mdn.net",
        "adsafeprotected.com",
        "innovid.com",
        "imasdk.googleapis.com",
        "spade.twitch.tv",
        "serving-sys.com",
        "advertising.com",
    )

    private val CHROME_VERSION_REGEX = Regex("""Chrome/(\d+\.\d+\.\d+\.\d+|\d+)""")
    private val WEBVIEW_VERSION_REGEX = Regex("""Version/\d+\.\d+\s*""")

    fun extractHost(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        return runCatching {
            URI(rawUrl.trim()).host?.lowercase(Locale.US)
        }.getOrNull()
    }

    fun needsDesktopUserAgent(rawUrl: String?): Boolean {
        val host = extractHost(rawUrl) ?: return false
        return host in DESKTOP_UA_HOSTS
    }

    fun isYouTubeHost(host: String?): Boolean {
        val h = host?.lowercase(Locale.US) ?: return false
        return h == "youtube.com" ||
            h.endsWith(".youtube.com") ||
            h == "youtu.be" ||
            h == "youtube-nocookie.com" ||
            h.endsWith(".youtube-nocookie.com")
    }

    fun buildMobileChromeUa(defaultUa: String): String {
        val cleaned = defaultUa
            .replace("; wv)", ")")
            .replace("; wv ", " ")
            .replace(WEBVIEW_VERSION_REGEX, "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        return cleaned.ifBlank {
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
    }

    fun buildDesktopChromeUa(defaultUa: String): String {
        val versionMatch = CHROME_VERSION_REGEX.find(defaultUa)?.groupValues?.getOrNull(1)
        val chromeVer = when {
            versionMatch == null -> "131.0.0.0"
            versionMatch.contains('.') -> versionMatch
            else -> "$versionMatch.0.0.0"
        }
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVer Safari/537.36"
    }

    fun isAllowedNavigationScheme(scheme: String?, isMainFrame: Boolean): Boolean {
        return when (scheme?.lowercase(Locale.US)) {
            "https" -> true
            "about", "blob", "data" -> !isMainFrame
            else -> false
        }
    }

    fun evaluateRequest(rawUrl: String?, shieldEnabled: Boolean): BlockDecision {
        if (!shieldEnabled || rawUrl.isNullOrBlank()) return BlockDecision.NONE
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return BlockDecision.NONE
        val host = uri.host?.lowercase(Locale.US) ?: return BlockDecision.NONE
        val path = (uri.rawPath ?: "").lowercase(Locale.US)
        val query = (uri.rawQuery ?: "").lowercase(Locale.US)

        if (isYouTubeHost(host)) {
            if (path.contains("/youtubei/v1/player/ad_break") || path.contains("/get_midroll_info")) {
                return BlockDecision.EMPTY_JSON
            }
            if (path.contains("/pagead/") ||
                path.contains("/ptracking") ||
                path.contains("/api/stats/ads") ||
                path.contains("/api/stats/atr") ||
                path.contains("/pcs/activeview")
            ) {
                return BlockDecision.EMPTY_TEXT
            }
        }

        // Never break normal YouTube video playback chunks; only block explicit ad-marked googlevideo URLs.
        if (host.endsWith("googlevideo.com")) {
            val isExplicitAdSegment = query.contains("oad=") ||
                query.contains("adformat=") ||
                query.contains("ad_type=") ||
                query.contains("ctier=l")
            return if (isExplicitAdSegment) BlockDecision.EMPTY_TEXT else BlockDecision.NONE
        }

        for (blocked in AD_TRACKER_DOMAINS) {
            if (host == blocked || host.endsWith(".$blocked")) {
                return if (path.contains("ad_break") || path.endsWith(".json")) {
                    BlockDecision.EMPTY_JSON
                } else {
                    BlockDecision.EMPTY_TEXT
                }
            }
        }
        return BlockDecision.NONE
    }

    /**
     * Generates an idempotent JS scriptlet injected on page start / page finish.
     * Can be safely called multiple times on the same document (Single-Page App transitions included).
     */
    fun buildInjectedScript(host: String?, shieldEnabled: Boolean, userMuted: Boolean): String {
        val isYt = isYouTubeHost(host)
        val shieldFlag = if (shieldEnabled) "true" else "false"
        val userMutedFlag = if (userMuted) "true" else "false"
        return """
            (function() {
              try {
                window.__cbShieldEnabled = $shieldFlag;
                window.__cbUserMuted = $userMutedFlag;
                if ($isYt && !window.__cbVisPatched) {
                  window.__cbVisPatched = true;
                  try {
                    Object.defineProperty(document, 'hidden', { configurable: true, get: function(){ return false; } });
                    Object.defineProperty(document, 'visibilityState', { configurable: true, get: function(){ return 'visible'; } });
                    Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function(){ return false; } });
                    document.addEventListener('visibilitychange', function(e){ e.stopImmediatePropagation(); }, true);
                  } catch(_) {}
                }
                if (!$shieldFlag) {
                  var oldSt = document.getElementById('__cb_brave_cosmetic');
                  if (oldSt) oldSt.remove();
                  document.querySelectorAll('video[data-cb-ad-active]').forEach(function(av){
                    delete av.dataset.cbAdActive;
                    av.muted = !!window.__cbUserMuted;
                    av.playbackRate = Number(av.dataset.cbPrevRate || 1) || 1;
                    delete av.dataset.cbPrevRate;
                  });
                  return;
                }
                if (!document.getElementById('__cb_brave_cosmetic')) {
                  var st = document.createElement('style');
                  st.id = '__cb_brave_cosmetic';
                  st.textContent = [
                    'ytd-ad-slot-renderer',
                    'ytm-promoted-sparkles-web-renderer',
                    'ytm-promoted-video-renderer',
                    'ytm-companion-slot-renderer',
                    'ytd-display-ad-renderer',
                    'ytd-companion-slot-renderer',
                    'ytd-in-feed-ad-layout-renderer',
                    'ytd-action-companion-ad-renderer',
                    'ytd-promoted-sparkles-web-renderer',
                    'ytd-merch-shelf-renderer',
                    'ytmusic-mealbar-promo-renderer',
                    '#masthead-ad',
                    '#player-ads',
                    '.ytp-ad-module',
                    '.ytp-ad-overlay-container',
                    '.ytp-ad-image-overlay',
                    '.video-ads',
                    'tp-yt-paper-dialog:has(ytd-enforcement-message-view-model)'
                  ].join(',') + '{display:none !important;visibility:hidden !important;height:0 !important;pointer-events:none !important;}';
                  (document.head || document.documentElement).appendChild(st);
                }

                function pruneAds(obj, depth) {
                  if (!obj || typeof obj !== 'object' || depth > 4) return obj;
                  try {
                    if ('adPlacements' in obj) delete obj.adPlacements;
                    if ('playerAds' in obj) delete obj.playerAds;
                    if ('adSlots' in obj) delete obj.adSlots;
                    if ('adBreakHeartbeatParams' in obj) delete obj.adBreakHeartbeatParams;
                    if (obj.playerResponse && typeof obj.playerResponse === 'object') {
                      pruneAds(obj.playerResponse, depth + 1);
                    }
                    if (obj.auxiliaryUi && obj.auxiliaryUi.messageRenderers && obj.auxiliaryUi.messageRenderers.browsableLifecyclePromoRenderer) {
                      delete obj.auxiliaryUi.messageRenderers.browsableLifecyclePromoRenderer;
                    }
                  } catch(_) {}
                  return obj;
                }

                if ($isYt && !window.__cbJsonPruned) {
                  window.__cbJsonPruned = true;
                  var origParse = JSON.parse;
                  JSON.parse = function() {
                    var parsed = origParse.apply(this, arguments);
                    if (window.__cbShieldEnabled) pruneAds(parsed, 0);
                    return parsed;
                  };
                  if (window.Response && Response.prototype && Response.prototype.json) {
                    var origRespJson = Response.prototype.json;
                    Response.prototype.json = function() {
                      return origRespJson.apply(this, arguments).then(function(data) {
                        return window.__cbShieldEnabled ? pruneAds(data, 0) : data;
                      });
                    };
                  }
                  if (window.fetch) {
                    var origFetch = window.fetch;
                    window.fetch = function(input) {
                      var u = (typeof input === 'string') ? input : (input && input.url) || '';
                      if (window.__cbShieldEnabled && (u.indexOf('/youtubei/v1/player/ad_break') !== -1 || u.indexOf('/pagead/') !== -1 || u.indexOf('/api/stats/ads') !== -1)) {
                        return Promise.resolve(new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } }));
                      }
                      return origFetch.apply(this, arguments);
                    };
                  }
                }

                if (window.ytInitialPlayerResponse) pruneAds(window.ytInitialPlayerResponse, 0);

                function sweepYtAds() {
                  if (!window.__cbShieldEnabled) return;
                  try {
                    var skipBtns = document.querySelectorAll('.ytp-ad-skip-button,.ytp-skip-ad-button,.ytp-ad-skip-button-modern,.ytp-ad-overlay-close-button,[id^="skip-button"]');
                    for (var i = 0; i < skipBtns.length; i++) {
                      if (typeof skipBtns[i].click === 'function') skipBtns[i].click();
                    }
                    var player = document.querySelector('#movie_player, .html5-video-player');
                    var v = (player && player.querySelector('video')) || document.querySelector('video');
                    var adActive = !!(player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'))) || !!document.querySelector('.ytp-ad-player-overlay, .ytp-ad-preview-container');
                    if (v) {
                      if (adActive) {
                        if (!v.dataset.cbAdActive) {
                          v.dataset.cbAdActive = '1';
                          v.dataset.cbPrevRate = String(v.playbackRate || 1);
                        }
                        v.muted = true;
                        if (isFinite(v.duration) && v.duration > 0.4) {
                          v.currentTime = Math.max(v.currentTime, v.duration - 0.15);
                        }
                        v.playbackRate = 16;
                      } else if (v.dataset.cbAdActive) {
                        delete v.dataset.cbAdActive;
                        v.muted = !!window.__cbUserMuted;
                        v.playbackRate = Number(v.dataset.cbPrevRate || 1) || 1;
                        delete v.dataset.cbPrevRate;
                      }
                    }
                    var promoBtn = document.querySelector('ytmusic-you-there-renderer button, tp-yt-paper-dialog ytd-button-renderer button');
                    if (promoBtn && typeof promoBtn.click === 'function') promoBtn.click();
                  } catch(_) {}
                }

                if ($isYt && !window.__cbAdObserver) {
                  window.__cbAdObserver = new MutationObserver(sweepYtAds);
                  window.__cbAdObserver.observe(document.documentElement || document, { childList: true, subtree: true, attributes: true, attributeFilter: ['class'] });
                  setInterval(sweepYtAds, 350);
                }
                sweepYtAds();
              } catch(_) {}
            })();
        """.trimIndent()
    }
}
