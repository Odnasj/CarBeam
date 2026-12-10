package dev.caraalink.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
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
    private val statusOverlay: FrameLayout
    private val statusCard: LinearLayout
    private val statusIconHalo: FrameLayout
    private val statusIcon: ImageView
    private val statusTitle: TextView
    private val statusBody: TextView
    private val startBtn: LinearLayout
    private val startBtnIcon: ImageView
    private val startBtnLabel: TextView
    private val fullscreenPill: LinearLayout
    private val fullscreenIcon: ImageView
    private val fullscreenLabel: TextView

    var isStreamBound: Boolean = false
        private set

    init {
        rootView = FrameLayout(context)
        CockpitUiToolkit.applyCardDepth(rootView, context, elevationDp = 3)

        aaSurfaceView = AaVideoSurfaceView(context)
        rootView.addView(aaSurfaceView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        statusOverlay = FrameLayout(context).apply {
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }
        statusCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(24), dp(28), dp(24))
        }
        CockpitUiToolkit.applyCardDepth(statusCard, context, elevationDp = 8)

        statusIconHalo = FrameLayout(context)
        statusIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_brand_aa)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.cockpit_tab_aa)
        }
        statusIconHalo.addView(statusIcon, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))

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
            maxWidth = dp(400)
        }
        startBtnIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_brand_aa)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        startBtnLabel = TextView(context).apply {
            text = context.getString(R.string.cockpit_open_aa_cta)
            textSize = 14f
            typeface = outfitTypeface
        }
        startBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(52)
            setPadding(dp(24), dp(12), dp(24), dp(12))
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(R.string.cockpit_open_aa_cta)
            setOnClickListener { onStartOrRetryAa() }
            addView(startBtnIcon, LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(10) })
            addView(startBtnLabel)
        }
        CockpitUiToolkit.applyCardDepth(startBtn, context, elevationDp = 4)
        CockpitUiToolkit.attachPressFeedback(startBtn)

        statusCard.addView(statusIconHalo, LinearLayout.LayoutParams(dp(76), dp(76)).apply { bottomMargin = dp(14) })
        statusCard.addView(statusTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        statusCard.addView(statusBody, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(18)
        })
        statusCard.addView(startBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        statusOverlay.addView(
            statusCard,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        rootView.addView(statusOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        fullscreenPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(14), dp(8))
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { onExpandFullscreen() }
        }
        CockpitUiToolkit.applyCardDepth(fullscreenPill, context, elevationDp = 4)
        CockpitUiToolkit.attachPressFeedback(fullscreenPill)
        fullscreenIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_fullscreen)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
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
        val wasHidden = statusOverlay.visibility != View.VISIBLE
        statusTitle.text = title
        statusBody.text = body
        startBtnLabel.text = buttonLabel
        startBtn.contentDescription = buttonLabel
        statusOverlay.visibility = View.VISIBLE
        if (wasHidden) CockpitUiToolkit.animateModalReveal(statusCard)
    }

    fun clearStream() {
        isStreamBound = false
        aaSurfaceView.detachVideo()
        fullscreenPill.visibility = View.GONE
        val wasHidden = statusOverlay.visibility != View.VISIBLE
        statusTitle.text = context.getString(R.string.cockpit_aa_standby_title)
        statusBody.text = context.getString(R.string.cockpit_aa_standby_hint)
        val defaultLabel = context.getString(R.string.cockpit_open_aa_cta)
        startBtnLabel.text = defaultLabel
        startBtn.contentDescription = defaultLabel
        statusOverlay.visibility = View.VISIBLE
        if (wasHidden) CockpitUiToolkit.animateModalReveal(statusCard)
    }

    fun applyPalette(newPalette: CockpitPalette) {
        palette = newPalette
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()
        rootView.background = palette.nativeCardDrawable(context, cardRadius, strokeColor = palette.hairlineColor())
        statusOverlay.setBackgroundColor(
            Color.argb(
                if (palette.isLight) 160 else 180,
                Color.red(palette.bgBottom),
                Color.green(palette.bgBottom),
                Color.blue(palette.bgBottom),
            ),
        )
        statusCard.background = palette.nativeCardDrawable(
            context = context,
            cornerRadiusPx = cardRadius,
            elevated = true,
            strokeColor = palette.hairlineColor(),
        )
        statusIconHalo.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.accentSoft)
            setStroke(dp(1), palette.accent)
        }
        statusTitle.setTextColor(palette.textPrimary)
        statusBody.setTextColor(palette.textSecondary)
        startBtn.background = palette.primaryCtaDrawable(
            context = context,
            cornerRadiusPx = pillRadius,
        )
        startBtnLabel.setTextColor(palette.ctaText)

        fullscreenPill.background = palette.tonalIconButtonDrawable(
            context = context,
            cornerRadiusPx = pillRadius,
            active = true,
        )
        fullscreenIcon.imageTintList = ColorStateList.valueOf(palette.accent)
        fullscreenLabel.setTextColor(palette.textPrimary)
        aaSurfaceView.refreshScaling()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
