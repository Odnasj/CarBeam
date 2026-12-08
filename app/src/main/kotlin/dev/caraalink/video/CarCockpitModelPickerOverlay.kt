package dev.caraalink.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.car.GeelyOfficialModel
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.car3d.CarPaintColor

/**
 * Modular vehicle model & paint finish picker overlay for the car head unit.
 * Enforces >= 48dp touch targets and rotary/D-pad focus feedback.
 */
class CarCockpitModelPickerOverlay(
    private val context: Context,
    private val outfitTypeface: Typeface,
    private val onSelectPaint: (CarPaintColor) -> Unit,
    private val onSelectModel: (String) -> Unit,
) {
    val rootView: FrameLayout
    private val card: LinearLayout
    private val titleView: TextView
    private val paintTitleView: TextView
    private val closeBtn: FrameLayout
    private val closeIcon: ImageView
    private val modelButtons = LinkedHashMap<String, TextView>()
    private val paintSwatches = LinkedHashMap<CarPaintColor, Pair<FrameLayout, View>>()

    val isVisible: Boolean
        get() = rootView.visibility == View.VISIBLE

    init {
        rootView = FrameLayout(context).apply {
            setBackgroundColor(0xA6040812.toInt())
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { hide() }
        }

        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.applyCardDepth(this, context, elevationDp = 8)
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleView = TextView(context).apply {
            text = context.getString(R.string.car_360_model_label)
            textSize = 16f
            typeface = outfitTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        closeIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_close)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.action_close)
        }
        closeBtn = FrameLayout(context).apply {
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            contentDescription = context.getString(R.string.action_close)
            isClickable = true
            isFocusable = true
            CockpitUiToolkit.attachPressFeedback(this, pressScale = 0.92f)
            setOnClickListener { hide() }
            addView(closeIcon, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }
        topBar.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        topBar.addView(closeBtn, LinearLayout.LayoutParams(dp(48), dp(48)))
        card.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

        paintTitleView = TextView(context).apply {
            text = context.getString(R.string.cockpit_picker_paint_title)
            textSize = 12f
            typeface = outfitTypeface
        }
        card.addView(paintTitleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

        val swatchScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val swatchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (paint in CarPaintColor.entries) {
            val outer = FrameLayout(context).apply {
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                contentDescription = context.getString(paint.labelRes)
                isClickable = true
                isFocusable = true
                CockpitUiToolkit.attachPressFeedback(this, pressScale = 0.90f)
                setOnClickListener { onSelectPaint(paint) }
            }
            val dot = View(context)
            outer.addView(dot, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            paintSwatches[paint] = outer to dot
            swatchRow.addView(outer, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(4) })
        }
        swatchScroll.addView(swatchRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(swatchScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })

        val optionsScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val rowsContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val entries = mutableListOf<Pair<String, String>>()
        entries += "auto" to "${context.getString(R.string.car_360_model_auto)} (Auto)"
        for (m in GeelyOfficialModel.entries) {
            entries += m.slug to m.displayName
        }

        for (rowIdx in entries.indices step 2) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0 until 2) {
                val itemIdx = rowIdx + col
                if (itemIdx < entries.size) {
                    val (key, label) = entries[itemIdx]
                    val btn = TextView(context).apply {
                        text = label
                        textSize = 13f
                        typeface = outfitTypeface
                        gravity = Gravity.CENTER
                        minimumHeight = dp(48)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(12), dp(8), dp(12), dp(8))
                        isClickable = true
                        isFocusable = true
                        CockpitUiToolkit.attachPressFeedback(this)
                        setOnClickListener { onSelectModel(key) }
                    }
                    modelButtons[key] = btn
                    row.addView(
                        btn,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (col == 0) rightMargin = dp(8)
                        },
                    )
                } else {
                    row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            rowsContainer.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                },
            )
        }
        optionsScroll.addView(rowsContainer)
        card.addView(optionsScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val cardWidth = minOf(dp(560), (context.resources.displayMetrics.widthPixels * 0.86f).toInt())
        rootView.addView(
            card,
            FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(dp(16), dp(16), dp(16), dp(16))
            },
        )
    }

    fun show(palette: CockpitPalette) {
        applyPalette(palette)
        rootView.visibility = View.VISIBLE
        CockpitUiToolkit.animateModalReveal(card)
    }

    fun hide() {
        rootView.visibility = View.GONE
    }

    fun applyPalette(palette: CockpitPalette) {
        val cardRadius = dp(palette.cardCornerDp).toFloat()
        val pillRadius = dp(palette.pillCornerDp).toFloat()
        card.background = palette.nativeCardDrawable(
            context = context,
            cornerRadiusPx = cardRadius,
            elevated = true,
        )
        titleView.setTextColor(palette.textPrimary)
        paintTitleView.setTextColor(palette.textSecondary)
        closeBtn.background = palette.tonalIconButtonDrawable(
            context = context,
            cornerRadiusPx = dp(24).toFloat(),
            circular = true,
        )
        closeIcon.imageTintList = ColorStateList.valueOf(palette.textPrimary)

        val currentKey = AppSettings.geelyModelKey(context)
        for ((key, btn) in modelButtons) {
            val selected = key.equals(currentKey, ignoreCase = true)
            btn.background = if (selected) {
                palette.primaryCtaDrawable(context, pillRadius)
            } else {
                palette.tonalIconButtonDrawable(context, pillRadius)
            }
            btn.setTextColor(if (selected) palette.ctaText else palette.textPrimary)
        }

        val selectedPaint = CarPaintColor.fromKey(AppSettings.carPaintColorKey(context))
        for ((paint, pair) in paintSwatches) {
            val (outer, dot) = pair
            outer.background = if (paint == selectedPaint) {
                val ringColor = if (paint == CarPaintColor.BLACK || paint == CarPaintColor.DARK_BLUE) palette.accent else paint.argb
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2), ringColor)
                }
            } else {
                null
            }
            val dotStroke = if (paint.isLightSwatch) 0x440F172A else 0x55FFFFFF
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(paint.argb)
                setStroke(dp(1), dotStroke)
            }
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
