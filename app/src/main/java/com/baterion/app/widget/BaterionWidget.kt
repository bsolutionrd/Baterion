package com.baterion.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.baterion.app.MainActivity
import com.baterion.app.R
import com.baterion.app.data.BatteryReader
import com.baterion.app.data.Repository
import com.baterion.app.domain.Calc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Widget completo en cristal: nivel, drenaje de anoche y salud real.
 * Fondo translúcido esmerilado acorde al diseño (radio 8, naranja de
 * marca); RemoteViews no puede desenfocar lo de detrás, así que el
 * cristal es translucidez + borde luminoso, como en Liquid Glass sin blur.
 * Sin medición de anoche o de salud se dice tal cual, sin inventar.
 */
class BaterionWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        /** Refresco desde el monitor/worker para que no quede viejo. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, BaterionWidget::class.java)
            )
            if (ids.isNotEmpty()) update(context, manager, ids)
            BaterionChargeWidget.refresh(context)
            BaterionDrainWidget.refresh(context)
            BaterionNightWidget.refresh(context)
            BaterionHealthLimitWidget.refresh(context)
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            CoroutineScope(Dispatchers.IO).launch {
                val repo = Repository(context)
                val snap = BatteryReader.read(context)
                val prefs = repo.prefsStore.prefs.first()
                val s = repo.prefsStore.session.first()
                val night = repo.nightReports().first().firstOrNull()
                val readings = repo.readings().first()
                val healthPercent = Calc.median(readings.take(7).map { it.mah })
                    ?.let { Calc.healthPercent(it, prefs.capacityMah) }
                    ?: Calc.instantCapacityMah(
                        snap.chargeCounterMah ?: snap.energyCounterMah,
                        snap.level, prefs.capacityMah
                    )?.let { Calc.healthPercent(it, prefs.capacityMah) }

                val detail = if (snap.pluggedIn) {
                    "${snap.status} · ${snap.plugged} · ${Calc.fmt1(snap.tempC)} °C"
                } else {
                    val used = (s.unplugLevel - snap.level).coerceAtLeast(0)
                    "Pantalla ${Calc.fmtDuration(s.screenOnSec / 60)} · $used% usado · " +
                        "${Calc.fmt1(snap.tempC)} °C"
                }
                val nightText = if (night != null) {
                    val drop = (night.fromLevel - night.toLevel).coerceAtLeast(0)
                    "Anoche: −$drop% · ${Calc.fmt1(night.perHour)} %/h en reposo"
                } else {
                    "Anoche: sin medición todavía"
                }
                val healthText = healthPercent?.let {
                    "Salud real: ${Calc.fmt1(it)}%"
                } ?: "Salud real: sin medición todavía"

                for (id in ids) {
                    val views = RemoteViews(context.packageName, R.layout.widget_baterion)
                    views.setTextViewText(R.id.widget_level, "${snap.level}%")
                    views.setTextViewText(R.id.widget_detail, detail)
                    views.setTextViewText(R.id.widget_night, nightText)
                    views.setTextViewText(R.id.widget_health, healthText)
                    val pending = PendingIntent.getActivity(
                        context, 0, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    views.setOnClickPendingIntent(R.id.widget_root, pending)
                    manager.updateAppWidget(id, views)
                }
            }
        }
    }
}
