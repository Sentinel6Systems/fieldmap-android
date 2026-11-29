package io.github.sentinel6systems.fieldmap.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import kotlin.math.abs

/**
 * The panel's height, upright: its heading dragged up makes it taller (up to the strip), dragged
 * down shorter (more map in view, for picking a target). On release it settles at the nearest of
 * Low, Normal and Full; each part keeps its own, also from one bar item to the next and after the app was closed. Dragged far down a panel
 * folds to its heading alone (the title and Close) and stays open, with the map in view; a tap on
 * the heading, or opening something in it, unfolds it. Close, or another bar item, closes it. A panel with less to show than that is as tall as what it shows. Comms and
 * Ballistics need no map: they start Full and fill the screen whatever they show. The Range
 * Card is on the map: it starts Low, which for it is just a target's name and corrections.
 */
class PanelDrag(private val a: MainActivity) {
    enum class Size { BAR, LOW, NORMAL, FULL }

    // Each part's height as it was left; kept on the phone, so that it is the same after the app was closed.
    private val sizes: HashMap<Section, Size> by lazy {
        HashMap<Section, Size>().apply {
            for (pair in a.prefs.panelSizes.split(',')) pair.split('=').takeIf { it.size == 2 }?.let { (part, size) ->
                runCatching { put(Section.valueOf(part), Size.valueOf(size)) }
            }
        }
    }
    private fun keep(part: Section, size: Size) {
        sizes[part] = size
        a.prefs.panelSizes = sizes.entries.joinToString(",") { "${it.key.name}=${it.value.name}" }
    }
    /** The part whose height this is: a conversation is Comms', though the bar steps aside for it. */
    private fun part() = a.panels.screen.let { if (it == Screen.CHAT) Section.COMMS else it.section }
    private fun mapless() = part() == Section.COMMS || part() == Section.BALLISTICS
    // The range card is on the map: its panel starts Low.
    // The terrain tools too: the point is tapped on the map, and the result is looked at there.
    private fun size() = sizes[part()] ?: if (mapless()) Size.FULL else if (part() == Section.RANGE_CARD || part() == Section.TERRAIN) Size.LOW else Size.NORMAL

    /** The heading alone: the title and Close. */
    private fun bar() = a.b.panelHead.height.takeIf { it > 0 } ?: a.dp(56)

    /** Folded to its heading. */
    val folded get() = held == null && size() == Size.BAR

    /** Something opened in the panel, or it has something to ask: a folded panel shows it. */
    fun unfold() {
        if (sizes[part()] == Size.BAR) { keep(part(), unfolded(part())); a.place() }
    }

    /** What a folded part unfolds to: Comms and Ballistics fill the screen again, the others are Low. */
    private fun unfolded(part: Section) = if (part == Section.COMMS || part == Section.BALLISTICS) Size.FULL else Size.LOW

    /** The part of a screen about to open is unfolded: its panel is placed after this. */
    fun unfoldFor(next: Screen) {
        val part = if (next == Screen.CHAT) Section.COMMS else next.section
        if (sizes[part] == Size.BAR) keep(part, unfolded(part))
    }

    /** A taller panel goes down to Low: the map is needed for the next tap. */
    fun lower() {
        if (size() > Size.LOW) { keep(part(), Size.LOW); a.place() }
    }

    /** Comms or Ballistics at Full: the panel covers the map, also where it has little to show. */
    fun fills() = held == null && mapless() && size() == Size.FULL

    /** The height the finger holds the panel at, while it does. */
    var held: Int? = null
        private set

    /** The panel's height for the part open now. */
    fun height(): Int {
        held?.let { return it }
        val room = a.panelRoom()
        return when (size()) {
            Size.BAR -> bar().coerceAtMost(room)
            Size.LOW -> low(room)
            Size.NORMAL -> a.normalPanelHeight().coerceAtMost(room)
            Size.FULL -> room
        }
    }

    // The range card's Low is its minimized height: the heading, and under it a target's name and its two
    // corrections. The map above keeps the observation position and the sector in view.
    private fun low(room: Int) = (if (part() == Section.RANGE_CARD) bar() + a.dp(130) else (room * 0.4f).toInt().coerceAtLeast(a.dp(220))).coerceAtMost(room)

    private var startY = 0f
    private var startHeight = 0
    private var moved = false

    @SuppressLint("ClickableViewAccessibility")       // a drag, not a tap: the accessibility actions below do the same
    fun attach(head: View, title: View) {
        val slop = ViewConfiguration.get(a).scaledTouchSlop
        head.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // On its side the panel is as tall as the screen; with the keyboard up, it is where the keyboard leaves room.
                    if (a.sideways || a.keyboardUp) return@setOnTouchListener false
                    startY = e.rawY
                    startHeight = a.b.panel.height
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - startY
                    if (!moved && abs(dy) < slop) return@setOnTouchListener true
                    moved = true
                    hold((startHeight - dy).toInt().coerceIn(bar(), a.panelRoom()))
                }
                // A tap on a folded panel's heading unfolds it.
                MotionEvent.ACTION_UP -> if (moved) settle() else if (folded) unfold()
                MotionEvent.ACTION_CANCEL -> if (moved) { held = null; a.place() }
            }
            true
        }
        // For TalkBack, on the panel's title.
        ViewCompat.addAccessibilityAction(title, "Taller") { _, _ -> step(1) }
        ViewCompat.addAccessibilityAction(title, "Shorter") { _, _ -> step(-1) }
    }

    private fun hold(h: Int) {
        held = h
        a.b.panel.maxHeight = h
        a.b.panel.minimumHeight = h
    }

    /** At the nearest height; far below the panel's own or Low: folded to the heading . */
    private fun settle() {
        val h = held ?: return
        held = null
        val room = a.panelRoom()
        val low = low(room)
        if (h < minOf(startHeight, low) * 0.6f && startHeight > bar() + a.dp(8)) {
            keep(part(), Size.BAR)
            a.place()
            return
        }
        val normal = a.normalPanelHeight().coerceAtMost(room)
        keep(part(), listOf(Size.BAR to bar(), Size.LOW to low, Size.NORMAL to normal, Size.FULL to room).minBy { abs(it.second - h) }.first)
        a.place()
    }

    private fun step(by: Int): Boolean {
        val next = Size.entries.getOrNull(size().ordinal + by) ?: return false
        keep(part(), next)
        a.place()
        return true
    }
}
