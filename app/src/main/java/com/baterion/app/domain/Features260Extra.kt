package com.baterion.app.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Baterion 2.6.0, pieza D (funciones 11-20): lógica pura y testeable.
 *
 * Reutiliza lo que ya existe y no lo duplica:
 * - Salud por mes: [Calc.monthlyHealth] agrupa; aquí solo se hace la
 *   regresión sobre esos meses. La fecha al 80% por ciclos ya vive en
 *   [Calc.cyclesOutlook]; esta es otra estimación (por tendencia
 *   mensual) y la UI debe etiquetar cuál muestra, no mezclarlas.
 * - Modo bolsillo: [Calc.pocketShouldAlert] sigue siendo el aviso
 *   actual del monitor; [pocketDecision] lo generaliza con umbrales.
 * - Historial de límites por segundos: [Calc.parseLimitHistory] /
 *   [Calc.addLimitHistory] (cuánto tiempo con cada límite) sigue
 *   existiendo; aquí se guarda cada aplicación (fecha/límite/fuente).
 *
 * Nada aquí inventa datos: sin lecturas suficientes devuelve null o
 * un estado honesto de «sin datos», nunca una cifra fingida.
 */
object Features260Extra {

    // =================================================================
    // 11. Salud por mes: tendencia y fecha estimada al 80%
    // =================================================================

    enum class TrendConfidence(val label: String) {
        SIN_DATOS("Sin datos suficientes"),
        BAJA("Confianza baja"),
        MEDIA("Confianza media"),
        ALTA("Confianza alta")
    }

    data class HealthTrend(
        /** Meses con lectura firme usados en la regresión. */
        val monthsUsed: Int,
        /** Lecturas firmes totales detrás de esos meses. */
        val firmReadings: Int,
        /** Pendiente en puntos de salud por mes (negativa = desgaste). */
        val slopePerMonth: Double?,
        /** Salud ajustada por la recta en el primer mes usado. */
        val fittedFirstPercent: Double?,
        /** Salud ajustada por la recta hoy (no es la lectura real). */
        val fittedNowPercent: Double?,
        val rSquared: Double?,
        /** Desviación típica de los residuos, en puntos de salud. */
        val residualStdDev: Double?,
        val confidence: TrendConfidence,
        /** Fecha estimada de bajar del 80% según la recta; null si no
         *  hay desgaste medible o la fecha queda absurdamente lejos. */
        val eta80At: Long?,
        /** Intervalo honesto de la fecha (pendiente ±1,96 errores
         *  estándar). [eta80LatestAt] null = con el ritmo lento del
         *  intervalo podría no llegar nunca al 80%. */
        val eta80EarliestAt: Long?,
        val eta80LatestAt: Long?,
        val alreadyBelow80: Boolean,
        /** Explicación en español lista para la UI. */
        val reason: String
    )

    private const val AVG_MONTH_MS = 30.4375 * 24 * 3600_000.0
    private const val MAX_ETA_MONTHS = 240.0 // 20 años: más allá no se fecha

    /**
     * Regresión lineal (mínimos cuadrados) sobre la salud firme mensual
     * de [Calc.monthlyHealth]. Solo entran meses con lectura firme
     * (carga completa): las estimadas/inmediatas no se mezclan porque
     * fingirían una precisión que no tienen.
     *
     * Sin al menos 3 meses firmes repartidos en 2 meses o más no hay
     * tendencia: [TrendConfidence.SIN_DATOS] y fechas null.
     */
    fun healthTrend(months: List<MonthHealth>, now: Long): HealthTrend {
        val firm = months
            .filter {
                val pct = it.firmPercent
                pct != null && pct in 1.0..100.0
            }
            .sortedBy { it.year * 12 + it.month }
        val firmReadings = firm.sumOf { it.firmCount }
        val lastFirm = firm.lastOrNull()?.firmPercent
        if (firm.size < 3) {
            return HealthTrend(
                monthsUsed = firm.size, firmReadings = firmReadings,
                slopePerMonth = null, fittedFirstPercent = null,
                fittedNowPercent = null, rSquared = null,
                residualStdDev = null,
                confidence = TrendConfidence.SIN_DATOS,
                eta80At = null, eta80EarliestAt = null, eta80LatestAt = null,
                alreadyBelow80 = lastFirm != null && lastFirm <= 80.0,
                reason = "Aún no hay tendencia: hacen falta lecturas firmes " +
                    "(cargas completas) en al menos 3 meses distintos y " +
                    "solo hay ${firm.size}. Sigue cargando al 100% de vez " +
                    "en cuando para medir la salud real."
            )
        }
        val firstIndex = firm.first().year * 12 + (firm.first().month - 1)
        val xs = firm.map { (it.year * 12 + (it.month - 1) - firstIndex).toDouble() }
        val ys = firm.map { it.firmPercent!! }
        val spanMonths = xs.last() - xs.first()
        if (spanMonths < 2.0) {
            return HealthTrend(
                monthsUsed = firm.size, firmReadings = firmReadings,
                slopePerMonth = null, fittedFirstPercent = null,
                fittedNowPercent = null, rSquared = null,
                residualStdDev = null,
                confidence = TrendConfidence.SIN_DATOS,
                eta80At = null, eta80EarliestAt = null, eta80LatestAt = null,
                alreadyBelow80 = lastFirm != null && lastFirm <= 80.0,
                reason = "Las lecturas firmes están demasiado juntas en el " +
                    "tiempo para ver una tendencia. Vuelve dentro de unas " +
                    "semanas."
            )
        }
        val n = xs.size
        val meanX = xs.average()
        val meanY = ys.average()
        val sxx = xs.sumOf { (it - meanX) * (it - meanX) }
        val sxy = xs.indices.sumOf { (xs[it] - meanX) * (ys[it] - meanY) }
        val slope = sxy / sxx
        val intercept = meanY - slope * meanX
        val ssRes = xs.indices.sumOf {
            val r = ys[it] - (intercept + slope * xs[it]); r * r
        }
        val ssTot = ys.sumOf { (it - meanY) * (it - meanY) }
        val r2 = if (ssTot > 0.0) (1.0 - ssRes / ssTot).coerceIn(0.0, 1.0) else 0.0
        val residualStd = if (n > 2) sqrt(ssRes / (n - 2)) else 0.0
        val slopeSe = if (sxx > 0.0) residualStd / sqrt(sxx) else 0.0

        val firstStart = monthStartMs(firm.first().year, firm.first().month)
        val xNow = ((now - firstStart) / AVG_MONTH_MS).coerceAtLeast(xs.last())
        val fittedNow = intercept + slope * xNow
        val alreadyBelow = (lastFirm != null && lastFirm <= 80.0) || fittedNow <= 80.0

        val confidence = when {
            n >= 6 && spanMonths >= 5.0 && r2 >= 0.7 && residualStd <= 1.0 ->
                TrendConfidence.ALTA
            n >= 4 && spanMonths >= 3.0 && r2 >= 0.4 && residualStd <= 2.0 ->
                TrendConfidence.MEDIA
            else -> TrendConfidence.BAJA
        }

        fun etaFor(s: Double): Long? {
            if (s >= -0.01) return null
            val x80 = (80.0 - intercept) / s
            if (x80 < 0.0 || x80 > MAX_ETA_MONTHS) return null
            return firstStart + (x80 * AVG_MONTH_MS).toLong()
        }

        // Desgaste no medible: menos de ~0,6 puntos al año entra en el
        // ruido de la medición; fechar el 80% sería inventar.
        val measurableWear = slope < -0.05
        val eta = when {
            alreadyBelow -> now
            !measurableWear -> null
            else -> etaFor(slope)
        }
        val earliest = if (alreadyBelow) now else etaFor(slope - 1.96 * slopeSe)
        val latest = if (alreadyBelow) now else etaFor(slope + 1.96 * slopeSe)

        val reason = when {
            alreadyBelow ->
                "Tu salud firme ya está en el 80% o por debajo " +
                    "(${Calc.fmt1(lastFirm ?: fittedNow)}%). Es el punto en " +
                    "el que los fabricantes suelen recomendar valorar el " +
                    "cambio de batería; no significa que deje de funcionar."
            !measurableWear ->
                "En ${firm.size} meses la salud firme no baja de forma " +
                    "medible (${Calc.fmt2(slope)} puntos/mes). Sin un ritmo " +
                    "de desgaste claro no se puede fechar el 80% sin inventarlo."
            eta == null ->
                "La salud baja muy despacio (${Calc.fmt2(slope)} " +
                    "puntos/mes): al ritmo actual el 80% queda a más de " +
                    "20 años, así que no se da una fecha."
            else ->
                "Tendencia de ${firm.size} meses con lecturas firmes: " +
                    "${Calc.fmt2(slope)} puntos de salud al mes. La fecha " +
                    "del 80% es una estimación de esa recta, no una " +
                    "promesa: cambia con tu uso y con cada lectura nueva."
        }
        return HealthTrend(
            monthsUsed = n, firmReadings = firmReadings,
            slopePerMonth = slope, fittedFirstPercent = intercept,
            fittedNowPercent = fittedNow, rSquared = r2,
            residualStdDev = residualStd, confidence = confidence,
            eta80At = eta, eta80EarliestAt = earliest, eta80LatestAt = latest,
            alreadyBelow80 = alreadyBelow, reason = reason
        )
    }

    /** Atajo desde puntos crudos (instante, %, esFirme) reutilizando
     *  [Calc.monthlyHealth], igual que la pantalla de Salud. */
    fun healthTrendFromPoints(
        points: List<Triple<Long, Double, Boolean>>, now: Long
    ): HealthTrend = healthTrend(Calc.monthlyHealth(points), now)

    /** Texto corto de la tendencia para tarjeta/compartir. */
    fun healthTrendText(trend: HealthTrend): String {
        val eta = trend.eta80At
        if (trend.confidence == TrendConfidence.SIN_DATOS || eta == null) {
            return trend.reason
        }
        val fmt = SimpleDateFormat("MMM yyyy", Locale("es"))
        val base = "Al ritmo de los últimos ${trend.monthsUsed} meses, tu " +
            "batería bajaría del 80% hacia ${fmt.format(Date(eta))}"
        val early = trend.eta80EarliestAt
        val late = trend.eta80LatestAt
        val interval = when {
            early != null && late != null && late > early ->
                " (intervalo honesto: entre ${fmt.format(Date(early))} y " +
                    "${fmt.format(Date(late))})"
            early != null && late == null ->
                " (podría ser desde ${fmt.format(Date(early))}, o no llegar " +
                    "si el desgaste se frena)"
            else -> ""
        }
        return base + interval + ". ${trend.confidence.label.lowercase()}."
    }

    private fun monthStartMs(year: Int, month: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }.timeInMillis

    // =================================================================
    // 12. Señales de batería dañada/hinchada (sin diagnosticar)
    // =================================================================

    enum class BatteryWarningLevel(val label: String) {
        SIN_SENALES("Sin señales de aviso"),
        VIGILAR("Conviene vigilarla"),
        SERVICIO_TECNICO("Ve a un servicio técnico")
    }

    data class BatterySignalAssessment(
        val level: BatteryWarningLevel,
        /** Señales concretas encontradas, en español. Vacía si ninguna. */
        val signals: List<String>,
        /** Qué hacer, sin diagnosticar. */
        val advice: String,
        /** false = el teléfono no reportó salud/temperatura/voltaje y
         *  no se puede afirmar que esté bien. */
        val dataAvailable: Boolean
    )

    // Códigos de BatteryManager.EXTRA_HEALTH (espejo puro, sin Android).
    const val HEALTH_UNKNOWN = 1
    const val HEALTH_GOOD = 2
    const val HEALTH_OVERHEAT = 3
    const val HEALTH_DEAD = 4
    const val HEALTH_OVER_VOLTAGE = 5
    const val HEALTH_UNSPECIFIED_FAILURE = 6
    const val HEALTH_COLD = 7

    /** Traduce la etiqueta que ya guarda [BatterySnapshot.health]. */
    fun healthCodeFromLabel(label: String): Int = when (label.trim().lowercase()) {
        "buena" -> HEALTH_GOOD
        "sobrecalentada" -> HEALTH_OVERHEAT
        "muerta" -> HEALTH_DEAD
        "sobrevoltaje" -> HEALTH_OVER_VOLTAGE
        "fría", "fria" -> HEALTH_COLD
        else -> HEALTH_UNKNOWN
    }

    /**
     * Evalúa señales que el sistema sí reporta (salud de
     * BatteryManager, temperatura, voltaje). Baterion NO puede ver si
     * una batería está hinchada ni diagnosticar un daño: el nivel más
     * alto solo dice «ve a un servicio técnico». Temperatura o voltaje
     * a 0 se tratan como «no reportado», no como lectura real.
     */
    fun batterySignals(
        healthCode: Int,
        tempC: Double,
        voltageV: Double,
        present: Boolean = true,
        levelPct: Int? = null,
        healthPercent: Double? = null
    ): BatterySignalAssessment {
        val signals = mutableListOf<String>()
        var level = BatteryWarningLevel.SIN_SENALES
        fun raise(to: BatteryWarningLevel, signal: String) {
            signals += signal
            if (to.ordinal > level.ordinal) level = to
        }
        val hasTemp = tempC != 0.0
        val hasVoltage = voltageV > 0.0
        val dataAvailable = healthCode != HEALTH_UNKNOWN || hasTemp || hasVoltage

        if (!present) {
            raise(
                BatteryWarningLevel.SERVICIO_TECNICO,
                "El sistema dice que no detecta la batería."
            )
        }
        when (healthCode) {
            HEALTH_DEAD -> raise(
                BatteryWarningLevel.SERVICIO_TECNICO,
                "El sistema marca la batería como muerta."
            )
            HEALTH_UNSPECIFIED_FAILURE -> raise(
                BatteryWarningLevel.SERVICIO_TECNICO,
                "El sistema reporta un fallo de batería sin especificar."
            )
            HEALTH_OVER_VOLTAGE -> raise(
                BatteryWarningLevel.SERVICIO_TECNICO,
                "El sistema reporta sobrevoltaje en la batería."
            )
            HEALTH_OVERHEAT -> raise(
                BatteryWarningLevel.SERVICIO_TECNICO,
                "El sistema marca la batería como sobrecalentada."
            )
            HEALTH_COLD -> raise(
                BatteryWarningLevel.VIGILAR,
                "El sistema marca la batería como fría; con frío rinde " +
                    "menos y no conviene cargarla hasta que se temple."
            )
        }
        if (hasTemp) {
            when {
                tempC >= 50.0 -> raise(
                    BatteryWarningLevel.SERVICIO_TECNICO,
                    "Temperatura de batería muy alta: ${Calc.fmt1(tempC)} °C."
                )
                tempC >= 45.0 -> raise(
                    BatteryWarningLevel.VIGILAR,
                    "Temperatura de batería alta: ${Calc.fmt1(tempC)} °C."
                )
                tempC >= 42.0 -> raise(
                    BatteryWarningLevel.VIGILAR,
                    "La batería está caliente: ${Calc.fmt1(tempC)} °C."
                )
                tempC < 0.0 -> raise(
                    BatteryWarningLevel.VIGILAR,
                    "Temperatura de batería bajo cero: ${Calc.fmt1(tempC)} °C."
                )
            }
        }
        if (hasVoltage) {
            when {
                voltageV > 4.55 -> raise(
                    BatteryWarningLevel.SERVICIO_TECNICO,
                    "Voltaje por encima de lo normal para una batería de " +
                        "litio: ${Calc.fmt2(voltageV)} V."
                )
                voltageV > 4.45 -> raise(
                    BatteryWarningLevel.VIGILAR,
                    "Voltaje alto: ${Calc.fmt2(voltageV)} V."
                )
                voltageV < 2.7 -> raise(
                    BatteryWarningLevel.SERVICIO_TECNICO,
                    "Voltaje demasiado bajo: ${Calc.fmt2(voltageV)} V."
                )
                voltageV < 3.0 && (levelPct ?: 0) > 20 -> raise(
                    BatteryWarningLevel.VIGILAR,
                    "Voltaje bajo (${Calc.fmt2(voltageV)} V) para un nivel " +
                        "del ${levelPct}%: la lectura no cuadra."
                )
            }
        }
        if (healthPercent != null && healthPercent in 1.0..100.0 &&
            healthPercent < 75.0
        ) {
            raise(
                BatteryWarningLevel.VIGILAR,
                "Salud real baja: ${Calc.fmt1(healthPercent)}%. Una batería " +
                    "muy desgastada no es lo mismo que una dañada, pero " +
                    "conviene valorar el cambio."
            )
        }
        if (!dataAvailable && signals.isEmpty()) {
            signals += "El teléfono no reportó salud, temperatura ni " +
                "voltaje de la batería en esta lectura."
            level = BatteryWarningLevel.VIGILAR
        }
        val advice = when (level) {
            BatteryWarningLevel.SIN_SENALES ->
                "El sistema no reporta señales de aviso. Baterion no puede " +
                    "ver el interior ni si la batería está hinchada: si la " +
                    "tapa se levanta, la pantalla se despega o el teléfono " +
                    "se balancea sobre una mesa plana, deja de cargarlo y " +
                    "ve a un servicio técnico aunque aquí no salga nada."
            BatteryWarningLevel.VIGILAR ->
                "No es un diagnóstico. Deja que se enfríe, evita cargarla " +
                    "con calor y revisa si se repite. Si además la tapa se " +
                    "levanta o huele raro, deja de usarla y ve a un " +
                    "servicio técnico."
            BatteryWarningLevel.SERVICIO_TECNICO ->
                "Deja de cargar el teléfono, no lo fuerces y llévalo a un " +
                    "servicio técnico. Esto no es un diagnóstico de " +
                    "Baterion: es lo que el propio sistema está reportando."
        }
        return BatterySignalAssessment(level, signals, advice, dataAvailable)
    }

    // =================================================================
    // 13. Modo bolsillo mejorado (decisión pura)
    // =================================================================

    enum class PocketAction { NADA, AVISAR, APAGAR_PANTALLA }

    data class PocketDecision(
        val action: PocketAction,
        val nearForMs: Long,
        val reason: String
    )

    /** ¿Proximidad «tapada»? En sensores binarios el valor es 0 cerca y
     *  el rango máximo lejos; en los que miden distancia, tapado de
     *  bolsillo es estar a menos de 5 cm. */
    fun pocketIsNear(valueCm: Float, maximumRangeCm: Float): Boolean {
        if (maximumRangeCm <= 0f || valueCm.isNaN()) return false
        return valueCm < minOf(maximumRangeCm, 5f)
    }

    /**
     * Decisión del modo bolsillo con umbrales: avisa a los
     * [alertAfterMs] tapada con pantalla encendida y, solo si el
     * llamador declara [canTurnOff] (mecanismo real de apagado:
     * administrador de dispositivo o accesibilidad, que Baterion hoy
     * no tiene), pide apagar a los [turnOffAfterMs]. Sin ese mecanismo
     * nunca devuelve APAGAR_PANTALLA: no se finge un apagado imposible.
     * Con los valores por defecto equivale a [Calc.pocketShouldAlert].
     */
    fun pocketDecision(
        enabled: Boolean,
        screenOn: Boolean,
        proximityNear: Boolean,
        nearSince: Long,
        now: Long,
        lastFiredAt: Long,
        alertAfterMs: Long = 60_000L,
        turnOffAfterMs: Long = 180_000L,
        cooldownMs: Long = 30L * 60_000L,
        canTurnOff: Boolean = false
    ): PocketDecision {
        val nearFor = if (nearSince > 0L && now >= nearSince) now - nearSince else 0L
        fun nada(reason: String) = PocketDecision(PocketAction.NADA, nearFor, reason)
        if (!enabled) return nada("Modo bolsillo apagado.")
        if (!screenOn) return nada("Pantalla apagada: nada que avisar.")
        if (!proximityNear || nearSince <= 0L) {
            return nada("Proximidad libre: no está tapada.")
        }
        if (nearFor < alertAfterMs.coerceAtLeast(0L)) {
            return nada("Tapada desde hace poco; aún no toca avisar.")
        }
        if (lastFiredAt > 0L && now - lastFiredAt < cooldownMs) {
            return nada("Ya se avisó hace poco; no repetir todavía.")
        }
        return if (canTurnOff && nearFor >= turnOffAfterMs.coerceAtLeast(alertAfterMs)) {
            PocketDecision(
                PocketAction.APAGAR_PANTALLA, nearFor,
                "Pantalla encendida y tapada desde hace " +
                    "${nearFor / 60_000L} min: toca apagarla."
            )
        } else {
            PocketDecision(
                PocketAction.AVISAR, nearFor,
                "Pantalla encendida y tapada desde hace " +
                    "${nearFor / 60_000L} min: eso drena sin que lo notes."
            )
        }
    }

    // =================================================================
    // 14. Carga inalámbrica (Qi)
    // =================================================================

    enum class PlugType(val label: String) {
        SIN_ENCHUFE("Con batería"),
        PARED("Cargador de pared"),
        USB("USB"),
        INALAMBRICO("Inalámbrico (Qi)"),
        MUELLE("Base/muelle"),
        DESCONOCIDO("Fuente no registrada")
    }

    // BatteryManager.EXTRA_PLUGGED: 1=AC, 2=USB, 4=inalámbrico, 8=muelle.
    fun plugType(pluggedCode: Int): PlugType = when {
        pluggedCode == 0 -> PlugType.SIN_ENCHUFE
        pluggedCode and 4 != 0 -> PlugType.INALAMBRICO
        pluggedCode and 1 != 0 -> PlugType.PARED
        pluggedCode and 2 != 0 -> PlugType.USB
        pluggedCode and 8 != 0 -> PlugType.MUELLE
        else -> PlugType.DESCONOCIDO
    }

    fun isWirelessCharging(pluggedCode: Int): Boolean =
        plugType(pluggedCode) == PlugType.INALAMBRICO

    data class WirelessDecision(
        val isWireless: Boolean,
        /** Límite sugerido para Qi (el configurado o 85%); null si no
         *  es Qi o la función está apagada. Es una sugerencia: aplicar
         *  el limitador de Samsung es cosa de la integración. */
        val suggestedLimitPct: Int?,
        /** Aviso de calor propio de Qi, una vez por carga. */
        val heatAlert: Boolean,
        /** Calor serio: conviene retirar el teléfono de la base. */
        val removeFromBaseSuggested: Boolean,
        val reason: String
    )

    /**
     * Qi calienta más que el cable y carga más despacio, así que su
     * aviso de calor salta antes (40 °C por defecto, frente a los
     * 42 °C del cable) y su límite sugerido es 85% si el usuario no
     * eligió otro. Baterion no puede pausar la base Qi: a 45 °C solo
     * sugiere retirar el teléfono, no finge una pausa.
     */
    fun wirelessDecision(
        pluggedCode: Int,
        levelPct: Int,
        tempC: Double,
        enabled: Boolean,
        configuredLimitPct: Int? = null,
        heatThresholdC: Int = 40,
        alreadyFired: Boolean = false
    ): WirelessDecision {
        if (!isWirelessCharging(pluggedCode)) {
            return WirelessDecision(
                isWireless = false, suggestedLimitPct = null,
                heatAlert = false, removeFromBaseSuggested = false,
                reason = "No es carga inalámbrica."
            )
        }
        val thr = heatThresholdC.coerceIn(35, 48)
        val hot = tempC >= thr
        val veryHot = tempC >= 45.0
        val reason = when {
            veryHot -> "Carga inalámbrica a ${Calc.fmt1(tempC)} °C: retira " +
                "el teléfono de la base y deja que se enfríe. Baterion no " +
                "puede apagar la base Qi."
            hot -> "La carga inalámbrica calienta más que el cable y va a " +
                "${Calc.fmt1(tempC)} °C. Revisa que esté bien centrado en " +
                "la base y sin funda gruesa o metálica."
            enabled -> "Cargando sin cable al $levelPct%. Límite sugerido " +
                "para Qi: ${(configuredLimitPct ?: 85).coerceIn(40, 100)}%."
            else -> "Cargando sin cable al $levelPct%."
        }
        return WirelessDecision(
            isWireless = true,
            suggestedLimitPct = if (enabled) {
                (configuredLimitPct ?: 85).coerceIn(40, 100)
            } else null,
            heatAlert = hot && !alreadyFired,
            removeFromBaseSuggested = veryHot,
            reason = reason
        )
    }

    // =================================================================
    // 15. Estadísticas por cargador (firma por vatios/tipo)
    // =================================================================

    /** Sesión de carga con el tipo de enchufe, cuando se conozca. La
     *  base de datos actual no guarda el tipo: las sesiones viejas
     *  entran como [PlugType.DESCONOCIDO] y se dice tal cual. */
    data class ChargerSessionSample(
        val start: Long,
        val end: Long,
        val fromLevel: Int,
        val toLevel: Int,
        val maxWatts: Double,
        val maxTempC: Double,
        val plugType: PlugType = PlugType.DESCONOCIDO
    ) {
        val durationMin: Long get() = ((end - start) / 60_000L).coerceAtLeast(0)
    }

    data class ChargerStats(
        /** Firma de agrupación, p. ej. "INALAMBRICO-15W". Android no
         *  identifica el cargador: la misma firma puede ser dos
         *  cargadores parecidos y uno mismo puede partirse en dos
         *  firmas si un día cargó más despacio. */
        val signature: String,
        val plugType: PlugType,
        /** Vatios máximos redondeados al múltiplo de 5 más cercano. */
        val wattsBucket: Int,
        val sessions: Int,
        val avgRatePerHour: Double?,
        val medianRatePerHour: Double?,
        /** Media de la temperatura máxima de cada sesión. */
        val avgMaxTempC: Double?,
        val maxTempC: Double?,
        val avgDurationMin: Double,
        val totalPointsGained: Int,
        val lastUsedAt: Long,
        val label: String
    )

    /** Vatios redondeados a múltiplos de 5 (mínimo 5) para la firma. */
    fun wattsBucket(maxWatts: Double): Int =
        ((maxWatts / 5.0).roundToInt() * 5).coerceAtLeast(5)

    fun chargerStatsTyped(samples: List<ChargerSessionSample>): List<ChargerStats> {
        // Sesiones aprovechables: subió de verdad, duró algo y hubo
        // vatios medidos. El resto no dice nada del cargador.
        val valid = samples.filter {
            it.durationMin >= 10 && it.toLevel > it.fromLevel && it.maxWatts > 0.0
        }
        return valid
            .groupBy { it.plugType to wattsBucket(it.maxWatts) }
            .map { (key, group) ->
                val (type, bucket) = key
                val rates = group.map {
                    (it.toLevel - it.fromLevel) / (it.durationMin / 60.0)
                }
                val temps = group.map { it.maxTempC }.filter { it > 0.0 }
                ChargerStats(
                    signature = "${type.name}-${bucket}W",
                    plugType = type,
                    wattsBucket = bucket,
                    sessions = group.size,
                    avgRatePerHour = rates.takeIf { it.isNotEmpty() }?.average(),
                    medianRatePerHour = Calc.medianDouble(rates),
                    avgMaxTempC = temps.takeIf { it.isNotEmpty() }?.average(),
                    maxTempC = temps.maxOrNull(),
                    avgDurationMin = group.map { it.durationMin.toDouble() }.average(),
                    totalPointsGained = group.sumOf { it.toLevel - it.fromLevel },
                    lastUsedAt = group.maxOf { it.start },
                    label = when (type) {
                        PlugType.DESCONOCIDO ->
                            "Carga de ~$bucket W (tipo no registrado)"
                        PlugType.INALAMBRICO -> "Inalámbrico de ~$bucket W"
                        PlugType.PARED -> "Cargador de pared de ~$bucket W"
                        PlugType.USB -> "USB de ~$bucket W"
                        PlugType.MUELLE -> "Base de ~$bucket W"
                        PlugType.SIN_ENCHUFE -> "Carga de ~$bucket W"
                    }
                )
            }
            .sortedWith(
                compareByDescending<ChargerStats> { it.sessions }
                    .thenByDescending { it.lastUsedAt }
            )
    }

    /** Desde las sesiones guardadas hoy (sin tipo de enchufe). */
    fun chargerStats(sessions: List<ChargeSessionInfo>): List<ChargerStats> =
        chargerStatsTyped(sessions.map {
            ChargerSessionSample(
                start = it.start, end = it.end,
                fromLevel = it.fromLevel, toLevel = it.toLevel,
                maxWatts = it.maxWatts, maxTempC = it.maxTempC
            )
        })

    // =================================================================
    // 16. Ahorro por app: plan guiado de reposo profundo
    // =================================================================

    enum class StandbyBucket(
        val shellName: String,
        val label: String,
        val detail: String
    ) {
        ACTIVE("active", "Activo", "Sin restricción de reposo."),
        WORKING_SET(
            "working_set", "Uso frecuente",
            "Trabajos y alarmas casi normales."
        ),
        FREQUENT(
            "frequent", "Frecuente",
            "Trabajos agrupados; notificaciones con algo de retraso."
        ),
        RARE(
            "rare", "Poco frecuente",
            "Trabajos muy limitados; las notificaciones pueden tardar."
        ),
        RESTRICTED(
            "restricted", "Restringido",
            "Reposo profundo: casi nada en segundo plano hasta que la " +
                "abras. Las notificaciones pueden no llegar."
        );

        companion object {
            fun fromShellName(name: String): StandbyBucket? =
                entries.firstOrNull { it.shellName == name.trim().lowercase() }
        }
    }

    /** Paquete válido para interpolar en un comando: sin espacios ni
     *  símbolos, segmentos que empiezan por letra. */
    fun isValidPackageName(pkg: String): Boolean =
        Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
            .matches(pkg.trim())

    /** Comando exacto del cubo de reposo; null si el paquete no es
     *  válido (nunca se interpola texto libre en la shell). */
    fun standbyBucketCommand(pkg: String, bucket: StandbyBucket): String? =
        if (isValidPackageName(pkg)) {
            "am set-standby-bucket ${pkg.trim()} ${bucket.shellName}"
        } else null

    fun standbyBucketQueryCommand(pkg: String): String? =
        if (isValidPackageName(pkg)) {
            "am get-standby-bucket ${pkg.trim()}"
        } else null

    /** Parsea la salida de `am get-standby-bucket`: nombre o número
     *  (10 activo, 20 working_set, 30 frequent, 40 rare, 45
     *  restricted). Error o texto raro → null, no se adivina. */
    fun parseStandbyBucket(output: String): StandbyBucket? {
        val clean = output.trim().lowercase()
        if (clean.isEmpty() || clean.startsWith("error")) return null
        StandbyBucket.fromShellName(clean)?.let { return it }
        return when (clean.toIntOrNull()) {
            10 -> StandbyBucket.ACTIVE
            20 -> StandbyBucket.WORKING_SET
            30 -> StandbyBucket.FREQUENT
            40 -> StandbyBucket.RARE
            45 -> StandbyBucket.RESTRICTED
            else -> null
        }
    }

    data class AppSavingStep(
        val order: Int,
        val title: String,
        val detail: String,
        /** Comando exacto si el paso se hace por Shizuku; null si es
         *  manual en Ajustes. */
        val command: String? = null
    )

    data class AppSavingPlan(
        val packageName: String,
        val label: String,
        /** Cubo que de verdad se recomienda aplicar (puede ser menos
         *  duro que el pedido si la app es del sistema o crítica). */
        val effectiveBucket: StandbyBucket,
        val steps: List<AppSavingStep>,
        val warning: String
    )

    /**
     * Plan guiado de reposo profundo para una app. El cubo restringido
     * es el reposo profundo de Android; la «suspensión profunda» de
     * Samsung es otra lista propietaria que Baterion no puede tocar
     * sin pasar por Ajustes, y el plan lo dice. Apps del sistema o
     * que el usuario marca como críticas (mensajería, alarma, banco)
     * bajan a RARE: restringirlas suele romper notificaciones.
     */
    fun appSavingPlan(
        packageName: String,
        label: String,
        requestedBucket: StandbyBucket = StandbyBucket.RESTRICTED,
        isSystemApp: Boolean = false,
        isCriticalApp: Boolean = false
    ): AppSavingPlan {
        val pkg = packageName.trim()
        val effective = if (
            requestedBucket == StandbyBucket.RESTRICTED &&
            (isSystemApp || isCriticalApp)
        ) StandbyBucket.RARE else requestedBucket
        val setCmd = standbyBucketCommand(pkg, effective)
        val getCmd = standbyBucketQueryCommand(pkg)
        val revertCmd = standbyBucketCommand(pkg, StandbyBucket.ACTIVE)
        val steps = listOf(
            AppSavingStep(
                1, "Revisa si de verdad gasta",
                "Mira su tiempo en segundo plano en Uso. Restringir una " +
                    "app que casi no trabaja no ahorra nada y puede " +
                    "romper sus avisos."
            ),
            AppSavingStep(
                2, "Aplica el reposo «${effective.label}»",
                if (setCmd != null) {
                    "Con Shizuku activo y autorizado, Baterion ejecuta el " +
                        "comando exacto de abajo y luego lo verifica. Sin " +
                        "Shizuku: Ajustes → Cuidado del dispositivo → " +
                        "Batería → Límites de uso en segundo plano, y " +
                        "añádela tú a «Apps en suspensión profunda»."
                } else {
                    "El nombre de paquete no es válido, así que no se " +
                        "genera ningún comando. Hazlo en Ajustes → " +
                        "Cuidado del dispositivo → Batería → Límites de " +
                        "uso en segundo plano."
                },
                command = setCmd
            ),
            AppSavingStep(
                3, "Verifica que quedó aplicado",
                "Android puede rechazar el cambio en algunas apps. Solo " +
                    "se da por hecho si la lectura devuelve " +
                    "«${effective.shellName}».",
                command = getCmd
            ),
            AppSavingStep(
                4, "Pruébala un día",
                "Comprueba que sus notificaciones y sincronización " +
                    "siguen llegando como necesitas. Si algo falla, " +
                    "deshazlo con el comando de vuelta a «active».",
                command = revertCmd
            )
        )
        val warning = when {
            isSystemApp ->
                "Es una app del sistema: se recomienda «Poco frecuente» " +
                    "en vez de «Restringido», y aun así Android puede " +
                    "rechazarlo. No restrinjas apps de telefonía, " +
                    "mensajes o reloj."
            isCriticalApp ->
                "La marcaste como importante (avisos que no pueden " +
                    "fallar): se recomienda «Poco frecuente». Con " +
                    "«Restringido» sus notificaciones pueden no llegar " +
                    "hasta que la abras."
            else ->
                "Con «Restringido», $label casi no trabajará en segundo " +
                    "plano: notificaciones y copias pueden esperar a que " +
                    "la abras. Se deshace en cualquier momento."
        }
        return AppSavingPlan(pkg, label, effective, steps, warning)
    }

    // =================================================================
    // 17. Notificación persistente configurable (texto puro)
    // =================================================================

    data class PersistentNotifConfig(
        val showLevel: Boolean = true,
        val showLimit: Boolean = true,
        val showHz: Boolean = false,
        val showTemp: Boolean = false
    )

    data class PersistentNotifInput(
        val levelPct: Int,
        val charging: Boolean,
        val pluggedIn: Boolean,
        val limitPct: Int? = null,
        val currentHz: Double? = null,
        val tempC: Double? = null
    )

    data class NotifText(val title: String, val text: String)

    /**
     * Título y texto de la notificación permanente según los flags.
     * Lo que el flag pide y no hay dato se omite (Hz/temperatura),
     * salvo el límite: «Sin límite» es información, no un hueco.
     * El modo discreto (ocultar todo) lo sigue mandando
     * Prefs.hideNotification en el monitor, no esto.
     */
    fun persistentNotificationText(
        config: PersistentNotifConfig,
        input: PersistentNotifInput
    ): NotifText {
        val level = input.levelPct.coerceIn(0, 100)
        val stateLabel = when {
            input.charging -> "Cargando"
            input.pluggedIn -> "Conectado"
            else -> "Con batería"
        }
        val title = when {
            config.showLevel -> "$stateLabel · $level%"
            input.pluggedIn -> stateLabel
            else -> "Baterion"
        }
        val parts = mutableListOf<String>()
        if (config.showLimit) {
            parts += input.limitPct?.let {
                "Límite ${it.coerceIn(40, 100)}%"
            } ?: "Sin límite"
        }
        if (config.showHz && input.currentHz != null && input.currentHz > 0) {
            parts += "${input.currentHz.roundToInt()} Hz"
        }
        if (config.showTemp && input.tempC != null && input.tempC != 0.0) {
            parts += "${Calc.fmt1(input.tempC)} °C"
        }
        return NotifText(
            title = title,
            text = if (parts.isEmpty()) "Monitor de batería activo"
            else parts.joinToString(" · ")
        )
    }

    // =================================================================
    // 18. Historial de límites aplicados (fecha, límite, fuente)
    // =================================================================

    enum class LimitSource(val code: Char, val label: String) {
        MANUAL('M', "Manual"),
        HORARIO('H', "Horario noche/día"),
        HORARIO_MULTIPLE('X', "Horario múltiple"),
        CARGADOR('C', "Según cargador"),
        INALAMBRICO('Q', "Carga inalámbrica"),
        CARGA_COMPLETA('F', "Carga completa a tu hora"),
        VIAJE('V', "Perfil viaje"),
        WIFI('W', "Wi-Fi conocido"),
        CINE('N', "Modo cine"),
        LENTA_NOCHE('L', "Carga lenta nocturna"),
        TILE('T', "Tile de ajustes rápidos"),
        PERFIL('P', "Perfil"),
        DESCONOCIDA('?', "Fuente no registrada");

        companion object {
            fun fromCode(code: Char): LimitSource =
                entries.firstOrNull { it.code == code } ?: DESCONOCIDA
        }
    }

    data class LimitHistoryEntry(
        val appliedAt: Long,
        val limitPct: Int,
        val source: LimitSource
    )

    /**
     * Codifica como "epochMs:limite:fuente;..." ordenado por fecha,
     * quedándose con las últimas [maxEntries]. Formato pensado para
     * guardarse en una preferencia de texto, como el resto de
     * codificaciones de la app.
     */
    fun encodeLimitHistory(
        entries: List<LimitHistoryEntry>, maxEntries: Int = 200
    ): String = entries
        .filter { it.appliedAt > 0L && it.limitPct in 40..100 }
        .sortedBy { it.appliedAt }
        .takeLast(maxEntries.coerceAtLeast(1))
        .joinToString(";") { "${it.appliedAt}:${it.limitPct}:${it.source.code}" }

    /** Decodifica tolerando basura: las entradas inválidas se saltan,
     *  nunca tumban el historial entero. */
    fun decodeLimitHistory(encoded: String): List<LimitHistoryEntry> =
        encoded.split(";").mapNotNull { part ->
            val fields = part.trim().split(":")
            if (fields.size != 3) return@mapNotNull null
            val at = fields[0].toLongOrNull() ?: return@mapNotNull null
            val pct = fields[1].toIntOrNull() ?: return@mapNotNull null
            val code = fields[2].singleOrNull() ?: return@mapNotNull null
            if (at <= 0L || pct !in 40..100) null
            else LimitHistoryEntry(at, pct, LimitSource.fromCode(code))
        }.sortedBy { it.appliedAt }

    /**
     * Añade una aplicación al historial codificado. Si la última
     * entrada es el mismo límite y fuente de hace menos de un minuto
     * no duplica: el monitor reconcilia cada minuto y llenaría el
     * historial de copias de la misma aplicación.
     */
    fun appendLimitHistory(
        encoded: String,
        entry: LimitHistoryEntry,
        maxEntries: Int = 200
    ): String {
        val current = decodeLimitHistory(encoded)
        val last = current.lastOrNull()
        if (last != null && last.limitPct == entry.limitPct &&
            last.source == entry.source &&
            entry.appliedAt - last.appliedAt in 0 until 60_000L
        ) {
            return encodeLimitHistory(current, maxEntries)
        }
        return encodeLimitHistory(current + entry, maxEntries)
    }

    data class LimitNightSummary(
        /** Medianoche local del día en que empezó la noche. Las
         *  aplicaciones de madrugada (antes de las 12:00) cuentan en
         *  la noche anterior. */
        val nightOf: Long,
        val entries: Int,
        val firstAppliedAt: Long,
        val lastAppliedAt: Long,
        /** Límite que quedó vigente al final de la noche. */
        val lastLimitPct: Int,
        val minLimitPct: Int,
        val maxLimitPct: Int,
        val sources: Set<LimitSource>
    )

    fun limitHistoryByNight(
        entries: List<LimitHistoryEntry>
    ): List<LimitNightSummary> = entries
        .filter { it.appliedAt > 0L }
        .groupBy { nightOfMs(it.appliedAt) }
        .map { (night, group) ->
            val sorted = group.sortedBy { it.appliedAt }
            LimitNightSummary(
                nightOf = night,
                entries = sorted.size,
                firstAppliedAt = sorted.first().appliedAt,
                lastAppliedAt = sorted.last().appliedAt,
                lastLimitPct = sorted.last().limitPct,
                minLimitPct = sorted.minOf { it.limitPct },
                maxLimitPct = sorted.maxOf { it.limitPct },
                sources = sorted.map { it.source }.toSet()
            )
        }
        .sortedByDescending { it.nightOf }

    fun limitNightSummaryText(summary: LimitNightSummary): String {
        val day = SimpleDateFormat("EEE d MMM", Locale("es"))
            .format(Date(summary.nightOf))
        val sources = summary.sources.joinToString(", ") { it.label.lowercase() }
        val range = if (summary.minLimitPct == summary.maxLimitPct) {
            "límite ${summary.lastLimitPct}%"
        } else {
            "límites entre ${summary.minLimitPct}% y ${summary.maxLimitPct}%, " +
                "quedó en ${summary.lastLimitPct}%"
        }
        return "Noche del $day: $range ($sources), " +
            "${summary.entries} ${if (summary.entries == 1) "aplicación" else "aplicaciones"}."
    }

    private fun nightOfMs(time: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = time }
        if (cal.get(Calendar.HOUR_OF_DAY) < 12) {
            cal.add(Calendar.DAY_OF_MONTH, -1)
        }
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    // =================================================================
    // 19. Prueba de autonomía antes/después
    // =================================================================

    data class AutonomyMeasurement(
        val label: String,
        val measuredAt: Long,
        /** Ritmo medido en %/h; si es null se deriva de niveles y
         *  duración cuando se puede. */
        val drainPerHour: Double? = null,
        val durationMin: Long = 0L,
        val fromLevel: Int? = null,
        val toLevel: Int? = null,
        val screenOnMin: Long? = null
    ) {
        /** Ritmo usable o null: sin ritmo no se compara nada. */
        val ratePerHour: Double?
            get() {
                drainPerHour?.takeIf { it > 0.0 }?.let { return it }
                val from = fromLevel ?: return null
                val to = toLevel ?: return null
                if (durationMin < 30 || from <= to) return null
                return (from - to) / (durationMin / 60.0)
            }
    }

    /** Desde la prueba de drenaje existente; null si no hay resultado. */
    fun autonomyFromDrainTest(
        label: String,
        state: DrainTestState,
        measuredAt: Long
    ): AutonomyMeasurement? {
        val rate = state.resultPerHour?.takeIf { it > 0.0 } ?: return null
        return AutonomyMeasurement(
            label = label,
            measuredAt = measuredAt,
            drainPerHour = rate,
            durationMin = state.resultMinutes,
            fromLevel = state.startLevel.takeIf { it in 1..100 }
        )
    }

    enum class AutonomyVerdict(val label: String) {
        MEJORA("Mejora clara"),
        EMPEORA("Empeora"),
        SIN_CAMBIO_CLARO("Sin cambio claro"),
        SIN_DATOS("Sin datos para comparar")
    }

    data class AutonomyComparison(
        val before: AutonomyMeasurement,
        val after: AutonomyMeasurement,
        val beforeRatePerHour: Double?,
        val afterRatePerHour: Double?,
        /** después − antes, en %/h (negativo = gasta menos). */
        val deltaPerHour: Double?,
        /** Cambio relativo en % (negativo = mejora). */
        val deltaPercent: Double?,
        val verdict: AutonomyVerdict,
        /** Avisos de comparabilidad (medición corta, duraciones muy
         *  distintas, niveles de partida lejanos). */
        val warnings: List<String>,
        /** Informe en texto listo para compartir. */
        val reportText: String
    )

    /**
     * Compara dos mediciones de autonomía. Solo habla de mejora o
     * empeoramiento si el cambio es ≥10% relativo y ≥0,2 %/h: por
     * debajo de eso entra en el ruido de una sola medición. Los
     * avisos de comparabilidad van siempre en el informe.
     */
    fun compareAutonomy(
        before: AutonomyMeasurement,
        after: AutonomyMeasurement
    ): AutonomyComparison {
        val beforeRate = before.ratePerHour
        val afterRate = after.ratePerHour
        val warnings = mutableListOf<String>()
        if (before.durationMin in 1 until 120 || after.durationMin in 1 until 120) {
            warnings += "Alguna medición duró menos de 2 horas: el ritmo " +
                "de una medición corta se mueve mucho con cualquier uso."
        }
        if (before.durationMin > 0 && after.durationMin > 0) {
            val ratio = maxOf(before.durationMin, after.durationMin).toDouble() /
                minOf(before.durationMin, after.durationMin)
            if (ratio > 2.0) {
                warnings += "Las duraciones son muy distintas " +
                    "(${before.durationMin} min frente a " +
                    "${after.durationMin} min): la comparación es orientativa."
            }
        }
        val fromBefore = before.fromLevel
        val fromAfter = after.fromLevel
        if (fromBefore != null && fromAfter != null &&
            abs(fromBefore - fromAfter) > 30
        ) {
            warnings += "Partieron de niveles muy distintos " +
                "($fromBefore% frente a $fromAfter%): el medidor no baja " +
                "igual de rápido en toda la escala."
        }
        val delta = if (beforeRate != null && afterRate != null) {
            afterRate - beforeRate
        } else null
        val deltaPct = if (delta != null && beforeRate != null && beforeRate > 0) {
            delta / beforeRate * 100.0
        } else null
        val verdict = when {
            delta == null || deltaPct == null -> AutonomyVerdict.SIN_DATOS
            deltaPct <= -10.0 && delta <= -0.2 -> AutonomyVerdict.MEJORA
            deltaPct >= 10.0 && delta >= 0.2 -> AutonomyVerdict.EMPEORA
            else -> AutonomyVerdict.SIN_CAMBIO_CLARO
        }
        val report = buildAutonomyReport(
            before, after, beforeRate, afterRate, delta, deltaPct,
            verdict, warnings
        )
        return AutonomyComparison(
            before = before, after = after,
            beforeRatePerHour = beforeRate, afterRatePerHour = afterRate,
            deltaPerHour = delta, deltaPercent = deltaPct,
            verdict = verdict, warnings = warnings, reportText = report
        )
    }

    private fun buildAutonomyReport(
        before: AutonomyMeasurement,
        after: AutonomyMeasurement,
        beforeRate: Double?,
        afterRate: Double?,
        delta: Double?,
        deltaPct: Double?,
        verdict: AutonomyVerdict,
        warnings: List<String>
    ): String {
        val fmt = SimpleDateFormat("d MMM yyyy, HH:mm", Locale("es"))
        fun line(m: AutonomyMeasurement, rate: Double?): String {
            val whenText = if (m.measuredAt > 0L) {
                fmt.format(Date(m.measuredAt))
            } else "sin fecha"
            val rateText = rate?.let { "${Calc.fmt2(it)} %/h" }
                ?: "sin ritmo medido"
            val durationText = if (m.durationMin > 0) {
                " en ${Calc.fmtDuration(m.durationMin)}"
            } else ""
            val screenText = m.screenOnMin?.let {
                ", pantalla encendida ${Calc.fmtDuration(it)}"
            } ?: ""
            return "• ${m.label} ($whenText): $rateText$durationText$screenText"
        }
        val sb = StringBuilder()
        sb.appendLine("Prueba de autonomía antes/después — Baterion")
        sb.appendLine(line(before, beforeRate))
        sb.appendLine(line(after, afterRate))
        when (verdict) {
            AutonomyVerdict.SIN_DATOS ->
                sb.appendLine(
                    "Veredicto: sin datos para comparar. Hacen falta dos " +
                        "mediciones con ritmo real."
                )
            AutonomyVerdict.SIN_CAMBIO_CLARO ->
                sb.appendLine(
                    "Veredicto: sin cambio claro " +
                        "(${Calc.fmt2(delta!!)} %/h, ${Calc.fmt1(deltaPct!!)}%). " +
                        "Está dentro del ruido de una sola medición."
                )
            AutonomyVerdict.MEJORA ->
                sb.appendLine(
                    "Veredicto: mejora clara, gasta " +
                        "${Calc.fmt2(abs(delta!!))} %/h menos " +
                        "(${Calc.fmt1(abs(deltaPct!!))}% menos)."
                )
            AutonomyVerdict.EMPEORA ->
                sb.appendLine(
                    "Veredicto: empeora, gasta ${Calc.fmt2(delta!!)} %/h " +
                        "más (${Calc.fmt1(deltaPct!!)}% más)."
                )
        }
        warnings.forEach { sb.appendLine("Aviso: $it") }
        sb.append(
            "Una sola medición antes y otra después no prueban la causa: " +
                "un uso distinto entre ambas también explica diferencias."
        )
        return sb.toString()
    }

    // =================================================================
    // 20. Accesos en bloqueo/AOD: qué permite el sistema
    // =================================================================

    enum class AccessRoute {
        TILE_LIMITE, TILE_MODO_PASO,
        ATAJO_LIMITE, ATAJO_MODO_PASO,
        AJUSTES_AOD, AJUSTES_PANTALLA, AJUSTES_BLOQUEO
    }

    data class AccessOption(
        val route: AccessRoute,
        val title: String,
        val detail: String,
        /** true solo si el llamador comprobó que la vía existe en
         *  este teléfono (tile registrado, ajuste resoluble...). */
        val available: Boolean,
        /** Código de acción para que la integración lo ejecute:
         *  "tile:limit", "tile:pass", "shortcut:limit_on",
         *  "shortcut:pass_on", "settings:aod", "settings:display",
         *  "settings:lock". */
        val action: String
    )

    data class LockAodAccess(
        val options: List<AccessOption>,
        /** Límite honesto de la plataforma, listo para la UI. */
        val honestNote: String
    )

    /**
     * Qué accesos reales hay desde bloqueo/AOD. Android no deja que
     * una app normal ponga botones propios en la pantalla de bloqueo
     * ni en el AOD (eso lo decide el fabricante). Lo que sí existe en
     * Baterion: los tiles de ajustes rápidos (ChargeLimitTile y
     * PassThroughTile, accesibles desde bloqueo si el usuario los
     * añade y su teléfono lo permite) y los atajos del icono
     * (limit_on/pass_on de shortcuts.xml, con el teléfono
     * desbloqueado). El AOD solo se configura en los ajustes de
     * Samsung; Baterion puede llevarte allí, no cambiarlo por ti.
     */
    fun lockAodAccess(
        sdkInt: Int,
        aodSettingsAvailable: Boolean,
        tilesRegistered: Boolean = true,
        shortcutsAvailable: Boolean = true
    ): LockAodAccess {
        val options = listOf(
            AccessOption(
                AccessRoute.TILE_LIMITE,
                "Tile «Límite de carga» en ajustes rápidos",
                "Añádelo al panel de ajustes rápidos y podrás tocarlo " +
                    "también desde la pantalla de bloqueo, si tu " +
                    "teléfono deja abrir el panel bloqueado.",
                available = tilesRegistered && sdkInt >= 24,
                action = "tile:limit"
            ),
            AccessOption(
                AccessRoute.TILE_MODO_PASO,
                "Tile «Modo de paso» en ajustes rápidos",
                "Igual que el del límite: vive en el panel de ajustes " +
                    "rápidos, no en la pantalla de bloqueo misma.",
                available = tilesRegistered && sdkInt >= 24,
                action = "tile:pass"
            ),
            AccessOption(
                AccessRoute.ATAJO_LIMITE,
                "Atajo del icono: activar límite",
                "Mantén pulsado el icono de Baterion (teléfono " +
                    "desbloqueado). No aparece en bloqueo ni en el AOD.",
                available = shortcutsAvailable && sdkInt >= 25,
                action = "shortcut:limit_on"
            ),
            AccessOption(
                AccessRoute.ATAJO_MODO_PASO,
                "Atajo del icono: modo de paso",
                "Mantén pulsado el icono de Baterion (teléfono " +
                    "desbloqueado). No aparece en bloqueo ni en el AOD.",
                available = shortcutsAvailable && sdkInt >= 25,
                action = "shortcut:pass_on"
            ),
            AccessOption(
                AccessRoute.AJUSTES_AOD,
                "Ajustes de Always On Display",
                if (aodSettingsAvailable) {
                    "Baterion te lleva a la pantalla de AOD de Samsung; " +
                        "el cambio lo tocas tú. Ninguna app normal puede " +
                        "poner controles propios en el AOD."
                } else {
                    "Este teléfono no expone la pantalla de AOD de " +
                        "Samsung; se abrirían los ajustes de pantalla."
                },
                available = aodSettingsAvailable,
                action = "settings:aod"
            ),
            AccessOption(
                AccessRoute.AJUSTES_PANTALLA,
                "Ajustes de pantalla",
                "Respaldo genérico si no hay pantalla de AOD propia.",
                available = true,
                action = "settings:display"
            ),
            AccessOption(
                AccessRoute.AJUSTES_BLOQUEO,
                "Ajustes de bloqueo y seguridad",
                "Ahí se decide qué se ve en la pantalla de bloqueo " +
                    "(notificaciones, accesos directos del fabricante). " +
                    "Baterion no puede añadir los suyos.",
                available = true,
                action = "settings:lock"
            )
        )
        return LockAodAccess(
            options = options,
            honestNote = "Android no permite que Baterion ponga botones " +
                "propios en la pantalla de bloqueo ni en el Always On " +
                "Display: eso lo controla Samsung. Lo más cercano y " +
                "real son los tiles de ajustes rápidos (accesibles " +
                "desde bloqueo en muchos teléfonos) y los atajos del " +
                "icono ya desbloqueado."
        )
    }
}
