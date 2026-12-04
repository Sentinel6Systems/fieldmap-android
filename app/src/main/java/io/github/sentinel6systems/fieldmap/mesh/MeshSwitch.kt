package io.github.sentinel6systems.fieldmap.mesh

/**
 * The mesh radio is optional: the server's administrator switches it on (Admin › Services), and
 * the app shows it only then. What a change of that asks of the radio; nothing here talks to
 * Android, so it is covered by unit tests.
 */
object MeshSwitch {
    /** Until a server said it is on: a device that never reached one has no mesh radio. */
    const val DEFAULT = false

    enum class Change {
        /** Nothing to do. */
        NONE,
        /** Shown again, and connected to the paired radio as before (its pairing and channel were kept). */
        ON,
        /** Hidden: the radio is let go and the mesh is neither sent to nor listened to; the pairing and channel stay. */
        OFF,
    }

    /** From `was` to what the server said (`now`; null when it could not be asked, which changes nothing). */
    fun change(was: Boolean, now: Boolean?): Change = when {
        now == null || now == was -> Change.NONE
        now -> Change.ON
        else -> Change.OFF
    }
}
