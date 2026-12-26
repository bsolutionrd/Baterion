package com.baterion.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.widget.RemoteViews
import com.baterion.app.MainActivity
import com.baterion.app.R
import com.baterion.app.data.Repository
import com.baterion.app.domain.Calc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Widget de drenaje nocturno en cristal (2.4.0): la última noche medida
 * («−X% · Y %/h») y su veredicto, leídos de Room vía [Repository], igual
 * que [BaterionWidget]. Mismo fondo translúcido esmerilado
 * (@drawable/widget_bg). Sin noche medida se dice tal cual, sin inventar.
 */
class BaterionDrainWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        /** Refresco desde el monitor/worker para que no quede viejo. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, BaterionDrainWidget::class.java)
            )
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            CoroutineScope(Dispatchers.IO).launch {
                val repo = Repository(context)
                val night = repo.nightReports().first().firstOrNull()

                val valueText: String
                val detailText: String
                val verdictText: String
                if (night != null) {
                    val drop = (night.fromLevel - night.toLevel).coerceAtLeast(0)
                    val minutes = ((night.end - night.start) / 60_000L).coerceAtLeast(0L)
                    valueText = "−$drop% · ${Calc.fmt1(night.perHour)} %/h"
                    detailText = "Anoche: de ${night.fromLevel}% a ${night.toLevel}% · " +
                        "${Calc.fmtDuration(minutes)} en reposo"
                    verdictText = Calc.drainVerdict(night.perHour).label
                } else {
                    valueText = "Sin medición de anoche todavía"
                    detailText = "Deja el teléfono en reposo esta noche y Baterion lo medirá"
                    verdictText = "Sin veredicto todavía"
                }

                for (id in ids) {
                    val views = RemoteViews(context.packageName, R.layout.widget_drain)
                    views.setTextViewText(R.id.widget_drain_value, valueText)
                    // El texto honesto sin medición no cabe al tamaño del dato.
                    views.setTextViewTextSize(
                        R.id.widget_drain_value, TypedValue.COMPLEX_UNIT_SP,
                        if (night != null) 30f else 18f
                    )
                    views.setTextViewText(R.id.widget_drain_detail, detailText)
                    views.setTextViewText(R.id.widget_drain_verdict, verdictText)
                    val pending = PendingIntent.getActivity(
                        context, 2, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    views.setOnClickPendingIntent(R.id.widget_drain_root, pending)
                    manager.updateAppWidget(id, views)
                }
            }
        }
    }
}
