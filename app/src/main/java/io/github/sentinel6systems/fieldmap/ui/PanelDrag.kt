package io.github.sentinel6systems.fieldmap.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import kotlin.math.abs

/**
 * The panel's height, upright: its heading dragged up makes it taller (up to the strip), dragged
 * down shorter (more map in view, for picking a target), and dragged far down closes it. On
 * release it settles at the nearest of Low, Normal and Full; each part keeps its own while the
 * app runs. A panel with less to show than that is as tall as what it shows. Comms and
 * Ballistics need no map: they start Full and fill the screen whatever they show. The Range
 * Card is on the map: it starts Low.
 */
class PanelDrag(private val a: MainActivity) {
    enum class Size { LOW, NORMAL, FULL }

    private val sizes = HashMap<Section, Size>()
    /** The part whose height this is: a conversation is Comms', though the bar steps aside for it. */
    private fun part() = a.panels.screen.let { if (it == Screen.CHAT) Section.COMMS else it.section }
    private fun mapless() = part() == Section.COMMS || part() == Section.BALLISTICS
    // The range card is on the map: its panel starts Low.
    private fun size() = sizes[part()] ?: if (mapless()) Size.FULL else if (part() == Section.RANGE_CARD) Size.LOW else Size.NORMAL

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
            Size.LOW -> low(room)
            Size.NORMAL -> a.normalPanelHeight().coerceAtMost(room)
            Size.FULL -> room
        }
    }

    private fun low(room: Int) = (room * 0.4f).toInt().coerceAtLeast(a.dp(220)).coerceAtMost(room)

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
                    hold((startHeight - dy).toInt().coerceIn(a.dp(96), a.panelRoom()))
                }
                MotionEvent.ACTION_UP -> if (moved) settle()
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

    /** At the nearest height; far below the panel's own or Low, closed. */
    private fun settle() {
        val h = held ?: return
        held = null
        val room = a.panelRoom()
        val low = low(room)
        if (h < minOf(startHeight, low) * 0.6f) {
            a.panels.show(Screen.NONE)
            return
        }
        val normal = a.normalPanelHeight().coerceAtMost(room)
        sizes[part()] = listOf(Size.LOW to low, Size.NORMAL to normal, Size.FULL to room).minBy { abs(it.second - h) }.first
        a.place()
    }

    private fun step(by: Int): Boolean {
        val next = Size.entries.getOrNull(size().ordinal + by) ?: return false
        sizes[part()] = next
        a.place()
        return true
    }
}
