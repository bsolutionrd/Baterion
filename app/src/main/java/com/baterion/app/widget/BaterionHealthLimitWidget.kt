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
import com.baterion.app.data.ChargeLimit
import com.baterion.app.data.Repository
import com.baterion.app.domain.Calc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Widget salud + límite (2.6.6): salud real (o estimada, rotulada como
 * tal), nivel actual y límite de carga vigente. Mismo fondo cristal
 * (@drawable/widget_bg, radio 8) y misma fuente de datos que los demás
 * widgets: [Repository] (DataStore + Room), [BatteryReader],
 * [ChargeLimit.read] y [Calc]. Sin medición de salud se dice tal cual,
 * nunca se inventa un porcentaje.
 *
 * Honestidad pantalla de bloqueo: este widget es SOLO de pantalla de
 * inicio (`android:widgetCategory="home_screen"` en
 * res/xml/widget_health_limit_info.xml). Android retiró los widgets de
 * la pantalla de bloqueo hace años y en la mayoría de teléfonos una app
 * no puede poner uno ahí; no se declara `keyguard` ni se finge que
 * funciona en bloqueo. Las vías reales en bloqueo/AOD son el tile de
 * ajustes rápidos, la notificación del monitor y los ajustes Always On
 * del fabricante, cada una con sus límites.
 *
 * Integración pendiente (no se tocaron archivos existentes): registrar
 * el receiver en AndroidManifest.xml, añadir las strings
 * `widget_health_limit_name`/`widget_health_limit_desc` si se quiere
 * label/descripción por recurso (hoy el layout lleva textos literales,
 * como widget_drain/widget_night) y llamar a [refresh] desde donde ya
 * se refrescan los demás widgets (p. ej. BaterionWidget.refresh).
 */
class BaterionHealthLimitWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        /** Refresco desde el monitor/worker para que no quede viejo. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, BaterionHealthLimitWidget::class.java)
            )
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            CoroutineScope(Dispatchers.IO).launch {
                val repo = Repository(context)
                val snap = BatteryReader.read(context)
                val prefs = repo.prefsStore.prefs.first()
                val session = repo.prefsStore.session.first()
                val sys = ChargeLimit.read(context)
                val eff = repo.effectiveLimit(prefs, snap, session)

                // Misma jerarquía de salud que BaterionWidget /
                // Repository.healthPercentForNotification: mediana de
                // las últimas lecturas firmes al 100% (Room) y, si no
                // hay, estimación inmediata desde el contador. La
                // fuente se rotula: estimada no se disfraza de real.
                val firmMah = Calc.median(repo.readings().first().take(7).map { it.mah })
                val instantMah = if (firmMah == null) {
                    Calc.instantCapacityMah(
                        snap.chargeCounterMah ?: snap.energyCounterMah,
                        snap.level, prefs.capacityMah
                    )
                } else null
                val healthMah = firmMah ?: instantMah
                val healthPercent = healthMah?.let {
                    Calc.healthPercent(it, prefs.capacityMah)
                }

                val healthValue = healthPercent?.let { "${Calc.fmt1(it)}%" } ?: "--%"
                val healthSource = when {
                    firmMah != null && healthPercent != null ->
                        "Salud real · ${Calc.fmtInt(firmMah)} de " +
                            "${Calc.fmtInt(prefs.capacityMah)} mAh · lecturas al 100%"
                    instantMah != null && healthPercent != null ->
                        "Salud estimada · ${Calc.fmtInt(instantMah)} de " +
                            "${Calc.fmtInt(prefs.capacityMah)} mAh · contador actual, " +
                            "se afina al cargar completo"
                    else -> "Salud: sin medición todavía"
                }
                val levelText = "Ahora: ${snap.level}% · ${snap.status} · " +
                    "${Calc.fmt1(snap.tempC)} °C"
                // El límite «vigente» solo se afirma si el sistema lo
                // confirma por lectura (protect_battery=1 y umbral
                // igual al vigente calculado). Si el sistema tiene otro
                // umbral, se dice ese; si no está activo, es solo el
                // guardado pendiente de aplicar, como en los demás
                // widgets.
                val limitText = when {
                    eff == null -> "Límite: sin activar"
                    session.heatPaused -> "Carga pausada por calor"
                    sys.protectBattery == 1 && sys.threshold == eff ->
                        "Límite vigente: $eff%"
                    sys.protectBattery == 1 && sys.threshold != null ->
                        "Límite en el sistema: ${sys.threshold}% · " +
                            "guardado $eff% pendiente"
                    sys.protectBattery == 1 -> "Límite vigente: $eff%"
                    else -> "Límite guardado: $eff% · pendiente de aplicar"
                }

                for (id in ids) {
                    val views = RemoteViews(
                        context.packageName, R.layout.widget_health_limit
                    )
                    views.setTextViewText(
                        R.id.widget_health_limit_value, healthValue
                    )
                    views.setTextViewText(
                        R.id.widget_health_limit_source, healthSource
                    )
                    views.setTextViewText(
                        R.id.widget_health_limit_level, levelText
                    )
                    views.setTextViewText(
                        R.id.widget_health_limit_limit, limitText
                    )
                    // Request code 4: 0-3 ya los usan los otros widgets.
                    val pending = PendingIntent.getActivity(
                        context, 4, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or
                            PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    views.setOnClickPendingIntent(
                        R.id.widget_health_limit_root, pending
                    )
                    manager.updateAppWidget(id, views)
                }
            }
        }
    }
}
