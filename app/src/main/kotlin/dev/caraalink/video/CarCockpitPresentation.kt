package dev.caraalink.video

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import dev.caraalink.car.CarImageStore
import dev.caraalink.cockpit.CarNavigationHelper
import dev.caraalink.cockpit.CarWeatherRepository
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.cockpit.NavShortcutKind
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.media.CarMediaSessionStore
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.DashboardConfig
import dev.caraalink.settings.ShortcutType
import dev.caraalink.ui.isCarConnected

/**
 * Full-screen EV Automotive Infotainment Cockpit rendered on the car's display.
 *
 * Layout:
 * - Persistent Left Dock (76dp): Home/Launcher button, Outfit digital clock, link status badge,
 *   Voice button, and 3 quick shortcuts (Android Auto, BT/Phone Audio toggle, Home Navigation).
 * - Horizontal Split-Screen (65% / 35%):
 *   - Left Panel (65%): Clean 4x2 squircle app & streaming launcher grid (64dp+ touch targets).
 *   - Right Panel (35%): Dark Bento cards for Vehicle/Telemetry, Weather, and Media controls.
 */
class CarCockpitPresentation(
    context: Context,
    display: Display,
    private val onOpenAa: () -> Unit,
    private val onOpenWeb: (String) -> Unit,
) : Presentation(context, display) {

    private val main = Handler(Looper.getMainLooper())
    private val telemetryMonitor = CockpitTelemetryMonitor(context)

    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private lateinit var dockClockView: TextView
    private lateinit var dockLinkDot: View
    private lateinit var dockLinkBadgeView: TextView
    private lateinit var dockAudioIcon: ImageView

    private lateinit var speedValueView: TextView
    private lateinit var speedUnitView: TextView
    private lateinit var linkValueView: TextView
    private lateinit var carTitleView: TextView
    private lateinit var carSubView: TextView
    private lateinit var carImageView: ImageView

    private lateinit var weatherIconView: TextView
    private lateinit var weatherTempView: TextView
    private lateinit var weatherDescView: TextView

    private lateinit var mediaTitleView: TextView
    private lateinit var mediaSubView: TextView
    private lateinit var audioPillView: TextView
    private lateinit var playPauseView: TextView

    private var launcherScrollView: ScrollView? = null
    private var splitWebContainer: LinearLayout? = null
    private var splitWebView: WebView? = null
    private var splitProgressBar: ProgressBar? = null
    private lateinit var splitToggleBtn: TextView
    private var splitActive = false
    private var currentSplitUrl = "https://m.youtube.com"

    private val refreshTick = object : Runnable {
        override fun run() {
            refreshUi()
            main.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CarAudioRouter.startMonitoring(context)
        telemetryMonitor.start()
        CarWeatherRepository.refreshIfNeeded(context)
        CarMediaSessionStore.refreshPermission(context)

        val metrics = context.resources.displayMetrics
        val portrait = metrics.heightPixels > metrics.widthPixels

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(BG_TOP, BG_MIDNIGHT),
            )
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        // 1. Persistent Left Dock (76dp)
        val dock = buildLeftDock()
        root.addView(
            dock,
            LinearLayout.LayoutParams(dp(76), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = dp(14)
            },
        )

        // 2. Main Split-Screen Area (65% Left Launcher / 35% Right Bento Column)
        val launcherPanel = buildLauncherPanel()
        val bentoColumn = buildBentoColumn()

        if (portrait) {
            val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
            val stack = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(launcherPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(
                    bentoColumn,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(12)
                    },
                )
            }
            scroll.addView(stack)
            root.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        } else {
            val splitRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(
                    launcherPanel,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.65f).apply {
                        rightMargin = dp(14)
                    },
                )
                addView(bentoColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.35f))
            }
            root.addView(splitRow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }

        setContentView(root)
        refreshUi()
        main.postDelayed(refreshTick, 1_000L)
    }

    private fun buildLeftDock(): LinearLayout {
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(12), dp(8), dp(12))
            background = bentoDrawable(CARD_SURFACE, BORDER_HAIRLINE, dp(22))
        }

        // Home / Launcher reset button
        dock.addView(
            dockIconButton(
                iconRes = R.drawable.ic_home,
                bgColor = ACCENT_SOFT,
                strokeColor = ACCENT,
                tintColor = ACCENT_LIGHT,
            ) {
                exitSplitMode()
                launcherScrollView?.smoothScrollTo(0, 0)
                CarWeatherRepository.refreshIfNeeded(context, force = true)
                refreshUi()
            },
        )

        // Outfit Digital Clock
        dockClockView = TextView(context).apply {
            textSize = 16f
            typeface = outfitTypeface
            setTextColor(TEXT_PRIMARY)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        dock.addView(
            dockClockView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )

        // Connection link status pill
        val statusPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(4), dp(6), dp(4))
            background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(10))
        }
        dockLinkDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(EMERALD)
            }
        }
        dockLinkBadgeView = TextView(context).apply {
            textSize = 10f
            typeface = outfitTypeface
            setTextColor(TEXT_MUTED)
            maxLines = 1
        }
        statusPill.addView(dockLinkDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(4) })
        statusPill.addView(dockLinkBadgeView)
        dock.addView(
            statusPill,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            },
        )

        dock.addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))

        // Voice Command trigger
        dock.addView(
            dockIconButton(
                iconRes = R.drawable.ic_mic,
                bgColor = ACCENT,
                strokeColor = ACCENT_LIGHT,
                tintColor = Color.WHITE,
            ) {
                triggerVoiceAssistant()
            },
        )

        // 3 Quick Shortcuts: Android Auto, Audio Route Toggle, Navigate Home
        dock.addView(
            dockIconButton(
                iconRes = R.drawable.ic_car,
                bgColor = TILE_ELEVATED,
                strokeColor = BORDER_HAIRLINE,
                tintColor = ACCENT_LIGHT,
            ) {
                onOpenAa()
            },
            dockButtonMargin(),
        )

        val audioBtn = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(16))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshUi()
            }
        }
        dockAudioIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_headphones)
            setColorFilter(EMERALD)
        }
        audioBtn.addView(dockAudioIcon, LinearLayout.LayoutParams(dp(22), dp(22)))
        dock.addView(audioBtn, LinearLayout.LayoutParams(dp(52), dp(52)).apply { topMargin = dp(8) })

        dock.addView(
            dockIconButton(
                iconRes = R.drawable.ic_play_circle,
                bgColor = TILE_ELEVATED,
                strokeColor = BORDER_HAIRLINE,
                tintColor = Color.parseColor("#EF4444"),
            ) {
                openSplitWeb("https://m.youtube.com")
            },
            dockButtonMargin(),
        )

        return dock
    }

    private fun dockButtonMargin() = LinearLayout.LayoutParams(dp(52), dp(52)).apply {
        topMargin = dp(8)
    }

    private fun dockIconButton(
        iconRes: Int,
        bgColor: Int,
        strokeColor: Int,
        tintColor: Int,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        background = bentoDrawable(bgColor, strokeColor, dp(16))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        addView(
            ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(tintColor)
            },
            LinearLayout.LayoutParams(dp(22), dp(22)),
        )
    }

    private fun buildLauncherPanel(): LinearLayout {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(16))
            background = bentoDrawable(CARD_SURFACE, BORDER_HAIRLINE, dp(22))
        }

        // Header row
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(context).apply {
            text = context.getString(R.string.cockpit_car_title)
            textSize = 20f
            typeface = outfitTypeface
            setTextColor(TEXT_PRIMARY)
        })
        titleCol.addView(TextView(context).apply {
            text = context.getString(R.string.streaming_subtitle)
            textSize = 12f
            typeface = jakartaTypeface
            setTextColor(TEXT_MUTED)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        splitToggleBtn = TextView(context).apply {
            text = context.getString(R.string.cockpit_split_mode)
            textSize = 12f
            typeface = outfitTypeface
            setTextColor(ACCENT_LIGHT)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(16))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (splitActive) exitSplitMode() else openSplitWeb(currentSplitUrl)
            }
        }
        header.addView(
            splitToggleBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            },
        )

        val aaPill = TextView(context).apply {
            text = context.getString(R.string.car_open_aa)
            textSize = 13f
            typeface = outfitTypeface
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = bentoDrawable(ACCENT, ACCENT_LIGHT, dp(16))
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpenAa() }
        }
        header.addView(
            aaPill,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            },
        )
        panel.addView(header)

        // Content host swapping between 4x2 Launcher Grid and Split-Screen HTTPS WebView
        val contentHost = FrameLayout(context)

        val tiles = buildLauncherTiles()
        val gridScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        launcherScrollView = gridScroll

        val gridContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        for (rowItems in tiles.chunked(4)) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for ((idx, item) in rowItems.withIndex()) {
                val cell = buildSquircleLauncherCell(item)
                row.addView(
                    cell,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < 3) rightMargin = dp(10)
                    },
                )
            }
            repeat(4 - rowItems.size) {
                row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            }
            gridContainer.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(12)
                },
            )
        }
        gridScroll.addView(gridContainer)
        contentHost.addView(
            gridScroll,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        val splitBox = buildSplitWebContainer()
        splitWebContainer = splitBox
        contentHost.addView(
            splitBox,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        panel.addView(
            contentHost,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(8)
            },
        )

        // Parked notice footer
        panel.addView(
            TextView(context).apply {
                text = context.getString(R.string.streaming_parked_notice)
                textSize = 11f
                typeface = jakartaTypeface
                setTextColor(AMBER)
                maxLines = 2
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )

        return panel
    }

    private data class LauncherTile(
        val label: String,
        val badgeText: String,
        val iconRes: Int? = null,
        val accentColor: Int,
        val onClick: () -> Unit,
    )

    private fun buildLauncherTiles(): List<LauncherTile> {
        val customWeb = DashboardConfig.load(context).customShortcuts.filter { it.type == ShortcutType.WEB }
        val slot6 = customWeb.getOrNull(0)?.let { s ->
            LauncherTile(s.label, s.label.take(2).uppercase(), null, ACCENT_LIGHT) { openSplitWeb(s.target) }
        } ?: LauncherTile(
            context.getString(R.string.cockpit_nav_home),
            "H",
            R.drawable.ic_home,
            EMERALD,
        ) { CarNavigationHelper.navigate(context, NavShortcutKind.HOME) }

        val slot7 = customWeb.getOrNull(1)?.let { s ->
            LauncherTile(s.label, s.label.take(2).uppercase(), null, ACCENT_LIGHT) { openSplitWeb(s.target) }
        } ?: LauncherTile(
            context.getString(R.string.cockpit_nav_work),
            "W",
            R.drawable.ic_car,
            Color.parseColor("#38BDF8"),
        ) { CarNavigationHelper.navigate(context, NavShortcutKind.WORK) }

        return listOf(
            LauncherTile("Android Auto", "AA", R.drawable.ic_car, ACCENT) { onOpenAa() },
            LauncherTile("YouTube", "YT", null, Color.parseColor("#EF4444")) { openSplitWeb("https://m.youtube.com") },
            LauncherTile("YT Music", "YM", null, Color.parseColor("#F97316")) { openSplitWeb("https://music.youtube.com") },
            LauncherTile("Twitch", "TW", null, Color.parseColor("#8B5CF6")) { openSplitWeb("https://m.twitch.tv") },
            LauncherTile("Plex", "PX", null, Color.parseColor("#D97706")) { openSplitWeb("https://app.plex.tv") },
            slot6,
            slot7,
            LauncherTile(
                context.getString(R.string.quick_audio),
                "BT",
                R.drawable.ic_headphones,
                EMERALD,
            ) {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshUi()
            },
        )
    }

    private fun buildSplitWebContainer(): LinearLayout {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(16))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val barScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun toolbarPill(label: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(context).apply {
            text = label
            textSize = 12f
            typeface = outfitTypeface
            setTextColor(fg)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = bentoDrawable(bg, BORDER_HAIRLINE, dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val pillParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { rightMargin = dp(6) }

        bar.addView(toolbarPill("✕", CARD_SURFACE, TEXT_PRIMARY) { exitSplitMode() }, pillParams)
        bar.addView(
            toolbarPill("◀", CARD_SURFACE, TEXT_PRIMARY) {
                val wv = splitWebView
                if (wv != null && wv.canGoBack()) wv.goBack() else exitSplitMode()
            },
            pillParams,
        )
        bar.addView(
            toolbarPill("⏯", ACCENT, Color.WHITE) { toggleSplitPlayPause() },
            pillParams,
        )
        for ((label, url) in SPLIT_PRESETS) {
            bar.addView(toolbarPill(label, ACCENT_SOFT, ACCENT_LIGHT) { openSplitWeb(url) }, pillParams)
        }
        bar.addView(
            toolbarPill(context.getString(R.string.web_remote_fullscreen), CARD_SURFACE, EMERALD) {
                val target = currentSplitUrl
                exitSplitMode()
                onOpenWeb(target)
            },
        )
        barScroll.addView(bar)

        val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            progressTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(CARD_SURFACE)
        }
        splitProgressBar = progress

        container.addView(barScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        container.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)).apply {
            topMargin = dp(4)
            bottomMargin = dp(4)
        })
        return container
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureSplitWebView(): WebView {
        splitWebView?.let { return it }
        val wv = WebView(context).apply {
            setBackgroundColor(BG_MIDNIGHT)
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
                    splitProgressBar?.progress = newProgress
                    splitProgressBar?.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val scheme = request?.url?.scheme?.lowercase()
                    return scheme != "https"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    splitProgressBar?.visibility = View.GONE
                    url?.let { currentSplitUrl = it }
                }
            }
        }
        splitWebContainer?.addView(wv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        splitWebView = wv
        return wv
    }

    private fun openSplitWeb(rawUrl: String) {
        val safeUrl = CarMediaBridge.normalizeHttpsUrl(rawUrl) ?: return
        currentSplitUrl = safeUrl
        splitActive = true
        launcherScrollView?.visibility = View.GONE
        splitWebContainer?.visibility = View.VISIBLE
        splitToggleBtn.text = context.getString(R.string.cockpit_split_grid)
        splitToggleBtn.background = bentoDrawable(ACCENT_SOFT, ACCENT, dp(16))
        val wv = ensureSplitWebView()
        wv.loadUrl(safeUrl)
        CarMediaBridge.bindWebController { cmd ->
            main.post {
                when (cmd) {
                    WebMediaCommand.PLAY_PAUSE -> toggleSplitPlayPause()
                    WebMediaCommand.TOGGLE_MUTE -> splitWebView?.evaluateJavascript(
                        "document.querySelectorAll('video,audio').forEach(function(m){m.muted=!m.muted;});",
                        null,
                    )
                    WebMediaCommand.RELOAD -> splitWebView?.reload()
                    WebMediaCommand.BACK -> {
                        val activeWv = splitWebView
                        if (activeWv != null && activeWv.canGoBack()) activeWv.goBack() else exitSplitMode()
                    }
                }
            }
        }
    }

    private fun exitSplitMode() {
        if (!splitActive) return
        splitActive = false
        CarMediaBridge.unbindWebController()
        splitWebContainer?.visibility = View.GONE
        launcherScrollView?.visibility = View.VISIBLE
        splitToggleBtn.text = context.getString(R.string.cockpit_split_mode)
        splitToggleBtn.background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(16))
    }

    private fun toggleSplitPlayPause() {
        splitWebView?.evaluateJavascript(
            "(function(){var m=document.querySelector('video,audio');if(m){if(m.paused){m.play();}else{m.pause();}return !m.paused;}return false;})();",
            null,
        )
    }

    private fun buildSquircleLauncherCell(item: LauncherTile): LinearLayout {
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(12), dp(8), dp(10))
            background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(20))
            isClickable = true
            isFocusable = true
            setOnClickListener { item.onClick() }
        }

        // Squircle 64dp+ touch-friendly icon badge
        val squircle = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.argb(46, Color.red(item.accentColor), Color.green(item.accentColor), Color.blue(item.accentColor)))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.argb(115, Color.red(item.accentColor), Color.green(item.accentColor), Color.blue(item.accentColor)))
            }
        }
        if (item.iconRes != null) {
            squircle.addView(
                ImageView(context).apply {
                    setImageResource(item.iconRes)
                    setColorFilter(item.accentColor)
                },
                LinearLayout.LayoutParams(dp(28), dp(28)),
            )
        } else {
            squircle.addView(TextView(context).apply {
                text = item.badgeText
                textSize = 20f
                typeface = outfitTypeface
                setTextColor(item.accentColor)
                gravity = Gravity.CENTER
            })
        }
        cell.addView(squircle, LinearLayout.LayoutParams(dp(64), dp(64)))

        cell.addView(
            TextView(context).apply {
                text = item.label
                textSize = 13f
                typeface = outfitTypeface
                setTextColor(TEXT_PRIMARY)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )
        return cell
    }

    private fun buildBentoColumn(): LinearLayout {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Card 1: Vehicle & Live Speed Telemetry Bento
        val telemetryCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = bentoDrawable(CARD_SURFACE, BORDER_HAIRLINE, dp(22))
        }

        val carRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        carImageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(14))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            clipToOutline = true
        }
        carRow.addView(carImageView, LinearLayout.LayoutParams(dp(86), dp(56)).apply { rightMargin = dp(12) })

        val carTitleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        carTitleView = TextView(context).apply {
            textSize = 16f
            typeface = outfitTypeface
            setTextColor(TEXT_PRIMARY)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        carSubView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            setTextColor(ACCENT_LIGHT)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        carTitleCol.addView(carTitleView)
        carTitleCol.addView(carSubView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })
        carRow.addView(carTitleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        telemetryCard.addView(carRow)

        // Speed + Link row
        val metricRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        speedValueView = TextView(context).apply {
            textSize = 34f
            typeface = outfitTypeface
            setTextColor(TEXT_PRIMARY)
            maxLines = 1
        }
        speedUnitView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            setTextColor(TEXT_MUTED)
            maxLines = 1
        }
        linkValueView = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            setTextColor(EMERALD)
            gravity = Gravity.END
            maxLines = 1
        }
        metricRow.addView(speedValueView)
        metricRow.addView(speedUnitView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(6)
            bottomMargin = dp(6)
        })
        metricRow.addView(linkValueView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            bottomMargin = dp(6)
        })
        telemetryCard.addView(metricRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        col.addView(telemetryCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Card 2: Weather Bento (CarWeatherRepository)
        val weatherCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = bentoDrawable(CARD_SURFACE, BORDER_HAIRLINE, dp(22))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarWeatherRepository.refreshIfNeeded(context, force = true)
                refreshUi()
            }
        }
        weatherIconView = TextView(context).apply {
            textSize = 26f
            gravity = Gravity.CENTER
        }
        weatherCard.addView(weatherIconView, LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10) })
        val weatherTextCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        weatherTempView = TextView(context).apply {
            textSize = 22f
            typeface = outfitTypeface
            setTextColor(TEXT_PRIMARY)
            maxLines = 1
        }
        weatherDescView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            setTextColor(TEXT_MUTED)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        weatherTextCol.addView(weatherTempView)
        weatherTextCol.addView(weatherDescView)
        weatherCard.addView(weatherTextCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(
            weatherCard,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            },
        )

        // Card 3: Media & Audio Bento (CarMediaBridge + CarMediaSessionStore + CarAudioRouter)
        val mediaCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = bentoDrawable(CARD_SURFACE, BORDER_HAIRLINE, dp(22))
        }
        mediaTitleView = TextView(context).apply {
            textSize = 15f
            typeface = outfitTypeface
            setTextColor(TEXT_PRIMARY)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaSubView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            setTextColor(TEXT_MUTED)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaCard.addView(mediaTitleView)
        mediaCard.addView(mediaSubView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })

        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val prevBtn = mediaButton("⏮", TILE_ELEVATED, TEXT_PRIMARY) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
        playPauseView = mediaButton("▶", ACCENT, Color.WHITE) {
            val mediaState = CarMediaBridge.state.value
            if (mediaState.mode == CarDisplay.Mode.MEDIA_WEB) {
                CarMediaBridge.sendWebCommand(WebMediaCommand.PLAY_PAUSE)
            } else {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            }
            refreshUi()
        }
        val nextBtn = mediaButton("⏭", TILE_ELEVATED, TEXT_PRIMARY) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT)
        }
        controlsRow.addView(prevBtn, LinearLayout.LayoutParams(0, dp(52), 1f).apply { rightMargin = dp(8) })
        controlsRow.addView(playPauseView, LinearLayout.LayoutParams(0, dp(52), 1.3f).apply { rightMargin = dp(8) })
        controlsRow.addView(nextBtn, LinearLayout.LayoutParams(0, dp(52), 1f))
        mediaCard.addView(
            controlsRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            },
        )

        audioPillView = TextView(context).apply {
            textSize = 12f
            typeface = jakartaTypeface
            setTextColor(TEXT_PRIMARY)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshUi()
            }
        }
        mediaCard.addView(
            audioPillView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )

        col.addView(
            mediaCard,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(12)
            },
        )

        return col
    }

    private fun mediaButton(label: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 16f
        setTextColor(fg)
        typeface = outfitTypeface
        gravity = Gravity.CENTER
        background = bentoDrawable(bg, BORDER_HAIRLINE, dp(14))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun triggerVoiceAssistant() {
        if (!CarAudioRouter.triggerVoiceAssistant(context)) {
            onOpenAa()
        }
    }

    private fun refreshUi() {
        val snap = ConnectionStateHolder.snapshot
        val activeProfile = AppSettings.activeCarProfile(context)
        val visual = CarImageStore.resolve(context, activeProfile, snap)
        val telemetry = telemetryMonitor.state.value
        val audioRoute = CarAudioRouter.state.value
        val speedUnit = AppSettings.speedUnit(context)
        val weather = CarWeatherRepository.state.value
        val mediaMeta = CarMediaSessionStore.state.value
        val bridgeState = CarMediaBridge.state.value

        // Dock updates
        dockClockView.text = telemetry.clockText.ifBlank { "--:--" }
        dockLinkBadgeView.text = if (snap.phase.isCarConnected()) {
            if (snap.link == CarLink.CABLE) "USB" else "Wi-Fi"
        } else {
            "--"
        }
        val dotColor = if (snap.phase.isCarConnected()) EMERALD else AMBER
        (dockLinkDot.background as? GradientDrawable)?.setColor(dotColor)

        val btActive = audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
            audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
        dockAudioIcon.setImageResource(if (btActive) R.drawable.ic_headphones else R.drawable.ic_volume_up)
        dockAudioIcon.setColorFilter(if (btActive) EMERALD else TEXT_MUTED)

        // Vehicle & Telemetry Bento
        carTitleView.text = visual.detected.displayName ?: snap.carName ?: context.getString(R.string.nearby_your_car)
        val styleLabel = context.getString(visual.style.labelRes)
        val profileLabel = activeProfile.ifBlank { context.getString(R.string.profiles_default) }
        carSubView.text = "$styleLabel · $profileLabel"

        val customFile = visual.customImagePath?.let { java.io.File(it) }?.takeIf { it.exists() }
        val customLoaded = customFile?.let { file ->
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }
        if (customLoaded != null) {
            carImageView.clearColorFilter()
            val hasAlphaBg = customLoaded.hasAlpha() &&
                Color.alpha(customLoaded.getPixel(0, 0)) < 245
            carImageView.scaleType = if (hasAlphaBg) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
            carImageView.setPadding(0, 0, 0, 0)
            carImageView.setImageBitmap(customLoaded)
        } else if (visual.isAutoMode) {
            carImageView.scaleType = ImageView.ScaleType.FIT_CENTER
            carImageView.setPadding(dp(12), dp(12), dp(12), dp(12))
            carImageView.setImageResource(R.drawable.ic_car)
            carImageView.setColorFilter(ACCENT_LIGHT)
        } else {
            carImageView.clearColorFilter()
            carImageView.scaleType = ImageView.ScaleType.FIT_CENTER
            carImageView.setPadding(dp(4), dp(4), dp(4), dp(4))
            carImageView.setImageResource(visual.style.drawableRes)
        }

        val speedDisplay = telemetry.speedKmh?.let { kmh ->
            if (speedUnit == AppSettings.SpeedUnit.MPH) (kmh * 0.621371).toInt() else kmh
        }
        speedValueView.text = speedDisplay?.toString() ?: "--"
        speedUnitView.text = context.getString(
            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit,
        )

        val fps = maxOf(PerfStats.aaFps().toInt(), PerfStats.mirrorFps().toInt())
        linkValueView.text = when {
            snap.phase.isCarConnected() && fps > 0 -> "${if (snap.link == CarLink.CABLE) "USB" else "Wi-Fi"} · ${fps}fps"
            snap.phase.isCarConnected() -> if (snap.link == CarLink.CABLE) "USB" else "Wi-Fi"
            else -> context.getString(R.string.telemetry_idle)
        }

        // Weather Bento
        val tempText = weather.formatTemperature(speedUnit)
        weatherIconView.text = weather.condition?.symbol ?: "⛅"
        weatherTempView.text = tempText ?: "--°"
        weatherDescView.text = when {
            weather.isLoading && tempText == null -> context.getString(R.string.cockpit_weather_loading)
            weather.condition != null -> context.getString(weather.condition.labelRes)
            else -> context.getString(R.string.cockpit_weather_unavailable)
        }

        // Media Bento
        val musicPlaying = mediaMeta.isPlaying || CarAudioRouter.isSystemMusicActive(context)
        mediaTitleView.text = when {
            bridgeState.mode == CarDisplay.Mode.MEDIA_WEB && !bridgeState.activeWebTitle.isNullOrBlank() ->
                bridgeState.activeWebTitle
            !mediaMeta.title.isNullOrBlank() -> mediaMeta.title
            musicPlaying -> context.getString(R.string.cockpit_media_playing)
            else -> context.getString(R.string.cockpit_media_ready)
        }
        mediaSubView.text = when {
            !mediaMeta.artist.isNullOrBlank() -> mediaMeta.artist
            else -> context.getString(R.string.cockpit_media_subtitle)
        }
        playPauseView.text = if (musicPlaying) "⏸" else "▶"

        audioPillView.text = when {
            btActive -> context.getString(
                R.string.cockpit_audio_bt_active,
                audioRoute.bluetoothDeviceName ?: context.getString(R.string.cockpit_audio_bt_generic),
            )
            audioRoute.setting == AppSettings.AaAudioRoute.DEVICE_ONLY ->
                context.getString(R.string.cockpit_audio_forced_phone)
            else -> context.getString(R.string.cockpit_audio_phone_no_bt)
        }
        audioPillView.background = bentoDrawable(
            TILE_ELEVATED,
            if (btActive) Color.argb(120, 52, 211, 153) else BORDER_HAIRLINE,
            dp(14),
        )
    }

    override fun dismiss() {
        main.removeCallbacks(refreshTick)
        CarMediaBridge.unbindWebController()
        splitWebView?.let { wv ->
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.destroy()
        }
        splitWebView = null
        telemetryMonitor.stop()
        super.dismiss()
    }

    private fun bentoDrawable(bgColor: Int, strokeColor: Int, radiusPx: Int) =
        GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = radiusPx.toFloat()
            setStroke(dp(1), strokeColor)
        }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        val SPLIT_PRESETS = listOf(
            "YouTube" to "https://m.youtube.com",
            "YT Music" to "https://music.youtube.com",
            "Maps" to "https://maps.google.com",
            "Waze" to "https://www.waze.com/live-map",
            "Twitch" to "https://m.twitch.tv",
            "Plex" to "https://app.plex.tv",
        )
        val BG_TOP = Color.parseColor("#14213D")
        val BG_MIDNIGHT = Color.parseColor("#0B1120")
        val CARD_SURFACE = Color.parseColor("#162032")
        val TILE_ELEVATED = Color.parseColor("#1E293B")
        val BORDER_HAIRLINE = Color.argb(20, 255, 255, 255)
        val ACCENT = Color.parseColor("#3B82F6")
        val ACCENT_LIGHT = Color.parseColor("#60A5FA")
        val ACCENT_SOFT = Color.parseColor("#1D3557")
        val EMERALD = Color.parseColor("#34D399")
        val TEXT_PRIMARY = Color.parseColor("#F8FAFC")
        val TEXT_MUTED = Color.parseColor("#94A3B8")
        val AMBER = Color.parseColor("#FBBF24")
    }
}
