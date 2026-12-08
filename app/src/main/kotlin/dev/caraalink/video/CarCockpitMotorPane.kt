package dev.caraalink.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import dev.caraalink.R
import dev.caraalink.obd.ObdConnectionState
import dev.caraalink.obd.ObdLiveSnapshot
import dev.caraalink.settings.AppSettings
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Modular car-display `Motor / OBD` pane displaying a live Canvas RPM tachometer gauge,
 * adaptive supported SAE J1979 sensor Bento grid, adapter connection state, and on-demand
 * read-only Mode 03 DTC diagnostic scanner.
 */
class CarCockpitMotorPane(
    private val context: Context,
    portrait: Boolean,
    private val onRequestDtcScan: () -> Unit,
    private val onRequestReconnect: () -> Unit,
) {
    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private var palette: CockpitPalette = CockpitThemes.resolvePalette(context)

    private val tachCard: LinearLayout
    private val tachView: ObdTachometerView
    private val adapterStatusView: TextView
    private val fastStrip: LinearLayout
    private val loadValueView: TextView
    private val throttleValueView: TextView
    private val ecuSpeedValueView: TextView
    private val reconnectBtn: LinearLayout
    private val reconnectBtnIcon: ImageView
    private val reconnectBtnLabel: TextView

    private val rightCard: LinearLayout
    private val sensorGridContainer: LinearLayout
    private val sleepHintView: TextView
    private val dtcHeaderRow: LinearLayout
    private val dtcScanBtn: LinearLayout
    private val dtcScanBtnIcon: ImageView
    private val dtcScanBtnLabel: TextView
    private val dtcStatusView: TextView

    private val tileViews = ArrayList<SensorTileViews>()

    val rootView: View

    private data class SensorTileSpec(
        val label: String,
        val value: String,
        val accentColor: Int,
    )

    private data class SensorTileViews(
        val card: LinearLayout,
        val label: TextView,
        val value: TextView,
    )

    init {
        tachCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        CockpitUiToolkit.applyCardDepth(tachCard, context, elevationDp = 4)
        val tachTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        adapterStatusView = TextView(context).apply {
            textSize = 11f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        reconnectBtnIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_refresh)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        reconnectBtnLabel = TextView(context).apply {
            text = context.getString(R.string.obd_reconnect_btn)
            textSize = 11.5f
            typeface = outfitTypeface
            maxLines = 1
        }
        reconnectBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(40)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { onRequestReconnect() }
            addView(reconnectBtnIcon, LinearLayout.LayoutParams(dp(15), dp(15)).apply { rightMargin = dp(6) })
            addView(reconnectBtnLabel)
        }
        CockpitUiToolkit.attachPressFeedback(reconnectBtn)
        tachTop.addView(adapterStatusView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        tachTop.addView(reconnectBtn)

        tachView = ObdTachometerView(context, outfitTypeface, jakartaTypeface)

        fastStrip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(6), dp(5))
        }
        ecuSpeedValueView = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        loadValueView = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        throttleValueView = TextView(context).apply {
            textSize = 12f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        CockpitUiToolkit.makeTabular(ecuSpeedValueView, loadValueView, throttleValueView)
        fastStrip.addView(ecuSpeedValueView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(4) })
        fastStrip.addView(loadValueView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(4) })
        fastStrip.addView(throttleValueView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        tachCard.addView(tachTop)
        tachCard.addView(tachView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        tachCard.addView(fastStrip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })

        rightCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        CockpitUiToolkit.applyCardDepth(rightCard, context, elevationDp = 4)

        sleepHintView = TextView(context).apply {
            text = context.getString(R.string.obd_sleep_hint)
            textSize = 12f
            typeface = jakartaTypeface
            visibility = View.GONE
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val sensorScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        sensorGridContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        sensorScroll.addView(sensorGridContainer)

        dtcHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        dtcStatusView = TextView(context).apply {
            text = context.getString(R.string.obd_dtc_none)
            textSize = 12f
            typeface = jakartaTypeface
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        dtcScanBtnIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_diagnostics)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        dtcScanBtnLabel = TextView(context).apply {
            text = context.getString(R.string.obd_dtc_scan_btn)
            textSize = 12f
            typeface = outfitTypeface
            maxLines = 1
        }
        dtcScanBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(44)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { onRequestDtcScan() }
            addView(dtcScanBtnIcon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
            addView(dtcScanBtnLabel)
        }
        CockpitUiToolkit.attachPressFeedback(dtcScanBtn)
        dtcHeaderRow.addView(dtcStatusView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        dtcHeaderRow.addView(dtcScanBtn)

        rightCard.addView(sleepHintView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        rightCard.addView(sensorScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        rightCard.addView(dtcHeaderRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        rootView = if (portrait) {
            ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                col.addView(tachCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250)).apply { bottomMargin = dp(10) })
                col.addView(rightCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(310)))
                addView(col)
            }
        } else {
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(tachCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.43f).apply { rightMargin = dp(12) })
                addView(rightCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.57f))
            }
        }
    }

    fun applyPalette(newPalette: CockpitPalette) {
        palette = newPalette
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()

        tachCard.background = palette.nativeCardDrawable(context, cardRadius, strokeColor = palette.hairlineColor())
        rightCard.background = palette.nativeCardDrawable(context, cardRadius, strokeColor = palette.hairlineColor())
        tachView.palette = palette

        fastStrip.background = palette.recessedTrackDrawable(context, dp(14).toFloat())
        val chipBg = palette.nativeCardDrawable(context, dp(10).toFloat(), elevated = true, strokeColor = palette.hairlineColor())
        ecuSpeedValueView.background = chipBg.constantState?.newDrawable()?.mutate() ?: chipBg
        loadValueView.background = chipBg.constantState?.newDrawable()?.mutate() ?: chipBg
        throttleValueView.background = chipBg.constantState?.newDrawable()?.mutate() ?: chipBg
        ecuSpeedValueView.setTextColor(palette.textPrimary)
        loadValueView.setTextColor(palette.textPrimary)
        throttleValueView.setTextColor(palette.textPrimary)

        reconnectBtn.background = palette.tonalIconButtonDrawable(context, pillRadius, active = false)
        reconnectBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        reconnectBtnLabel.setTextColor(palette.textPrimary)
        dtcScanBtn.background = palette.tonalIconButtonDrawable(context, pillRadius, active = true)
        dtcScanBtnIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        dtcScanBtnLabel.setTextColor(palette.accent)
        sleepHintView.background = palette.nativeCardDrawable(
            context = context,
            cornerRadiusPx = dp(14).toFloat(),
            elevated = true,
            strokeColor = palette.warning,
        )
        sleepHintView.setTextColor(palette.textSecondary)
        for (tv in tileViews) {
            tv.card.background = palette.nativeCardDrawable(
                context = context,
                cornerRadiusPx = dp(14).toFloat(),
                elevated = true,
                strokeColor = palette.hairlineColor(),
            )
            tv.label.setTextColor(palette.textSecondary)
        }
    }

    fun render(snapshot: ObdLiveSnapshot) {
        val statusRes = when (snapshot.connectionState) {
            ObdConnectionState.CONNECTED -> R.string.obd_state_connected
            ObdConnectionState.CONNECTING -> R.string.obd_state_connecting
            ObdConnectionState.INITIALIZING -> R.string.obd_state_initializing
            ObdConnectionState.ERROR -> R.string.obd_state_error
            ObdConnectionState.DISCONNECTED -> R.string.obd_state_disconnected
        }
        val statusColor = when (snapshot.connectionState) {
            ObdConnectionState.CONNECTED -> palette.success
            ObdConnectionState.CONNECTING, ObdConnectionState.INITIALIZING -> palette.accent
            ObdConnectionState.ERROR -> palette.warning
            ObdConnectionState.DISCONNECTED -> palette.textSecondary
        }
        adapterStatusView.text = buildString {
            append(context.getString(statusRes))
            snapshot.protocolName?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
        }
        adapterStatusView.setTextColor(statusColor)
        adapterStatusView.background = palette.nativeCardDrawable(
            context = context,
            cornerRadiusPx = dp(10).toFloat(),
            elevated = true,
            strokeColor = statusColor,
        )

        reconnectBtn.visibility = if (snapshot.connectionState == ObdConnectionState.CONNECTED) View.GONE else View.VISIBLE
        sleepHintView.visibility = if (snapshot.connectionState == ObdConnectionState.ERROR || snapshot.connectionState == ObdConnectionState.DISCONNECTED) {
            View.VISIBLE
        } else {
            View.GONE
        }

        tachView.targetRpm = (snapshot.rpm ?: 0).toFloat()

        val speedUnit = AppSettings.speedUnit(context)
        val unitLabel = context.getString(
            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit_kmh,
        )
        val ecuSpeedStr = snapshot.speedKmh?.let { kmh ->
            val v = if (speedUnit == AppSettings.SpeedUnit.MPH) (kmh * 0.621371f).roundToInt() else kmh
            "$v $unitLabel"
        } ?: "--"
        ecuSpeedValueView.text = "${context.getString(R.string.obd_metric_speed)}: $ecuSpeedStr"
        loadValueView.text = "${context.getString(R.string.obd_metric_load)}: ${snapshot.engineLoadPct?.let { "${it.roundToInt()}%" } ?: "--"}"
        throttleValueView.text = "${context.getString(R.string.obd_metric_throttle)}: ${snapshot.throttlePct?.let { "${it.roundToInt()}%" } ?: "--"}"

        val specs = buildSensorSpecs(snapshot)
        renderSensorTiles(specs)

        dtcScanBtnLabel.text = context.getString(
            if (snapshot.dtcScanInProgress) R.string.obd_dtc_scanning else R.string.obd_dtc_scan_btn,
        )
        when {
            snapshot.dtcScanInProgress -> {
                dtcStatusView.text = context.getString(R.string.obd_dtc_scanning)
                dtcStatusView.setTextColor(palette.accent)
            }
            snapshot.dtcs.isNotEmpty() -> {
                dtcStatusView.text = "${context.getString(R.string.obd_dtc_found_title, snapshot.dtcs.size)}: " +
                    snapshot.dtcs.joinToString(", ") { it.code }
                dtcStatusView.setTextColor(palette.danger)
            }
            snapshot.milOn || snapshot.ecuDtcCount > 0 -> {
                dtcStatusView.text = context.getString(R.string.obd_dtc_mil_active, snapshot.ecuDtcCount)
                dtcStatusView.setTextColor(palette.warning)
            }
            else -> {
                dtcStatusView.text = context.getString(R.string.obd_dtc_none)
                dtcStatusView.setTextColor(if (snapshot.isConnected) palette.success else palette.textSecondary)
            }
        }
    }

    private fun buildSensorSpecs(s: ObdLiveSnapshot): List<SensorTileSpec> {
        val out = ArrayList<SensorTileSpec>()
        s.coolantTempC?.let { temp ->
            val color = when {
                temp >= 105 -> palette.danger
                temp < 65 -> palette.accent
                else -> palette.success
            }
            out += SensorTileSpec(context.getString(R.string.obd_metric_coolant), "$temp °C", color)
        }
        s.voltageV?.let { v ->
            val color = when {
                v < 11.7f -> palette.danger
                v < 12.2f -> palette.warning
                else -> palette.success
            }
            out += SensorTileSpec(context.getString(R.string.obd_metric_voltage), String.format(Locale.US, "%.1f V", v), color)
        }
        s.fuelLevelPct?.let { f ->
            val color = if (f < 15f) palette.warning else palette.textPrimary
            out += SensorTileSpec(context.getString(R.string.obd_metric_fuel), "${f.roundToInt()}%", color)
        }
        s.oilTempC?.let { t ->
            val color = if (t >= 120) palette.danger else palette.textPrimary
            out += SensorTileSpec(context.getString(R.string.obd_metric_oil), "$t °C", color)
        }
        s.intakeTempC?.let { t ->
            out += SensorTileSpec(context.getString(R.string.obd_metric_intake), "$t °C", palette.textPrimary)
        }
        s.ambientTempC?.let { t ->
            out += SensorTileSpec(context.getString(R.string.obd_metric_ambient), "$t °C", palette.textPrimary)
        }
        s.mapKpa?.let { kpa ->
            out += SensorTileSpec(context.getString(R.string.obd_metric_map), "$kpa kPa", palette.accent)
        }
        s.mafGramsPerSec?.let { maf ->
            out += SensorTileSpec(context.getString(R.string.obd_metric_maf), String.format(Locale.US, "%.1f g/s", maf), palette.textPrimary)
        }
        s.fuelRateLph?.let { lph ->
            out += SensorTileSpec(context.getString(R.string.obd_metric_fuel_rate), String.format(Locale.US, "%.1f L/h", lph), palette.textPrimary)
        }
        s.hybridBatterySocPct?.let { soc ->
            out += SensorTileSpec(context.getString(R.string.obd_metric_hybrid_soc), "${soc.roundToInt()}%", palette.success)
        }

        if (out.isEmpty()) {
            out += SensorTileSpec(context.getString(R.string.obd_metric_coolant), "-- °C", palette.textSecondary)
            out += SensorTileSpec(context.getString(R.string.obd_metric_voltage), "-- V", palette.textSecondary)
            out += SensorTileSpec(context.getString(R.string.obd_metric_fuel), "-- %", palette.textSecondary)
            out += SensorTileSpec(context.getString(R.string.obd_metric_intake), "-- °C", palette.textSecondary)
        }
        return out
    }

    private fun renderSensorTiles(specs: List<SensorTileSpec>) {
        if (tileViews.size != specs.size) {
            sensorGridContainer.removeAllViews()
            tileViews.clear()
            for (i in specs.indices step 2) {
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                for (col in 0 until 2) {
                    val idx = i + col
                    if (idx < specs.size) {
                        val card = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            background = palette.nativeCardDrawable(
                                context = context,
                                cornerRadiusPx = dp(14).toFloat(),
                                elevated = true,
                                strokeColor = palette.hairlineColor(),
                            )
                        }
                        val label = TextView(context).apply {
                            textSize = 11f
                            typeface = jakartaTypeface
                            setTextColor(palette.textSecondary)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        val value = TextView(context).apply {
                            textSize = 20f
                            typeface = outfitTypeface
                            includeFontPadding = false
                            maxLines = 1
                        }
                        CockpitUiToolkit.makeTabular(value)
                        card.addView(label)
                        card.addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
                        tileViews += SensorTileViews(card, label, value)
                        row.addView(
                            card,
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (col == 0) rightMargin = dp(8)
                            },
                        )
                    } else {
                        row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                    }
                }
                sensorGridContainer.addView(
                    row,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(8)
                    },
                )
            }
        }
        for (i in specs.indices) {
            val spec = specs[i]
            val tv = tileViews[i]
            tv.label.text = spec.label
            tv.value.text = spec.value
            tv.value.setTextColor(spec.accentColor)
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}

/**
 * Custom Canvas 0–8,000 RPM tachometer arc gauge with redline indicator and smooth needle easing.
 */
class ObdTachometerView(
    context: Context,
    private val outfitTypeface: Typeface,
    private val jakartaTypeface: Typeface,
) : View(context) {

    var palette: CockpitPalette = CockpitThemes.resolvePalette(context)
        set(value) {
            field = value
            invalidate()
        }

    var targetRpm: Float = 0f
        set(value) {
            val clamped = value.coerceIn(0f, MAX_RPM)
            if (abs(clamped - field) > 5f) {
                field = clamped
                invalidate()
            }
        }

    private var displayedRpm: Float = 0f
    private val arcRect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val redlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tickLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = jakartaTypeface
    }
    private val dialGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val rpmValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = outfitTypeface
        fontFeatureSettings = "tnum"
    }
    private val rpmUnitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = jakartaTypeface
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val diff = targetRpm - displayedRpm
        if (abs(diff) > 8f) {
            displayedRpm += diff * 0.28f
            postInvalidateOnAnimation()
        } else {
            displayedRpm = targetRpm
        }

        val cx = w * 0.5f
        val cy = h * 0.56f
        val radius = minOf(w * 0.40f, h * 0.44f)
        val stroke = (radius * 0.14f).coerceAtLeast(10f)

        // Subtle ambient center radial glow behind tachometer dial
        val isHot = displayedRpm >= 6200f
        val glowBase = if (isHot) palette.danger else palette.accent
        dialGlowPaint.shader = RadialGradient(
            cx,
            cy,
            radius * 0.95f,
            intArrayOf(
                Color.argb(if (palette.isLight) 26 else 44, Color.red(glowBase), Color.green(glowBase), Color.blue(glowBase)),
                Color.TRANSPARENT,
            ),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius * 0.95f, dialGlowPaint)

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        val startAngle = 140f
        val sweepTotal = 260f

        trackPaint.color = palette.recessedTrackColor()
        trackPaint.strokeWidth = stroke
        canvas.drawArc(arcRect, startAngle, sweepTotal, false, trackPaint)

        // Redline zone (6,500 .. 8,000 RPM)
        val redlineFraction = (6500f / MAX_RPM)
        redlinePaint.color = palette.danger
        redlinePaint.strokeWidth = stroke * 0.55f
        canvas.drawArc(
            arcRect,
            startAngle + sweepTotal * redlineFraction,
            sweepTotal * (1f - redlineFraction),
            false,
            redlinePaint,
        )

        // Active RPM sweep + crisp needle tip dot
        val activeFrac = (displayedRpm / MAX_RPM).coerceIn(0f, 1f)
        if (activeFrac > 0.005f) {
            activePaint.color = glowBase
            activePaint.strokeWidth = stroke
            canvas.drawArc(arcRect, startAngle, sweepTotal * activeFrac, false, activePaint)

            val tipRad = Math.toRadians((startAngle + sweepTotal * activeFrac).toDouble())
            val tx = (cx + cos(tipRad) * radius).toFloat()
            val ty = (cy + sin(tipRad) * radius).toFloat()
            tipPaint.color = Color.WHITE
            canvas.drawCircle(tx, ty, stroke * 0.30f, tipPaint)
        }

        // Major ticks 0..8
        tickPaint.strokeWidth = (stroke * 0.18f).coerceAtLeast(2f)
        tickLabelPaint.color = palette.textSecondary
        tickLabelPaint.textSize = (radius * 0.14f).coerceAtLeast(10f)
        for (i in 0..8) {
            val angleDeg = startAngle + (i / 8f) * sweepTotal
            val rad = Math.toRadians(angleDeg.toDouble())
            val inner = radius - stroke * 0.9f
            val outer = radius - stroke * 0.55f
            tickPaint.color = if (i >= 7) palette.danger else palette.textSecondary
            canvas.drawLine(
                (cx + cos(rad) * inner).toFloat(),
                (cy + sin(rad) * inner).toFloat(),
                (cx + cos(rad) * outer).toFloat(),
                (cy + sin(rad) * outer).toFloat(),
                tickPaint,
            )
            val labelR = radius - stroke * 1.45f
            canvas.drawText(
                i.toString(),
                (cx + cos(rad) * labelR).toFloat(),
                (cy + sin(rad) * labelR + tickLabelPaint.textSize * 0.35f).toFloat(),
                tickLabelPaint,
            )
        }

        // Center RPM readout
        rpmValuePaint.color = if (isHot) palette.danger else palette.textPrimary
        rpmValuePaint.textSize = (radius * 0.38f).coerceAtLeast(22f)
        canvas.drawText(
            displayedRpm.roundToInt().toString(),
            cx,
            cy + rpmValuePaint.textSize * 0.25f,
            rpmValuePaint,
        )
        rpmUnitPaint.color = palette.textSecondary
        rpmUnitPaint.textSize = (radius * 0.14f).coerceAtLeast(10f)
        canvas.drawText(
            "RPM",
            cx,
            cy + rpmValuePaint.textSize * 0.25f + rpmUnitPaint.textSize * 1.35f,
            rpmUnitPaint,
        )
    }

    companion object {
        private const val MAX_RPM = 8000f
    }
}
