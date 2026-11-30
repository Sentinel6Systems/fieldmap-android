package io.github.sentinel6systems.fieldmap.share

import io.github.sentinel6systems.fieldmap.data.Drawings
import io.github.sentinel6systems.fieldmap.data.Marker
import io.github.sentinel6systems.fieldmap.data.Palette
import io.github.sentinel6systems.fieldmap.ui.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The shared markers changed here, sent from the background service (ShareService's poll) while the
 * app is out of view: a marker made with no connection reaches the server once there is one, the
 * app open or not. Markers and deletions only, the markers as the markers file has them. A shape, a
 * range card's item, or a marker the server refuses waits for the app (ui/Sharing.kt), which knows
 * them and says why.
 */
object PendingMarkers {
    /** Sends what waits to `to` (the sharing base). */
    suspend fun push(to: String, prefs: Prefs, file: File) {
        if (prefs.pending.empty) return
        var markers = read(file)
        for (id in prefs.pending.put) {
            val m = markers[id]?.takeIf { it.shared } ?: continue
            val r = ShareClient.put(to + "markers/" + id, ShareJson.marker(m))
            when (r.code) {
                200 -> {
                    // Changed again while it travelled: the newer one goes the next time.
                    markers = read(file)
                    if (markers[id]?.updated == m.updated) prefs.pending = prefs.pending.let { it.copy(put = it.put - id) }
                }
                400, 413, 507 -> continue
                else -> return
            }
        }
        for (id in prefs.pending.deleted.keys) {
            val r = ShareClient.delete(to + "markers/" + id)
            when (r.code) {
                200, 204, 400, 404 -> prefs.pending = prefs.pending.let { it.copy(deleted = it.deleted - id) }     // gone, or never there
                else -> return
            }
        }
    }

    private suspend fun read(file: File): Map<String, Marker> = withContext(Dispatchers.IO) {
        try {
            if (file.isFile) Drawings.fromGeoJson(file.readText(), Palette.DEFAULT) { "" }.markers.filter { it.card == null }.associateBy { it.id } else emptyMap()
        } catch (e: Exception) { emptyMap() }
    }
}
