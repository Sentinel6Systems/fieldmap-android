package io.github.sentinel6systems.fieldmap.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.caverock.androidsvg.SVG
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.ballistics.Hold
import io.github.sentinel6systems.fieldmap.ballistics.Reticle
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * A reticle as seen through the scope: a white circle with the reticle centered on its aim point, and the
 * hold point marked. A hold beyond what fits is drawn at the edge with an arrow.
 */
class ReticleView(context: Context) : View(context) {
    private var svg: SVG? = null
    private var reticle: Reticle? = null
    var hold: Hold? = null
        set(v) { field = v; invalidate() }
    /** True when the last hold did not fit in the circle: the panel says "Hold beyond reticle: dial". */
    var beyond = false
        private set
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(3).toFloat(); color = context.color(R.color.edge) }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(3).toFloat(); color = Color.parseColor("#d12a1c") }
    private val markFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#d12a1c") }
    private val clip = Path()

    /** Sets the reticle; false when its SVG cannot be drawn. */
    fun set(r: Reticle?, text: String?): Boolean {
        reticle = r
        svg = if (r == null || text == null) null else parse(text)
        invalidate()
        return r == null || svg != null
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec).takeIf { MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED } ?: w
        val s = minOf(w, h)
        setMeasuredDimension(w, s)
    }

    override fun onDraw(canvas: Canvas) {
        val r = reticle ?: return
        val s = svg ?: return
        val size = minOf(width, height).toFloat()
        val ox = width / 2f; val oy = height / 2f
        val radius = size / 2 - rim.strokeWidth
        canvas.drawCircle(ox, oy, radius, back)
        val vb = s.documentViewBox ?: return
        // Scale so the farthest edge of the drawing from the aim point reaches the rim.
        val half = max(max(r.centerX - vb.left, vb.right - r.centerX), max(r.centerY - vb.top, vb.bottom - r.centerY)).toFloat()
        val scale = radius / half
        canvas.save()
        clip.reset(); clip.addCircle(ox, oy, radius, Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.translate(ox - ((r.centerX - vb.left) * scale).toFloat(), oy - ((r.centerY - vb.top) * scale).toFloat())
        canvas.scale(scale, scale)
        s.documentWidth = vb.width()
        s.documentHeight = vb.height()
        s.renderToCanvas(canvas)
        canvas.restore()
        canvas.drawCircle(ox, oy, radius, rim)
        beyond = false
        hold?.let { h ->
            var x = ox + ((h.x - r.centerX) * scale).toFloat()
            var y = oy + ((h.y - r.centerY) * scale).toFloat()
            val d = hypot(x - ox, y - oy)
            val dot = context.dp(8).toFloat()
            if (d > radius - dot) {
                beyond = true
                val a = atan2(y - oy, x - ox)
                x = ox + (radius - dot * 1.6f) * cos(a); y = oy + (radius - dot * 1.6f) * sin(a)
                // An arrow pointing out toward the hold.
                val tip = Path().apply {
                    moveTo(ox + (radius - dot * 0.2f) * cos(a), oy + (radius - dot * 0.2f) * sin(a))
                    lineTo(x + dot * cos(a + 1.9f), y + dot * sin(a + 1.9f))
                    lineTo(x + dot * cos(a - 1.9f), y + dot * sin(a - 1.9f)); close()
                }
                canvas.drawPath(tip, markFill)
            } else {
                canvas.drawCircle(x, y, dot, mark)
                canvas.drawCircle(x, y, context.dp(2).toFloat(), markFill)
            }
        }
    }

    companion object {
        /**
         * An SVG from a pack, without what a reticle never needs and could misuse: scripts, embedded or linked
         * pictures, foreign objects, and DTD entities (refused outright). Null when it cannot be drawn.
         */
        fun parse(text: String): SVG? {
            if (text.contains("<!ENTITY", ignoreCase = true)) return null
            val clean = text
                .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<foreignObject[\\s\\S]*?</foreignObject>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<image\\b[^>]*/>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<image\\b[\\s\\S]*?</image>", RegexOption.IGNORE_CASE), "")
            return runCatching { SVG.getFromString(clean).takeIf { it.documentViewBox != null } }.getOrNull()
        }
    }
}
