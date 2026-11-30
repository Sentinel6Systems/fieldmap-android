package io.github.sentinel6systems.fieldmap.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import androidx.core.content.ContextCompat
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.debug.DebugLog
import io.github.sentinel6systems.fieldmap.remote.JoinLink
import io.github.sentinel6systems.fieldmap.remote.RemoteAccess
import io.github.sentinel6systems.fieldmap.server.ServerAddress
import io.github.sentinel6systems.fieldmap.server.TileServer
import io.github.sentinel6systems.fieldmap.share.ShareJson

// Joining a server with a join code (the owner's Add Device), and the first-run setup after it.
// The code is never written to a log: it is only in the link, the Join Code field and the body of
// the request (RemoteAccess.join).

private const val TAG = "FieldmapPanel"

/** The join page's Open in Fieldmap: true when `intent` was a join link (taken from it at once). */
internal fun MainActivity.joinLink(intent: Intent?): Boolean {
    val data = intent?.data ?: return false
    if (data.scheme != JoinLink.SCHEME) return false
    // The link holds the code: it goes from the intent now, so that nothing shows or keeps it again.
    intent.data = null
    val link = JoinLink.parse(data.toString())
    DebugLog.i(TAG) { "Join link: " + if (link == null) "not valid" else "server ${link.server}" }
    panels.show(Screen.SERVER)
    if (link == null) notice("This join link is not valid. Enter the server address and join code under Menu › Server.")
    else panels.joinNow(link.server, link.code)
    return true
}

/**
 * Joins: finds the maps at `server` (as Connect does), gives the server the code, and uses the
 * server. Null when it worked, else what went wrong, in the server's words where it said any.
 */
internal suspend fun MainActivity.join(server: String, code: String): String? {
    val found = TileServer.connect(server)
        ?: return "No server responded at ${ServerAddress.short(server)}. Make sure this device is on the server's network."
    val answer = try {
        RemoteAccess.join(found.base, RemoteAccess.deviceName, code)
    } catch (e: RemoteAccess.Refused) {
        DebugLog.w(TAG) { "Join refused: ${e.message}" }
        return e.message
    }
    DebugLog.i(TAG) { "Joined ${found.base}: " + if (answer.enrolment != null) "paired" else "not paired (${answer.reason})" }
    val kept = prefs.enrolment
    when {
        // A new pairing: the one before it goes, with its NetBird membership.
        answer.enrolment != null -> {
            if (kept != null) removeRemote()
            // With the server's words about being reached from outside, for the Server screen at once.
            prefs.enrolment = answer.enrolment.copy(reach = RemoteAccess.info(found.base)?.reach.orEmpty())
        }
        // Not paired now: a pairing with another server goes; one with this server stays.
        kept != null && kept.home != found.base -> removeRemote()
    }
    prefs.teamDefaults = answer.defaults
    setup.start(answer.serverName.ifEmpty { ServerAddress.short(found.base) }, answer.enrolment != null, answer.reason)
    useServer(found)
    panels.show(Screen.SETUP)
    return null
}

/**
 * Menu › Setup: the first run after a join, and Menu › Settings › Run Setup Again. One page at a
 * time; each has Skip, and nothing in it is needed to use the map.
 */
class Setup(private val a: MainActivity) {
    private enum class Page { JOINED, NAME, PERMISSIONS, SWITCHES, OFFLINE }

    private var page = Page.JOINED
    private var server = ""
    private var paired = false
    private var reason = ""
    private var name = ""
    private var share = false
    private var ptt = false

    /** After a join: from the first page, with the server's defaults. `server`: its name, or its address. */
    fun start(server: String, paired: Boolean, reason: String) {
        this.server = server
        this.paired = paired
        this.reason = reason
        page = Page.JOINED
        name = a.prefs.shareName
        val d = a.prefs.teamDefaults
        share = d.sharing
        ptt = d.pushToTalk
    }

    /** Menu › Settings › Run Setup Again: from the name, with the server's defaults again. */
    fun again() {
        start(a.prefs.server?.let(ServerAddress::short).orEmpty(), a.enrolment() != null, "")
        page = Page.NAME
        a.panels.show(Screen.SETUP)
    }

    fun panel(add: (View) -> Unit) {
        when (page) {
            Page.JOINED -> joined(add)
            Page.NAME -> name(add)
            Page.PERMISSIONS -> permissions(add)
            Page.SWITCHES -> switches(add)
            Page.OFFLINE -> offline(add)
        }
    }

    private fun go(next: Page) {
        page = next
        // Notifications already allowed (or not asked on this Android): that page has nothing to do.
        if (page == Page.PERMISSIONS && !needsNotifications()) page = Page.SWITCHES
        a.panels.show(Screen.SETUP)
    }

    private fun next(add: (View) -> Unit, title: String = "Next", skip: Boolean = true, onSkip: (() -> Unit)? = null, onNext: () -> Unit) {
        val buttons = listOfNotNull(
            if (skip) a.button("Skip") { onSkip?.invoke() ?: go(Page.entries[page.ordinal + 1]) } else null,
            a.button(title, Kind.PRIMARY) { onNext() },
        )
        add(a.buttons(*buttons.toTypedArray(), top = 18))
    }

    private fun joined(add: (View) -> Unit) {
        add(a.label("Joined $server"))
        add(a.body(if (paired) "This device is paired. It connects to the server over the internet when you are away from the server's network."
            else "Connected on the server's network. " + reason.ifEmpty { "This device is not paired for remote access." }, muted = true, top = 4))
        add(a.body("A few settings follow. You can skip any of them and change them later.", muted = true, top = 12))
        next(add, skip = false) { go(Page.NAME) }
    }

    private fun name(add: (View) -> Unit) {
        add(a.label("Display Name"))
        add(a.body("Others see and hear you under this name: on the map, in messages, and on push-to-talk.", muted = true, top = 4))
        val warn = a.body("", top = 8).apply { setTextColor(a.color(R.color.warn)); visibility = View.GONE }
        val field = a.field("Display Name", name, max = ShareJson.MAX_NAME)
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val typed = ShareJson.name(s?.toString().orEmpty())
                val used = typed.isNotEmpty() && typed != a.prefs.shareName && a.nameInUse(typed)
                warn.text = "$typed is already used on this server."
                warn.visibility = if (used) View.VISIBLE else View.GONE
            }
        })
        add(field.apply { layoutParams = lp(top = a.dp(10)) })
        add(warn)
        next(add) {
            name = ShareJson.name(field.text.toString())
            go(Page.PERMISSIONS)
        }
    }

    private fun needsNotifications() = Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(a, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    private fun permissions(add: (View) -> Unit) {
        add(a.label("Notifications"))
        add(a.body("To tell you about new messages, and to show that sharing is on.", muted = true, top = 4))
        add(a.body("Android asks you next.", muted = true, top = 12))
        next(add, title = "Allow") { a.askNotifications { go(Page.SWITCHES) } }
    }

    private fun switches(add: (View) -> Unit) {
        add(a.label("Team"))
        add(a.check("Share My Location", "To show where you are, and to share it with your team. Android asks for your location.", share) { share = it })
        add(a.check("Push-to-Talk", "To talk on push-to-talk, only while you hold the button. Android asks for the microphone.", ptt) { ptt = it })
        add(a.body("You can change both later under Comms.", muted = true, top = 10))
        // Skip keeps sharing and push-to-talk as they are; the name chosen before is still used.
        next(add, onSkip = { done(false, false) }) { done(share, ptt) }
    }

    private fun done(share: Boolean, ptt: Boolean) {
        DebugLog.i(TAG) { "Setup: share $share, push-to-talk $ptt" }
        go(Page.OFFLINE)
        // Comms does the rest: the name, sharing and push-to-talk, and Android's questions for them.
        a.commsFirstRun(name.ifEmpty { a.prefs.shareName }, share, ptt, a.prefs.teamDefaults.voiceQuality)
    }

    private fun offline(add: (View) -> Unit) {
        add(a.label("Offline Maps"))
        add(a.body("Download the areas you need while connected to the server. Away from it, the map shows only your offline areas.", muted = true, top = 4))
        add(a.buttons(
            a.button("Done") { a.panels.show(Screen.NONE) },
            a.button("Download Area", Kind.PRIMARY) { a.startFraming() },
            top = 18,
        ))
    }
}
