package com.baterion.app.domain

import java.util.Calendar
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Lógica pura de las funciones 2.6.0 (pieza A). Sin Android: solo
 * números, textos y fechas epoch ms, para probarla en tests JVM.
 *
 * Regla de la casa, igual que [Calc] y [Features240]: nada se inventa.
 * Si faltan datos, la función devuelve null o un estado honesto
 * (SIN_DATOS, SIN_ALARMA…) y la UI lo dice tal cual. Lo que es una
 * estimación se etiqueta como estimación en el propio resultado.
 */
object Features260 {

    // ===============================================================
    // 1. Presets de un toque
    // ===============================================================

    /**
     * Preset de carga de un toque. Cada uno deja un [Prefs] completo y
     * coherente con la precedencia real del límite (ver
     * Mods250Logic.resolveLimit y Repository.effectiveLimitDecision:
     * viaje > Wi-Fi > cine > carga lenta nocturna > horario múltiple >
     * base). Por eso [applyPreset] apaga las capas que pisarían al
     * preset; si no, el preset diría una cosa y el límite vigente
     * sería otro.
     */
    enum class ChargePreset(val title: String, val description: String) {
        NOCHE_85_5AM_100(
            "Noche 85% · 100% a las 5:00",
            "Protege al 85% toda la noche y sube al 100% justo antes " +
                "de las 5:00. Para quien se levanta temprano."
        ),
        SIEMPRE_85(
            "Siempre 85%",
            "Límite fijo del 85%, sin horarios ni subidas. El cuidado " +
                "de siempre, sin pensar."
        ),
        VIAJE_100(
            "Viaje 100%",
            "Carga completa al 100% sin límite efectivo, para salir " +
                "con toda la batería."
        ),
        CUIDADO_80(
            "Cuidado 80%",
            "Límite del 80% con cargador rápido y 90% con cargador " +
                "lento, y pausa si se calienta. Máximo cuidado."
        )
    }

    /**
     * Aplica [preset] sobre [prefs] y devuelve el [Prefs] completo.
     *
     * Qué toca (solo campos de carga que el preset manda):
     * - Límite general, recarga, horario noche/día, límite según
     *   cargador y «carga completa a una hora», según el preset.
     * - Apaga las capas que pisarían al preset en la precedencia:
     *   perfil viaje, límite por Wi-Fi, modo cine, carga lenta
     *   nocturna y modo de paso (omitir batería pelea con subir al
     *   objetivo). Los SSID y porcentajes guardados se conservan:
     *   reactivar Wi-Fi después no pierde la configuración.
     * - Limpia `limitSchedules` (horarios múltiples 2.5.0: no tienen
     *   interruptor propio y mandarían sobre el preset) y quita el
     *   perfil manual / por hora / por app, que también podría
     *   reaplicar otro límite. OJO para quien integra: esto borra
     *   los horarios múltiples guardados; si la UI quiere conservarlos,
     *   que guarde una copia antes o avise al usuario.
     *
     * Qué NO toca: tema, capacidad, alertas, salud, Mods (Hz, doze,
     * radios, ultra…), respaldo, comunidad ni ningún dato histórico.
     * La pausa por calor solo la enciende CUIDADO_80; en el resto se
     * respeta lo que el usuario tuviera.
     */
    fun applyPreset(prefs: Prefs, preset: ChargePreset): Prefs {
        // Base común: sin capas que pisen al preset (ver KDoc).
        val base = prefs.copy(
            travelProfileOn = false,
            wifiLimitOn = false,
            cinemaModeOn = false,
            slowNightOn = false,
            passThroughOn = false,
            limitSchedules = "",
            manualProfileId = "",
            profileByTimeOn = false,
            profileByAppOn = false
        )
        return when (preset) {
            ChargePreset.NOCHE_85_5AM_100 -> base.copy(
                chargeLimitOn = true,
                chargeLimitPct = 85,
                rechargeLevelPct = 85,
                limitScheduleOn = true,
                nightLimitPct = 85,
                dayLimitPct = 85,
                nightStartHour = 22,
                nightEndHour = 5,
                chargerLimitOn = false,
                fullByOn = true,
                fullByHour = 5,
                fullByMinute = 0,
                fullByTargetPct = 100
            )
            ChargePreset.SIEMPRE_85 -> base.copy(
                chargeLimitOn = true,
                chargeLimitPct = 85,
                rechargeLevelPct = 85,
                limitScheduleOn = false,
                chargerLimitOn = false,
                fullByOn = false
            )
            ChargePreset.VIAJE_100 -> base.copy(
                // Como el perfil viaje 2.4.0: límite al 100%, que en
                // la práctica es cargar completo sin que el limitador
                // de Samsung corte antes.
                chargeLimitOn = true,
                chargeLimitPct = 100,
                rechargeLevelPct = 100,
                limitScheduleOn = false,
                chargerLimitOn = false,
                fullByOn = false
            )
            ChargePreset.CUIDADO_80 -> base.copy(
                chargeLimitOn = true,
                chargeLimitPct = 80,
                rechargeLevelPct = 80,
                limitScheduleOn = false,
                chargerLimitOn = true,
                fastLimitPct = 80,
                slowLimitPct = 90,
                // fastThresholdW se conserva: es el umbral que el
                // usuario ya conoce de su cargador.
                fullByOn = false,
                heatPauseOn = true,
                heatPauseTempC = prefs.heatPauseTempC.coerceIn(38, 50)
            )
        }
    }

    // ===============================================================
    // 2. Despertador inteligente
    // ===============================================================

    /** Hora objetivo para «carga completa a una hora» según la alarma. */
    data class SmartAlarmTarget(
        val hour: Int,
        val minute: Int,
        /** Instante de la alarma que se usó (epoch ms). */
        val alarmAtMillis: Long,
        /** Instante objetivo (alarma menos adelanto), epoch ms. */
        val targetAtMillis: Long
    )

    enum class SmartAlarmReason {
        LISTO, DESACTIVADO, SIN_ALARMA, EN_PASADO, MUY_LEJANA
    }

    data class SmartAlarmDecision(
        val reason: SmartAlarmReason,
        /** Solo con [SmartAlarmReason.LISTO]; si no, null honesto. */
        val target: SmartAlarmTarget?
    )

    /** Más lejos que esto no es «el despertador de mañana». */
    const val SMART_ALARM_MAX_HOURS = 18L

    /**
     * Decide la hora objetivo desde la próxima alarma del sistema
     * ([nextAlarmMillis], p. ej. AlarmManager.nextAlarmClock; null si
     * no hay ninguna). Sin alarma, con la alarma en el pasado o a más
     * de [SMART_ALARM_MAX_HOURS] horas, no hay objetivo: null y el
     * motivo, nunca una hora inventada.
     *
     * [leadMinutes] adelanta el objetivo respecto a la alarma (0 =
     * listo justo al sonar). Se acota a 0–180; si el adelanto deja el
     * objetivo en el pasado, se usa la hora de la alarma tal cual
     * (Calc.fullByDecision ya dirá TOO_LATE si no da tiempo).
     *
     * Honesto: Android solo dice «la próxima alarma», no de qué app
     * es ni si es tu despertador; puede ser un temporizador de otra
     * app. La UI debe decir «según tu próxima alarma», no prometer
     * que detectó el despertador.
     */
    fun smartAlarmDecision(
        enabled: Boolean,
        nextAlarmMillis: Long?,
        now: Long,
        leadMinutes: Int = 0
    ): SmartAlarmDecision {
        if (!enabled) return SmartAlarmDecision(SmartAlarmReason.DESACTIVADO, null)
        if (nextAlarmMillis == null || nextAlarmMillis <= 0L) {
            return SmartAlarmDecision(SmartAlarmReason.SIN_ALARMA, null)
        }
        if (nextAlarmMillis <= now) {
            return SmartAlarmDecision(SmartAlarmReason.EN_PASADO, null)
        }
        if (nextAlarmMillis - now > SMART_ALARM_MAX_HOURS * 3600_000L) {
            return SmartAlarmDecision(SmartAlarmReason.MUY_LEJANA, null)
        }
        val lead = leadMinutes.coerceIn(0, 180) * 60_000L
        val targetAt = (nextAlarmMillis - lead).takeIf { it > now } ?: nextAlarmMillis
        val cal = Calendar.getInstance().apply { timeInMillis = targetAt }
        return SmartAlarmDecision(
            SmartAlarmReason.LISTO,
            SmartAlarmTarget(
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                alarmAtMillis = nextAlarmMillis,
                targetAtMillis = targetAt
            )
        )
    }

    /** Solo la hora objetivo, o null honesto. Ver [smartAlarmDecision]. */
    fun smartAlarmTarget(
        enabled: Boolean,
        nextAlarmMillis: Long?,
        now: Long,
        leadMinutes: Int = 0
    ): SmartAlarmTarget? =
        smartAlarmDecision(enabled, nextAlarmMillis, now, leadMinutes).target

    /**
     * Deja «carga completa a una hora» apuntando a [target],
     * conservando el objetivo % que el usuario tuviera. Solo se llama
     * con un objetivo real; si la alarma desaparece, quien integra
     * decide si apaga fullByOn (aquí no se toca nada a ciegas).
     */
    fun applySmartAlarmToPrefs(prefs: Prefs, target: SmartAlarmTarget): Prefs =
        prefs.copy(
            fullByOn = true,
            fullByHour = target.hour.coerceIn(0, 23),
            fullByMinute = target.minute.coerceIn(0, 59)
        )

    // ===============================================================
    // 3. Aviso «olvidaste enchufar»
    // ===============================================================

    enum class PlugReminderReason {
        AVISAR, DESACTIVADO, YA_ENCHUFADO, NIVEL_SUFICIENTE,
        YA_AVISADO_HOY, FUERA_DE_HORA, CONFIG_INVALIDA
    }

    /**
     * ¿Toca avisar «enchufa el teléfono»? Solo si está activado, no
     * está enchufado, el nivel está en o bajo [maxLevelPct], no se
     * avisó hoy y ahora cae en la ventana que empieza a la hora
     * configurada y dura [windowMinutes] (cruza medianoche si hace
     * falta: 23:30 + 60 min llega a las 00:30).
     *
     * [alreadyRemindedToday] lo lleva quien integra (fecha del último
     * aviso en DataStore): aquí no se guarda estado.
     */
    fun plugReminderDecision(
        enabled: Boolean,
        nowHour: Int,
        nowMinute: Int,
        configHour: Int,
        configMinute: Int,
        level: Int,
        maxLevelPct: Int,
        pluggedIn: Boolean,
        alreadyRemindedToday: Boolean,
        windowMinutes: Int = 60
    ): PlugReminderReason {
        if (!enabled) return PlugReminderReason.DESACTIVADO
        if (configHour !in 0..23 || configMinute !in 0..59 ||
            nowHour !in 0..23 || nowMinute !in 0..59 ||
            maxLevelPct !in 1..100 || level !in 0..100 ||
            windowMinutes !in 1..720
        ) return PlugReminderReason.CONFIG_INVALIDA
        if (pluggedIn) return PlugReminderReason.YA_ENCHUFADO
        if (level > maxLevelPct) return PlugReminderReason.NIVEL_SUFICIENTE
        if (alreadyRemindedToday) return PlugReminderReason.YA_AVISADO_HOY
        val nowMin = nowHour * 60 + nowMinute
        val startMin = configHour * 60 + configMinute
        val endMin = (startMin + windowMinutes) % (24 * 60)
        return if (isInMinuteWindow(nowMin, startMin, endMin)) {
            PlugReminderReason.AVISAR
        } else {
            PlugReminderReason.FUERA_DE_HORA
        }
    }

    fun shouldRemindPlugIn(
        enabled: Boolean,
        nowHour: Int,
        nowMinute: Int,
        configHour: Int,
        configMinute: Int,
        level: Int,
        maxLevelPct: Int,
        pluggedIn: Boolean,
        alreadyRemindedToday: Boolean,
        windowMinutes: Int = 60
    ): Boolean = plugReminderDecision(
        enabled, nowHour, nowMinute, configHour, configMinute,
        level, maxLevelPct, pluggedIn, alreadyRemindedToday, windowMinutes
    ) == PlugReminderReason.AVISAR

    /** Texto del aviso, con el nivel real. Sin dramatizar. */
    fun plugReminderText(level: Int): String =
        "Son las de enchufar y el teléfono no está cargando " +
            "(va por el ${level.coerceIn(0, 100)}%). " +
            "Si lo enchufas ahora, amanece listo."

    // ===============================================================
    // 4. Modo avión de noche (decisión pura)
    // ===============================================================

    /**
     * ¿[nowMinute] (0–1439) cae en la ventana [startMinute, endMinute)?
     * La ventana puede cruzar medianoche (23:00→07:00). Inicio igual
     * a fin = ventana vacía (nunca), igual que Calc.isNightHour.
     * Valores fuera de rango = false, sin adivinar.
     */
    fun isInMinuteWindow(nowMinute: Int, startMinute: Int, endMinute: Int): Boolean {
        if (nowMinute !in 0..1439 || startMinute !in 0..1439 ||
            endMinute !in 0..1439
        ) return false
        if (startMinute == endMinute) return false
        return if (startMinute < endMinute) {
            nowMinute in startMinute until endMinute
        } else {
            nowMinute >= startMinute || nowMinute < endMinute
        }
    }

    enum class AirplaneNightAction { ACTIVAR, RESTAURAR, SIN_CAMBIO }

    /**
     * Qué hacer con el modo avión nocturno ahora.
     *
     * [appliedByUs] = Baterion lo encendió y aún no lo ha restaurado
     * (estado guardado por quien integra). Reglas:
     * - Activado y dentro de la ventana y aún no puesto por nosotros
     *   → ACTIVAR.
     * - Puesto por nosotros y (desactivado o fuera de ventana o
     *   ventana inválida) → RESTAURAR. Nunca se queda puesto por un
     *   error de configuración.
     * - En cualquier otro caso → SIN_CAMBIO. En particular, si el
     *   usuario lo puso a mano ([appliedByUs] = false), Baterion no
     *   lo apaga: no es suyo.
     */
    fun airplaneNightAction(
        enabled: Boolean,
        nowMinute: Int,
        startMinute: Int,
        endMinute: Int,
        appliedByUs: Boolean
    ): AirplaneNightAction {
        val inWindow = enabled && isInMinuteWindow(nowMinute, startMinute, endMinute)
        return when {
            inWindow && !appliedByUs -> AirplaneNightAction.ACTIVAR
            appliedByUs && !inWindow -> AirplaneNightAction.RESTAURAR
            else -> AirplaneNightAction.SIN_CAMBIO
        }
    }

    /** Estado guardado del modo avión puesto por Baterion. */
    data class AirplaneSessionState(
        val appliedByUs: Boolean,
        /** Estado previo a que Baterion lo encendiera; null = no se leyó. */
        val previousOn: Boolean?
    )

    /** Codifica para DataStore: "v1:<puesto 0/1>:<previo 0/1/?>". */
    fun encodeAirplaneSession(state: AirplaneSessionState): String {
        val applied = if (state.appliedByUs) "1" else "0"
        val previous = when (state.previousOn) {
            true -> "1"
            false -> "0"
            null -> "?"
        }
        return "v1:$applied:$previous"
    }

    /** Decodifica; texto raro o vacío = nada puesto por nosotros. */
    fun decodeAirplaneSession(encoded: String): AirplaneSessionState {
        val parts = encoded.trim().split(":")
        if (parts.size != 3 || parts[0] != "v1") {
            return AirplaneSessionState(appliedByUs = false, previousOn = null)
        }
        return AirplaneSessionState(
            appliedByUs = parts[1] == "1",
            previousOn = when (parts[2]) {
                "1" -> true
                "0" -> false
                else -> null
            }
        )
    }

    // ===============================================================
    // 5. No molestar por batería baja (decisión pura)
    // ===============================================================

    enum class DndAction { ACTIVAR, RESTAURAR, SIN_CAMBIO }

    /**
     * Qué hacer con No molestar según el nivel.
     *
     * - Nivel en o bajo [thresholdPct], función activa, No molestar
     *   apagado y no puesto por nosotros → ACTIVAR.
     * - Puesto por nosotros y (función desactivada o nivel recuperado
     *   hasta umbral + [hysteresisPct]) → RESTAURAR. La histéresis
     *   evita encender/apagar en bucle si el nivel baila en el umbral.
     * - Si No molestar ya estaba puesto por el usuario
     *   ([currentlyOn] y no [appliedByUs]) → SIN_CAMBIO: no se le
     *   toca ni se le apaga después.
     * - Umbral inválido con algo puesto por nosotros → RESTAURAR
     *   (nunca dejarlo puesto por un error de configuración).
     */
    fun dndAction(
        enabled: Boolean,
        level: Int,
        thresholdPct: Int,
        appliedByUs: Boolean,
        currentlyOn: Boolean,
        hysteresisPct: Int = 5
    ): DndAction {
        if (appliedByUs) {
            val recovered = thresholdPct in 1..99 && level in 0..100 &&
                level >= thresholdPct + hysteresisPct.coerceIn(0, 30)
            return if (!enabled || recovered || thresholdPct !in 1..99) {
                DndAction.RESTAURAR
            } else {
                DndAction.SIN_CAMBIO
            }
        }
        if (!enabled || currentlyOn) return DndAction.SIN_CAMBIO
        if (level !in 0..100 || thresholdPct !in 1..99) return DndAction.SIN_CAMBIO
        return if (level <= thresholdPct) DndAction.ACTIVAR else DndAction.SIN_CAMBIO
    }

    // ===============================================================
    // 6. Límite por Wi-Fi conocido (casa / trabajo)
    // ===============================================================

    enum class WifiPlace { CASA, TRABAJO, DESCONOCIDO }

    data class WifiLimitDecision(
        val place: WifiPlace,
        /** Límite a aplicar, o null si el Wi-Fi no es conocido. */
        val limitPct: Int?
    )

    /**
     * Resuelve el límite por el SSID actual usando los campos que ya
     * existen en [Prefs] (homeSsid/workSsid/homeLimitPct/
     * workLimitPct), con las mismas reglas que Repository 2.4.0:
     * solo si `wifiLimitOn`, comparación sin importar mayúsculas,
     * casa manda si ambos SSID coinciden, SSID vacío o
     * «<unknown ssid>» (Android sin permiso de ubicación) no casa
     * con nada. El porcentaje se acota a 40–100 como el resto.
     *
     * Honesto: el SSID lo puede repetir cualquier red con el mismo
     * nombre; esto reconoce el nombre, no el lugar de verdad.
     */
    fun wifiLimitForSsid(prefs: Prefs, ssid: String?): WifiLimitDecision {
        val unknown = WifiLimitDecision(WifiPlace.DESCONOCIDO, null)
        if (!prefs.wifiLimitOn) return unknown
        val clean = ssid?.trim()?.removeSurrounding("\"")?.trim()
        if (clean.isNullOrBlank() || clean.equals("<unknown ssid>", ignoreCase = true)) {
            return unknown
        }
        return when {
            prefs.homeSsid.isNotBlank() &&
                clean.equals(prefs.homeSsid.trim(), ignoreCase = true) ->
                WifiLimitDecision(WifiPlace.CASA, prefs.homeLimitPct.coerceIn(40, 100))
            prefs.workSsid.isNotBlank() &&
                clean.equals(prefs.workSsid.trim(), ignoreCase = true) ->
                WifiLimitDecision(WifiPlace.TRABAJO, prefs.workLimitPct.coerceIn(40, 100))
            else -> unknown
        }
    }

    /** Solo el límite por Wi-Fi, o null. Ver [wifiLimitForSsid]. */
    fun wifiLimitPct(prefs: Prefs, ssid: String?): Int? =
        wifiLimitForSsid(prefs, ssid).limitPct

    // ===============================================================
    // 7. Comparar el drenaje de anoche con la noche anterior
    // ===============================================================

    data class NightDrainComparison(
        val currentPerHour: Double,
        val previousPerHour: Double,
        /** Actual menos anterior: negativo = anoche drenó menos. */
        val deltaPerHour: Double,
        /** Variación relativa %; null si la anterior era casi cero. */
        val deltaPercent: Double?,
        /** true si la diferencia es tan pequeña que es «casi igual». */
        val similar: Boolean,
        val text: String
    )

    /** Diferencia menor que esto se dice «casi igual», no mejora/empeora. */
    const val NIGHT_DRAIN_SIMILAR_PER_HOUR = 0.05

    /**
     * Compara el drenaje nocturno (%/h) de anoche con el de la noche
     * anterior. Sin alguna de las dos mediciones (o con valores
     * imposibles) devuelve null: no se compara contra un número
     * inventado. El texto dice los dos valores reales y la
     * diferencia, sin adornar.
     */
    fun compareNightDrain(
        currentPerHour: Double?,
        previousPerHour: Double?
    ): NightDrainComparison? {
        val current = currentPerHour?.takeIf { it.isFinite() && it in 0.0..10.0 }
            ?: return null
        val previous = previousPerHour?.takeIf { it.isFinite() && it in 0.0..10.0 }
            ?: return null
        val delta = current - previous
        val similar = abs(delta) < NIGHT_DRAIN_SIMILAR_PER_HOUR
        val deltaPercent = if (previous > NIGHT_DRAIN_SIMILAR_PER_HOUR) {
            delta / previous * 100.0
        } else {
            null
        }
        val text = when {
            similar ->
                "Anoche bajó ${Calc.fmt1(current)} %/h en reposo, casi " +
                    "igual que la noche anterior (${Calc.fmt1(previous)} %/h)."
            delta < 0 ->
                "Anoche bajó ${Calc.fmt1(current)} %/h en reposo; la " +
                    "noche anterior, ${Calc.fmt1(previous)} %/h. " +
                    "${Calc.fmt1(abs(delta))} %/h menos: mejor noche."
            else ->
                "Anoche bajó ${Calc.fmt1(current)} %/h en reposo; la " +
                    "noche anterior, ${Calc.fmt1(previous)} %/h. " +
                    "${Calc.fmt1(delta)} %/h más: peor noche."
        }
        return NightDrainComparison(
            currentPerHour = current,
            previousPerHour = previous,
            deltaPerHour = delta,
            deltaPercent = deltaPercent,
            similar = similar,
            text = text
        )
    }

    /** Igual, desde los informes de noche ya guardados. */
    fun compareNightReports(
        current: NightReport?,
        previous: NightReport?
    ): NightDrainComparison? =
        compareNightDrain(current?.perHour, previous?.perHour)

    // ===============================================================
    // 8. Cargador inestable (estimación etiquetada)
    // ===============================================================

    /**
     * Muestra de potencia durante una carga. [levelPct] sirve para
     * juzgar solo la zona donde la potencia debería ser estable
     * (20–70%: cerca del límite el teléfono baja la potencia a
     * propósito y eso no es inestabilidad). Null = no se leyó.
     */
    data class PowerSample(
        val timeMs: Long,
        val voltageV: Double?,
        val watts: Double?,
        val levelPct: Int? = null
    )

    enum class ChargerStability { ESTABLE, INESTABLE, SIN_DATOS }

    data class ChargerStabilityAssessment(
        val verdict: ChargerStability,
        /** Muestras válidas que se juzgaron. */
        val sampleCount: Int,
        val medianWatts: Double?,
        /** Variación típica de los vatios, en % de la media. */
        val variationPercent: Double?,
        /** % de muestras por debajo de la mitad de la mediana. */
        val dropoutPercent: Double?,
        /** Rango de voltaje visto (máx − mín), si se pudo leer. */
        val voltageRangeV: Double?,
        /** Siempre true: es una estimación, nunca una medición del cable. */
        val isEstimate: Boolean = true,
        val text: String
    )

    /** Muestras mínimas para opinar; con menos, SIN_DATOS. */
    const val CHARGER_STABILITY_MIN_SAMPLES = 8

    /** Tramo mínimo que deben cubrir las muestras (4 minutos). */
    const val CHARGER_STABILITY_MIN_SPAN_MS = 4L * 60_000L

    /**
     * ¿La potencia de esta carga salta demasiado? Estimación desde
     * las muestras reales de vatios/voltaje: Android no identifica
     * el cargador ni el cable, así que el veredicto nunca acusa a
     * nadie («puede ser cable, cargador, calor o el propio
     * teléfono»).
     *
     * Inestable si al menos el 25% de las muestras cae bajo la mitad
     * de la mediana (cortes) o la variación típica supera el 35% de
     * la media. El voltaje solo suma como dato en el texto: en
     * cargadores USB-C PD el voltaje cambia al negociar y eso, solo,
     * no acusa a nadie. Sin muestras suficientes o sin tramo de
     * tiempo bastante: SIN_DATOS.
     */
    fun chargerStability(samples: List<PowerSample>): ChargerStabilityAssessment {
        val valid = samples.filter { s ->
            val w = s.watts
            w != null && w.isFinite() && w in 0.5..150.0 &&
                (s.levelPct == null || s.levelPct in 20..70)
        }.sortedBy { it.timeMs }
        val span = if (valid.size >= 2) {
            valid.last().timeMs - valid.first().timeMs
        } else {
            0L
        }
        if (valid.size < CHARGER_STABILITY_MIN_SAMPLES ||
            span < CHARGER_STABILITY_MIN_SPAN_MS
        ) {
            return ChargerStabilityAssessment(
                verdict = ChargerStability.SIN_DATOS,
                sampleCount = valid.size,
                medianWatts = null,
                variationPercent = null,
                dropoutPercent = null,
                voltageRangeV = null,
                text = "Todavía no hay muestras suficientes de esta " +
                    "carga para decir si el cargador es estable. " +
                    "Es una estimación y necesita unos minutos cargando."
            )
        }
        val watts = valid.map { it.watts!! }
        val median = Calc.medianDouble(watts)!!
        val mean = watts.average()
        val variance = watts.sumOf { (it - mean) * (it - mean) } / watts.size
        val variation = if (mean > 0) sqrt(variance) / mean * 100.0 else 0.0
        val dropouts = watts.count { it < median * 0.5 }
        val dropoutPercent = dropouts * 100.0 / watts.size
        val voltages = valid.mapNotNull { s ->
            s.voltageV?.takeIf { it.isFinite() && it in 3.0..24.0 }
        }
        val voltageRange = if (voltages.size >= CHARGER_STABILITY_MIN_SAMPLES) {
            voltages.max() - voltages.min()
        } else {
            null
        }
        val unstable = dropoutPercent >= 25.0 || variation >= 35.0
        val text = if (unstable) {
            "Estimación: la potencia de esta carga salta mucho " +
                "(mediana ${Calc.fmt1(median)} W, variación " +
                "${Calc.fmt1(variation)}%). Puede ser el cable, el " +
                "cargador, el calor o el propio teléfono; Android no " +
                "dice cuál. Prueba otro cable o cargador y compara."
        } else {
            "Estimación: la potencia de esta carga se ve estable " +
                "(mediana ${Calc.fmt1(median)} W, variación " +
                "${Calc.fmt1(variation)}%)."
        }
        return ChargerStabilityAssessment(
            verdict = if (unstable) {
                ChargerStability.INESTABLE
            } else {
                ChargerStability.ESTABLE
            },
            sampleCount = valid.size,
            medianWatts = median,
            variationPercent = variation,
            dropoutPercent = dropoutPercent,
            voltageRangeV = voltageRange,
            text = text
        )
    }

    // ===============================================================
    // 9. Temperatura por sesión (serie para gráfica)
    // ===============================================================

    /** Punto de la serie de temperatura de una sesión. */
    data class TempChartPoint(val timeMs: Long, val tempC: Double)

    /**
     * Sesión de temperatura: tramo seguido cargando o sin cargar.
     * [points] es la serie lista para dibujar (reducida a
     * [maxPointsPerSession] si hacía falta); máximo/mínimo/media se
     * calculan de las muestras reales, no de la serie reducida.
     */
    data class TempSession(
        val startMs: Long,
        val endMs: Long,
        val charging: Boolean,
        val sampleCount: Int,
        val points: List<TempChartPoint>,
        val maxTempC: Double,
        val minTempC: Double,
        val avgTempC: Double
    ) {
        val durationMin: Long get() = ((endMs - startMs) / 60_000L).coerceAtLeast(0)
    }

    /**
     * Agrupa muestras de temperatura (reusa [Features240.TempSample]:
     * instante, °C, cargando) en sesiones: se corta la sesión cuando
     * cambia el estado de carga o hay un hueco mayor que
     * [gapMinutes] sin muestras (monitor dormido: no se dibuja una
     * línea fingiendo que se midió). Temperaturas imposibles se
     * descartan. Sin muestras válidas: lista vacía.
     */
    fun tempSessions(
        samples: List<Features240.TempSample>,
        gapMinutes: Long = 90,
        maxPointsPerSession: Int = 60
    ): List<TempSession> {
        val valid = samples
            .filter { it.tempC.isFinite() && it.tempC in -10.0..80.0 && it.timeMs > 0L }
            .sortedBy { it.timeMs }
        if (valid.isEmpty()) return emptyList()
        val gapMs = gapMinutes.coerceIn(5, 24 * 60) * 60_000L
        val groups = mutableListOf<MutableList<Features240.TempSample>>()
        for (sample in valid) {
            val current = groups.lastOrNull()
            val last = current?.lastOrNull()
            if (current == null || last == null ||
                sample.charging != last.charging ||
                sample.timeMs - last.timeMs > gapMs
            ) {
                groups += mutableListOf(sample)
            } else {
                current += sample
            }
        }
        return groups.map { group ->
            val temps = group.map { it.tempC }
            TempSession(
                startMs = group.first().timeMs,
                endMs = group.last().timeMs,
                charging = group.first().charging,
                sampleCount = group.size,
                points = downsampleTempPoints(
                    group.map { TempChartPoint(it.timeMs, it.tempC) },
                    maxPointsPerSession
                ),
                maxTempC = temps.max(),
                minTempC = temps.min(),
                avgTempC = temps.average()
            )
        }
    }

    /**
     * Reduce una serie a [maxPoints] puntos promediando por tramos
     * (el instante de cada punto es el primero de su tramo). Con
     * pocos puntos devuelve la serie tal cual. El promedio suaviza
     * picos: por eso el máximo de la sesión va aparte, calculado de
     * las muestras reales.
     */
    fun downsampleTempPoints(
        points: List<TempChartPoint>,
        maxPoints: Int
    ): List<TempChartPoint> {
        val max = maxPoints.coerceIn(2, 1000)
        if (points.size <= max) return points
        val chunkSize = (points.size + max - 1) / max
        return points.chunked(chunkSize).map { chunk ->
            TempChartPoint(
                timeMs = chunk.first().timeMs,
                tempC = chunk.map { it.tempC }.average()
            )
        }
    }
}
