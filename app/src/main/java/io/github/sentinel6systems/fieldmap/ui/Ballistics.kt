package io.github.sentinel6systems.fieldmap.ui

import android.view.View

// Menu > Ballistics: the ballistic calculator's panels. Shown only when Settings > Ballistics is on.
// The calculator itself is in the ballistics package, with no Android code in it.

/** The detail line of the Menu's Ballistics row. */
internal fun MainActivity.ballisticsSummary(): String = "No rifle set up"

/** The Ballistics panel: the calculator's screens. Each row opens its panel as it is built. */
internal fun MainActivity.ballisticsMenu(add: (View) -> Unit) {
    for (title in listOf("Shoot", "Rifles", "Loads", "Zero", "Range Card", "Reticle", "Reticle Packs")) {
        add(row(title, "Not built yet", icon = null).apply { alpha = 0.55f })
    }
    add(body("The calculator is being built. Settings > Ballistics turns this menu off again.", muted = true, top = 12))
}
