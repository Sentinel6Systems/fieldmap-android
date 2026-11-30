package io.github.sentinel6systems.fieldmap.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.updateLayoutParams
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.share.ShareJson
import io.github.sentinel6systems.fieldmap.voice.Clip
import io.github.sentinel6systems.fieldmap.voice.Codec
import io.github.sentinel6systems.fieldmap.voice.TEAM
import io.github.sentinel6systems.fieldmap.voice.Voice
import io.github.sentinel6systems.fieldmap.voice.VoiceQuality

/**
 * Push-to-talk on the screen: its page under Comms (on or off, whom the button talks to, the
 * recordings), and the round PTT button that floats on the map of Navigate and the Range Card
 * while push-to-talk is on. Held, it talks; let go, it stops. The voice itself is voice/Voice.kt.
 */
class PushToTalkUi(private val a: MainActivity) {
    /** The floating button: built here, laid over the map, beside the bar. */
    private val button = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        elevation = a.dp(4).toFloat()
        visibility = View.GONE
        // Navigate finds the button by these words (a child of the root) to keep its route status above it.
        contentDescription = "Push-to-Talk"
    }
    private val icon = ImageView(a).apply { setImageResource(R.drawable.ic_mic) }
    private val caption = TextView(a).apply {
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
        isAllCaps = true
        gravity = Gravity.CENTER
        maxLines = 1
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 6, 9, 1, TypedValue.COMPLEX_UNIT_SP)
    }
    private var held = false

    /** A line at the foot of the top strip: who is on the air (RX: another device, TX: this one). */
    private val airLine = TextView(a).apply {
        typeface = Typeface.DEFAULT_BOLD
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(a.color(R.color.ink))
        setPadding(a.dp(12), a.dp(2), a.dp(12), a.dp(4))
        visibility = View.GONE
    }
    /** The last voice heard, shown until `rxUntil` (ms on the running clock): 10 s after it ended, or the next one. */
    private var rxName: String? = null
    private var rxToMe = false
    private var rxUntil = 0L
    /** The panel the press began on: leaving it ends the talk (the button is out of reach then). */
    private var heldOn = Screen.NONE

    // The page's moving parts.
    private var pageState: TextView? = null
    private var pageNote: TextView? = null
    private var pageTalk: TextView? = null
    private var pageShown = ""

    private val askMic = a.activityResultRegistry.register("ptt-mic", ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) a.toast("Push-to-Talk needs the microphone to talk. You can still listen.")
    }

    init {
        button.addView(icon, LinearLayout.LayoutParams(a.dp(26), a.dp(26)))
        button.addView(caption, LinearLayout.LayoutParams(a.dp(58), a.dp(12)).apply { topMargin = a.dp(2) })
        val size = a.dp(SIZE)
        (a.b.root as FrameLayout).addView(button, FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or Gravity.START))
        a.b.top.addView(airLine, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        hold(button)
        // Placed with the map's buttons: at their height, on the other side.
        a.b.controls.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }
        Voice.init(a)
        Voice.onChange = { changed() }
        look()
    }

    /** The button talks while it is held (a press that leaves it, or is taken by the system, ends it too). */
    @SuppressLint("ClickableViewAccessibility")
    private fun hold(v: View) {
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                // A list scrolling under the finger must not take the press away.
                MotionEvent.ACTION_DOWN -> { v.parent?.requestDisallowInterceptTouchEvent(true); press(); true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { letGo(); true }
                else -> true
            }
        }
    }

    private fun press() {
        if (Voice.canTalk() && ContextCompat.checkSelfPermission(a, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        held = true
        heldOn = a.panels.screen
        if (!Voice.press()) Voice.note?.let(a::toast)
        look()
    }

    private fun letGo() {
        if (!held) return
        held = false
        Voice.letGo()
        look()
    }

    /** The bar's part changed, or a panel opened or closed: the button shows on Navigate's map and the Range Card's. */
    fun screenChanged() {
        if (held && a.panels.screen != heldOn) letGo()
        showButton()
    }

    private fun showButton() {
        button.visibility = if (shown()) View.VISIBLE else View.GONE
        place()
    }

    private fun shown(): Boolean = Voice.on && a.panels.screen.section.let { it == Section.NONE || it == Section.NAVIGATE || it == Section.RANGE_CARD }

    private fun place() {
        if (!shown()) return
        val controls = a.b.controls.layoutParams as FrameLayout.LayoutParams
        // At the foot of the map buttons, on the left; on its side, beside the rail. Above the scale and the credits.
        val left = a.barLeft + a.dp(12)
        val foot = if (a.b.foot.visibility == View.VISIBLE && a.b.foot.top > 0) a.b.root.height - a.b.foot.top + a.dp(8) else 0
        val bottom = maxOf(controls.bottomMargin, foot)
        val lp = button.layoutParams as FrameLayout.LayoutParams
        if (lp.leftMargin != left || lp.bottomMargin != bottom) button.updateLayoutParams<FrameLayout.LayoutParams> { leftMargin = left; bottomMargin = bottom }
        button.visibility = if (a.b.controls.visibility == View.VISIBLE) View.VISIBLE else View.INVISIBLE
    }

    /** Push-to-talk changed: the button's look, and the page when it is open. */
    private fun changed() {
        look()
        if (a.panels.screen == Screen.PTT) {
            if (pageLook() != pageShown) a.panels.rebuild(Screen.PTT) else fill()
        }
        showButton()
        // New messages or recordings: the Comms item in the bar says so.
        a.updateStatus()
    }

    /** Green edge when ready, red while talking (after the server's yes), amber while a voice is heard, grey otherwise; the name it talks to under it. */
    private fun look() {
        // Red only once the server gave the floor (with the beep); while it is asked for, the caption says Wait.
        val talking = Voice.talk == Voice.Talk.TALKING
        val asking = Voice.talk == Voice.Talk.ASKING
        // Recorded without a connection, to go whole when it is back: amber, never red (not on the air).
        val recording = Voice.talk == Voice.Talk.RECORDING
        val ready = Voice.status == Voice.Status.READY
        val fill = a.color(when { talking -> R.color.warn; recording || Voice.hearing != null -> R.color.amber; else -> R.color.glass })
        val edge = a.color(if (ready) R.color.sig else R.color.edge)
        button.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill); setStroke(a.dp(3), edge) }
        val ink = a.color(if (talking || recording || Voice.hearing != null) R.color.on_sig else R.color.ink)
        icon.imageTintList = ColorStateList.valueOf(ink)
        caption.setTextColor(ink)
        caption.text = when {
            talking -> "Talk"
            asking -> "Wait"
            recording -> "Rec"
            Voice.hearing != null -> Voice.hearing!!.name
            else -> Voice.targetName()
        }
        button.alpha = if (ready || recording) 1f else 0.6f
        // Who talks: the last voice heard stays named for 10 s after it ended, or until the next one starts.
        val now = SystemClock.elapsedRealtime()
        val h = Voice.hearing
        if (h != null) { rxName = h.name; rxToMe = h.to != TEAM; rxUntil = Long.MAX_VALUE }
        else if (rxUntil == Long.MAX_VALUE) { rxUntil = now + RX_KEEP_MS; airLine.postDelayed({ look() }, RX_KEEP_MS + 50) }
        val rx = rxName != null && now < rxUntil
        if (!rx) rxName = null
        // The strip at the top, where it is seen with the thumb on the button: red on the air (TX), green while a voice comes in (RX).
        val strip = when { talking -> R.drawable.bg_top_talk; rx -> R.drawable.bg_top_rx; else -> R.drawable.bg_top }
        if (a.b.top.tag != strip) { a.b.top.setBackgroundResource(strip); a.b.top.tag = strip }
        airLine.text = when {
            talking -> "TX · to ${Voice.targetName()}"
            rx -> "RX · $rxName" + if (rxToMe) " (to you)" else ""
            else -> ""
        }
        val shown = if (talking || rx) View.VISIBLE else View.GONE
        if (airLine.visibility != shown) {
            airLine.visibility = shown
            // The strip grew or shrank: the map's visible part changes with it.
            a.b.top.post { a.layoutMap() }
        }
    }

    /* ---------- the page: Comms › Push-to-Talk ---------- */

    private fun pageLook(): String = listOf(Voice.on, Voice.status, Voice.target, Voice.people.joinToString { it.uid + it.name },
        Voice.clips.joinToString { it.id }, Voice.playingClip, Voice.unheardCount, Voice.waiting, Voice.quality, Voice.codec, a.prefs.shareName.isEmpty()).joinToString("|")

    fun page(add: (View) -> Unit) {
        pageShown = pageLook()
        a.displayNameRow(add)
        add(a.body("Talk to the team, or to one person, like a radio. One person talks at a time. Hold the PTT button on the map " +
            "or here to talk; voices play by themselves, also with the screen off.", muted = true, top = 12))
        add(a.check("Push-to-Talk", if (Voice.on) "On" else "Off", Voice.on) { on ->
            Voice.on = on
            if (on && Voice.canTalk() && ContextCompat.checkSelfPermission(a, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                askMic.launch(Manifest.permission.RECORD_AUDIO)
            }
            a.panels.rebuild(Screen.PTT)
        }.apply { layoutParams = lp(top = a.dp(8)) })
        if (!Voice.on) return
        pageState = a.body("", top = 4).also(add)
        // Codec 2 talks on every device; Opus, only for a server without Codec 2, needs Android 10.
        if (!Voice.canTalk()) add(a.body("This device runs Android 8 or 9: it can talk once the server takes Codec 2.",
            top = 8).apply { setTextColor(a.color(R.color.amber)) })
        add(a.label("Talk To"))
        add(a.body("The PTT button talks to the one ticked here.", muted = true))
        add(a.check("Team Channel", "All devices of this server", Voice.target == TEAM) { Voice.choose(null) })
        val others = Voice.people.filter { it.uid != a.prefs.uid }
        for (p in others) add(a.check(p.name, "Only this person", Voice.target == p.uid) { on -> Voice.choose(if (on) p else null) })
        if (Voice.target != TEAM && others.none { it.uid == Voice.target }) {
            add(a.check(Voice.targetName(), "Not connected", true) { Voice.choose(null) })
        }
        if (Voice.status == Voice.Status.READY && others.isEmpty()) add(a.body("Nobody else is connected to Push-to-Talk now.", muted = true, top = 4))
        pageTalk = a.button("Hold to Talk", Kind.PRIMARY) {}.apply { layoutParams = lp(top = a.dp(14)); minHeight = a.dp(64) }.also(add)
        hold(pageTalk!!)
        pageNote = a.body("", top = 6).apply { setTextColor(a.color(R.color.warn)) }.also(add)
        if (Voice.waiting > 0) add(a.body("${Voice.waiting} recording${if (Voice.waiting == 1) "" else "s"} waiting to send. " +
            "Fieldmap sends them when the server can be reached.", top = 10).apply { setTextColor(a.color(R.color.amber)) })
        add(a.label("Voice Quality"))
        add(a.body("What this device talks with. Lower quality sends less data, for weak links; every device plays all of them.", muted = true))
        for (q in VoiceQuality.entries) add(a.check(q.title, q.detail, Voice.quality == q) { Voice.quality = q })
        if (Voice.quality.codec != Voice.codec) add(a.body("The server needs an update for Codec 2: Opus is used until then.", top = 6)
            .apply { setTextColor(a.color(R.color.amber)) })
        add(a.label("Recordings"))
        val days = 7
        add(a.body("Every transmission to you or to the team is kept on the server for $days days. Tap one to play it, again to stop.", muted = true))
        if (Voice.clips.isEmpty()) add(a.body(if (Voice.status == Voice.Status.READY) "No recordings." else "Recordings show when Push-to-Talk is connected.", muted = true, top = 6))
        for (c in Voice.clips.take(MAX_ROWS)) add(a.row(clipTitle(c), clipDetail(c), icon = if (Voice.playingClip == c.id) R.drawable.ic_check else R.drawable.ic_next) { Voice.play(c) })
        fill()
    }

    /** The words that change in place: the state, the note, the talk button. */
    private fun fill() {
        pageState?.text = state()
        pageState?.setTextColor(a.color(when (Voice.status) {
            Voice.Status.READY -> R.color.sig
            Voice.Status.SERVER_OFF, Voice.Status.UPDATE, Voice.Status.NO_NAME -> R.color.warn
            else -> R.color.muted
        }))
        pageNote?.text = Voice.note.orEmpty()
        pageNote?.visibility = if (Voice.note == null) View.GONE else View.VISIBLE
        pageTalk?.apply {
            text = when (Voice.talk) {
                Voice.Talk.ASKING -> "Waiting…"
                Voice.Talk.TALKING -> "Talking to ${Voice.targetName()}"
                Voice.Talk.RECORDING -> "Recording to Send Later"
                Voice.Talk.IDLE -> if (Voice.canTalk()) "Hold to Talk to ${Voice.targetName()}" else "Listen Only"
            }
            // Without a connection it still records, to send when the connection is back.
            enable(Voice.canTalk() && Voice.status in listOf(Voice.Status.READY, Voice.Status.OFFLINE, Voice.Status.CHECKING, Voice.Status.CONNECTING))
            setBackgroundResource(if (Voice.talk == Voice.Talk.TALKING || Voice.talk == Voice.Talk.RECORDING) R.drawable.bg_control_active else R.drawable.bg_primary)
        }
    }

    private fun state(): String = when (Voice.status) {
        Voice.Status.OFF -> "Off"
        Voice.Status.NO_SERVER -> "Connect to a server first, in Menu › Server."
        Voice.Status.NO_NAME -> "Set your Display Name above: the others hear you under it."
        Voice.Status.CHECKING, Voice.Status.CONNECTING -> "Connecting…"
        Voice.Status.SERVER_OFF -> "Push-to-Talk is disabled on the server. The server owner enables it under Admin › Services › Push-to-Talk."
        Voice.Status.OFFLINE -> "No connection to the server. Fieldmap connects again by itself."
        Voice.Status.UPDATE -> "The app and the server do not match. Update Fieldmap or the server."
        Voice.Status.READY -> Voice.hearing?.let { h -> "Connected · ${h.name} is talking" + if (h.to == TEAM) " to the team" else " to you" }
            ?: "Connected · ${Voice.people.size} on Push-to-Talk"
    }

    private fun clipTitle(c: Clip): String = when {
        c.from == a.prefs.uid -> "You to " + if (c.to == TEAM) "Team" else (Voice.people.firstOrNull { it.uid == c.to }?.name ?: "one person")
        c.to == TEAM -> "${c.name} to Team"
        else -> "${c.name} to you"
    }

    private fun clipDetail(c: Clip): String {
        val at = ShareJson.millis(c.time)
        val ago = if (at == 0L) "" else DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() + " · "
        val playing = if (Voice.playingClip == c.id) " · Playing" else if (Voice.unheard(c)) " · New" else ""
        return ago + "%d s".format(((c.ms + 500) / 1000).coerceAtLeast(1)) + playing
    }

    /** Once a second: the time talked, under the button. */
    fun tick() {
        if ((Voice.talk != Voice.Talk.TALKING && Voice.talk != Voice.Talk.RECORDING) || a.panels.screen != Screen.PTT) return
        val s = ((SystemClock.elapsedRealtime() - Voice.talkingSince) / 1000).toInt()
        pageNote?.apply { visibility = View.VISIBLE; setTextColor(a.color(R.color.muted)); text = "$s s of ${Voice.maxTalk} s" }
    }

    private companion object {
        const val SIZE = 64
        const val RX_KEEP_MS = 10_000L
        const val MAX_ROWS = 40
    }
}
