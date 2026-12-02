package net.vip.accounts.data

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import net.vip.accounts.R
import net.vip.accounts.domain.ReportTable
import java.io.File

/** PDF عربي RTL: الأعمدة من اليمين لليسار، النص عبر StaticLayout (تشكيل الحروف واتجاه النص من النظام). */
object ReportPdf {
    private const val W = 595; private const val H = 842; private const val M = 28f
    private const val RED = 0xFFD62018.toInt(); private const val BLACK = 0xFF111111.toInt(); private const val GREY = 0xFFF1F1F2.toInt()

    private fun layout(text: String, paint: TextPaint, width: Int, bold: Boolean = false): StaticLayout {
        paint.isFakeBoldText = bold
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(10))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setTextDirection(TextDirectionHeuristics.RTL).setLineSpacing(0f, 1.05f).build()
    }

    fun write(ctx: Context, t: ReportTable, networkName: String, file: File): File {
        val doc = PdfDocument()
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = BLACK }
        val contentW = W - 2 * M
        val wsum = t.weights.sum()
        val colW = t.weights.map { (it / wsum * contentW) }
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var cv: Canvas? = null
        var y = 0f
        val logo = BitmapFactory.decodeResource(ctx.resources, R.drawable.vip_logo)

        fun header() {
            val p = Paint().apply { color = RED }
            cv!!.drawRect(0f, 0f, W.toFloat(), 6f, p)
            var top = 18f
            if (pageNo == 1) {
                val lh = 50f; val lw = lh * logo.width / logo.height
                cv!!.drawBitmap(logo, null, RectF(W - M - lw, top, W - M, top + lh), null)
                val l1 = layout(networkName, TextPaint(tp).apply { textSize = 12f }, 250, true)
                cv!!.save(); cv!!.translate(M, top + 6); l1.draw(cv); cv!!.restore()
                top += lh + 6
                val ttl = layout(t.title, TextPaint(tp).apply { textSize = 16f; color = RED }, contentW.toInt(), true)
                cv!!.save(); cv!!.translate(M, top); ttl.draw(cv); cv!!.restore(); top += ttl.height + 2
                val sb = layout(t.subtitle, TextPaint(tp).apply { textSize = 9f; color = 0xFF6B6B72.toInt() }, contentW.toInt())
                cv!!.save(); cv!!.translate(M, top); sb.draw(cv); cv!!.restore(); top += sb.height + 8
            }
            // رأس الجدول
            val hs = t.headers.mapIndexed { i, h -> layout(h, TextPaint(tp).apply { color = Color.WHITE }, colW[i].toInt() - 6, true) }
            val hh = hs.maxOf { it.height } + 8f
            cv!!.drawRect(M, top, W - M, top + hh, Paint().apply { color = BLACK })
            var x = W - M
            hs.forEachIndexed { i, l -> x -= colW[i]; cv!!.save(); cv!!.translate(x + 3, top + 4); l.draw(cv); cv!!.restore() }
            y = top + hh
        }
        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create()); cv = page!!.canvas
            header()
        }
        fun footer() {
            val f = layout("صفحة $pageNo", TextPaint(tp).apply { textSize = 8f; color = 0xFF6B6B72.toInt() }, 120)
            cv!!.save(); cv!!.translate(W / 2f - 30, H - 22f); f.draw(cv); cv!!.restore()
        }

        newPage()
        t.rows.forEachIndexed { r, row ->
            val ls = row.mapIndexed { i, s -> layout(s, tp, colW[i].toInt() - 6) }
            val rh = (ls.maxOfOrNull { it.height } ?: 10) + 8f
            if (y + rh > H - 40) { footer(); newPage() }
            if (r % 2 == 1) cv!!.drawRect(M, y, W - M, y + rh, Paint().apply { color = GREY })
            var x = W - M
            ls.forEachIndexed { i, l -> x -= colW[i]; cv!!.save(); cv!!.translate(x + 3, y + 4); l.draw(cv); cv!!.restore() }
            cv!!.drawLine(M, y + rh, W - M, y + rh, Paint().apply { color = 0xFFE4E4E7.toInt() })
            y += rh
        }
        if (t.rows.isEmpty()) {
            val e = layout("لا توجد عمليات خلال هذه الفترة", tp, contentW.toInt())
            cv!!.save(); cv!!.translate(M, y + 10); e.draw(cv); cv!!.restore(); y += 30
        }
        // الإجماليات
        if (t.summary.isNotEmpty()) {
            y += 10
            t.summary.forEach { (k, v) ->
                val l = layout("$k:  $v", TextPaint(tp).apply { textSize = 10f }, contentW.toInt(), true)
                if (y + l.height > H - 40) { footer(); newPage() }
                cv!!.save(); cv!!.translate(M, y); l.draw(cv); cv!!.restore(); y += l.height + 4
            }
        }
        footer(); page?.let { doc.finishPage(it) }
        file.outputStream().use { doc.writeTo(it) }; doc.close()
        return file
    }
}
