package com.baterion.app.domain

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Lógica pura de las funciones 2.5.0 bloque B (sin Android, testeable en
 * JVM, igual que [Features240]):
 *
 *  6. Ahorro de energía con pantalla apagada y desactivar la
 *     sincronización automática con pantalla apagada. Ambos ignoran el
 *     estado si el teléfono está cargando/enchufado y se restauran al
 *     desbloquear.
 *  7. Doze rápido (forzar idle al apagar pantalla), sin mantenimiento o
 *     con intervalo de mantenimiento configurable, lista blanca de doze
 *     y registros recientes parseados de `dumpsys deviceidle`.
 *
 * La parte Android (Shizuku/settings/ContentResolver, persistencia y
 * receptores) vive en `data/DozeControl.kt`; aquí solo se decide qué
 * aplicar/restaurar, se construyen los comandos exactos de la lista
 * blanca y se parsea la salida real de dumpsys. Nada se inventa: si la
 * salida no trae un dato, el campo queda en null y la UI lo dice.
 *
 * Adaptado de la idea general de este tipo de funciones (ahorro/doze al
 * apagar pantalla); diseño, textos y código son propios de Baterion.
 */
object Doze250 {

    // ---- Comandos exactos que se ejecutan vía Shizuku (lista blanca) ----
    //
    // WakelockUserService.runWhitelisted solo ejecuta comandos de una
    // lista cerrada. Estos son los comandos nuevos de 2.5.0 y, debajo,
    // las expresiones que el integrador debe AÑADIR a esa lista en
    // Wakelocks.kt (y subir la versión del UserService de 2 a 3 en los
    // dos bind, para que Shizuku relance el proceso con la lista nueva).
    // Sin eso, shell() devuelve "ERROR:no permitido" y DozeControl lo
    // reporta como FALTA_LISTA_BLANCA, sin fingir que aplicó nada.
    // El ahorro (low_power) y las constantes también se intentan antes
    // por Settings con WRITE_SECURE_SETTINGS (ya concedido vía Shizuku
    // en ChargeLimit), así que pueden funcionar aun sin ampliar la
    // lista; el doze forzado y la lista blanca sí la necesitan.

    const val CMD_DUMP = "dumpsys deviceidle"
    const val CMD_FORCE_IDLE = "dumpsys deviceidle force-idle"
    const val CMD_FORCE_LIGHT_IDLE = "dumpsys deviceidle force-light-idle"
    const val CMD_UNFORCE = "dumpsys deviceidle unforce"
    const val CMD_STEP = "dumpsys deviceidle step"
    const val CMD_STEP_LIGHT = "dumpsys deviceidle step light"
    const val CMD_ENABLE = "dumpsys deviceidle enable"
    const val CMD_DISABLE = "dumpsys deviceidle disable"
    const val CMD_GET_DEEP = "dumpsys deviceidle get deep"
    const val CMD_GET_LIGHT = "dumpsys deviceidle get light"
    const val CMD_GET_FORCE = "dumpsys deviceidle get force"
    const val CMD_WHITELIST = "dumpsys deviceidle whitelist"
    const val CMD_GET_LOW_POWER = "settings get global low_power"
    const val CMD_GET_DEVICE_IDLE_CONSTANTS =
        "settings get global device_idle_constants"
    const val CMD_DELETE_DEVICE_IDLE_CONSTANTS =
        "settings delete global device_idle_constants"

    /** Regex nuevas para la lista blanca de WakelockUserService. */
    val REQUIRED_SHELL_WHITELIST: List<String> = listOf(
        "^dumpsys deviceidle( force-idle| force-light-idle| unforce" +
            "| step( light| deep)?| enable| disable" +
            "| get( light| deep| force)?" +
            "| whitelist( [+-][a-zA-Z0-9_.]+)?)?$",
        "^settings put global low_power [01]$",
        "^settings get global low_power$",
        "^settings put global device_idle_constants [A-Za-z0-9_=.,-]+$",
        "^settings get global device_idle_constants$",
        "^settings delete global device_idle_constants$"
    )

    fun cmdPutLowPower(on: Boolean): String =
        "settings put global low_power ${if (on) 1 else 0}"

    /** null si el valor trae caracteres fuera de lo seguro para shell. */
    fun cmdPutDeviceIdleConstants(value: String): String? =
        if (Regex("^[A-Za-z0-9_=.,-]+$").matches(value)) {
            "settings put global device_idle_constants $value"
        } else {
            null
        }

    /** null si el paquete no es un nombre de paquete válido. */
    fun cmdWhitelistAdd(packageName: String): String? =
        if (isValidPackageName(packageName)) {
            "dumpsys deviceidle whitelist +$packageName"
        } else {
            null
        }

    /** null si el paquete no es un nombre de paquete válido. */
    fun cmdWhitelistRemove(packageName: String): String? =
        if (isValidPackageName(packageName)) {
            "dumpsys deviceidle whitelist -$packageName"
        } else {
            null
        }

    fun isValidPackageName(packageName: String): Boolean =
        packageName.length in 3..255 &&
            Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
                .matches(packageName)

    /**
     * true si la salida de shell es un fallo conocido: el "ERROR:..."
     * de la casa (WakelockReader/WakelockUserService) o errores típicos
     * de dumpsys sin permiso/comando desconocido. No se usa para afirmar
     * éxito: el éxito se confirma releyendo el estado real.
     */
    fun isShellFailure(output: String): Boolean {
        val text = output.trim()
        if (text.isEmpty()) return true
        if (text.startsWith("ERROR")) return true
        val lower = text.lowercase()
        return lower.contains("unknown command") ||
            lower.contains("permission denial") ||
            lower.contains("exception occurred") ||
            lower.contains("securityexception")
    }

    /** true si el fallo es que el comando aún no está en lista blanca. */
    fun isWhitelistMissing(output: String): Boolean =
        output.trim().startsWith("ERROR:no permitido")

    // ---- Configuración (la guarda el integrador en PrefsStore) ----

    enum class MaintenanceMode {
        /** Ventana de mantenimiento lo más lejana/corta posible. */
        SIN_MANTENIMIENTO,

        /** Mantenimiento cada [Config.maintenanceIntervalMinutes]. */
        INTERVALO
    }

    data class Config(
        /** 6a. Ahorro de energía (low_power) con pantalla apagada. */
        val powerSaverOnScreenOff: Boolean = false,
        /** 6b. Sincronización automática apagada con pantalla apagada. */
        val syncOffOnScreenOff: Boolean = false,
        /** 7. Doze rápido forzado con pantalla apagada. */
        val quickDozeOn: Boolean = false,
        val maintenanceMode: MaintenanceMode = MaintenanceMode.INTERVALO,
        /** Solo para [MaintenanceMode.INTERVALO]; válido 5..1440. */
        val maintenanceIntervalMinutes: Int = 60,
        /**
         * Ignorar todo mientras carga/está enchufado (pedido en 6 y
         * aplicado igual al doze: forzar idle cargando no ahorra y el
         * sistema lo pelea). Enchufado cuenta aunque Samsung haya
         * parado de cargar al llegar al límite (regla de la casa).
         */
        val ignoreWhileCharging: Boolean = true,
        /**
         * Tope de seguridad: si algo lleva aplicado más de estas horas
         * sin desbloquear, reconcile lo restaura aunque la pantalla
         * siga apagada. Nunca dejar doze forzado indefinidamente.
         */
        val maxAppliedHours: Int = 24
    ) {
        val anyEnabled: Boolean
            get() = powerSaverOnScreenOff || syncOffOnScreenOff || quickDozeOn

        fun effectiveMaxAppliedMs(): Long =
            maxAppliedHours.coerceIn(1, 72) * 3600_000L
    }

    fun validMaintenanceIntervalMinutes(minutes: Int): Int? =
        minutes.takeIf { it in 5..1440 }

    // ---- Estado del teléfono y estado aplicado ----

    /**
     * Foto del teléfono en un instante. [dozeState]/[forceIdle] quedan
     * en null si no se leyó dumpsys (no se ata Shizuku en cada tick
     * solo para decidir aplicar/restaurar).
     */
    data class Snapshot(
        val screenOn: Boolean,
        val keyguardLocked: Boolean,
        val charging: Boolean,
        val pluggedIn: Boolean,
        /** Settings.Global low_power (0/1), null si la clave no existe. */
        val lowPowerSetting: Int? = null,
        /** PowerManager.isPowerSaveMode: el ahorro real del sistema. */
        val powerSaveMode: Boolean = false,
        /** Master sync; null si no se pudo leer (falta permiso). */
        val masterSyncAutomatically: Boolean? = null,
        val dozeState: String? = null,
        val lightDozeState: String? = null,
        val forceIdle: Boolean? = null
    )

    /**
     * Lo que Baterion aplicó y el estado ORIGINAL para restaurar.
     * Se persiste ANTES de tocar nada (con las banderas *ByUs previstas)
     * y se corrige después según el resultado real: si el proceso muere
     * a mitad, reconcile restaura los originales, que es inofensivo
     * aunque la aplicación no hubiera llegado a hacerse.
     *
     * Una bandera *ByUs solo es true si el cambio lo hizo Baterion: si
     * el ahorro ya estaba encendido por el usuario, no se apaga al
     * desbloquear; si la sincronización ya estaba apagada, no se
     * enciende; etc.
     */
    data class AppliedState(
        val appliedAtMs: Long,
        val screenOffAtMs: Long = appliedAtMs,
        val powerSaverByUs: Boolean = false,
        val lowPowerOriginal: Int? = null,
        val syncOffByUs: Boolean = false,
        val masterSyncOriginal: Boolean? = null,
        val quickDozeByUs: Boolean = false,
        /** mEnabled original; si era false y lo activamos, se restaura. */
        val deviceIdleWasEnabled: Boolean? = null,
        /** device_idle_constants original; null = la clave no existía. */
        val deviceIdleConstantsOriginal: String? = null,
        val constantsChangedByUs: Boolean = false,
        val forcedAtMs: Long = 0L,
        /** Primera vez que se vio ventana de mantenimiento (epoch ms). */
        val maintenanceSeenAtMs: Long = 0L,
        /** Última comprobación de estado doze (para no atar Shizuku seguido). */
        val lastDozeCheckAtMs: Long = 0L
    ) {
        val anyApplied: Boolean
            get() = powerSaverByUs || syncOffByUs || quickDozeByUs ||
                constantsChangedByUs

        /** Serialización propia v1, sin JSON ni Android. */
        fun encode(): String {
            fun enc(value: String?): String =
                if (value == null) "" else URLEncoder.encode(value, "UTF-8")
            fun bool(value: Boolean?): String = when (value) {
                true -> "1"; false -> "0"; null -> ""
            }
            return listOf(
                "v1",
                "at=$appliedAtMs",
                "soff=$screenOffAtMs",
                "ps=${bool(powerSaverByUs)}",
                "lp=${lowPowerOriginal?.toString() ?: ""}",
                "sy=${bool(syncOffByUs)}",
                "ms=${bool(masterSyncOriginal)}",
                "dz=${bool(quickDozeByUs)}",
                "en=${bool(deviceIdleWasEnabled)}",
                "co=${enc(deviceIdleConstantsOriginal)}",
                "cb=${bool(constantsChangedByUs)}",
                "fa=$forcedAtMs",
                "mt=$maintenanceSeenAtMs",
                "lc=$lastDozeCheckAtMs"
            ).joinToString(";")
        }

        companion object {
            /** null si está vacío, es de otra versión o no parsea. */
            fun decode(raw: String?): AppliedState? {
                if (raw.isNullOrBlank()) return null
                val parts = raw.split(";")
                if (parts.firstOrNull() != "v1") return null
                val map = mutableMapOf<String, String>()
                for (part in parts.drop(1)) {
                    val idx = part.indexOf('=')
                    if (idx <= 0) continue
                    map[part.substring(0, idx)] = part.substring(idx + 1)
                }
                fun bool(key: String): Boolean? = when (map[key]) {
                    "1" -> true; "0" -> false; else -> null
                }
                val at = map["at"]?.toLongOrNull() ?: return null
                val constants = map["co"]?.takeIf { it.isNotEmpty() }?.let {
                    runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull()
                }
                return AppliedState(
                    appliedAtMs = at,
                    screenOffAtMs = map["soff"]?.toLongOrNull() ?: at,
                    powerSaverByUs = bool("ps") ?: false,
                    lowPowerOriginal = map["lp"]?.toIntOrNull(),
                    syncOffByUs = bool("sy") ?: false,
                    masterSyncOriginal = bool("ms"),
                    quickDozeByUs = bool("dz") ?: false,
                    deviceIdleWasEnabled = bool("en"),
                    deviceIdleConstantsOriginal = constants,
                    constantsChangedByUs = bool("cb") ?: false,
                    forcedAtMs = map["fa"]?.toLongOrNull() ?: 0L,
                    maintenanceSeenAtMs = map["mt"]?.toLongOrNull() ?: 0L,
                    lastDozeCheckAtMs = map["lc"]?.toLongOrNull() ?: 0L
                )
            }
        }
    }

    /**
     * Estado aplicado previsto, con los originales de la foto actual.
     * Las banderas *ByUs marcan intención de cambiar (solo si hace
     * falta cambiar); DozeControl las apaga si la aplicación real
     * falla, y las deja si el ajuste quedó escrito aunque el sistema
     * no lo confirme (para poder restaurarlo igual).
     */
    fun planAppliedState(
        config: Config,
        snapshot: Snapshot,
        nowMs: Long,
        deviceIdleWasEnabled: Boolean?,
        deviceIdleConstantsOriginal: String?
    ): AppliedState = AppliedState(
        appliedAtMs = nowMs,
        screenOffAtMs = nowMs,
        powerSaverByUs = config.powerSaverOnScreenOff &&
            snapshot.lowPowerSetting != 1,
        lowPowerOriginal = snapshot.lowPowerSetting,
        syncOffByUs = config.syncOffOnScreenOff &&
            snapshot.masterSyncAutomatically != false,
        masterSyncOriginal = snapshot.masterSyncAutomatically,
        quickDozeByUs = config.quickDozeOn,
        deviceIdleWasEnabled = deviceIdleWasEnabled,
        deviceIdleConstantsOriginal = deviceIdleConstantsOriginal,
        constantsChangedByUs = config.quickDozeOn,
        forcedAtMs = if (config.quickDozeOn) nowMs else 0L
    )

    // ---- Decisión aplicar / restaurar ----

    enum class Trigger {
        PANTALLA_APAGADA,
        PANTALLA_ENCENDIDA,
        /** ACTION_USER_PRESENT: el usuario desbloqueó. */
        DESBLOQUEO,
        EMPEZO_A_CARGAR,
        /** Al abrir la app: red de seguridad si el monitor murió. */
        RECONCILE_APERTURA,
        /** Tick del monitor / despertar del proceso. */
        RECONCILE_MONITOR,
        /** Tras reiniciar: force-idle no sobrevive, el resto sí. */
        ARRANQUE,
        CONFIG_DESACTIVADA,
        MANUAL
    }

    enum class Reason(val labelEs: String) {
        APLICAR_PANTALLA_APAGADA("Pantalla apagada: aplicar lo activado"),
        PANTALLA_ENCENDIDA("Pantalla encendida: no se aplica nada"),
        PANTALLA_ENCENDIDA_BLOQUEADA(
            "Pantalla encendida pero bloqueada: se mantiene hasta desbloquear"
        ),
        CARGANDO_SE_IGNORA("Cargando/enchufado: se ignora y se restaura"),
        SIN_FUNCIONES_ACTIVAS("Ninguna función de pantalla apagada activa"),
        DESBLOQUEO("Desbloqueo: restaurar el estado original"),
        CONFIG_DESACTIVADA("Función desactivada: restaurar"),
        ARRANQUE("Arranque: restaurar lo que sobrevivió al reinicio"),
        LIMITE_SEGURIDAD_TIEMPO(
            "Lleva demasiado tiempo aplicado: restaurar por seguridad"
        ),
        SIGUE_APLICADO("Sigue aplicado con la pantalla apagada"),
        SIN_CAMBIO("Sin cambio")
    }

    data class Decision(
        val applyPowerSaver: Boolean = false,
        val applySyncOff: Boolean = false,
        val applyQuickDoze: Boolean = false,
        val restorePowerSaver: Boolean = false,
        val restoreSync: Boolean = false,
        val restoreQuickDoze: Boolean = false,
        /** Tras ejecutar, ya no queda nada aplicado por Baterion. */
        val clearAppliedState: Boolean = false,
        val reason: Reason = Reason.SIN_CAMBIO
    ) {
        val anyApply: Boolean
            get() = applyPowerSaver || applySyncOff || applyQuickDoze
        val anyRestore: Boolean
            get() = restorePowerSaver || restoreSync || restoreQuickDoze
    }

    /**
     * Decisión central, idempotente:
     * - Sin nada aplicado: solo se aplica con pantalla apagada, sin
     *   cargar (si [Config.ignoreWhileCharging]) y con alguna función
     *   activa. Vale para el evento de apagado y para reconcile con la
     *   pantalla ya apagada (si el monitor se perdió el evento).
     * - Con algo aplicado: se restaura todo al desbloquear, si la
     *   pantalla está encendida y desbloqueada (aunque se perdiera el
     *   broadcast), al empezar a cargar, al arrancar, si se desactivó
     *   la configuración o si se pasó el tope de seguridad. Pantalla
     *   encendida pero bloqueada (mirar notificaciones) NO restaura:
     *   el pedido es restaurar al desbloquear.
     * - Si solo se desactivó una función, se restaura solo esa.
     * - Ya aplicado y pantalla apagada: no se reaplica ni se vuelven a
     *   guardar originales (eso guardaría los valores ya cambiados).
     */
    fun decide(
        config: Config,
        applied: AppliedState?,
        snapshot: Snapshot,
        trigger: Trigger,
        nowMs: Long
    ): Decision {
        val chargingBlock = config.ignoreWhileCharging &&
            (snapshot.charging || snapshot.pluggedIn)

        if (applied == null || !applied.anyApplied) {
            if (trigger == Trigger.DESBLOQUEO ||
                trigger == Trigger.CONFIG_DESACTIVADA ||
                trigger == Trigger.ARRANQUE
            ) {
                return Decision(reason = Reason.SIN_CAMBIO)
            }
            if (snapshot.screenOn) {
                return Decision(reason = Reason.PANTALLA_ENCENDIDA)
            }
            if (chargingBlock) {
                return Decision(reason = Reason.CARGANDO_SE_IGNORA)
            }
            if (!config.anyEnabled) {
                return Decision(reason = Reason.SIN_FUNCIONES_ACTIVAS)
            }
            return Decision(
                applyPowerSaver = config.powerSaverOnScreenOff,
                applySyncOff = config.syncOffOnScreenOff,
                applyQuickDoze = config.quickDozeOn,
                reason = Reason.APLICAR_PANTALLA_APAGADA
            )
        }

        val unlocked = snapshot.screenOn && !snapshot.keyguardLocked
        val overTimeLimit = applied.appliedAtMs > 0L && nowMs >= applied.appliedAtMs &&
            nowMs - applied.appliedAtMs > config.effectiveMaxAppliedMs()
        val restoreAllReason = when {
            trigger == Trigger.DESBLOQUEO -> Reason.DESBLOQUEO
            trigger == Trigger.CONFIG_DESACTIVADA -> Reason.CONFIG_DESACTIVADA
            trigger == Trigger.ARRANQUE -> Reason.ARRANQUE
            unlocked -> Reason.DESBLOQUEO
            chargingBlock -> Reason.CARGANDO_SE_IGNORA
            overTimeLimit -> Reason.LIMITE_SEGURIDAD_TIEMPO
            else -> null
        }

        val restorePowerSaver = applied.powerSaverByUs &&
            (restoreAllReason != null || !config.powerSaverOnScreenOff)
        val restoreSync = applied.syncOffByUs &&
            (restoreAllReason != null || !config.syncOffOnScreenOff)
        val restoreQuickDoze = (applied.quickDozeByUs ||
            applied.constantsChangedByUs) &&
            (restoreAllReason != null || !config.quickDozeOn)

        if (!restorePowerSaver && !restoreSync && !restoreQuickDoze) {
            return Decision(
                reason = if (snapshot.screenOn && snapshot.keyguardLocked) {
                    Reason.PANTALLA_ENCENDIDA_BLOQUEADA
                } else {
                    Reason.SIGUE_APLICADO
                }
            )
        }

        val remaining = (applied.powerSaverByUs && !restorePowerSaver) ||
            (applied.syncOffByUs && !restoreSync) ||
            ((applied.quickDozeByUs || applied.constantsChangedByUs) &&
                !restoreQuickDoze)
        return Decision(
            restorePowerSaver = restorePowerSaver,
            restoreSync = restoreSync,
            restoreQuickDoze = restoreQuickDoze,
            clearAppliedState = !remaining,
            reason = restoreAllReason ?: Reason.CONFIG_DESACTIVADA
        )
    }

    // ---- Mantenimiento: ¿reforzar doze o esperar la ventana? ----

    enum class MaintenanceAction { NO_APLICA, ESPERAR, REFORZAR }

    /** Ventana de mantenimiento máxima tolerada en modo INTERVALO. */
    const val MAX_MAINTENANCE_WINDOW_MS = 10L * 60_000L

    /** Estados en los que el doze profundo ya está hecho o entrando. */
    val DEEP_IDLE_STATES = setOf("IDLE", "IDLE_PENDING", "QUICK_DOZE_DELAY")

    /**
     * Qué hacer cuando el monitor despierta con doze rápido aplicado.
     * En doze profundo el propio tick del monitor queda suspendido por
     * el sistema, así que esta comprobación ocurre en la práctica al
     * abrirse una ventana de mantenimiento o al salir de doze:
     * - SIN_MANTENIMIENTO: en cuanto el sistema sale de IDLE (ventana
     *   de mantenimiento o activo), se vuelve a forzar.
     * - INTERVALO: la ventana se respeta; solo se reforza si dura más
     *   de [MAX_MAINTENANCE_WINDOW_MS] o si el sistema salió a
     *   ACTIVE/INACTIVE sin volver a IDLE. El intervalo entre ventanas
     *   lo marcan las constantes device_idle_constants.
     * Sin estado leído de dumpsys no se inventa: NO_APLICA.
     */
    fun maintenanceDecision(
        config: Config,
        applied: AppliedState?,
        snapshot: Snapshot,
        nowMs: Long
    ): MaintenanceAction {
        if (applied == null || !applied.quickDozeByUs) {
            return MaintenanceAction.NO_APLICA
        }
        if (snapshot.screenOn) return MaintenanceAction.NO_APLICA
        if (config.ignoreWhileCharging &&
            (snapshot.charging || snapshot.pluggedIn)
        ) {
            return MaintenanceAction.NO_APLICA
        }
        val deep = snapshot.dozeState?.uppercase() ?: return MaintenanceAction.NO_APLICA
        if (deep in DEEP_IDLE_STATES) return MaintenanceAction.ESPERAR
        if (deep == "IDLE_MAINTENANCE") {
            return when (config.maintenanceMode) {
                MaintenanceMode.SIN_MANTENIMIENTO -> MaintenanceAction.REFORZAR
                MaintenanceMode.INTERVALO -> {
                    val seenAt = applied.maintenanceSeenAtMs
                    if (seenAt > 0L && nowMs - seenAt > MAX_MAINTENANCE_WINDOW_MS) {
                        MaintenanceAction.REFORZAR
                    } else {
                        MaintenanceAction.ESPERAR
                    }
                }
            }
        }
        // ACTIVE / INACTIVE / SENSING / LOCATING / OVERRIDE...: salió de
        // doze sin desbloquear (mantenimiento terminado o el sistema lo
        // sacó); con pantalla apagada toca volver a forzar.
        return MaintenanceAction.REFORZAR
    }

    // ---- Constantes device_idle_constants (intervalo/sin mantenimiento) ----
    //
    // DeviceIdleController lee Settings.Global "device_idle_constants"
    // (clave=valor separadas por coma) y observa cambios. Es la vía
    // real, sin root, de fijar cada cuánto hay ventana de mantenimiento
    // (idle_to/max_idle_to en doze profundo, light_* en ligero) sin
    // tocar el resto de constantes que el usuario/teléfono ya tuvieran:
    // se fusionan sobre el valor original y al restaurar se devuelve el
    // original exacto (o se borra la clave si no existía).
    //
    // Honesto: "sin mantenimiento" no existe como interruptor en
    // Android. Lo que se hace es empujar la primera ventana a 24 h y
    // acortar la ventana si llega a abrirse, además de reforzar en
    // cuanto el sistema sale de IDLE. Alarmas exactas, llamadas y apps
    // en lista blanca siguen pudiendo despertar el teléfono.

    /** 24 h: en la práctica, sin ventana durante una noche. */
    const val NO_MAINTENANCE_IDLE_MS = 24L * 3600_000L

    /**
     * Constantes a imponer según configuración; null si el intervalo
     * es inválido (no se inventa uno). inactive_to/sensing/locating
     * cortos hacen que, si force-idle fuera rechazado, el doze natural
     * también entre rápido en vez de esperar los ~30 min de fábrica.
     */
    fun deviceIdleConstantOverrides(config: Config): Map<String, String>? {
        val idleMs = when (config.maintenanceMode) {
            MaintenanceMode.SIN_MANTENIMIENTO -> NO_MAINTENANCE_IDLE_MS
            MaintenanceMode.INTERVALO -> {
                val minutes = validMaintenanceIntervalMinutes(
                    config.maintenanceIntervalMinutes
                ) ?: return null
                minutes * 60_000L
            }
        }
        val minMaintenanceMs =
            if (config.maintenanceMode == MaintenanceMode.SIN_MAINTENIMIENTO) {
                1_000L
            } else {
                30_000L
            }
        return linkedMapOf(
            "inactive_to" to "60000",
            "idle_after_inactive_to" to "0",
            "sensing_to" to "0",
            "locating_to" to "0",
            "motion_inactive_to" to "60000",
            "idle_pending_to" to "60000",
            "max_idle_pending_to" to "60000",
            "idle_pending_factor" to "1.0",
            "idle_to" to idleMs.toString(),
            "max_idle_to" to idleMs.toString(),
            "idle_factor" to "1.0",
            "min_deep_maintenance_time" to minMaintenanceMs.toString(),
            "light_idle_to" to idleMs.toString(),
            "light_max_idle_to" to idleMs.toString(),
            "light_idle_factor" to "1.0",
            "min_light_maintenance_time" to minMaintenanceMs.toString(),
            "wait_for_unlock" to "true"
        )
    }

    /** Parsea "clave=valor,clave=valor" conservando el orden. */
    fun parseDeviceIdleConstants(raw: String?): LinkedHashMap<String, String> {
        val result = linkedMapOf<String, String>()
        if (raw.isNullOrBlank() || raw.trim() == "null") return result
        for (pair in raw.split(",")) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = pair.substring(0, idx).trim()
            val value = pair.substring(idx + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) result[key] = value
        }
        return result
    }

    /** Original + overrides (los overrides ganan), sin espacios. */
    fun mergeDeviceIdleConstants(
        original: String?,
        overrides: Map<String, String>
    ): String {
        val merged = parseDeviceIdleConstants(original)
        for ((key, value) in overrides) merged[key] = value
        return merged.entries.joinToString(",") { "${it.key}=${it.value}" }
    }

    // ---- Lista blanca de doze (dumpsys deviceidle whitelist) ----

    enum class WhitelistKind(val labelEs: String) {
        /** Exenta incluso en doze profundo (system-excidle). */
        SISTEMA_EXCEPTO_DOZE("Sistema, exenta incluso en doze"),
        SISTEMA("Sistema"),
        USUARIO("Añadida por el usuario"),
        DESCONOCIDO("Sin clasificar")
    }

    data class WhitelistEntry(
        val packageName: String,
        val uid: Int? = null,
        val kind: WhitelistKind = WhitelistKind.DESCONOCIDO
    ) {
        /** Solo las de usuario se pueden quitar con whitelist -paquete. */
        val removable: Boolean get() = kind == WhitelistKind.USUARIO
    }

    /**
     * Parsea la salida de `dumpsys deviceidle whitelist`. Formato real
     * de AOSP, una app por línea: "system-excidle,paquete,uid",
     * "system,paquete,uid" o "user,paquete,uid". Tolerante: también
     * acepta "paquete,uid" y "paquete" a secas (algunos fabricantes
     * recortan la salida). Líneas que no sean eso se ignoran; nunca se
     * inventa una entrada.
     */
    fun parseWhitelistOutput(output: String): List<WhitelistEntry> {
        if (isShellFailure(output)) return emptyList()
        val result = mutableListOf<WhitelistEntry>()
        val seen = mutableSetOf<Pair<String, WhitelistKind>>()
        for (rawLine in output.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val parts = line.split(",").map { it.trim() }
            val entry = when {
                parts.size >= 3 -> {
                    val kind = when (parts[0].lowercase()) {
                        "system-excidle", "system-except-idle",
                        "system_excidle" -> WhitelistKind.SISTEMA_EXCEPTO_DOZE
                        "system" -> WhitelistKind.SISTEMA
                        "user" -> WhitelistKind.USUARIO
                        else -> null
                    }
                    if (kind != null && isValidPackageName(parts[1])) {
                        WhitelistEntry(parts[1], parts[2].toIntOrNull(), kind)
                    } else {
                        null
                    }
                }
                parts.size == 2 && isValidPackageName(parts[0]) ->
                    WhitelistEntry(parts[0], parts[1].toIntOrNull())
                parts.size == 1 && isValidPackageName(parts[0]) ->
                    WhitelistEntry(parts[0])
                else -> null
            } ?: continue
            if (seen.add(entry.packageName to entry.kind)) result += entry
        }
        return result
    }

    // ---- Dump completo y registros recientes ----

    /** Un registro del historial de doze, tal como lo imprimió dumpsys. */
    data class DozeRecord(
        /** Línea original recortada: se muestra tal cual, sin reescribir. */
        val raw: String,
        /** Estado doze nombrado en la línea, si aparece uno conocido. */
        val state: String? = null,
        /** Desplazamiento/duración parseado de la línea, si lo hay. */
        val offsetMs: Long? = null,
        /** Fecha/hora textual de la línea, si la trae. */
        val timestampText: String? = null
    )

    data class DeviceIdleInfo(
        val enabled: Boolean? = null,
        val lightEnabled: Boolean? = null,
        val deepEnabled: Boolean? = null,
        val forceIdle: Boolean? = null,
        val forceActive: Boolean? = null,
        /** mState (doze profundo): ACTIVE/INACTIVE/IDLE/... */
        val state: String? = null,
        /** mLightState (doze ligero). */
        val lightState: String? = null,
        val screenOn: Boolean? = null,
        val charging: Boolean? = null,
        /** Secciones Whitelist del dump (puede venir vacía). */
        val whitelist: List<WhitelistEntry> = emptyList(),
        /** Registros recientes del historial, en orden del dump. */
        val history: List<DozeRecord> = emptyList(),
        /** Duraciones de "Past deep idle time", si el dump las trae. */
        val pastDeepIdleMs: List<Long> = emptyList(),
        /** Duraciones de "Past light idle time", si el dump las trae. */
        val pastLightIdleMs: List<Long> = emptyList()
    )

    val KNOWN_DOZE_STATES = setOf(
        "ACTIVE", "INACTIVE", "IDLE_PENDING", "SENSING", "LOCATING",
        "IDLE", "IDLE_MAINTENANCE", "QUICK_DOZE_DELAY", "OVERRIDE"
    )

    /**
     * Duración estilo dumpsys a ms: "1d 2h 3m 4s 567ms", "1h23m45s",
     * "+5m0s", "90s", "500ms". Sin unidad no se inventa: null.
     */
    fun parseDurationMs(text: String): Long? {
        val compact = text.trim().replace(" ", "")
        val match = Regex(
            "^([+-])?(?:(\\d+)d)?(?:(\\d+)h)?(?:(\\d+)m(?!s))?" +
                "(?:(\\d+)s)?(?:(\\d+)ms)?$"
        ).matchEntire(compact) ?: return null
        val groups = match.groupValues
        if (groups.drop(2).all { it.isEmpty() }) return null
        fun part(index: Int): Long = groups[index].toLongOrNull() ?: 0L
        val total = part(2) * 86_400_000L + part(3) * 3_600_000L +
            part(4) * 60_000L + part(5) * 1_000L + part(6)
        return if (groups[1] == "-") -total else total
    }

    private val DURATION_TOKEN = Regex(
        "[+-]?(?:\\d+\\s*d)?\\s*(?:\\d+\\s*h)?\\s*(?:\\d+\\s*m(?!s))?" +
            "\\s*(?:\\d+\\s*s)?\\s*(?:\\d+\\s*ms)?"
    )
    private val TIMESTAMP_TOKEN = Regex(
        "\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}(:\\d{2})?"
    )

    /** Extrae estado/duración/fecha de una línea; null si no trae nada. */
    fun parseDozeRecordLine(line: String): DozeRecord? {
        val raw = line.trim()
        if (raw.isEmpty() || raw.endsWith(":")) return null
        val state = KNOWN_DOZE_STATES.firstOrNull { candidate ->
            Regex("(^|[^A-Z_])$candidate([^A-Z_]|$)").containsMatchIn(raw)
        }
        val timestamp = TIMESTAMP_TOKEN.find(raw)?.value
        val offset = DURATION_TOKEN.findAll(raw)
            .mapNotNull { token ->
                token.value.trim().takeIf { it.any { ch -> ch.isDigit() } }
                    ?.let { parseDurationMs(it) }
            }
            .firstOrNull()
        if (state == null && timestamp == null && offset == null) return null
        return DozeRecord(raw, state, offset, timestamp)
    }

    /**
     * Registros recientes de doze desde el dump completo. Si el dump
     * trae sección de historial ("... history:"), se usan sus líneas;
     * si no, líneas sueltas que nombren un estado doze conocido. Se
     * devuelven en el orden del dump (el historial de AOSP va de más
     * antiguo a más reciente), quedándose con los últimos [limit].
     * Si el fabricante no imprime historial, la lista queda vacía y
     * la UI debe decirlo, no rellenarla.
     */
    fun parseDozeHistory(dump: String, limit: Int = 30): List<DozeRecord> {
        if (isShellFailure(dump)) return emptyList()
        val cappedLimit = limit.coerceIn(1, 200)
        val sectionLines = mutableListOf<String>()
        val looseLines = mutableListOf<String>()
        var inHistory = false
        for (rawLine in dump.lineSequence()) {
            val line = rawLine.trim()
            val isHeader = line.endsWith(":") &&
                !line.contains("=") && line.length < 80
            if (isHeader) {
                inHistory = line.lowercase().contains("history")
                continue
            }
            if (line.isEmpty()) {
                inHistory = false
                continue
            }
            if (inHistory) {
                sectionLines += line
            } else if (KNOWN_DOZE_STATES.any { line.contains(it) } &&
                !line.startsWith("mState") && !line.startsWith("mLightState")
            ) {
                looseLines += line
            }
        }
        val source = if (sectionLines.isNotEmpty()) sectionLines else looseLines
        return source.mapNotNull { parseDozeRecordLine(it) }
            .takeLast(cappedLimit)
    }

    /**
     * Parsea `dumpsys deviceidle` completo: campos mEnabled/mForceIdle/
     * mState/mLightState/mScreenOn/mCharging, secciones de lista
     * blanca, historial y tiempos pasados en idle. Todo campo ausente
     * queda en null/vacío: la salida varía por fabricante y versión.
     */
    fun parseDeviceIdleDump(dump: String): DeviceIdleInfo {
        if (isShellFailure(dump)) return DeviceIdleInfo()
        var enabled: Boolean? = null
        var lightEnabled: Boolean? = null
        var deepEnabled: Boolean? = null
        var forceIdle: Boolean? = null
        var forceActive: Boolean? = null
        var state: String? = null
        var lightState: String? = null
        var screenOn: Boolean? = null
        var charging: Boolean? = null

        val whitelist = mutableListOf<WhitelistEntry>()
        val pastDeep = mutableListOf<Long>()
        val pastLight = mutableListOf<Long>()

        // Sección actual del dump: whitelist / past-deep / past-light.
        var sectionKind: WhitelistKind? = null
        var inPastDeep = false
        var inPastLight = false

        for (rawLine in dump.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                sectionKind = null
                inPastDeep = false
                inPastLight = false
                continue
            }
            val lower = line.lowercase()
            if (line.endsWith(":") && lower.contains("whitelist") &&
                !lower.contains("temp")
            ) {
                sectionKind = when {
                    lower.contains("except") -> WhitelistKind.SISTEMA_EXCEPTO_DOZE
                    lower.contains("system") -> WhitelistKind.SISTEMA
                    lower.contains("user") -> WhitelistKind.USUARIO
                    else -> WhitelistKind.DESCONOCIDO
                }
                inPastDeep = false
                inPastLight = false
                continue
            }
            if (line.endsWith(":") && lower.contains("past deep idle")) {
                inPastDeep = true
                inPastLight = false
                sectionKind = null
                continue
            }
            if (line.endsWith(":") && lower.contains("past light idle")) {
                inPastLight = true
                inPastDeep = false
                sectionKind = null
                continue
            }
            if (line.endsWith(":") && !line.contains("=")) {
                sectionKind = null
                inPastDeep = false
                inPastLight = false
                continue
            }

            val kind = sectionKind
            if (kind != null) {
                val token = line.substringBefore(" ").substringBefore(",")
                if (isValidPackageName(token)) {
                    val entry = WhitelistEntry(token, kind = kind)
                    if (entry !in whitelist) whitelist += entry
                }
                continue
            }
            if (inPastDeep || inPastLight) {
                val duration = DURATION_TOKEN.findAll(line)
                    .mapNotNull { token ->
                        token.value.trim()
                            .takeIf { it.any { ch -> ch.isDigit() } }
                            ?.let { parseDurationMs(it) }
                    }
                    .firstOrNull()
                if (duration != null) {
                    if (inPastDeep) pastDeep += duration else pastLight += duration
                }
                continue
            }

            fun boolField(name: String): Boolean? =
                Regex("^$name\\s*=\\s*(true|false)$").matchEntire(line)
                    ?.groupValues?.get(1)?.toBooleanStrictOrNull()
            fun stateField(name: String): String? =
                Regex("^$name\\s*=\\s*([A-Z_]+)").find(line)
                    ?.groupValues?.get(1)

            when {
                line.startsWith("mEnabled") ->
                    enabled = boolField("mEnabled") ?: enabled
                line.startsWith("mLightEnabled") ->
                    lightEnabled = boolField("mLightEnabled") ?: lightEnabled
                line.startsWith("mDeepEnabled") ->
                    deepEnabled = boolField("mDeepEnabled") ?: deepEnabled
                line.startsWith("mForceIdle") ->
                    forceIdle = boolField("mForceIdle") ?: forceIdle
                line.startsWith("mForceActive") ->
                    forceActive = boolField("mForceActive") ?: forceActive
                line.startsWith("mLightState") ->
                    lightState = stateField("mLightState") ?: lightState
                line.startsWith("mState") ->
                    state = stateField("mState") ?: state
                line.startsWith("mScreenOn") ->
                    screenOn = boolField("mScreenOn") ?: screenOn
                line.startsWith("mCharging") ->
                    charging = boolField("mCharging") ?: charging
            }
        }

        return DeviceIdleInfo(
            enabled = enabled,
            lightEnabled = lightEnabled,
            deepEnabled = deepEnabled,
            forceIdle = forceIdle,
            forceActive = forceActive,
            state = state,
            lightState = lightState,
            screenOn = screenOn,
            charging = charging,
            whitelist = whitelist,
            history = parseDozeHistory(dump),
            pastDeepIdleMs = pastDeep,
            pastLightIdleMs = pastLight
        )
    }

    /**
     * Salida de `dumpsys deviceidle get force`: "true"/"false" en AOSP.
     * También acepta que venga dentro de un dump (mForceIdle=...).
     * null si no se puede saber: no se afirma ni que sí ni que no.
     */
    fun parseForceOutput(output: String): Boolean? {
        if (isShellFailure(output)) return null
        val text = output.trim().lowercase()
        if (text == "true") return true
        if (text == "false") return false
        return Regex("mforceidle\\s*=\\s*(true|false)").find(text)
            ?.groupValues?.get(1)?.toBooleanStrictOrNull()
    }

    /** Salida de `get deep`/`get light`: nombre de estado o null. */
    fun parseStateOutput(output: String): String? {
        if (isShellFailure(output)) return null
        val text = output.trim().uppercase()
        if (text in KNOWN_DOZE_STATES) return text
        return KNOWN_DOZE_STATES.firstOrNull { candidate ->
            Regex("(^|[^A-Z_])$candidate([^A-Z_]|$)").containsMatchIn(text)
        }
    }
}
