package io.github.sentinel6systems.fieldmap.server

/**
 * Which of the server's styles the map shows. One the person chose is used as long as the server
 * has it. Otherwise the choice is automatic: fieldmap-server's Topo USGS in the light theme and
 * Topo USGS Dark in the dark one.
 */
object StyleChoice {
    /** fieldmap-server's styles for the screen, by day and by night. */
    const val DAY = "topo-usgs"
    const val NIGHT = "topo-usgs-dark"
    // What the day style was called on a fieldmap-server from before November 2026.
    private const val OLD_DAY = "topo-light"

    /** The style the person chose, when the server (still) has it; null: the choice is automatic. */
    fun chosen(all: List<MapStyle>, chosenId: String?): MapStyle? = all.firstOrNull { it.id == chosenId }

    /**
     * The style to show.
     * @param night the dark theme is on.
     * @param usable whether a style can be drawn now: the server is in reach, or an offline area has it.
     *   Automatic takes the other of its two styles rather than one that cannot be drawn.
     */
    fun pick(all: List<MapStyle>, chosenId: String?, night: Boolean, usable: (MapStyle) -> Boolean = { true }): MapStyle? {
        chosen(all, chosenId)?.let { return it }
        val wanted = (if (night) listOf(NIGHT, DAY) else listOf(DAY, NIGHT)) + OLD_DAY
        val have = wanted.mapNotNull { id -> all.firstOrNull { it.id == id } }
        return have.firstOrNull(usable) ?: have.firstOrNull() ?: all.firstOrNull()
    }
}
