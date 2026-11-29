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
 * Low, Normal and Full; each part keeps its own while the app runs. Navigate and the Range Card
 * work on the map: dragged far down they fold to their heading alone (the title and Close), and
 * stay open; a tap on the heading, or opening something in them, unfolds them. The other parts
 * close when dragged far down. A panel with less to show than that is as tall as what it shows. Comms and
 * Ballistics need no map: they start Full and fill the screen whatever they show. The Range
 * Card is on the map: it starts Low, which for it is just a target's name and corrections.
 */
class PanelDrag(private val a: MainActivity) {
    enum class Size { BAR, LOW, NORMAL, FULL }

    private val sizes = HashMap<Section, Size>()
    /** The part whose height this is: a conversation is Comms', though the bar steps aside for it. */
    private fun part() = a.panels.screen.let { if (it == Screen.CHAT) Section.COMMS else it.section }
    private fun mapless() = part() == Section.COMMS || part() == Section.BALLISTICS
    // The range card is on the map: its panel starts Low.
    private fun size() = sizes[part()] ?: if (mapless()) Size.FULL else if (part() == Section.RANGE_CARD) Size.LOW else Size.NORMAL

    /** Navigate and the Range Card fold to their heading; they are closed with Close, or by another bar item. */
    private fun folds() = part() == Section.NAVIGATE || part() == Section.RANGE_CARD

    /** The heading alone: the title and Close. */
    private fun bar() = a.b.panelHead.height.takeIf { it > 0 } ?: a.dp(56)

    /** Folded to its heading. */
    val folded get() = held == null && size() == Size.BAR

    /** Something opened in the panel, or it has something to ask: a folded panel shows it. */
    fun unfold() {
        if (sizes[part()] == Size.BAR) { sizes[part()] = Size.LOW; a.place() }
    }

    /** The part of a screen about to open is unfolded: its panel is placed after this. */
    fun unfoldFor(next: Screen) {
        val part = if (next == Screen.CHAT) Section.COMMS else next.section
        if (sizes[part] == Size.BAR) sizes[part] = Size.LOW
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
                    hold((startHeight - dy).toInt().coerceIn(if (folds()) bar() else a.dp(96), a.panelRoom()))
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

    /** At the nearest height; far below the panel's own or Low: folded to the heading (Navigate, Range Card), or closed. */
    private fun settle() {
        val h = held ?: return
        held = null
        val room = a.panelRoom()
        val low = low(room)
        if (h < minOf(startHeight, low) * 0.6f && !(folds() && startHeight <= bar() + a.dp(8))) {
            if (folds()) { sizes[part()] = Size.BAR; a.place() } else a.panels.show(Screen.NONE)
            return
        }
        val normal = a.normalPanelHeight().coerceAtMost(room)
        sizes[part()] = listOfNotNull(if (folds()) Size.BAR to bar() else null, Size.LOW to low, Size.NORMAL to normal, Size.FULL to room).minBy { abs(it.second - h) }.first
        a.place()
    }

    private fun step(by: Int): Boolean {
        val next = Size.entries.getOrNull(size().ordinal + by)?.takeIf { it != Size.BAR || folds() } ?: return false
        sizes[part()] = next
        a.place()
        return true
    }
}
