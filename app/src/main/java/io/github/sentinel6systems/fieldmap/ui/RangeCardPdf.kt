package io.github.sentinel6systems.fieldmap.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import io.github.sentinel6systems.fieldmap.ballistics.BallisticsSettings
import io.github.sentinel6systems.fieldmap.ballistics.CardRow
import io.github.sentinel6systems.fieldmap.ballistics.Conditions
import io.github.sentinel6systems.fieldmap.ballistics.LoadProfile
import io.github.sentinel6systems.fieldmap.ballistics.RangeCard
import io.github.sentinel6systems.fieldmap.ballistics.RifleProfile
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date

/**
 * The range card on paper, black on white, with Android's own PDF writer: a full page (Letter, or A4 in
 * metric), or a 3 × 5 in card to tape to the stock. Sizes in points (1/72 in).
 */
object RangeCardPdf {
    fun write(out: OutputStream, rows: List<CardRow>, r: RifleProfile, l: LoadProfile, c: Conditions, s: BallisticsSettings, card: Boolean) {
        val (w, h) = when {
            card -> 360 to 216                         // 5 × 3 in, landscape
            s.metric -> 595 to 842                     // A4
            else -> 612 to 792                         // Letter
        }
        val margin = if (card) 12f else 40f
        val table = RangeCard.table(rows, r, l, s)
        val header = RangeCard.header(r, l, c, s)
        val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; color = Color.BLACK }
        // The widest table line fills the width at most; on paper never above 12 pt.
        val longest = table.maxOfOrNull { it.length } ?: 60
        mono.textSize = 10f
        mono.textSize = minOf(if (card) 9f else 12f, 10f * (w - 2 * margin) / mono.measureText("x".repeat(longest)))
        val small = Paint(mono).apply { textSize = mono.textSize * 0.9f; typeface = Typeface.DEFAULT }
        val bold = Paint(small).apply { typeface = Typeface.DEFAULT_BOLD; textSize = mono.textSize * 1.15f }
        val line = mono.textSize * 1.3f

        val doc = PdfDocument()
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
        var y = margin + bold.textSize
        page.canvas.drawText(header[0], margin, y, bold)
        for (text in header.drop(1)) { y += line; page.canvas.drawText(text, margin, y, small) }
        y += line * 0.5f
        val rule = Paint().apply { color = Color.BLACK; strokeWidth = 0.5f }
        for ((i, text) in table.withIndex()) {
            if (y + line > h - margin - line) {
                doc.finishPage(page)
                page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, ++pageNo).create())
                y = margin
            }
            y += line
            page.canvas.drawText(text, margin, y, mono)
            if (i == 0) page.canvas.drawLine(margin, y + line * 0.3f, w - margin, y + line * 0.3f, rule)
        }
        y += line * 1.5f
        if (y < h - margin) page.canvas.drawText("Fieldmap Ballistics · ${DateFormat.getDateInstance().format(Date())} · Confirm with live fire.", margin, y, small)
        doc.finishPage(page)
        doc.writeTo(out)
        doc.close()
    }
}
