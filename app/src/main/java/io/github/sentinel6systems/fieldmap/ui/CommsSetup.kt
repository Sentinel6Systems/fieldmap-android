package io.github.sentinel6systems.fieldmap.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import io.github.sentinel6systems.fieldmap.voice.Voice
import io.github.sentinel6systems.fieldmap.voice.VoiceQuality

// The Comms part of the first-run setup after joining a server (Menu's setup pages call these):
// the Display Name, Share My Location and Push-to-Talk, each permission asked only for what is
// switched on, and the server's team default for Voice Quality.

/**
 * Sets up Comms as the person chose on the setup pages. `share`: location sharing starts (asking
 * for the location); `ptt`: push-to-talk is switched on (asking for the microphone). `quality`: the
 * team's Voice Quality (the join answer's "voiceQuality", read with VoiceQuality.of), applied once;
 * null leaves it as it is. The permissions of both are asked together, in one go. Safe to call again (Run Setup Again).
 */
internal fun MainActivity.commsFirstRun(name: String, share: Boolean, ptt: Boolean, quality: VoiceQuality?) {
    setDisplayName(name)
    quality?.let { Voice.quality = it }
    // Sharing needs a name: without one it stays off, and its permission is not asked for.
    val named = prefs.shareName.isNotEmpty()
    if (share && !named) notice("Location sharing is off: set a Display Name under Comms first.")
    val wanted = buildList {
        if (share && named && !mayLocate()) {
            add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (ptt && Voice.canTalk() && !has(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
    }
    val go = {
        // Location refused just now: sharing stays off, and is not asked for a second time.
        if (share && named && mayLocate() && !sharing.on) startSharing(prefs.shareName)
        if (ptt && !Voice.on) Voice.on = true
        panels.refresh()
    }
    if (wanted.isEmpty()) return go()
    // Asked in one go and only then started, so that two requests do not cross: sharing then finds its permission.
    lateinit var ask: androidx.activity.result.ActivityResultLauncher<Array<String>>
    ask = activityResultRegistry.register("comms-setup", ActivityResultContracts.RequestMultiplePermissions()) {
        ask.unregister()
        go()
    }
    ask.launch(wanted.toTypedArray())
}

/** A soft warning for the setup page: another device this one knows (Team, Push-to-Talk) has the same name. */
internal fun MainActivity.displayNameInUse(name: String): String? {
    val n = name.trim()
    if (n.isEmpty()) return null
    val known = sharing.others().map { it.name } + Voice.people.filter { it.uid != prefs.uid }.map { it.name }
    return if (known.any { it.trim().equals(n, ignoreCase = true) }) "$n is already used on this server." else null
}

private fun MainActivity.has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
