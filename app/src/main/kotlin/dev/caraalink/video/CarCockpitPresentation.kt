package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.car.CarImageStore
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.DashboardConfig
import dev.caraalink.settings.ShortcutType
import dev.caraalink.ui.isCarConnected

/**
 * Full-screen widescreen Automotive Cockpit rendered directly on the car's display.
 * Shows detected vehicle art & info, live GPS speed, clock, battery, link FPS,
 * Bluetooth audio route toggle, media playback controls, and touch-friendly
 * video/streaming launchers alongside one-tap Android Auto launch.
 */
class CarCockpitPresentation(
    context: Context,
    display: Display,
    private val onOpenAa: () -> Unit,
    private val onOpenWeb: (String) -> Unit,
) : Presentation(context, display) {

    private val main = Handler(Looper.getMainLooper())
    private val telemetryMonitor = CockpitTelemetryMonitor(context)

    private lateinit var speedValueView: TextView
    private lateinit var clockValueView: TextView
    private lateinit var batteryValueView: TextView
    private lateinit var linkValueView: TextView
    private lateinit var carTitleView: TextView
    private lateinit var carSubView: TextView
    private lateinit var carImageView: ImageView
    private lateinit var audioPillView: TextView
    private lateinit var playPauseView: TextView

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

        val metrics = context.resources.displayMetrics
        val portrait = metrics.heightPixels > metrics.widthPixels

        val root = LinearLayout(context).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setBackgroundColor(BACKGROUND)
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }

        val leftPane = buildVehicleTelemetryPane()
        val rightPane = buildLauncherPane()

        if (portrait) {
            val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(leftPane, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(rightPane, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(16)
                })
            }
            scroll.addView(container)
            root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            root.addView(leftPane, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.43f).apply {
                rightMargin = dp(16)
            })
            root.addView(rightPane, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.57f))
        }

        setContentView(root)
        refreshUi()
        main.postDelayed(refreshTick, 1_000L)
    }

    private fun buildVehicleTelemetryPane(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardDrawable(SURFACE, BORDER, dp(20))
        }

        // Vehicle header + thumbnail
        val heroRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        carImageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = cardDrawable(TRACK, BORDER, dp(16))
            clipToOutline = true
        }
        heroRow.addView(carImageView, LinearLayout.LayoutParams(dp(96), dp(96)).apply { rightMargin = dp(14) })

        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        carTitleView = TextView(context).apply {
            textSize = 20f
            setTextColor(TEXT)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        carSubView = TextView(context).apply {
            textSize = 13f
            setTextColor(TEAL)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(carTitleView)
        titleCol.addView(carSubView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        heroRow.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(heroRow)

        // Metrics grid (2x2)
        val metricsRow1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        speedValueView = addMetricTile(metricsRow1, context.getString(R.string.cockpit_speed_unit), TEAL, rightMarginDp = 8)
        clockValueView = addMetricTile(metricsRow1, context.getString(R.string.cockpit_clock_label), TEXT, rightMarginDp = 0)
        card.addView(metricsRow1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(14)
        })

        val metricsRow2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        batteryValueView = addMetricTile(metricsRow2, context.getString(R.string.cockpit_battery_label), EMERALD, rightMarginDp = 8)
        linkValueView = addMetricTile(metricsRow2, context.getString(R.string.tile_link), CYAN, rightMarginDp = 0)
        card.addView(metricsRow2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        // Interactive Bluetooth Audio pill
        audioPillView = TextView(context).apply {
            textSize = 14f
            setTextColor(TEXT)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(52)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = cardDrawable(Color.parseColor("#18294F"), TEAL, dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                CarAudioRouter.toggleQuickBluetoothRoute(context)
                refreshUi()
            }
        }
        card.addView(audioPillView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        return card
    }

    private fun addMetricTile(
        parent: LinearLayout,
        label: String,
        valueColor: Int,
        rightMarginDp: Int,
    ): TextView {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = cardDrawable(TRACK, BORDER, dp(14))
        }
        val valView = TextView(context).apply {
            textSize = 20f
            setTextColor(valueColor)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        val lblView = TextView(context).apply {
            text = label
            textSize = 11f
            setTextColor(MUTED)
            maxLines = 1
        }
        box.addView(valView)
        box.addView(lblView)
        parent.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(rightMarginDp)
        })
        return valView
    }

    private fun buildLauncherPane(): LinearLayout {
        val pane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = cardDrawable(SURFACE, BORDER, dp(20))
        }

        // Top action header: Title + Android Auto button
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(context).apply {
            text = context.getString(R.string.cockpit_car_title)
            textSize = 18f
            setTextColor(TEXT)
            typeface = Typeface.DEFAULT_BOLD
        })
        titleCol.addView(TextView(context).apply {
            text = context.getString(R.string.streaming_subtitle)
            textSize = 12f
            setTextColor(MUTED)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val aaBtn = TextView(context).apply {
            text = context.getString(R.string.car_open_aa)
            textSize = 14f
            setTextColor(ON_TEAL)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(52)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = cardDrawable(TEAL, TEAL, dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpenAa() }
        }
        header.addView(aaBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(10)
        })
        pane.addView(header)

        // Media transport controls bar
        val mediaBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val prevBtn = mediaButton("⏮", TRACK, TEXT) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
        playPauseView = mediaButton("▶ / ⏸", Color.parseColor("#18294F"), TEAL) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            refreshUi()
        }
        val nextBtn = mediaButton("⏭", TRACK, TEXT) {
            CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT)
        }
        mediaBar.addView(prevBtn, LinearLayout.LayoutParams(0, dp(52), 1f).apply { rightMargin = dp(8) })
        mediaBar.addView(playPauseView, LinearLayout.LayoutParams(0, dp(52), 1.4f).apply { rightMargin = dp(8) })
        mediaBar.addView(nextBtn, LinearLayout.LayoutParams(0, dp(52), 1f))
        pane.addView(mediaBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        // Streaming & custom web shortcuts grid
        val webApps = buildList {
            add(Triple("YouTube", "https://m.youtube.com", Color.parseColor("#FF4B5C")))
            add(Triple("YT Music", "https://music.youtube.com", Color.parseColor("#FF6B4A")))
            add(Triple("Twitch", "https://m.twitch.tv", Color.parseColor("#A78BFA")))
            add(Triple("Plex", "https://app.plex.tv", Color.parseColor("#FFB038")))
            val custom = DashboardConfig.load(context).customShortcuts.filter { it.type == ShortcutType.WEB }
            for (s in custom.take(2)) {
                add(Triple(s.label, s.target, CYAN))
            }
        }

        val gridScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val gridCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (pair in webApps.chunked(2)) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((idx, item) in pair.withIndex()) {
                val (label, url, accent) = item
                val tile = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(68)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = cardDrawable(TRACK, accent, dp(16))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onOpenWeb(url) }
                    addView(TextView(context).apply {
                        text = label
                        textSize = 16f
                        setTextColor(TEXT)
                        typeface = Typeface.DEFAULT_BOLD
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(TextView(context).apply {
                        text = context.getString(R.string.streaming_watch_in_car)
                        textSize = 12f
                        setTextColor(accent)
                        maxLines = 1
                    })
                }
                row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx == 0 && pair.size > 1) rightMargin = dp(10)
                })
            }
            if (pair.size == 1) {
                row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = dp(10) })
            }
            gridCol.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            })
        }
        gridScroll.addView(gridCol)
        pane.addView(gridScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(4)
        })

        // Parked notice footer
        pane.addView(
            TextView(context).apply {
                text = context.getString(R.string.streaming_parked_notice)
                textSize = 11f
                setTextColor(AMBER)
                maxLines = 2
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )

        return pane
    }

    private fun mediaButton(label: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 15f
        setTextColor(fg)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = cardDrawable(bg, BORDER, dp(14))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun refreshUi() {
        val snap = ConnectionStateHolder.snapshot
        val activeProfile = AppSettings.activeCarProfile(context)
        val visual = CarImageStore.resolve(context, activeProfile, snap)
        val telemetry = telemetryMonitor.state.value
        val audioRoute = CarAudioRouter.state.value

        carTitleView.text = visual.detected.displayName ?: snap.carName ?: context.getString(R.string.nearby_your_car)
        val styleLabel = context.getString(visual.style.labelRes)
        val profileLabel = activeProfile.ifBlank { context.getString(R.string.profiles_default) }
        carSubView.text = "$styleLabel · $profileLabel"

        val customFile = visual.customImagePath?.let { java.io.File(it) }?.takeIf { it.exists() }
        if (customFile != null) {
            runCatching { BitmapFactory.decodeFile(customFile.absolutePath) }.getOrNull()?.let {
                carImageView.setImageBitmap(it)
            } ?: carImageView.setImageResource(visual.style.drawableRes)
        } else {
            carImageView.setImageResource(visual.style.drawableRes)
        }

        speedValueView.text = telemetry.speedKmh?.let { "$it" } ?: "--"
        clockValueView.text = telemetry.clockText.ifBlank { "--:--" }
        batteryValueView.text = buildString {
            append("${telemetry.batteryPercent}%")
            if (telemetry.isCharging) append(" ⚡")
        }

        val fps = maxOf(PerfStats.aaFps().toInt(), PerfStats.mirrorFps().toInt())
        linkValueView.text = when {
            snap.phase.isCarConnected() && fps > 0 -> "${if (snap.link == CarLink.CABLE) "USB" else "Wi-Fi"} ${fps}fps"
            snap.phase.isCarConnected() -> if (snap.link == CarLink.CABLE) "USB" else "Wi-Fi"
            else -> context.getString(R.string.telemetry_idle)
        }

        val btActive = audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
            audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
        audioPillView.text = when {
            btActive -> context.getString(
                R.string.cockpit_audio_bt_active,
                audioRoute.bluetoothDeviceName ?: context.getString(R.string.cockpit_audio_bt_generic),
            )
            audioRoute.setting == AppSettings.AaAudioRoute.DEVICE_ONLY ->
                context.getString(R.string.cockpit_audio_forced_phone)
            else -> context.getString(R.string.cockpit_audio_phone_no_bt)
        }
        val audioStroke = if (btActive) EMERALD else AMBER
        audioPillView.background = cardDrawable(Color.parseColor("#18294F"), audioStroke, dp(14))

        val musicPlaying = CarAudioRouter.isSystemMusicActive(context)
        playPauseView.text = if (musicPlaying) "⏸" else "▶"
    }

    override fun dismiss() {
        main.removeCallbacks(refreshTick)
        telemetryMonitor.stop()
        super.dismiss()
    }

    private fun cardDrawable(bgColor: Int, strokeColor: Int, radiusPx: Int) =
        GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = radiusPx.toFloat()
            setStroke(dp(1), strokeColor)
        }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        val BACKGROUND = Color.parseColor("#0A0C15")
        val SURFACE = Color.parseColor("#161B2E")
        val TRACK = Color.parseColor("#222942")
        val BORDER = Color.parseColor("#2D3759")
        val TEAL = Color.parseColor("#5EA8FF")
        val ON_TEAL = Color.parseColor("#07132B")
        val CYAN = Color.parseColor("#A78BFA")
        val EMERALD = Color.parseColor("#38E8A2")
        val TEXT = Color.parseColor("#F4F6FC")
        val MUTED = Color.parseColor("#98A4C7")
        val AMBER = Color.parseColor("#FF8A4C")
    }
}
