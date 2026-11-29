package io.github.sentinel6systems.fieldmap.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.ballistics.Format
import io.github.sentinel6systems.fieldmap.ballistics.Geodesy
import io.github.sentinel6systems.fieldmap.ballistics.Magnetic
import io.github.sentinel6systems.fieldmap.ballistics.Terrain
import io.github.sentinel6systems.fieldmap.ballistics.Units
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The shot on the map: the shooter (the GPS position unless set by hand), the target, the line between
 * them, and what the server's elevation data says about it: heights, distance, angle, bearing, and
 * whether the line of sight is clear.
 */
class ShotMap(private val a: MainActivity) {
    /** Heights in meters above sea level; the profile's ground every `step` meters from shooter to target. */
    class Result(
        val shooterLat: Double, val shooterLon: Double, val targetLat: Double, val targetLon: Double,
        val shooterGround: Double?, val targetGround: Double?,
        val geometry: Terrain.Geometry, val sight: Terrain.Sight?, val ground: DoubleArray?, val step: Double,
        val source: Elevation.Source?, val declination: Double, val model: String, val note: String?,
    )

    val elevation = Elevation(a)
    /** Set by hand (Add menu > Shooter); null follows the GPS. */
    var shooter: Pair<Double, Double>? = null
    var target: Pair<Double, Double>? = null
    // Heights above the ground for the line of sight: the eye of someone lying behind a rifle, and an aim point low on a target.
    val shooterAbove = 1 * Units.FOOT
    val targetAbove = 2 * Units.FOOT
    var result: Result? = null
        private set
    var busy = false
        private set
    private var job: Job? = null
    /** Called when a result is in (or failed): the panel draws itself again. */
    var onChange: () -> Unit = {}

    /** The shooter's position now: the one set by hand, else the GPS. */
    fun shooterNow(): Pair<Double, Double>? = shooter ?: a.fix()?.let { it.lat to it.lon }

    fun clear() { target = null; shooter = null; result = null; job?.cancel(); busy = false; draw(); onChange() }

    /** Works the shot out again, in the background. */
    fun update() {
        val from = shooterNow()
        val to = target
        job?.cancel()
        if (from == null || to == null) { result = null; busy = false; draw(); onChange(); return }
        busy = true
        draw()
        onChange()
        job = a.lifecycleScope.launch {
            result = compute(from, to)
            busy = false
            draw()
            onChange()
        }
    }

    /** From one place to another: distance, bearing, and with the elevation data the heights, the angle and the line of sight. */
    suspend fun compute(from: Pair<Double, Double>, to: Pair<Double, Double>): Result {
        val base = a.prefs.server
        val model: Magnetic = elevation.magnetic(base)
        val decl = model.declination(from.first, from.second, 0.0, Magnetic.year(LocalDate.now()))
        val flat = Terrain.geometry(from.first, from.second, shooterAbove, to.first, to.second, targetAbove)
        fun noHeights(note: String) = Result(from.first, from.second, to.first, to.second, null, null, flat, null, null, 0.0, null, decl, model.name, note)
        if (flat.horizontal > MAX_DISTANCE) return noHeights("Farther than ${Format(a.ballistics.store.settings.metric).distance(MAX_DISTANCE)}: no terrain check.")
        if (base == null) return noHeights("No server: heights unknown. The shot angle assumes level ground.")
        val source = elevation.source(base) ?: return noHeights("The server has no elevation data: heights unknown. The shot angle assumes level ground.")
        val step = max(MIN_STEP, Terrain.pixelMeters(from.first, source.maxZoom))
        return withContext(Dispatchers.Default) {
            val (pts, each) = Terrain.profilePoints(from.first, from.second, to.first, to.second, step)
            val sampler = elevation.sampler(base, source, pts)
            val ground = DoubleArray(pts.size) { sampler.height(pts[it].first, pts[it].second) }
            val g0 = ground.first(); val g1 = ground.last()
            if (g0.isNaN() || g1.isNaN()) return@withContext noHeights("No elevation data here on the server (outside its regions, or not downloaded).")
            val geometry = Terrain.geometry(from.first, from.second, g0 + shooterAbove, to.first, to.second, g1 + targetAbove)
            val sight = Terrain.sight(ground, each, shooterAbove, targetAbove)
            Result(from.first, from.second, to.first, to.second, g0, g1, geometry, sight, ground, each, source, decl, model.name, null)
        }
    }

    /**
     * Target from Bearing: a compass bearing and a rangefinder's line-of-sight distance from the shooter.
     * The horizontal distance comes from the terrain: two rounds of placing the point and measuring the height.
     */
    fun targetFrom(bearingDeg: Double, magnetic: Boolean, lineOfSight: Double) {
        val from = shooterNow() ?: return
        a.lifecycleScope.launch {
            val decl = elevation.magnetic(a.prefs.server).declination(from.first, from.second, 0.0, Magnetic.year(LocalDate.now()))
            val bearing = if (magnetic) bearingDeg + decl else bearingDeg
            var horizontal = lineOfSight
            repeat(2) {
                target = Geodesy.direct(from.first, from.second, bearing, horizontal)
                val r = compute(from, target!!)
                val rise = r.geometry.lineOfSight.let { los -> sqrt(maxOf(0.0, los * los - r.geometry.horizontal * r.geometry.horizontal)) }
                horizontal = sqrt(maxOf(1.0, lineOfSight * lineOfSight - rise * rise))
            }
            target = Geodesy.direct(from.first, from.second, bearing, horizontal)
            update()
        }
    }

    /* ---------- on the map ---------- */

    fun addLayers(st: Style, add: (Layer) -> Unit) {
        st.addSource(GeoJsonSource(SOURCE, features()))
        val line = Expression.eq(Expression.get("part"), Expression.literal("line"))
        fun part(p: String) = Expression.eq(Expression.get("part"), Expression.literal(p))
        add(LineLayer("fm-shot-halo", SOURCE).withProperties(lineColor(Color.WHITE), lineWidth(6f), lineCap(Property.LINE_CAP_ROUND)).withFilter(line))
        add(LineLayer("fm-shot-line", SOURCE).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineDasharray(arrayOf(2f, 1.2f))).withFilter(line))
        add(CircleLayer("fm-shot-ends", SOURCE).withProperties(circleRadius(8f), circleColor(Expression.get("color")), circleStrokeColor(Color.WHITE),
            circleStrokeWidth(3f)).withFilter(Expression.any(part("shooter"), part("target"))))
        add(CircleLayer("fm-shot-block", SOURCE).withProperties(circleRadius(6f), circleColor(Color.WHITE), circleStrokeColor("#9a2a1c"),
            circleStrokeWidth(3f)).withFilter(part("block")))
    }

    fun draw() { a.map?.style?.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(features()) }

    private fun features(): FeatureCollection {
        val from = shooterNow(); val to = target
        val out = ArrayList<Feature>()
        fun pt(lat: Double, lon: Double, part: String, color: String) = Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply {
            addStringProperty("part", part); addStringProperty("color", color)
        }
        val blocked = result?.sight?.clear == false
        if (from != null && to != null) {
            out += Feature.fromGeometry(LineString.fromLngLats(listOf(Point.fromLngLat(from.second, from.first), Point.fromLngLat(to.second, to.first)))).apply {
                addStringProperty("part", "line"); addStringProperty("color", if (blocked) "#9a2a1c" else "#4f6b1f")
            }
        }
        if (from != null && shooter != null) out += pt(from.first, from.second, "shooter", "#1f5fbf")
        if (to != null) out += pt(to.first, to.second, "target", "#9a2a1c")
        result?.let { r ->
            val s = r.sight
            if (s != null && !s.clear && s.worstIndex > 0) {
                val (lat, lon) = Geodesy.direct(r.shooterLat, r.shooterLon, r.geometry.bearing, s.worstIndex * r.step)
                out += pt(lat, lon, "block", "#9a2a1c")
            }
        }
        return FeatureCollection.fromFeatures(out)
    }

    /** The terrain between shooter and target, the Earth's curve included, with the line of sight over it. */
    class ProfileView(context: Context, private val r: Result, private val above: Pair<Double, Double>) : View(context) {
        private val fill = Paint().apply { color = context.color(R.color.panel2) }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2).toFloat(); color = context.color(R.color.muted) }
        private val sight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = context.dp(2).toFloat()
            color = context.color(if (r.sight?.clear == false) R.color.warn else R.color.sig)
        }
        private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.color(R.color.warn) }

        override fun onDraw(canvas: Canvas) {
            val s = r.sight ?: return
            val t = s.terrain
            val top0 = t.first() + above.first; val top1 = t.last() + above.second
            val lo = (t.filter { !it.isNaN() }.minOrNull() ?: 0.0)
            val hi = maxOf(t.filter { !it.isNaN() }.maxOrNull() ?: 0.0, top0, top1)
            val pad = maxOf(2.0, (hi - lo) * 0.1)
            val w = width.toFloat(); val h = height.toFloat()
            fun x(i: Int) = w * i / (t.size - 1)
            fun y(v: Double) = (h - (v - lo + pad) / (hi - lo + 2 * pad) * h).toFloat()
            val path = Path().apply {
                moveTo(0f, h)
                for (i in t.indices) lineTo(x(i), y(if (t[i].isNaN()) lo else t[i]))
                lineTo(w, h); close()
            }
            canvas.drawPath(path, fill)
            val ridge = Path().apply { for (i in t.indices) if (i == 0) moveTo(x(i), y(t[i])) else lineTo(x(i), y(if (t[i].isNaN()) lo else t[i])) }
            canvas.drawPath(ridge, edge)
            canvas.drawLine(0f, y(top0), w, y(top1), sight)
            if (!s.clear && s.worstIndex > 0) canvas.drawCircle(x(s.worstIndex), y(t[s.worstIndex]), context.dp(5).toFloat(), mark)
        }
    }

    companion object {
        const val SOURCE = "fm-shot"
        /** Beyond this the terrain check is not made: no rifle shot is this long. */
        const val MAX_DISTANCE = 5000.0
        private const val MIN_STEP = 5.0
    }
}
