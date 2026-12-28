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
 * Widget de carga en cristal (2.3.0): nivel, límite vigente, modo de
 * paso y tiempo estimado hasta el límite. Mismo fondo translúcido del
 * widget completo; sin datos se dice, no se inventa.
 */
class BaterionChargeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, BaterionChargeWidget::class.java)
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
                val passStatus = Calc.passThroughStatus(
                    prefs.passThroughOn, snap.pluggedIn, snap.level,
                    prefs.passThroughPct, sys.passThrough, sys.hasPermission
                )
                val eta = if (snap.pluggedIn && eff != null) {
                    Calc.chargeEtaMinutes(
                        level = snap.level, targetPct = eff,
                        currentRatePerHour = null, watts = snap.watts,
                        voltageV = snap.voltageV,
                        capacityMah = prefs.capacityMah,
                        typicalRatePerHour = null
                    )
                } else null

                val limitText = when {
                    eff == null -> "Límite: sin activar"
                    session.heatPaused -> "Carga pausada por calor"
                    sys.protectBattery == 1 -> "Límite vigente: $eff%"
                    else -> "Límite guardado: $eff% · pendiente"
                }
                val passText = "Modo de paso: " + when (passStatus) {
                    Calc.PassThroughStatus.ACTIVE ->
                        "activo: usando el cargador, batería en pausa"
                    Calc.PassThroughStatus.WAITING_LEVEL ->
                        "cargando normal hasta ${prefs.passThroughPct}%"
                    Calc.PassThroughStatus.WAITING_PLUG -> "en espera, enchufa"
                    Calc.PassThroughStatus.DISABLED -> "apagado"
                    else -> "no se activó"
                }
                val etaText = when {
                    !snap.pluggedIn -> "Sin cargar · ${snap.status}"
                    eff == null -> "Cargando sin límite"
                    snap.level >= eff -> "En tu límite de $eff%"
                    eta != null -> "Hasta el $eff%: ${Calc.fmtDuration(eta)} estimado"
                    else -> "Hasta el $eff%: sin datos aún"
                }

                for (id in ids) {
                    val views = RemoteViews(context.packageName, R.layout.widget_charge)
                    views.setTextViewText(R.id.widget_charge_level, "${snap.level}%")
                    views.setTextViewText(R.id.widget_charge_limit, limitText)
                    views.setTextViewText(R.id.widget_charge_pass, passText)
                    views.setTextViewText(R.id.widget_charge_eta, etaText)
                    val pending = PendingIntent.getActivity(
                        context, 1, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    views.setOnClickPendingIntent(R.id.widget_charge_root, pending)
                    manager.updateAppWidget(id, views)
                }
            }
        }
    }
}
