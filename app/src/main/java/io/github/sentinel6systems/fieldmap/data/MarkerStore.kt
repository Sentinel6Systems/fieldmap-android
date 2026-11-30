package io.github.sentinel6systems.fieldmap.data

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/** The markers, kept in one drawings file in the app's own storage. */
class MarkerStore(private val file: File) {
    var markers: List<Marker> = emptyList()
        private set

    /**
     * The shared range cards' items (Marker.card), as ui/RangeCardUi.kt makes them from its cards: they
     * travel with the shared markers but are kept with the range cards, never among the markers here.
     */
    var cardItems: () -> List<Marker> = { emptyList() }

    /** The markers and the range cards' items: what the sharing merges and sends. */
    val all: List<Marker> get() = markers + cardItems()

    init {
        // Read after any write still under way (an activity made again just after an edit).
        val text = disk.submit<String?> { if (file.isFile) file.readText() else null }.get()
        markers = try {
            if (text != null) Drawings.fromGeoJson(text, Palette.DEFAULT, ::newId).markers.filter { it.card == null } else emptyList()
        } catch (e: Exception) {
            // An unreadable file is kept beside the new one, not written over.
            file.renameTo(File(file.parentFile, file.name + ".unreadable"))
            emptyList()
        }
    }

    fun newId(): String = java.lang.Long.toString(System.currentTimeMillis(), 36) + Random.nextInt(36 * 36 * 36).toString(36)

    fun get(id: String): Marker? = markers.firstOrNull { it.id == id }

    /** A marker or a range card's item: for the sharing, which sends both. Navigate's panels use `get`. */
    fun item(id: String): Marker? = get(id) ?: cardItems().firstOrNull { it.id == id }

    fun add(lat: Double, lon: Double, color: String): Marker {
        val m = Marker(newId(), lat, lon, Drawings.nextName(markers), color)
        markers = markers + m
        save()
        return m
    }

    /** A new arrow from a to b (lat to lon). */
    fun addArrow(a: Pair<Double, Double>, b: Pair<Double, Double>, color: String): Marker {
        val m = Marker(newId(), a.first, a.second, Drawings.nextName(markers, arrow = true), color, endLat = b.first, endLon = b.second)
        markers = markers + m
        save()
        return m
    }

    /** A new route through these points (lat to lon, at least two), with its Route Options, Avoid Areas group and Way. */
    fun addRoute(points: List<Pair<Double, Double>>, color: String, type: RouteType = RouteType.STRAIGHT,
                 options: List<String> = emptyList(), avoid: String = "", alternative: Int = 0): Marker {
        val route = PlannedRoute(points, type.mph, type, options, avoid, alternative)
        val m = Marker(newId(), 0.0, 0.0, Drawings.nextName(markers, route = true), color, route = route).withPoints(points)
        markers = markers + m
        save()
        return m
    }

    /** A finished recording, as a track (T1, T2, ...). */
    fun addTrack(track: RecordedTrack, color: String): Marker {
        val first = track.segments[0][0]
        val m = Marker(newId(), first.lat, first.lon, Drawings.nextName(markers, track = true), color, track = track)
        markers = markers + m
        save()
        return m
    }

    fun update(m: Marker) {
        markers = markers.map { if (it.id == m.id) m else it }
        save()
    }

    fun delete(id: String) {
        markers = markers.filterNot { it.id == id }
        save()
    }

    /** The whole list at once: what a round with the box left of it. */
    fun replaceAll(list: List<Marker>) {
        // A range card's item never becomes a marker (MainActivity.sharedMarkers gives them to the range cards).
        val plain = list.filter { it.card == null }
        if (plain == markers) return
        markers = plain
        save()
    }

    /** Adds the markers of a loaded file, leaving out the ones already here. Returns how many were added. */
    fun addAll(loaded: List<Marker>): Int {
        val have = markers.map { listOf(it.lat, it.lon, it.label, it.endLat, it.endLon, it.route, it.track) }.toMutableSet()
        val ids = markers.map { it.id }.toMutableSet()
        val fresh = ArrayList<Marker>()
        // A range card's item in a file is not a marker.
        for (m in loaded.filter { it.card == null }) {
            if (!have.add(listOf(m.lat, m.lon, m.label, m.endLat, m.endLon, m.route, m.track))) continue
            // What comes from a file is this phone's own until the person shares it.
            val own = m.copy(shared = false, updated = "", by = "")
            fresh += if (ids.add(own.id)) own else own.copy(id = newId().also { ids.add(it) })
        }
        markers = markers + fresh
        save()
        return fresh.size
    }

    /** The markers as a file for the print tool and other software; `line`: a route's line as it is drawn. */
    fun toGeoJson(line: (Marker) -> List<Pair<Double, Double>>? = { null }): String = Drawings.toGeoJson(markers, line = line)

    /** The list still to be written; null when the file has the latest. */
    private val unsaved = AtomicReference<List<Marker>?>(null)

    /** Writes the file off the main thread; of edits in quick succession only the last is written. */
    private fun save() {
        unsaved.set(markers)
        disk.execute {
            val list = unsaved.getAndSet(null) ?: return@execute
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(Drawings.toGeoJson(list, sharing = true))
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            } catch (e: Exception) { /* the next edit writes it again */ }
        }
    }

    private companion object {
        /** One writer for the markers file, whichever store asks (an activity made again). */
        val disk = Executors.newSingleThreadExecutor()
    }
}
