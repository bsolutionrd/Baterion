package com.baterion.app.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 2.7.0: ayudas puras del rediseño claro (CSV y notificación en vivo). */
object Redesign270 {
    fun chargeHistoryCsv(history: List<ChargeSessionInfo>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder()
        sb.append("inicio,fin,desde_pct,hasta_pct,duracion_min,potencia_max_w,temperatura_max_c,capacidad_estimada_mah\n")
        history.forEach { c ->
            sb.append(fmt.format(Date(c.start))).append(',')
                .append(fmt.format(Date(c.end))).append(',')
                .append(c.fromLevel).append(',').append(c.toLevel).append(',')
                .append(c.durationMin).append(',')
                .append(String.format(Locale.US, "%.1f", c.maxWatts)).append(',')
                .append(String.format(Locale.US, "%.1f", c.maxTempC)).append(',')
                .append(c.estCapacityMah?.toString() ?: "").append('\n')
        }
        return sb.toString()
    }

    /** Texto extra de la notificación según interruptores; vacío si no hay dato. */
    fun notificationExtra(
        showDrain: Boolean, drainPerHour: Double?,
        showCurrent: Boolean, currentMa: Int?,
        showVoltage: Boolean, voltageV: Double?,
        showEta: Boolean, etaMinutes: Long?
    ): String = buildString {
        if (showDrain && drainPerHour != null) append(" · ${Calc.fmt1(drainPerHour)} %/h")
        if (showCurrent && currentMa != null) append(" · ${Calc.fmtInt(currentMa)} mA")
        if (showVoltage && voltageV != null && voltageV > 0) append(" · ${Calc.fmt2(voltageV)} V")
        if (showEta && etaMinutes != null && etaMinutes > 0) append(" · Quedan ${Calc.fmtDuration(etaMinutes)}")
    }
}
