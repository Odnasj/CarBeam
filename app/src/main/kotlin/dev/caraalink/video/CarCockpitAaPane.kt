package dev.caraalink.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import dev.caraalink.R

/**
 * Framed Android Auto viewport inside [CarCockpitPresentation]:
 * keeps CarBeam's header tabs (`AA | Inicio | Widgets | [Motor] | Apps`) visible above the live
 * AA stream, provides a friendly launch/status overlay when AA isn't running yet, and lets the
 * driver expand AA to full-screen (`⤢`) in 1 tap.
 */
class CarCockpitAaPane(
    private val context: Context,
    private val onStartOrRetryAa: () -> Unit,
    private val onExpandFullscreen: () -> Unit,
) {
    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private var palette: CockpitPalette = CockpitThemes.OBSIDIAN_DARK

    val rootView: FrameLayout
    private val aaSurfaceView: AaVideoSurfaceView
    private val statusOverlay: LinearLayout
    private val statusIcon: ImageView
    private val statusTitle: TextView
    private val statusBody: TextView
    private val startBtn: TextView
    private val fullscreenPill: LinearLayout
    private val fullscreenIcon: ImageView
    private val fullscreenLabel: TextView

    var isStreamBound: Boolean = false
        private set

    init {
        rootView = FrameLayout(context).apply {
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }

        aaSurfaceView = AaVideoSurfaceView(context)
        rootView.addView(aaSurfaceView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        statusOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }
        statusIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_brand_aa)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        statusTitle = TextView(context).apply {
            text = context.getString(R.string.cockpit_aa_standby_title)
            textSize = 20f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
        }
        statusBody = TextView(context).apply {
            text = context.getString(R.string.cockpit_aa_standby_hint)
            textSize = 13f
            typeface = jakartaTypeface
            gravity = Gravity.CENTER
        }
        startBtn = TextView(context).apply {
            text = context.getString(R.string.cockpit_open_aa_cta)
            textSize = 14f
            typeface = outfitTypeface
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(22), dp(12), dp(22), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { onStartOrRetryAa() }
        }
        statusOverlay.addView(statusIcon, LinearLayout.LayoutParams(dp(64), dp(64)).apply { bottomMargin = dp(12) })
        statusOverlay.addView(statusTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        statusOverlay.addView(statusBody, LinearLayout.LayoutParams(dp(440), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(16)
        })
        statusOverlay.addView(startBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        rootView.addView(statusOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        fullscreenPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            setPadding(dp(12), dp(6), dp(14), dp(6))
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { onExpandFullscreen() }
        }
        fullscreenIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_fullscreen)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        fullscreenLabel = TextView(context).apply {
            text = context.getString(R.string.cockpit_aa_fullscreen)
            textSize = 12f
            typeface = outfitTypeface
        }
        fullscreenPill.addView(fullscreenIcon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
        fullscreenPill.addView(fullscreenLabel)
        rootView.addView(
            fullscreenPill,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(10)
                rightMargin = dp(10)
            },
        )
    }

    fun bindAaStream(
        videoWidth: Int,
        videoHeight: Int,
        widthMargin: Int,
        heightMargin: Int,
        hasReceivedFrames: Boolean,
        onSurface: (Surface?) -> Unit,
        onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    ) {
        isStreamBound = true
        statusOverlay.visibility = View.GONE
        fullscreenPill.visibility = View.VISIBLE
        aaSurfaceView.configureVideo(
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            widthMargin = widthMargin,
            heightMargin = heightMargin,
            showStartingPlaceholder = !hasReceivedFrames,
            onSurface = onSurface,
            onTouch = onTouch,
        )
    }

    fun showStatus(
        title: String,
        body: String,
        buttonLabel: String,
        keepSurface: Boolean = false,
    ) {
        if (!keepSurface) {
            isStreamBound = false
            aaSurfaceView.detachVideo()
            fullscreenPill.visibility = View.GONE
        }
        statusTitle.text = title
        statusBody.text = body
        startBtn.text = buttonLabel
        statusOverlay.visibility = View.VISIBLE
    }

    fun clearStream() {
        isStreamBound = false
        aaSurfaceView.detachVideo()
        fullscreenPill.visibility = View.GONE
        statusTitle.text = context.getString(R.string.cockpit_aa_standby_title)
        statusBody.text = context.getString(R.string.cockpit_aa_standby_hint)
        startBtn.text = context.getString(R.string.cockpit_open_aa_cta)
        statusOverlay.visibility = View.VISIBLE
    }

    fun applyPalette(newPalette: CockpitPalette) {
        palette = newPalette
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()
        rootView.background = GradientDrawable().apply {
            setColor(palette.cardSurface)
            setStroke(2, palette.cardBorder)
            cornerRadius = cardRadius
        }
        statusOverlay.setBackgroundColor(palette.bgBottom)
        statusTitle.setTextColor(palette.textPrimary)
        statusBody.setTextColor(palette.textSecondary)
        startBtn.background = GradientDrawable().apply {
            setColor(palette.ctaBg)
            cornerRadius = pillRadius
        }
        startBtn.setTextColor(palette.ctaText)

        fullscreenPill.background = GradientDrawable().apply {
            setColor(palette.headerSurface)
            setStroke(2, palette.accent)
            cornerRadius = pillRadius
        }
        fullscreenIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        fullscreenLabel.setTextColor(palette.textPrimary)
        aaSurfaceView.refreshScaling()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
