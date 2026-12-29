package com.baterion.app.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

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

    /** Qué pasó con la sesión entre el estado guardado y la lectura actual. */
    enum class SessionTransition { NONE, PLUGGED_IN, UNPLUGGED, MISSED_CHARGE_CYCLE }

    /**
     * Reconciliación de sesiones (2.1.6). Manda el ENCHUFE (EXTRA_PLUGGED),
     * no el estado de carga: Samsung pasa a «sin cargar» al llegar al
     * límite de protección o al 100% aunque siga enchufado, y contar eso
     * como desconexión dejaba la sesión de uso corriendo toda la noche.
     * Si el monitor estuvo muerto durante una carga completa (guardado
     * «con batería» y ahora también, pero el nivel subió ≥5 puntos sobre
     * el último registrado, imposible descargando), hubo un ciclo de
     * carga perdido: la sesión de uso se reinicia en la detección, sin
     * inventar la hora exacta de desconexión.
     */
    fun sessionTransition(
        savedPluggedIn: Boolean, nowPluggedIn: Boolean,
        lastLevel: Int, level: Int
    ): SessionTransition = when {
        nowPluggedIn && !savedPluggedIn -> SessionTransition.PLUGGED_IN
        !nowPluggedIn && savedPluggedIn -> SessionTransition.UNPLUGGED
        !nowPluggedIn && !savedPluggedIn && lastLevel >= 0 &&
            level - lastLevel >= 5 -> SessionTransition.MISSED_CHARGE_CYCLE
        else -> SessionTransition.NONE
    }

    /**
     * Reparación de una sesión de uso ya dañada (2.1.6), desde las muestras
     * de nivel guardadas (hora, nivel). Devuelve el nuevo inicio
     * (hora, nivel) o null si la sesión parece sana:
     * - el nivel subió ≥5 puntos dentro de la sesión (hubo una carga que
     *   no se vio): el inicio pasa a la última muestra en el pico;
     * - el nivel se mantuvo en el nivel de desconexión ≥3 h sin bajar más
     *   de 1 punto y luego cayó ≥5 (estaba enchufado manteniendo el tope,
     *   p. ej. al 100% toda la noche, y la app lo contó como desconectado):
     *   el inicio pasa a la última muestra en el tope.
     * Es una aproximación honesta desde muestras reales, no una hora exacta.
     */
    fun sessionRepairStart(
        samples: List<Pair<Long, Int>>, unplugTime: Long,
        unplugLevel: Int, nowLevel: Int
    ): Pair<Long, Int>? {
        val inSession = samples.filter { it.first > unplugTime }
        if (inSession.isEmpty()) return null
        // Subida dentro de la sesión: carga no vista.
        var trough = unplugLevel
        var peakTime = 0L
        var peakLevel = 0
        for ((time, level) in inSession) {
            if (level < trough) trough = level
            if (level - trough >= 5 && level >= peakLevel) {
                peakLevel = level; peakTime = time
            }
        }
        if (peakTime > 0L && nowLevel <= peakLevel) return peakTime to peakLevel
        // Meseta en el tope: enchufado manteniendo el nivel.
        val plateau = inSession.takeWhile { it.second >= unplugLevel - 1 }
        val lastPlateau = plateau.lastOrNull { it.second >= unplugLevel }
        if (lastPlateau != null &&
            lastPlateau.first - unplugTime >= 3L * 3600_000L &&
            nowLevel <= unplugLevel - 5
        ) {
            return lastPlateau.first to unplugLevel
        }
        return null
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


    // ---- 2.1.0: predicción, viaje, salud mensual, cargador, alertas ----

    /**
     * «¿A qué hora se me acaba?» con el ritmo real desde la desconexión
     * (puntos usados / horas transcurridas). Sin al menos 30 minutos y
     * 2 puntos usados no hay predicción: devuelve null y la UI lo dice,
     * nunca un número inventado.
     */
    fun prediction(
        level: Int, unplugLevel: Int, unplugTime: Long, now: Long, charging: Boolean
    ): Prediction? {
        if (charging || unplugTime <= 0L || now <= unplugTime) return null
        val elapsedMin = (now - unplugTime) / 60000L
        val used = unplugLevel - level
        if (elapsedMin < 30 || used < 2 || level <= 0) return null
        val rate = used / (elapsedMin / 60.0)
        if (rate < 0.1 || rate > 40.0) return null
        val hoursLeft = level / rate
        return Prediction(
            ratePerHour = rate,
            hoursLeft = hoursLeft,
            emptyAt = now + (hoursLeft * 3600_000.0).roundToLong(),
            usedPercent = used,
            elapsedMin = elapsedMin
        )
    }

    /** Ritmo típico (%/h) de sesiones de uso pasadas: mediana, sin inventar. */
    fun typicalRatePerHour(sessionRates: List<Double>): Double? {
        val valid = sessionRates.filter { it in 0.1..40.0 }.sorted()
        if (valid.isEmpty()) return null
        val mid = valid.size / 2
        return if (valid.size % 2 == 1) valid[mid]
        else (valid[mid - 1] + valid[mid]) / 2.0
    }

    /**
     * Modo viaje: con el ritmo típico, ¿llega la carga a la hora objetivo?
     * [hoursAhead] es el tiempo hasta esa hora; el nivel proyectado puede
     * ser negativo (se acaba antes) y se dice tal cual.
     */
    fun travelEstimate(
        level: Int, hoursAhead: Double, typicalRatePerHour: Double?
    ): TravelEstimate? {
        if (typicalRatePerHour == null || typicalRatePerHour <= 0.0) return null
        if (hoursAhead <= 0.0 || level <= 0) return null
        val projected = level - typicalRatePerHour * hoursAhead
        val maxRate = level / hoursAhead
        return TravelEstimate(
            hoursAhead = hoursAhead,
            typicalRatePerHour = typicalRatePerHour,
            projectedLevel = projected,
            maxRatePerHour = maxRate,
            reaches = projected > 0.0,
            tight = projected in 0.0..15.0
        )
    }

    /**
     * Historial de salud mes a mes. Las lecturas firmes (carga completa)
     * y las estimadas/inmediatas se promedian por separado: mezclarlas
     * fingiría una precisión que la estimada no tiene.
     * [points] = (instante, porcentaje, esFirme).
     */
    fun monthlyHealth(points: List<Triple<Long, Double, Boolean>>): List<MonthHealth> {
        val byMonth = points
            .filter { it.second in 1.0..100.0 }
            .groupBy {
                val cal = Calendar.getInstance().apply { timeInMillis = it.first }
                cal.get(Calendar.YEAR) to (cal.get(Calendar.MONTH) + 1)
            }
        return byMonth.entries.sortedBy { it.key.first * 100 + it.key.second }
            .map { (ym, pts) ->
                val firm = pts.filter { it.third }.map { it.second }
                val est = pts.filter { !it.third }.map { it.second }
                MonthHealth(
                    year = ym.first, month = ym.second,
                    firmPercent = firm.takeIf { it.isNotEmpty() }?.average(),
                    firmCount = firm.size,
                    estimatedPercent = est.takeIf { it.isNotEmpty() }?.average(),
                    estimatedCount = est.size
                )
            }
    }

    /**
     * Detector de cargador malo: compara la carga actual con las cargas
     * anteriores de este mismo teléfono (potencia máxima, ritmo %/h y
     * temperatura máxima). Android no identifica el cargador ni el cable,
     * así que el veredicto es «más lento/caliente que tus cargas de
     * siempre», nunca «este cargador está dañado». Sin al menos 2 cargas
     * comparables lo dice: SIN_HISTORIAL.
     */
    fun chargerAssessment(
        charging: Boolean,
        level: Int,
        currentWatts: Double?,
        currentTempC: Double,
        currentRatePerHour: Double?,
        history: List<ChargeSessionInfo>
    ): ChargerAssessment {
        val comparable = history.filter {
            it.durationMin >= 20 && it.toLevel - it.fromLevel >= 15 && it.maxWatts > 0.0
        }
        val medianWatts = medianDouble(comparable.map { it.maxWatts })
        val medianRate = medianDouble(comparable.map {
            (it.toLevel - it.fromLevel) / (it.durationMin / 60.0)
        })
        val medianTemp = medianDouble(comparable.map { it.maxTempC })
        val verdict = when {
            comparable.size < 2 -> ChargerVerdict.SIN_HISTORIAL
            !charging -> ChargerVerdict.NO_CARGANDO
            else -> {
                // Sobre el 70% la potencia baja por protección: lento ahí
                // no acusa al cargador. El ritmo %/h sí se juzga hasta el 85%.
                val slowByWatts = currentWatts != null && medianWatts != null &&
                    level in 20..70 && currentWatts < 0.55 * medianWatts
                val slowByRate = currentRatePerHour != null && medianRate != null &&
                    level <= 85 && currentRatePerHour < 0.55 * medianRate
                val slow = slowByWatts || slowByRate
                val hot = currentTempC >= 42.0 ||
                    (currentTempC >= 40.0 && medianTemp != null &&
                        currentTempC >= medianTemp + 4.0)
                when {
                    slow && hot -> ChargerVerdict.LENTO_Y_CALIENTE
                    slow -> ChargerVerdict.LENTO
                    hot -> ChargerVerdict.CALIENTE
                    level > 70 && currentWatts != null && medianWatts != null &&
                        currentWatts < 0.55 * medianWatts -> ChargerVerdict.FUERA_DE_ZONA
                    else -> ChargerVerdict.NORMAL
                }
            }
        }
        return ChargerAssessment(
            verdict = verdict,
            comparableCharges = comparable.size,
            medianWatts = medianWatts,
            medianRatePerHour = medianRate,
            medianMaxTempC = medianTemp,
            currentRatePerHour = currentRatePerHour
        )
    }

    fun medianDouble(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }

    /** Texto del resumen de la mañana: cuánto bajó, %/h y veredicto. */
    fun morningSummaryText(
        fromLevel: Int, toLevel: Int, minutes: Long, perHour: Double
    ): String {
        val dropped = (fromLevel - toLevel).coerceAtLeast(0)
        return "Anoche tu batería bajó $dropped puntos, de $fromLevel% a $toLevel%, " +
            "en ${fmtDuration(minutes)} (${fmt1(perHour)} %/h en reposo). " +
            "${drainVerdict(perHour).label}."
    }

    /**
     * El resumen llega una vez por noche: al primer desbloqueo (pantalla
     * encendida) tras la noche o a la hora configurada, lo que pase
     * primero. Si la noche terminó después de esa hora (despertar tarde),
     * manda el desbloqueo.
     */
    fun shouldFireMorningSummary(
        pending: Boolean, screenOn: Boolean,
        nightEnd: Long, now: Long, configuredHour: Int
    ): Boolean {
        if (!pending) return false
        if (screenOn) return true
        if (nightEnd <= 0L || configuredHour !in 0..23) return false
        val target = Calendar.getInstance().apply {
            timeInMillis = nightEnd
            set(Calendar.HOUR_OF_DAY, configuredHour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        // Solo por hora si esa hora aún estaba por venir al terminar la
        // noche; si ya pasó, se espera al desbloqueo.
        return target > nightEnd && now >= target
    }

    /**
     * Alerta de drenaje anormal: pantalla apagada, sin cargar, drenaje
     * sostenido mayor de 1,5 %/h durante al menos 90 minutos y 3 puntos.
     * Una vez por episodio de pantalla apagada y como mucho cada 6 horas,
     * para no entrar en bucle noche tras noche ni despertar a cada rato.
     */
    fun shouldFireAbnormalDrain(
        enabled: Boolean, charging: Boolean, screenOn: Boolean,
        episodeStart: Long, episodeStartLevel: Int, level: Int, now: Long,
        lastFiredEpisodeStart: Long, lastFiredAt: Long
    ): Boolean {
        if (!enabled || charging || screenOn || episodeStart <= 0L) return false
        if (episodeStart == lastFiredEpisodeStart) return false
        if (lastFiredAt > 0L && now - lastFiredAt < 6 * 3600_000L) return false
        val minutes = (now - episodeStart) / 60000L
        val dropped = episodeStartLevel - level
        if (minutes < 90 || dropped < 3) return false
        val rate = dropped / (minutes / 60.0)
        return rate > 1.5
    }

    /**
     * Lee wakelocks reales de la salida de `dumpsys batterystats` (y, de
     * respaldo, de `dumpsys power`). Formatos tolerados:
     *  - "Wake lock *alarm*: 1m 2s 345ms realtime (12 times) ..."
     *  - "Wake lock *alarm* realtime=1h 2m 3s (12 times)"
     *  - "PARTIAL_WAKE_LOCK 'tag' ACQ=... (uid=1000 pid=123)"
     * Sin líneas reales devuelve lista vacía: nunca se inventa un nombre.
     */
    fun parseWakelocks(dump: String): List<WakelockInfo> {
        val result = mutableListOf<WakelockInfo>()
        var currentOwner = ""
        for (rawLine in dump.lineSequence()) {
            val line = rawLine.trim()
            val uidMatch = Regex("""^UID\s+(\S+):""").find(line)
            if (uidMatch != null) {
                currentOwner = uidMatch.groupValues[1]
                continue
            }
            val powerMatch = Regex(
                """PARTIAL_WAKE_LOCK\s+'([^']+)'.*\(uid=(\d+)"""
            ).find(line)
            if (powerMatch != null) {
                result += WakelockInfo(
                    name = powerMatch.groupValues[1],
                    owner = "uid ${powerMatch.groupValues[2]}",
                    durationMs = null, count = null
                )
                continue
            }
            if (!line.contains("Wake lock", ignoreCase = true)) continue
            val name = line.substringAfter("Wake lock", "")
                .substringBefore(" realtime")
                .substringBefore(":")
                .trim()
            if (name.isEmpty()) continue
            val durationMs = parseDumpDurationMs(line)
            val count = Regex("""\((\d+)\s+times\)""").find(line)
                ?.groupValues?.get(1)?.toIntOrNull()
            result += WakelockInfo(name, currentOwner, durationMs, count)
        }
        return result
            .groupBy { it.name to it.owner }
            .map { (_, group) ->
                group.maxByOrNull { it.durationMs ?: -1L } ?: group.first()
            }
            .sortedByDescending { it.durationMs ?: -1L }
    }

    /** Duración estilo dumpsys: "1d 2h 3m 4s 567ms" o "realtime=1m 2s". */
    fun parseDumpDurationMs(text: String): Long? {
        val segment = text.substringAfter("realtime=", text)
            .substringBefore(" realtime")
            .substringBefore("(")
        var total = 0L
        var found = false
        for ((value, unit) in Regex("""(\d+)\s*(d|h|m|s|ms)\b""").findAll(segment)
            .map { it.groupValues[1].toLong() to it.groupValues[2] }) {
            found = true
            total += when (unit) {
                "d" -> value * 24 * 3600_000L
                "h" -> value * 3600_000L
                "m" -> value * 60_000L
                "s" -> value * 1000L
                else -> value
            }
        }
        return if (found) total else null
    }

    /** Tamaño legible para apps olvidadas (MB/GB con coma decimal). */
    fun fmtSize(bytes: Long): String = when {
        bytes <= 0L -> "tamaño no disponible"
        bytes < 1024L * 1024 -> "${(bytes / 1024.0).roundToInt()} KB"
        bytes < 1024L * 1024 * 1024 -> "${fmt1(bytes / (1024.0 * 1024))} MB"
        else -> "${fmt1(bytes / (1024.0 * 1024 * 1024))} GB"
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

    /** Resultado honesto tras volver del desinstalador del sistema: solo
     *  se afirma la desinstalación si el paquete ya no existe. Si sigue
     *  instalado (canceló o falló), no se dice que se desinstaló. */
    fun uninstallOutcomeMessage(appLabel: String, stillInstalled: Boolean): String? =
        if (stillInstalled) null else "$appLabel desinstalada."

    /** Quita de una lista el paquete desinstalado, al instante. */
    fun <T> withoutPackage(list: List<T>, pkg: String, packageOf: (T) -> String): List<T> =
        list.filter { packageOf(it) != pkg }

    // ---- 2.2.0: límite de carga, calor, bolsillo, ciclos, ETA ----

    /**
     * Umbral del modo de paso (2.7.4): MANUAL, como lo ponga el
     * usuario. Baterion NO lo iguala al límite ni lo migra: si lo
     * pone en 70% o en 50%, ahí empieza a omitir la batería y el %
     * se queda ahí, sin cargar más, para cuidarla. Omitir y cargar
     * a la vez no se puede: la energía del cargador va al teléfono
     * y no entra a la batería. Si quiere cargar hasta 85% y ahí
     * omitir, pone el umbral en 85% él mismo (la app solo avisa si
     * el umbral queda por debajo o por encima de su límite).
     * Solo se recorta al rango válido 20–100%.
     */
    fun passThroughCeiling(
        limitOn: Boolean, limitPct: Int, effectiveLimitPct: Int? = null
    ): Int = 100

    /** Umbral manual válido (20–100%), sin tocarlo por el límite. */
    fun clampPassThroughPct(
        passPct: Int, limitOn: Boolean, limitPct: Int,
        effectiveLimitPct: Int? = null
    ): Int = passPct.coerceIn(20, 100)

    /** El umbral que manda es el manual que puso el usuario. */
    fun effectivePassThroughPct(
        passPct: Int, limitOn: Boolean, limitPct: Int,
        effectiveLimitPct: Int? = null
    ): Int = clampPassThroughPct(passPct, limitOn, limitPct, effectiveLimitPct)

    /**
     * Decisión única del modo de paso (2.7.4), la que usan el
     * monitor, el interruptor, el tile, el atajo y el guardado:
     * pass_through=1 SOLO enchufado y al llegar al umbral manual
     * (>=). Por debajo del umbral siempre 0 y carga normal, aunque
     * el sistema lo trajera activo de antes. Desenchufado siempre
     * 0. Juego/cine cuentan como activación, pero también esperan
     * al umbral manual. La pausa por calor es la única excepción:
     * es protección térmica, pausa la carga a propósito aunque no
     * se haya llegado al umbral.
     */
    fun passThroughDecision(
        enabled: Boolean, pluggedIn: Boolean, level: Int,
        passPct: Int, limitOn: Boolean, limitPct: Int,
        effectiveLimitPct: Int? = null,
        gameCinema: Boolean = false, heatPaused: Boolean = false
    ): Boolean {
        if (!pluggedIn) return false
        if (heatPaused) return true
        val thr = effectivePassThroughPct(
            passPct, limitOn, limitPct, effectiveLimitPct
        )
        return (enabled || gameCinema) && level >= thr
    }

    /** Estado en espera, en simple (2.7.4): carga normal hasta el
     *  umbral manual y ahí se alimenta del cargador. */
    fun passThroughWaitingText(level: Int, thresholdPct: Int): String =
        "Cargando normal hasta $thresholdPct%, ahí se alimenta del " +
            "cargador. Vas en $level%: por debajo de $thresholdPct% " +
            "el modo de paso queda apagado a propósito para que la " +
            "carga siga normal hasta tu umbral."

    /**
     * Aviso honesto si el umbral manual no coincide con el límite
     * activo (2.7.4). Solo avisa, nunca lo cambia solo: por debajo,
     * se quedará en el umbral sin llegar al límite; por encima, la
     * carga se detiene en el límite y nunca llegaría al umbral.
     */
    fun passThroughThresholdWarning(
        passPct: Int, limitOn: Boolean, limitPct: Int
    ): String? {
        if (!limitOn) return null
        val thr = passPct.coerceIn(20, 100)
        val limit = limitPct.coerceIn(40, 100)
        return when {
            thr < limit ->
                "Ojo: tu umbral es $thr% y tu límite es $limit%. Al " +
                    "llegar a $thr% empieza a omitir la batería y " +
                    "el % se queda ahí: no seguirá cargando hasta " +
                    "$limit%, porque omitir y cargar a la vez no se " +
                    "puede. Si quieres cargar hasta $limit% y ahí " +
                    "omitir, pon el umbral en $limit% tú mismo."
            thr > limit ->
                "Ojo: tu umbral es $thr% y tu límite es $limit%. La " +
                    "carga se detiene en $limit% y nunca llegaría " +
                    "a $thr%, así que el modo de paso no empezaría. " +
                    "Si quieres que omita al llegar a tu límite, " +
                    "pon el umbral en $limit% tú mismo."
            else -> null
        }
    }

    /** Umbrales válidos del limitador: carga máxima y recarga 40–100
     *  (la recarga nunca por encima del máximo) y modo de paso 20–100,
     *  manual 20–100%, sin igualarlo al límite (2.7.4). */
    fun validChargeThresholds(
        limitPct: Int, rechargePct: Int, passPct: Int,
        limitOn: Boolean = false
    ): Triple<Int, Int, Int> {
        val limit = limitPct.coerceIn(40, 100)
        val recharge = rechargePct.coerceIn(40, limit)
        val pass = clampPassThroughPct(passPct, limitOn, limit)
        return Triple(limit, recharge, pass)
    }

    /** Corriente a la batería en modo de paso activo, si el teléfono la
     *  reporta: cerca de 0 es lo esperado, porque el teléfono se
     *  alimenta del cargador y no entra carga a la batería. */
    fun passThroughCurrentText(currentMa: Int?): String? =
        currentMa?.let {
            "Corriente a la batería ahora: ${fmtInt(it)} mA; cerca de 0 " +
                "es lo esperado en este modo."
        }

    /** Modo de paso: solo enchufado y al llegar al umbral elegido. */
    fun passThroughShouldEnable(enabled: Boolean, pluggedIn: Boolean, level: Int, thresholdPct: Int): Boolean =
        enabled && pluggedIn && level >= thresholdPct.coerceIn(20, 100)

    // ---- 2.2.1: persistencia del límite y estado del modo de paso ----

    /** ¿Hay que reaplicar el límite guardado? Solo si el usuario lo dejó
     *  activado y el sistema ya no tiene esos valores (Samsung puede
     *  reiniciar protect_battery/umbral al reiniciar o desconectar).
     *  Si lo desactivó («Desactivar límite»), nunca se reaplica. */
    fun chargeLimitNeedsReapply(
        enabled: Boolean, sysProtect: Int?, sysThreshold: Int?,
        sysRecharge: Int?, limitPct: Int, rechargePct: Int,
        applyRecharge: Boolean
    ): Boolean {
        if (!enabled) return false
        val (limit, recharge, _) = validChargeThresholds(limitPct, rechargePct, 85)
        return sysProtect != 1 || sysThreshold != limit ||
            (applyRecharge && sysRecharge != recharge)
    }

    enum class PassThroughStatus {
        DISABLED, WAITING_LEVEL, WAITING_PLUG, ACTIVE, BLOCKED, NO_PERMISSION
    }

    /** Estado legible del modo de paso: «Inactivo» a secas se leía como
     *  fallo cuando en realidad esperaba llegar al umbral (43% de 85%). */
    fun passThroughStatus(
        enabled: Boolean, pluggedIn: Boolean, level: Int,
        thresholdPct: Int, sysPassThrough: Int?, hasPermission: Boolean
    ): PassThroughStatus {
        if (!enabled) return PassThroughStatus.DISABLED
        val thr = thresholdPct.coerceIn(20, 100)
        // Solo se afirma «activo» con la lectura de vuelta de Samsung
        // en 1 (pass_through == 1), enchufado Y en el umbral o sobre
        // él. Un 1 por debajo del umbral manual NO es «activo»:
        // el monitor lo apaga para que cargue normal hasta el
        // umbral y el estado honesto es «cargando normal hasta…»
        // (2.7.4). Sin lectura en 1 nunca se dice que está
        // omitiendo la batería.
        if (pluggedIn && sysPassThrough == 1 && level >= thr) {
            return PassThroughStatus.ACTIVE
        }
        if (level < thr) return PassThroughStatus.WAITING_LEVEL
        if (!pluggedIn) return PassThroughStatus.WAITING_PLUG
        // Enchufado y sobre el umbral, pero el sistema no lo activó.
        return if (hasPermission) PassThroughStatus.BLOCKED
        else PassThroughStatus.NO_PERMISSION
    }

    /** Aviso de calor al cargar: >40 °C, una vez por carga. */
    fun shouldFireHeatCharge(enabled: Boolean, pluggedIn: Boolean, tempC: Double, alreadyFired: Boolean): Boolean =
        enabled && pluggedIn && tempC > 40.0 && !alreadyFired

    /** Modo bolsillo: pantalla encendida y proximidad tapada sostenido
     *  60 s, sin repetir en 30 min. */
    fun pocketShouldAlert(
        enabled: Boolean, screenOn: Boolean, proximityNear: Boolean,
        nearSince: Long, now: Long, lastFiredAt: Long
    ): Boolean = enabled && screenOn && proximityNear && nearSince > 0L &&
        now - nearSince >= 60_000L && now - lastFiredAt >= 30L * 60_000L

    /** App nueva drenando: instalada hace ≤3 días y mucho tiempo en
     *  segundo plano para lo poco que lleva (estimación por tiempo). */
    fun newAppDraining(installedAt: Long, now: Long, bgMinutes: Long): Boolean {
        if (installedAt <= 0L || installedAt > now) return false
        val ageHours = (now - installedAt) / 3600000.0
        return ageHours <= 72.0 && bgMinutes >= 120L
    }

    /** Tiempo estimado para llegar al objetivo al conectar: ritmo real
     *  de esta carga si existe; si no, vatios actuales contra capacidad;
     *  si no, ritmo típico del historial. Null = sin datos, no inventar. */
    fun chargeEtaMinutes(
        level: Int, targetPct: Int, currentRatePerHour: Double?,
        watts: Double?, voltageV: Double, capacityMah: Int,
        typicalRatePerHour: Double?
    ): Long? {
        val missing = targetPct - level
        if (missing <= 0) return 0L
        val rate = when {
            currentRatePerHour != null && currentRatePerHour > 1.0 -> currentRatePerHour
            watts != null && watts > 0.5 && voltageV > 0 && capacityMah > 0 ->
                // mAh/h que entran ≈ W/V·1000, con eficiencia prudente 85%.
                (watts / voltageV * 1000.0 * 0.85) / capacityMah * 100.0
            typicalRatePerHour != null && typicalRatePerHour > 1.0 -> typicalRatePerHour
            else -> return null
        }
        if (rate <= 0) return null
        return kotlin.math.round(missing / rate * 60.0).toLong().coerceAtLeast(1L)
    }

    data class CyclesOutlook(
        val cyclesCounted: Double,
        val healthNow: Double,
        /** Fecha estimada (epoch ms) de bajar del 80%; null sin ritmo. */
        val below80At: Long?,
        val cyclesPerDay: Double?
    )

    /** Ciclos reales contados y fecha estimada de bajar del 80% según el
     *  desgaste observado por ciclo y los ciclos por día. Estimación:
     *  sin ciclos o sin desgaste medible no se inventa fecha. */
    fun cyclesOutlook(
        healthPercent: Double?, cyclesCounted: Double,
        cyclesSince: Long, now: Long
    ): CyclesOutlook? {
        if (healthPercent == null || cyclesCounted <= 0.0) return null
        val days = if (cyclesSince > 0L) (now - cyclesSince) / 86400000.0 else 0.0
        val perDay = if (days >= 7.0) cyclesCounted / days else null
        val wearPerCycle = (100.0 - healthPercent) / cyclesCounted
        val below80At = when {
            healthPercent <= 80.0 -> now
            perDay == null || perDay <= 0 || wearPerCycle <= 0 -> null
            else -> {
                val cyclesLeft = (healthPercent - 80.0) / wearPerCycle
                now + (cyclesLeft / perDay * 86400000.0).toLong()
            }
        }
        return CyclesOutlook(cyclesCounted, healthPercent, below80At, perDay)
    }

    /** Sospechosa de la noche: mayor tiempo en segundo plano. */
    fun nightSuspect(apps: List<AppUsage>): AppUsage? =
        apps.filter { it.bgMinutes > 0 }.maxByOrNull { it.bgMinutes }
    // ---- 2.3.0: horario, cargador, calor, hora objetivo, cable ----

    /** ¿Es de noche según el horario del límite? Ventana que puede
     *  cruzar medianoche (22→7). Inicio==fin = sin ventana nocturna. */
    fun isNightHour(hour: Int, nightStartHour: Int, nightEndHour: Int): Boolean {
        val h = hour.coerceIn(0, 23)
        val start = nightStartHour.coerceIn(0, 23)
        val end = nightEndHour.coerceIn(0, 23)
        if (start == end) return false
        return if (start < end) h in start until end else h >= start || h < end
    }

    /** Límite por horario: de noche el de noche, de día el de día. */
    fun scheduledLimitPct(
        hour: Int, nightLimitPct: Int, dayLimitPct: Int,
        nightStartHour: Int, nightEndHour: Int
    ): Int = if (isNightHour(hour, nightStartHour, nightEndHour))
        nightLimitPct.coerceIn(40, 100) else dayLimitPct.coerceIn(40, 100)

    /** Límite según cargador por la potencia máxima vista en esta carga
     *  (no la instantánea: cerca del límite la potencia baja y clasificar
     *  por ella haría saltar de rápida a lenta). Null sin vatios aún. */
    fun chargerLimitPct(
        maxWattsThisCharge: Double?, fastThresholdW: Int,
        fastLimitPct: Int, slowLimitPct: Int
    ): Int? {
        if (maxWattsThisCharge == null || maxWattsThisCharge <= 0.0) return null
        return if (maxWattsThisCharge >= fastThresholdW.coerceIn(5, 60))
            fastLimitPct.coerceIn(40, 100) else slowLimitPct.coerceIn(40, 100)
    }

    enum class HeatPauseAction { NONE, PAUSE, RESUME }

    /** Suspender por calor: pausa al llegar al umbral enchufado y
     *  reanuda al enfriar 3 °C por debajo, al desenchufar o al apagar
     *  la función. Así nunca queda pausada para siempre: cualquier
     *  reconciliación (abrir la app, monitor, reinicio) la reanuda. */
    fun heatPauseAction(
        enabled: Boolean, pluggedIn: Boolean, tempC: Double,
        thresholdC: Int, currentlyPaused: Boolean
    ): HeatPauseAction {
        val thr = thresholdC.coerceIn(38, 50)
        return when {
            currentlyPaused && (!enabled || !pluggedIn || tempC <= thr - 3) ->
                HeatPauseAction.RESUME
            !currentlyPaused && enabled && pluggedIn && tempC >= thr ->
                HeatPauseAction.PAUSE
            else -> HeatPauseAction.NONE
        }
    }

    enum class FullByState { PROTECT, BOOST, TOO_LATE }

    data class FullByDecision(
        val state: FullByState,
        /** Cuándo toca subir al objetivo (epoch ms). */
        val boostAt: Long,
        /** Minutos estimados para llegar al objetivo desde ahora. */
        val neededMinutes: Long,
        val targetAt: Long
    )

    /**
     * «Carga completa a las HH:MM»: protege en el límite y sube al
     * objetivo justo antes, según el ritmo real de carga (%/h). Sin
     * ritmo conocido se estima prudente: 2 min por punto. Si ya no da
     * tiempo, TOO_LATE: se sube igual ya y la UI lo dice, sin fingir
     * que llegará. La hora objetivo es la próxima ocurrencia; pasada
     * una hora de la de hoy, es la de mañana.
     */
    fun fullByDecision(
        now: Long, targetHour: Int, targetMinute: Int,
        level: Int, targetPct: Int, ratePerHour: Double?
    ): FullByDecision {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, targetHour.coerceIn(0, 23))
            set(Calendar.MINUTE, targetMinute.coerceIn(0, 59))
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        var targetAt = cal.timeInMillis
        if (now > targetAt + 3600_000L) targetAt += 24L * 3600_000L
        val missing = (targetPct.coerceIn(40, 100) - level).coerceAtLeast(0)
        val needed = when {
            missing == 0 -> 0L
            ratePerHour != null && ratePerHour > 1.0 ->
                kotlin.math.ceil(missing / ratePerHour * 60.0).toLong()
            else -> missing * 2L
        }
        // Margen de 5 min: la potencia baja cerca del objetivo.
        val boostAt = targetAt - (needed + 5) * 60_000L
        val state = when {
            now < boostAt -> FullByState.PROTECT
            now + needed * 60_000L <= targetAt + 5 * 60_000L -> FullByState.BOOST
            else -> FullByState.TOO_LATE
        }
        return FullByDecision(state, boostAt, needed, targetAt)
    }

    /**
     * Límite vigente ahora mismo (2.3.0), o null si no hay límite.
     * Precedencia declarada en la UI: «carga completa a las HH:MM» en
     * su ventana de subida manda sobre todo; si no, el límite según
     * cargador (enchufado y con vatios vistos) manda sobre el horario;
     * si no, el horario; si no, el límite manual de siempre. Con
     * «carga completa» activo pero aún protegiendo, el límite es el
     * del horario/manual aunque el interruptor general esté apagado.
     */
    fun effectiveLimitPct(
        limitOn: Boolean, baseLimitPct: Int,
        scheduleOn: Boolean, hour: Int,
        nightLimitPct: Int, dayLimitPct: Int,
        nightStartHour: Int, nightEndHour: Int,
        chargerLimitOn: Boolean, pluggedIn: Boolean,
        maxWattsThisCharge: Double?, fastThresholdW: Int,
        fastLimitPct: Int, slowLimitPct: Int,
        fullByOn: Boolean, fullByState: FullByState?, fullByTargetPct: Int
    ): Int? {
        if (fullByOn && fullByState != null &&
            fullByState != FullByState.PROTECT
        ) return fullByTargetPct.coerceIn(40, 100)
        // 2.7.5: «carga completa» sin estado calculado no inventa
        // un límite con «Limitar carga» apagado (antes caía al
        // límite manual guardado y el monitor ponía Máxima).
        if (!limitOn && (!fullByOn || fullByState == null)) return null
        if (chargerLimitOn && pluggedIn) {
            chargerLimitPct(
                maxWattsThisCharge, fastThresholdW, fastLimitPct, slowLimitPct
            )?.let { return it }
        }
        if (scheduleOn) {
            return scheduledLimitPct(
                hour, nightLimitPct, dayLimitPct, nightStartHour, nightEndHour
            )
        }
        return baseLimitPct.coerceIn(40, 100)
    }

    /**
     * Detector de cable malo: transiciones de enchufe (conectar/
     * desconectar) repetidas en poco tiempo. 4 o más en 10 minutos
     * (dos cortes completos) ya no es casualidad: cable o puerto.
     * Una vez por episodio: no repite en 6 h.
     */
    fun cableFaultDetected(
        plugEventTimes: List<Long>, now: Long, lastFiredAt: Long
    ): Boolean {
        if (lastFiredAt > 0L && now - lastFiredAt < 6L * 3600_000L) return false
        val recent = plugEventTimes.count { it in (now - 10L * 60_000L)..now }
        return recent >= 4
    }

    /** Resumen semanal: toca si es el día/hora elegidos y no se envió
     *  en los últimos 6 días (si el monitor dormía, llega al despertar
     *  ese mismo día; no se acumulan resúmenes viejos). */
    fun weeklySummaryDue(
        enabled: Boolean, dayOfWeek: Int, hour: Int,
        configuredDay: Int, configuredHour: Int, lastSentAt: Long, now: Long
    ): Boolean {
        if (!enabled) return false
        if (dayOfWeek != configuredDay.coerceIn(1, 7)) return false
        if (hour < configuredHour.coerceIn(0, 23)) return false
        return lastSentAt <= 0L || now - lastSentAt >= 6L * 24 * 3600_000L
    }

    /** Historial de límites "85=segundos;90=segundos" → mapa ordenado. */
    fun parseLimitHistory(encoded: String): Map<Int, Long> =
        encoded.split(";").mapNotNull { part ->
            val kv = part.split("=")
            if (kv.size == 2) {
                val pct = kv[0].toIntOrNull()
                val secs = kv[1].toLongOrNull()
                if (pct != null && secs != null && secs > 0) pct to secs else null
            } else null
        }.toMap().toSortedMap()

    fun addLimitHistory(encoded: String, limitPct: Int, seconds: Long): String {
        if (seconds <= 0L) return encoded
        val map = parseLimitHistory(encoded).toMutableMap()
        map[limitPct] = (map[limitPct] ?: 0L) + seconds
        return map.entries.sortedBy { it.key }
            .joinToString(";") { "${it.key}=${it.value}" }
    }

    /** Ciclos no cargados al parar en el límite en una carga que llegó
     *  a él: la parte de arriba que no se cargó. Estimación etiquetada. */
    fun limitSavedCyclesForCharge(limitPct: Int): Double =
        (100 - limitPct.coerceIn(40, 100)) / 100.0

}
