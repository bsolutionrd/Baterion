package com.baterion.app.domain

import kotlin.math.roundToInt

/**
 * Lógica pura del bloque D de la 2.5.0: perfiles completos
 * (Casa/Trabajo/Juego/Viaje), perfil por hora y por app, planes de
 * radio (datos/5G/Wi-Fi/Bluetooth/NFC al dormir o con pantalla
 * apagada), modo ultra ahorro propio, brillo por temperatura, aviso
 * de app gastando datos de noche e historial de Hz.
 *
 * Sin Android: solo números, texto y planes. Quien integra ejecuta
 * cada acción con lo que ya existe (HzControl para Hz, ChargeLimit
 * para el límite, RadioControl para radios, ContentResolver para
 * sincronización, Settings.System para brillo) y confirma por
 * lectura de vuelta. Aquí nada se afirma como aplicado: se devuelve
 * el plan y las notas honestas de cada paso.
 *
 * Implementación propia a partir de mecanismos públicos de
 * Android/Samsung; sin diseño, textos ni código de terceros.
 *
 * Convenciones de serialización: todo se guarda como String en
 * DataStore (una clave por cosa). Los campos nullable se codifican
 * vacíos = «no tocar / desconocido», nunca un valor inventado.
 */
object Profiles250 {

    // ================================================================
    // 1. Perfiles completos editables
    // ================================================================

    enum class ProfileId(val label: String) {
        CASA("Casa"), TRABAJO("Trabajo"), JUEGO("Juego"), VIAJE("Viaje")
    }

    /** Qué hacer con los datos móviles al aplicar el perfil. */
    enum class DataMode(val label: String) {
        NO_TOCAR("No tocar datos"),
        ACTIVADOS("Datos activados"),
        DESACTIVADOS("Datos desactivados"),
        SOLO_4G("Datos sin 5G (solo 4G)")
    }

    /**
     * Perfil completo editable.
     *
     * - [hzMode]/[hzRange]: objetivo de Hz (siempre se aplica; el
     *   integrador lo ajusta a los Hz reales del panel con
     *   [Hz250.snapToSupported] vía [planApply]).
     * - [chargeLimitPct]: null = no tocar el límite; 0 = quitar el
     *   límite (cargar al 100 %); 40..100 = límite elegido.
     *   [rechargePct] solo tiene sentido con límite 40..100.
     * - [dozeEnabled]: null = no tocar; true = Doze activado;
     *   false = Doze desactivado (gasta más en reposo, la UI debe
     *   decirlo).
     * - [brightnessPct]: null = no tocar; 1..100 = brillo fijo en
     *   ese porcentaje (implica salir del brillo automático).
     * - [syncEnabled]: null = no tocar; false = sincronización
     *   automática fuera (las notificaciones pueden llegar tarde).
     * - [dataMode]: ver [DataMode].
     */
    data class FullProfile(
        val id: ProfileId,
        val name: String,
        val hzMode: Hz250.HzMode,
        val hzRange: Hz250.HzRange,
        val chargeLimitPct: Int? = null,
        val rechargePct: Int? = null,
        val dozeEnabled: Boolean? = null,
        val brightnessPct: Int? = null,
        val syncEnabled: Boolean? = null,
        val dataMode: DataMode = DataMode.NO_TOCAR
    ) {
        /** Valores saneados; el nombre vacío vuelve a la etiqueta. */
        fun sanitized(): FullProfile {
            val limit = when {
                chargeLimitPct == null -> null
                chargeLimitPct == 0 -> 0
                else -> chargeLimitPct.coerceIn(40, 100)
            }
            return copy(
                name = name.trim().take(40).ifBlank { id.label },
                hzRange = hzRange.sanitized(),
                chargeLimitPct = limit,
                rechargePct = if (limit != null && limit > 0) {
                    rechargePct?.coerceIn(40, limit)
                } else null,
                brightnessPct = brightnessPct?.coerceIn(1, 100)
            )
        }
    }

    /** Defaults sensatos; el usuario los edita y se guardan encima. */
    fun defaultProfiles(): List<FullProfile> = listOf(
        FullProfile(
            id = ProfileId.CASA, name = "Casa",
            hzMode = Hz250.HzMode.ADAPTABLE, hzRange = Hz250.HzRange(10, 120),
            chargeLimitPct = 85, rechargePct = 80,
            dozeEnabled = true, brightnessPct = 45,
            syncEnabled = true, dataMode = DataMode.NO_TOCAR
        ),
        FullProfile(
            id = ProfileId.TRABAJO, name = "Trabajo",
            hzMode = Hz250.HzMode.ADAPTABLE, hzRange = Hz250.HzRange(10, 60),
            chargeLimitPct = 90, rechargePct = 85,
            dozeEnabled = true, brightnessPct = 40,
            syncEnabled = true, dataMode = DataMode.ACTIVADOS
        ),
        FullProfile(
            id = ProfileId.JUEGO, name = "Juego",
            hzMode = Hz250.HzMode.ALTO, hzRange = Hz250.HzRange(60, 120),
            chargeLimitPct = 0,
            dozeEnabled = false, brightnessPct = 80,
            syncEnabled = false, dataMode = DataMode.ACTIVADOS
        ),
        FullProfile(
            id = ProfileId.VIAJE, name = "Viaje",
            hzMode = Hz250.HzMode.ESTANDAR, hzRange = Hz250.HzRange(10, 60),
            chargeLimitPct = 0,
            dozeEnabled = true, brightnessPct = 35,
            syncEnabled = false, dataMode = DataMode.SOLO_4G
        )
    )

    fun defaultProfile(id: ProfileId): FullProfile =
        defaultProfiles().first { it.id == id }

    // ---- Serialización de perfiles (String para DataStore) ----

    private const val PROFILES_HEADER = "P250v1"

    /**
     * Codifica la lista completa. El nombre va percent-codificado
     * para que cualquier texto del usuario sobreviva al guardado.
     */
    fun encodeProfiles(profiles: List<FullProfile>): String =
        (listOf(PROFILES_HEADER) + profiles.map { p ->
            val s = p.sanitized()
            listOf(
                s.id.name, encodeField(s.name), s.hzMode.code.toString(),
                s.hzRange.minHz.toString(), s.hzRange.maxHz.toString(),
                s.chargeLimitPct?.toString() ?: "",
                s.rechargePct?.toString() ?: "",
                encodeBool(s.dozeEnabled),
                s.brightnessPct?.toString() ?: "",
                encodeBool(s.syncEnabled), s.dataMode.name
            ).joinToString("|")
        }).joinToString("\n")

    /**
     * Lee lo codificado por [encodeProfiles]. Siempre devuelve los
     * cuatro perfiles en orden de [ProfileId]: lo guardado manda y
     * lo que falte o esté roto cae al default, sin inventar nada.
     */
    fun decodeProfiles(text: String?): List<FullProfile> {
        val byId = defaultProfiles().associateBy { it.id }.toMutableMap()
        if (!text.isNullOrBlank()) {
            for (line in text.lineSequence()) {
                val t = line.trim()
                if (t.isEmpty() || t == PROFILES_HEADER) continue
                val parts = t.split("|")
                if (parts.size != 11) continue
                val id = ProfileId.entries.firstOrNull { it.name == parts[0] }
                    ?: continue
                val fallback = byId.getValue(id)
                byId[id] = FullProfile(
                    id = id,
                    name = decodeField(parts[1]).ifBlank { fallback.name },
                    hzMode = Hz250.HzMode.fromCode(parts[2].toIntOrNull())
                        ?: fallback.hzMode,
                    hzRange = Hz250.HzRange(
                        parts[3].toIntOrNull() ?: fallback.hzRange.minHz,
                        parts[4].toIntOrNull() ?: fallback.hzRange.maxHz
                    ),
                    chargeLimitPct = parts[5].toIntOrNull(),
                    rechargePct = parts[6].toIntOrNull(),
                    dozeEnabled = decodeBool(parts[7]),
                    brightnessPct = parts[8].toIntOrNull(),
                    syncEnabled = decodeBool(parts[9]),
                    dataMode = DataMode.entries.firstOrNull { it.name == parts[10] }
                        ?: DataMode.NO_TOCAR
                ).sanitized()
            }
        }
        return ProfileId.entries.map { byId.getValue(it) }
    }

    // ---- Plan de acciones de un toque ----

    enum class ProfileActionType {
        HZ, BRILLO, SYNC, DATOS, DOZE, LIMITE_CARGA,
        QUITAR_LIMITE_CARGA, RESOLUCION
    }

    /**
     * Una acción concreta del plan. Solo el campo que toca el tipo
     * viene relleno; [description] es texto listo para la UI y
     * [note] la advertencia honesta de ese paso, si la hay.
     */
    data class ProfileAction(
        val type: ProfileActionType,
        val description: String,
        val hzTarget: Hz250.HzTarget? = null,
        val intValue: Int? = null,
        /** Valor secundario: nivel de recarga en LIMITE_CARGA. */
        val secondaryIntValue: Int? = null,
        val boolValue: Boolean? = null,
        val dataMode: DataMode? = null,
        /** Texto libre: etiqueta de resolución en RESOLUCION. */
        val stringValue: String? = null,
        val note: String? = null
    )

    /**
     * Plan para aplicar [profile] de un toque, en orden seguro:
     * Hz, brillo, sincronización, datos, Doze y límite de carga al
     * final (es el paso que más puede fallar por permiso). Solo
     * incluye lo que el perfil pide tocar. [supportedHz] son los Hz
     * reales del panel si el llamador los leyó; sin lista, el rango
     * va saneado y el sistema acepta o rechaza.
     */
    fun planApply(
        profile: FullProfile,
        supportedHz: List<Int> = emptyList()
    ): List<ProfileAction> {
        val p = profile.sanitized()
        val actions = mutableListOf<ProfileAction>()
        val target = Hz250.HzTarget(
            p.hzMode, Hz250.snapToSupported(p.hzRange, supportedHz)
        )
        actions += ProfileAction(
            type = ProfileActionType.HZ,
            description = "Pantalla: ${target.mode.label} · ${target.range}",
            hzTarget = target
        )
        p.brightnessPct?.let { pct ->
            actions += ProfileAction(
                type = ProfileActionType.BRILLO,
                description = "Brillo fijo al $pct %",
                intValue = pct,
                note = "Sale del brillo automático hasta que lo reactives."
            )
        }
        p.syncEnabled?.let { on ->
            actions += ProfileAction(
                type = ProfileActionType.SYNC,
                description = if (on) "Sincronización automática activada"
                else "Sincronización automática desactivada",
                boolValue = on,
                note = if (on) null
                else "Correo y copias pueden llegar tarde hasta reactivarla."
            )
        }
        if (p.dataMode != DataMode.NO_TOCAR) {
            actions += ProfileAction(
                type = ProfileActionType.DATOS,
                description = p.dataMode.label,
                dataMode = p.dataMode,
                note = when (p.dataMode) {
                    DataMode.SOLO_4G ->
                        "Limitar el 5G depende del teléfono y de la SIM " +
                            "de datos; se confirma por lectura o se dice " +
                            "que no se pudo confirmar."
                    DataMode.DESACTIVADOS ->
                        "Sin datos móviles hasta que los reactives; el " +
                            "Wi-Fi no se toca."
                    else -> null
                }
            )
        }
        p.dozeEnabled?.let { on ->
            actions += ProfileAction(
                type = ProfileActionType.DOZE,
                description = if (on) "Doze activado (ahorro en reposo)"
                else "Doze desactivado",
                boolValue = on,
                note = if (on) null
                else "Sin Doze el teléfono gasta más en reposo."
            )
        }
        when {
            p.chargeLimitPct == 0 -> actions += ProfileAction(
                type = ProfileActionType.QUITAR_LIMITE_CARGA,
                description = "Quitar el límite de carga (hasta el 100 %)",
                note = "Cargar siempre al 100 % desgasta más la batería."
            )
            p.chargeLimitPct != null -> actions += ProfileAction(
                type = ProfileActionType.LIMITE_CARGA,
                description = "Límite de carga al ${p.chargeLimitPct} %" +
                    (p.rechargePct?.let { ", recarga desde el $it %" } ?: ""),
                intValue = p.chargeLimitPct,
                secondaryIntValue = p.rechargePct
            )
        }
        return actions
    }

    // ================================================================
    // 2. Perfil por hora y por app (app > hora > manual)
    // ================================================================

    /**
     * Ventana horaria de un perfil. Minutos del día 0..1439, fin
     * exclusivo. Si [startMinute] > [endMinute] la ventana cruza la
     * medianoche. [startMinute] == [endMinute] = ventana vacía
     * (nunca activa), para no encender un perfil todo el día por
     * accidente. [daysMask]: bit (día-1) con día 1=lunes..7=domingo
     * (como java.time.DayOfWeek); 0 = todos los días. En ventanas
     * que cruzan medianoche, la parte de madrugada pertenece al día
     * en que empezó la ventana.
     */
    data class ProfileWindow(
        val profileId: ProfileId,
        val startMinute: Int,
        val endMinute: Int,
        val daysMask: Int = 0
    ) {
        fun sanitized(): ProfileWindow = copy(
            startMinute = startMinute.coerceIn(0, 1439),
            endMinute = endMinute.coerceIn(0, 1439),
            daysMask = daysMask and 0x7F
        )

        /** ¿Activa en ese minuto/día? Día null = no filtrar por día. */
        fun isActiveAt(minuteOfDay: Int, dayOfWeek: Int? = null): Boolean =
            windowActive(
                startMinute, endMinute, daysMask, minuteOfDay, dayOfWeek
            )
    }

    /** Regla: al abrir esta app, este perfil manda. */
    data class AppProfileRule(
        val packageName: String,
        val profileId: ProfileId
    ) {
        val isValid: Boolean
            get() = packageName.isNotBlank() &&
                packageName.none { it.isWhitespace() || it == '|' || it == '\n' }
    }

    enum class ProfileSource { APP, HORA, MANUAL, NINGUNO }

    data class ResolvedProfile(
        val profileId: ProfileId?,
        val source: ProfileSource
    )

    /**
     * Precedencia pura y testeable: app en primer plano > ventana
     * horaria > elección manual. Si varias ventanas coinciden gana
     * la primera de la lista (el orden lo decide el usuario en la
     * UI). Sin ninguna regla y sin manual: NINGUNO, no se toca nada.
     */
    fun resolveProfile(
        manualProfileId: ProfileId?,
        minuteOfDay: Int,
        dayOfWeek: Int? = null,
        windows: List<ProfileWindow> = emptyList(),
        foregroundPackage: String? = null,
        appRules: List<AppProfileRule> = emptyList()
    ): ResolvedProfile {
        val appRule = foregroundPackage?.let { pkg ->
            appRules.firstOrNull { it.packageName == pkg && it.isValid }
        }
        if (appRule != null) {
            return ResolvedProfile(appRule.profileId, ProfileSource.APP)
        }
        val window = windows.firstOrNull {
            it.sanitized().isActiveAt(minuteOfDay, dayOfWeek)
        }
        if (window != null) {
            return ResolvedProfile(window.profileId, ProfileSource.HORA)
        }
        return if (manualProfileId != null) {
            ResolvedProfile(manualProfileId, ProfileSource.MANUAL)
        } else {
            ResolvedProfile(null, ProfileSource.NINGUNO)
        }
    }

    /** Igual que [resolveProfile] pero devuelve el perfil completo. */
    fun resolveFullProfile(
        profiles: List<FullProfile>,
        manualProfileId: ProfileId?,
        minuteOfDay: Int,
        dayOfWeek: Int? = null,
        windows: List<ProfileWindow> = emptyList(),
        foregroundPackage: String? = null,
        appRules: List<AppProfileRule> = emptyList()
    ): Pair<FullProfile?, ProfileSource> {
        val resolved = resolveProfile(
            manualProfileId, minuteOfDay, dayOfWeek,
            windows, foregroundPackage, appRules
        )
        val profile = resolved.profileId?.let { id ->
            profiles.firstOrNull { it.id == id }?.sanitized()
                ?: defaultProfile(id)
        }
        return profile to resolved.source
    }

    fun encodeWindows(windows: List<ProfileWindow>): String =
        windows.joinToString("\n") { w ->
            val s = w.sanitized()
            "${s.profileId.name}|${s.startMinute}|${s.endMinute}|${s.daysMask}"
        }

    fun decodeWindows(text: String?): List<ProfileWindow> {
        if (text.isNullOrBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val parts = line.trim().split("|")
            if (parts.size != 4) return@mapNotNull null
            val id = ProfileId.entries.firstOrNull { it.name == parts[0] }
                ?: return@mapNotNull null
            val start = parts[1].toIntOrNull() ?: return@mapNotNull null
            val end = parts[2].toIntOrNull() ?: return@mapNotNull null
            ProfileWindow(id, start, end, parts[3].toIntOrNull() ?: 0)
                .sanitized()
        }.toList()
    }

    fun encodeAppRules(rules: List<AppProfileRule>): String =
        rules.filter { it.isValid }
            .joinToString("\n") { "${it.packageName}|${it.profileId.name}" }

    fun decodeAppRules(text: String?): List<AppProfileRule> {
        if (text.isNullOrBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val parts = line.trim().split("|")
            if (parts.size != 2) return@mapNotNull null
            val id = ProfileId.entries.firstOrNull { it.name == parts[1] }
                ?: return@mapNotNull null
            AppProfileRule(parts[0], id).takeIf { it.isValid }
        }.distinctBy { it.packageName }.toList()
    }

    /** Minuto del día desde hora/minuto, saneado. */
    fun minuteOfDay(hour: Int, minute: Int): Int =
        hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)

    /** "23:05" para la UI. */
    fun formatMinute(minuteOfDay: Int): String {
        val m = ((minuteOfDay % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    /**
     * Núcleo de ventana horaria compartido por perfiles, radio al
     * dormir y aviso nocturno. Ver [ProfileWindow] para las reglas.
     */
    fun windowActive(
        startMinute: Int,
        endMinute: Int,
        daysMask: Int,
        minuteOfDay: Int,
        dayOfWeek: Int? = null
    ): Boolean {
        val start = startMinute.coerceIn(0, 1439)
        val end = endMinute.coerceIn(0, 1439)
        if (start == end) return false
        val minute = ((minuteOfDay % 1440) + 1440) % 1440
        fun dayOk(day: Int?): Boolean {
            val mask = daysMask and 0x7F
            if (mask == 0 || day == null) return true
            return mask and (1 shl (day.coerceIn(1, 7) - 1)) != 0
        }
        return if (start < end) {
            minute in start until end && dayOk(dayOfWeek)
        } else {
            when {
                minute >= start -> dayOk(dayOfWeek)
                minute < end -> dayOk(dayOfWeek?.let { if (it == 1) 7 else it - 1 })
                else -> false
            }
        }
    }

    // ================================================================
    // 3 y 4. Radios: planes de apagar/restaurar (ejecuta RadioControl)
    // ================================================================

    enum class RadioKind(val label: String) {
        DATOS("Datos móviles"),
        CINCO_G("5G"),
        WIFI("Wi-Fi"),
        BLUETOOTH("Bluetooth"),
        NFC("NFC")
    }

    /**
     * Foto del estado de las radios. Null = no se pudo leer (sin
     * permiso, sin hardware o el sistema no lo expone): lo que no
     * se conoce no se toca al apagar y no se promete al restaurar.
     * [fiveGAllowed] null es lo normal sin Shizuku: Android no deja
     * leer los tipos de red permitidos a una app normal.
     * [allowedNetworkMask]/[preferredNetworkMode] guardan el valor
     * previo exacto para restaurar el 5G tal cual estaba.
     */
    data class RadioState(
        val dataEnabled: Boolean? = null,
        val wifiEnabled: Boolean? = null,
        val bluetoothEnabled: Boolean? = null,
        val nfcEnabled: Boolean? = null,
        val fiveGAllowed: Boolean? = null,
        val allowedNetworkMask: Int? = null,
        val preferredNetworkMode: Int? = null
    ) {
        fun valueFor(kind: RadioKind): Boolean? = when (kind) {
            RadioKind.DATOS -> dataEnabled
            RadioKind.CINCO_G -> fiveGAllowed
            RadioKind.WIFI -> wifiEnabled
            RadioKind.BLUETOOTH -> bluetoothEnabled
            RadioKind.NFC -> nfcEnabled
        }

        fun withValue(kind: RadioKind, value: Boolean?): RadioState =
            when (kind) {
                RadioKind.DATOS -> copy(dataEnabled = value)
                RadioKind.CINCO_G -> copy(fiveGAllowed = value)
                RadioKind.WIFI -> copy(wifiEnabled = value)
                RadioKind.BLUETOOTH -> copy(bluetoothEnabled = value)
                RadioKind.NFC -> copy(nfcEnabled = value)
            }

        val isEmpty: Boolean
            get() = dataEnabled == null && wifiEnabled == null &&
                bluetoothEnabled == null && nfcEnabled == null &&
                fiveGAllowed == null && allowedNetworkMask == null &&
                preferredNetworkMode == null
    }

    fun encodeRadioState(state: RadioState): String = listOf(
        "RS1", encodeBool(state.dataEnabled), encodeBool(state.wifiEnabled),
        encodeBool(state.bluetoothEnabled), encodeBool(state.nfcEnabled),
        encodeBool(state.fiveGAllowed),
        state.allowedNetworkMask?.toString() ?: "",
        state.preferredNetworkMode?.toString() ?: ""
    ).joinToString("|")

    fun decodeRadioState(text: String?): RadioState? {
        if (text.isNullOrBlank()) return null
        val parts = text.trim().split("|")
        if (parts.size != 8 || parts[0] != "RS1") return null
        return RadioState(
            dataEnabled = decodeBool(parts[1]),
            wifiEnabled = decodeBool(parts[2]),
            bluetoothEnabled = decodeBool(parts[3]),
            nfcEnabled = decodeBool(parts[4]),
            fiveGAllowed = decodeBool(parts[5]),
            allowedNetworkMask = parts[6].toIntOrNull(),
            preferredNetworkMode = parts[7].toIntOrNull()
        )
    }

    /**
     * Una acción de radio. En [RadioKind.CINCO_G], turnOn=false
     * significa «limitar a 4G» y turnOn=true «volver a permitir
     * 5G»; no apaga los datos.
     */
    data class RadioAction(
        val kind: RadioKind,
        val turnOn: Boolean,
        val description: String
    )

    /**
     * Plan de radios + lo que se saltó por no poder leerse +
     * [previousToSave]: el estado previo SOLO de lo que el plan va
     * a cambiar, para guardarlo en DataStore y restaurar después.
     * El integrador debe recortarlo a lo que de verdad se confirmó
     * (RadioControl ya lo hace) antes de guardarlo.
     */
    data class RadioPlan(
        val actions: List<RadioAction> = emptyList(),
        val skippedUnknown: List<RadioKind> = emptyList(),
        val previousToSave: RadioState = RadioState()
    ) {
        val isEmpty: Boolean get() = actions.isEmpty()
    }

    /**
     * Apagar [kinds] que estén encendidos. Lo ya apagado no se
     * toca; lo que no se pudo leer se salta y se declara en
     * [RadioPlan.skippedUnknown] (no se apaga a ciegas).
     */
    fun planTurnOff(kinds: Set<RadioKind>, current: RadioState): RadioPlan {
        val actions = mutableListOf<RadioAction>()
        val skipped = mutableListOf<RadioKind>()
        var previous = RadioState()
        for (kind in RadioKind.entries) {
            if (kind !in kinds) continue
            when (current.valueFor(kind)) {
                true -> {
                    actions += RadioAction(
                        kind, turnOn = false,
                        description = if (kind == RadioKind.CINCO_G) {
                            "Limitar a 4G (sin 5G)"
                        } else {
                            "Apagar ${kind.label}"
                        }
                    )
                    previous = previous.withValue(kind, true)
                    if (kind == RadioKind.CINCO_G) {
                        previous = previous.copy(
                            allowedNetworkMask = current.allowedNetworkMask,
                            preferredNetworkMode = current.preferredNetworkMode
                        )
                    }
                }
                null -> skipped += kind
                false -> Unit // ya apagado: nada que hacer ni que guardar
            }
        }
        return RadioPlan(actions, skipped, previous)
    }

    /**
     * Restaurar lo que [previous] dice que estaba encendido y ahora
     * no lo está. Si el estado actual no se puede leer se intenta
     * igualmente encender: restaurar lo que el usuario tenía es la
     * dirección segura. Lo que no estaba encendido no se enciende.
     */
    fun planRestore(previous: RadioState, current: RadioState): RadioPlan {
        val actions = mutableListOf<RadioAction>()
        for (kind in RadioKind.entries) {
            if (previous.valueFor(kind) == true &&
                current.valueFor(kind) != true
            ) {
                actions += RadioAction(
                    kind, turnOn = true,
                    description = if (kind == RadioKind.CINCO_G) {
                        "Volver a permitir 5G"
                    } else {
                        "Encender ${kind.label}"
                    }
                )
            }
        }
        return RadioPlan(actions = actions, previousToSave = previous)
    }

    /** Acciones de radio que implica un [DataMode] de perfil. */
    fun radioActionsForDataMode(mode: DataMode): List<RadioAction> =
        when (mode) {
            DataMode.NO_TOCAR -> emptyList()
            DataMode.ACTIVADOS -> listOf(
                RadioAction(RadioKind.DATOS, true, "Encender datos móviles")
            )
            DataMode.DESACTIVADOS -> listOf(
                RadioAction(RadioKind.DATOS, false, "Apagar datos móviles")
            )
            DataMode.SOLO_4G -> listOf(
                RadioAction(RadioKind.DATOS, true, "Encender datos móviles"),
                RadioAction(RadioKind.CINCO_G, false, "Limitar a 4G (sin 5G)")
            )
        }

    // ---- 3. Datos/5G con pantalla apagada, restaurar al desbloquear ----

    enum class ScreenOffDataMode(val label: String) {
        APAGAR_DATOS("Apagar datos con pantalla apagada"),
        SOLO_4G("Sin 5G con pantalla apagada (solo 4G)")
    }

    data class ScreenOffDataConfig(
        val enabled: Boolean = false,
        val mode: ScreenOffDataMode = ScreenOffDataMode.APAGAR_DATOS,
        /** Cargando no se toca: el cargador ya está reponiendo. */
        val ignoreWhileCharging: Boolean = true,
        /** Espera antes de apagar, por si desbloquea enseguida. */
        val delaySeconds: Int = 0
    ) {
        fun sanitized(): ScreenOffDataConfig =
            copy(delaySeconds = delaySeconds.coerceIn(0, 3600))
    }

    /**
     * Plan al apagarse la pantalla. Null = la función no aplica
     * (apagada o cargando con [ScreenOffDataConfig.ignoreWhileCharging]);
     * plan vacío = ya estaba como se pide. El integrador guarda
     * [RadioPlan.previousToSave] recortado a lo confirmado y al
     * desbloquear llama a [planUnlock].
     */
    fun planScreenOff(
        config: ScreenOffDataConfig,
        current: RadioState,
        charging: Boolean
    ): RadioPlan? {
        val c = config.sanitized()
        if (!c.enabled) return null
        if (charging && c.ignoreWhileCharging) return null
        val kind = when (c.mode) {
            ScreenOffDataMode.APAGAR_DATOS -> RadioKind.DATOS
            ScreenOffDataMode.SOLO_4G -> RadioKind.CINCO_G
        }
        return planTurnOff(setOf(kind), current)
    }

    /** Plan al desbloquear: volver a como estaba antes de apagar. */
    fun planUnlock(previous: RadioState, current: RadioState): RadioPlan =
        planRestore(previous, current)

    fun encodeScreenOffConfig(config: ScreenOffDataConfig): String {
        val c = config.sanitized()
        return listOf(
            "SO1", encodeBool(c.enabled), c.mode.name,
            encodeBool(c.ignoreWhileCharging), c.delaySeconds.toString()
        ).joinToString("|")
    }

    fun decodeScreenOffConfig(text: String?): ScreenOffDataConfig {
        if (text.isNullOrBlank()) return ScreenOffDataConfig()
        val parts = text.trim().split("|")
        if (parts.size != 5 || parts[0] != "SO1") return ScreenOffDataConfig()
        return ScreenOffDataConfig(
            enabled = decodeBool(parts[1]) ?: false,
            mode = ScreenOffDataMode.entries.firstOrNull { it.name == parts[2] }
                ?: ScreenOffDataMode.APAGAR_DATOS,
            ignoreWhileCharging = decodeBool(parts[3]) ?: true,
            delaySeconds = parts[4].toIntOrNull() ?: 0
        ).sanitized()
    }

    // ---- 4. Wi-Fi/Bluetooth/NFC automáticos al dormir/despertar ----

    /**
     * Horario de dormir configurable. Por defecto Wi-Fi y
     * Bluetooth fuera de 23:00 a 07:00; NFC y datos son opt-in
     * porque apagarlos sorprende más (pagos, mensajes). Todo se
     * restaura a como estaba, no a «encendido» a secas.
     */
    data class RadioSleepConfig(
        val enabled: Boolean = false,
        val wifiOff: Boolean = true,
        val bluetoothOff: Boolean = true,
        val nfcOff: Boolean = false,
        val dataOff: Boolean = false,
        val startMinute: Int = 23 * 60,
        val endMinute: Int = 7 * 60,
        val daysMask: Int = 0
    ) {
        fun sanitized(): RadioSleepConfig = copy(
            startMinute = startMinute.coerceIn(0, 1439),
            endMinute = endMinute.coerceIn(0, 1439),
            daysMask = daysMask and 0x7F
        )

        fun kindsToTurnOff(): Set<RadioKind> = buildSet {
            if (wifiOff) add(RadioKind.WIFI)
            if (bluetoothOff) add(RadioKind.BLUETOOTH)
            if (nfcOff) add(RadioKind.NFC)
            if (dataOff) add(RadioKind.DATOS)
        }

        fun isSleepAt(minuteOfDay: Int, dayOfWeek: Int? = null): Boolean =
            sanitized().let {
                windowActive(
                    it.startMinute, it.endMinute, it.daysMask,
                    minuteOfDay, dayOfWeek
                )
            }
    }

    /**
     * Plan de dormir si toca dormir ahora; null si la función está
     * apagada o no es hora. Al despertar, [planRestore] con el
     * estado previo guardado.
     */
    fun planRadioSleep(
        config: RadioSleepConfig,
        current: RadioState,
        minuteOfDay: Int,
        dayOfWeek: Int? = null
    ): RadioPlan? {
        if (!config.enabled) return null
        if (!config.isSleepAt(minuteOfDay, dayOfWeek)) return null
        return planTurnOff(config.kindsToTurnOff(), current)
    }

    fun encodeRadioSleepConfig(config: RadioSleepConfig): String {
        val c = config.sanitized()
        return listOf(
            "SL1", encodeBool(c.enabled), encodeBool(c.wifiOff),
            encodeBool(c.bluetoothOff), encodeBool(c.nfcOff),
            encodeBool(c.dataOff), c.startMinute.toString(),
            c.endMinute.toString(), c.daysMask.toString()
        ).joinToString("|")
    }

    fun decodeRadioSleepConfig(text: String?): RadioSleepConfig {
        if (text.isNullOrBlank()) return RadioSleepConfig()
        val parts = text.trim().split("|")
        if (parts.size != 9 || parts[0] != "SL1") return RadioSleepConfig()
        val d = RadioSleepConfig()
        return RadioSleepConfig(
            enabled = decodeBool(parts[1]) ?: false,
            wifiOff = decodeBool(parts[2]) ?: d.wifiOff,
            bluetoothOff = decodeBool(parts[3]) ?: d.bluetoothOff,
            nfcOff = decodeBool(parts[4]) ?: d.nfcOff,
            dataOff = decodeBool(parts[5]) ?: d.dataOff,
            startMinute = parts[6].toIntOrNull() ?: d.startMinute,
            endMinute = parts[7].toIntOrNull() ?: d.endMinute,
            daysMask = parts[8].toIntOrNull() ?: 0
        ).sanitized()
    }

    // ================================================================
    // 5. Modo ultra ahorro propio (plan reversible)
    // ================================================================

    /**
     * Foto de lo que el ultra ahorro va a tocar, para poder volver.
     * Null = no se conocía: al restaurar ese campo no se inventa,
     * se avisa en [UltraSavingPlan.warnings].
     * [chargeLimitPct] con la misma semántica que en [FullProfile]
     * (0 = sin límite). [resolutionLabel] es texto libre del
     * integrador (p. ej. "1440x3120" o "WQHD+").
     */
    data class DeviceSnapshot(
        val hzModeCode: Int? = null,
        val hzMin: Int? = null,
        val hzMax: Int? = null,
        val brightnessPct: Int? = null,
        val syncEnabled: Boolean? = null,
        val chargeLimitPct: Int? = null,
        val rechargePct: Int? = null,
        val resolutionLabel: String? = null
    ) {
        fun encode(): String = listOf(
            "DS1", hzModeCode?.toString() ?: "", hzMin?.toString() ?: "",
            hzMax?.toString() ?: "", brightnessPct?.toString() ?: "",
            encodeBool(syncEnabled), chargeLimitPct?.toString() ?: "",
            rechargePct?.toString() ?: "",
            encodeField(resolutionLabel ?: "")
        ).joinToString("|")

        companion object {
            fun decode(text: String?): DeviceSnapshot? {
                if (text.isNullOrBlank()) return null
                val parts = text.trim().split("|")
                if (parts.size != 9 || parts[0] != "DS1") return null
                return DeviceSnapshot(
                    hzModeCode = parts[1].toIntOrNull(),
                    hzMin = parts[2].toIntOrNull(),
                    hzMax = parts[3].toIntOrNull(),
                    brightnessPct = parts[4].toIntOrNull(),
                    syncEnabled = decodeBool(parts[5]),
                    chargeLimitPct = parts[6].toIntOrNull(),
                    rechargePct = parts[7].toIntOrNull(),
                    resolutionLabel = decodeField(parts[8]).ifBlank { null }
                )
            }
        }
    }

    data class UltraSavingConfig(
        /** Tope de Hz del ultra ahorro. */
        val hzCap: Int = 60,
        val brightnessPct: Int = 25,
        /** Límite de carga bajo mientras dure el ultra ahorro. */
        val chargeLimitPct: Int = 70,
        val rechargePct: Int = 65,
        val syncOff: Boolean = true,
        /** Bajar la resolución a HD+. Ver advertencia en el plan. */
        val hdPlus: Boolean = true,
        val hdPlusLabel: String = "HD+"
    ) {
        fun sanitized(): UltraSavingConfig {
            val limit = chargeLimitPct.coerceIn(40, 100)
            return copy(
                hzCap = hzCap.coerceIn(Hz250.MIN_HZ, Hz250.MAX_HZ),
                brightnessPct = brightnessPct.coerceIn(1, 100),
                chargeLimitPct = limit,
                rechargePct = rechargePct.coerceIn(40, limit)
            )
        }
    }

    data class UltraSavingPlan(
        val apply: List<ProfileAction>,
        val restore: List<ProfileAction>,
        /** Lo que no se podrá restaurar solo o exige verificación. */
        val warnings: List<String>
    )

    /**
     * Ultra ahorro propio: Hz acotados a 60, resolución HD+,
     * sincronización fuera, brillo bajo y límite de carga bajo.
     * [previous] es la foto de antes de entrar; el plan de
     * restauración solo deshace lo que esa foto conoce.
     *
     * Honestidad HD+: cambiar la resolución en Android/Samsung no
     * es una API pública para apps; vía shell (`wm size`) puede
     * descuadrar apps y la densidad. La acción va en el plan con
     * su advertencia: si el integrador no la confirma en el
     * teléfono, debe omitirla y decirlo, no darla por hecha.
     */
    fun planUltra(
        previous: DeviceSnapshot,
        config: UltraSavingConfig = UltraSavingConfig(),
        supportedHz: List<Int> = emptyList()
    ): UltraSavingPlan {
        val c = config.sanitized()
        val apply = mutableListOf<ProfileAction>()
        val restore = mutableListOf<ProfileAction>()
        val warnings = mutableListOf<String>()

        val ultraTarget = Hz250.HzTarget(
            Hz250.HzMode.ADAPTABLE,
            Hz250.snapToSupported(Hz250.HzRange(10, c.hzCap), supportedHz)
        )
        apply += ProfileAction(
            type = ProfileActionType.HZ,
            description = "Pantalla acotada a ${c.hzCap} Hz " +
                "(${ultraTarget.range})",
            hzTarget = ultraTarget
        )
        val prevMode = Hz250.HzMode.fromCode(previous.hzModeCode)
        if (prevMode != null && previous.hzMin != null && previous.hzMax != null) {
            val prevTarget = Hz250.HzTarget(
                prevMode, Hz250.HzRange(previous.hzMin, previous.hzMax)
            )
            restore += ProfileAction(
                type = ProfileActionType.HZ,
                description = "Pantalla como estaba: " +
                    "${prevTarget.mode.label} · ${prevTarget.range}",
                hzTarget = prevTarget
            )
        } else {
            warnings += "No se conocían los Hz de antes: al salir del " +
                "ultra ahorro habrá que elegir perfil o rango a mano."
        }

        if (c.hdPlus) {
            apply += ProfileAction(
                type = ProfileActionType.RESOLUCION,
                description = "Resolución ${c.hdPlusLabel}",
                stringValue = c.hdPlusLabel,
                note = "Cambiar la resolución no es una función pública " +
                    "de Android: puede descuadrar apps. Si no se " +
                    "confirma en el teléfono, esta parte se omite."
            )
            if (previous.resolutionLabel != null) {
                restore += ProfileAction(
                    type = ProfileActionType.RESOLUCION,
                    description = "Resolución como estaba: " +
                        previous.resolutionLabel,
                    stringValue = previous.resolutionLabel
                )
            } else {
                restore += ProfileAction(
                    type = ProfileActionType.RESOLUCION,
                    description = "Resolución original del teléfono",
                    stringValue = "RESET",
                    note = "No se conocía la resolución previa: se " +
                        "vuelve a la original del sistema."
                )
            }
            warnings += "La parte HD+ exige verificarla en el teléfono " +
                "antes de darla por aplicada."
        }

        apply += ProfileAction(
            type = ProfileActionType.BRILLO,
            description = "Brillo fijo al ${c.brightnessPct} %",
            intValue = c.brightnessPct,
            note = "Sale del brillo automático hasta salir del ultra ahorro."
        )
        if (previous.brightnessPct != null) {
            restore += ProfileAction(
                type = ProfileActionType.BRILLO,
                description = "Brillo como estaba: ${previous.brightnessPct} %",
                intValue = previous.brightnessPct.coerceIn(1, 100)
            )
        } else {
            warnings += "No se conocía el brillo de antes: quedará al " +
                "${c.brightnessPct} % hasta ajustarlo a mano."
        }

        if (c.syncOff) {
            apply += ProfileAction(
                type = ProfileActionType.SYNC,
                description = "Sincronización automática desactivada",
                boolValue = false,
                note = "Correo y copias pueden llegar tarde."
            )
            if (previous.syncEnabled != null) {
                restore += ProfileAction(
                    type = ProfileActionType.SYNC,
                    description = if (previous.syncEnabled) {
                        "Sincronización automática como estaba: activada"
                    } else {
                        "Sincronización automática como estaba: desactivada"
                    },
                    boolValue = previous.syncEnabled
                )
            } else {
                warnings += "No se conocía la sincronización de antes: " +
                    "quedará desactivada hasta reactivarla a mano."
            }
        }

        apply += ProfileAction(
            type = ProfileActionType.LIMITE_CARGA,
            description = "Límite de carga bajo: ${c.chargeLimitPct} %, " +
                "recarga desde el ${c.rechargePct} %",
            intValue = c.chargeLimitPct,
            secondaryIntValue = c.rechargePct
        )
        when {
            previous.chargeLimitPct == 0 -> restore += ProfileAction(
                type = ProfileActionType.QUITAR_LIMITE_CARGA,
                description = "Quitar el límite de carga (como estaba)"
            )
            previous.chargeLimitPct != null -> restore += ProfileAction(
                type = ProfileActionType.LIMITE_CARGA,
                description = "Límite de carga como estaba: " +
                    "${previous.chargeLimitPct} %",
                intValue = previous.chargeLimitPct.coerceIn(40, 100),
                secondaryIntValue = previous.rechargePct
            )
            else -> warnings += "No se conocía el límite de carga de " +
                "antes: al salir quedará el del ultra ahorro " +
                "(${c.chargeLimitPct} %) hasta cambiarlo a mano."
        }

        return UltraSavingPlan(apply, restore, warnings)
    }

    fun encodeUltraConfig(config: UltraSavingConfig): String {
        val c = config.sanitized()
        return listOf(
            "UL1", c.hzCap.toString(), c.brightnessPct.toString(),
            c.chargeLimitPct.toString(), c.rechargePct.toString(),
            encodeBool(c.syncOff), encodeBool(c.hdPlus),
            encodeField(c.hdPlusLabel)
        ).joinToString("|")
    }

    fun decodeUltraConfig(text: String?): UltraSavingConfig {
        if (text.isNullOrBlank()) return UltraSavingConfig()
        val parts = text.trim().split("|")
        if (parts.size != 8 || parts[0] != "UL1") return UltraSavingConfig()
        val d = UltraSavingConfig()
        return UltraSavingConfig(
            hzCap = parts[1].toIntOrNull() ?: d.hzCap,
            brightnessPct = parts[2].toIntOrNull() ?: d.brightnessPct,
            chargeLimitPct = parts[3].toIntOrNull() ?: d.chargeLimitPct,
            rechargePct = parts[4].toIntOrNull() ?: d.rechargeLimitPct,
            syncOff = decodeBool(parts[5]) ?: d.syncOff,
            hdPlus = decodeBool(parts[6]) ?: d.hdPlus,
            hdPlusLabel = decodeField(parts[7]).ifBlank { d.hdPlusLabel }
        ).sanitized()
    }

    // ================================================================
    // 6. Brillo por temperatura, con histéresis
    // ================================================================

    enum class BrightnessLevel { NORMAL, REDUCIDO, CRITICO }

    data class BrightnessTempConfig(
        val enabled: Boolean = false,
        /** Desde aquí se baja el brillo (°C de batería). */
        val thresholdC: Double = 42.0,
        /** Desde aquí se baja más. */
        val criticalThresholdC: Double = 46.0,
        /** Solo se restaura al enfriar por debajo de umbral − esto. */
        val hysteresisC: Double = 3.0,
        val reducedPct: Int = 30,
        val criticalPct: Int = 20
    ) {
        fun sanitized(): BrightnessTempConfig {
            val reduced = reducedPct.coerceIn(1, 100)
            return copy(
                criticalThresholdC = maxOf(criticalThresholdC, thresholdC),
                hysteresisC = hysteresisC.coerceAtLeast(0.0),
                reducedPct = reduced,
                criticalPct = criticalPct.coerceIn(1, reduced)
            )
        }
    }

    data class BrightnessDecision(
        val level: BrightnessLevel,
        /** Brillo a poner (%), o null = no tocar en esta evaluación. */
        val targetPct: Int?,
        /** true si hay que escribir el brillo en el sistema. */
        val changed: Boolean,
        /**
         * Brillo que el llamador debe guardar como «de antes» tras
         * esta decisión (null = borrarlo, ya se restauró). Se
         * conserva al pasar de REDUCIDO a CRITICO.
         */
        val storedBeforePct: Int?
    )

    /**
     * Bajar al calentar, restaurar al enfriar, sin oscilar: baja
     * al llegar al umbral y solo restaura al caer por debajo de
     * umbral − histéresis (igual para el nivel crítico). Nunca
     * sube el brillo por calor: si ya estaba más bajo que el tope
     * reducido, se queda como está. Sin temperatura conocida no
     * se inventa nada: se mantiene el nivel. Al apagar la función
     * estando reducido, restaura el brillo de antes si se conoce.
     */
    fun evaluateBrightnessTemp(
        tempC: Double?,
        currentLevel: BrightnessLevel,
        currentBrightnessPct: Int?,
        beforePct: Int?,
        config: BrightnessTempConfig
    ): BrightnessDecision {
        val c = config.sanitized()
        if (!c.enabled) {
            return if (currentLevel != BrightnessLevel.NORMAL) {
                BrightnessDecision(
                    BrightnessLevel.NORMAL, beforePct,
                    changed = beforePct != null &&
                        beforePct != currentBrightnessPct,
                    storedBeforePct = null
                )
            } else {
                BrightnessDecision(
                    BrightnessLevel.NORMAL, null,
                    changed = false, storedBeforePct = null
                )
            }
        }
        if (tempC == null || tempC.isNaN()) {
            return BrightnessDecision(
                currentLevel, null, changed = false,
                storedBeforePct = beforePct
            )
        }
        val level = when (currentLevel) {
            BrightnessLevel.NORMAL -> when {
                tempC >= c.criticalThresholdC -> BrightnessLevel.CRITICO
                tempC >= c.thresholdC -> BrightnessLevel.REDUCIDO
                else -> BrightnessLevel.NORMAL
            }
            BrightnessLevel.REDUCIDO -> when {
                tempC >= c.criticalThresholdC -> BrightnessLevel.CRITICO
                tempC > c.thresholdC - c.hysteresisC -> BrightnessLevel.REDUCIDO
                else -> BrightnessLevel.NORMAL
            }
            BrightnessLevel.CRITICO -> when {
                tempC > c.criticalThresholdC - c.hysteresisC ->
                    BrightnessLevel.CRITICO
                tempC > c.thresholdC - c.hysteresisC ->
                    BrightnessLevel.REDUCIDO
                else -> BrightnessLevel.NORMAL
            }
        }
        if (level == currentLevel) {
            return BrightnessDecision(
                level, null, changed = false, storedBeforePct = beforePct
            )
        }
        return when (level) {
            BrightnessLevel.NORMAL -> BrightnessDecision(
                level, beforePct,
                changed = beforePct != null &&
                    beforePct != currentBrightnessPct,
                storedBeforePct = null
            )
            BrightnessLevel.REDUCIDO, BrightnessLevel.CRITICO -> {
                val cap = if (level == BrightnessLevel.CRITICO) {
                    c.criticalPct
                } else {
                    c.reducedPct
                }
                val target = currentBrightnessPct?.let { minOf(it, cap) } ?: cap
                BrightnessDecision(
                    level, target,
                    changed = target != currentBrightnessPct,
                    storedBeforePct = if (
                        currentLevel == BrightnessLevel.NORMAL
                    ) {
                        currentBrightnessPct ?: beforePct
                    } else {
                        beforePct
                    }
                )
            }
        }
    }

    fun encodeBrightnessTempConfig(config: BrightnessTempConfig): String {
        val c = config.sanitized()
        return listOf(
            "BT1", encodeBool(c.enabled), c.thresholdC.toString(),
            c.criticalThresholdC.toString(), c.hysteresisC.toString(),
            c.reducedPct.toString(), c.criticalPct.toString()
        ).joinToString("|")
    }

    fun decodeBrightnessTempConfig(text: String?): BrightnessTempConfig {
        if (text.isNullOrBlank()) return BrightnessTempConfig()
        val parts = text.trim().split("|")
        if (parts.size != 7 || parts[0] != "BT1") return BrightnessTempConfig()
        val d = BrightnessTempConfig()
        return BrightnessTempConfig(
            enabled = decodeBool(parts[1]) ?: false,
            thresholdC = parts[2].toDoubleOrNull() ?: d.thresholdC,
            criticalThresholdC = parts[3].toDoubleOrNull()
                ?: d.criticalThresholdC,
            hysteresisC = parts[4].toDoubleOrNull() ?: d.hysteresisC,
            reducedPct = parts[5].toIntOrNull() ?: d.reducedPct,
            criticalPct = parts[6].toIntOrNull() ?: d.criticalPct
        ).sanitized()
    }

    // ================================================================
    // 7. Aviso: app gastando datos de noche en segundo plano
    // ================================================================

    /**
     * Uso de datos de una app en la ventana que el llamador haya
     * medido (p. ej. NetworkStats de la noche). Si el sistema da
     * el desglose de segundo plano, se pasa en
     * [backgroundRxBytes]/[backgroundTxBytes] y el aviso es dato,
     * no estimación. Si solo hay total y tiempo en primer plano,
     * el aviso se marca como estimación: la UI debe etiquetarlo
     * así («estimación»), nunca como gasto medido en segundo plano.
     */
    data class AppDataUsage(
        val packageName: String,
        val label: String? = null,
        val totalRxBytes: Long = 0,
        val totalTxBytes: Long = 0,
        val backgroundRxBytes: Long? = null,
        val backgroundTxBytes: Long? = null,
        val foregroundMs: Long? = null
    ) {
        val totalBytes: Long
            get() = maxOf(0L, totalRxBytes) + maxOf(0L, totalTxBytes)

        /** Bytes en segundo plano si el sistema los desglosó. */
        val backgroundBytes: Long?
            get() = if (backgroundRxBytes != null || backgroundTxBytes != null) {
                maxOf(0L, backgroundRxBytes ?: 0L) +
                    maxOf(0L, backgroundTxBytes ?: 0L)
            } else {
                null
            }
    }

    data class NightDataConfig(
        val enabled: Boolean = false,
        val startMinute: Int = 0,
        val endMinute: Int = 6 * 60,
        val daysMask: Int = 0,
        /** Mínimo para avisar (5 MB por defecto). */
        val minBackgroundBytes: Long = 5_000_000L,
        /**
         * Sin desglose de fondo, solo se estima si la app apenas
         * estuvo en primer plano en la ventana (5 min por defecto).
         */
        val maxForegroundMs: Long = 5 * 60_000L,
        val excludePackages: Set<String> = emptySet()
    ) {
        fun sanitized(): NightDataConfig = copy(
            startMinute = startMinute.coerceIn(0, 1439),
            endMinute = endMinute.coerceIn(0, 1439),
            daysMask = daysMask and 0x7F,
            minBackgroundBytes = minBackgroundBytes.coerceAtLeast(0L),
            maxForegroundMs = maxForegroundMs.coerceAtLeast(0L)
        )

        fun isNightAt(minuteOfDay: Int, dayOfWeek: Int? = null): Boolean =
            sanitized().let {
                windowActive(
                    it.startMinute, it.endMinute, it.daysMask,
                    minuteOfDay, dayOfWeek
                )
            }
    }

    data class NightDataAlert(
        val packageName: String,
        val label: String?,
        val backgroundBytes: Long,
        /** true = inferido del total; la UI lo etiqueta estimación. */
        val estimated: Boolean,
        val message: String
    )

    /**
     * Avisos de la ventana nocturna, de mayor a menor gasto. Con
     * [checkWindow] true (por defecto) solo avisa si ahora es
     * noche según la config; si el llamador ya recogió los datos
     * de la noche pasada y evalúa por la mañana, pasa
     * checkWindow=false. Sin desglose de fondo y con la app mucho
     * rato en primer plano no se avisa: no se puede atribuir el
     * gasto al segundo plano y no se inventa.
     */
    fun evaluateNightData(
        usages: List<AppDataUsage>,
        minuteOfDay: Int?,
        dayOfWeek: Int? = null,
        config: NightDataConfig = NightDataConfig(enabled = true),
        checkWindow: Boolean = true
    ): List<NightDataAlert> {
        val c = config.sanitized()
        if (!c.enabled) return emptyList()
        if (checkWindow) {
            if (minuteOfDay == null) return emptyList()
            if (!c.isNightAt(minuteOfDay, dayOfWeek)) return emptyList()
        }
        return usages.mapNotNull { usage ->
            if (usage.packageName.isBlank() ||
                usage.packageName in c.excludePackages
            ) {
                return@mapNotNull null
            }
            val measured = usage.backgroundBytes
            val (bytes, estimated) = when {
                measured != null -> measured to false
                usage.foregroundMs != null &&
                    usage.foregroundMs <= c.maxForegroundMs ->
                    usage.totalBytes to true
                else -> return@mapNotNull null
            }
            if (bytes < c.minBackgroundBytes) return@mapNotNull null
            val name = usage.label?.takeIf { it.isNotBlank() }
                ?: usage.packageName
            val mb = formatMb(bytes)
            NightDataAlert(
                packageName = usage.packageName,
                label = usage.label,
                backgroundBytes = bytes,
                estimated = estimated,
                message = if (estimated) {
                    "$name gastó unos $mb de datos de noche casi sin " +
                        "abrirse (estimación a partir de su uso total, " +
                        "no una medición en segundo plano)."
                } else {
                    "$name gastó $mb de datos de noche en segundo " +
                        "plano, según el desglose del sistema."
                }
            )
        }.sortedByDescending { it.backgroundBytes }
    }

    /** "12,4 MB" / "340 KB" para mensajes. */
    fun formatMb(bytes: Long): String = when {
        bytes >= 1_000_000_000L ->
            "%.1f GB".format(bytes / 1_000_000_000.0).replace('.', ',')
        bytes >= 1_000_000L ->
            "%.1f MB".format(bytes / 1_000_000.0).replace('.', ',')
        bytes >= 1_000L -> "${bytes / 1_000} KB"
        else -> "$bytes B"
    }

    fun encodeNightDataConfig(config: NightDataConfig): String {
        val c = config.sanitized()
        return listOf(
            "ND1", encodeBool(c.enabled), c.startMinute.toString(),
            c.endMinute.toString(), c.daysMask.toString(),
            c.minBackgroundBytes.toString(), c.maxForegroundMs.toString(),
            c.excludePackages.filter { it.isNotBlank() }
                .joinToString(",") { encodeField(it) }
        ).joinToString("|")
    }

    fun decodeNightDataConfig(text: String?): NightDataConfig {
        if (text.isNullOrBlank()) return NightDataConfig()
        val parts = text.trim().split("|")
        if (parts.size != 8 || parts[0] != "ND1") return NightDataConfig()
        val d = NightDataConfig()
        return NightDataConfig(
            enabled = decodeBool(parts[1]) ?: false,
            startMinute = parts[2].toIntOrNull() ?: d.startMinute,
            endMinute = parts[3].toIntOrNull() ?: d.endMinute,
            daysMask = parts[4].toIntOrNull() ?: 0,
            minBackgroundBytes = parts[5].toLongOrNull()
                ?: d.minBackgroundBytes,
            maxForegroundMs = parts[6].toLongOrNull() ?: d.maxForegroundMs,
            excludePackages = parts[7].split(",")
                .map { decodeField(it) }
                .filter { it.isNotBlank() }.toSet()
        ).sanitized()
    }

    // ================================================================
    // 8. Historial de Hz: tiempo por banda y ahorro estimado
    // ================================================================

    /**
     * Bandas del historial. No son Hz exactos: 91+ cuenta como
     * banda 120, 31..90 como banda 60 y 1..30 como banda 10 (AOD
     * y reposo incluidos). La UI debe hablar de bandas/tiempo
     * aproximado, no de «estuviste a 120 Hz exactos».
     */
    enum class HzBand(val label: String, val representativeHz: Int) {
        BANDA_120("120 Hz", 120),
        BANDA_60("60 Hz", 60),
        BANDA_10("10 Hz", 10),
        OTRA("Otros Hz", 60)
    }

    fun bandForHz(hz: Int): HzBand = when {
        hz >= 91 -> HzBand.BANDA_120
        hz >= 31 -> HzBand.BANDA_60
        hz >= 1 -> HzBand.BANDA_10
        else -> HzBand.OTRA
    }

    /**
     * Acumulador serializable de tiempo por banda. El llamador
     * muestrea los Hz reales (monitor del Display) y suma la
     * duración de cada tramo con [add]; muestras imposibles
     * (Hz <= 0 o duración <= 0) se ignoran, no se rellenan.
     */
    data class HzHistory(
        val msAt120: Long = 0,
        val msAt60: Long = 0,
        val msAt10: Long = 0,
        val msOther: Long = 0,
        val sinceEpochMs: Long? = null
    ) {
        val totalMs: Long get() = msAt120 + msAt60 + msAt10 + msOther

        fun msFor(band: HzBand): Long = when (band) {
            HzBand.BANDA_120 -> msAt120
            HzBand.BANDA_60 -> msAt60
            HzBand.BANDA_10 -> msAt10
            HzBand.OTRA -> msOther
        }

        /** Porcentaje del tiempo en la banda (0 si no hay datos). */
        fun pctFor(band: HzBand): Double =
            if (totalMs <= 0) 0.0 else msFor(band) * 100.0 / totalMs

        fun add(hz: Int, durationMs: Long, nowEpochMs: Long? = null): HzHistory {
            if (hz <= 0 || durationMs <= 0) return this
            val since = sinceEpochMs ?: nowEpochMs
            return when (bandForHz(hz)) {
                HzBand.BANDA_120 -> copy(
                    msAt120 = msAt120 + durationMs, sinceEpochMs = since
                )
                HzBand.BANDA_60 -> copy(
                    msAt60 = msAt60 + durationMs, sinceEpochMs = since
                )
                HzBand.BANDA_10 -> copy(
                    msAt10 = msAt10 + durationMs, sinceEpochMs = since
                )
                HzBand.OTRA -> copy(
                    msOther = msOther + durationMs, sinceEpochMs = since
                )
            }
        }

        fun merge(other: HzHistory): HzHistory = HzHistory(
            msAt120 = msAt120 + other.msAt120,
            msAt60 = msAt60 + other.msAt60,
            msAt10 = msAt10 + other.msAt10,
            msOther = msOther + other.msOther,
            sinceEpochMs = listOfNotNull(sinceEpochMs, other.sinceEpochMs)
                .minOrNull()
        )

        fun encode(): String = listOf(
            "HZ1", msAt120.toString(), msAt60.toString(),
            msAt10.toString(), msOther.toString(),
            sinceEpochMs?.toString() ?: ""
        ).joinToString("|")

        companion object {
            fun decode(text: String?): HzHistory {
                if (text.isNullOrBlank()) return HzHistory()
                val parts = text.trim().split("|")
                if (parts.size != 6 || parts[0] != "HZ1") return HzHistory()
                return HzHistory(
                    msAt120 = (parts[1].toLongOrNull() ?: 0L).coerceAtLeast(0),
                    msAt60 = (parts[2].toLongOrNull() ?: 0L).coerceAtLeast(0),
                    msAt10 = (parts[3].toLongOrNull() ?: 0L).coerceAtLeast(0),
                    msOther = (parts[4].toLongOrNull() ?: 0L).coerceAtLeast(0),
                    sinceEpochMs = parts[5].toLongOrNull()
                )
            }
        }
    }

    data class HzSavingEstimate(
        val totalMs: Long,
        /** mWh ahorrados frente a ir siempre en banda 120. */
        val estimatedMwhSaved: Double?,
        /** Ese ahorro como % del consumo estimado siempre a 120. */
        val estimatedPctVsAlways120: Double?,
        /** Siempre true: es un modelo, no una medición. */
        val isEstimate: Boolean = true,
        /** Etiqueta lista para la UI. */
        val label: String,
        /** Supuestos del modelo, para mostrarlos si se quiere. */
        val assumptions: String
    )

    /**
     * Ahorro ESTIMADO del historial frente a haber ido siempre en
     * banda 120, con un modelo simple de potencia de pantalla por
     * banda. Los mW por defecto son supuestos orientativos
     * editables, no mediciones de este teléfono: la UI debe
     * etiquetarlo «estimación» y puede mostrar [assumptions].
     * Sin tiempo acumulado no hay estimación (null), no un cero
     * disfrazado de dato.
     */
    fun estimateHzSaving(
        history: HzHistory,
        mwAt120: Double = 900.0,
        mwAt60: Double = 650.0,
        mwAt10: Double = 400.0,
        mwOther: Double = 650.0
    ): HzSavingEstimate {
        val assumptions = "Modelo orientativo de potencia de pantalla: " +
            "${mwAt120.roundToInt()} mW en banda 120, " +
            "${mwAt60.roundToInt()} mW en banda 60 y " +
            "${mwAt10.roundToInt()} mW en banda 10. No es una " +
            "medición de este teléfono."
        if (history.totalMs <= 0) {
            return HzSavingEstimate(
                totalMs = 0, estimatedMwhSaved = null,
                estimatedPctVsAlways120 = null,
                label = "Ahorro estimado: aún sin datos",
                assumptions = assumptions
            )
        }
        // mWh = mW * ms / 3_600_000.
        val savedMwh = (
            history.msAt60 * (mwAt120 - mwAt60) +
                history.msAt10 * (mwAt120 - mwAt10) +
                history.msOther * (mwAt120 - mwOther)
            ) / 3_600_000.0
        val always120Mwh = history.totalMs * mwAt120 / 3_600_000.0
        val pct = if (always120Mwh > 0) savedMwh * 100.0 / always120Mwh
        else null
        return HzSavingEstimate(
            totalMs = history.totalMs,
            estimatedMwhSaved = savedMwh,
            estimatedPctVsAlways120 = pct,
            label = "Ahorro estimado (no medido): " +
                "${savedMwh.roundToInt()} mWh" +
                (pct?.let {
                    ", un ${"%.1f".format(it).replace('.', ',')} % " +
                        "frente a ir siempre a 120 Hz"
                } ?: ""),
            assumptions = assumptions
        )
    }

    // ================================================================
    // Ayudas de serialización
    // ================================================================

    private fun encodeBool(value: Boolean?): String = when (value) {
        true -> "1"
        false -> "0"
        null -> ""
    }

    private fun decodeBool(text: String): Boolean? = when (text.trim()) {
        "1" -> true
        "0" -> false
        else -> null
    }

    /** Percent-codifica un campo libre (nombre, etiqueta). */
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
