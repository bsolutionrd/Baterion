package com.baterion.app.domain

/**
 * Lógica pura del integrador 2.5.0: horarios múltiples de límite de
 * carga con su precedencia, plan del interruptor maestro y decisiones
 * pequeñas (reactivar al desconectar, aviso al cargar). Sin Android,
 * testeable en JVM como [Calc], [Hz250] y [Profiles250].
 *
 * Precedencia del límite vigente (declarada también en la UI):
 * viaje (roaming) > Wi-Fi conocido > cine > carga lenta nocturna
 * (tope 80 %) > horario múltiple activo > resto (carga completa a tu
 * hora en su ventana, límite según cargador, horario noche/día y
 * límite manual, en ese orden dentro de [Calc.effectiveLimitPct]).
 */
object Mods250Logic {

    // ---- Horarios múltiples de límite ----

    /**
     * Un horario de límite: ventana de minutos del día (fin exclusivo,
     * cruza medianoche si inicio > fin, vacía si inicio == fin),
     * días con la misma convención que [Profiles250.ProfileWindow]
     * (bit día-1, 1=lunes..7=domingo, 0=todos) y límite 40..100.
     * [rechargePct] null = usar el nivel de recarga general.
     */
    data class LimitSchedule(
        val id: Long,
        val name: String,
        val startMinute: Int,
        val endMinute: Int,
        val daysMask: Int = 0,
        val limitPct: Int = 85,
        val rechargePct: Int? = null,
        val enabled: Boolean = true
    ) {
        fun sanitized(): LimitSchedule {
            val limit = limitPct.coerceIn(40, 100)
            return copy(
                name = name.trim().take(40).ifBlank { "Horario" },
                startMinute = startMinute.coerceIn(0, 1439),
                endMinute = endMinute.coerceIn(0, 1439),
                daysMask = daysMask and 0x7F,
                limitPct = limit,
                rechargePct = rechargePct?.coerceIn(40, limit)
            )
        }

        fun isActiveAt(minuteOfDay: Int, dayOfWeek: Int? = null): Boolean =
            enabled && Profiles250.windowActive(
                startMinute, endMinute, daysMask, minuteOfDay, dayOfWeek
            )
    }

    /** Primer horario activo de la lista (el orden lo decide el usuario). */
    fun activeSchedule(
        schedules: List<LimitSchedule>,
        minuteOfDay: Int,
        dayOfWeek: Int? = null
    ): LimitSchedule? = schedules.firstOrNull {
        it.sanitized().isActiveAt(minuteOfDay, dayOfWeek)
    }

    private const val SCHEDULES_HEADER = "LS250v1"

    fun encodeSchedules(schedules: List<LimitSchedule>): String =
        (listOf(SCHEDULES_HEADER) + schedules.map { s0 ->
            val s = s0.sanitized()
            listOf(
                s.id.toString(), encodeField(s.name),
                s.startMinute.toString(), s.endMinute.toString(),
                s.daysMask.toString(), s.limitPct.toString(),
                s.rechargePct?.toString() ?: "",
                if (s.enabled) "1" else "0"
            ).joinToString("|")
        }).joinToString("\n")

    /** Líneas rotas se descartan; nunca se inventa un horario. */
    fun decodeSchedules(text: String?): List<LimitSchedule> {
        if (text.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<Long>()
        return text.lineSequence().mapNotNull { line ->
            val t = line.trim()
            if (t.isEmpty() || t == SCHEDULES_HEADER) return@mapNotNull null
            val parts = t.split("|")
            if (parts.size != 8) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            LimitSchedule(
                id = id,
                name = decodeField(parts[1]),
                startMinute = parts[2].toIntOrNull() ?: return@mapNotNull null,
                endMinute = parts[3].toIntOrNull() ?: return@mapNotNull null,
                daysMask = parts[4].toIntOrNull() ?: 0,
                limitPct = parts[5].toIntOrNull() ?: return@mapNotNull null,
                rechargePct = parts[6].toIntOrNull(),
                enabled = parts[7] != "0"
            ).sanitized()
        }.toList()
    }

    // ---- Precedencia completa del límite ----

    enum class LimitSource(val label: String) {
        VIAJE("Perfil viaje (roaming)"),
        WIFI("Wi-Fi conocido"),
        CINE("Modo cine"),
        LENTA_NOCHE("Carga lenta nocturna"),
        HORARIO_MULTIPLE("Horario múltiple"),
        BASE("Horario noche/día, cargador o manual"),
        NINGUNO("Sin límite")
    }

    data class LimitDecision(
        val limitPct: Int?,
        val source: LimitSource,
        /** Horario múltiple que manda, si la fuente es esa. */
        val schedule: LimitSchedule? = null
    )

    /**
     * Resuelve el límite vigente con la precedencia declarada. Cada
     * capa llega ya calculada (null = esa capa no aplica ahora):
     * [slowNightLimitPct] es el tope de carga lenta ya combinado con
     * la base (min(base,80)) y solo existe si hay base, igual que en
     * 2.4.0; [baseLimitPct] es [Calc.effectiveLimitPct] (carga
     * completa a tu hora, cargador, horario noche/día, manual).
     * El horario múltiple solo manda si el límite general o él mismo
     * están activados por el llamador: aquí [multiSchedule] ya viene
     * filtrado a activo y habilitado.
     */
    fun resolveLimit(
        travelLimitPct: Int?,
        wifiLimitPct: Int?,
        cinemaLimitPct: Int?,
        slowNightLimitPct: Int?,
        multiSchedule: LimitSchedule?,
        baseLimitPct: Int?
    ): LimitDecision = when {
        // 2.7.5: viaje = sin límite de Baterion (cargar completo),
        // no «Máxima 100» escrita en Samsung. La fuente VIAJE
        // suprime el resto de límites mientras dure el roaming.
        travelLimitPct != null ->
            LimitDecision(null, LimitSource.VIAJE)
        wifiLimitPct != null ->
            LimitDecision(wifiLimitPct.coerceIn(40, 100), LimitSource.WIFI)
        cinemaLimitPct != null ->
            LimitDecision(cinemaLimitPct.coerceIn(40, 100), LimitSource.CINE)
        slowNightLimitPct != null -> LimitDecision(
            slowNightLimitPct.coerceIn(40, 100), LimitSource.LENTA_NOCHE
        )
        multiSchedule != null -> LimitDecision(
            multiSchedule.sanitized().limitPct,
            LimitSource.HORARIO_MULTIPLE, multiSchedule.sanitized()
        )
        baseLimitPct != null ->
            LimitDecision(baseLimitPct.coerceIn(40, 100), LimitSource.BASE)
        else -> LimitDecision(null, LimitSource.NINGUNO)
    }

    // ---- Interruptor maestro ----

    enum class MasterAction {
        RESTAURAR_HZ, RESTAURAR_DOZE, RESTAURAR_EXTRAS,
        RESTAURAR_RADIOS, RESTAURAR_LIMITE, SALIR_ULTRA,
        RESTAURAR_BARRA_BATERIA, REAPLICAR_GUARDADO
    }

    /** Qué hay aplicado ahora mismo según los registros de originales. */
    data class AppliedMods(
        val hzOriginalSaved: Boolean = false,
        val dozeApplied: Boolean = false,
        val extrasOriginals: Int = 0,
        val radiosOffSaved: Boolean = false,
        val limitAppliedByMods: Boolean = false,
        val ultraActive: Boolean = false,
        /** Original de «Batería en la barra» guardado (2.6.1). */
        val statusBarOriginalSaved: Boolean = false
    )

    /**
     * Plan del interruptor maestro. Apagar: restaurar todo lo que
     * conste aplicado (Hz, doze/pantalla apagada, extras, radios,
     * límite puesto por perfiles/ultra y salir del ultra ahorro).
     * Encender/recargar: reaplicar lo guardado en la configuración.
     * Lo que no consta aplicado no se toca: no se inventa un original.
     */
    fun masterPlan(masterOn: Boolean, applied: AppliedMods): List<MasterAction> {
        if (masterOn) return listOf(MasterAction.REAPLICAR_GUARDADO)
        val actions = mutableListOf<MasterAction>()
        if (applied.ultraActive) actions += MasterAction.SALIR_ULTRA
        if (applied.hzOriginalSaved) actions += MasterAction.RESTAURAR_HZ
        if (applied.dozeApplied) actions += MasterAction.RESTAURAR_DOZE
        if (applied.extrasOriginals > 0) actions += MasterAction.RESTAURAR_EXTRAS
        if (applied.radiosOffSaved) actions += MasterAction.RESTAURAR_RADIOS
        if (applied.limitAppliedByMods) actions += MasterAction.RESTAURAR_LIMITE
        if (applied.statusBarOriginalSaved) {
            actions += MasterAction.RESTAURAR_BARRA_BATERIA
        }
        return actions
    }

    // ---- Reactivar límite y aviso al cargar ----

    /**
     * Al desconectar: si el límite estaba desactivado temporalmente
     * y el usuario pidió reactivarlo al desconectar, vuelve solo.
     */
    fun shouldReactivateLimitOnUnplug(
        reactivateOnUnplug: Boolean,
        limitTempDisabled: Boolean,
        justUnplugged: Boolean
    ): Boolean = reactivateOnUnplug && limitTempDisabled && justUnplugged

    /** Aviso «empezó a cargar»: solo al enchufar y si está activado. */
    fun shouldNotifyChargeStart(
        notifyOn: Boolean,
        justPluggedIn: Boolean
    ): Boolean = notifyOn && justPluggedIn

    // ---- Ayudas de serialización (percent-encoding de nombres) ----

    private fun encodeField(text: String): String {
        val sb = StringBuilder()
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
                ch == '-' || ch == '_' || ch == '.'
            ) {
                sb.append(ch)
            } else {
                sb.append('%').append("%02X".format(c))
            }
        }
        return sb.toString()
    }

    private fun decodeField(text: String): String {
        if (text.isEmpty()) return ""
        val bytes = mutableListOf<Byte>()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '%' && i + 2 < text.length) {
                val hex = text.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.add(hex.toByte())
                    i += 3
                    continue
                }
            }
            for (b in ch.toString().toByteArray(Charsets.UTF_8)) bytes.add(b)
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}
