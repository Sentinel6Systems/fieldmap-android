package io.github.sentinel6systems.fieldmap.ui

import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.debug.DebugLog
import io.github.sentinel6systems.fieldmap.geo.RouteProgress

/**
 * Navigate Route: a route chosen in its panel that the phone follows. While one is on, a box on
 * Navigate's map and the plain map (with a marker's or route's panel too; not on the other parts' maps) shows the distance left along it to its end, from
 * the nearest place on it. Tapping the box opens the route's panel, where Stop Navigating is.
 * The route is kept between runs; it ends when it is stopped or deleted.
 */
class RouteFollow(private val a: MainActivity) {
    /** The route being navigated (its marker's id); null when none. */
    val id: String? get() = a.prefs.navigateRoute?.takeIf { a.markers.get(it)?.route != null }

    /** How far along the route the phone was last: a route out and back on one road stays on the right part. */
    private var along: Double? = null

    /** What the box said last ("on", "off", "arrived", "no fix"): a change goes to the Debug Log. */
    private var state = ""

    private val title = text(12f, R.color.muted).apply { isAllCaps = true }
    private val distance = text(24f, R.color.ink).apply { typeface = Typeface.MONOSPACE }
    private val note = text(13f, R.color.muted)

    private val box = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundResource(R.drawable.bg_card)
        elevation = a.dp(4).toFloat()
        setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(8))
        visibility = View.GONE
        contentDescription = "Distance to End"
        setOnClickListener { this@RouteFollow.id?.let { a.openMarker(it, false) } }
        addView(title); addView(distance); addView(note)
    }

    init {
        (a.b.root as FrameLayout).addView(box, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        a.b.top.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }
    }

    private fun text(sp: Float, color: Int) = TextView(a).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(a.color(color))
        gravity = Gravity.CENTER
        maxLines = 1
    }

    fun start(routeId: String) {
        a.prefs.navigateRoute = routeId
        along = null
        state = ""
        DebugLog.i(TAG) { "Navigate Route started, ${a.markers.get(routeId)?.route?.points?.size ?: 0} points" }
        update()
    }

    fun stop() {
        DebugLog.i(TAG) { "Navigate Route stopped" }
        a.prefs.navigateRoute = null
        along = null
        update()
    }

    /** The route was turned round: where the phone is on it is found again. */
    fun reversed(routeId: String) {
        if (routeId == a.prefs.navigateRoute) along = null
        DebugLog.i(TAG) { "Route reversed" + if (routeId == a.prefs.navigateRoute) " (the one navigated)" else "" }
        update()
    }

    fun screenChanged() = update()

    fun tick() = update()

    /** Under the top strip, in the middle of the map beside the rail. */
    private fun place() {
        box.translationY = (a.b.top.bottom + a.dp(8)).toFloat()
        box.translationX = a.barLeft / 2f
    }

    private fun update() {
        val id = id
        // A route deleted (here or by another device) is no longer navigated.
        if (id == null && a.prefs.navigateRoute != null) { DebugLog.i(TAG) { "Navigate Route ended: the route is gone" }; a.prefs.navigateRoute = null; along = null }
        val shown = id != null && a.panels.screen.section.let { it == Section.NONE || it == Section.NAVIGATE || it == Section.TASK }
        box.visibility = if (shown) View.VISIBLE else View.GONE
        if (!shown) return
        val m = a.markers.get(id!!) ?: return
        val route = m.route ?: return
        place()
        title.text = "To End" + if (m.label.isNotEmpty()) " · ${m.label}" else ""
        val fix = a.fix()
        if (fix == null) {
            distance.text = "--"
            show(note, "No GPS Fix", R.color.muted)
            changed("no fix", null)
            return
        }
        val line = a.routeLines.line(route).takeIf { it.size >= 2 } ?: route.points
        val w = RouteProgress.where(line, fix.lat, fix.lon, along) ?: return
        along = w.along
        distance.text = a.distanceText(w.remaining)
        when {
            w.arrived -> show(note, "Arrived", R.color.sig)
            w.offRoute -> show(note, "Off Route · " + a.distanceText(w.off) + " to Route", R.color.warn)
            else -> note.visibility = View.GONE
        }
        changed(if (w.arrived) "arrived" else if (w.offRoute) "off" else "on", w)
    }

    private fun changed(now: String, w: RouteProgress.Where?) {
        if (now == state) return
        state = now
        DebugLog.d(TAG) { "To End: $now" + (w?.let { String.format(java.util.Locale.US, ", %.0f m left, %.0f m from the route", it.remaining, it.off) } ?: "") }
    }

    private companion object { const val TAG = "FieldmapNavigate" }

    private fun show(v: TextView, text: String, color: Int) {
        v.text = text
        v.setTextColor(a.color(color))
        v.visibility = View.VISIBLE
    }
}
