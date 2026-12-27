package com.baterion.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.widget.RemoteViews
import com.baterion.app.MainActivity
import com.baterion.app.R
import com.baterion.app.data.BatteryReader
import com.baterion.app.data.ChargeLimit
import com.baterion.app.data.Repository
import com.baterion.app.db.LevelSample
import com.baterion.app.db.NightReportEnt
import com.baterion.app.domain.Calc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Widget grande de la noche en cristal (2.6.0, 4x3): gráfica del nivel
 * durante la última noche medida (bitmap dibujado con Canvas y puesto
 * con setImageViewBitmap, porque RemoteViews no dibuja), nivel actual,
 * drenaje de anoche y límite vigente. Mismo fondo translúcido
 * esmerilado (@drawable/widget_bg) que los demás widgets.
 *
 * Honestidad: la curva une solo lecturas reales guardadas
 * ([Repository.samplesSince] dentro de la ventana del informe nocturno)
 * más los dos extremos medidos del informe. Si no hay lecturas
 * intermedias, el tramo va punteado y rotulado como tal. Sin noche
 * medida se dice «Sin datos de anoche todavía», nunca se inventa curva.
 * Si la última noche medida no es la de anoche (terminó hace más de
 * 36 h), se rotula con su fecha en vez de llamarla «anoche».
 *
 * Textos literales en layout/Kotlin: faltan las strings propias y el
 * receiver en el manifest (integración pendiente).
 */
class BaterionNightWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        /** Refresco desde el monitor/worker para que no quede viejo. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, BaterionNightWidget::class.java)
            )
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            CoroutineScope(Dispatchers.IO).launch {
                val repo = Repository(context)
                val snap = BatteryReader.read(context)
                val prefs = repo.prefsStore.prefs.first()
                val session = repo.prefsStore.session.first()
                val eff = repo.effectiveLimit(prefs, snap, session)
                val sys = ChargeLimit.read(context)
                val night = repo.nightReports().first().firstOrNull()
                // Lecturas reales dentro de la ventana de esa noche.
                val samples = if (night != null) {
                    repo.samplesSince(night.start).first()
                        .filter { it.time <= night.end }
                } else emptyList()
                val chart = night?.let { nightChartBitmap(it, samples) }

                val limitText = when {
                    eff == null -> "Límite: sin activar"
                    session.heatPaused -> "Carga pausada por calor"
                    sys.protectBattery == 1 -> "Límite vigente: $eff%"
                    else -> "Límite guardado: $eff% · pendiente"
                }
                val drainText = if (night != null) {
                    val drop = (night.fromLevel - night.toLevel).coerceAtLeast(0)
                    val minutes = ((night.end - night.start) / 60_000L).coerceAtLeast(0L)
                    val recent = night.end >=
                        System.currentTimeMillis() - 36L * 3600_000L
                    val whenText = if (recent) "Anoche" else {
                        val date = SimpleDateFormat("d MMM", Locale("es"))
                            .format(night.end)
                        "Última noche medida ($date)"
                    }
                    "$whenText: −$drop% · ${Calc.fmt1(night.perHour)} %/h " +
                        "en reposo · ${Calc.fmtDuration(minutes)}"
                } else {
                    "Deja el teléfono en reposo esta noche y Baterion lo medirá"
                }

                for (id in ids) {
                    val views = RemoteViews(context.packageName, R.layout.widget_night)
                    views.setTextViewText(R.id.widget_night_level, "${snap.level}%")
                    if (chart != null) {
                        views.setImageViewBitmap(R.id.widget_night_chart, chart)
                        views.setViewVisibility(R.id.widget_night_chart, View.VISIBLE)
                        views.setViewVisibility(R.id.widget_night_empty, View.GONE)
                    } else {
                        views.setViewVisibility(R.id.widget_night_chart, View.GONE)
                        views.setViewVisibility(R.id.widget_night_empty, View.VISIBLE)
                        views.setTextViewText(
                            R.id.widget_night_empty, "Sin datos de anoche todavía"
                        )
                    }
                    views.setTextViewText(R.id.widget_night_drain, drainText)
                    views.setTextViewText(R.id.widget_night_limit, limitText)
                    val pending = PendingIntent.getActivity(
                        context, 3, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    views.setOnClickPendingIntent(R.id.widget_night_root, pending)
                    manager.updateAppWidget(id, views)
                }
            }
        }

        /**
         * Curva de la noche: extremos medidos del informe + lecturas
         * guardadas entre ellos. Sin lecturas intermedias el tramo va
         * punteado y rotulado; no se finge una curva que no se midió.
         */
        private fun nightChartBitmap(
            night: NightReportEnt, samples: List<LevelSample>
        ): Bitmap {
            val points = buildList {
                add(night.start to night.fromLevel)
                samples.filter { it.time > night.start && it.time < night.end }
                    .forEach { add(it.time to it.level) }
                add(night.end to night.toLevel)
            }
            val dashedOnly = points.size == 2

            val w = 960
            val h = 480
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)

            // Panel cristal sobre el fondo del widget.
            val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x26FFFFFF
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 24f, 24f, panel)
            val panelEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x40A0BEE1
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 24f, 24f, panelEdge)

            val left = 78f
            val right = w - 30f
            val top = 44f
            val bottom = h - 58f

            // Eje Y ajustado a los niveles de la noche, con aire.
            val levels = points.map { it.second }
            var lo = (levels.min() - 3).coerceAtLeast(0)
            var hi = (levels.max() + 3).coerceAtMost(100)
            if (hi - lo < 10) {
                lo = (lo - (10 - (hi - lo)) / 2).coerceAtLeast(0)
                hi = (lo + 10).coerceAtMost(100)
                lo = (hi - 10).coerceAtLeast(0)
            }
            fun x(time: Long): Float =
                left + (time - night.start).toFloat() /
                    (night.end - night.start).coerceAtLeast(1L) * (right - left)
            fun y(level: Int): Float =
                bottom - (level - lo).toFloat() / (hi - lo) * (bottom - top)

            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFD7E1EC.toInt()
                textSize = 30f
                typeface = Typeface.DEFAULT
            }
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x33FFFFFF
                style = Paint.Style.STROKE
                strokeWidth = 2f
                pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
            }
            // Rejilla y etiquetas de nivel: arriba, en medio y abajo.
            for (level in listOf(hi, (hi + lo) / 2, lo)) {
                val gy = y(level)
                canvas.drawLine(left, gy, right, gy, gridPaint)
                labelPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText("$level%", left - 12f, gy + 10f, labelPaint)
            }
            // Horas: inicio, mitad y fin de la noche medida.
            val hourFmt = SimpleDateFormat("HH:mm", Locale("es"))
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(hourFmt.format(night.start), left, h - 16f, labelPaint)
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(
                hourFmt.format((night.start + night.end) / 2),
                (left + right) / 2, h - 16f, labelPaint
            )
            labelPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(hourFmt.format(night.end), right, h - 16f, labelPaint)

            // Relleno bajo la curva y la curva en naranja de marca.
            val linePath = Path()
            points.forEachIndexed { i, (time, level) ->
                if (i == 0) linePath.moveTo(x(time), y(level))
                else linePath.lineTo(x(time), y(level))
            }
            if (!dashedOnly) {
                val fillPath = Path(linePath).apply {
                    lineTo(x(night.end), bottom)
                    lineTo(x(night.start), bottom)
                    close()
                }
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x40F97316
                    style = Paint.Style.FILL
                }
                canvas.drawPath(fillPath, fillPaint)
            }
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFF97316.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 6f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                if (dashedOnly) {
                    pathEffect = DashPathEffect(floatArrayOf(14f, 12f), 0f)
                }
            }
            canvas.drawPath(linePath, linePaint)

            // Puntos de las lecturas reales (si no son demasiadas).
            if (points.size in 3..48) {
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFFFFFF.toInt()
                    style = Paint.Style.FILL
                }
                points.drop(1).dropLast(1).forEach { (time, level) ->
                    canvas.drawCircle(x(time), y(level), 5f, dotPaint)
                }
            }
            // Extremos medidos, con su nivel rotulado.
            val endFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                style = Paint.Style.FILL
            }
            val endEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFF97316.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 5f
            }
            val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                textSize = 34f
                typeface = Typeface.DEFAULT_BOLD
            }
            for ((time, level) in listOf(points.first(), points.last())) {
                canvas.drawCircle(x(time), y(level), 9f, endFill)
                canvas.drawCircle(x(time), y(level), 9f, endEdge)
            }
            valuePaint.textAlign = Paint.Align.LEFT
            canvas.drawText(
                "${night.fromLevel}%", x(night.start),
                (y(night.fromLevel) - 22f).coerceAtLeast(38f), valuePaint
            )
            valuePaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(
                "${night.toLevel}%", x(night.end),
                (y(night.toLevel) - 22f).coerceAtLeast(38f), valuePaint
            )
            if (dashedOnly) {
                labelPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(
                    "solo inicio y fin, sin lecturas intermedias",
                    (left + right) / 2, top + 6f, labelPaint
                )
            }
            return bmp
        }
    }
}
