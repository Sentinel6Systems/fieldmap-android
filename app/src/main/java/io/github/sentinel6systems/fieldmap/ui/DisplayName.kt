package io.github.sentinel6systems.fieldmap.ui

import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import io.github.sentinel6systems.fieldmap.mesh.MeshRadio
import io.github.sentinel6systems.fieldmap.mesh.RadioSetup
import io.github.sentinel6systems.fieldmap.share.ShareJson
import io.github.sentinel6systems.fieldmap.voice.Voice

// This device's one name in all of Comms: location sharing (Team), messages, push-to-talk, and the mesh
// radio (its long name; its short name is made from it). It is set at the top of every Comms page.

/** The Display Name row at the top of a Comms page: a tap changes it. */
internal fun MainActivity.displayNameRow(add: (View) -> Unit) {
    val name = prefs.shareName
    add(row("Display Name", name.ifEmpty { "Not set. Tap to set the name others see and hear you under." }) { editDisplayName() }
        .apply { layoutParams = lp(top = dp(6)) })
}

private fun MainActivity.editDisplayName() {
    val field = field("Display Name", prefs.shareName, max = ShareJson.MAX_NAME)
    val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) }
    lateinit var dialog: AlertDialog
    field.setOnEditorActionListener { _, _, _ -> setDisplayName(field.text.toString()); dialog.dismiss(); true }
    dialog = AlertDialog.Builder(this)
        .setTitle("Display Name")
        .setMessage(if (MeshRadio.enabled) "Others see and hear you under this name: on the map, in messages, on push-to-talk, and on the mesh radio " +
            "(its short name: ${RadioSetup.shortName(prefs.shareName.ifEmpty { "Fieldmap" })} for this name)."
            else "Others see and hear you under this name: on the map, in messages, and on push-to-talk.")
        .setView(box)
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Save") { _, _ -> setDisplayName(field.text.toString()) }
        .show()
}

/** A new name: everything in Comms uses it from now on. */
internal fun MainActivity.setDisplayName(typed: String) {
    val name = ShareJson.name(typed)
    if (name.isEmpty() || name == prefs.shareName) return
    prefs.shareName = name
    // The mesh radio gets the new name as its owner; push-to-talk says it to the server again.
    MeshRadio.nameChanged()
    Voice.nameChanged()
    panels.hideKeyboard()
    panels.rebuild(panels.screen)
}
