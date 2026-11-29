package io.github.sentinel6systems.fieldmap.ui

import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * A range card on paper, black on white, laid out as the paper form is: the sector drawn from the
 * observation position at the bottom (rings by distance, the two limits, each target's number where
 * it lies), and under it the table of the targets' data. Sizes in points (1/72 in).
 */
object RangeCardPdf {
    /**
     * One target's line of the table, as text ready to print.
     * @property bearing true bearing from the position, degrees, and
     * @property distance metres over the ground, for the drawing; null: not measured, the table only.
     */
    class Row(
        val number: Int, val name: String, val direction: String, val range: String, val elevation: String, val wind: String, val note: String,
        val bearing: Double?, val distance: Double?,
    )

    /**
     * @property facing the true bearing that is up in the drawing; null: north, and whole rings.
     * @property far the farthest ring, metres.
     * @property ringNames what each ring is marked with, from the nearest.
     */
    class Sheet(
        val title: String, val header: List<String>, val rows: List<Row>,
        val facing: Double?, val left: Double?, val right: Double?,
        /** The part of each ring that is drawn: its start (a true bearing) and its run clockwise, degrees; null: whole rings. */
        val arc: Pair<Double, Double>?,
        val far: Double, val rings: Int, val ringNames: List<String>, val unit: String, val metric: Boolean, val footer: String,
    )

    fun write(out: OutputStream, s: Sheet) {
        val (w, h) = if (s.metric) 595 to 842 else 612 to 792        // A4, or Letter
        val margin = 40f
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val title = Paint(ink).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 16f }
        val small = Paint(ink).apply { textSize = 9.5f }
        val mono = Paint(ink).apply { typeface = Typeface.MONOSPACE; textSize = 9.5f }
        val thin = Paint(ink).apply { style = Paint.Style.STROKE; strokeWidth = 0.6f }
        val dashed = Paint(thin).apply { pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f) }
        val line = Paint(ink).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f }

        val doc = PdfDocument()
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
        var c = page.canvas
        var y = margin + title.textSize
        c.drawText(s.title, margin, y, title)
        val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date())
        c.drawText(date, w - margin - small.measureText(date), y, small)
        for (text in s.header) { y += 13f; c.drawText(text, margin, y, small) }
        y += 14f

        // The drawing. With a sector: half rings, the position at the bottom centre, the sector's middle up.
        // Without: whole rings around the position, north up.
        val half = s.facing != null
        val up = s.facing ?: 0.0
        val limits = s.left != null && s.right != null
        val radius = if (half) minOf((w - 2 * margin) / 2 - 14f, 250f) else 150f
        // The limits run a step past the last ring.
        val reach = s.far * (s.rings + 1) / s.rings
        val cx = w / 2f
        val cy = y + (if (limits) radius * (s.rings + 1) / s.rings else radius) + 6f
        fun spot(bearing: Double, distance: Double): Pair<Float, Float> {
            val a = Math.toRadians(bearing - up)
            val r = (distance / s.far * radius).toFloat()
            return cx + r * sin(a).toFloat() to cy - r * cos(a).toFloat()
        }
        for (k in 1..s.rings) {
            val r = radius * k / s.rings
            val box = RectF(cx - r, cy - r, cx + r, cy + r)
            val pen = if (k == s.rings) thin else dashed
            // On the page an angle of 0 is to the right and "up" is at 270: a bearing b is at b - up - 90.
            val arc = s.arc
            if (arc != null) c.drawArc(box, (arc.first - up - 90).toFloat(), arc.second.toFloat(), false, pen) else c.drawOval(box, pen)
            // Each ring's distance: beside the left limit; without limits at the ring's left end (on the base
            // line), or beside north on whole rings.
            val name = s.ringNames.getOrElse(k - 1) { "" }
            when {
                limits -> spot(s.left!!, s.far * k / s.rings).let { (x, yy) -> c.drawText(name, x - small.measureText(name) - 4f, yy + 3f, small) }
                half -> c.drawText(name, cx - r - small.measureText(name) / 2, cy + 11f, small)
                else -> c.drawText(name, cx + 2f, cy - r - 2f, small)
            }
        }
        if (half && !limits) c.drawLine(cx - radius, cy, cx + radius, cy, thin)
        if (limits) spot(s.left!!, reach).let { (x, yy) -> c.drawText(s.unit, x - small.measureText(s.unit) - 4f, yy + 3f, small) }
        else c.drawText(s.unit, cx + radius + 4f, cy + (if (half) 11f else 3f), small)
        for (limit in listOfNotNull(s.left, s.right)) spot(limit, reach).let { (x, yy) -> c.drawLine(cx, cy, x, yy, line) }
        // The position: a small filled triangle.
        c.drawPath(android.graphics.Path().apply { moveTo(cx, cy - 6f); lineTo(cx - 5f, cy + 3f); lineTo(cx + 5f, cy + 3f); close() }, ink)
        // North: an arrow at the top right, turned as the drawing is.
        val nx = w - margin - 16f
        val ny = y + 24f
        val na = Math.toRadians(-up)
        val dx = 14f * sin(na).toFloat()
        val dy = -14f * cos(na).toFloat()
        c.drawLine(nx - dx, ny - dy, nx + dx, ny + dy, line)
        c.drawCircle(nx + dx, ny + dy, 2.2f, ink)
        c.drawText("N", nx + dx * 1.7f - 3f, ny + dy * 1.7f + 3f, small)
        // The targets: a dot with the number beside it. One beyond the last ring, or behind the position, is in the table only.
        val number = Paint(ink).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 10f }
        for (r in s.rows) {
            val b = r.bearing ?: continue
            val d = r.distance ?: continue
            if (d > s.far || (half && cos(Math.toRadians(b - up)) < 0)) continue
            val (x, yy) = spot(b, d)
            c.drawCircle(x, yy, 2.6f, ink)
            c.drawText(r.number.toString(), x + 4f, yy - 3f, number)
        }
        y = cy + (if (half) 26f else radius + 20f)

        // The table.
        fun cells(no: String, name: String, dir: String, range: String, elev: String, wind: String, note: String) =
            String.format(Locale.US, "%-3s %-22s %-13s %-10s %-8s %-8s %s", no, name.take(22), dir, range, elev, wind, note)
        val lines = listOf(cells("No", "Description", "Direction", "Range", "Elev", "Wind", "Notes")) +
            s.rows.map { cells(it.number.toString(), it.name, it.direction, it.range, it.elevation, it.wind, it.note) }
        // The widest line fits the width.
        val widest = lines.maxOf { mono.measureText(it) }
        if (widest > w - 2 * margin) mono.textSize *= (w - 2 * margin) / widest
        val step = mono.textSize * 1.75f
        for ((i, text) in lines.withIndex()) {
            if (y + step > h - margin - 14f) {
                doc.finishPage(page)
                page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, ++pageNo).create())
                c = page.canvas
                y = margin
            }
            y += step
            c.drawText(text, margin, y, mono)
            c.drawLine(margin, y + step * 0.3f, w - margin, y + step * 0.3f, if (i == 0) line else thin)
        }
        if (s.rows.isEmpty()) { y += step; c.drawText("No targets on this card.", margin, y, small) }
        y += step * 1.4f
        if (y < h - margin) c.drawText("Fieldmap Range Card · ${s.footer} Confirm with live fire.", margin, y, small)
        doc.finishPage(page)
        doc.writeTo(out)
        doc.close()
    }
}
