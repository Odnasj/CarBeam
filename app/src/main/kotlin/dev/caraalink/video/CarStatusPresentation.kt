package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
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
import androidx.core.content.res.ResourcesCompat
import dev.caraalink.R
import dev.caraalink.car.CarImageStore
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.settings.AppSettings
import dev.caraalink.support.SupportAsk
import dev.caraalink.ui.isCarConnected

enum class CarScreen { WAITING, STARTING, NOT_RESPONDING, CLOSED, SUPPORT }

/**
 * Full-screen dark EV car status screen shown whenever Android Auto isn't projecting.
 * Matches CarBeam's night infotainment aesthetic with subtle midnight gradient,
 * centered vehicle silhouette/render, link status badge, and dark Bento actions.
 */
class CarStatusPresentation(
    context: Context,
    display: Display,
    private val screen: CarScreen,
    private val onOpenAa: () -> Unit,
    private val onOpenCockpit: () -> Unit = {},
) : Presentation(context, display) {

    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (screen == CarScreen.SUPPORT) {
            setContentView(supportPage())
            return
        }

        val snap = ConnectionStateHolder.snapshot
        val activeProfile = AppSettings.activeCarProfile(context)
        val visual = CarImageStore.resolve(context, activeProfile, snap)

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(40), dp(24), dp(40), dp(24))
        }

        // Link status pill
        val needsDriver = screen == CarScreen.WAITING || screen == CarScreen.NOT_RESPONDING
        val linkLabel = when {
            snap.phase.isCarConnected() && snap.link == CarLink.CABLE ->
                "${context.getString(R.string.state_connected)} · ${context.getString(R.string.link_cable_short)}"
            snap.phase.isCarConnected() ->
                "${context.getString(R.string.state_connected)} · ${context.getString(R.string.link_wireless_short)}"
            else -> activeProfile.ifBlank { context.getString(R.string.profiles_default) }
        }
        val statusDotColor = when {
            needsDriver -> AMBER
            snap.phase.isCarConnected() -> EMERALD
            else -> ACCENT_LIGHT
        }
        val statusPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = bentoDrawable(CARD_SURFACE, BORDER_HAIRLINE, dp(24))
            addView(
                View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(statusDotColor)
                    }
                },
                LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(8) },
            )
            addView(TextView(context).apply {
                text = linkLabel
                textSize = 13f
                typeface = outfitTypeface
                setTextColor(TEXT_PRIMARY)
            })
        }
        column.addView(statusPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Centered 3D Vehicle Render floating cleanly on a subtle midnight studio stage
        val customFile = visual.customImagePath?.let { java.io.File(it) }?.takeIf { it.exists() }
        val customLoaded = customFile?.let { file ->
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }
        val vehicleFrame = FrameLayout(context)
        val vehicleImg = ImageView(context)
        if (customLoaded != null) {
            vehicleFrame.setPadding(dp(10), dp(10), dp(10), dp(10))
            vehicleFrame.background = bentoDrawable(CARD_SURFACE, BORDER_HAIRLINE, dp(24))
            vehicleImg.scaleType = ImageView.ScaleType.CENTER_CROP
            vehicleImg.background = bentoDrawable(TILE_ELEVATED, BORDER_HAIRLINE, dp(18))
            vehicleImg.clipToOutline = true
            vehicleImg.setImageBitmap(customLoaded)
            vehicleFrame.addView(vehicleImg, FrameLayout.LayoutParams(dp(240), dp(136)))
        } else {
            val halo = View(context).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.argb(38, 59, 130, 246), Color.TRANSPARENT),
                ).apply {
                    shape = GradientDrawable.OVAL
                }
            }
            vehicleFrame.addView(
                halo,
                FrameLayout.LayoutParams(dp(240), dp(34), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL),
            )
            vehicleImg.scaleType = ImageView.ScaleType.FIT_CENTER
            vehicleImg.setImageResource(visual.style.drawableRes)
            vehicleFrame.addView(vehicleImg, FrameLayout.LayoutParams(dp(280), dp(156), Gravity.CENTER))
        }
        column.addView(
            vehicleFrame,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(18)
            },
        )

        val title = when (screen) {
            CarScreen.WAITING -> R.string.car_waiting_title
            CarScreen.STARTING -> R.string.car_starting
            CarScreen.NOT_RESPONDING -> R.string.car_not_responding_title
            CarScreen.CLOSED -> R.string.car_closed_title
            CarScreen.SUPPORT -> R.string.support_if_helped
        }
        column.addView(text(title, 28f, if (needsDriver) AMBER else TEXT_PRIMARY, bold = true, topDp = 18))

        when (screen) {
            CarScreen.WAITING -> {
                column.addView(text(R.string.car_waiting_body, 16f, TEXT_MUTED, topDp = 8))
                column.addView(menuHint(R.string.menu_start_server))
            }
            CarScreen.NOT_RESPONDING -> {
                column.addView(text(R.string.car_not_responding_body, 16f, TEXT_MUTED, topDp = 8))
                column.addView(menuHint(R.string.menu_stop_server, R.string.menu_start_server))
            }
            CarScreen.STARTING -> column.addView(
                ProgressBar(context).apply { indeterminateTintList = ColorStateList.valueOf(ACCENT_LIGHT) },
                spaced(dp(44), dp(44), top = dp(22)),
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
                column.addView(actions, spaced(top = dp(22)))
            }
            CarScreen.SUPPORT -> Unit
        }

        setContentView(
            FrameLayout(context).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(BG_TOP, BG_MIDNIGHT),
                )
                addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            },
        )
    }

    private fun text(res: Int, size: Float, color: Int, bold: Boolean = false, topDp: Int = 14) = TextView(context).apply {
        setText(res)
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        typeface = if (bold) outfitTypeface else jakartaTypeface
        layoutParams = spaced(top = dp(topDp))
    }

    /** The ⋮ button followed by the menu item(s) to tap, highlighted. */
    private fun menuHint(vararg items: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams = spaced(top = dp(20))
        addView(chip("⋮", TEXT_PRIMARY, CARD_SURFACE, BORDER_HAIRLINE))
        for (item in items) {
            addView(arrow())
            addView(chip(context.getString(item), ACCENT_LIGHT, ACCENT_SOFT, ACCENT))
        }
    }

    private fun chip(label: String, fg: Int, bg: Int, stroke: Int) = TextView(context).apply {
        text = label
        textSize = 17f
        setTextColor(fg)
        typeface = outfitTypeface
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = bentoDrawable(bg, stroke, dp(14))
    }

    private fun arrow() = TextView(context).apply {
        text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "←" else "→"
        textSize = 20f
        setTextColor(TEXT_MUTED)
        setPadding(dp(12), 0, dp(12), 0)
    }

    /** Localized support page displaying user's PayPal handle if configured. */
    private fun supportPage(): View {
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(text(R.string.support_if_helped, 28f, TEXT_PRIMARY, bold = true))
            addView(text(R.string.car_support_line, 18f, TEXT_MUTED, topDp = 10))
            addView(openButton(R.string.car_support_open_aa), spaced(top = dp(24)))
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
                if (codes != null) addView(codes, spaced(top = dp(28)))
            } else {
                addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (codes != null) addView(codes)
            }
        }
        return FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(BG_TOP, BG_MIDNIGHT),
            )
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
                cornerRadius = dp(22).toFloat()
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
                    setTextColor(Color.parseColor("#111827"))
                    typeface = outfitTypeface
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
        textSize = 20f
        setTextColor(Color.WHITE)
        typeface = outfitTypeface
        setPadding(dp(36), dp(16), dp(36), dp(16))
        background = bentoDrawable(ACCENT, ACCENT_LIGHT, dp(28))
        isClickable = true
        setOnClickListener { onOpenAa() }
    }

    private fun cockpitButton() = TextView(context).apply {
        setText(R.string.cockpit_open_on_car)
        textSize = 20f
        setTextColor(TEXT_PRIMARY)
        typeface = outfitTypeface
        setPadding(dp(32), dp(16), dp(32), dp(16))
        background = bentoDrawable(CARD_SURFACE, BORDER_HAIRLINE, dp(28))
        isClickable = true
        setOnClickListener { onOpenCockpit() }
    }

    private fun bentoDrawable(bgColor: Int, strokeColor: Int, radiusPx: Int) =
        GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = radiusPx.toFloat()
            setStroke(dp(1), strokeColor)
        }

    private fun spaced(width: Int = ViewGroup.LayoutParams.WRAP_CONTENT, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = dp(16)) =
        LinearLayout.LayoutParams(width, height).apply { topMargin = top }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        val BG_TOP = Color.parseColor("#14213D")
        val BG_MIDNIGHT = Color.parseColor("#0B1120")
        val CARD_SURFACE = Color.parseColor("#162032")
        val TILE_ELEVATED = Color.parseColor("#1E293B")
        val BORDER_HAIRLINE = Color.argb(20, 255, 255, 255)
        val ACCENT = Color.parseColor("#3B82F6")
        val ACCENT_LIGHT = Color.parseColor("#60A5FA")
        val ACCENT_SOFT = Color.parseColor("#1D3557")
        val EMERALD = Color.parseColor("#34D399")
        val TEXT_MUTED = Color.parseColor("#94A3B8")
        val TEXT_PRIMARY = Color.parseColor("#F8FAFC")
        val AMBER = Color.parseColor("#FBBF24")
    }
}
