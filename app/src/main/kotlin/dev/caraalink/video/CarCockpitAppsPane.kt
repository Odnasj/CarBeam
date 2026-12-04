package dev.caraalink.video

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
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
import dev.caraalink.cockpit.CarNavigationHelper
import dev.caraalink.cockpit.NavShortcutKind
import dev.caraalink.settings.DashboardConfig
import dev.caraalink.settings.ShortcutType

/**
 * Modular `Apps` pane for [CarCockpitPresentation]:
 * - Clean grid of high-definition vector icon tiles (no generic text-initial badges)
 * - Hardened HTTPS embedded WebView player with compact scrollable toolbar, loading state,
 *   and friendly Retry / Back-to-Apps recovery overlay.
 */
class CarCockpitAppsPane(
    private val context: Context,
    private val columns: Int,
    private val onOpenAa: () -> Unit,
    private val onExpandFullscreen: (String) -> Unit,
    private val onAudioRouteChanged: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    val rootView: FrameLayout = FrameLayout(context)

    private lateinit var gridScroll: ScrollView
    private lateinit var gridContainer: LinearLayout
    private lateinit var webContainer: LinearLayout
    private lateinit var toolbarBar: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var loadingChip: TextView
    private lateinit var errorOverlay: LinearLayout
    private lateinit var errorTitleView: TextView
    private lateinit var errorHintView: TextView
    private lateinit var retryBtn: TextView
    private lateinit var backToAppsBtn: TextView
    private lateinit var muteBtn: TextView
    private lateinit var btAudioBtn: TextView

    private var webView: WebView? = null
    private var currentPalette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK
    private var currentUrl: String = "https://m.youtube.com"
    private var muted = false
    var isWebOpen: Boolean = false
        private set

    private data class TileHolder(
        val card: LinearLayout,
        val badge: FrameLayout,
        val label: TextView,
        val accentColor: Int,
    )

    private val tiles = ArrayList<TileHolder>()

    init {
        buildUi()
    }

    private fun buildUi() {
        gridScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        gridContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        populateGrid()
        gridScroll.addView(gridContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        webContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        toolbarBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val appsBtn = toolbarPill(context.getString(R.string.cockpit_tab_apps), highlight = true) {
            closeWebPlayer()
        }
        val backBtn = toolbarPill(context.getString(R.string.action_back)) {
            val wv = webView
            if (wv != null && wv.canGoBack()) wv.goBack() else closeWebPlayer()
        }
        val playBtn = toolbarPill("⏯") { toggleWebPlayPause() }
        val reloadBtn = toolbarPill(context.getString(R.string.action_reload)) {
            errorOverlay.visibility = View.GONE
            webView?.reload()
        }
        muteBtn = toolbarPill(context.getString(R.string.action_mute)) { toggleWebMute() }
        btAudioBtn = toolbarPill(context.getString(R.string.cockpit_bt_audio_label)) {
            CarAudioRouter.toggleQuickBluetoothRoute(context)
            refreshBtButton()
            onAudioRouteChanged()
        }
        val expandBtn = toolbarPill(context.getString(R.string.web_remote_fullscreen), highlight = true) {
            onExpandFullscreen(currentUrl)
        }

        row.addView(appsBtn, wrapMargin(right = dp(6)))
        row.addView(backBtn, wrapMargin(right = dp(6)))
        row.addView(playBtn, wrapMargin(right = dp(6)))
        row.addView(reloadBtn, wrapMargin(right = dp(6)))
        row.addView(muteBtn, wrapMargin(right = dp(6)))
        row.addView(btAudioBtn, wrapMargin(right = dp(6)))
        row.addView(expandBtn)
        scroll.addView(row)
        toolbarBar.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }

        val webFrame = FrameLayout(context)
        val wv = WebView(context)
        CarWebHelper.configure(
            webView = wv,
            backgroundColor = currentPalette.bgBottom,
            onProgress = { progress ->
                progressBar.progress = progress
                val loading = progress in 1..99
                progressBar.visibility = if (loading) View.VISIBLE else View.GONE
                loadingChip.text = context.getString(R.string.cockpit_web_loading, progress)
                loadingChip.visibility = if (loading) View.VISIBLE else View.GONE
            },
            onPageFinished = {
                progressBar.visibility = View.GONE
                loadingChip.visibility = View.GONE
                if (muted) CarWebHelper.applyMuteState(webView, true)
                syncWebStatus()
            },
            onMainFrameError = {
                progressBar.visibility = View.GONE
                loadingChip.visibility = View.GONE
                errorOverlay.visibility = View.VISIBLE
            },
        )
        webView = wv

        loadingChip = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            setPadding(dp(12), dp(5), dp(12), dp(5))
            visibility = View.GONE
        }

        errorOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(20), dp(20), dp(20))
            visibility = View.GONE
        }
        errorTitleView = TextView(context).apply {
            text = context.getString(R.string.cockpit_web_error_title)
            textSize = 16f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
        }
        errorHintView = TextView(context).apply {
            text = context.getString(R.string.cockpit_web_error_hint)
            textSize = 12f
            typeface = jakartaTypeface
            gravity = Gravity.CENTER
        }
        val errBtns = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        retryBtn = toolbarPill(context.getString(R.string.cockpit_web_retry), highlight = true) {
            errorOverlay.visibility = View.GONE
            webView?.reload()
        }
        backToAppsBtn = toolbarPill(context.getString(R.string.cockpit_web_back_apps)) {
            closeWebPlayer()
        }
        errBtns.addView(retryBtn, wrapMargin(right = dp(10)))
        errBtns.addView(backToAppsBtn)

        errorOverlay.addView(errorTitleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        errorOverlay.addView(errorHintView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(14)
        })
        errorOverlay.addView(errBtns)

        webFrame.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        webFrame.addView(loadingChip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = dp(8)
            rightMargin = dp(10)
        })
        webFrame.addView(errorOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        webContainer.addView(toolbarBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        webContainer.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))
        webContainer.addView(webFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        rootView.addView(gridScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        rootView.addView(webContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun populateGrid() {
        gridContainer.removeAllViews()
        tiles.clear()

        data class AppEntry(
            val label: String,
            val iconRes: Int,
            val accent: Int,
            val packageName: String? = null,
            val tintedMono: Boolean = false,
            val action: () -> Unit,
        )

        val entries = mutableListOf(
            AppEntry("Android Auto", R.drawable.ic_brand_aa, Color.parseColor("#38BDF8"), "com.google.android.projection.gearhead") { onOpenAa() },
            AppEntry("YouTube", R.drawable.ic_brand_youtube, Color.parseColor("#EF4444"), "com.google.android.youtube") { openEmbeddedUrl("https://m.youtube.com") },
            AppEntry("YT Music", R.drawable.ic_brand_yt_music, Color.parseColor("#F97316"), "com.google.android.apps.youtube.music") { openEmbeddedUrl("https://music.youtube.com") },
            AppEntry("Maps", R.drawable.ic_brand_maps, Color.parseColor("#22C55E"), "com.google.android.apps.maps") { openEmbeddedUrl("https://maps.google.com") },
            AppEntry("Waze", R.drawable.ic_brand_waze, Color.parseColor("#06B6D4"), "com.waze") { openEmbeddedUrl("https://www.waze.com/live-map") },
            AppEntry("Twitch", R.drawable.ic_brand_twitch, Color.parseColor("#8B5CF6"), "tv.twitch.android.app") { openEmbeddedUrl("https://m.twitch.tv") },
            AppEntry("Plex", R.drawable.ic_brand_plex, Color.parseColor("#F59E0B"), "com.plexapp.android") { openEmbeddedUrl("https://app.plex.tv") },
            AppEntry(context.getString(R.string.cockpit_nav_home), R.drawable.ic_home, Color.parseColor("#0EA5E9"), tintedMono = true) {
                CarNavigationHelper.navigate(context, NavShortcutKind.HOME)
            },
            AppEntry(context.getString(R.string.cockpit_nav_work), R.drawable.ic_app_work, Color.parseColor("#6366F1"), tintedMono = true) {
                CarNavigationHelper.navigate(context, NavShortcutKind.WORK)
            },
            AppEntry(context.getString(R.string.cockpit_bt_audio_label), R.drawable.ic_headphones, Color.parseColor("#10B981"), tintedMono = true) {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshBtButton()
                onAudioRouteChanged()
            },
        )

        val customShortcuts = DashboardConfig.load(context).customShortcuts
        for (shortcut in customShortcuts) {
            val isApp = shortcut.type == ShortcutType.APP
            val fallbackRes = if (isApp) R.drawable.ic_devices else brandIconForUrl(shortcut.target)
            entries += AppEntry(
                label = shortcut.label,
                iconRes = fallbackRes,
                accent = Color.parseColor("#60A5FA"),
                packageName = if (isApp) shortcut.target else null,
                tintedMono = fallbackRes == R.drawable.ic_play_circle || fallbackRes == R.drawable.ic_devices,
            ) {
                when (shortcut.type) {
                    ShortcutType.WEB -> openEmbeddedUrl(shortcut.target)
                    ShortcutType.APP -> runCatching {
                        context.packageManager.getLaunchIntentForPackage(shortcut.target)
                            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ?.let { context.startActivity(it) }
                    }
                }
            }
        }

        val rows = entries.chunked(columns.coerceAtLeast(2))
        val balancedHeight = rows.size <= 2
        for ((rowIdx, rowEntries) in rows.withIndex()) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for ((colIdx, item) in rowEntries.withIndex()) {
                val tile = buildAppTile(
                    label = item.label,
                    iconRes = item.iconRes,
                    accentColor = item.accent,
                    packageName = item.packageName,
                    tintedMono = item.tintedMono,
                    onClick = item.action,
                )
                row.addView(
                    tile,
                    LinearLayout.LayoutParams(
                        0,
                        if (balancedHeight) dp(124) else ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    ).apply {
                        if (colIdx < columns - 1) rightMargin = dp(10)
                    },
                )
            }
            repeat(columns - rowEntries.size) {
                row.addView(View(context), LinearLayout.LayoutParams(0, dp(10), 1f))
            }
            gridContainer.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (rowIdx < rows.lastIndex) bottomMargin = dp(12)
                },
            )
        }
    }

    private fun brandIconForUrl(url: String): Int {
        val lower = url.lowercase()
        return when {
            "youtube.com" in lower && "music." in lower -> R.drawable.ic_brand_yt_music
            "youtube.com" in lower || "youtu.be" in lower -> R.drawable.ic_brand_youtube
            "spotify.com" in lower -> R.drawable.ic_brand_spotify
            "netflix.com" in lower -> R.drawable.ic_brand_netflix
            "disneyplus.com" in lower -> R.drawable.ic_brand_disney
            "primevideo.com" in lower -> R.drawable.ic_brand_prime
            "max.com" in lower -> R.drawable.ic_brand_max
            "twitch.tv" in lower -> R.drawable.ic_brand_twitch
            "plex.tv" in lower -> R.drawable.ic_brand_plex
            "maps.google" in lower -> R.drawable.ic_brand_maps
            "waze.com" in lower -> R.drawable.ic_brand_waze
            else -> R.drawable.ic_play_circle
        }
    }

    private fun buildAppTile(
        label: String,
        iconRes: Int,
        accentColor: Int,
        packageName: String?,
        tintedMono: Boolean,
        onClick: () -> Unit,
    ): LinearLayout {
        val installedBitmap = dev.caraalink.ui.AppIconResolver.resolveAppIconBitmap(context, packageName)
        val badge = FrameLayout(context).apply {
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            background = GradientDrawable().apply {
                if (installedBitmap != null || !tintedMono) {
                    setColor(Color.TRANSPARENT)
                } else {
                    setColor(withAlpha(accentColor, 46))
                    setStroke(2, withAlpha(accentColor, 155))
                }
                cornerRadius = dp(16).toFloat()
            }
        }
        val icon = ImageView(context).apply {
            if (installedBitmap != null) {
                setImageBitmap(installedBitmap)
                scaleType = ImageView.ScaleType.CENTER_CROP
            } else {
                setImageResource(iconRes)
                if (tintedMono) {
                    imageTintList = ColorStateList.valueOf(accentColor)
                }
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        }
        val iconDim = if (installedBitmap != null) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else if (!tintedMono) {
            dp(50)
        } else {
            dp(28)
        }
        badge.addView(icon, FrameLayout.LayoutParams(iconDim, iconDim, Gravity.CENTER))

        val title = TextView(context).apply {
            text = label
            textSize = 13f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(108)
            setPadding(dp(10), dp(14), dp(10), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        card.addView(badge, LinearLayout.LayoutParams(dp(56), dp(56)))
        card.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        tiles += TileHolder(card, badge, title, accentColor)
        return card
    }

    fun applyPalette(palette: CockpitPalette) {
        currentPalette = palette
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()
        for (holder in tiles) {
            holder.card.background = palette.glassCardDrawable(cardRadius)
            holder.label.setTextColor(palette.textPrimary)
        }
        toolbarBar.setBackgroundColor(palette.headerSurface)
        progressBar.progressTintList = ColorStateList.valueOf(palette.accent)
        progressBar.progressBackgroundTintList = ColorStateList.valueOf(palette.cardSurface)
        loadingChip.setTextColor(palette.textPrimary)
        loadingChip.background = palette.glassCardDrawable(pillRadius, elevated = true)
        errorOverlay.setBackgroundColor(palette.bgBottom)
        errorTitleView.setTextColor(palette.textPrimary)
        errorHintView.setTextColor(palette.textSecondary)
        webView?.setBackgroundColor(palette.bgBottom)
        refreshBtButton()
    }

    fun openEmbeddedUrl(raw: String) {
        val safeUri = runCatching { Uri.parse(raw) }.getOrNull() ?: return
        if (!safeUri.scheme.equals("https", ignoreCase = true)) return
        currentUrl = safeUri.toString()
        isWebOpen = true
        gridScroll.visibility = View.GONE
        webContainer.visibility = View.VISIBLE
        errorOverlay.visibility = View.GONE
        CarMediaBridge.updateMode(CarDisplay.Mode.MEDIA_WEB, currentUrl)
        CarMediaBridge.bindWebController { cmd ->
            main.post {
                when (cmd) {
                    WebMediaCommand.PLAY_PAUSE -> toggleWebPlayPause()
                    WebMediaCommand.TOGGLE_MUTE -> toggleWebMute()
                    WebMediaCommand.RELOAD -> {
                        errorOverlay.visibility = View.GONE
                        webView?.reload()
                    }
                    WebMediaCommand.BACK -> {
                        val wv = webView
                        if (wv != null && wv.canGoBack()) wv.goBack() else closeWebPlayer()
                    }
                }
            }
        }
        CarMediaBridge.bindWebRemoteController { remoteCmd ->
            main.post {
                CarWebHelper.dispatchRemoteCommand(webView, remoteCmd) {
                    onExpandFullscreen(currentUrl)
                }
            }
        }
        webView?.loadUrl(currentUrl)
        refreshBtButton()
    }

    fun closeWebPlayer() {
        if (!isWebOpen) return
        isWebOpen = false
        webContainer.visibility = View.GONE
        gridScroll.visibility = View.VISIBLE
        CarMediaBridge.unbindWebController()
        CarMediaBridge.updateMode(CarDisplay.Mode.COCKPIT)
    }

    fun syncWebStatus() {
        if (!isWebOpen) return
        CarWebHelper.queryPlayingState(webView) { title, playing ->
            CarMediaBridge.updateWebStatus(title, playing, muted)
        }
        refreshBtButton()
    }

    fun toggleWebPlayPause() {
        CarWebHelper.togglePlayPause(webView, muted) { title, playing ->
            CarMediaBridge.updateWebStatus(title, playing, muted)
        }
    }

    private fun toggleWebMute() {
        muted = !muted
        CarWebHelper.applyMuteState(webView, muted)
        muteBtn.text = context.getString(if (muted) R.string.action_unmute else R.string.action_mute)
        syncWebStatus()
    }

    private fun refreshBtButton() {
        val audio = CarAudioRouter.state.value
        val btActive = audio.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
            audio.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
        btAudioBtn.text = if (btActive) {
            "BT · ${(audio.bluetoothDeviceName ?: "Auto").take(10)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        btAudioBtn.setTextColor(if (btActive) currentPalette.success else currentPalette.warning)
    }

    fun destroy() {
        CarMediaBridge.unbindWebController()
        webView?.let { wv ->
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.destroy()
        }
        webView = null
    }

    private fun toolbarPill(label: String, highlight: Boolean = false, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = 12f
            typeface = outfitTypeface
            setTextColor(if (highlight) currentPalette.ctaText else currentPalette.textPrimary)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            minHeight = dp(48)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(if (highlight) currentPalette.ctaBg else currentPalette.cardSurface)
                setStroke(2, currentPalette.cardBorder)
                cornerRadius = dp(12).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun wrapMargin(right: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = right
        }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
