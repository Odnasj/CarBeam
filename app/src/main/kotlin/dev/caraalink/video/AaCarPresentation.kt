package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.Surface
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import dev.caraalink.R
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.settings.AppSettings

/**
 * Fullscreen car-side view for a live Android Auto session with a discrete corner
 * return-to-Cockpit pill so drivers can switch back into CarBeam tabs in 1 tap.
 */
class AaCarPresentation(
    context: Context,
    display: Display,
    private val videoWidth: Int,
    private val videoHeight: Int,
    private val widthMargin: Int = 0,
    private val heightMargin: Int = 0,
    private val onSurface: (Surface?) -> Unit,
    private val onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    private val onReturnCockpit: (() -> Unit)? = null,
) : Presentation(context, display) {

    private var surfaceView: AaVideoSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val overscan = AppSettings.carOverscan(context)
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            if (overscan.hasAny) {
                setPadding(dp(overscan.left), dp(overscan.top), dp(overscan.right), dp(overscan.bottom))
            }
        }
        val stage = AaVideoSurfaceView(context)
        surfaceView = stage
        stage.configureVideo(
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            widthMargin = widthMargin,
            heightMargin = heightMargin,
            showStartingPlaceholder = true,
            onSurface = onSurface,
            onTouch = onTouch,
        )
        root.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        if (onReturnCockpit != null) {
            val palette = CockpitThemes.resolvePalette(context)
            val dockPill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(12), dp(8), dp(16), dp(8))
                alpha = 0.92f
                background = palette.tonalIconButtonDrawable(
                    context = context,
                    cornerRadiusPx = dp(24).toFloat(),
                    active = true,
                )
                isClickable = true
                isFocusable = true
                contentDescription = context.getString(R.string.cockpit_aa_back_bar)
                CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 5)
                CockpitUiToolkit.attachPressFeedback(this, pressScale = 0.94f)
                setOnClickListener { onReturnCockpit.invoke() }
            }
            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_car)
                imageTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                contentDescription = null
            }
            val label = TextView(context).apply {
                text = context.getString(R.string.cockpit_aa_back_bar)
                textSize = 12f
                typeface = ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
                setTextColor(palette.textPrimary)
            }
            dockPill.addView(icon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(8) })
            dockPill.addView(label)
            root.addView(
                dockPill,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                    leftMargin = dp(12)
                    topMargin = dp(12)
                },
            )
        }

        PerfStats.attachHud(context, root)
        setContentView(root)
    }

    override fun dismiss() {
        surfaceView?.detachVideo()
        super.dismiss()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
