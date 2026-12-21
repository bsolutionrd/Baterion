package com.baterion.app.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Cálculos puros de Baterion. Nada aquí inventa datos: si falta la lectura, devuelve null. */
object Calc {

    /** Porcentaje de salud crudo, sin tope (solo para detectar cálculos imposibles). */
    fun healthPercentRaw(realMah: Int, capacityMah: Int): Double? =
        if (capacityMah > 0 && realMah > 0) realMah * 100.0 / capacityMah else null

    /** Salud real con tope del 100%: ninguna batería supera su capacidad original. */
    fun healthPercent(realMah: Int, capacityMah: Int): Double? =
        healthPercentRaw(realMah, capacityMah)?.coerceAtMost(100.0)

    /**
     * Corrección de no-linealidad del medidor: el porcentaje que muestra el
     * teléfono va por debajo de la fracción real del contador (reserva de
     * margen del fuel gauge), así que el nivel efectivo es nivel + delta.
     * Anclas calibradas con lecturas reales de un Galaxy S25+ cuya capacidad
     * real es 4.799 mAh: al 23% el contador era ~1.155 mAh (delta 1,07) y
     * al 60% era 2.928 mAh (delta 1,01); al 100% el contador es la
     * capacidad misma (delta 0). Bajo el 30% la corrección es fuerte en
     * proporción, sobre el 80% se desvanece.
     */
    fun gaugeDeltaPoints(level: Int): Double {
        val anchors = listOf(
            0 to 2.0, 10 to 1.6, 23 to 1.07, 40 to 1.03,
            60 to 1.01, 80 to 0.6, 90 to 0.3, 100 to 0.0
        )
        val l = level.coerceIn(0, 100)
        for (i in 1 until anchors.size) {
            val (x1, y1) = anchors[i]
            if (l <= x1) {
                val (x0, y0) = anchors[i - 1]
                return y0 + (y1 - y0) * (l - x0) / (x1 - x0)
            }
        }
        return 0.0
    }

    /**
     * Estimación inmediata de capacidad desde el contador y el nivel actual,
     * disponible desde la primera apertura a cualquier nivel, con la
     * corrección de no-linealidad de [gaugeDeltaPoints]. Sin contador no hay
     * número: devuelve null y la UI lo explica. Resultados fuera del
     * 50–110% de la capacidad original se descartan por imposibles.
     */
    fun instantCapacityMah(counterMah: Int?, level: Int, capacityMah: Int): Int? {
        if (counterMah == null || counterMah <= 0 || capacityMah <= 0) return null
        if (level !in 1..100) return null
        val effective = level + gaugeDeltaPoints(level)
        val est = (counterMah * 100.0 / effective).roundToInt()
        return if (est in (capacityMah / 2)..(capacityMah * 110 / 100)) est else null
    }

    /** Confianza de la estimación inmediata según el nivel al que se leyó. */
    fun instantConfidence(level: Int): String = when {
        level >= 80 -> "media"
        level >= 30 -> "media-baja"
        else -> "baja"
    }

    /**
     * Estimación de capacidad desde una carga: solo cargas grandes (ganancia
     * ≥60 puntos) que terminan alto (nivel final ≥90%), y solo si el resultado
     * cae entre el 60% y el 105% de la capacidad original configurada.
     */
    fun chargeEstimateMah(
        counterStartMah: Int, counterNowMah: Int?,
        fromLevel: Int, toLevel: Int, capacityMah: Int
    ): Int? {
        val gainedPct = toLevel - fromLevel
        if (gainedPct < 60 || toLevel < 90) return null
        if (counterStartMah <= 0 || counterNowMah == null || capacityMah <= 0) return null
        val gainedMah = counterNowMah - counterStartMah
        if (gainedMah <= 0) return null
        val est = (gainedMah * 100.0 / gainedPct).roundToInt()
        return if (est in (capacityMah * 60 / 100)..(capacityMah * 105 / 100)) est else null
    }

    /**
     * Combina los métodos de salud con jerarquía: las lecturas al 100% mandan,
     * las estimaciones al cargar corroboran y la provisional solo vale si no
     * hay nada más. La confianza se dice tal cual es.
     */
    fun combineHealth(
        fullReadingsMah: List<Int>,
        estimatesMah: List<Int>,
        provisionalMah: Int?,
        capacityMah: Int,
        provisionalConfidence: String = "baja"
    ): HealthCombination {
        val medianFull = median(fullReadingsMah.take(7))
        val medianEst = median(estimatesMah.take(5))
        val realMah = medianFull ?: medianEst ?: provisionalMah
        val provisional = medianFull == null && medianEst == null && provisionalMah != null
        val confidence = when {
            medianFull != null && fullReadingsMah.size >= 3 ->
                "Confianza alta · ${fullReadingsMah.size.coerceAtMost(7)} lecturas al 100%"
            medianFull != null && medianEst != null -> {
                val pf = healthPercent(medianFull, capacityMah) ?: 0.0
                val pe = healthPercent(medianEst, capacityMah) ?: 0.0
                if (kotlin.math.abs(pf - pe) <= 2.0)
                    "Confianza alta · lecturas y estimaciones coinciden"
                else
                    "Confianza media · las estimaciones difieren de las lecturas al 100%"
            }
            medianFull != null ->
                "Confianza media · ${fullReadingsMah.size} " +
                    if (fullReadingsMah.size == 1) "lectura al 100%" else "lecturas al 100%"
            medianEst != null ->
                "Confianza media · estimación de ${estimatesMah.size.coerceAtMost(5)} " +
                    if (estimatesMah.size == 1) "carga grande" else "cargas grandes"
            provisional ->
                "Estimación inmediata desde el contador de carga · confianza " +
                    "$provisionalConfidence: se afina con cada carga completa"
            else ->
                "Este teléfono no expone el contador de carga, así que no hay " +
                    "número hasta la primera carga completa"
        }
        val raw = realMah?.let { healthPercentRaw(it, capacityMah) }
        return HealthCombination(
            realMah = realMah,
            percent = realMah?.let { healthPercent(it, capacityMah) },
            rawPercent = raw,
            overCap = (raw ?: 0.0) > 100.0,
            provisional = provisional,
            confidence = confidence
        )
    }

    /**
     * Alerta de límite de carga: una vez por sesión de carga al llegar al
     * porcentaje elegido. Si el usuario sube el límite por encima del ya
     * avisado, se rearma para ese nuevo límite; bajarlo no repite el aviso.
     */
    fun shouldFireChargeLimit(
        enabled: Boolean, charging: Boolean, level: Int,
        limitPct: Int, firedAtPct: Int
    ): Boolean = enabled && charging && limitPct in 1..100 && level >= limitPct &&
        (firedAtPct < 0 || limitPct > firedAtPct)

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

    /**
     * Segundos de pantalla encendida entre [fromMs] y [toMs] desde los
     * eventos reales de pantalla del sistema (encendida = true).
     *
     * Antes se muestreaba cada minuto y todo el hueco entre lecturas se
     * atribuía al estado del momento de leer: si el monitor se dormía o
     * Android lo retrasaba, se perdían minutos reales (22 min menos que
     * Samsung en un S25+). Con eventos no hay huecos que perder.
     *
     * El estado inicial se deduce del primer evento si no se conoce: si lo
     * primero es un apagado, la pantalla venía encendida desde [fromMs]
     * (sesión que cruza la desconexión), y al revés. Sin eventos se usa
     * [initialOn] (estado actual) para todo el tramo; si tampoco se conoce,
     * devuelve null y no se inventa el número.
     */
    fun screenOnSeconds(
        events: List<Pair<Long, Boolean>>,
        fromMs: Long,
        toMs: Long,
        initialOn: Boolean? = null
    ): Long? {
        if (toMs <= fromMs) return 0L
        val inWindow = events
            .filter { it.first in fromMs..toMs }
            .sortedBy { it.first }
        if (inWindow.isEmpty()) {
            return initialOn?.let { if (it) (toMs - fromMs) / 1000L else 0L }
        }
        var on = initialOn ?: !inWindow.first().second
        var cursor = fromMs
        var totalMs = 0L
        for ((time, state) in inWindow) {
            if (state == on) continue
            if (on) totalMs += time - cursor
            on = state
            cursor = time
        }
        if (on) totalMs += toMs - cursor
        return totalMs / 1000L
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
