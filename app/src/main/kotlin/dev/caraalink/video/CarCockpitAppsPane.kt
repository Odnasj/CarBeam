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
import android.webkit.WebChromeClient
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
 * - Clean grid of high-definition vector icon tiles
 * - Hardened HTTPS embedded WebView player powered by [CarWebHelper] + Brave-style [CarWebShield]
 * - Native icon-driven automotive toolbar (Apps, Back, Play/Pause CTA, Reload, Mute, Shield, BT, Fullscreen)
 * - HTML5 custom fullscreen video container & friendly Retry / Back-to-Apps recovery overlay.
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

    private lateinit var appsBtn: LinearLayout
    private lateinit var appsBtnIcon: ImageView
    private lateinit var appsBtnLabel: TextView

    private lateinit var backBtnFrame: FrameLayout
    private lateinit var backBtnIcon: ImageView

    private lateinit var playBtnFrame: FrameLayout
    private lateinit var playBtnIcon: ImageView

    private lateinit var reloadBtnFrame: FrameLayout
    private lateinit var reloadBtnIcon: ImageView

    private lateinit var muteBtnFrame: FrameLayout
    private lateinit var muteBtnIcon: ImageView

    private lateinit var shieldBtn: LinearLayout
    private lateinit var shieldBtnIcon: ImageView
    private lateinit var shieldBtnLabel: TextView

    private lateinit var btAudioBtn: LinearLayout
    private lateinit var btAudioIcon: ImageView
    private lateinit var btAudioLabel: TextView

    private lateinit var expandBtn: LinearLayout
    private lateinit var expandBtnIcon: ImageView
    private lateinit var expandBtnLabel: TextView

    private lateinit var progressBar: ProgressBar
    private lateinit var loadingChip: TextView
    private lateinit var customVideoOverlay: FrameLayout
    private var activeCustomViewCallback: WebChromeClient.CustomViewCallback? = null

    private lateinit var errorOverlay: FrameLayout
    private lateinit var errorCard: LinearLayout
    private lateinit var errorTitleView: TextView
    private lateinit var errorHintView: TextView
    private lateinit var retryBtn: LinearLayout
    private lateinit var retryBtnIcon: ImageView
    private lateinit var retryBtnLabel: TextView
    private lateinit var backToAppsBtn: LinearLayout
    private lateinit var backToAppsIcon: ImageView
    private lateinit var backToAppsLabel: TextView

    private var webView: WebView? = null
    private var currentPalette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK
    private var currentUrl: String = "https://m.youtube.com"
    private var muted = false
    private var shieldEnabled = true
    private var blockedAdsCount = 0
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
        CockpitUiToolkit.applyCardDepth(toolbarBar, context, elevationDp = 3)
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val (aBtn, aIc, aTxt) = iconLabelPill(R.drawable.ic_apps_grid, context.getString(R.string.cockpit_tab_apps)) {
            closeWebPlayer()
        }
        appsBtn = aBtn
        appsBtnIcon = aIc
        appsBtnLabel = aTxt

        val (bF, bIc) = compactIconBtn(R.drawable.ic_arrow_back, context.getString(R.string.action_back)) {
            val wv = webView
            if (wv != null && wv.canGoBack()) wv.goBack() else closeWebPlayer()
        }
        backBtnFrame = bF
        backBtnIcon = bIc

        val (pF, pIc) = compactIconBtn(R.drawable.ic_play_arrow, context.getString(R.string.cockpit_media_play_pause)) {
            toggleWebPlayPause()
        }
        playBtnFrame = pF
        playBtnIcon = pIc

        val (rF, rIc) = compactIconBtn(R.drawable.ic_refresh, context.getString(R.string.action_reload)) {
            errorOverlay.visibility = View.GONE
            webView?.reload()
        }
        reloadBtnFrame = rF
        reloadBtnIcon = rIc

        val (mF, mIc) = compactIconBtn(R.drawable.ic_volume_up, context.getString(R.string.action_mute)) {
            toggleWebMute()
        }
        muteBtnFrame = mF
        muteBtnIcon = mIc

        val (sBtn, sIc, sTxt) = iconLabelPill(
            R.drawable.ic_shield,
            context.getString(R.string.cockpit_shield_on),
            desc = context.getString(R.string.cockpit_shield_desc),
        ) {
            toggleShield()
        }
        shieldBtn = sBtn
        shieldBtnIcon = sIc
        shieldBtnLabel = sTxt

        val (btBtn, btIc, btTxt) = iconLabelPill(R.drawable.ic_headphones, context.getString(R.string.cockpit_bt_audio_label)) {
            CarAudioRouter.toggleQuickBluetoothRoute(context)
            refreshBtButton()
            onAudioRouteChanged()
        }
        btAudioBtn = btBtn
        btAudioIcon = btIc
        btAudioLabel = btTxt

        val (eBtn, eIc, eTxt) = iconLabelPill(R.drawable.ic_fullscreen, context.getString(R.string.web_remote_fullscreen)) {
            onExpandFullscreen(activePlaybackUrl())
        }
        expandBtn = eBtn
        expandBtnIcon = eIc
        expandBtnLabel = eTxt

        row.addView(appsBtn, wrapMargin(right = dp(6)))
        row.addView(backBtnFrame, wrapMargin(right = dp(6)))
        row.addView(playBtnFrame, wrapMargin(right = dp(6)))
        row.addView(reloadBtnFrame, wrapMargin(right = dp(6)))
        row.addView(muteBtnFrame, wrapMargin(right = dp(6)))
        row.addView(shieldBtn, wrapMargin(right = dp(6)))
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
        customVideoOverlay = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }

        CarWebHelper.configure(
            webView = wv,
            backgroundColor = currentPalette.bgBottom,
            onProgress = { progress ->
                if (!isWebOpen || webView == null) return@configure
                progressBar.progress = progress
                val loading = progress in 1..99
                progressBar.visibility = if (loading) View.VISIBLE else View.GONE
                loadingChip.text = context.getString(R.string.cockpit_web_loading, progress)
                loadingChip.visibility = if (loading) View.VISIBLE else View.GONE
            },
            onPageFinished = { loadedUrl ->
                if (!isWebOpen || webView == null) return@configure
                progressBar.visibility = View.GONE
                loadingChip.visibility = View.GONE
                loadedUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { currentUrl = it }
                if (muted) CarWebHelper.applyMuteState(webView, true)
                syncWebStatus()
            },
            onMainFrameError = {
                if (!isWebOpen || webView == null) return@configure
                progressBar.visibility = View.GONE
                loadingChip.visibility = View.GONE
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

        loadingChip = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            setPadding(dp(12), dp(6), dp(12), dp(6))
            visibility = View.GONE
        }
        CockpitUiToolkit.applyCardDepth(loadingChip, context, elevationDp = 4)

        errorOverlay = FrameLayout(context).apply {
            setPadding(dp(24), dp(20), dp(24), dp(20))
            visibility = View.GONE
        }
        errorCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(22), dp(26), dp(22))
        }
        CockpitUiToolkit.applyCardDepth(errorCard, context, elevationDp = 8)
        errorTitleView = TextView(context).apply {
            text = context.getString(R.string.cockpit_web_error_title)
            textSize = 17f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
        }
        errorHintView = TextView(context).apply {
            text = context.getString(R.string.cockpit_web_error_hint)
            textSize = 12f
            typeface = jakartaTypeface
            gravity = Gravity.CENTER
            maxWidth = dp(360)
        }
        val errBtns = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val (rBtn, rIcon, rLbl) = iconLabelPill(R.drawable.ic_refresh, context.getString(R.string.cockpit_web_retry)) {
            errorOverlay.visibility = View.GONE
            webView?.reload()
        }
        retryBtn = rBtn
        retryBtnIcon = rIcon
        retryBtnLabel = rLbl

        val (baBtn, baIc, baLbl) = iconLabelPill(R.drawable.ic_apps_grid, context.getString(R.string.cockpit_web_back_apps)) {
            closeWebPlayer()
        }
        backToAppsBtn = baBtn
        backToAppsIcon = baIc
        backToAppsLabel = baLbl

        errBtns.addView(retryBtn, wrapMargin(right = dp(10)))
        errBtns.addView(backToAppsBtn)

        errorCard.addView(errorTitleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        errorCard.addView(errorHintView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(16)
        })
        errorCard.addView(errBtns)
        errorOverlay.addView(
            errorCard,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )

        webFrame.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        webFrame.addView(loadingChip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = dp(8)
            rightMargin = dp(10)
        })
        webFrame.addView(errorOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        webFrame.addView(customVideoOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        webContainer.addView(toolbarBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        webContainer.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)))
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
        CockpitUiToolkit.applyCardDepth(card, context, elevationDp = 3)
        CockpitUiToolkit.attachPressFeedback(card, pressScale = 0.96f)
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
            holder.card.background = palette.interactiveSurfaceDrawable(
                context = context,
                bgColor = palette.cardSurface,
                strokeColor = palette.hairlineColor(),
                cornerRadiusPx = cardRadius,
            )
            holder.label.setTextColor(palette.textPrimary)
        }
        toolbarBar.background = palette.nativeCardDrawable(
            context = context,
            cornerRadiusPx = 0f,
            strokeColor = palette.hairlineColor(),
        )
        styleIconLabelPill(appsBtn, appsBtnIcon, appsBtnLabel, primary = false, pillRadius = pillRadius)
        styleCompactIconBtn(backBtnFrame, backBtnIcon, primary = false, pillRadius = pillRadius)
        styleCompactIconBtn(playBtnFrame, playBtnIcon, primary = true, pillRadius = pillRadius)
        styleCompactIconBtn(reloadBtnFrame, reloadBtnIcon, primary = false, pillRadius = pillRadius)
        styleMuteBtn(pillRadius)
        refreshShieldButton()
        refreshBtButton()
        styleIconLabelPill(expandBtn, expandBtnIcon, expandBtnLabel, primary = true, pillRadius = pillRadius)

        CockpitUiToolkit.styleCapsuleProgressBar(progressBar, palette, context)
        loadingChip.setTextColor(palette.textPrimary)
        loadingChip.background = palette.nativeCardDrawable(context, pillRadius, elevated = true, strokeColor = palette.hairlineColor())

        errorOverlay.setBackgroundColor(
            Color.argb(
                if (palette.isLight) 170 else 190,
                Color.red(palette.bgBottom),
                Color.green(palette.bgBottom),
                Color.blue(palette.bgBottom),
            ),
        )
        errorCard.background = palette.nativeCardDrawable(
            context = context,
            cornerRadiusPx = cardRadius,
            elevated = true,
            strokeColor = palette.hairlineColor(),
        )
        errorTitleView.setTextColor(palette.textPrimary)
        errorHintView.setTextColor(palette.textSecondary)
        styleIconLabelPill(retryBtn, retryBtnIcon, retryBtnLabel, primary = true, pillRadius = pillRadius)
        styleIconLabelPill(backToAppsBtn, backToAppsIcon, backToAppsLabel, primary = false, pillRadius = pillRadius)

        webView?.setBackgroundColor(palette.bgBottom)
    }

    private fun styleIconLabelPill(
        container: LinearLayout,
        icon: ImageView,
        label: TextView,
        primary: Boolean,
        pillRadius: Float,
    ) {
        if (primary) {
            container.background = currentPalette.primaryCtaDrawable(context, pillRadius)
            container.elevation = dp(3).toFloat()
            icon.imageTintList = ColorStateList.valueOf(currentPalette.ctaText)
            label.setTextColor(currentPalette.ctaText)
        } else {
            container.background = currentPalette.tonalIconButtonDrawable(context, pillRadius, active = false)
            container.elevation = 0f
            icon.imageTintList = ColorStateList.valueOf(currentPalette.accent)
            label.setTextColor(currentPalette.textPrimary)
        }
    }

    private fun styleCompactIconBtn(
        frame: FrameLayout,
        icon: ImageView,
        primary: Boolean,
        pillRadius: Float,
        active: Boolean = false,
    ) {
        if (primary) {
            frame.background = currentPalette.primaryCtaDrawable(context, dp(24).toFloat())
            frame.elevation = dp(3).toFloat()
            icon.imageTintList = ColorStateList.valueOf(currentPalette.ctaText)
        } else {
            frame.background = currentPalette.tonalIconButtonDrawable(context, pillRadius, active = active, circular = true)
            frame.elevation = 0f
            icon.imageTintList = ColorStateList.valueOf(if (active) currentPalette.accent else currentPalette.textPrimary)
        }
    }

    private fun styleMuteBtn(pillRadius: Float = dp(currentPalette.pillCornerDp).toFloat()) {
        muteBtnIcon.setImageResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up)
        styleCompactIconBtn(muteBtnFrame, muteBtnIcon, primary = false, pillRadius = pillRadius, active = muted)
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
                    onExpandFullscreen(activePlaybackUrl())
                }
            }
        }
        CarWebHelper.prepareAndLoadUrl(webView, currentUrl)
        refreshShieldButton()
        refreshBtButton()
    }

    private fun activePlaybackUrl(): String =
        webView?.url?.takeIf { it.startsWith("https://", ignoreCase = true) } ?: currentUrl

    fun closeWebPlayer() {
        if (!isWebOpen) return
        customVideoOverlay.removeAllViews()
        customVideoOverlay.visibility = View.GONE
        activeCustomViewCallback?.onCustomViewHidden()
        activeCustomViewCallback = null
        isWebOpen = false
        webView?.let { wv ->
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.onPause()
        }
        playBtnIcon.setImageResource(R.drawable.ic_play_arrow)
        webContainer.visibility = View.GONE
        gridScroll.visibility = View.VISIBLE
        CarMediaBridge.unbindWebController()
        CarMediaBridge.updateMode(CarDisplay.Mode.COCKPIT)
    }

    fun syncWebStatus() {
        if (!isWebOpen) return
        CarWebHelper.queryPlayingState(webView) { title, playing ->
            playBtnIcon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow)
            CarMediaBridge.updateWebStatus(title, playing, muted)
        }
        refreshBtButton()
    }

    fun toggleWebPlayPause() {
        CarWebHelper.togglePlayPause(webView, muted) { title, playing ->
            playBtnIcon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow)
            CarMediaBridge.updateWebStatus(title, playing, muted)
        }
    }

    private fun toggleWebMute() {
        muted = !muted
        CarWebHelper.applyMuteState(webView, muted)
        styleMuteBtn()
        syncWebStatus()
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
        shieldBtnLabel.text = if (shieldEnabled && blockedAdsCount > 0) {
            "$baseLabel · $blockedAdsCount"
        } else {
            baseLabel
        }
        val tint = if (shieldEnabled) currentPalette.success else currentPalette.textSecondary
        val pillRadius = dp(currentPalette.pillCornerDp).toFloat()
        shieldBtn.background = currentPalette.tonalIconButtonDrawable(
            context = context,
            cornerRadiusPx = pillRadius,
            active = shieldEnabled,
        )
        shieldBtnIcon.imageTintList = ColorStateList.valueOf(tint)
        shieldBtnLabel.setTextColor(if (shieldEnabled) currentPalette.textPrimary else currentPalette.textSecondary)
    }

    private fun refreshBtButton() {
        val audio = CarAudioRouter.state.value
        val btActive = audio.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
            audio.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
        btAudioLabel.text = if (btActive) {
            "BT · ${(audio.bluetoothDeviceName ?: "Auto").take(10)}"
        } else {
            context.getString(R.string.cockpit_audio_speaker_short)
        }
        val tint = if (btActive) currentPalette.success else currentPalette.warning
        btAudioLabel.setTextColor(tint)
        btAudioIcon.imageTintList = ColorStateList.valueOf(tint)
        btAudioBtn.background = currentPalette.interactiveSurfaceDrawable(
            context = context,
            bgColor = currentPalette.cardElevated,
            strokeColor = tint,
            cornerRadiusPx = dp(currentPalette.pillCornerDp).toFloat(),
        )
    }

    fun destroy() {
        isWebOpen = false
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
    }

    private fun iconLabelPill(
        iconRes: Int,
        labelText: String,
        desc: String = labelText,
        onClick: () -> Unit,
    ): Triple<LinearLayout, ImageView, TextView> {
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        val label = TextView(context).apply {
            text = labelText
            textSize = 12f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(14), dp(8))
            contentDescription = desc
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            CockpitUiToolkit.attachPressFeedback(this)
            addView(icon, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(6) })
            addView(label)
        }
        return Triple(pill, icon, label)
    }

    private fun compactIconBtn(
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
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            isClickable = true
            isFocusable = true
            contentDescription = desc
            setOnClickListener { onClick() }
            addView(icon, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        CockpitUiToolkit.attachPressFeedback(frame, pressScale = 0.92f)
        return frame to icon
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
