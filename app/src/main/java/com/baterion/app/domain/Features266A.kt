package com.baterion.app.domain

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Baterion 2.6.6, parte A: lógica pura (sin Android, testeable en
 * JVM) de cuatro funciones. Reutiliza lo que ya existe y no lo
 * duplica:
 *
 *  (2) No molestar al cargar de noche: decisión pura aquí; el cambio
 *      real lo hace `Features260Data.setDnd` (el mismo de «No
 *      molestar por batería baja», 2.6.0), vía Features266AData.
 *  (3) Alerta «una app despierta mucho el teléfono»: agregación de
 *      wakelocks REALES ([WakelockInfo], leídos vía Shizuku por
 *      `WakelockReader`) y, sin Shizuku, estimación etiquetada desde
 *      el tiempo en segundo plano ([AppUsage.bgMinutes]). Nunca se
 *      mezcla una cosa con la otra sin decir cuál es.
 *  (5) Cargador lento contra tu mejor carga: se apoya en
 *      [Calc.chargerAssessment] (mediana histórica, ya existente) y
 *      añade la comparación contra la MEJOR carga registrada y el
 *      tiempo extra estimado hasta el objetivo.
 *  (9) Salud que baja rápido en un mes: ya existía dos veces —
 *      `Features240.rapidHealthDrop` (tarjeta en UI, mayor caída
 *      entre dos lecturas) y un bloque inline en Repository
 *      (lectura reciente contra una de hace ≥20 días, aviso 2013).
 *      [healthDrop266] mejora esa lógica sin duplicarla: medianas de
 *      ventana (una lectura ruidosa no finge una caída), confirmación
 *      con ≥2 lecturas recientes antes de avisar y ritmo por 30 días.
 *      La tarjeta puede seguir con Features240; el aviso del monitor
 *      debería pasar a usar esto en vez del bloque inline.
 *
 * Nada aquí inventa datos: sin lecturas suficientes devuelve un
 * estado honesto de «sin datos», nunca una cifra fingida.
 */
object Features266A {

    private const val DAY_MS = 24L * 3600_000L

    // ===============================================================
    // (2) No molestar al cargar de noche (decisión pura)
    // ===============================================================

    enum class DndNightAction {
        /** Poner No molestar (lo pondríamos nosotros). */
        ACTIVAR,

        /** Quitar el que pusimos nosotros, reponiendo el filtro previo. */
        RESTAURAR,

        /** Ya no es nuestro (el usuario lo quitó): olvidar sin tocar. */
        OLVIDAR,

        SIN_CAMBIO
    }

    enum class DndNightReason {
        DENTRO_DE_HORARIO_CARGANDO,
        DESCONECTADO,
        FUERA_DE_HORARIO,
        FUNCION_APAGADA,
        HORARIO_INVALIDO,
        YA_PUESTO_POR_EL_USUARIO,
        PUESTO_POR_OTRA_FUNCION,
        QUITADO_POR_EL_USUARIO,
        SIN_DATOS
    }

    data class DndNightDecision(
        val action: DndNightAction,
        val reason: DndNightReason,
        /** Texto corto y honesto para la UI/registro. */
        val text: String
    )

    /**
     * ¿[nowMinute] (0–1439) cae en la ventana [startMinute],
     * [endMinute])? La ventana puede cruzar medianoche (22:00→07:00).
     * Inicio == fin = ventana vacía (inválida), como
     * [Calc.isNightHour]: no significa «todo el día».
     */
    fun inNightWindow(nowMinute: Int, startMinute: Int, endMinute: Int): Boolean {
        val now = nowMinute.coerceIn(0, 1439)
        val start = startMinute.coerceIn(0, 1439)
        val end = endMinute.coerceIn(0, 1439)
        if (start == end) return false
        return if (start < end) now in start until end
        else now >= start || now < end
    }

    /**
     * Qué hacer con No molestar al cargar de noche.
     *
     * - Activa + enchufado + dentro de la ventana + No molestar
     *   apagado → ACTIVAR.
     * - Puesto por nosotros y (función apagada, desenchufado, fuera
     *   de ventana u horario inválido) → RESTAURAR: al desconectar
     *   se repone el filtro que había antes, siempre.
     * - Puesto por nosotros pero ahora apagado → OLVIDAR: el usuario
     *   lo quitó a mano; no se le vuelve a tocar ni se «restaura»
     *   nada encima de su decisión.
     * - Ya puesto por el usuario (no por nosotros) → SIN_CAMBIO: no
     *   se le reclama la propiedad ni se le apaga al desconectar.
     * - [otherOwnerApplied]: otra función de Baterion (p. ej. «No
     *   molestar por batería baja») ya lo puso y es su dueña. Sin
     *   este arbitraje las dos se pisarían el estado: esta no activa
     *   ni restaura lo de la otra. Quien integra debe pasar el
     *   `dndAppliedByUs` de la otra función y guardar estados
     *   separados por función.
     * - [currentlyOn] null = no se pudo leer (sin acceso a No
     *   molestar): no se activa a ciegas; si era nuestro y toca
     *   restaurar, se intenta igual (el cambio real confirmará).
     */
    fun dndNightDecision(
        enabled: Boolean,
        pluggedIn: Boolean,
        nowMinute: Int,
        startMinute: Int,
        endMinute: Int,
        appliedByUs: Boolean,
        currentlyOn: Boolean?,
        otherOwnerApplied: Boolean = false
    ): DndNightDecision {
        val windowValid = startMinute.coerceIn(0, 1439) !=
            endMinute.coerceIn(0, 1439)
        val inside = windowValid &&
            inNightWindow(nowMinute, startMinute, endMinute)
        if (appliedByUs) {
            if (currentlyOn == false) {
                return DndNightDecision(
                    DndNightAction.OLVIDAR,
                    DndNightReason.QUITADO_POR_EL_USUARIO,
                    "No molestar ya no está puesto: lo quitaste tú, " +
                        "Baterion no lo vuelve a tocar."
                )
            }
            val reason = when {
                !enabled -> DndNightReason.FUNCION_APAGADA
                !windowValid -> DndNightReason.HORARIO_INVALIDO
                !pluggedIn -> DndNightReason.DESCONECTADO
                !inside -> DndNightReason.FUERA_DE_HORARIO
                else -> null
            }
            if (reason != null) {
                return DndNightDecision(
                    DndNightAction.RESTAURAR, reason,
                    when (reason) {
                        DndNightReason.DESCONECTADO ->
                            "Desconectado: se quita el No molestar " +
                                "que puso Baterion y se repone como " +
                                "estaba antes."
                        DndNightReason.FUERA_DE_HORARIO ->
                            "Terminó el horario de noche: se quita " +
                                "el No molestar que puso Baterion."
                        DndNightReason.FUNCION_APAGADA ->
                            "Función apagada: se quita el No molestar " +
                                "que puso Baterion."
                        else ->
                            "Horario no válido: se quita el No " +
                                "molestar que puso Baterion para no " +
                                "dejarlo puesto por un error."
                    }
                )
            }
            return DndNightDecision(
                DndNightAction.SIN_CAMBIO,
                DndNightReason.DENTRO_DE_HORARIO_CARGANDO,
                "No molestar puesto por Baterion mientras cargas " +
                    "de noche."
            )
        }
        if (!enabled) {
            return DndNightDecision(
                DndNightAction.SIN_CAMBIO, DndNightReason.FUNCION_APAGADA,
                "«No molestar al cargar de noche» está apagado."
            )
        }
        if (!windowValid) {
            return DndNightDecision(
                DndNightAction.SIN_CAMBIO, DndNightReason.HORARIO_INVALIDO,
                "El horario de noche no es válido (inicio y fin " +
                    "iguales): no se pone No molestar."
            )
        }
        if (otherOwnerApplied) {
            return DndNightDecision(
                DndNightAction.SIN_CAMBIO,
                DndNightReason.PUESTO_POR_OTRA_FUNCION,
                "No molestar ya lo puso otra función de Baterion; " +
                    "esta no lo reclama ni lo apaga."
            )
        }
        if (!pluggedIn) {
            return DndNightDecision(
                DndNightAction.SIN_CAMBIO, DndNightReason.DESCONECTADO,
                "Sin enchufar no se pone No molestar de noche."
            )
        }
        if (!inside) {
            return DndNightDecision(
                DndNightAction.SIN_CAMBIO, DndNightReason.FUERA_DE_HORARIO,
                "Fuera del horario de noche configurado."
            )
        }
        return when (currentlyOn) {
            null -> DndNightDecision(
                DndNightAction.SIN_CAMBIO, DndNightReason.SIN_DATOS,
                "No se pudo leer si No molestar está puesto " +
                    "(¿falta el acceso a No molestar?): no se toca " +
                    "a ciegas."
            )
            true -> DndNightDecision(
                DndNightAction.SIN_CAMBIO,
                DndNightReason.YA_PUESTO_POR_EL_USUARIO,
                "No molestar ya estaba puesto por ti; Baterion no " +
                    "lo reclama ni lo apagará al desconectar."
            )
            false -> DndNightDecision(
                DndNightAction.ACTIVAR,
                DndNightReason.DENTRO_DE_HORARIO_CARGANDO,
                "Cargando de noche: se pone No molestar y se " +
                    "quitará al desconectar o al terminar el horario."
            )
        }
    }

    /**
     * Estado guardado de la sesión de No molestar nocturno: si lo
     * pusimos nosotros y qué filtro de interrupción había antes
     * (para reponerlo tal cual, no «dejar pasar todo» a la fuerza).
     */
    data class DndNightSession(
        val appliedByUs: Boolean,
        /** NotificationManager.INTERRUPTION_FILTER_* previo; null = no leído. */
        val previousFilter: Int?
    )

    /** Codifica [DndNightSession]: `v1:<0/1>:<filtro o -1>`. */
    fun encodeDndNightSession(session: DndNightSession): String =
        "v1:${if (session.appliedByUs) 1 else 0}:" +
            (session.previousFilter?.toString() ?: "-1")

    /** Decodifica; texto raro o vacío = nada puesto por nosotros. */
    fun decodeDndNightSession(encoded: String?): DndNightSession {
        val parts = encoded?.trim()?.split(":").orEmpty()
        if (parts.size != 3 || parts[0] != "v1") {
            return DndNightSession(appliedByUs = false, previousFilter = null)
        }
        return DndNightSession(
            appliedByUs = parts[1] == "1",
            previousFilter = parts[2].toIntOrNull()?.takeIf { it >= 0 }
        )
    }

    // ===============================================================
    // (3) Una app despierta mucho el teléfono
    // ===============================================================

    enum class WakeSource {
        /** Wakelocks reales de dumpsys vía Shizuku. */
        REAL_SHIZUKU,

        /** Estimación por tiempo en segundo plano. Etiquetada siempre. */
        ESTIMADO_USO
    }

    data class WakeSuspect(
        /** Clave estable para deduplicar: paquete o dueño crudo. */
        val key: String,
        /** Nombre a mostrar (app o dueño tal como lo dio el sistema). */
        val label: String,
        /** Paquete si se pudo resolver; null si solo hay dueño/UID. */
        val packageName: String?,
        val source: WakeSource,
        /** Tiempo despierto acumulado (wakelock real o bg estimado). */
        val awakeMinutes: Long,
        /** Nº de wakelocks sumados (solo fuente real; 0 en estimado). */
        val wakelockCount: Int,
        /** Wakelock más largo de esta app (solo fuente real). */
        val topLockName: String?,
        val topLockMinutes: Long?,
        val text: String
    )

    data class WakeAnalysis(
        val suspects: List<WakeSuspect>,
        /** Wakelocks sin dueño atribuible (no se acusa a ninguna app). */
        val unattributedLocks: Int,
        /** Wakelocks sin duración leída (p. ej. dump de power). */
        val locksWithoutDuration: Int,
        val thresholdMinutes: Long
    )

    /** Umbral por defecto: 1 h de wakelock acumulado desde la carga. */
    const val WAKE_THRESHOLD_MINUTES = 60L

    /**
     * Agrega wakelocks reales por dueño y devuelve las apps que
     * superan [thresholdMinutes] de tiempo despierto acumulado.
     * [labelForOwner] resuelve dueño→(paquete, nombre) si quien
     * integra puede (PackageManager); sin resolver se muestra el
     * dueño tal como lo dio dumpsys, sin inventar un nombre.
     *
     * Honesto: `dumpsys batterystats --charged` acumula desde la
     * última carga completa y Android no da el instante exacto de
     * inicio a esta lectura, así que el texto dice «desde la última
     * carga», no «en las últimas N horas».
     */
    fun analyzeWakelocks(
        wakelocks: List<WakelockInfo>,
        thresholdMinutes: Long = WAKE_THRESHOLD_MINUTES,
        labelForOwner: (String) -> Pair<String?, String?> = { null to null }
    ): WakeAnalysis {
        val threshold = thresholdMinutes.coerceIn(5, 24 * 60)
        var unattributed = 0
        var withoutDuration = 0
        val byOwner = mutableMapOf<String, MutableList<WakelockInfo>>()
        for (lock in wakelocks) {
            if (lock.durationMs == null) {
                withoutDuration++
                continue
            }
            val owner = lock.owner.trim()
            if (owner.isEmpty()) {
                unattributed++
                continue
            }
            byOwner.getOrPut(owner) { mutableListOf() } += lock
        }
        val suspects = byOwner.entries.mapNotNull { (owner, locks) ->
            val totalMs = locks.sumOf { it.durationMs ?: 0L }
            val totalMin = totalMs / 60000L
            if (totalMin < threshold) return@mapNotNull null
            val top = locks.maxByOrNull { it.durationMs ?: 0L }
            val (pkg, label) = labelForOwner(owner)
            val shownLabel = label?.takeIf { it.isNotBlank() } ?: owner
            WakeSuspect(
                key = pkg ?: owner,
                label = shownLabel,
                packageName = pkg,
                source = WakeSource.REAL_SHIZUKU,
                awakeMinutes = totalMin,
                wakelockCount = locks.size,
                topLockName = top?.name,
                topLockMinutes = top?.durationMs?.div(60000L),
                text = "$shownLabel mantuvo el teléfono despierto " +
                    "${Calc.fmtDuration(totalMin)} desde la última " +
                    "carga (wakelocks reales leídos con Shizuku" +
                    (top?.let {
                        "; el más largo: «${it.name}», " +
                            Calc.fmtDuration((it.durationMs ?: 0L) / 60000L)
                    } ?: "") +
                    "). Si no la necesitas activa, suspéndela o " +
                    "restringe su segundo plano desde Uso."
            )
        }.sortedByDescending { it.awakeMinutes }
        return WakeAnalysis(
            suspects = suspects,
            unattributedLocks = unattributed,
            locksWithoutDuration = withoutDuration,
            thresholdMinutes = threshold
        )
    }

    /**
     * UID numérico desde el dueño que da dumpsys: «1000» → 1000,
     * «uid 1000» → 1000, «u0a123» → 10123 (formato de batterystats:
     * u<usuario>a<appId-10000>). Null si no se puede saber: no se
     * inventa un paquete.
     */
    fun ownerUid(owner: String): Int? {
        val clean = owner.trim().lowercase()
        clean.toIntOrNull()?.let { return it }
        Regex("""^uid\s+(\d+)$""").matchEntire(clean)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        Regex("""^u(\d+)a(\d+)$""").matchEntire(clean)?.let {
            val user = it.groupValues[1].toIntOrNull() ?: return null
            val app = it.groupValues[2].toIntOrNull() ?: return null
            return user * 100000 + 10000 + app
        }
        return null
    }

    /** Umbral estimado por defecto: 3 h visible en segundo plano. */
    const val WAKE_ESTIMATED_BG_MINUTES = 180L

    /**
     * Respaldo SIN Shizuku: apps no del sistema con mucho tiempo
     * visible en segundo plano. Es una ESTIMACIÓN por tiempo de uso
     * (Android no entrega wakelocks a apps normales) y el texto lo
     * dice siempre; nunca se presenta como lectura real.
     */
    fun analyzeEstimatedWake(
        apps: List<AppUsage>,
        thresholdBgMinutes: Long = WAKE_ESTIMATED_BG_MINUTES
    ): List<WakeSuspect> {
        val threshold = thresholdBgMinutes.coerceIn(30, 24 * 60)
        return apps
            .filter { !it.systemApp && it.bgMinutes >= threshold }
            .sortedByDescending { it.bgMinutes }
            .map { app ->
                WakeSuspect(
                    key = app.packageName,
                    label = app.label,
                    packageName = app.packageName,
                    source = WakeSource.ESTIMADO_USO,
                    awakeMinutes = app.bgMinutes,
                    wakelockCount = 0,
                    topLockName = null,
                    topLockMinutes = null,
                    text = "${app.label} acumula " +
                        "${Calc.fmtDuration(app.bgMinutes)} visible en " +
                        "segundo plano (estimación por tiempo de uso: " +
                        "sin Shizuku Android no deja leer los " +
                        "wakelocks reales). Puede estar despertando " +
                        "el teléfono; si no la necesitas activa, " +
                        "suspéndela desde Uso."
                )
            }
    }

    /**
     * Historial de avisos de despertar para no repetir: codificado
     * `clave=epochMs;…`, podado a [keepDays] días y 50 claves.
     */
    fun encodeWakeAlertHistory(
        history: Map<String, Long>,
        now: Long,
        keepDays: Int = 30
    ): String = history.entries
        .filter { (key, at) ->
            key.isNotBlank() && !key.contains('=') && !key.contains(';') &&
                at > 0L && now - at <= keepDays.coerceIn(1, 365) * DAY_MS
        }
        .sortedByDescending { it.value }
        .take(50)
        .joinToString(";") { "${it.key}=${it.value}" }

    fun decodeWakeAlertHistory(encoded: String?): Map<String, Long> =
        encoded.orEmpty().split(';').mapNotNull { part ->
            val kv = part.split('=')
            if (kv.size != 2 || kv[0].isBlank()) {
                null
            } else {
                kv[1].toLongOrNull()?.takeIf { it > 0L }
                    ?.let { kv[0].trim() to it }
            }
        }.toMap()

    /** ¿Avisar de esta sospechosa? Una vez por app cada [cooldownDays]. */
    fun shouldAlertWake(
        suspect: WakeSuspect,
        historyEncoded: String?,
        now: Long,
        cooldownDays: Int = 7
    ): Boolean {
        val last = decodeWakeAlertHistory(historyEncoded)[suspect.key]
            ?: return true
        return now - last >= cooldownDays.coerceIn(1, 90) * DAY_MS
    }

    /** Historial actualizado tras avisar de [suspect] en [now]. */
    fun markWakeAlerted(
        historyEncoded: String?,
        suspect: WakeSuspect,
        now: Long
    ): String = encodeWakeAlertHistory(
        decodeWakeAlertHistory(historyEncoded) + (suspect.key to now), now
    )

    // ===============================================================
    // (5) Cargador lento contra tu mejor carga
    // ===============================================================

    enum class SlowChargeVerdict {
        SIN_HISTORIAL, NO_CARGANDO, NORMAL, LENTO, MUY_LENTO, FUERA_DE_ZONA
    }

    data class SlowChargeAssessment(
        val verdict: SlowChargeVerdict,
        /** Cargas comparables del historial usadas. */
        val comparableCharges: Int,
        /** Vatios de esta carga (mediana de muestras si las hay). */
        val currentWatts: Double?,
        /** Mejor potencia máxima registrada en una carga comparable. */
        val bestWatts: Double?,
        /** Mediana histórica (de [Calc.chargerAssessment]). */
        val medianWatts: Double?,
        /** Ritmo actual %/h si se pudo medir. */
        val currentRatePerHour: Double?,
        /** Mejor ritmo %/h de una carga comparable. */
        val bestRatePerHour: Double?,
        /** currentWatts / bestWatts; null sin datos. */
        val ratioToBest: Double?,
        /**
         * Minutos extra estimados hasta [targetPct] al ritmo actual
         * frente al mejor ritmo; null si no se puede estimar sin
         * inventar (sin ritmos o ya en el objetivo).
         */
        val extraMinutesToTarget: Long?,
        val targetPct: Int,
        /** Veredicto mediano ya existente, para no perderlo. */
        val medianVerdict: ChargerVerdict,
        val text: String
    )

    /**
     * «Este cargador va lento» comparado con TU mejor carga, no con
     * una cifra de laboratorio. Android no identifica el cargador ni
     * el cable: el veredicto es «más lento que tus cargas de
     * siempre», nunca «este cargador está dañado».
     *
     * - Comparable = misma definición que [Calc.chargerAssessment]
     *   (≥20 min, ≥15 puntos ganados, vatios > 0); sin ≥2, SIN_HISTORIAL.
     * - Vatios actuales: mediana de [wattsSamples] si hay ≥3 muestras
     *   válidas (un pico o un valle instantáneo no acusa a nadie);
     *   si no, [currentWatts].
     * - Zona justa: por vatios solo se juzga entre 20% y 70% (sobre
     *   el 70% la potencia baja por protección); por ritmo, hasta 85%.
     * - LENTO = por debajo del 60% de tu mejor; MUY_LENTO = por
     *   debajo del 40%.
     */
    fun slowChargeAssessment(
        pluggedIn: Boolean,
        level: Int,
        targetPct: Int = 100,
        currentWatts: Double?,
        wattsSamples: List<Double> = emptyList(),
        currentRatePerHour: Double?,
        currentTempC: Double = 0.0,
        history: List<ChargeSessionInfo>
    ): SlowChargeAssessment {
        val target = targetPct.coerceIn(1, 100)
        val validSamples = wattsSamples.filter { it.isFinite() && it > 0.0 }
        val wattsNow = if (validSamples.size >= 3) {
            Calc.medianDouble(validSamples)
        } else {
            currentWatts?.takeIf { it.isFinite() && it > 0.0 }
        }
        val rateNow = currentRatePerHour?.takeIf { it.isFinite() && it > 0.0 }
        val median = Calc.chargerAssessment(
            charging = pluggedIn, level = level,
            currentWatts = wattsNow, currentTempC = currentTempC,
            currentRatePerHour = rateNow, history = history
        )
        val comparable = history.filter {
            it.durationMin >= 20 && it.toLevel - it.fromLevel >= 15 &&
                it.maxWatts > 0.0
        }
        val bestWatts = comparable.maxOfOrNull { it.maxWatts }
        val bestRate = comparable.maxOfOrNull {
            (it.toLevel - it.fromLevel) / (it.durationMin / 60.0)
        }?.takeIf { it > 0.0 }
        val ratio = if (wattsNow != null && bestWatts != null && bestWatts > 0) {
            wattsNow / bestWatts
        } else {
            null
        }
        val rateRatio = if (rateNow != null && bestRate != null) {
            rateNow / bestRate
        } else {
            null
        }
        val extraMinutes = run {
            val missing = target - level
            if (missing <= 0 || rateNow == null || bestRate == null ||
                rateNow <= 1.0 || bestRate <= 1.0
            ) {
                null
            } else {
                val atCurrent = missing / rateNow * 60.0
                val atBest = missing / bestRate * 60.0
                (atCurrent - atBest).roundToLong().coerceAtLeast(0L)
            }
        }
        val verdict = when {
            comparable.size < 2 -> SlowChargeVerdict.SIN_HISTORIAL
            !pluggedIn -> SlowChargeVerdict.NO_CARGANDO
            else -> {
                val wattsRatio = ratio?.takeIf { level in 20..70 }
                val judgedRateRatio = rateRatio?.takeIf { level <= 85 }
                val worst = listOfNotNull(wattsRatio, judgedRateRatio)
                    .minOrNull()
                when {
                    worst == null ->
                        if (level > 70) SlowChargeVerdict.FUERA_DE_ZONA
                        else SlowChargeVerdict.NORMAL
                    worst < 0.40 -> SlowChargeVerdict.MUY_LENTO
                    worst < 0.60 -> SlowChargeVerdict.LENTO
                    else -> SlowChargeVerdict.NORMAL
                }
            }
        }
        val text = when (verdict) {
            SlowChargeVerdict.SIN_HISTORIAL ->
                "Aún no hay cargas comparables suficientes " +
                    "(${comparable.size} de 2) para decir si este " +
                    "cargador va lento contra tus cargas de siempre."
            SlowChargeVerdict.NO_CARGANDO ->
                "No estás cargando: no hay cargador que juzgar."
            SlowChargeVerdict.FUERA_DE_ZONA ->
                "Sobre el 70% la potencia baja por protección: " +
                    "lento ahí no acusa al cargador. Tu mejor carga " +
                    "registrada llegó a ~${Calc.fmt1(bestWatts ?: 0.0)} W."
            SlowChargeVerdict.NORMAL ->
                "Esta carga va en tu zona normal: " +
                    (wattsNow?.let { "~${Calc.fmt1(it)} W ahora" }
                        ?: "ritmo normal") +
                    " frente a tu mejor carga de " +
                    "~${Calc.fmt1(bestWatts ?: 0.0)} W."
            SlowChargeVerdict.LENTO, SlowChargeVerdict.MUY_LENTO -> {
                val base = "Este cargador va " +
                    (if (verdict == SlowChargeVerdict.MUY_LENTO) {
                        "mucho más lento"
                    } else {
                        "más lento"
                    }) +
                    " que tu mejor carga: " +
                    (wattsNow?.let { "~${Calc.fmt1(it)} W ahora" }
                        ?: "ritmo bajo") +
                    " frente a ~${Calc.fmt1(bestWatts ?: 0.0)} W de " +
                    "tu mejor carga registrada."
                val extra = extraMinutes?.takeIf { it >= 5 }?.let {
                    " Al ritmo actual tardarías unos " +
                        "${Calc.fmtDuration(it)} más en llegar al " +
                        "$target% que a tu mejor ritmo."
                } ?: ""
                base + extra +
                    " Puede ser el cargador, el cable, el puerto o " +
                    "que el teléfono esté caliente o en uso: Android " +
                    "no identifica el cargador."
            }
        }
        return SlowChargeAssessment(
            verdict = verdict,
            comparableCharges = comparable.size,
            currentWatts = wattsNow,
            bestWatts = bestWatts,
            medianWatts = median.medianWatts,
            currentRatePerHour = rateNow,
            bestRatePerHour = bestRate,
            ratioToBest = ratio,
            extraMinutesToTarget = extraMinutes,
            targetPct = target,
            medianVerdict = median.verdict,
            text = text
        )
    }

    /**
     * ¿Avisar de cargador lento? Solo LENTO/MUY_LENTO, una vez por
     * sesión de carga ([chargeSessionStart] identifica la sesión) y
     * como mucho cada [cooldownDays] días: enchufar el mismo
     * cargador lento cada noche no debe avisar cada noche.
     */
    fun shouldAlertSlowCharge(
        assessment: SlowChargeAssessment,
        chargeSessionStart: Long,
        lastAlertedSessionStart: Long,
        lastAlertedAt: Long,
        now: Long,
        cooldownDays: Int = 7
    ): Boolean {
        if (assessment.verdict != SlowChargeVerdict.LENTO &&
            assessment.verdict != SlowChargeVerdict.MUY_LENTO
        ) {
            return false
        }
        if (chargeSessionStart > 0L &&
            chargeSessionStart == lastAlertedSessionStart
        ) {
            return false
        }
        return lastAlertedAt <= 0L ||
            now - lastAlertedAt >= cooldownDays.coerceIn(1, 90) * DAY_MS
    }

    // ===============================================================
    // (9) Salud que baja rápido en un mes (mejora de lo existente)
    // ===============================================================

    enum class HealthDropVerdict {
        /** Sin lecturas firmes suficientes en alguna ventana. */
        SIN_DATOS,

        /** Caída dentro del ruido/desgaste normal. */
        ESTABLE,

        /** Baja más de lo normal; vigilar, aún sin aviso. */
        VIGILAR,

        /** Caída grande pero con una sola lectura reciente: confirmar. */
        SIN_CONFIRMAR,

        /** Caída rápida confirmada: avisar (sin diagnosticar). */
        CAIDA_RAPIDA
    }

    data class HealthDrop266(
        val verdict: HealthDropVerdict,
        /** Mediana firme de hace 20–45 días; null sin datos. */
        val baselinePercent: Double?,
        /** Mediana firme de los últimos 10 días; null sin datos. */
        val recentPercent: Double?,
        /** baseline − recent, en puntos; null sin datos. */
        val dropPoints: Double?,
        /** Días entre los centros de las dos ventanas. */
        val daysBetween: Double?,
        /** Caída normalizada a 30 días. */
        val dropPer30Days: Double?,
        val baselineReadings: Int,
        val recentReadings: Int,
        /** true si la ventana reciente tiene ≥2 lecturas firmes. */
        val confirmed: Boolean,
        val text: String
    )

    /**
     * Caída rápida de salud con medianas de ventana, sobre lecturas
     * FIRMES (carga completa) ya convertidas a porcentaje — las
     * mismas que guarda `dao.readingsOnce()` y que la UI pasa a
     * `Features240.rapidHealthDrop`.
     *
     * Mejora frente al bloque inline actual de Repository (lectura
     * reciente contra una sola de hace ≥20 días): una sola lectura
     * ruidosa ya no finge una caída, porque ambas ventanas usan la
     * mediana y el aviso exige ≥2 lecturas recientes que confirmen.
     * Con una sola lectura reciente y caída grande el veredicto es
     * SIN_CONFIRMAR: se pide otra carga completa, no se alarma.
     *
     * Ventanas: reciente = últimos 10 días; base = hace 20–45 días.
     * CAIDA_RAPIDA = caída ≥3 puntos confirmada; VIGILAR = ≥2 puntos
     * o ritmo ≥2 puntos/30 días.
     */
    fun healthDrop266(
        readings: List<Features240.HealthReading>,
        now: Long,
        thresholdPoints: Double = 3.0
    ): HealthDrop266 {
        val threshold = thresholdPoints.takeIf {
            it.isFinite() && it in 0.5..20.0
        } ?: 3.0
        val valid = readings
            .filter {
                it.timeMs > 0L && it.timeMs <= now &&
                    it.percent.isFinite() && it.percent in 1.0..100.0
            }
            .sortedBy { it.timeMs }
        val recent = valid.filter { now - it.timeMs <= 10 * DAY_MS }
        val baseline = valid.filter {
            val age = now - it.timeMs
            age in (20 * DAY_MS)..(45 * DAY_MS)
        }
        if (recent.isEmpty() || baseline.isEmpty()) {
            val missing = when {
                recent.isEmpty() && baseline.isEmpty() ->
                    "lecturas firmes recientes ni de hace un mes"
                recent.isEmpty() ->
                    "una lectura firme de los últimos 10 días"
                else -> "lecturas firmes de hace 20–45 días"
            }
            return HealthDrop266(
                verdict = HealthDropVerdict.SIN_DATOS,
                baselinePercent = Calc.medianDouble(
                    baseline.map { it.percent }
                ),
                recentPercent = Calc.medianDouble(
                    recent.map { it.percent }
                ),
                dropPoints = null, daysBetween = null,
                dropPer30Days = null,
                baselineReadings = baseline.size,
                recentReadings = recent.size,
                confirmed = recent.size >= 2,
                text = "Sin datos para juzgar la caída de salud: " +
                    "falta $missing. Carga al 100% de vez en cuando " +
                    "para medir la salud real firme."
            )
        }
        val baselinePct = Calc.medianDouble(baseline.map { it.percent })!!
        val recentPct = Calc.medianDouble(recent.map { it.percent })!!
        val baselineTime = Calc.medianDouble(
            baseline.map { it.timeMs.toDouble() }
        )!!
        val recentTime = Calc.medianDouble(
            recent.map { it.timeMs.toDouble() }
        )!!
        val days = abs(recentTime - baselineTime) / DAY_MS.toDouble()
        val drop = baselinePct - recentPct
        val per30 = if (days >= 7.0) drop * 30.0 / days else null
        val confirmed = recent.size >= 2
        val verdict = when {
            drop >= threshold && confirmed ->
                HealthDropVerdict.CAIDA_RAPIDA
            drop >= threshold -> HealthDropVerdict.SIN_CONFIRMAR
            drop >= 2.0 || (per30 != null && per30 >= 2.0 && drop > 0.0) ->
                HealthDropVerdict.VIGILAR
            else -> HealthDropVerdict.ESTABLE
        }
        val dropText = Calc.fmt1(drop)
        val daysText = Calc.fmt1(days)
        val text = when (verdict) {
            HealthDropVerdict.CAIDA_RAPIDA ->
                "Tu salud firme cayó $dropText puntos en unos " +
                    "$daysText días (de ${Calc.fmt1(baselinePct)}% a " +
                    "${Calc.fmt1(recentPct)}%, confirmado con " +
                    "${recent.size} lecturas). No es un diagnóstico: " +
                    "si notas hinchazón, calor raro o apagones, " +
                    "llévalo a revisión."
            HealthDropVerdict.SIN_CONFIRMAR ->
                "Una lectura firme reciente marca $dropText puntos " +
                    "menos que hace un mes, pero es una sola: puede " +
                    "ser ruido de medición. Carga otra vez al 100% " +
                    "para confirmarlo antes de preocuparte."
            HealthDropVerdict.VIGILAR ->
                "Tu salud firme bajó $dropText puntos en unos " +
                    "$daysText días: más rápido de lo habitual, sin " +
                    "llegar a caída rápida. Vigílala en la próxima " +
                    "carga completa; el calor y los cargadores muy " +
                    "rápidos aceleran el desgaste."
            HealthDropVerdict.ESTABLE ->
                "Sin caída rápida de salud: de " +
                    "${Calc.fmt1(baselinePct)}% a " +
                    "${Calc.fmt1(recentPct)}% en unos $daysText días " +
                    "(lecturas firmes)."
            HealthDropVerdict.SIN_DATOS -> "" // no llega aquí
        }
        return HealthDrop266(
            verdict = verdict,
            baselinePercent = baselinePct,
            recentPercent = recentPct,
            dropPoints = drop,
            daysBetween = days,
            dropPer30Days = per30,
            baselineReadings = baseline.size,
            recentReadings = recent.size,
            confirmed = confirmed,
            text = text
        )
    }

    /**
     * ¿Avisar de la caída? Solo CAIDA_RAPIDA confirmada y como mucho
     * cada [cooldownDays] días (el aviso actual 2013 usa 30).
     * SIN_CONFIRMAR nunca avisa: primero se confirma.
     */
    fun shouldAlertHealthDrop(
        assessment: HealthDrop266,
        lastAlertedAt: Long,
        now: Long,
        cooldownDays: Int = 30
    ): Boolean =
        assessment.verdict == HealthDropVerdict.CAIDA_RAPIDA &&
            (lastAlertedAt <= 0L ||
                now - lastAlertedAt >=
                cooldownDays.coerceIn(1, 365) * DAY_MS)
}
