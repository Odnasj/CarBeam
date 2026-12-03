package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.support.SupportAsk

enum class CarScreen { WAITING, STARTING, NOT_RESPONDING, CLOSED, SUPPORT }

/** Full-screen car message shown whenever Android Auto isn't on the car screen. */
class CarStatusPresentation(
    context: Context,
    display: Display,
    private val screen: CarScreen,
    private val onOpenAa: () -> Unit,
    private val onOpenCockpit: () -> Unit = {},
) : Presentation(context, display) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (screen == CarScreen.SUPPORT) {
            setContentView(supportPage())
            return
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(48), dp(32), dp(48), dp(32))
        }
        val title = when (screen) {
            CarScreen.WAITING -> R.string.car_waiting_title
            CarScreen.STARTING -> R.string.car_starting
            CarScreen.NOT_RESPONDING -> R.string.car_not_responding_title
            CarScreen.CLOSED -> R.string.car_closed_title
            CarScreen.SUPPORT -> R.string.support_if_helped
        }
        val needsDriver = screen == CarScreen.WAITING || screen == CarScreen.NOT_RESPONDING
        column.addView(text(title, 30f, if (needsDriver) AMBER else TEXT, bold = true))
        when (screen) {
            CarScreen.WAITING -> {
                column.addView(text(R.string.car_waiting_body, 18f, MUTED))
                column.addView(menuHint(R.string.menu_start_server))
            }
            CarScreen.NOT_RESPONDING -> {
                column.addView(text(R.string.car_not_responding_body, 18f, MUTED))
                column.addView(menuHint(R.string.menu_stop_server, R.string.menu_start_server))
            }
            CarScreen.STARTING -> column.addView(
                ProgressBar(context).apply { indeterminateTintList = ColorStateList.valueOf(ACCENT) },
                spaced(dp(48), dp(48)),
            )
            CarScreen.CLOSED -> {
                val actions = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                actions.addView(openButton())
                actions.addView(
                    cockpitButton(),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        leftMargin = dp(14)
                    },
                )
                column.addView(actions, spaced())
            }
            CarScreen.SUPPORT -> Unit
        }
        setContentView(FrameLayout(context).apply {
            setBackgroundColor(BACKGROUND)
            addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
    }

    private fun text(res: Int, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setText(res)
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
        layoutParams = spaced()
    }

    /** The ⋮ button followed by the menu item(s) to tap, highlighted. */
    private fun menuHint(vararg items: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams = spaced(top = dp(24))
        addView(chip("⋮", Color.WHITE, SURFACE))
        for (item in items) {
            addView(arrow())
            addView(chip(context.getString(item), ACCENT, HIGHLIGHT))
        }
    }

    private fun chip(label: String, fg: Int, bg: Int) = TextView(context).apply {
        text = label
        textSize = 18f
        setTextColor(fg)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(12).toFloat() }
    }

    private fun arrow() = TextView(context).apply {
        text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "←" else "→"
        textSize = 20f
        setTextColor(MUTED)
        setPadding(dp(12), 0, dp(12), 0)
    }

    /** Localized support page displaying user's PayPal handle if configured. */
    private fun supportPage(): View {
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(text(R.string.support_if_helped, 30f, TEXT, bold = true))
            addView(text(R.string.car_support_line, 20f, MUTED))
            addView(openButton(R.string.car_support_open_aa), spaced(top = dp(28)))
        }
        val paypalUrl = SupportAsk.effectivePaypalUrl(context)
        val codes = paypalCard(paypalUrl)
        val portrait = context.resources.displayMetrics.run { heightPixels > widthPixels }
        val row = LinearLayout(context).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(24), dp(32), dp(24))
            if (portrait) {
                addView(words)
                if (codes != null) addView(codes, spaced(top = dp(32)))
            } else {
                addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (codes != null) addView(codes)
            }
        }
        return FrameLayout(context).apply {
            setBackgroundColor(BACKGROUND)
            addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun paypalCard(paypalUrl: String?): View? {
        if (paypalUrl.isNullOrBlank()) return null
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(16).toFloat()
            }
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.paypal_logo)
                    adjustViewBounds = true
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)),
            )
            addView(
                TextView(context).apply {
                    text = SupportAsk.paypalDisplayLabel(paypalUrl)
                    textSize = 18f
                    setTextColor(Color.parseColor("#1E2A3A"))
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(12)
                },
            )
        }
    }

    private fun openButton(label: Int = R.string.car_open_aa) = TextView(context).apply {
        setText(label)
        textSize = 22f
        setTextColor(Color.parseColor("#07132B"))
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(40), dp(18), dp(40), dp(18))
        background = GradientDrawable().apply { setColor(ACCENT); cornerRadius = dp(40).toFloat() }
        isClickable = true
        setOnClickListener { onOpenAa() }
    }

    private fun cockpitButton() = TextView(context).apply {
        setText(R.string.cockpit_open_on_car)
        textSize = 22f
        setTextColor(TEXT)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(36), dp(18), dp(36), dp(18))
        background = GradientDrawable().apply {
            setColor(HIGHLIGHT)
            setStroke(dp(2), Color.parseColor("#A78BFA"))
            cornerRadius = dp(40).toFloat()
        }
        isClickable = true
        setOnClickListener { onOpenCockpit() }
    }

    private fun spaced(width: Int = ViewGroup.LayoutParams.WRAP_CONTENT, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = dp(16)) =
        LinearLayout.LayoutParams(width, height).apply { topMargin = top }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        val BACKGROUND = Color.parseColor("#0A0C15")
        val SURFACE = Color.parseColor("#161B2E")
        val HIGHLIGHT = Color.parseColor("#18294F")
        val ACCENT = Color.parseColor("#5EA8FF")
        val MUTED = Color.parseColor("#98A4C7")
        val TEXT = Color.parseColor("#F4F6FC")
        val AMBER = Color.parseColor("#FF8A4C")
    }
}
