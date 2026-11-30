package io.github.sentinel6systems.fieldmap.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.sentinel6systems.fieldmap.geo.TrackKeeper
import io.github.sentinel6systems.fieldmap.geo.TrackPoint
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * The track being recorded (Navigate › Markers › Track Recording): Start, Pause, Resume, Stop. The positions
 * come from the background service (share/ShareService.kt), on the screen or not; which become
 * points is TrackKeeper's choice. Kept in a file at every new point, so a recording survives the
 * app being closed by Android; Stop makes it a track in the Markers list.
 *
 * The file is a log, one line a step, written off the main thread: a new point adds one line, so it
 * costs the same at the tenth point and at the ten-thousandth. Its first line is the start
 * ({"started", "interval"}); then ["p", lat, lon, alt, time, acc, still] a new point, ["s", still]
 * the last point's stop grown, ["pause"], ["resume"] and ["interval", seconds].
 */
object Recording {
    enum class State { OFF, ON, PAUSED }

    var state = State.OFF
        private set
    /** Seconds between points (one of INTERVALS). */
    var interval = 30
        private set
    /** When it was started (ms since 1970). */
    var started = 0L
        private set
    private val done = ArrayList<List<TrackPoint>>()     // segments before the last Pause
    private var keeper = TrackKeeper(interval)
    private var file: File? = null
    private val main = Handler(Looper.getMainLooper())
    /** Writes the file, in order. */
    private val disk = Executors.newSingleThreadExecutor()

    /** The app's screen: the line, the panel, the top bar. */
    var onChange: () -> Unit = {}
    /** The background service: positions are asked for while it is on. */
    var onState: () -> Unit = {}

    val INTERVALS = listOf(15, 30, 60, 300)

    /** The segments so far, the one being recorded last. */
    val segments: List<List<TrackPoint>> get() = done + listOf(keeper.points.toList())

    /** The segments before the last Pause, without a copy (for the map). */
    val earlier: List<List<TrackPoint>> get() = done

    /** The points of the segment being recorded, without a copy (for the map, on the main thread). */
    val current: List<TrackPoint> get() = keeper.points

    fun init(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "recording.log")
        load()
    }

    fun start(seconds: Int) {
        if (state != State.OFF) return
        interval = seconds
        started = System.currentTimeMillis()
        done.clear()
        keeper = TrackKeeper(interval)
        state = State.ON
        rewrite(header())
        changed(service = true)
    }

    fun pause() {
        if (state != State.ON) return
        logged(keeper.points.size, keeper.points.lastOrNull(), keeper.flush())
        state = State.PAUSED
        append("[\"pause\"]")
        changed(service = true)
    }

    fun resume() {
        if (state != State.PAUSED) return
        // A new segment: the line has a gap where the recording was paused.
        if (keeper.points.isNotEmpty()) done += keeper.points.toList()
        keeper = TrackKeeper(interval)
        state = State.ON
        append("[\"resume\"]")
        changed(service = true)
    }

    /** Another interval, from now on. */
    fun interval(seconds: Int) {
        interval = seconds
        keeper.interval = seconds
        if (state != State.OFF) append("[\"interval\",$seconds]")
        changed(service = true)
    }

    /** Ends the recording. The track: segments of at least two points; null when nothing was recorded. */
    fun stop(): RecordedTrack? {
        if (state == State.OFF) return null
        keeper.flush()
        val segments = segments.filter { it.size >= 2 }.map { s -> s.map { it.copy(acc = null) } }
        state = State.OFF
        done.clear()
        keeper = TrackKeeper(interval)
        rewrite(null)
        changed(service = true)
        return if (segments.isEmpty()) null else RecordedTrack(segments)
    }

    /** A position from the service (on the main thread); `speed` m/s when known. */
    fun take(p: TrackPoint, speed: Double?) {
        if (state != State.ON) return
        val size = keeper.points.size
        val last = keeper.points.lastOrNull()
        if (keeper.take(p, speed)) {
            logged(size, last, true)
            changed(service = false)
        }
    }

    private fun changed(service: Boolean) {
        main.post {
            if (service) onState()
            onChange()
        }
    }

    /* ---------- the file ---------- */

    /** What the keeper changed since it had `size` points, the last `last`: the lines for it. */
    private fun logged(size: Int, last: TrackPoint?, changed: Boolean) {
        if (!changed) return
        val points = keeper.points
        val lines = StringBuilder()
        if (size > 0 && points[size - 1] != last) lines.append("[\"s\",").append(points[size - 1].still).append("]\n")
        for (i in size until points.size) lines.append(point(points[i])).append('\n')
        if (lines.isNotEmpty()) append(lines.toString().trimEnd('\n'))
    }

    private fun header() = JSONObject().put("started", started).put("interval", interval).toString()

    private fun point(p: TrackPoint) = JSONArray().put("p").put(p.lat).put(p.lon).put(p.alt ?: JSONObject.NULL).put(p.time)
        .put(p.acc ?: JSONObject.NULL).put(p.still).toString()

    /** Adds lines to the file. */
    private fun append(lines: String) {
        val f = file ?: return
        disk.execute { try { f.appendText(lines + "\n") } catch (e: Exception) { /* the next point is added anyway */ } }
    }

    /** The file afresh with these lines (Start), or gone (null: Stop). */
    private fun rewrite(lines: String?) {
        val f = file ?: return
        disk.execute {
            try {
                if (lines == null) { f.delete(); return@execute }
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(lines + "\n")
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            } catch (e: Exception) { /* the next point tries again */ }
        }
    }

    private fun load() {
        val lines = try { file!!.readLines() } catch (e: Exception) { return }
        val head = try { JSONObject(lines.firstOrNull() ?: return) } catch (e: Exception) { return }
        started = head.optLong("started")
        interval = head.optInt("interval", 30).takeIf { it in INTERVALS } ?: 30
        state = State.ON
        keeper = TrackKeeper(interval)
        for (line in lines.drop(1)) {
            // A line cut short by the app being ended while it was written: the ones before it stand.
            val a = try { JSONArray(line) } catch (e: Exception) { continue }
            when (a.optString(0)) {
                "p" -> keeper.points += TrackPoint(a.optDouble(1), a.optDouble(2), if (a.isNull(3)) null else a.optDouble(3), a.optLong(4),
                    if (a.isNull(5)) null else a.optDouble(5), a.optInt(6))
                "s" -> keeper.points.lastOrNull()?.let { keeper.points[keeper.points.lastIndex] = it.copy(still = a.optInt(1)) }
                "pause" -> state = State.PAUSED
                "resume" -> {
                    if (keeper.points.isNotEmpty()) done += keeper.points.toList()
                    keeper = TrackKeeper(interval)
                    state = State.ON
                }
                "interval" -> a.optInt(1).takeIf { it in INTERVALS }?.let { interval = it; keeper.interval = it }
            }
        }
    }
}
