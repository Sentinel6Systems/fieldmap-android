package io.github.sentinel6systems.fieldmap.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import androidx.lifecycle.lifecycleScope
import io.github.sentinel6systems.fieldmap.ballistics.Geodesy
import io.github.sentinel6systems.fieldmap.ballistics.Terrain
import io.github.sentinel6systems.fieldmap.ballistics.Viewshed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.rasterFadeDuration
import org.maplibre.android.style.layers.PropertyFactory.rasterResampling
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.math.max

/**
 * Menu › Viewshed: what can be seen from a point, coloured on the map. The tool of the map in the
 * browser (fieldmap-server's Terrain › Viewshed), worked out on the phone from the same elevation
 * tiles: those of the offline areas where there is no connection. The result stays on the map,
 * also in Navigate and the Range Card, until Clear.
 */
class ViewshedUi(private val a: MainActivity) {
    private val elevation get() = a.ballistics.shot.elevation

    /** The observer: where the view is from; null: not chosen yet. */
    private var point: Pair<Double, Double>? = null
    // Heights above the ground, m. An eye standing; the ground itself.
    private var observer = if (a.imperial) 6 * FOOT else 2.0
    private var target = 0.0
    private var radius = if (a.imperial) 1 * MILE else 2000.0

    /** What is on the map now, and what the panel says under the button. */
    private var picture: Viewshed.Picture? = null
    private var shownFor: Pair<Double, Double>? = null
    private var shownRadius = 0.0
    private var status = ""
    private var busy = false
    private var job: Job? = null

    val open get() = a.panels.screen == Screen.VIEWSHED

    /* ---------- what happens ---------- */

    /** A tap on the map while the panel is open: the observer is there. */
    fun tapped(at: LatLng) = place(at.latitude to at.longitude)

    private fun place(p: Pair<Double, Double>) {
        point = p
        if (picture != null) run() else { draw(); a.panels.rebuild(Screen.VIEWSHED) }
    }

    /** A height or the radius changed: a viewshed that is shown is worked out again. */
    private fun changed() {
        if (picture != null && point != null) run() else a.panels.rebuild(Screen.VIEWSHED)
    }

    private fun clear() {
        job?.cancel()
        busy = false
        picture = null
        shownFor = null
        status = ""
        draw()
        a.panels.rebuild(Screen.VIEWSHED)
    }

    private fun say(text: String) {
        status = text
        a.panels.rebuild(Screen.VIEWSHED)
    }

    private fun run() {
        val from = point ?: return
        val base = a.prefs.server ?: return say("No server set: the elevation data comes from the server, or from an offline area.")
        job?.cancel()
        busy = true
        say("Getting the elevation data…")
        val obs = observer; val tgt = target; val r = radius
        job = a.lifecycleScope.launch {
            val source = elevation.source(base)
            if (source == null) { busy = false; return@launch say("The server has no elevation data.") }
            // As fine as the data, and never more than about a thousand cells across: a phone's worth of work.
            val res = max(Terrain.pixelMeters(from.first, source.maxZoom), r / MAX_CELLS)
            val grid = Viewshed.Grid(from.first, from.second, r, res)
            val zoom = Viewshed.zoomFor(from.first, res, source.minZoom, source.maxZoom)
            val sampler = elevation.samplerOver(base, source, zoom, grid.bounds)
            val result = withContext(Dispatchers.Default) {
                val heights = Viewshed.heights(grid, sampler)
                if (heights[grid.c * grid.n + grid.c].isNaN()) null
                else Viewshed.compute(grid, heights, obs, tgt).let { cells -> Viewshed.picture(grid, cells) to Viewshed.share(cells) }
            }
            busy = false
            if (result == null) {
                picture = null
                shownFor = null
                draw()
                return@launch say("No elevation data at this point: it is outside the server's regions, or not downloaded for use without a connection.")
            }
            val (pic, share) = result
            picture = pic
            shownFor = from
            shownRadius = r
            draw()
            val seen = if (share.cells == 0) 0 else Math.round(100.0 * share.ground / share.cells).toInt()
            val more = if (tgt > 0 && share.cells > 0) ", a target on another ${Math.round(100.0 * share.target / share.cells)} %" else ""
            say("Ground seen on $seen % of the circle$more. Grid ${a.heightText(res)} · ${source.name}.")
        }
    }

    /* ---------- on the map ---------- */

    private var style: Style? = null

    /** Under everything else of the app: the colours lie on the map, the markers and the range card on them. */
    fun addLayers(st: Style, add: (Layer) -> Unit) {
        style = st
        st.addSource(ImageSource(IMAGE, quad(picture), bitmap(picture)))
        add(RasterLayer("fm-viewshed", IMAGE).withProperties(rasterFadeDuration(0f), rasterResampling(Property.RASTER_RESAMPLING_NEAREST)))
        st.addSource(GeoJsonSource(SOURCE, features()))
        add(LineLayer("fm-viewshed-ring-halo", SOURCE).withProperties(lineColor(Color.WHITE), lineWidth(3.5f)).withFilter(Expression.eq(Expression.geometryType(), Expression.literal("LineString"))))
        add(LineLayer("fm-viewshed-ring", SOURCE).withProperties(lineColor(GROUND_LINE), lineWidth(1.6f), lineDasharray(arrayOf(3f, 2f)))
            .withFilter(Expression.eq(Expression.geometryType(), Expression.literal("LineString"))))
    }

    /** The observer's mark, above the markers: added after them. */
    fun addPoint(add: (Layer) -> Unit) {
        add(CircleLayer("fm-viewshed-point", SOURCE).withProperties(circleRadius(6f), circleColor(GROUND_LINE), circleStrokeColor(Color.WHITE), circleStrokeWidth(2f))
            .withFilter(Expression.eq(Expression.geometryType(), Expression.literal("Point"))))
    }

    private fun draw() {
        val st = style ?: return
        st.getSourceAs<ImageSource>(IMAGE)?.apply { setImage(bitmap(picture)); setCoordinates(quad(picture)) }
        st.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(features())
    }

    /** The observer, while the panel is open or a viewshed is shown, and the circle that was worked out. */
    private fun features(): FeatureCollection {
        val out = ArrayList<Feature>()
        val from = shownFor
        if (from != null && picture != null) out += Feature.fromGeometry(LineString.fromLngLats((0..120).map { i ->
            Geodesy.direct(from.first, from.second, i * 3.0, shownRadius).let { Point.fromLngLat(it.second, it.first) }
        }))
        (if (open) point else from)?.let { out += Feature.fromGeometry(Point.fromLngLat(it.second, it.first)) }
        return FeatureCollection.fromFeatures(out)
    }

    /** The panel opened or closed: the observer's mark comes and goes with it when nothing is shown. */
    fun screenChanged() = draw()

    private fun quad(p: Viewshed.Picture?): LatLngQuad =
        if (p == null) LatLngQuad(LatLng(0.001, 0.0), LatLng(0.001, 0.001), LatLng(0.0, 0.001), LatLng(0.0, 0.0))
        else LatLngQuad(LatLng(p.north, p.west), LatLng(p.north, p.east), LatLng(p.south, p.east), LatLng(p.south, p.west))

    /** The answers in the colours of the map in the browser: purple where the ground is seen, orange where only a target is. */
    private fun bitmap(p: Viewshed.Picture?): Bitmap {
        if (p == null) return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val colors = IntArray(p.width * p.height) { when (p.cells[it]) { Viewshed.GROUND -> GROUND; Viewshed.TARGET -> TARGET; else -> 0 } }
        return Bitmap.createBitmap(colors, p.width, p.height, Bitmap.Config.ARGB_8888)
    }

    /* ---------- the panel ---------- */

    fun panel(add: (View) -> Unit) {
        val from = point
        add(a.body(if (from == null) "Tap the map where the observer is." else "From ${a.coords(from.first, from.second)}. Tap the map to move it.", top = 8)
            .apply { if (from == null) { setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 19f); typeface = android.graphics.Typeface.DEFAULT_BOLD } })
        val fix = a.fix()
        val card = a.rangeCard.store.card
        add(a.buttons(*listOfNotNull(
            a.button("My Location") { fix?.let { place(it.lat to it.lon) } }.apply { enable(fix != null) },
            if (card.locked) a.button("Observation Position") { place(card.lockLat!! to card.lockLon!!) } else null,
        ).toTypedArray(), top = 8))

        fun choice(title: String, now: Double, options: List<Pair<String, Double>>, pick: (Double) -> Unit) {
            add(a.label(title))
            add(a.buttons(*options.map { (name, v) -> a.button(name) { pick(v); changed() }.apply { isSelected = kotlin.math.abs(v - now) < 0.01; setPadding(0, 0, 0, 0) } }.toTypedArray(), top = 4))
        }
        choice("Observer Height (above ground)", observer,
            if (a.imperial) listOf("1 ft" to 1 * FOOT, "3 ft" to 3 * FOOT, "6 ft" to 6 * FOOT, "20 ft" to 20 * FOOT) else listOf("0.3 m" to 0.3, "1 m" to 1.0, "2 m" to 2.0, "6 m" to 6.0)) { observer = it }
        choice("Target Height (above ground)", target,
            if (a.imperial) listOf("Ground" to 0.0, "3 ft" to 3 * FOOT, "6 ft" to 6 * FOOT, "10 ft" to 10 * FOOT) else listOf("Ground" to 0.0, "1 m" to 1.0, "2 m" to 2.0, "3 m" to 3.0)) { target = it }
        choice("Radius", radius,
            if (a.imperial) listOf("½ mi" to 0.5 * MILE, "1 mi" to 1 * MILE, "3 mi" to 3 * MILE, "6 mi" to 6 * MILE) else listOf("1 km" to 1000.0, "2 km" to 2000.0, "5 km" to 5000.0, "10 km" to 10000.0)) { radius = it }

        add(a.buttons(
            a.button(if (picture == null) "Show Viewshed" else "Update", Kind.PRIMARY) { run() }.apply { enable(from != null && !busy) },
            a.button("Clear") { clear() }.apply { enable(picture != null || busy) },
            top = 14,
        ))
        if (status.isNotEmpty()) add(a.body(status, muted = true, top = 8))
        if (picture != null) {
            add(a.row("Ground seen", null, dot = GROUND or OPAQUE, icon = null))
            if (target > 0) add(a.row("Target seen, ground hidden", String.format(Locale.US, "A target %s tall", a.heightText(target)), dot = TARGET or OPAQUE, icon = null))
            add(a.body("Not seen: no color. The viewshed stays on the map, also in Navigate and the Range Card, until Clear.", muted = true, top = 6))
        }
        add(a.body("Worked out on the phone from the server's elevation data; without a connection, where an offline area was downloaded. " +
            "The default data is a 30 m surface model that includes treetops and roofs: it shows what the ground allows, not what vegetation hides.", muted = true, top = 12))
    }

    companion object {
        private const val IMAGE = "fm-viewshed-image"
        private const val SOURCE = "fm-viewshed"
        private const val FOOT = 0.3048
        private const val MILE = 1609.344
        /** The grid is never more than twice this many cells across. */
        private const val MAX_CELLS = 500.0
        // The server's colours: rgba(150, 20, 190, 115) and rgba(255, 140, 0, 120).
        private val GROUND = Color.argb(115, 150, 20, 190)
        private val TARGET = Color.argb(120, 255, 140, 0)
        private const val OPAQUE = 0xFF000000.toInt()
        private const val GROUND_LINE = "#9614be"
    }
}
