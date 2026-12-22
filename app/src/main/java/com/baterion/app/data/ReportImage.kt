package com.baterion.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.baterion.app.R
import com.baterion.app.domain.Calc
import java.io.File
import java.io.FileOutputStream

/** Datos del reporte compartible; null = sin medición, se dice tal cual. */
data class ReportData(
    val level: Int,
    val charging: Boolean,
    val healthPercent: Double?,
    val nightPerHour: Double?,
    val nightDrop: Int?,
    val drainOffPerHour: Double?,
    val verdictLabel: String,
    val dateText: String
)

/**
 * Reporte como imagen (1080×1350) con la identidad aprobada: fondo gris
 * oscuro frío, naranja de marca, radio 8 y el logo real de la app (el
 * vector del icono, sin recrearlo ni recolorearlo). Se comparte con el
 * selector del sistema vía FileProvider; nada sale sin que el usuario
 * elija destino.
 */
object ReportImage {

    private const val W = 1080
    private const val H = 1350

    fun share(context: Context, data: ReportData): Boolean {
        val file = try {
            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
            val out = File(dir, "baterion-reporte.png")
            FileOutputStream(out).use { stream ->
                render(context, data).compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            out
        } catch (e: Exception) {
            return false
        }
        val uri = try {
            FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
        } catch (e: Exception) {
            return false
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(
                Intent.EXTRA_TEXT,
                "Mi reporte de batería con Baterion · baterion.perezsystems.com"
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(
                Intent.createChooser(intent, "Compartir reporte de Baterion")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun render(context: Context, data: ReportData): Bitmap {
        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val font = try {
            ResourcesCompat.getFont(context, R.font.roboto_flex)
        } catch (e: Exception) {
            null
        } ?: Typeface.DEFAULT
        val bold = Typeface.create(font, Typeface.BOLD)
        val normal = Typeface.create(font, Typeface.NORMAL)

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF11161F.toInt() }
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)

        // Logo real: degradado naranja del icono + vector de la batería.
        val logoBox = RectF(72f, 72f, 72f + 168f, 72f + 168f)
        val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, logoBox.top, 0f, logoBox.bottom,
                0xFFF97316.toInt(), 0xFFF59E0B.toInt(), Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(logoBox, 32f, 32f, logoPaint)
        ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)?.let { logo ->
            logo.setBounds(
                logoBox.left.toInt(), logoBox.top.toInt(),
                logoBox.right.toInt(), logoBox.bottom.toInt()
            )
            logo.draw(canvas)
        }

        val title = textPaint(bold, 84f, 0xFFF2F6FC.toInt())
        val subtitle = textPaint(normal, 40f, 0xFFA9B6C6.toInt())
        canvas.drawText("Baterion", 276f, 156f, title)
        canvas.drawText("Reporte de batería · ${data.dateText}", 276f, 216f, subtitle)

        var y = 360f
        y = statCard(
            canvas, y, "Nivel ahora",
            "${data.level}%" + if (data.charging) " · cargando" else "",
            bold, normal
        )
        y = statCard(
            canvas, y, "Salud real",
            data.healthPercent?.let { "${Calc.fmt1(it)}%" } ?: "Sin medición firme todavía",
            bold, normal
        )
        val drainText = when {
            data.nightPerHour != null ->
                "${Calc.fmt1(data.nightPerHour)} %/h anoche" +
                    (data.nightDrop?.let { " · bajó $it puntos" } ?: "")
            data.drainOffPerHour != null ->
                "${Calc.fmt1(data.drainOffPerHour)} %/h en reposo"
            else -> "Sin medición en reposo todavía"
        }
        y = statCard(canvas, y, "Drenaje en reposo", drainText, bold, normal)
        y = statCard(canvas, y, "Veredicto", data.verdictLabel, bold, normal)

        val footer = textPaint(bold, 44f, 0xFFF97316.toInt())
        canvas.drawText("baterion.perezsystems.com", 72f, H - 72f, footer)
        return bitmap
    }

    private fun statCard(
        canvas: Canvas, top: Float, label: String, value: String,
        bold: Typeface, normal: Typeface
    ): Float {
        val card = RectF(72f, top, W - 72f, top + 196f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A212C.toInt() }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF2C3644.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        // Radio 8dp del diseño, a la escala de la imagen.
        canvas.drawRoundRect(card, 24f, 24f, fill)
        canvas.drawRoundRect(card, 24f, 24f, border)
        canvas.drawText(
            label, card.left + 40f, top + 72f,
            textPaint(normal, 38f, 0xFFA9B6C6.toInt())
        )
        canvas.drawText(
            value, card.left + 40f, top + 152f,
            textPaint(bold, 58f, 0xFFF2F6FC.toInt())
        )
        return top + 196f + 28f
    }

    private fun textPaint(typeface: Typeface, size: Float, color: Int) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = size
            this.color = color
        }
}
