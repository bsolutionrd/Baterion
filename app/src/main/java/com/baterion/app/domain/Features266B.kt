package com.baterion.app.domain

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

/**
 * Lógica pura de la parte B de la 2.6.6:
 *
 *  - (4) Historial de carga por día: agregación de las sesiones de
 *    carga/uso, informes nocturnos y muestras de nivel que YA guarda
 *    la base (db/Database), más los datos listos para una gráfica de
 *    barras. No se crea ninguna tabla ni registro nuevo.
 *  - (8) Prueba guiada de drenaje antes/después: pasos, estado,
 *    validez (enchufado o pantalla encendida durante la prueba la
 *    invalidan), %/h con su incertidumbre por la cuantización del
 *    nivel (punto a punto) y comparación honesta que solo declara
 *    mejora/empeoramiento si la diferencia supera esa incertidumbre.
 *    Sustituye en intención a la prueba manual actual (start/finish
 *    sin condiciones y antes/después como dos números sin fecha ni
 *    duración en Prefs.drainBeforePerHour/drainAfterPerHour), sin
 *    borrarla: [legacyMeasurement] convierte esos números viejos y
 *    la comparación los declara no comparables en firme.
 *  - (10) Modo viaje de un toque reversible: plan puro. No duplica
 *    el perfil VIAJE de [Profiles250] (ese cambia Hz, brillo y Doze
 *    y se restaura a los originales de Mods) ni el «perfil viaje»
 *    por roaming de la 2.4.0 (solo sube el límite a 100 en roaming):
 *    esto guarda el estado previo exacto de lo que toca (límite,
 *    radios/datos, sincronización) y al apagar vuelve a ese estado,
 *    mande el perfil que mande. La aplicación vive en
 *    data/Features266BData reutilizando ChargeLimit/RadioControl/
 *    Mods250.setLimitTempDisabled.
 *  - (7) Mejora de la copia automática SAF que ya existe
 *    (data/Backup250 + Mods250.maybeBackupLocked): allí se escribe
 *    con "wt" y nunca se lee de vuelta, el último resultado es un
 *    texto suelto y un fallo solo se ve si el usuario abre Mods.
 *    Aquí va el juicio puro de la verificación tras escribir, el
 *    historial de últimas copias y cuándo avisar de un fallo sin
 *    spamear. La lectura de vuelta y la notificación, en
 *    data/Features266BData.
 *
 * Sin Android: solo números, texto y planes. Nada se afirma como
 * aplicado ni medido si los datos no lo sostienen; lo desconocido
 * va como null o como aviso, nunca como un valor inventado.
 *
 * Convenciones de serialización: String para DataStore, campos
 * separados por '|' con cabecera versionada; null se codifica
 * vacío. Decodificar algo roto devuelve null (o lista vacía en el
 * historial de copias), nunca un estado a medias.
 */
object Features266B {

    // ================================================================
    // (4) Historial de carga por día
    // ================================================================

    /**
     * Un día natural (zona horaria del teléfono) agregado desde lo
     * que ya existe:
     *
     *  - Sesiones de carga/uso e informes nocturnos se atribuyen
     *    enteros al día en que EMPEZARON. Una sesión que cruza la
     *    medianoche no se reparte entre dos días (repartir puntos
     *    sería inventar): se cuenta en [sessionsCrossingMidnight]
     *    para que la UI pueda decirlo.
     *  - [chargedPoints]/[usedPoints] salen de las sesiones
     *    registradas, no de restar muestras: las muestras son
     *    escasas (el monitor puede dormir) y su diferencia no es
     *    una medición de carga.
     *  - [pluggedMinutesEstimate]/[screenOnMinutesEstimate] sí salen
     *    de las muestras y son ESTIMACIONES: cada intervalo entre
     *    dos muestras se atribuye al estado de la primera y los
     *    huecos de más de 30 min cuentan como desconocidos
     *    ([sampleUnknownMinutes]), no como pantalla apagada.
     *    Ojo: en la base, LevelSample.charging guarda en realidad
     *    «enchufado» (Repository.recordSample pasa pluggedIn), y
     *    [LevelPoint.charging] hereda ese significado.
     *  - [hasData] distingue «día sin ningún dato» (monitor apagado,
     *    app recién instalada) de «día con datos y cero cargas»:
     *    la gráfica debe pintar hueco en el primero y barra a cero
     *    en el segundo.
     */
    data class DayChargeHistory(
        val year: Int,
        /** Mes 1–12. */
        val month: Int,
        val day: Int,
        /** Epoch ms del inicio del día en la zona usada. */
        val dayStartMs: Long,
        val hasData: Boolean,
        // Carga (sesiones registradas)
        val chargeSessions: Int,
        /** Puntos cargados en total (suma de subidas por sesión). */
        val chargedPoints: Int,
        val chargedMinutes: Long,
        /** Sesiones que llegaron a 99–100 %. */
        val chargesToFull: Int,
        /** Sesiones que empezaron este día y acabaron al siguiente. */
        val sessionsCrossingMidnight: Int,
        /** Media de los vatios máximos por sesión; null sin sesiones
         *  con vatios registrados (> 0). */
        val avgSessionMaxWatts: Double?,
        val maxTempC: Double?,
        // Uso y noche
        val useSessions: Int,
        val usedPoints: Int,
        /** Minutos de pantalla de las sesiones de uso registradas. */
        val screenOnMinutes: Long,
        val nightReports: Int,
        val nightDropPoints: Int,
        /** %/h nocturno medio ponderado por duración; null sin noche. */
        val nightAvgPerHour: Double?,
        // Muestras de nivel del día
        val samples: Int,
        val firstLevel: Int?,
        val lastLevel: Int?,
        val minLevel: Int?,
        val maxLevel: Int?,
        /** Nivel final más alto de las sesiones de carga del día. */
        val maxChargeToLevel: Int?,
        /** Estimaciones desde muestras; ver la nota de la clase. */
        val pluggedMinutesEstimate: Long,
        val screenOnMinutesEstimate: Long,
        val sampleCoveredMinutes: Long,
        val sampleUnknownMinutes: Long
    )

    enum class DayMetric(val label: String, val unit: String) {
        PUNTOS_CARGADOS("Puntos cargados", "pts"),
        MINUTOS_CARGANDO("Tiempo cargando", "min"),
        SESIONES_CARGA("Sesiones de carga", ""),
        PUNTOS_USADOS("Puntos usados", "pts"),
        PANTALLA_MIN("Pantalla encendida", "min"),
        NIVEL_MAXIMO("Nivel máximo", "%")
    }

    /**
     * Un punto de la gráfica de barras. [value] null = día sin datos
     * para esa métrica (pintar hueco, no cero). [fraction] es
     * value/máximo de la serie (0..1) para la altura de la barra;
     * 0 si toda la serie es cero o sin datos.
     */
    data class DayChartPoint(
        val dayStartMs: Long,
        /** «27 dic» listo para el eje. */
        val label: String,
        val value: Double?,
        val fraction: Double
    )

    data class DayHistorySummary(
        val days: Int,
        val daysWithData: Int,
        val totalChargeSessions: Int,
        val totalChargedPoints: Int,
        val totalChargedMinutes: Long,
        val totalChargesToFull: Int,
        /** Media por día CON datos; null si ningún día tiene datos. */
        val avgChargedPointsPerActiveDay: Double?,
        val avgChargeSessionsPerActiveDay: Double?
    )

    private val MONTHS_ES = listOf(
        "ene", "feb", "mar", "abr", "may", "jun",
        "jul", "ago", "sep", "oct", "nov", "dic"
    )

    private fun dayStartMs(timeMs: Long, zone: TimeZone): Long {
        val cal = Calendar.getInstance(zone).apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun addDays(dayStartMs: Long, days: Int, zone: TimeZone): Long {
        val cal = Calendar.getInstance(zone).apply {
            timeInMillis = dayStartMs
            add(Calendar.DAY_OF_YEAR, days)
        }
        return cal.timeInMillis
    }

    /**
     * Historial de los últimos [daysBack] días naturales terminando
     * hoy (el día de [nowMs] en [zone]), de más antiguo a más
     * reciente, incluyendo los días sin datos ([DayChargeHistory.hasData]
     * false) para que la gráfica no junte días no consecutivos.
     *
     * Límites reales de la fuente, para no prometer de más: las
     * muestras se podan a 30 días (Repository.recordSample) y el DAO
     * devuelve como mucho 60 sesiones de carga, 60 de uso y 30
     * noches; con [daysBack] grande los días viejos pueden salir
     * sin datos aunque se cargara. La UI debería quedarse en
     * 7/14/30 días y decir «según lo registrado».
     */
    fun chargeHistoryByDay(
        charges: List<ChargeSessionInfo>,
        uses: List<UseSessionInfo>,
        nights: List<NightReport>,
        samples: List<LevelPoint>,
        daysBack: Int = 14,
        nowMs: Long,
        zone: TimeZone = TimeZone.getDefault()
    ): List<DayChargeHistory> {
        val count = daysBack.coerceIn(1, 366)
        val todayStart = dayStartMs(nowMs, zone)
        val starts = (count - 1 downTo 0).map { addDays(todayStart, -it, zone) }
        val startSet = starts.toHashSet()

        fun <T> byStartDay(items: List<T>, startOf: (T) -> Long): Map<Long, List<T>> =
            items.filter { startOf(it) > 0L }
                .groupBy { dayStartMs(startOf(it), zone) }
                .filterKeys { it in startSet }

        val chargesByDay = byStartDay(
            charges.filter { it.end >= it.start }
        ) { it.start }
        val usesByDay = byStartDay(
            uses.filter { it.end >= it.start }
        ) { it.start }
        val nightsByDay = byStartDay(
            nights.filter { it.end >= it.start }
        ) { it.start }
        val samplesByDay = byStartDay(
            samples.filter { it.level in 0..100 }
        ) { it.time }

        return starts.map { start ->
            val cal = Calendar.getInstance(zone).apply { timeInMillis = start }
            val nextStart = addDays(start, 1, zone)
            val dayCharges = chargesByDay[start].orEmpty()
            val dayUses = usesByDay[start].orEmpty()
            val dayNights = nightsByDay[start].orEmpty()
            val daySamples = samplesByDay[start].orEmpty().sortedBy { it.time }

            val watts = dayCharges.map { it.maxWatts }.filter { it > 0.0 }
            val nightMinutes = dayNights.sumOf { (it.end - it.start) / 60000L }
            val intervals = sampleIntervals(daySamples, nextStart)

            DayChargeHistory(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
                day = cal.get(Calendar.DAY_OF_MONTH),
                dayStartMs = start,
                hasData = dayCharges.isNotEmpty() || dayUses.isNotEmpty() ||
                    dayNights.isNotEmpty() || daySamples.isNotEmpty(),
                chargeSessions = dayCharges.size,
                chargedPoints = dayCharges.sumOf {
                    (it.toLevel - it.fromLevel).coerceAtLeast(0)
                },
                chargedMinutes = dayCharges.sumOf { it.durationMin },
                chargesToFull = dayCharges.count { it.toLevel >= 99 },
                sessionsCrossingMidnight =
                    dayCharges.count { it.end >= nextStart } +
                        dayUses.count { it.end >= nextStart },
                avgSessionMaxWatts =
                    if (watts.isEmpty()) null else watts.average(),
                maxTempC = dayCharges.map { it.maxTempC }
                    .filter { it > 0.0 }.maxOrNull(),
                useSessions = dayUses.size,
                usedPoints = dayUses.sumOf {
                    (it.fromLevel - it.toLevel).coerceAtLeast(0)
                },
                screenOnMinutes = dayUses.sumOf { it.screenOnMin.coerceAtLeast(0) },
                nightReports = dayNights.size,
                nightDropPoints = dayNights.sumOf {
                    (it.fromLevel - it.toLevel).coerceAtLeast(0)
                },
                nightAvgPerHour = if (nightMinutes > 0) {
                    dayNights.sumOf {
                        it.perHour * ((it.end - it.start) / 60000L)
                    } / nightMinutes
                } else null,
                samples = daySamples.size,
                firstLevel = daySamples.firstOrNull()?.level,
                lastLevel = daySamples.lastOrNull()?.level,
                minLevel = daySamples.minOfOrNull { it.level },
                maxLevel = daySamples.maxOfOrNull { it.level },
                maxChargeToLevel = dayCharges.maxOfOrNull { it.toLevel },
                pluggedMinutesEstimate = intervals.pluggedMin,
                screenOnMinutesEstimate = intervals.screenOnMin,
                sampleCoveredMinutes = intervals.coveredMin,
                sampleUnknownMinutes = intervals.unknownMin
            )
        }
    }

    /** Totales y medias por día con datos de una serie ya agregada. */
    fun chargeHistorySummary(days: List<DayChargeHistory>): DayHistorySummary {
        val active = days.count { it.hasData }
        return DayHistorySummary(
            days = days.size,
            daysWithData = active,
            totalChargeSessions = days.sumOf { it.chargeSessions },
            totalChargedPoints = days.sumOf { it.chargedPoints },
            totalChargedMinutes = days.sumOf { it.chargedMinutes },
            totalChargesToFull = days.sumOf { it.chargesToFull },
            avgChargedPointsPerActiveDay = if (active > 0) {
                days.sumOf { it.chargedPoints }.toDouble() / active
            } else null,
            avgChargeSessionsPerActiveDay = if (active > 0) {
                days.sumOf { it.chargeSessions }.toDouble() / active
            } else null
        )
    }

    /**
     * Serie lista para barras. Un día sin datos da value null en
     * todas las métricas; un día con datos y cero cargas da 0 real.
     * NIVEL_MAXIMO usa el máximo de muestras y, si no hay muestras,
     * el nivel final de las sesiones de carga del día; sin ninguna
     * de las dos, null aunque el día tenga otros datos.
     */
    fun dayChart(
        days: List<DayChargeHistory>,
        metric: DayMetric
    ): List<DayChartPoint> {
        val values = days.map { d ->
            if (!d.hasData) null else when (metric) {
                DayMetric.PUNTOS_CARGADOS -> d.chargedPoints.toDouble()
                DayMetric.MINUTOS_CARGANDO -> d.chargedMinutes.toDouble()
                DayMetric.SESIONES_CARGA -> d.chargeSessions.toDouble()
                DayMetric.PUNTOS_USADOS -> d.usedPoints.toDouble()
                DayMetric.PANTALLA_MIN -> d.screenOnMinutes.toDouble()
                DayMetric.NIVEL_MAXIMO ->
                    (d.maxLevel ?: d.maxChargeToLevel)?.toDouble()
            }
        }
        val max = values.filterNotNull().maxOrNull() ?: 0.0
        return days.mapIndexed { i, d ->
            val v = values[i]
            DayChartPoint(
                dayStartMs = d.dayStartMs,
                label = "${d.day} ${MONTHS_ES[(d.month - 1).coerceIn(0, 11)]}",
                value = v,
                fraction = if (v != null && max > 0.0) {
                    (v / max).coerceIn(0.0, 1.0)
                } else 0.0
            )
        }
    }

    // ---- Intervalos entre muestras (compartido día / prueba) ----

    internal data class IntervalStats(
        val screenOnMin: Long,
        val pluggedMin: Long,
        val coveredMin: Long,
        val unknownMin: Long
    )

    /**
     * Minutos por estado entre muestras ordenadas, hasta [untilMs].
     * Cada intervalo se atribuye al estado de su primera muestra;
     * un hueco mayor que [maxGapMinutes] es desconocido entero (el
     * monitor dormido no prueba pantalla apagada ni desenchufado).
     * El tramo tras la última muestra hasta [untilMs] también es
     * desconocido si supera el hueco máximo; si no, se atribuye a
     * la última muestra.
     */
    internal fun sampleIntervals(
        sortedSamples: List<LevelPoint>,
        untilMs: Long,
        maxGapMinutes: Long = 30L
    ): IntervalStats {
        var screen = 0L
        var plugged = 0L
        var covered = 0L
        var unknown = 0L
        fun add(from: LevelPoint, toMs: Long) {
            val minutes = (toMs - from.time) / 60000L
            if (minutes <= 0L) return
            if (minutes > maxGapMinutes) {
                unknown += minutes
                return
            }
            covered += minutes
            if (from.screenOn) screen += minutes
            if (from.charging) plugged += minutes
        }
        for (i in sortedSamples.indices) {
            val next = sortedSamples.getOrNull(i + 1)?.time ?: untilMs
            add(sortedSamples[i], minOf(next, untilMs))
        }
        return IntervalStats(screen, plugged, covered, unknown)
    }


    // ================================================================
    // (8) Prueba guiada de drenaje antes/después
    // ================================================================

    /** Qué medición es: antes de aplicar correcciones o después. */
    enum class DrainSlot(val label: String) {
        ANTES("Antes"), DESPUES("Después")
    }

    /**
     * Pasos de preparación que la UI presenta como lista marcable.
     * Los tres primeros son obligatorios para poder empezar (sin
     * ellos la medición no es de reposo); el resto son consejos que
     * mejoran la comparabilidad y no bloquean.
     */
    enum class GuidedStep(
        val label: String,
        val detail: String,
        val required: Boolean
    ) {
        DESENCHUFAR(
            "Desenchufa el cargador",
            "La prueba mide el gasto en reposo sin cargar. Si se " +
                "enchufa durante la prueba, quedará invalidada.",
            required = true
        ),
        PANTALLA_APAGADA(
            "Apaga la pantalla y no lo uses",
            "Déjalo quieto, boca abajo si quieres. Usarlo con la " +
                "pantalla encendida invalida la medición de reposo.",
            required = true
        ),
        ESPERAR(
            "Espera al menos 30 minutos",
            "El nivel se mueve de punto en punto: con menos tiempo " +
                "el %/h sale demasiado impreciso. Una hora es mejor; " +
                "una noche entera, lo más fiable.",
            required = true
        ),
        MISMA_HORA(
            "Haz el antes y el después a horas parecidas",
            "De noche y de día el teléfono no gasta igual. Comparar " +
                "una siesta con una noche engaña.",
            required = false
        ),
        NIVEL_PARECIDO(
            "Empieza con un nivel parecido",
            "Cerca del 100 % el nivel baja más lento al principio; " +
                "empezar ambas veces entre 40 y 80 % compara mejor.",
            required = false
        ),
        SIN_CAMBIOS(
            "No cambies nada más entre el antes y el después",
            "Si además de la corrección instalas o borras apps, no " +
                "se sabrá qué causó la diferencia.",
            required = false
        )
    }

    fun guidedSteps(): List<GuidedStep> = GuidedStep.entries

    data class GuidedDrainConfig(
        /** Mínimo para que el %/h signifique algo. */
        val minMinutes: Long = 30L,
        /** A partir de aquí la medición se considera sólida. */
        val recommendedMinutes: Long = 60L,
        /** Pantalla encendida tolerada (mirar la hora al empezar…). */
        val maxScreenOnMinutes: Long = 5L,
        /** …o este porcentaje del tiempo, lo que sea mayor. */
        val maxScreenOnPercent: Int = 15,
        /** Minutos enchufado tolerados según muestras (0 = ninguno;
         *  se deja 1 por la muestra del instante de desenchufar). */
        val maxPluggedMinutes: Long = 1L
    ) {
        fun sanitized(): GuidedDrainConfig = copy(
            minMinutes = minMinutes.coerceIn(5L, 24L * 60L),
            recommendedMinutes = recommendedMinutes
                .coerceIn(minMinutes.coerceIn(5L, 24L * 60L), 48L * 60L),
            maxScreenOnMinutes = maxScreenOnMinutes.coerceIn(0L, 120L),
            maxScreenOnPercent = maxScreenOnPercent.coerceIn(0, 100),
            maxPluggedMinutes = maxPluggedMinutes.coerceIn(0L, 60L)
        )
    }

    enum class GuidedPhase {
        /** Midiendo: esperando a que pase el tiempo. */
        MIDIENDO,
        /** Terminada y válida (ya hay medición). */
        COMPLETADA,
        /** Terminada pero no válida: [GuidedDrainState.invalidReason]. */
        INVALIDADA,
        CANCELADA
    }

    /**
     * Estado persistible de la prueba guiada. La UI lo guarda
     * codificado ([encodeGuidedState]) donde decida el integrador
     * (p. ej. un campo nuevo de SessionState/Prefs); aquí no se
     * toca ninguna preferencia existente.
     */
    data class GuidedDrainState(
        val phase: GuidedPhase = GuidedPhase.MIDIENDO,
        val slot: DrainSlot = DrainSlot.ANTES,
        val startedAtMs: Long = 0L,
        val startLevel: Int = 0,
        val stepsDone: Set<GuidedStep> = emptySet(),
        val invalidReason: String? = null
    ) {
        val running: Boolean get() = phase == GuidedPhase.MIDIENDO
    }

    fun encodeGuidedState(state: GuidedDrainState): String = listOf(
        "GD266v1", state.phase.name, state.slot.name,
        state.startedAtMs.toString(), state.startLevel.toString(),
        state.stepsDone.joinToString(",") { it.name },
        (state.invalidReason ?: "").replace('|', ' ').replace('\n', ' ')
    ).joinToString("|")

    fun decodeGuidedState(text: String?): GuidedDrainState? {
        if (text.isNullOrBlank()) return null
        val parts = text.trim().split("|")
        if (parts.size != 7 || parts[0] != "GD266v1") return null
        val phase = GuidedPhase.entries.firstOrNull { it.name == parts[1] }
            ?: return null
        val slot = DrainSlot.entries.firstOrNull { it.name == parts[2] }
            ?: return null
        return GuidedDrainState(
            phase = phase,
            slot = slot,
            startedAtMs = parts[3].toLongOrNull() ?: return null,
            startLevel = parts[4].toIntOrNull()?.takeIf { it in 0..100 }
                ?: return null,
            stepsDone = parts[5].split(",")
                .mapNotNull { name ->
                    GuidedStep.entries.firstOrNull { it.name == name }
                }.toSet(),
            invalidReason = parts[6].ifBlank { null }
        )
    }

    data class GuidedStartResult(
        val state: GuidedDrainState?,
        /** Por qué no se pudo empezar; null si empezó. */
        val error: String?
    )

    /**
     * Empieza la prueba si se cumplen las condiciones reales:
     * pasos obligatorios marcados, sin enchufar y nivel válido.
     * No se finge un inicio con el cargador puesto.
     */
    fun startGuided(
        nowMs: Long,
        level: Int,
        pluggedIn: Boolean,
        slot: DrainSlot,
        stepsDone: Set<GuidedStep>
    ): GuidedStartResult {
        val missing = GuidedStep.entries
            .filter { it.required && it !in stepsDone }
        return when {
            pluggedIn -> GuidedStartResult(
                null,
                "El teléfono está enchufado: desenchúfalo antes de " +
                    "empezar la prueba de reposo."
            )
            level !in 1..100 -> GuidedStartResult(
                null, "Nivel de batería no válido para empezar ($level %)."
            )
            missing.isNotEmpty() -> GuidedStartResult(
                null,
                "Faltan pasos obligatorios: " +
                    missing.joinToString(", ") { it.label.lowercase() } + "."
            )
            else -> GuidedStartResult(
                GuidedDrainState(
                    phase = GuidedPhase.MIDIENDO,
                    slot = slot,
                    startedAtMs = nowMs,
                    startLevel = level,
                    stepsDone = stepsDone
                ),
                null
            )
        }
    }

    /** Cancela una prueba en curso; una ya cerrada no se toca. */
    fun cancelGuided(state: GuidedDrainState): GuidedDrainState =
        if (state.running) state.copy(phase = GuidedPhase.CANCELADA)
        else state

    /**
     * Lo que las muestras dicen del periodo de la prueba. Se calcula
     * con [duringStats] sobre las muestras guardadas; si el monitor
     * estuvo apagado, [coveredMinutes] será bajo y la calidad de la
     * medición lo reflejará en vez de suponer reposo perfecto.
     */
    data class DuringStats(
        val screenOnMinutes: Long,
        val pluggedMinutes: Long,
        val coveredMinutes: Long,
        val unknownMinutes: Long,
        val sampleCount: Int
    )

    /**
     * Estadísticas de [startMs, endMs) desde muestras. Las muestras
     * fuera del periodo se ignoran; la del instante exacto de
     * terminar no cuenta (enchufar para mirar el resultado no debe
     * invalidar la prueba). Huecos de más de 30 min = desconocido.
     */
    fun duringStats(
        samples: List<LevelPoint>,
        startMs: Long,
        endMs: Long
    ): DuringStats {
        val inside = samples
            .filter { it.time in startMs until endMs && it.level in 0..100 }
            .sortedBy { it.time }
        val intervals = sampleIntervals(inside, endMs)
        return DuringStats(
            screenOnMinutes = intervals.screenOnMin,
            pluggedMinutes = intervals.pluggedMin,
            coveredMinutes = intervals.coveredMin,
            unknownMinutes = intervals.unknownMin,
            sampleCount = inside.size
        )
    }

    data class GuidedProgress(
        val elapsedMinutes: Long,
        /** Minutos que faltan para el mínimo; 0 si ya se puede cerrar. */
        val remainingToMinMinutes: Long,
        val canFinish: Boolean,
        /** Puntos bajados hasta ahora (puede ser 0 o negativo si subió). */
        val dropSoFar: Int,
        /** %/h provisional; null antes del mínimo (no enseñar ruido). */
        val provisionalPerHour: Double?,
        val warnings: List<String>
    )

    /** Progreso para la UI mientras la prueba corre. */
    fun guidedProgress(
        state: GuidedDrainState,
        nowMs: Long,
        level: Int,
        during: DuringStats?,
        config: GuidedDrainConfig = GuidedDrainConfig()
    ): GuidedProgress {
        val cfg = config.sanitized()
        val elapsed = ((nowMs - state.startedAtMs) / 60000L).coerceAtLeast(0L)
        val warnings = mutableListOf<String>()
        if (during != null && during.pluggedMinutes > cfg.maxPluggedMinutes) {
            warnings += "Se detectó el cargador conectado durante la " +
                "prueba: al terminar quedará invalidada."
        }
        if (during != null &&
            during.screenOnMinutes > screenOnAllowance(elapsed, cfg)
        ) {
            warnings += "La pantalla estuvo encendida " +
                "${during.screenOnMinutes} min: ya no es una medición " +
                "de reposo y quedará invalidada."
        }
        if (level > state.startLevel) {
            warnings += "El nivel subió desde el inicio " +
                "(${state.startLevel} % → $level %): eso solo pasa " +
                "cargando."
        }
        return GuidedProgress(
            elapsedMinutes = elapsed,
            remainingToMinMinutes = (cfg.minMinutes - elapsed).coerceAtLeast(0L),
            canFinish = state.running && elapsed >= cfg.minMinutes,
            dropSoFar = state.startLevel - level,
            provisionalPerHour = if (elapsed >= cfg.minMinutes) {
                (state.startLevel - level).coerceAtLeast(0) /
                    (elapsed / 60.0)
            } else null,
            warnings = warnings
        )
    }

    private fun screenOnAllowance(
        elapsedMinutes: Long,
        cfg: GuidedDrainConfig
    ): Long = maxOf(
        cfg.maxScreenOnMinutes,
        elapsedMinutes * cfg.maxScreenOnPercent / 100L
    )

    enum class MeasurementQuality(val label: String) {
        ALTA("Fiable"),
        MEDIA("Aceptable"),
        BAJA("Poco fiable")
    }

    /**
     * Una medición cerrada y válida. [perHourLow]..[perHourHigh] es
     * el intervalo honesto: el nivel se lee de punto en punto, así
     * que la bajada real puede diferir en ±1 punto de la leída.
     * Con bajada 0, [perHour] es 0 pero lo correcto es decir
     * «menos de [perHourHigh] %/h» (ver [warnings]).
     * [minutes] 0 y fechas 0 = medición heredada sin condiciones
     * ([legacyMeasurement]).
     */
    data class DrainMeasurement(
        val slot: DrainSlot,
        val startMs: Long,
        val endMs: Long,
        val startLevel: Int,
        val endLevel: Int,
        val minutes: Long,
        val dropPoints: Int,
        val perHour: Double,
        val perHourLow: Double,
        val perHourHigh: Double,
        /** Pantalla encendida según muestras; null = sin muestras. */
        val screenOnMinutes: Long?,
        val quality: MeasurementQuality,
        val warnings: List<String> = emptyList()
    ) {
        /** Semiancho del intervalo de incertidumbre, en %/h. */
        val uncertaintyPerHour: Double
            get() = (perHourHigh - perHourLow) / 2.0
        val isLegacy: Boolean get() = minutes <= 0L
    }

    fun encodeMeasurement(m: DrainMeasurement): String = listOf(
        "DM266v1", m.slot.name, m.startMs.toString(), m.endMs.toString(),
        m.startLevel.toString(), m.endLevel.toString(),
        m.minutes.toString(), m.dropPoints.toString(),
        m.perHour.toString(), m.perHourLow.toString(),
        m.perHourHigh.toString(),
        m.screenOnMinutes?.toString() ?: "", m.quality.name,
        m.warnings.joinToString("~") {
            it.replace('|', ' ').replace('~', ' ').replace('\n', ' ')
        }
    ).joinToString("|")

    fun decodeMeasurement(text: String?): DrainMeasurement? {
        if (text.isNullOrBlank()) return null
        val parts = text.trim().split("|")
        if (parts.size != 14 || parts[0] != "DM266v1") return null
        val slot = DrainSlot.entries.firstOrNull { it.name == parts[1] }
            ?: return null
        val quality = MeasurementQuality.entries
            .firstOrNull { it.name == parts[12] } ?: return null
        val perHour = parts[8].toDoubleOrNull()?.takeIf { it >= 0.0 }
            ?: return null
        return DrainMeasurement(
            slot = slot,
            startMs = parts[2].toLongOrNull() ?: return null,
            endMs = parts[3].toLongOrNull() ?: return null,
            startLevel = parts[4].toIntOrNull() ?: return null,
            endLevel = parts[5].toIntOrNull() ?: return null,
            minutes = parts[6].toLongOrNull() ?: return null,
            dropPoints = parts[7].toIntOrNull() ?: return null,
            perHour = perHour,
            perHourLow = parts[9].toDoubleOrNull() ?: return null,
            perHourHigh = parts[10].toDoubleOrNull() ?: return null,
            screenOnMinutes = parts[11].toLongOrNull(),
            quality = quality,
            warnings = parts[13].split("~").filter { it.isNotBlank() }
        )
    }

    /**
     * Convierte el antes/después viejo (solo un %/h sin fecha,
     * duración ni condiciones) a medición heredada. La comparación
     * la tratará como no comparable en firme: no se inventan las
     * condiciones que no se registraron.
     */
    fun legacyMeasurement(slot: DrainSlot, perHour: Double?): DrainMeasurement? {
        val rate = perHour?.takeIf { it > 0.0 } ?: return null
        return DrainMeasurement(
            slot = slot, startMs = 0L, endMs = 0L,
            startLevel = 0, endLevel = 0, minutes = 0L, dropPoints = 0,
            perHour = rate, perHourLow = rate, perHourHigh = rate,
            screenOnMinutes = null,
            quality = MeasurementQuality.BAJA,
            warnings = listOf(
                "Medición guardada con la prueba anterior: sin fecha, " +
                    "duración ni condiciones registradas."
            )
        )
    }

    data class GuidedFinishResult(
        /** Estado ya cerrado (COMPLETADA o INVALIDADA) para guardar. */
        val state: GuidedDrainState,
        /** Medición si fue válida; null si quedó invalidada. */
        val measurement: DrainMeasurement?,
        /** Motivo de invalidación; null si fue válida. */
        val error: String?
    )

    /**
     * Cierra la prueba y juzga su validez con lo que dicen las
     * muestras ([during], de [duringStats]; null = no se pudieron
     * leer, la medición sale con calidad rebajada y aviso, no se
     * supone reposo perfecto).
     *
     * Invalida: menos del mínimo, enchufado más de lo tolerado,
     * nivel que subió, pantalla encendida por encima de lo
     * tolerado. Todo lo demás es aviso + calidad, no rechazo.
     */
    fun finishGuided(
        state: GuidedDrainState,
        nowMs: Long,
        level: Int,
        during: DuringStats?,
        config: GuidedDrainConfig = GuidedDrainConfig()
    ): GuidedFinishResult {
        val cfg = config.sanitized()
        fun invalid(reason: String) = GuidedFinishResult(
            state.copy(phase = GuidedPhase.INVALIDADA, invalidReason = reason),
            null, reason
        )
        if (!state.running) {
            return GuidedFinishResult(
                state, null, "No hay una prueba guiada en curso."
            )
        }
        val minutes = (nowMs - state.startedAtMs) / 60000L
        if (minutes < cfg.minMinutes) {
            return invalid(
                "La prueba duró $minutes min y el mínimo es " +
                    "${cfg.minMinutes} min: el nivel se mueve de punto " +
                    "en punto y el %/h saldría inventado. Repítela " +
                    "dejándolo quieto más tiempo."
            )
        }
        if (level !in 0..100) {
            return invalid("Nivel de batería no válido al terminar ($level %).")
        }
        if (level > state.startLevel) {
            return invalid(
                "El nivel subió durante la prueba " +
                    "(${state.startLevel} % → $level %): estuvo cargando, " +
                    "así que no mide el drenaje en reposo."
            )
        }
        if (during != null && during.pluggedMinutes > cfg.maxPluggedMinutes) {
            return invalid(
                "El cargador estuvo conectado unos " +
                    "${during.pluggedMinutes} min durante la prueba: " +
                    "no mide el drenaje en reposo."
            )
        }
        if (during != null &&
            during.screenOnMinutes > screenOnAllowance(minutes, cfg)
        ) {
            return invalid(
                "La pantalla estuvo encendida " +
                    "${during.screenOnMinutes} min de $minutes: eso es " +
                    "uso, no reposo. Repite la prueba sin tocarlo."
            )
        }

        val drop = state.startLevel - level
        val hours = minutes / 60.0
        val perHour = drop / hours
        val low = (drop - 1).coerceAtLeast(0) / hours
        val high = (drop + 1) / hours
        val warnings = mutableListOf<String>()
        if (drop == 0) {
            warnings += "No bajó ni un punto en " +
                "${Calc.fmtDuration(minutes)}: el drenaje es menor que " +
                "${Calc.fmt1(high)} %/h, no cero exacto."
        }
        if (during == null || during.sampleCount == 0) {
            warnings += "Sin muestras del monitor durante la prueba: " +
                "no se pudo comprobar que la pantalla estuviera " +
                "apagada todo el rato."
        } else if (during.unknownMinutes > minutes / 3) {
            warnings += "El monitor no registró buena parte de la " +
                "prueba (${during.unknownMinutes} min sin muestras): " +
                "la comprobación de pantalla apagada es parcial."
        }
        if (minutes < cfg.recommendedMinutes) {
            warnings += "Prueba corta (${Calc.fmtDuration(minutes)}): " +
                "con una hora o una noche el %/h es más fiable."
        }
        val quality = when {
            drop == 0 -> MeasurementQuality.BAJA
            during == null || during.sampleCount == 0 ->
                MeasurementQuality.MEDIA
            minutes >= cfg.recommendedMinutes && drop >= 2 &&
                during.screenOnMinutes <= 2L &&
                during.unknownMinutes <= minutes / 4 ->
                MeasurementQuality.ALTA
            else -> MeasurementQuality.MEDIA
        }
        val measurement = DrainMeasurement(
            slot = state.slot,
            startMs = state.startedAtMs,
            endMs = nowMs,
            startLevel = state.startLevel,
            endLevel = level,
            minutes = minutes,
            dropPoints = drop,
            perHour = perHour,
            perHourLow = low,
            perHourHigh = high,
            screenOnMinutes = during?.takeIf { it.sampleCount > 0 }
                ?.screenOnMinutes,
            quality = quality,
            warnings = warnings
        )
        return GuidedFinishResult(
            state.copy(phase = GuidedPhase.COMPLETADA, invalidReason = null),
            measurement, null
        )
    }

    enum class ComparisonVerdict(val label: String) {
        MEJORO("Mejoró"),
        EMPEORO("Empeoró"),
        SIN_CAMBIO_APRECIABLE("Sin cambio apreciable"),
        NO_COMPARABLE("No comparable en firme")
    }

    data class GuidedComparison(
        val verdict: ComparisonVerdict,
        /** antes − después, en %/h; positivo = mejoró. */
        val diffPerHour: Double,
        /** Mejora relativa % sobre el antes; null si el antes es 0. */
        val diffPercent: Double?,
        /** Incertidumbre combinada: la diferencia debe superarla
         *  para declarar mejora o empeoramiento. */
        val uncertaintyPerHour: Double,
        /** Avisos de comparabilidad (duración, hora, nivel…). */
        val notes: List<String>,
        /** Texto listo para la UI, con los números y su margen. */
        val message: String
    )

    /**
     * Comparación honesta antes/después. Solo declara mejora o
     * empeoramiento si la diferencia supera la incertidumbre de
     * ambas mediciones (el nivel va de punto en punto) y 0,05 %/h.
     * Una medición heredada sin condiciones da NO_COMPARABLE: se
     * enseñan los números, pero no se firma una conclusión.
     */
    fun compareGuided(
        before: DrainMeasurement,
        after: DrainMeasurement
    ): GuidedComparison {
        val diff = before.perHour - after.perHour
        val uncertainty = before.uncertaintyPerHour + after.uncertaintyPerHour
        val notes = mutableListOf<String>()
        if (before.isLegacy || after.isLegacy) {
            notes += "Una de las dos mediciones es de la prueba " +
                "anterior, sin duración ni condiciones registradas: " +
                "repite ambas con la prueba guiada para comparar en firme."
        }
        if (!before.isLegacy && !after.isLegacy) {
            val ratio = maxOf(before.minutes, after.minutes).toDouble() /
                minOf(before.minutes, after.minutes).coerceAtLeast(1L)
            if (ratio > 3.0) {
                notes += "Las duraciones son muy distintas " +
                    "(${Calc.fmtDuration(before.minutes)} frente a " +
                    "${Calc.fmtDuration(after.minutes)}): la corta es " +
                    "mucho menos precisa."
            }
            if (abs(before.startLevel - after.startLevel) > 30) {
                notes += "Empezaron con niveles muy distintos " +
                    "(${before.startLevel} % y ${after.startLevel} %): " +
                    "cerca del 100 % el nivel baja más lento."
            }
            val gapDays = abs(after.startMs - before.startMs) / 86400000L
            if (gapDays > 21L) {
                notes += "Pasaron $gapDays días entre mediciones: en " +
                    "ese tiempo pueden haber cambiado más cosas que " +
                    "la corrección."
            }
            val screenBefore = before.screenOnMinutes
            val screenAfter = after.screenOnMinutes
            if (screenBefore != null && screenAfter != null &&
                abs(screenBefore - screenAfter) > 5L
            ) {
                notes += "La pantalla estuvo encendida $screenBefore " +
                    "min en una y $screenAfter min en la otra."
            }
        }
        if (before.dropPoints == 0 && !before.isLegacy ||
            after.dropPoints == 0 && !after.isLegacy
        ) {
            notes += "En una de las pruebas no bajó ni un punto: ese " +
                "%/h es una cota superior, no una medida exacta."
        }

        val verdict = when {
            before.isLegacy || after.isLegacy ->
                ComparisonVerdict.NO_COMPARABLE
            diff > uncertainty && diff > 0.05 -> ComparisonVerdict.MEJORO
            diff < -uncertainty && diff < -0.05 -> ComparisonVerdict.EMPEORO
            else -> ComparisonVerdict.SIN_CAMBIO_APRECIABLE
        }
        val diffPercent = if (before.perHour > 0.0) {
            diff / before.perHour * 100.0
        } else null
        val message = when (verdict) {
            ComparisonVerdict.MEJORO ->
                "Mejoró: de ${Calc.fmt1(before.perHour)} a " +
                    "${Calc.fmt1(after.perHour)} %/h " +
                    "(${Calc.fmt1(diff)} %/h menos" +
                    (diffPercent?.let { ", un ${Calc.fmt1(it)} % menos" }
                        ?: "") +
                    "). La diferencia supera el margen de error de " +
                    "±${Calc.fmt1(uncertainty)} %/h."
            ComparisonVerdict.EMPEORO ->
                "Empeoró: de ${Calc.fmt1(before.perHour)} a " +
                    "${Calc.fmt1(after.perHour)} %/h " +
                    "(${Calc.fmt1(-diff)} %/h más). Revisa qué cambió " +
                    "o repite la medición: una sola prueba puede engañar."
            ComparisonVerdict.SIN_CAMBIO_APRECIABLE ->
                "Sin cambio apreciable: ${Calc.fmt1(before.perHour)} " +
                    "frente a ${Calc.fmt1(after.perHour)} %/h. La " +
                    "diferencia cabe dentro del margen de error de " +
                    "±${Calc.fmt1(uncertainty)} %/h; con pruebas más " +
                    "largas se vería mejor."
            ComparisonVerdict.NO_COMPARABLE ->
                "Antes ${Calc.fmt1(before.perHour)} %/h, después " +
                    "${Calc.fmt1(after.perHour)} %/h, pero una medición " +
                    "no registró sus condiciones: no se puede firmar " +
                    "que mejorara o empeorara."
        }
        return GuidedComparison(
            verdict = verdict,
            diffPerHour = diff,
            diffPercent = diffPercent,
            uncertaintyPerHour = uncertainty,
            notes = notes,
            message = message
        )
    }

    // ================================================================
    // (10) Modo viaje de un toque reversible (plan puro)
    // ================================================================

    /**
     * Qué hace el modo viaje de un toque. El límite al 100 % va
     * siempre (es el sentido del modo: cargar entero antes de
     * salir); el resto se elige. Por defecto, como el perfil VIAJE
     * existente: datos sin 5G y sincronización fuera. Wi-Fi,
     * Bluetooth y NFC no se tocan salvo que se pida: apagarlos
     * sorprende (pagos, auriculares) y el ahorro es pequeño.
     */
    data class TravelOneTouchConfig(
        val dataMode: Profiles250.DataMode = Profiles250.DataMode.SOLO_4G,
        val wifiOff: Boolean = false,
        val bluetoothOff: Boolean = false,
        val nfcOff: Boolean = false,
        val syncOff: Boolean = true
    )

    /**
     * Foto del estado previo a entrar en modo viaje: solo lo que el
     * modo toca, para volver exactamente a eso al salir.
     *
     *  - [limitTempDisabledBefore]: si el límite ya estaba
     *    desactivado temporalmente antes, al salir se deja así; si
     *    no, se reactiva y Repository.ensureChargeLimit reaplica el
     *    límite vigente según la precedencia de siempre. El modo
     *    viaje NO reescribe chargeLimitOn/Pct: usa el mecanismo
     *    temporal existente (Mods250.setLimitTempDisabled), que es
     *    el que ensureChargeLimit respeta.
     *  - [limitReactivateOnUnplugBefore]: esa preferencia reactivaría
     *    el límite al desenchufar (Mods250.onPowerChanged) y
     *    desharía el viaje a la primera carga; al entrar se apaga
     *    y al salir se restaura su valor.
     *  - [radioPrevious]: estado previo SOLO de las radios que se
     *    confirmaron cambiadas (lo recorta quien aplica con
     *    [confirmedRadioPrevious]); incluye la máscara de red para
     *    restaurar el 5G tal cual.
     *  - [syncBefore]: null = no se pudo leer; no se toca ni se
     *    promete restaurar.
     *  - Los campos de límite del sistema/preferencias son foto
     *    informativa para la UI y para diagnosticar; la restauración
     *    manda por [limitTempDisabledBefore] + ensureChargeLimit,
     *    no reescribiendo umbrales a mano.
     */
    data class TravelPreviousState(
        val startedAtMs: Long,
        val config: TravelOneTouchConfig = TravelOneTouchConfig(),
        val limitTempDisabledBefore: Boolean = false,
        val limitReactivateOnUnplugBefore: Boolean = false,
        val chargeLimitOnBefore: Boolean = false,
        val chargeLimitPctBefore: Int = 85,
        val rechargePctBefore: Int = 85,
        val sysProtectBefore: Int? = null,
        val sysThresholdBefore: Int? = null,
        val sysRechargeBefore: Int? = null,
        val manualProfileIdBefore: String = "",
        val radioPrevious: Profiles250.RadioState = Profiles250.RadioState(),
        val syncBefore: Boolean? = null
    ) {
        /**
         * Dos líneas: campos y, en la segunda, el estado de radios
         * con su propio formato (Profiles250.encodeRadioState, que
         * también usa '|' y por eso va aparte).
         */
        fun encode(): String {
            val head = listOf(
                "TV266v1", startedAtMs.toString(), config.dataMode.name,
                bool(config.wifiOff), bool(config.bluetoothOff),
                bool(config.nfcOff), bool(config.syncOff),
                bool(limitTempDisabledBefore),
                bool(limitReactivateOnUnplugBefore),
                bool(chargeLimitOnBefore), chargeLimitPctBefore.toString(),
                rechargePctBefore.toString(),
                sysProtectBefore?.toString() ?: "",
                sysThresholdBefore?.toString() ?: "",
                sysRechargeBefore?.toString() ?: "",
                manualProfileIdBefore.replace('|', ' ').replace('\n', ' '),
                syncBefore?.let { bool(it) } ?: ""
            ).joinToString("|")
            return head + "\n" + Profiles250.encodeRadioState(radioPrevious)
        }

        companion object {
            fun decode(text: String?): TravelPreviousState? {
                if (text.isNullOrBlank()) return null
                val lines = text.trim().lines()
                if (lines.size != 2) return null
                val p = lines[0].split("|")
                if (p.size != 17 || p[0] != "TV266v1") return null
                val radio = Profiles250.decodeRadioState(lines[1])
                    ?: return null
                fun b(i: Int): Boolean? = when (p[i]) {
                    "1" -> true
                    "0" -> false
                    else -> null
                }
                return TravelPreviousState(
                    startedAtMs = p[1].toLongOrNull() ?: return null,
                    config = TravelOneTouchConfig(
                        dataMode = Profiles250.DataMode.entries
                            .firstOrNull { it.name == p[2] }
                            ?: Profiles250.DataMode.NO_TOCAR,
                        wifiOff = b(3) ?: return null,
                        bluetoothOff = b(4) ?: return null,
                        nfcOff = b(5) ?: return null,
                        syncOff = b(6) ?: return null
                    ),
                    limitTempDisabledBefore = b(7) ?: return null,
                    limitReactivateOnUnplugBefore = b(8) ?: return null,
                    chargeLimitOnBefore = b(9) ?: return null,
                    chargeLimitPctBefore = p[10].toIntOrNull() ?: return null,
                    rechargePctBefore = p[11].toIntOrNull() ?: return null,
                    sysProtectBefore = p[12].toIntOrNull(),
                    sysThresholdBefore = p[13].toIntOrNull(),
                    sysRechargeBefore = p[14].toIntOrNull(),
                    manualProfileIdBefore = p[15],
                    radioPrevious = radio,
                    syncBefore = if (p[16].isEmpty()) null else b(16)
                )
            }
        }
    }

    private fun bool(v: Boolean): String = if (v) "1" else "0"

    enum class TravelActionType {
        /** Desactivar temporalmente el límite: cargar hasta el 100 %. */
        LIMITE_100,
        /** Reactivar el límite vigente (salir del viaje). */
        LIMITE_RESTAURAR,
        RADIO,
        SYNC
    }

    data class TravelAction(
        val type: TravelActionType,
        val description: String,
        /** En RADIO, la acción de radio concreta. */
        val radio: Profiles250.RadioAction? = null,
        /** En SYNC, el estado pedido. */
        val syncOn: Boolean? = null,
        val note: String? = null
    )

    /**
     * Plan de entrar o salir. [radioPlan] es el subconjunto de
     * radios listo para RadioControl.applyPlan, con su
     * previousToSave; [actions] es la lista completa en orden de
     * ejecución para la UI. [skippedUnknown]: radios que no se
     * pudieron leer y por tanto no se tocan a ciegas.
     */
    data class TravelPlan(
        val actions: List<TravelAction>,
        val radioPlan: Profiles250.RadioPlan,
        val skippedUnknown: List<Profiles250.RadioKind>,
        val warnings: List<String>
    )

    /**
     * Plan para ENTRAR en modo viaje. Lo ya como se pide no genera
     * acción; lo que no se pudo leer se salta y se declara.
     * [shizukuReady] null = no comprobado; false avisa de que las
     * radios (y el límite, si falta el permiso) pueden no aplicarse:
     * quien aplica confirma cada paso por lectura y lo dice.
     */
    fun planTravelOn(
        config: TravelOneTouchConfig,
        currentRadio: Profiles250.RadioState,
        syncEnabled: Boolean?,
        limitTempDisabledNow: Boolean,
        shizukuReady: Boolean? = null
    ): TravelPlan {
        val warnings = mutableListOf<String>()
        val actions = mutableListOf<TravelAction>()
        if (!limitTempDisabledNow) {
            actions += TravelAction(
                type = TravelActionType.LIMITE_100,
                description = "Límite de carga fuera: cargar hasta el 100 %",
                note = "Cargar al 100 % desgasta más; es para el viaje, " +
                    "al salir vuelve tu límite de siempre."
            )
        }
        val targets = linkedMapOf<Profiles250.RadioKind, Boolean>()
        when (config.dataMode) {
            Profiles250.DataMode.NO_TOCAR -> Unit
            Profiles250.DataMode.ACTIVADOS ->
                targets[Profiles250.RadioKind.DATOS] = true
            Profiles250.DataMode.DESACTIVADOS ->
                targets[Profiles250.RadioKind.DATOS] = false
            Profiles250.DataMode.SOLO_4G -> {
                targets[Profiles250.RadioKind.DATOS] = true
                targets[Profiles250.RadioKind.CINCO_G] = false
            }
        }
        if (config.wifiOff) targets[Profiles250.RadioKind.WIFI] = false
        if (config.bluetoothOff) {
            targets[Profiles250.RadioKind.BLUETOOTH] = false
        }
        if (config.nfcOff) targets[Profiles250.RadioKind.NFC] = false

        val radioPlan = radioPlanForTargets(targets, currentRadio, entrar = true)
        actions += radioPlan.actions.map {
            TravelAction(TravelActionType.RADIO, it.description, radio = it)
        }
        if (config.syncOff) {
            when (syncEnabled) {
                true -> actions += TravelAction(
                    type = TravelActionType.SYNC,
                    description = "Sincronización automática desactivada",
                    syncOn = false,
                    note = "Correo y copias pueden llegar tarde hasta " +
                        "que salgas del modo viaje."
                )
                null -> warnings += "No se pudo leer la sincronización " +
                    "automática: no se toca."
                false -> Unit
            }
        }
        if (radioPlan.skippedUnknown.isNotEmpty()) {
            warnings += "No se pudo leer el estado de " +
                radioPlan.skippedUnknown.joinToString(", ") { it.label } +
                ": no se toca a ciegas."
        }
        if (shizukuReady == false && radioPlan.actions.isNotEmpty()) {
            warnings += "Sin Shizuku activo y autorizado, los cambios " +
                "de radios/datos no se podrán aplicar; el límite al " +
                "100 % puede funcionar si el permiso ya estaba concedido."
        }
        return TravelPlan(actions, radioPlan, radioPlan.skippedUnknown, warnings)
    }

    /**
     * Plan para SALIR: restaurar exactamente lo guardado en
     * [previous]. Radios: se intenta volver a lo previo aunque el
     * estado actual no se pueda leer (restaurar es la dirección
     * segura, igual que Profiles250.planRestore). Límite: si antes
     * del viaje ya estaba desactivado temporalmente, se deja así;
     * si no, se reactiva el vigente.
     */
    fun planTravelOff(
        previous: TravelPreviousState,
        currentRadio: Profiles250.RadioState,
        syncEnabled: Boolean?
    ): TravelPlan {
        val actions = mutableListOf<TravelAction>()
        val warnings = mutableListOf<String>()

        val radioActions = mutableListOf<Profiles250.RadioAction>()
        for (kind in Profiles250.RadioKind.entries) {
            val before = previous.radioPrevious.valueFor(kind) ?: continue
            if (currentRadio.valueFor(kind) == before) continue
            radioActions += Profiles250.RadioAction(
                kind, before,
                description = when {
                    kind == Profiles250.RadioKind.CINCO_G && before ->
                        "Volver a permitir 5G"
                    kind == Profiles250.RadioKind.CINCO_G ->
                        "Limitar a 4G (como antes del viaje)"
                    before -> "Encender ${kind.label} (como antes del viaje)"
                    else -> "Apagar ${kind.label} (como antes del viaje)"
                }
            )
        }
        val radioPlan = Profiles250.RadioPlan(
            actions = radioActions,
            skippedUnknown = emptyList(),
            previousToSave = previous.radioPrevious
        )
        actions += radioActions.map {
            TravelAction(TravelActionType.RADIO, it.description, radio = it)
        }
        val syncBefore = previous.syncBefore
        if (syncBefore != null && syncEnabled != syncBefore) {
            actions += TravelAction(
                type = TravelActionType.SYNC,
                description = if (syncBefore) {
                    "Sincronización automática activada (como antes)"
                } else {
                    "Sincronización automática desactivada (como antes)"
                },
                syncOn = syncBefore
            )
        }
        if (!previous.limitTempDisabledBefore) {
            actions += TravelAction(
                type = TravelActionType.LIMITE_RESTAURAR,
                description = "Volver a tu límite de carga de siempre",
                note = "Se reaplica el límite vigente según tus " +
                    "horarios y perfiles, no un valor fijo."
            )
        }
        return TravelPlan(actions, radioPlan, emptyList(), warnings)
    }

    private fun radioPlanForTargets(
        targets: Map<Profiles250.RadioKind, Boolean>,
        current: Profiles250.RadioState,
        entrar: Boolean
    ): Profiles250.RadioPlan {
        val actions = mutableListOf<Profiles250.RadioAction>()
        val skipped = mutableListOf<Profiles250.RadioKind>()
        var previous = Profiles250.RadioState()
        for (kind in Profiles250.RadioKind.entries) {
            val target = targets[kind] ?: continue
            when (val now = current.valueFor(kind)) {
                null -> skipped += kind
                target -> Unit // ya está como se pide
                else -> {
                    actions += Profiles250.RadioAction(
                        kind, target,
                        description = when {
                            kind == Profiles250.RadioKind.CINCO_G && !target ->
                                "Limitar a 4G (sin 5G)"
                            kind == Profiles250.RadioKind.CINCO_G ->
                                "Volver a permitir 5G"
                            target -> "Encender ${kind.label}"
                            else -> "Apagar ${kind.label}"
                        }
                    )
                    previous = previous.withValue(kind, now)
                    if (kind == Profiles250.RadioKind.CINCO_G) {
                        previous = previous.copy(
                            allowedNetworkMask = current.allowedNetworkMask,
                            preferredNetworkMode =
                                current.preferredNetworkMode
                        )
                    }
                }
            }
        }
        return Profiles250.RadioPlan(actions, skipped, previous)
    }

    /**
     * Recorta el estado previo a las radios que de verdad se
     * confirmaron cambiadas. RadioControl.applyPlan solo recorta
     * apagados; aquí también entran los encendidos (p. ej. datos
     * que estaban apagados y el viaje encendió: al salir hay que
     * apagarlos otra vez). Lo no confirmado no se guarda, para no
     * «restaurar» luego lo que nunca cambió.
     */
    fun confirmedRadioPrevious(
        before: Profiles250.RadioState,
        plan: Profiles250.RadioPlan,
        confirmedKinds: Set<Profiles250.RadioKind>
    ): Profiles250.RadioState {
        var result = Profiles250.RadioState()
        for (action in plan.actions) {
            if (action.kind !in confirmedKinds) continue
            val beforeValue = before.valueFor(action.kind) ?: continue
            if (beforeValue == action.turnOn) continue
            result = result.withValue(action.kind, beforeValue)
            if (action.kind == Profiles250.RadioKind.CINCO_G) {
                result = result.copy(
                    allowedNetworkMask = before.allowedNetworkMask,
                    preferredNetworkMode = before.preferredNetworkMode
                )
            }
        }
        return result
    }

    /**
     * Avisos de contexto que la UI debe enseñar antes de entrar,
     * según lo que ya manda en el teléfono. No bloquean: informan
     * de interacciones reales con lo existente.
     */
    fun travelContextWarnings(
        manualProfileId: String,
        ultraOn: Boolean,
        modsMasterOn: Boolean,
        limitReactivateOnUnplug: Boolean
    ): List<String> {
        val warnings = mutableListOf<String>()
        if (!modsMasterOn) {
            warnings += "El interruptor maestro de Mods está apagado: " +
                "si lo enciendes y apagas durante el viaje, su " +
                "restauración puede reactivar el límite y deshacer " +
                "parte del modo viaje."
        }
        if (ultraOn) {
            warnings += "El ultra ahorro está activo y también toca " +
                "límite y sincronización: salir de uno puede pisar " +
                "al otro. Mejor apaga el ultra ahorro antes."
        }
        if (manualProfileId.isNotBlank()) {
            warnings += "Hay un perfil manual activo " +
                "($manualProfileId): si se reaplica durante el viaje " +
                "(por hora o por app), puede cambiar datos y límite " +
                "por encima del modo viaje."
        }
        if (limitReactivateOnUnplug) {
            warnings += "Tienes «reactivar el límite al desconectar»: " +
                "durante el viaje se pausa esa opción y al salir " +
                "vuelve a como estaba."
        }
        return warnings
    }

    // ================================================================
    // (7) Copia automática SAF: verificación, historial y aviso
    // ================================================================

    enum class BackupVerifyStatus {
        /** Leído de vuelta: es la copia que se acaba de escribir. */
        OK,
        /** No se pudo abrir para leer (permiso, archivo borrado…). */
        NO_LEGIBLE,
        /** Se leyó pero no es un respaldo válido: truncado o roto. */
        INCOMPLETO_O_INVALIDO,
        /** Es un respaldo válido pero de otra fecha: el archivo no
         *  se reemplazó (quedó la copia anterior). */
        NO_COINCIDE_FECHA,
        /** Válido y de la fecha esperada, pero el tamaño no es el
         *  escrito: el proveedor guardó otra cosa. */
        TAMANO_DISTINTO
    }

    data class BackupVerification(
        val status: BackupVerifyStatus,
        val message: String,
        val actualBytes: Long?,
        val foundCreatedAtMs: Long?
    ) {
        val ok: Boolean get() = status == BackupVerifyStatus.OK
    }

    /**
     * Juicio de la verificación tras escribir. Quien aplica escribe
     * con Backup250.writeBackupToUri, lee de vuelta el mismo URI,
     * parsea con Backup250.parseBackup y pasa aquí: bytes esperados
     * y leídos, si parseó y el createdAt encontrado. Solo OK si
     * todo coincide; cualquier duda es fallo declarado, porque una
     * copia que no se verificó no es una copia en la que confiar.
     */
    fun judgeBackupVerification(
        expectedCreatedAtMs: Long,
        expectedBytes: Long,
        actualBytes: Long?,
        parseOk: Boolean,
        foundCreatedAtMs: Long?
    ): BackupVerification = when {
        actualBytes == null -> BackupVerification(
            BackupVerifyStatus.NO_LEGIBLE,
            "Se escribió la copia pero no se pudo leer de vuelta " +
                "para verificarla: revisa el archivo elegido.",
            null, foundCreatedAtMs
        )
        !parseOk -> BackupVerification(
            BackupVerifyStatus.INCOMPLETO_O_INVALIDO,
            "La copia leída de vuelta no es un respaldo válido " +
                "(puede haber quedado truncada al escribir). No se " +
                "da por buena.",
            actualBytes, foundCreatedAtMs
        )
        expectedCreatedAtMs > 0L && foundCreatedAtMs != expectedCreatedAtMs ->
            BackupVerification(
                BackupVerifyStatus.NO_COINCIDE_FECHA,
                "El archivo sigue conteniendo una copia anterior: " +
                    "la nueva no lo reemplazó. Elige el archivo otra " +
                    "vez o revisa el permiso.",
                actualBytes, foundCreatedAtMs
            )
        expectedBytes > 0L && actualBytes != expectedBytes ->
            BackupVerification(
                BackupVerifyStatus.TAMANO_DISTINTO,
                "La copia verificada ocupa $actualBytes bytes y se " +
                    "escribieron $expectedBytes: el proveedor guardó " +
                    "otra cosa. No se da por buena.",
                actualBytes, foundCreatedAtMs
            )
        else -> BackupVerification(
            BackupVerifyStatus.OK,
            "Copia escrita y verificada leyéndola de vuelta " +
                "($actualBytes bytes).",
            actualBytes, foundCreatedAtMs
        )
    }

    /** Una copia intentada, para el historial de últimas copias. */
    data class BackupHistoryEntry(
        val atMs: Long,
        val ok: Boolean,
        val bytes: Long,
        val detail: String
    )

    private const val BACKUP_HISTORY_HEADER = "BH266v1"
    const val BACKUP_HISTORY_CAP = 10

    fun encodeBackupHistory(entries: List<BackupHistoryEntry>): String =
        (listOf(BACKUP_HISTORY_HEADER) + entries.map { e ->
            listOf(
                e.atMs.toString(), bool(e.ok), e.bytes.toString(),
                e.detail.replace('|', ' ').replace('\n', ' ').take(120)
            ).joinToString("|")
        }).joinToString("\n")

    /** Historial en orden cronológico (viejo → nuevo). Lo roto se
     *  descarta línea a línea, no tumba el historial entero. */
    fun decodeBackupHistory(text: String?): List<BackupHistoryEntry> {
        if (text.isNullOrBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val p = line.trim().split("|")
            if (p.size != 4) return@mapNotNull null
            BackupHistoryEntry(
                atMs = p[0].toLongOrNull() ?: return@mapNotNull null,
                ok = when (p[1]) {
                    "1" -> true
                    "0" -> false
                    else -> return@mapNotNull null
                },
                bytes = p[2].toLongOrNull() ?: 0L,
                detail = p[3]
            )
        }.toList()
    }

    /** Añade una entrada y recorta a las últimas [cap]. */
    fun appendBackupHistory(
        encoded: String?,
        entry: BackupHistoryEntry,
        cap: Int = BACKUP_HISTORY_CAP
    ): String = encodeBackupHistory(
        (decodeBackupHistory(encoded) + entry)
            .takeLast(cap.coerceAtLeast(1))
    )

    data class BackupAlertDecision(
        val notify: Boolean,
        val title: String,
        val text: String,
        val consecutiveFailures: Int
    )

    /**
     * ¿Toca avisar de que la copia automática está fallando? Hoy un
     * fallo solo se ve abriendo Mods; esto avisa sin spamear: al
     * primer fallo tras una copia buena, y luego como mucho cada
     * [cooldownHours] (cada 6 h si ya van 3 seguidos, con texto
     * escalado). [lastAlertAtMs] lo persiste quien integra y lo
     * actualiza solo si [BackupAlertDecision.notify].
     */
    fun backupFailureAlert(
        history: List<BackupHistoryEntry>,
        nowMs: Long,
        lastAlertAtMs: Long,
        cooldownHours: Long = 24L
    ): BackupAlertDecision {
        val consecutive = history.asReversed()
            .takeWhile { !it.ok }.size
        if (consecutive == 0) {
            return BackupAlertDecision(false, "", "", 0)
        }
        val lastFailure = history.last()
        val cooldownMs = (if (consecutive >= 3) {
            minOf(cooldownHours, 6L)
        } else {
            cooldownHours
        }).coerceAtLeast(1L) * 3600000L
        val due = lastAlertAtMs <= 0L || nowMs - lastAlertAtMs >= cooldownMs
        val title = if (consecutive >= 3) {
            "La copia automática sigue fallando"
        } else {
            "La copia automática falló"
        }
        val text = buildString {
            append(lastFailure.detail.ifBlank { "No se pudo escribir la copia." })
            if (consecutive > 1) {
                append(" Van $consecutive copias seguidas fallando.")
            }
            append(
                " Revisa el archivo elegido en Mods → Respaldo " +
                    "automático; puede haberse movido o perdido el permiso."
            )
        }
        return BackupAlertDecision(due, title, text, consecutive)
    }

    enum class BackupFreshness {
        DESACTIVADA, SIN_ARCHIVO, NUNCA, AL_DIA, ATRASADA
    }

    data class BackupFreshnessInfo(
        val status: BackupFreshness,
        val message: String,
        /** Próximo vencimiento; null si desactivada o sin archivo. */
        val nextDueAtMs: Long?
    )

    /**
     * Estado de la copia para la UI, a partir de la última copia
     * VERIFICADA buena ([lastOkAtMs], 0 = ninguna). Atrasada si
     * pasó el intervalo más 6 h de gracia (el worker no corre en
     * punto y eso no es un fallo).
     */
    fun backupFreshness(
        enabled: Boolean,
        hasTarget: Boolean,
        lastOkAtMs: Long,
        intervalHours: Int,
        nowMs: Long
    ): BackupFreshnessInfo {
        if (!enabled) {
            return BackupFreshnessInfo(
                BackupFreshness.DESACTIVADA,
                "Copia automática desactivada.", null
            )
        }
        if (!hasTarget) {
            return BackupFreshnessInfo(
                BackupFreshness.SIN_ARCHIVO,
                "Elige el archivo donde guardar la copia.", null
            )
        }
        if (lastOkAtMs <= 0L) {
            return BackupFreshnessInfo(
                BackupFreshness.NUNCA,
                "Aún no hay ninguna copia verificada.", nowMs
            )
        }
        val intervalMs = intervalHours.coerceAtLeast(1).toLong() * 3600000L
        val nextDue = lastOkAtMs + intervalMs
        return if (nowMs > nextDue + 6L * 3600000L) {
            BackupFreshnessInfo(
                BackupFreshness.ATRASADA,
                "La última copia verificada es de hace " +
                    "${(nowMs - lastOkAtMs) / 3600000L} h y tocaba " +
                    "cada ${intervalHours.coerceAtLeast(1)} h: revisa " +
                    "que el archivo siga accesible.",
                nextDue
            )
        } else {
            BackupFreshnessInfo(
                BackupFreshness.AL_DIA,
                "Copia al día; la próxima toca en unas " +
                    "${maxOf(0L, (nextDue - nowMs) / 3600000L)} h.",
                nextDue
            )
        }
    }
}
