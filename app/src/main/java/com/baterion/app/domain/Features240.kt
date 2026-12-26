package com.baterion.app.domain

import java.util.Calendar

/**
 * Lógica pura de las funciones 2.4.0 (bloque A). Sin Android: solo
 * números y fechas epoch ms, para poder probarla en tests JVM.
 *
 * Regla de la casa, igual que [Calc]: nada se inventa. Si los datos no
 * alcanzan, la función devuelve null (o el campo concreto en null) y la
 * UI lo dice. Donde se usa una suposición típica (AOD, datos móviles,
 * brillo) el resultado lo marca con `assumed*`/`isEstimate` para que la
 * UI lo etiquete como estimación, nunca como medición.
 */
object Features240 {

    private const val DAY_MS = 24L * 3600_000L

    /** Días por mes medio (365,25 / 12), para pasar días a meses. */
    const val DAYS_PER_MONTH = 30.4375

    // ---- 1. Ahorro del límite de carga: ciclos → meses de vida extra ----

    data class LimitSavings(
        /** Ciclos equivalentes no cargados gracias al límite. */
        val savedCycles: Double,
        /** Ritmo de uso usado en la estimación (ciclos por día). */
        val cyclesPerDay: Double,
        /** Días de uso equivalentes a los ciclos ahorrados. */
        val daysExtra: Double,
        /** Meses de vida extra estimados (daysExtra / [DAYS_PER_MONTH]). */
        val monthsExtra: Double
    )

    /**
     * Meses de vida extra estimados por los ciclos que el límite evitó
     * cargar. Es una equivalencia simple y etiquetada como estimación:
     * los ciclos ahorrados duran lo que tardarías en gastar ese mismo
     * número de ciclos a tu ritmo actual ([cyclesPerDay], p. ej. desde
     * `Calc.cyclesOutlook`). Sin ritmo conocido devuelve null: sin saber
     * cuánto usas el teléfono, «meses» sería un número inventado.
     * [savedCycles] en 0 devuelve 0 meses (eso sí es un dato).
     */
    fun limitSavings(savedCycles: Double, cyclesPerDay: Double?): LimitSavings? {
        if (savedCycles.isNaN() || savedCycles < 0.0) return null
        if (cyclesPerDay == null || cyclesPerDay.isNaN() || cyclesPerDay <= 0.0) {
            return null
        }
        val days = savedCycles / cyclesPerDay
        return LimitSavings(
            savedCycles = savedCycles,
            cyclesPerDay = cyclesPerDay,
            daysExtra = days,
            monthsExtra = days / DAYS_PER_MONTH
        )
    }

    // ---- 2. Cargador degradado: vatios máximos de antes vs recientes ----

    /** Caída de potencia (%) desde la que se sospecha degradación. */
    const val CHARGER_DEGRADED_DROP_PERCENT = 20.0

    data class ChargerDegradation(
        /** Mediana de vatios máximos de las cargas antiguas comparables. */
        val baselineWatts: Double,
        /** Mediana de vatios máximos de las cargas recientes. */
        val recentWatts: Double,
        /** Caída frente a la base, en % (negativo = ahora carga mejor). */
        val dropPercent: Double,
        /** true si la caída llega a [CHARGER_DEGRADED_DROP_PERCENT]. */
        val degraded: Boolean,
        val baselineCount: Int,
        val recentCount: Int
    )

    /**
     * ¿El cargador/cable rinde menos que antes? [maxWattsHistory] son los
     * vatios máximos de cada carga comparable, en orden cronológico (el
     * último es el más reciente). Se comparan las [recentCount] últimas
     * contra todas las anteriores, por medianas para que una carga rara
     * (calor, nivel alto) no acuse a nadie.
     *
     * Hacen falta al menos 3 cargas de base y 2 recientes; si no, null
     * (sin historial no se acusa a ningún cargador). Android no
     * identifica el cargador: si el usuario cambió de cargador, la
     * «degradación» puede ser simplemente otro cargador más lento, y la
     * UI debe decirlo así.
     */
    fun chargerDegradation(
        maxWattsHistory: List<Double>,
        recentCount: Int = 3
    ): ChargerDegradation? {
        if (recentCount !in 2..5) return null
        val recentN = recentCount
        val valid = maxWattsHistory.filter { !it.isNaN() && it > 0.0 && it <= 150.0 }
        if (valid.size < recentN + 3) return null
        val baseline = valid.dropLast(recentN)
        val recent = valid.takeLast(recentN)
        val baselineMedian = medianOf(baseline) ?: return null
        val recentMedian = medianOf(recent) ?: return null
        if (baselineMedian <= 0.0) return null
        val drop = (baselineMedian - recentMedian) / baselineMedian * 100.0
        return ChargerDegradation(
            baselineWatts = baselineMedian,
            recentWatts = recentMedian,
            dropPercent = drop,
            degraded = drop >= CHARGER_DEGRADED_DROP_PERCENT,
            baselineCount = baseline.size,
            recentCount = recent.size
        )
    }

    // ---- 3. Temperatura por día ----

    /** Muestra de temperatura: instante, °C y si estaba cargando. */
    data class TempSample(val timeMs: Long, val tempC: Double, val charging: Boolean)

    enum class TempCause(val label: String) {
        SIN_CALOR("Sin calor notable"),
        CARGA("Probable: calor al cargar"),
        USO_O_AMBIENTE("Probable: uso intenso o ambiente caluroso")
    }

    data class DayTemperature(
        val year: Int,
        /** Mes 1–12. */
        val month: Int,
        val day: Int,
        val samples: Int,
        val maxTempC: Double,
        val avgTempC: Double,
        /** Muestras a 40 °C o más. */
        val hotSamples: Int,
        /** De las muestras calientes, cuántas eran cargando. */
        val hotWhileCharging: Int,
        /** Causa probable, siempre etiquetada como probable. */
        val cause: TempCause
    )

    /**
     * Agrupa las muestras por día natural (zona horaria del teléfono):
     * máxima, promedio y causa probable del calor. La causa es una
     * inferencia etiquetada: si la mayoría de las muestras calientes
     * (≥40 °C) fueron cargando, apunta a la carga; si no, a uso o
     * ambiente. Sin muestras calientes no se inventa causa.
     * Días ordenados de más antiguo a más reciente.
     */
    fun temperatureByDay(samples: List<TempSample>): List<DayTemperature> {
        val valid = samples.filter {
            it.timeMs > 0L && !it.tempC.isNaN() && it.tempC in -20.0..80.0
        }
        if (valid.isEmpty()) return emptyList()
        val byDay = valid.groupBy {
            val cal = Calendar.getInstance().apply { timeInMillis = it.timeMs }
            Triple(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        }
        return byDay.entries
            .sortedWith(compareBy({ it.key.first }, { it.key.second }, { it.key.third }))
            .map { (ymd, daySamples) ->
                val hot = daySamples.filter { it.tempC >= 40.0 }
                val hotCharging = hot.count { it.charging }
                val cause = when {
                    hot.isEmpty() -> TempCause.SIN_CALOR
                    hotCharging * 2 >= hot.size -> TempCause.CARGA
                    else -> TempCause.USO_O_AMBIENTE
                }
                DayTemperature(
                    year = ymd.first, month = ymd.second, day = ymd.third,
                    samples = daySamples.size,
                    maxTempC = daySamples.maxOf { it.tempC },
                    avgTempC = daySamples.map { it.tempC }.average(),
                    hotSamples = hot.size,
                    hotWhileCharging = hotCharging,
                    cause = cause
                )
            }
    }

    // ---- 4. ¿Me alcanza para el día? ----

    enum class DayReach(val label: String) {
        ALCANZA("Te alcanza"),
        JUSTO("Justo"),
        NO_ALCANZA("No te alcanza")
    }

    data class DayReachResult(
        val verdict: DayReach,
        /** Nivel proyectado a la hora objetivo (puede ser negativo). */
        val projectedLevel: Double,
        val hoursAhead: Double,
        val ratePerHour: Double,
        /** Horas que dura la carga actual a ese ritmo. */
        val hoursLeft: Double,
        /** Margen en horas: positivo sobra, negativo falta. */
        val marginHours: Double
    )

    /**
     * ¿Llega la batería a la hora objetivo? [hoursAhead] es el tiempo
     * hasta esa hora y [ratePerHour] el ritmo real (%/h, p. ej. el típico
     * de `Calc.typicalRatePerHour`). Sin ritmo válido devuelve null.
     *
     * Veredicto según el nivel proyectado y la reserva que se quiere
     * conservar ([reservePct], 10 por defecto): ALCANZA si sobra más de
     * la reserva + 10 puntos, JUSTO si llega entre 0 y ese margen, y
     * NO_ALCANZA si se acaba antes (proyección negativa, se dice tal
     * cual).
     */
    fun reachesUntil(
        level: Int,
        ratePerHour: Double?,
        hoursAhead: Double,
        reservePct: Double = 10.0
    ): DayReachResult? {
        if (level !in 0..100) return null
        if (ratePerHour == null || ratePerHour.isNaN() ||
            ratePerHour <= 0.0 || ratePerHour > 40.0
        ) return null
        if (hoursAhead.isNaN() || hoursAhead <= 0.0 || hoursAhead > 48.0) return null
        val reserve = reservePct.coerceIn(0.0, 50.0)
        val projected = level - ratePerHour * hoursAhead
        val verdict = when {
            projected < 0.0 -> DayReach.NO_ALCANZA
            projected <= reserve + 10.0 -> DayReach.JUSTO
            else -> DayReach.ALCANZA
        }
        val hoursLeft = level / ratePerHour
        return DayReachResult(
            verdict = verdict,
            projectedLevel = projected,
            hoursAhead = hoursAhead,
            ratePerHour = ratePerHour,
            hoursLeft = hoursLeft,
            marginHours = hoursLeft - hoursAhead
        )
    }

    // ---- 5. Batería baja inteligente ----

    data class SmartLowBattery(
        val level: Int,
        val ratePerHour: Double,
        /** Horas restantes estimadas al ritmo actual. */
        val hoursLeft: Double,
        val shouldWarn: Boolean,
        /** Motivo legible del aviso o de no avisar todavía. */
        val reasonLabel: String
    )

    /**
     * Aviso de batería baja por tiempo, no solo por porcentaje: avisa si
     * el nivel ya es bajo ([warnBelowLevel]) o si al ritmo actual quedan
     * menos de [warnBelowHours] horas, aunque el porcentaje parezca
     * cómodo (p. ej. 30% drenando a 20 %/h son hora y media). Sin ritmo
     * válido devuelve null y manda el aviso clásico por porcentaje.
     */
    fun smartLowBattery(
        level: Int,
        ratePerHour: Double?,
        warnBelowHours: Double = 2.0,
        warnBelowLevel: Int = 20
    ): SmartLowBattery? {
        if (level !in 0..100) return null
        if (ratePerHour == null || ratePerHour.isNaN() ||
            ratePerHour <= 0.0 || ratePerHour > 40.0
        ) return null
        val hoursLeft = level / ratePerHour
        val warnHours = warnBelowHours.coerceIn(0.25, 12.0)
        val lowLevel = level <= warnBelowLevel.coerceIn(1, 50)
        val lowTime = hoursLeft <= warnHours
        val reason = when {
            lowLevel && lowTime ->
                "Nivel bajo y menos de ${fmtHours(warnHours)} al ritmo actual"
            lowLevel -> "Nivel bajo"
            lowTime -> "Menos de ${fmtHours(warnHours)} al ritmo actual"
            else -> "Sin aviso todavía"
        }
        return SmartLowBattery(
            level = level,
            ratePerHour = ratePerHour,
            hoursLeft = hoursLeft,
            shouldWarn = lowLevel || lowTime,
            reasonLabel = reason
        )
    }

    private fun fmtHours(hours: Double): String =
        if (hours == 1.0) "1 h" else "${trimNum(hours)} h"

    private fun trimNum(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString()
        else String.format(java.util.Locale("es"), "%.1f", v)

    // ---- 6. Consumo por hora del día ----

    /** Muestra de nivel: instante, % y si estaba cargando. */
    data class LevelSample(
        val timeMs: Long,
        val level: Int,
        val charging: Boolean = false
    )

    data class HourlyConsumption(
        /** Hora del día 0–23. */
        val hour: Int,
        /** %/h estimado en esa hora; null si no hay intervalos válidos. */
        val ratePerHour: Double?,
        /** Intervalos entre muestras que aportaron a esta hora. */
        val intervals: Int,
        val totalDropPoints: Double,
        val totalHours: Double
    )

    /**
     * Consumo estimado por hora del día (24 valores, 0–23) desde las
     * muestras de nivel guardadas. Cada intervalo entre muestras
     * consecutivas reparte su caída entre las horas que cruza, en
     * proporción al tiempo en cada una.
     *
     * Honestidad: se descartan intervalos cargando, con subida de nivel
     * (carga no vista), de menos de 5 minutos (ruido del medidor), de
     * más de 3 horas (no se sabe cuándo bajó) o con ritmo imposible
     * (>40 %/h). Las horas sin intervalos válidos van con
     * [HourlyConsumption.ratePerHour] en null, nunca con un 0 inventado.
     */
    fun consumptionByHourOfDay(samples: List<LevelSample>): List<HourlyConsumption> {
        val drop = DoubleArray(24)
        val hours = DoubleArray(24)
        val intervals = IntArray(24)
        val sorted = samples
            .filter { it.timeMs > 0L && it.level in 0..100 }
            .sortedBy { it.timeMs }
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val curr = sorted[i]
            val dtMs = curr.timeMs - prev.timeMs
            if (dtMs < 5L * 60_000L || dtMs > 3L * 3600_000L) continue
            if (prev.charging || curr.charging) continue
            val used = prev.level - curr.level
            if (used < 0) continue
            val dtHours = dtMs / 3600_000.0
            if (used / dtHours > 40.0) continue
            // Reparte el intervalo entre las horas naturales que cruza.
            var cursor = prev.timeMs
            val touched = mutableSetOf<Int>()
            while (cursor < curr.timeMs) {
                val cal = Calendar.getInstance().apply { timeInMillis = cursor }
                val hour = cal.get(Calendar.HOUR_OF_DAY)
                val nextHour = Calendar.getInstance().apply {
                    timeInMillis = cursor
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    add(Calendar.HOUR_OF_DAY, 1)
                }.timeInMillis
                // Guardia ante cambios de hora (DST): nunca retroceder.
                val safeNext = if (nextHour > cursor) nextHour
                else cursor + 3600_000L
                val segmentEnd = minOf(safeNext, curr.timeMs)
                val segmentHours = (segmentEnd - cursor) / 3600_000.0
                if (segmentHours > 0.0) {
                    hours[hour] += segmentHours
                    drop[hour] += used * (segmentHours / dtHours)
                    touched += hour
                }
                cursor = segmentEnd
            }
            for (hour in touched) intervals[hour]++
        }
        return (0..23).map { hour ->
            HourlyConsumption(
                hour = hour,
                ratePerHour = if (hours[hour] > 0.0) drop[hour] / hours[hour] else null,
                intervals = intervals[hour],
                totalDropPoints = drop[hour],
                totalHours = hours[hour]
            )
        }
    }

    // ---- 7. Ranking semanal vs semana anterior ----

    data class WeeklyRankingItem(
        val label: String,
        /** % de esta semana (0 si no aparece). */
        val currentPercent: Double,
        /** % de la semana anterior (0 si no aparecía). */
        val previousPercent: Double,
        /** Diferencia en puntos: positivo = subió. */
        val deltaPoints: Double,
        /** No estaba la semana anterior. */
        val isNew: Boolean,
        /** Estaba y ya no aparece esta semana. */
        val disappeared: Boolean
    )

    /**
     * Ranking de la semana contra la anterior: une las etiquetas de
     * ambas listas (label → %), calcula el delta en puntos y ordena de
     * mayor subida a mayor bajada (desempate: mayor % actual, luego
     * etiqueta). Lo que falta en una semana cuenta como 0 y se marca
     * [WeeklyRankingItem.isNew] o [WeeklyRankingItem.disappeared] para
     * que la UI no lo presente como una subida/bajada normal.
     * Porcentajes inválidos (negativos, NaN) se descartan.
     */
    fun weeklyRanking(
        current: Map<String, Double>,
        previous: Map<String, Double>
    ): List<WeeklyRankingItem> {
        fun clean(map: Map<String, Double>): Map<String, Double> =
            map.filterKeys { it.isNotBlank() }
                .filterValues { !it.isNaN() && it >= 0.0 }
        val cur = clean(current)
        val prev = clean(previous)
        return (cur.keys + prev.keys).map { label ->
            val c = cur[label] ?: 0.0
            val p = prev[label] ?: 0.0
            WeeklyRankingItem(
                label = label,
                currentPercent = c,
                previousPercent = p,
                deltaPoints = c - p,
                isNew = label !in prev,
                disappeared = label !in cur
            )
        }.sortedWith(
            compareByDescending<WeeklyRankingItem> { it.deltaPoints }
                .thenByDescending { it.currentPercent }
                .thenBy { it.label }
        )
    }

    // ---- 8. Costo del Always On Display por día ----

    /** Rango típico asumido del AOD cuando no hay ritmo medido (%/h). */
    const val AOD_ASSUMED_RATE_LOW_PER_HOUR = 0.5
    const val AOD_ASSUMED_RATE_HIGH_PER_HOUR = 1.0

    data class AodCost(
        val hoursPerDay: Double,
        /** % de batería al día (valor central de la estimación). */
        val percentPerDay: Double,
        val percentPerDayLow: Double,
        val percentPerDayHigh: Double,
        /** Ciclos equivalentes al mes que suma ese gasto. */
        val equivalentCyclesPerMonth: Double,
        /** true si se usó el rango típico y no un ritmo medido. */
        val assumedRate: Boolean
    )

    /**
     * Costo estimado del Always On Display: horas encendido al día por
     * su ritmo (%/h). Si se pasa un ritmo medido en este teléfono se usa
     * ese; si no, el rango típico [AOD_ASSUMED_RATE_LOW_PER_HOUR]–
     * [AOD_ASSUMED_RATE_HIGH_PER_HOUR] %/h, marcado como asumido: el
     * gasto real depende de la pantalla y de lo que muestre el AOD.
     */
    fun aodDailyCost(hoursPerDay: Double, aodRatePerHour: Double? = null): AodCost? {
        if (hoursPerDay.isNaN() || hoursPerDay <= 0.0 || hoursPerDay > 24.0) {
            return null
        }
        if (aodRatePerHour != null &&
            (aodRatePerHour.isNaN() || aodRatePerHour <= 0.0 || aodRatePerHour > 10.0)
        ) return null
        val low = (aodRatePerHour ?: AOD_ASSUMED_RATE_LOW_PER_HOUR) * hoursPerDay
        val high = (aodRatePerHour ?: AOD_ASSUMED_RATE_HIGH_PER_HOUR) * hoursPerDay
        val mid = (low + high) / 2.0
        return AodCost(
            hoursPerDay = hoursPerDay,
            percentPerDay = mid,
            percentPerDayLow = low,
            percentPerDayHigh = high,
            equivalentCyclesPerMonth = mid * DAYS_PER_MONTH / 100.0,
            assumedRate = aodRatePerHour == null
        )
    }

    // ---- 9. Datos móviles vs Wi-Fi ----

    /**
     * Extra típico asumido de los datos móviles frente a Wi-Fi (%/h de
     * uso) cuando no hay ritmos medidos en este teléfono. Estimación
     * gruesa: depende de la señal; con mala cobertura es mucho más.
     */
    const val MOBILE_ASSUMED_EXTRA_PER_HOUR = 1.5

    data class NetworkCost(
        val hoursMobilePerDay: Double,
        /** % al día en datos móviles; null si no se dieron ritmos medidos. */
        val mobilePercentPerDay: Double?,
        /** % al día que gastaría ese mismo uso en Wi-Fi; null sin ritmos. */
        val wifiPercentPerDay: Double?,
        /** Puntos extra al día por usar datos móviles en vez de Wi-Fi. */
        val extraPercentPerDay: Double,
        /** Ciclos equivalentes al mes que suma ese extra. */
        val extraCyclesPerMonth: Double,
        /** true si el extra salió de la suposición típica. */
        val assumedDelta: Boolean
    )

    /**
     * Estimación datos móviles vs Wi-Fi para [hoursMobilePerDay] horas
     * de uso con datos. Con ambos ritmos medidos (%/h en datos y en
     * Wi-Fi) calcula los totales y el extra real de este teléfono; sin
     * ritmos usa el extra típico asumido y deja los totales en null (no
     * se inventa el gasto total). Con un solo ritmo devuelve null:
     * media medición no da comparación.
     */
    fun mobileVsWifiCost(
        hoursMobilePerDay: Double,
        mobileRatePerHour: Double? = null,
        wifiRatePerHour: Double? = null
    ): NetworkCost? {
        if (hoursMobilePerDay.isNaN() ||
            hoursMobilePerDay <= 0.0 || hoursMobilePerDay > 24.0
        ) return null
        if ((mobileRatePerHour == null) != (wifiRatePerHour == null)) return null
        if (mobileRatePerHour != null && wifiRatePerHour != null) {
            val ratesOk = listOf(mobileRatePerHour, wifiRatePerHour).all {
                !it.isNaN() && it > 0.0 && it <= 40.0
            }
            if (!ratesOk) return null
            val mobile = mobileRatePerHour * hoursMobilePerDay
            val wifi = wifiRatePerHour * hoursMobilePerDay
            val extra = mobile - wifi
            return NetworkCost(
                hoursMobilePerDay = hoursMobilePerDay,
                mobilePercentPerDay = mobile,
                wifiPercentPerDay = wifi,
                extraPercentPerDay = extra,
                extraCyclesPerMonth = extra * DAYS_PER_MONTH / 100.0,
                assumedDelta = false
            )
        }
        val extra = MOBILE_ASSUMED_EXTRA_PER_HOUR * hoursMobilePerDay
        return NetworkCost(
            hoursMobilePerDay = hoursMobilePerDay,
            mobilePercentPerDay = null,
            wifiPercentPerDay = null,
            extraPercentPerDay = extra,
            extraCyclesPerMonth = extra * DAYS_PER_MONTH / 100.0,
            assumedDelta = true
        )
    }

    // ---- 10. Bajar el brillo un 20%: ahorro estimado ----

    /**
     * Fracción del consumo con pantalla encendida que se atribuye al
     * panel (el resto es procesador, radios, etc.). Suposición típica,
     * etiquetada: bajar el brillo no ahorra ese % del total, solo de
     * la parte del panel.
     */
    const val DISPLAY_SHARE_OF_SCREEN_ON = 0.6

    /** Rango típico asumido de consumo con pantalla encendida (%/h). */
    const val SCREEN_ON_ASSUMED_RATE_LOW_PER_HOUR = 6.0
    const val SCREEN_ON_ASSUMED_RATE_HIGH_PER_HOUR = 10.0

    data class BrightnessSaving(
        val screenOnHoursPerDay: Double,
        /** Reducción de brillo aplicada (20 = −20%). */
        val brightnessReductionPercent: Double,
        /** Puntos de batería ahorrados al día (valor central). */
        val percentSavedPerDay: Double,
        val percentSavedPerDayLow: Double,
        val percentSavedPerDayHigh: Double,
        /** Ciclos equivalentes al mes que se dejan de gastar. */
        val cyclesSavedPerMonth: Double,
        /** true si se usó el rango típico y no un ritmo medido. */
        val assumedRate: Boolean
    )

    /**
     * Ahorro estimado de bajar el brillo ([brightnessReductionPercent],
     * 20 por defecto): horas de pantalla × ritmo con pantalla encendida
     * × parte del panel ([DISPLAY_SHARE_OF_SCREEN_ON]) × reducción.
     * Con ritmo medido de este teléfono se usa ese; sin él, el rango
     * típico asumido, marcado como tal.
     */
    fun brightnessSaving(
        screenOnHoursPerDay: Double,
        screenRatePerHour: Double? = null,
        brightnessReductionPercent: Double = 20.0
    ): BrightnessSaving? {
        if (screenOnHoursPerDay.isNaN() ||
            screenOnHoursPerDay <= 0.0 || screenOnHoursPerDay > 24.0
        ) return null
        if (brightnessReductionPercent.isNaN() ||
            brightnessReductionPercent <= 0.0 || brightnessReductionPercent > 100.0
        ) return null
        if (screenRatePerHour != null &&
            (screenRatePerHour.isNaN() || screenRatePerHour <= 0.0 ||
                screenRatePerHour > 40.0)
        ) return null
        val factor = screenOnHoursPerDay * DISPLAY_SHARE_OF_SCREEN_ON *
            (brightnessReductionPercent / 100.0)
        val low = (screenRatePerHour ?: SCREEN_ON_ASSUMED_RATE_LOW_PER_HOUR) * factor
        val high = (screenRatePerHour ?: SCREEN_ON_ASSUMED_RATE_HIGH_PER_HOUR) * factor
        val mid = (low + high) / 2.0
        return BrightnessSaving(
            screenOnHoursPerDay = screenOnHoursPerDay,
            brightnessReductionPercent = brightnessReductionPercent,
            percentSavedPerDay = mid,
            percentSavedPerDayLow = low,
            percentSavedPerDayHigh = high,
            cyclesSavedPerMonth = mid * DAYS_PER_MONTH / 100.0,
            assumedRate = screenRatePerHour == null
        )
    }

    // ---- 11. Caída rápida de salud ----

    /** Lectura de salud: instante y porcentaje (0–100). */
    data class HealthReading(val timeMs: Long, val percent: Double)

    data class HealthDrop(
        /** true si cayó al menos el umbral dentro de la ventana. */
        val alert: Boolean,
        /** Mayor caída encontrada dentro de la ventana, en puntos. */
        val maxDropPoints: Double,
        val fromPercent: Double?,
        val toPercent: Double?,
        val fromTimeMs: Long?,
        val toTimeMs: Long?,
        /** Días entre las dos lecturas de la mayor caída. */
        val daysBetween: Double?,
        val readingsUsed: Int
    )

    /**
     * Caída rápida de salud: busca la mayor caída entre dos lecturas
     * separadas como mucho [windowDays] días y avisa si llega a
     * [thresholdPoints] puntos (3 en 30 días por defecto). Con menos de
     * 2 lecturas válidas devuelve null (sin datos no hay veredicto, ni
     * siquiera «todo bien»). La UI debe recordar que una sola lectura
     * ruidosa puede fingir una caída: conviene confirmarla con la
     * siguiente carga completa antes de alarmar.
     */
    fun rapidHealthDrop(
        readings: List<HealthReading>,
        thresholdPoints: Double = 3.0,
        windowDays: Int = 30
    ): HealthDrop? {
        if (thresholdPoints.isNaN() || thresholdPoints <= 0.0 || windowDays <= 0) {
            return null
        }
        val valid = readings
            .filter { it.timeMs > 0L && !it.percent.isNaN() && it.percent in 1.0..100.0 }
            .sortedBy { it.timeMs }
        if (valid.size < 2) return null
        val windowMs = windowDays.toLong() * DAY_MS
        var bestDrop = 0.0
        var bestFrom: HealthReading? = null
        var bestTo: HealthReading? = null
        for (i in valid.indices) {
            for (j in i + 1 until valid.size) {
                val dt = valid[j].timeMs - valid[i].timeMs
                if (dt > windowMs) break
                val drop = valid[i].percent - valid[j].percent
                if (drop > bestDrop) {
                    bestDrop = drop
                    bestFrom = valid[i]
                    bestTo = valid[j]
                }
            }
        }
        return HealthDrop(
            alert = bestDrop >= thresholdPoints - 1e-9,
            maxDropPoints = bestDrop,
            fromPercent = bestFrom?.percent,
            toPercent = bestTo?.percent,
            fromTimeMs = bestFrom?.timeMs,
            toTimeMs = bestTo?.timeMs,
            daysBetween = if (bestFrom != null && bestTo != null) {
                (bestTo.timeMs - bestFrom.timeMs) / DAY_MS.toDouble()
            } else null,
            readingsUsed = valid.size
        )
    }

    // ---- 12. Meta de salud ----

    data class HealthGoal(
        val currentPercent: Double,
        /** Meta: mantenerse en o sobre este % en la fecha objetivo. */
        val goalPercent: Double,
        val targetAtMs: Long,
        val monthsAhead: Double,
        /** Ritmo de desgaste usado (puntos por mes, positivo = pierde). */
        val declinePointsPerMonth: Double,
        /** Salud proyectada en la fecha objetivo al ritmo actual. */
        val projectedPercent: Double,
        /** true si la proyección llega a la meta. */
        val onTrack: Boolean,
        /** Margen en puntos: positivo sobra, negativo falta. */
        val marginPoints: Double,
        /**
         * Desgaste máximo por mes que aún cumple la meta. Negativo si ya
         * está bajo la meta: ni parando el desgaste se cumple sin mejorar.
         */
        val maxDeclinePerMonth: Double
    )

    /**
     * Meta de salud: «seguir sobre el [goalPercent]% el [targetAtMs]».
     * Proyecta la salud actual con el desgaste observado
     * ([declinePointsPerMonth], positivo = puntos que pierde al mes) y
     * dice si va en camino. Sin ritmo de desgaste devuelve null: sin
     * ritmo no hay proyección honesta. Fecha objetivo pasada o
     * porcentajes fuera de 1–100 también devuelven null.
     */
    fun healthGoal(
        currentPercent: Double,
        goalPercent: Double,
        nowMs: Long,
        targetAtMs: Long,
        declinePointsPerMonth: Double?
    ): HealthGoal? {
        if (currentPercent.isNaN() || currentPercent !in 1.0..100.0) return null
        if (goalPercent.isNaN() || goalPercent !in 1.0..100.0) return null
        if (nowMs <= 0L || targetAtMs <= nowMs) return null
        if (declinePointsPerMonth == null || declinePointsPerMonth.isNaN() ||
            declinePointsPerMonth < 0.0
        ) return null
        val monthsAhead = (targetAtMs - nowMs) / (DAYS_PER_MONTH * DAY_MS)
        val projected = (currentPercent - declinePointsPerMonth * monthsAhead)
            .coerceIn(0.0, 100.0)
        return HealthGoal(
            currentPercent = currentPercent,
            goalPercent = goalPercent,
            targetAtMs = targetAtMs,
            monthsAhead = monthsAhead,
            declinePointsPerMonth = declinePointsPerMonth,
            projectedPercent = projected,
            onTrack = projected >= goalPercent - 1e-9,
            marginPoints = projected - goalPercent,
            maxDeclinePerMonth = (currentPercent - goalPercent) / monthsAhead
        )
    }

    // ---- 13. Puerto sucio / mal contacto ----

    /** Conexión de enchufe: cuándo entró y cuándo salió (null = sigue). */
    data class PlugEvent(val pluggedAtMs: Long, val unpluggedAtMs: Long?)

    /** Una conexión se considera «corta» si dura menos que esto. */
    const val DIRTY_PORT_SHORT_MS = 2L * 60_000L

    /** Hueco máximo entre conexiones cortas para contarlas seguidas. */
    const val DIRTY_PORT_MAX_GAP_MS = 10L * 60_000L

    /** Conexiones cortas seguidas desde las que se sospecha del puerto. */
    const val DIRTY_PORT_MIN_CLUSTER = 4

    data class DirtyPort(
        /** true si hay una racha sospechosa de conexiones cortas. */
        val suspected: Boolean,
        /** Conexiones cortas totales en el historial dado. */
        val shortEvents: Int,
        /** Racha más larga de cortas sin desconexión larga entre medias. */
        val longestCluster: Int,
        val clusterStartMs: Long?,
        val clusterEndMs: Long?,
        /** Texto listo para la UI, siempre como sospecha, no certeza. */
        val reasonLabel: String
    )

    /**
     * Sospecha de puerto sucio o mal contacto: conexiones que se cortan
     * solas a los pocos segundos/minutos, una tras otra, sin una
     * desconexión larga entre medias (si el usuario desenchufó un buen
     * rato, la racha se rompe: eso es uso normal). Sospecha con
     * [DIRTY_PORT_MIN_CLUSTER] o más conexiones cortas seguidas.
     *
     * Es distinto del detector de cable de `Calc.cableFaultDetected`
     * (cortes en minutos, aviso inmediato): esto mira el patrón
     * acumulado para sugerir limpiar el puerto. Sin eventos devuelve
     * null; las conexiones aún abiertas no cuentan como cortas.
     */
    fun dirtyPortSuspect(events: List<PlugEvent>): DirtyPort? {
        val closed = events
            .filter {
                it.pluggedAtMs > 0L && it.unpluggedAtMs != null &&
                    it.unpluggedAtMs >= it.pluggedAtMs
            }
            .sortedBy { it.pluggedAtMs }
        if (closed.isEmpty()) return null
        val short = closed.filter {
            (it.unpluggedAtMs ?: it.pluggedAtMs) - it.pluggedAtMs < DIRTY_PORT_SHORT_MS
        }
        var longest = 0
        var longestStart: Long? = null
        var longestEnd: Long? = null
        var cluster = 0
        var clusterStart: Long? = null
        var prevEnd: Long? = null
        for (event in short) {
            val end = event.unpluggedAtMs ?: event.pluggedAtMs
            val gap = if (prevEnd == null) Long.MAX_VALUE
            else event.pluggedAtMs - prevEnd
            if (gap in 0..DIRTY_PORT_MAX_GAP_MS) {
                cluster++
            } else {
                cluster = 1
                clusterStart = event.pluggedAtMs
            }
            if (cluster > longest) {
                longest = cluster
                longestStart = clusterStart
                longestEnd = end
            }
            prevEnd = end
        }
        val suspected = longest >= DIRTY_PORT_MIN_CLUSTER
        return DirtyPort(
            suspected = suspected,
            shortEvents = short.size,
            longestCluster = longest,
            clusterStartMs = longestStart,
            clusterEndMs = longestEnd,
            reasonLabel = if (suspected) {
                "$longest conexiones cortas seguidas: puede ser el puerto " +
                    "sucio o mal contacto del cable"
            } else {
                "Sin patrón de mal contacto"
            }
        )
    }

    // ---- 14. Calibración debida ----

    data class CalibrationStatus(
        /** true si toca calibrar (≥ intervalo o nunca se calibró). */
        val due: Boolean,
        /** Días desde la última calibración; null si nunca consta. */
        val daysSince: Long?,
        val lastCalibrationAtMs: Long?,
        val intervalDays: Int,
        /** Cuándo toca la próxima; null si nunca se calibró (toca ya). */
        val nextDueAtMs: Long?
    )

    /**
     * ¿Toca calibrar? Cada [intervalDays] días (30 por defecto) desde la
     * última calibración. Si nunca consta una ([lastCalibrationAtMs]
     * null o ≤0), toca ya y [CalibrationStatus.daysSince] va en null:
     * no se inventa una fecha. Una fecha futura es un dato imposible y
     * devuelve null.
     */
    fun calibrationDue(
        lastCalibrationAtMs: Long?,
        nowMs: Long,
        intervalDays: Int = 30
    ): CalibrationStatus? {
        if (nowMs <= 0L || intervalDays <= 0) return null
        if (lastCalibrationAtMs == null || lastCalibrationAtMs <= 0L) {
            return CalibrationStatus(
                due = true,
                daysSince = null,
                lastCalibrationAtMs = null,
                intervalDays = intervalDays,
                nextDueAtMs = null
            )
        }
        if (lastCalibrationAtMs > nowMs) return null
        val daysSince = (nowMs - lastCalibrationAtMs) / DAY_MS
        return CalibrationStatus(
            due = daysSince >= intervalDays,
            daysSince = daysSince,
            lastCalibrationAtMs = lastCalibrationAtMs,
            intervalDays = intervalDays,
            nextDueAtMs = lastCalibrationAtMs + intervalDays.toLong() * DAY_MS
        )
    }

    // ---- Ayudantes ----

    private fun medianOf(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }
}
