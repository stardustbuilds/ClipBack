package app.clipback.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.clipback.R

/** Small set of building blocks shared by every screen. */
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

fun Context.dp(v: Number) = (v.toFloat() * resources.displayMetrics.density + 0.5f).toInt()
fun View.dp(v: Number) = context.dp(v)

fun Context.shape(color: Int, radius: Number, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
    if (color != 0) setColor(getColor(color)) else setColor(0)
    cornerRadius = dp(radius).toFloat()
    if (stroke != 0) setStroke(dp(1), getColor(stroke))
}

fun Context.press(content: Drawable?, radius: Number): RippleDrawable = RippleDrawable(
    ColorStateList.valueOf(getColor(R.color.ink) and 0xFFFFFF or 0x1F000000), content, shape(R.color.ink, radius),
)

fun Context.text(s: CharSequence, size: Float, color: Int = R.color.ink, bold: Boolean = false) = TextView(this).apply {
    text = s
    textSize = size
    setTextColor(context.getColor(color))
    if (bold) typeface = medium
    setLineSpacing(0f, if (size < 20) 1.15f else 1.05f)
}

fun Context.column(pad: Int = 0, build: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
    build()
}

fun Context.row(build: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    build()
}

fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

fun LinearLayout.LayoutParams.margins(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = apply {
    marginStart = l; topMargin = t; marginEnd = r; bottomMargin = b
}

fun LinearLayout.gap(h: Int) = addView(View(context), lp(1, dp(h)))

fun Context.icon(res: Int, tint: Int = R.color.ink) = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(context.getColor(tint))
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

fun Context.iconButton(res: Int, label: String, tint: Int = R.color.ink, click: (View) -> Unit) = ImageButton(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(context.getColor(tint))
    contentDescription = label
    tooltipText = label
    background = press(null, 24)
    setOnClickListener(click)
    minimumWidth = dp(48); minimumHeight = dp(48)
}

enum class Look { FILLED, SOFT, PLAIN, DANGER }

fun Context.button(label: String, look: Look = Look.FILLED, click: (View) -> Unit) = TextView(this).apply {
    text = label
    textSize = 15f
    typeface = medium
    gravity = Gravity.CENTER
    minHeight = dp(50)
    setPadding(dp(20), dp(10), dp(20), dp(10))
    val (bg, fg) = when (look) {
        Look.FILLED -> R.color.accent to R.color.on_accent
        Look.SOFT -> R.color.accent_soft to R.color.accent
        Look.PLAIN -> 0 to R.color.accent
        Look.DANGER -> R.color.danger_soft to R.color.danger
    }
    setTextColor(context.getColor(fg))
    background = press(if (bg != 0) shape(bg, 25) else null, 25)
    setOnClickListener(click)
    asButton()
}

fun View.asButton() = apply {
    isFocusable = true
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.Button"
        }
    }
}

fun View.setOn(enabled: Boolean) { isEnabled = enabled; alpha = if (enabled) 1f else 0.4f }

/** Scrolling page body with a consistent margin. */
fun Context.page(build: LinearLayout.() -> Unit): ScrollView = ScrollView(this).apply {
    isFillViewport = true
    isVerticalScrollBarEnabled = false
    addView(column { setPadding(dp(20), dp(4), dp(20), dp(28)); build() }, FrameLayout.LayoutParams(MATCH, WRAP))
}

fun Context.card(build: LinearLayout.() -> Unit) = column {
    background = shape(R.color.surface, 22)
    clipToOutline = true
    build()
}

fun LinearLayout.section(title: String) = addView(
    context.text(title, 14f, R.color.ink2, true).apply { isAccessibilityHeading = true },
    lp().margins(dp(6), dp(26), dp(6), dp(8)),
)

/** A settings line: title, current value and an optional control on the right. */
fun LinearLayout.line(title: String, detail: String?, end: View? = null, click: ((View) -> Unit)? = null): TextView? {
    var detailView: TextView? = null
    if (childCount > 0) addView(View(context).apply { setBackgroundColor(context.getColor(R.color.line)) }, lp(MATCH, maxOf(1, dp(0.7f))).margins(dp(18), 0, dp(18)))
    addView(context.row {
        minimumHeight = dp(64)
        setPadding(dp(18), dp(12), dp(14), dp(12))
        addView(context.column {
            addView(context.text(title, 16f))
            if (detail != null) {
                detailView = context.text(detail, 14f, R.color.ink2)
                addView(detailView, lp().margins(t = dp(2)))
            }
        }, lp(0, WRAP, 1f).margins(r = dp(12)))
        if (end != null) addView(end, lp(WRAP, WRAP))
        else if (click != null) addView(context.icon(R.drawable.ic_chevron, R.color.ink2), lp(dp(22), dp(22)))
        if (click != null) {
            background = context.press(null, 0)
            setOnClickListener(click)
            asButton()
        }
    }, lp())
    return detailView
}

fun Context.toggle(on: Boolean, label: String, change: (Boolean) -> Unit) = Switch(this).apply {
    isChecked = on
    contentDescription = label
    minWidth = dp(52); minHeight = dp(48)
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    thumbTintList = ColorStateList(states, intArrayOf(context.getColor(R.color.accent), context.getColor(R.color.ink2)))
    trackTintList = ColorStateList(states, intArrayOf(context.getColor(R.color.accent), context.getColor(R.color.ink2)))
    setOnCheckedChangeListener { _, v -> change(v) }
}

/** Two to four options side by side, one selected. */
fun Context.choices(labels: List<String>, selected: Int, pick: (Int) -> Unit): LinearLayout = row {
    background = shape(R.color.surface2, 24)
    setPadding(dp(4), dp(4), dp(4), dp(4))
    val cells = ArrayList<TextView>()
    fun paint(at: Int) = cells.forEachIndexed { i, c ->
        c.background = press(if (i == at) shape(R.color.accent, 20) else null, 20)
        c.setTextColor(getColor(if (i == at) R.color.on_accent else R.color.ink))
        c.isSelected = i == at
    }
    labels.forEachIndexed { i, l ->
        val c = text(l, 14f, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(42)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            asButton()
            setOnClickListener { paint(i); pick(i) }
        }
        cells += c
        addView(c, lp(0, WRAP, 1f))
    }
    paint(selected)
}
