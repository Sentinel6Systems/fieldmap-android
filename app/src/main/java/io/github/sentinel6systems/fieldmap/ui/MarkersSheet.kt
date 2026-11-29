package io.github.sentinel6systems.fieldmap.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.data.Drawings
import io.github.sentinel6systems.fieldmap.data.GroupState
import io.github.sentinel6systems.fieldmap.data.Recording
import io.github.sentinel6systems.fieldmap.geo.Routes
import io.github.sentinel6systems.fieldmap.geo.Shapes
import io.github.sentinel6systems.fieldmap.geo.TrackStats
import java.text.DateFormat
import java.util.Date

/**
 * Navigate's Markers page: Add Marker Here, New Route and Track Recording, the markers, arrows, routes,
 * tracks and shapes under their groups (shown or hidden, folded or open), New Group, Import and
 * Export; and the Track Recording panel.
 */
class MarkersSheet(private val a: MainActivity, private val p: Panels) {
    private fun add(v: View) = p.add(v)
    private fun show(s: Screen) = p.show(s)
    /** Draws the panel showing now again: the list, or the item's panel that asked for a group. */
    private fun build() = p.rebuild(p.screen)

    /* ---------- markers ---------- */

    // What Filter holds; kept while the panel is built again (a group folded, an item back from its panel).
    private var filter = ""

    fun clearFilter() { filter = "" }

    /** Markers: Add Marker Here, New Route, Track Recording, Filter, then every item under its group, New Group, Import and Export. */
    fun markers() {
        val list = a.markers.markers
        val shapes = a.shapes.shapes
        // What to do here: a marker where you are, a route, a recording (a card with its state while it runs).
        add(a.buttons(a.button("Add Marker Here", Kind.PRIMARY) { a.markHere() }, a.button("New Route") { a.routes.start(null) }, top = 10))
        recordingCard()
        if (list.isEmpty() && shapes.isEmpty()) add(a.body("No markers. To add one, touch and hold the map, then choose Marker, Arrow, Circle, Rectangle, " +
            "Polygon or Route. The place you hold is its first point. Add Marker Here puts one at your location.", muted = true, top = 12))
        else add(a.field("Filter by Name or Kind", filter) { p.hideKeyboard() }.apply {
            layoutParams = lp(top = a.dp(14))
            setSelectAllOnFocus(false)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(t: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(t: android.text.Editable?) { filter = t.toString(); applyFilter() }
            })
        })
        found.clear()
        // Under their groups, as on the map in the browser: Ungrouped first when it has items, then the groups in the order they were first seen.
        for (name in listOf("") + a.groups().map { it.name }) {
            val items = list.filter { it.group == name }
            val inShapes = shapes.filter { it.group == name }
            if (name.isEmpty() && items.isEmpty() && inShapes.isEmpty()) continue
            val g = a.groupState(name)
            val group = Found(groupHeading(g, items.size + inShapes.size).also(::add), g.closed)
            found += group
            // A folded group's items are there too, out of sight, for Filter to find.
            if (items.isEmpty() && inShapes.isEmpty()) group.empty = a.body("Empty. To move an item here, open it and tap Group.", muted = true, top = 4).also(::add)
            for (m in items.asReversed()) {
                val kind = when {
                    m.track != null -> "Track"
                    m.route != null -> "Route"
                    m.isArrow -> "Arrow"
                    else -> "Marker"
                }
                val where = when {
                    m.track != null -> TrackStats(m.track.segments).let { "Track · " + a.distanceText(it.meters) + " · " + Routes.timeText((it.seconds / 60).toInt()) }
                    m.route != null -> "Route · " + a.distanceText(a.routeLines.legs(m.route).sumOf { Routes.length(it.line) }) + " · ${m.route.points.size} points"
                    m.isArrow -> "Arrow · " + a.arrowDetail(m)
                    else -> a.coords(m.lat, m.lon, brief = true)
                }
                group.items += a.row(m.label.ifEmpty { "Unnamed" }, where + if (m.shared) " · Shared" else "", dot = Color.parseColor(m.color)) { a.openMarker(m.id, fromList = true) }
                    .also(::add) to "${m.label} $kind"
            }
            for (s in inShapes) group.items += a.row(s.label.ifEmpty { "Unnamed" }, Shapes.name(s) + " · " + Shapes.summary(s, a.imperial) + if (s.shared) " · Shared" else "",
                dot = Color.parseColor(s.color)) { a.openShape(s.id, fromList = true) }.also(::add) to "${s.label} ${Shapes.name(s)}"
        }
        none = a.body("No item matches.", muted = true, top = 12).also(::add)
        applyFilter()
        add(a.label("Groups and Files"))
        add(a.body("Export writes a GeoJSON file for other map apps; on the server's map, open it with Import in the Markers tab.", muted = true))
        add(a.buttons(
            a.button("New Group") { newGroup(null) },
            a.button("Import") { a.loadMarkersFile() },
            a.button("Export") { a.saveMarkersFile() }.apply { enable(list.isNotEmpty()) },
        ))
    }

    /** A group of the list as built: its heading, its items with the words Filter looks in, and the line of an empty group. */
    private class Found(val heading: View, val closed: Boolean) {
        val items = ArrayList<Pair<View, String>>()
        var empty: View? = null
    }
    private val found = ArrayList<Found>()
    private var none: View? = null

    /**
     * Shows what Filter finds: the items whose name or kind has the words typed, open under their
     * groups (folded ones too), and no group without one. With nothing typed, the list as it is.
     */
    private fun applyFilter() {
        val words = filter.trim().lowercase().split(" ").filter { it.isNotEmpty() }
        var any = false
        for (g in found) {
            var shown = 0
            for ((v, text) in g.items) {
                val hit = words.isNotEmpty() && text.lowercase().let { t -> words.all { it in t } }
                val on = if (words.isEmpty()) !g.closed else hit
                v.visibility = if (on) View.VISIBLE else View.GONE
                if (hit) shown++
            }
            g.heading.visibility = if (words.isEmpty() || shown > 0) View.VISIBLE else View.GONE
            g.empty?.visibility = if (words.isEmpty() && !g.closed) View.VISIBLE else View.GONE
            if (shown > 0) any = true
        }
        none?.visibility = if (words.isNotEmpty() && !any) View.VISIBLE else View.GONE
    }

    /* ---------- groups ---------- */

    /**
     * A group's heading in the Markers list: Show (on the map), its name and how many items (a tap
     * folds or opens it), and its options: Export Group, and for a named group Rename Group and Delete Group.
     */
    private fun groupHeading(g: GroupState, count: Int): View {
        val title = g.name.ifEmpty { "Ungrouped" }
        val head = a.row((if (g.closed) "▸ " else "▾ ") + title, "$count item${if (count == 1) "" else "s"}" + if (g.hidden) " · Hidden" else "", icon = null) {
            a.setGroupState(g.copy(closed = !g.closed)); build()
        }.apply {
            layoutParams = lp(top = a.dp(10))
            contentDescription = "${if (g.closed) "Open" else "Close"} $title"
        }
        // Show on the map: a box with a tick, as the other choices of the app.
        head.addView(FrameLayout(a).apply {
            setBackgroundResource(if (!g.hidden) R.drawable.bg_primary_normal else R.drawable.bg_field)
            contentDescription = "Show $title: ${if (g.hidden) "Off" else "On"}"
            isClickable = true
            setOnClickListener { a.setGroupState(g.copy(hidden = !g.hidden)); build() }
            if (!g.hidden) addView(ImageView(a).apply {
                setImageResource(R.drawable.ic_check)
                imageTintList = ColorStateList.valueOf(a.color(R.color.on_sig))
            }, FrameLayout.LayoutParams(a.dp(22), a.dp(22), Gravity.CENTER))
        }, 0, LinearLayout.LayoutParams(a.dp(32), a.dp(32)).apply { marginEnd = a.dp(14) })
        head.addView(TextView(a).apply {
            text = "⋮"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTextColor(a.color(R.color.ink))
            gravity = Gravity.CENTER
            contentDescription = "$title Options"
            isClickable = true
            setBackgroundResource(R.drawable.bg_row)
            setOnClickListener { groupOptions(g.name) }
        }, LinearLayout.LayoutParams(a.dp(48), a.dp(48)))
        return head
    }

    private fun groupOptions(name: String) {
        val title = name.ifEmpty { "Ungrouped" }
        val choices = listOf("Export Group") + if (name.isEmpty()) emptyList() else listOf("Rename Group", "Delete Group")
        AlertDialog.Builder(a)
            .setTitle(title)
            .setItems(choices.toTypedArray()) { _, i ->
                when (choices[i]) {
                    "Export Group" -> if (a.markers.markers.none { it.group == name } && a.shapes.shapes.none { it.group == name }) a.toast("Nothing to export: $title is empty.")
                        else a.saveGroupFile(name)
                    "Rename Group" -> askName("Rename Group", name, "Rename") { to ->
                        if (to.isEmpty() || to == name) return@askName
                        if (a.groups().any { it.name == to }) { a.toast("There is already a group named $to."); return@askName }
                        a.renameGroup(name, to)
                        build()
                    }
                    "Delete Group" -> confirmDeleteGroup(name)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Delete Group asks first when it has items; shared ones go from all devices. */
    private fun confirmDeleteGroup(name: String) {
        val items = a.markers.markers.count { it.group == name } + a.shapes.shapes.count { it.group == name }
        val shared = a.markers.markers.count { it.group == name && it.shared } + a.shapes.shapes.count { it.group == name && it.shared }
        if (items == 0) { a.deleteGroup(name); build(); return }
        AlertDialog.Builder(a)
            .setTitle("Delete Group?")
            .setMessage("Delete $name and the $items item${if (items == 1) "" else "s"} in it?" +
                if (shared > 0) "\n\n$shared of them ${if (shared == 1) "is" else "are"} shared: removed from all devices." else "")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> a.deleteGroup(name); build() }
            .show()
    }

    /** A name typed in a small window (a group's), cleaned as the map in the browser cleans it. */
    private fun askName(title: String, value: String, ok: String, done: (String) -> Unit) {
        val field = a.field("Group Name", value, max = Drawings.MAX_GROUP)
        val box = FrameLayout(a).apply { setPadding(a.dp(20), a.dp(8), a.dp(20), 0); addView(field) }
        AlertDialog.Builder(a)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(ok) { _, _ -> done(Drawings.groupName(field.text.toString())) }
            .show()
        field.requestFocus()
    }

    /** New Group: an empty group in the list, shown and open; `move`: the item whose panel asked for it goes into it. */
    fun newGroup(move: ((String) -> Unit)?) = askName("New Group", "", "Create") { name ->
        if (name.isEmpty()) return@askName
        a.setGroupState(a.groupState(name).copy(hidden = false, closed = false))
        move?.invoke(name)
        build()
    }

    /** Group in an item's panel (a marker's or a shape's, now in `current`): Ungrouped, a group of the list, or a new one. */
    fun chooseGroup(current: String, set: (String) -> Unit) {
        val names = listOf("") + a.groups().map { it.name }
        val texts = names.map { it.ifEmpty { "Ungrouped" } } + "New Group…"
        AlertDialog.Builder(a)
            .setTitle("Group")
            .setSingleChoiceItems(texts.toTypedArray(), names.indexOf(current)) { dialog, i ->
                dialog.dismiss()
                if (i == names.size) newGroup(set) else { set(names[i]); build() }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /* ---------- track recording ---------- */

    /** Track Recording: the interval, and Start Recording; while on, Pause or Resume, and Stop. */
    fun record() {
        val state = Recording.state
        add(a.body("Records your path on this device, also with the screen off or another app open. Standing still adds no " +
            "points; turns add points sooner, so winding trails keep their shape.", muted = true, top = 12))
        val interval = if (state == Recording.State.OFF) a.prefs.recordInterval else Recording.interval
        add(a.row("Point Interval", intervalText(interval)) { chooseInterval() }.apply { layoutParams = lp(top = a.dp(6)) })
        if (state == Recording.State.OFF) {
            add(a.button("Start Recording", Kind.PRIMARY) { a.startRecording() }.apply { layoutParams = lp(top = a.dp(12)) })
            return
        }
        val t = TrackStats(Recording.segments)
        add(a.label(if (state == Recording.State.ON) "Recording" else "Paused"))
        add(a.mono("Since " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(Recording.started)) + " · " + a.distanceText(t.meters) +
            " · ${t.points} point${if (t.points == 1) "" else "s"}", 16f, muted = false))
        add(a.buttons(
            if (state == Recording.State.ON) a.button("Pause") { Recording.pause() } else a.button("Resume") { Recording.resume() },
            a.button("Stop", Kind.PRIMARY) { a.stopRecording() },
            top = 14,
        ))
    }

    /**
     * Track Recording at the top of Markers: Record Track while off (at the last Point Interval);
     * while on or paused, a card with how far, Pause or Resume, Stop, and the Point Interval.
     */
    private fun recordingCard() {
        val state = Recording.state
        if (state == Recording.State.OFF) {
            add(a.button("Record Track") { a.startRecording() }.apply { layoutParams = lp(top = a.dp(10)) })
            return
        }
        val t = TrackStats(Recording.segments)
        add(a.label(if (state == Recording.State.ON) "Recording" else "Paused"))
        add(a.mono(a.distanceText(t.meters) + " · " + Routes.timeText(((System.currentTimeMillis() - Recording.started) / 60_000).toInt()) +
            " · ${t.points} point${if (t.points == 1) "" else "s"}", 16f, muted = false))
        add(a.buttons(
            if (state == Recording.State.ON) a.button("Pause") { Recording.pause() } else a.button("Resume") { Recording.resume() },
            a.button("Stop", Kind.DANGER) { a.stopRecording() },
            top = 8,
        ))
        add(a.row("Point Interval", intervalText(Recording.interval)) { chooseInterval() })
    }

    private fun intervalText(seconds: Int) = if (seconds < 60) "$seconds s" else "${seconds / 60} min"

    /** 15 s, 30 s, 1 min or 5 min between points; while recording, from now on. */
    private fun chooseInterval() {
        val choices = Recording.INTERVALS
        val now = if (Recording.state == Recording.State.OFF) a.prefs.recordInterval else Recording.interval
        AlertDialog.Builder(a)
            .setTitle("Point Interval")
            .setSingleChoiceItems(choices.map(::intervalText).toTypedArray(), choices.indexOf(now)) { dialog, i ->
                dialog.dismiss()
                a.prefs.recordInterval = choices[i]
                if (Recording.state != Recording.State.OFF) Recording.interval(choices[i])
                build()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
