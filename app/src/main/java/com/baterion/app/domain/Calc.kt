package com.baterion.app.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Cálculos puros de Baterion. Nada aquí inventa datos: si falta la lectura, devuelve null. */
object Calc {

    fun healthPercent(realMah: Int, capacityMah: Int): Double? =
        if (capacityMah > 0 && realMah > 0) realMah * 100.0 / capacityMah else null

    /** Veredicto de drenaje en reposo: normal 0,3–0,5 %/h; 1,5 %/h o más es problema. */
    fun drainVerdict(perHour: Double?): DrainVerdict = when {
        perHour == null -> DrainVerdict.SIN_DATOS
        perHour < 0.3 -> DrainVerdict.EXCELENTE
        perHour < 0.8 -> DrainVerdict.NORMAL
        perHour < 1.5 -> DrainVerdict.ALTO
        else -> DrainVerdict.SEVERO
    }

    fun perHour(fromLevel: Int, toLevel: Int, minutes: Long): Double? {
        if (minutes < 5) return null
        val used = (fromLevel - toLevel).toDouble()
        return used / (minutes / 60.0)
    }

    /** Puntuación de cuidado 0–100 a partir del historial de cargas registrado. */
    fun careScore(
        charges: Int,
        chargesOver95: Int,
        hoursAt100PerDay: Double,
        hotCharges: Int,
        maxTempC: Double,
        lowStartCharges: Int,
        longNightCharges: Int
    ): CareScore {
        if (charges == 0) {
            return CareScore(100, "Sin cargas registradas todavía", 0, emptyList())
        }
        val penalties = mutableListOf<CarePenalty>()
        val pOver = (20.0 * chargesOver95 / charges).roundToInt()
        if (pOver > 0) penalties += CarePenalty(
            "Cargar al 100%",
            "El ${(100.0 * chargesOver95 / charges).roundToInt()}% de tus últimas $charges cargas pasó del 95%.",
            -pOver
        )
        val pTime = (hoursAt100PerDay * 6).roundToInt().coerceIn(0, 15)
        if (pTime > 0) penalties += CarePenalty(
            "Tiempo al 100%",
            "Unas ${fmt1(hoursAt100PerDay)} h al día conectado al 100% (últimos 7 días).",
            -pTime
        )
        val pHeat = (12.0 * hotCharges / charges).roundToInt()
        if (pHeat > 0) penalties += CarePenalty(
            "Calor al cargar",
            "$hotCharges de $charges cargas llegaron a 40 °C o más. Máxima: ${fmt1(maxTempC)} °C.",
            -pHeat
        )
        val pLow = (8.0 * lowStartCharges / charges).roundToInt()
        if (pLow > 0) penalties += CarePenalty(
            "Batería muy baja",
            "$lowStartCharges de $charges cargas empezaron al 10% o menos.",
            -pLow
        )
        val pNight = (10.0 * longNightCharges / charges).roundToInt()
        if (pNight > 0) penalties += CarePenalty(
            "Cargas largas por la noche",
            "$longNightCharges de $charges cargas duraron 3 horas o más por la noche.",
            -pNight
        )
        val score = (100 + penalties.sumOf { it.points }).coerceIn(0, 100)
        val label = when {
            score >= 85 -> "Excelente cuidado"
            score >= 70 -> "Buen cuidado"
            score >= 50 -> "Podría mejorar"
            else -> "Necesita cuidado"
        }
        return CareScore(score, label, charges, penalties)
    }

    /** Reparte el % usado entre apps según tiempo de pantalla + fondo ponderado.
     *  Es una estimación basada en tiempo de uso, no una lectura exacta de Android. */
    fun estimateApps(
        raw: List<AppUsage>,
        usedPercent: Double,
        capacityMah: Int
    ): List<AppUsage> {
        val weights = raw.map { it.fgMinutes + it.bgMinutes * 0.25 }
        val total = weights.sum()
        if (total <= 0.0 || usedPercent <= 0.0) {
            return raw.map { it.copy(estPercent = 0.0, estMah = 0) }
        }
        return raw.mapIndexed { i, app ->
            val pct = usedPercent * weights[i] / total
            app.copy(estPercent = pct, estMah = (capacityMah * pct / 100.0).roundToInt())
        }.sortedByDescending { it.estPercent }
    }

    fun median(values: List<Int>): Int? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // ---- Formato (español, coma decimal) ----
    fun fmt1(v: Double): String = String.format(Locale("es"), "%.1f", v)
    fun fmt2(v: Double): String = String.format(Locale("es"), "%.2f", v)
    fun fmtInt(v: Int): String = String.format(Locale("es"), "%,d", v)
    fun fmtDuration(minutes: Long): String {
        val m = minutes.coerceAtLeast(0)
        val h = m / 60
        val r = m % 60
        return if (h > 0) "$h h $r m" else "$r m"
    }
    fun fmtDateTime(time: Long): String =
        SimpleDateFormat("d MMM, HH:mm", Locale("es")).format(Date(time))
    fun fmtTime(time: Long): String =
        SimpleDateFormat("HH:mm", Locale("es")).format(Date(time))
    fun fmtDay(time: Long): String =
        SimpleDateFormat("EEE d MMM", Locale("es")).format(Date(time))
}
