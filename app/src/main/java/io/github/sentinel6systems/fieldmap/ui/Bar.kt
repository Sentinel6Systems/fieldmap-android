package io.github.sentinel6systems.fieldmap.ui

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import io.github.sentinel6systems.fieldmap.R

/**
 * The bar along the foot of the map, a rail down its left side when the phone lies on its side,
 * one item per job: Navigate, Comms, Range Card, Ballistics, and Menu. A tap opens that part's
 * panel; on the part already open, it closes it. The open part is green, with a green line.
 */
class Bar(private val a: MainActivity, private val view: LinearLayout, onPress: (Section) -> Unit) {
    private class Item(val section: Section, val title: String, val icon: Int)

    private val items = listOf(
        Item(Section.NAVIGATE, "Navigate", R.drawable.ic_map),
        Item(Section.COMMS, "Comms", R.drawable.ic_comms),
        Item(Section.RANGE_CARD, "Range Card", R.drawable.ic_card),
        Item(Section.BALLISTICS, "Ballistics", R.drawable.ic_shot),
        Item(Section.MENU, "Menu", R.drawable.ic_menu),
    )
    private val views = HashMap<Section, LinearLayout>()
    /** Parts with something new in them (Comms: unread messages, recordings not heard): their symbol is red. */
    private val alerts = HashSet<Section>()
    private var open = Section.NONE

    init {
        for (item in items) view.addView(LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = item.title
            setBackgroundResource(TypedValue().also { a.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
            // The line over the open part.
            addView(View(a).apply { tag = LINE }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, a.dp(3)))
            addView(ImageView(a).apply { setImageResource(item.icon) }, LinearLayout.LayoutParams(a.dp(26), a.dp(26)).apply { topMargin = a.dp(7) })
            addView(TextView(a).apply {
                text = item.title
                // Capitals in the fixed-width face, or plain words in the dark look.
                val caps = a.resources.getBoolean(R.bool.bar_caps)
                typeface = if (caps) Typeface.MONOSPACE else Typeface.DEFAULT
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (caps) 10f else 11f)
                letterSpacing = if (caps) 0.06f else 0f
                isAllCaps = caps
                gravity = Gravity.CENTER
                maxLines = 1
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 7, if (caps) 10 else 11, 1, TypedValue.COMPLEX_UNIT_SP)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, a.dp(14)).apply { topMargin = a.dp(3); marginStart = a.dp(2); marginEnd = a.dp(2) })
            setOnClickListener { onPress(item.section) }
            views[item.section] = this
        })
    }

    /**
     * Upright, a row of equal items; on its side, a column of equal items down the rail (a phone
     * on its side has little height: five items of a fixed size would not fit under the strip).
     */
    fun orient(sideways: Boolean) {
        view.orientation = if (sideways) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        view.setBackgroundResource(if (sideways) R.drawable.bg_rail else R.drawable.bg_bar)
        val size = a.resources.getDimensionPixelSize(R.dimen.map_button)
        for (v in views.values) v.layoutParams =
            if (sideways) LinearLayout.LayoutParams(size, 0, 1f)
            else LinearLayout.LayoutParams(0, size, 1f)
    }

    /** Something new in `section`, or not any more. */
    fun alert(section: Section, on: Boolean) {
        if (if (on) alerts.add(section) else alerts.remove(section)) update(open)
    }

    /** Marks the part that is open. */
    fun update(open: Section) {
        this.open = open
        for ((section, v) in views) {
            val on = section == open
            val c = a.color(if (on) R.color.sig else R.color.ink)
            v.findViewWithTag<View>(LINE).setBackgroundColor(if (on) a.color(R.color.sig) else 0)
            (v.getChildAt(1) as ImageView).imageTintList = ColorStateList.valueOf(if (section in alerts) a.color(R.color.warn) else c)
            (v.getChildAt(2) as TextView).setTextColor(c)
            v.isSelected = on
        }
    }

    private companion object { const val LINE = "line" }
}
