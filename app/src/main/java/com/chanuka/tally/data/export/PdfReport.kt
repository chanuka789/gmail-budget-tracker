package com.chanuka.tally.data.export

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The monthly report as an A4 PDF in Tally's colours: summary, category bars, top places and every payment. */
object PdfReport {
    private const val W = 595
    private const val H = 842
    private const val M = 40f
    private val ink = Color.rgb(33, 30, 27)
    private val soft = Color.rgb(100, 95, 89)
    private val ember = Color.rgb(209, 101, 64)
    private val line = Color.rgb(232, 224, 216)

    fun write(r: MonthReport): ByteArray {
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 10.5f }
        val bold = Paint(text).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val small = Paint(text).apply { color = soft; textSize = 9f }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            y = M
            val c = page!!.canvas
            fill.color = ember; c.drawRect(0f, 0f, W.toFloat(), 6f, fill)
            small.textAlign = Paint.Align.RIGHT
            c.drawText("Tally · ${r.title} · ${r.monthName} · page $pageNo", W - M, H - 20f, small)
            small.textAlign = Paint.Align.LEFT
            y += 10f
        }
        fun need(h: Float) { if (y + h > H - 50f) newPage() }
        fun canvas() = page!!.canvas
        fun right(s: String, x: Float, p: Paint) { p.textAlign = Paint.Align.RIGHT; canvas().drawText(s, x, y, p); p.textAlign = Paint.Align.LEFT }
        fun clip(s: String, max: Float, p: Paint): String { var t = s; while (t.length > 1 && p.measureText(t) > max) t = t.dropLast(1); return if (t != s) t.dropLast(1) + "…" else s }

        newPage()
        val title = Paint(bold).apply { textSize = 22f }
        canvas().drawText(r.title, M, y + 14f, title); y += 34f
        canvas().drawText("Spending report · ${r.monthName}" + (if (r.subtitle.isNotBlank()) " · ${r.subtitle}" else ""), M, y, small); y += 26f

        // Summary boxes.
        val boxW = (W - 2 * M - 20f) / 3
        listOf("Total spent" to r.money(r.total), "Last month" to r.money(r.lastMonth), "Payments" to r.payments.size.toString()).forEachIndexed { i, (k, v) ->
            val x = M + i * (boxW + 10f)
            fill.color = Color.rgb(251, 245, 239); canvas().drawRoundRect(RectF(x, y, x + boxW, y + 56f), 12f, 12f, fill)
            canvas().drawText(k, x + 12f, y + 20f, small)
            canvas().drawText(v, x + 12f, y + 42f, Paint(bold).apply { textSize = 14f })
        }
        y += 80f

        fun heading(s: String) { need(40f); canvas().drawText(s, M, y, Paint(bold).apply { textSize = 13f }); y += 16f }

        heading("By category")
        val max = r.byCategory.maxOfOrNull { it.amount }?.takeIf { it > 0 } ?: 1.0
        r.byCategory.forEach { cat ->
            need(22f)
            canvas().drawText(cat.category.label, M, y + 10f, text)
            val bx = M + 110f; val bw = W - 2 * M - 230f
            fill.color = line; canvas().drawRoundRect(RectF(bx, y + 3f, bx + bw, y + 11f), 4f, 4f, fill)
            fill.color = (cat.category.argb and 0xFFFFFFFF).toInt()
            canvas().drawRoundRect(RectF(bx, y + 3f, bx + (bw * (cat.amount / max)).toFloat().coerceAtLeast(4f), y + 11f), 4f, 4f, fill)
            y += 10f
            right(r.money(cat.amount) + (r.budgets[cat.category]?.let { "  of ${r.money(it)}" } ?: ""), W - M, text)
            y += 12f
        }
        y += 10f

        if (r.places.isNotEmpty()) {
            heading("Top places")
            r.places.forEach { p ->
                need(18f)
                canvas().drawText(clip(p.name, 300f, text), M, y + 10f, text)
                canvas().drawText("${p.visits}×", M + 320f, y + 10f, small)
                y += 10f; right(r.money(p.total), W - M, text); y += 8f
            }
            y += 12f
        }

        heading("Payments")
        val day = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        r.payments.forEachIndexed { i, p ->
            need(18f)
            if (i % 2 == 0) { fill.color = Color.rgb(252, 249, 246); canvas().drawRect(M - 4f, y, W - M + 4f, y + 16f, fill) }
            canvas().drawText(p.date.format(day), M, y + 11f, small)
            canvas().drawText(clip(p.merchant, 210f, text), M + 52f, y + 11f, text)
            canvas().drawText(clip(p.category.label, 100f, small), M + 275f, y + 11f, small)
            y += 11f; right((if (p.amount < 0) "+" else "−") + r.money(kotlin.math.abs(p.amount)), W - M, text); y += 5f
            p.note?.let { n -> need(14f); canvas().drawText(clip("Note: $n", 420f, small), M + 52f, y + 9f, small); y += 12f }
        }
        if (r.received.isNotEmpty() || r.sent.isNotEmpty()) {
            y += 12f
            heading("Money in and sent")
            (r.received + r.sent).sortedBy { it.date }.forEach { p ->
                need(18f)
                canvas().drawText(p.date.format(day), M, y + 11f, small)
                canvas().drawText(clip(p.merchant, 260f, text), M + 52f, y + 11f, text)
                y += 11f
                right((if (p.kind == com.chanuka.tally.domain.MoveKind.In) "+" else "−") + "${p.currency} ${String.format(Locale.US, "%,.2f", p.originalAmount)}", W - M, text)
                y += 5f
            }
        }
        page?.let { doc.finishPage(it) }
        return ByteArrayOutputStream().also { doc.writeTo(it); doc.close() }.toByteArray()
    }
}
