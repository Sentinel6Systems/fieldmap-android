package io.github.sentinel6systems.fieldmap.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.ballistics.Format
import io.github.sentinel6systems.fieldmap.ballistics.Magnetic
import io.github.sentinel6systems.fieldmap.ballistics.Terrain
import io.github.sentinel6systems.fieldmap.ballistics.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.max

/**
 * A shot between two places, for the range card: what the server's elevation data says about it: heights,
 * distance, angle, bearing, and whether the line of sight is clear.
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
    // Heights above the ground for the line of sight: the eye of someone lying behind a rifle, and an aim point low on a target.
    val shooterAbove = 1 * Units.FOOT
    val targetAbove = 2 * Units.FOOT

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
        /** Beyond this the terrain check is not made: no rifle shot is this long. */
        const val MAX_DISTANCE = 5000.0
        private const val MIN_STEP = 5.0
    }
}
