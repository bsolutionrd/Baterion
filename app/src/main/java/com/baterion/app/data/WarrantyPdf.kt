package com.baterion.app.data

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.baterion.app.R
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Informe de batería en PDF compartible (2.4.0), pensado para garantía:
 * A4 imprimible en claro, con el logo real de la app (el mismo de
 * [ReportImage]: degradado naranja del icono + vector de la batería, sin
 * recrearlo ni recolorearlo), fecha, las líneas que le pase la pantalla
 * y la nota de que son estimaciones.
 *
 * Se guarda en `cacheDir/reportes/informe-garantia.pdf`. Para compartirlo
 * con FileProvider hace falta declarar `cache-path name="reportes"
 * path="reportes/"` en res/xml/file_paths.xml (integración).
 *
 * Devuelve el [File] generado o null si algo falla; nunca lanza.
 */
object WarrantyPdf {

    // A4 en puntos PostScript (72 dpi), la unidad de PdfDocument.
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 48f
    private const val FOOTER_TOP = PAGE_H - 92f

    fun create(
        context: Context,
        lines: List<Pair<String, String>>,
        title: String
    ): File? {
        val document = PdfDocument()
        return try {
            val font = try {
                ResourcesCompat.getFont(context, R.font.roboto_flex)
            } catch (e: Exception) {
                null
            } ?: Typeface.DEFAULT
            val bold = Typeface.create(font, Typeface.BOLD)
            val normal = Typeface.create(font, Typeface.NORMAL)

            val dateText = SimpleDateFormat(
                "d 'de' MMMM 'de' yyyy · HH:mm", Locale("es")
            ).format(Date())

            var pageNumber = 1
            var page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create()
            )
            var canvas = page.canvas
            var y = drawHeader(context, canvas, title, dateText, bold, normal)

            val rows = lines.ifEmpty {
                listOf("Datos" to "Sin datos registrados todavía")
            }
            for ((label, value) in rows) {
                val valueLines = wrap(value, textPaint(bold, 15f, 0xFF141A24.toInt()),
                    PAGE_W - MARGIN * 2 - 32f)
                val rowHeight = 30f + valueLines.size * 20f + 12f
                if (y + rowHeight > FOOTER_TOP - 16f) {
                    drawFooter(canvas, pageNumber, bold, normal)
                    document.finishPage(page)
                    pageNumber++
                    page = document.startPage(
                        PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create()
                    )
                    canvas = page.canvas
                    y = drawHeader(context, canvas, title, dateText, bold, normal)
                }
                val card = RectF(MARGIN, y, PAGE_W - MARGIN, y + rowHeight)
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2F5F9.toInt() }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFD8E0EA.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = 1f
                }
                // Radio 8 del diseño aprobado.
                canvas.drawRoundRect(card, 8f, 8f, fill)
                canvas.drawRoundRect(card, 8f, 8f, border)
                canvas.drawText(
                    label.uppercase(Locale("es")), card.left + 16f, y + 26f,
                    textPaint(normal, 10.5f, 0xFF5A6B7E.toInt())
                )
                var valueY = y + 30f + 17f
                val valuePaint = textPaint(bold, 15f, 0xFF141A24.toInt())
                for (line in valueLines) {
                    canvas.drawText(line, card.left + 16f, valueY, valuePaint)
                    valueY += 20f
                }
                y += rowHeight + 12f
            }
            drawFooter(canvas, pageNumber, bold, normal)
            document.finishPage(page)

            val dir = File(context.cacheDir, "reportes").apply { mkdirs() }
            val out = File(dir, "informe-garantia.pdf")
            FileOutputStream(out).use { stream -> document.writeTo(stream) }
            out.takeIf { it.length() > 0L }
        } catch (e: Exception) {
            null
        } finally {
            document.close()
        }
    }

    /** Cabecera con el logo real, igual que en [ReportImage]. */
    private fun drawHeader(
        context: Context,
        canvas: android.graphics.Canvas,
        title: String,
        dateText: String,
        bold: Typeface,
        normal: Typeface
    ): Float {
        val logoBox = RectF(MARGIN, MARGIN, MARGIN + 56f, MARGIN + 56f)
        val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, logoBox.top, 0f, logoBox.bottom,
                0xFFF97316.toInt(), 0xFFF59E0B.toInt(), Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(logoBox, 12f, 12f, logoPaint)
        ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)?.let { logo ->
            logo.setBounds(
                logoBox.left.toInt(), logoBox.top.toInt(),
                logoBox.right.toInt(), logoBox.bottom.toInt()
            )
            logo.draw(canvas)
        }
        canvas.drawText(
            "Baterion", MARGIN + 72f, MARGIN + 30f,
            textPaint(bold, 26f, 0xFF141A24.toInt())
        )
        canvas.drawText(
            "Informe de batería · $dateText", MARGIN + 72f, MARGIN + 52f,
            textPaint(normal, 12f, 0xFF5A6B7E.toInt())
        )

        val titlePaint = textPaint(bold, 21f, 0xFF141A24.toInt())
        var titleY = 150f
        for (line in wrap(title, titlePaint, PAGE_W - MARGIN * 2)) {
            canvas.drawText(line, MARGIN, titleY, titlePaint)
            titleY += 26f
        }
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF97316.toInt()
            strokeWidth = 3f
        }
        val ruleY = titleY - 8f
        canvas.drawLine(MARGIN, ruleY, PAGE_W - MARGIN, ruleY, rule)
        return ruleY + 24f
    }

    private fun drawFooter(
        canvas: android.graphics.Canvas,
        pageNumber: Int,
        bold: Typeface,
        normal: Typeface
    ) {
        val notePaint = textPaint(normal, 10f, 0xFF5A6B7E.toInt())
        val note = "Nota: la salud, la capacidad y los demás valores son estimaciones " +
            "calculadas por Baterion a partir de los datos que reporta el teléfono. " +
            "No sustituyen el diagnóstico de un servicio técnico autorizado."
        var noteY = FOOTER_TOP
        for (line in wrap(note, notePaint, PAGE_W - MARGIN * 2)) {
            canvas.drawText(line, MARGIN, noteY, notePaint)
            noteY += 14f
        }
        canvas.drawText(
            "baterion.perezsystems.com", MARGIN, PAGE_H - 36f,
            textPaint(bold, 12f, 0xFFF97316.toInt())
        )
        val pageText = "Página $pageNumber"
        val pagePaint = textPaint(normal, 10f, 0xFF5A6B7E.toInt())
        canvas.drawText(
            pageText,
            PAGE_W - MARGIN - pagePaint.measureText(pageText),
            PAGE_H - 36f,
            pagePaint
        )
    }

    /** Parte el texto en líneas que caben en [maxWidth] con esa fuente. */
    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return listOf("—")
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate
            } else {
                lines.add(current)
                current = word
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines
    }

    private fun textPaint(typeface: Typeface, size: Float, color: Int) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = size
            this.color = color
        }
}
