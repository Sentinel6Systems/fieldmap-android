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
 * The bar along the foot of the map, a rail down its left side when the phone lies on its side:
 * Menu, Map, Markers, Team and, while it is switched on, Ballistics. A tap opens that part's
 * panel; on the part already open, it closes it. The open part is green, with a green line.
 */
class Bar(private val a: MainActivity, private val view: LinearLayout, onPress: (Section) -> Unit) {
    private class Item(val section: Section, val title: String, val icon: Int)

    private val items = listOf(
        Item(Section.MENU, "Menu", R.drawable.ic_menu),
        Item(Section.MAP, "Map", R.drawable.ic_map),
        Item(Section.MARKERS, "Markers", R.drawable.ic_pin),
        Item(Section.TEAM, "Team", R.drawable.ic_team),
        Item(Section.BALLISTICS, "Ballistics", R.drawable.ic_shot),
    )
    private val views = HashMap<Section, LinearLayout>()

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
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                letterSpacing = 0.06f
                isAllCaps = true
                gravity = Gravity.CENTER
                maxLines = 1
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 7, 10, 1, TypedValue.COMPLEX_UNIT_SP)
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

    /** Marks the part that is open; Ballistics is there only while it is switched on. */
    fun update(open: Section) {
        views[Section.BALLISTICS]?.visibility = if (a.prefs.ballistics) View.VISIBLE else View.GONE
        for ((section, v) in views) {
            val on = section == open
            val c = a.color(if (on) R.color.sig else R.color.ink)
            v.findViewWithTag<View>(LINE).setBackgroundColor(if (on) a.color(R.color.sig) else 0)
            (v.getChildAt(1) as ImageView).imageTintList = ColorStateList.valueOf(c)
            (v.getChildAt(2) as TextView).setTextColor(c)
            v.isSelected = on
        }
    }

    private companion object { const val LINE = "line" }
}
