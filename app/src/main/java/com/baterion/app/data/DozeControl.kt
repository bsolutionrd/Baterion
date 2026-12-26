package com.baterion.app.data

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.baterion.app.domain.Doze250
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bloque B de 2.5.0: ahorro/sincronización con pantalla apagada (6) y
 * doze rápido con lista blanca y registros (7). La decisión pura vive
 * en [Doze250]; aquí se ejecuta contra el sistema real y se confirma
 * releyendo, igual que ChargeLimit: solo se afirma lo que el teléfono
 * confirme.
 *
 * Vías reales, sin root:
 * - Ahorro de energía: Settings.Global `low_power` con
 *   WRITE_SECURE_SETTINGS (ya declarado y concedido vía Shizuku en
 *   ChargeLimit) y, si hace falta, `settings put global low_power`
 *   por shell. Se verifica con PowerManager.isPowerSaveMode. En
 *   Samsung One UI el ahorro propio puede no seguir a `low_power`:
 *   si el ajuste queda escrito pero el sistema no confirma ahorro
 *   activo, el resultado es NO_CONFIRMADO y se dice que puede exigir
 *   activarlo en Ajustes/panel rápido o un servicio de accesibilidad.
 *   Baterion no declara servicio de accesibilidad y este bloque no lo
 *   añade: no se finge que el ahorro quedó activo.
 * - Sincronización automática: ContentResolver
 *   get/setMasterSyncAutomatically. Exige READ_SYNC_SETTINGS /
 *   WRITE_SYNC_SETTINGS en el manifiesto (permisos normales, se
 *   conceden al instalar, sin pedir nada al usuario). El integrador
 *   debe añadir esas dos líneas; sin ellas Android lanza
 *   SecurityException y aquí se reporta SIN_PERMISO, sin tocar nada.
 *   No hay clave settings equivalente para el master sync.
 * - Doze rápido y lista blanca: `dumpsys deviceidle ...` por Shizuku
 *   (identidad shell), reusando WakelockReader.shell. La lista blanca
 *   de comandos de WakelockUserService debe ampliarse con
 *   [Doze250.REQUIRED_SHELL_WHITELIST] y subir su versión de 2 a 3;
 *   hasta entonces esos comandos devuelven "ERROR:no permitido" y
 *   aquí se reporta FALTA_LISTA_BLANCA.
 * - Intervalo/sin mantenimiento: Settings.Global
 *   `device_idle_constants` fusionado sobre el valor original (ver
 *   Doze250.deviceIdleConstantOverrides) y restaurado exacto después.
 *
 * Seguridad de estado: el estado original se persiste con commit()
 * ANTES de aplicar (SharedPreferences propio, no PrefsStore, para no
 * depender de la integración). Si el monitor/proceso muere con algo
 * aplicado, [reconcile] al abrir la app, al despertar el monitor, al
 * desbloquear o al arrancar restaura todo. Force-idle no sobrevive a
 * un reinicio; low_power, master sync y device_idle_constants sí, y
 * por eso el arranque también reconcilia. Si Shizuku muere con doze
 * forzado, el doze sigue hasta que Shizuku vuelva o se reinicie el
 * teléfono: se dice así en el mensaje, no se promete lo contrario.
 *
 * Integración mínima (otro agente):
 * 1. Ampliar lista blanca Shizuku + versión UserService 2→3.
 * 2. Manifiesto: READ_SYNC_SETTINGS y WRITE_SYNC_SETTINGS.
 * 3. Guardar Doze250.Config en PrefsStore y pasarla en cada llamada.
 * 4. Registrar [Doze250Receiver] mientras viva MonitorService (con un
 *    proveedor de configuración barato, p. ej. la última config
 *    cacheada) y desregistrarlo al destruir el servicio.
 * 5. Llamar [reconcile] en MainActivity (onCreate/onResume), al
 *    arrancar MonitorService y en su tick, y en BootReceiver con
 *    Trigger.ARRANQUE. Es idempotente y barato si no hay nada que
 *    hacer (no ata Shizuku salvo que haya doze aplicado que vigilar,
 *    con freno de 1 min, o algo que aplicar/restaurar).
 */

enum class DozeFeatureOutcome {
    APLICADO,
    RESTAURADO,
    YA_ESTABA_ASI,
    SIN_CAMBIO,
    SIN_PERMISO,
    SIN_SHIZUKU,
    FALTA_LISTA_BLANCA,
    /** Se escribió/forzó pero el sistema no lo confirma al releer. */
    NO_CONFIRMADO,
    ERROR,
    NO_APLICA
}

data class DozeActionResult(
    val decision: Doze250.Decision,
    val powerSaver: DozeFeatureOutcome,
    val sync: DozeFeatureOutcome,
    val quickDoze: DozeFeatureOutcome,
    /** Resumen honesto en español, listo para mostrar o registrar. */
    val message: String,
    /** Estado aplicado tras la acción; null si no queda nada aplicado. */
    val appliedState: Doze250.AppliedState?
)

enum class DozeShellAvailability {
    LISTO, NO_INSTALADO, NO_ACTIVO, SIN_AUTORIZAR, ERROR
}

enum class DozeReadOutcome { OK, SIN_SHIZUKU, FALTA_LISTA_BLANCA, ERROR, SIN_DATOS }

data class WhitelistResult(
    val availability: DozeShellAvailability,
    val outcome: DozeReadOutcome,
    val entries: List<Doze250.WhitelistEntry> = emptyList(),
    val message: String
)

data class WhitelistChangeResult(
    val outcome: DozeFeatureOutcome,
    val entries: List<Doze250.WhitelistEntry> = emptyList(),
    val message: String
)

data class DeviceIdleResult(
    val availability: DozeShellAvailability,
    val outcome: DozeReadOutcome,
    val info: Doze250.DeviceIdleInfo? = null,
    val message: String
)

data class DozeRecordsResult(
    val availability: DozeShellAvailability,
    val outcome: DozeReadOutcome,
    val records: List<Doze250.DozeRecord> = emptyList(),
    val info: Doze250.DeviceIdleInfo? = null,
    val message: String
)

data class DozeStepResult(
    val outcome: DozeFeatureOutcome,
    /** Estado tras el paso, releído; null si no se pudo leer. */
    val stateAfter: String? = null,
    val message: String
)

object DozeControl {

    private const val PREFS_NAME = "baterion_doze250"
    private const val KEY_APPLIED = "applied_state_v1"
    private const val KEY_LAST_APPLY_ATTEMPT = "last_apply_attempt_ms"

    /** Freno para no atar Shizuku en cada tick vigilando/reintentando. */
    private const val DOZE_CHECK_THROTTLE_MS = 60_000L
    private const val RETRY_THROTTLE_MS = 5L * 60_000L

    private val mutex = Mutex()

    // ---- Foto del teléfono y estado persistido ----

    /**
     * Foto actual sin atar Shizuku: pantalla, bloqueo, carga/enchufe
     * (BatteryReader, manda el enchufe), low_power, ahorro real y
     * master sync (null si falta el permiso de lectura).
     */
    fun snapshot(context: Context): Doze250.Snapshot {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val battery = BatteryReader.read(context)
        return Doze250.Snapshot(
            screenOn = pm?.isInteractive == true,
            keyguardLocked = km?.isKeyguardLocked == true,
            charging = battery.charging,
            pluggedIn = battery.pluggedIn,
            lowPowerSetting = readLowPowerSetting(context),
            powerSaveMode = pm?.isPowerSaveMode == true,
            masterSyncAutomatically = readMasterSync()
        )
    }

    /** Estado aplicado persistido; null si no hay nada aplicado por nosotros. */
    fun appliedState(context: Context): Doze250.AppliedState? =
        Doze250.AppliedState.decode(
            prefs(context).getString(KEY_APPLIED, null)
        )?.takeIf { it.anyApplied }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun saveApplied(context: Context, state: Doze250.AppliedState) {
        // commit() síncrono a propósito: si el proceso muere justo
        // después de forzar doze, el estado original ya está en disco.
        prefs(context).edit().putString(KEY_APPLIED, state.encode()).commit()
    }

    private fun clearApplied(context: Context) {
        prefs(context).edit().remove(KEY_APPLIED).commit()
    }

    // ---- Entradas principales (las llama el integrador) ----

    suspend fun onScreenOff(
        context: Context,
        config: Doze250.Config
    ): DozeActionResult = handle(context, config, Doze250.Trigger.PANTALLA_APAGADA)

    /** Restaurar al desbloquear (ACTION_USER_PRESENT). */
    suspend fun onUserPresent(
        context: Context,
        config: Doze250.Config
    ): DozeActionResult = handle(context, config, Doze250.Trigger.DESBLOQUEO)

    suspend fun onScreenOn(
        context: Context,
        config: Doze250.Config
    ): DozeActionResult = handle(context, config, Doze250.Trigger.PANTALLA_ENCENDIDA)

    suspend fun onChargingChanged(
        context: Context,
        config: Doze250.Config,
        chargingOrPlugged: Boolean
    ): DozeActionResult = handle(
        context,
        config,
        if (chargingOrPlugged) {
            Doze250.Trigger.EMPEZO_A_CARGAR
        } else {
            Doze250.Trigger.RECONCILE_MONITOR
        }
    )

    /**
     * Red de seguridad al abrir la app / despertar / tick del monitor /
     * arranque: si quedó algo aplicado y ya no debe estarlo (desbloqueo
     * perdido, monitor muerto, reinicio, tope de tiempo), lo restaura;
     * si la pantalla está apagada y se perdió el evento, lo aplica; si
     * el doze aplicado salió a mantenimiento, decide reforzar.
     */
    suspend fun reconcile(
        context: Context,
        config: Doze250.Config,
        trigger: Doze250.Trigger = Doze250.Trigger.RECONCILE_APERTURA
    ): DozeActionResult = handle(context, config, trigger)

    /** Desactiva todo y restaura el estado original, sea cual sea la config. */
    suspend fun disableAll(context: Context): DozeActionResult =
        handle(context, Doze250.Config(), Doze250.Trigger.CONFIG_DESACTIVADA)

    /**
     * Salida de emergencia: si hay estado guardado, restaura todo como
     * [disableAll]; si no lo hay pero el doze quedó forzado por otra
     * vía, intenta unforce. No toca ahorro/sincronización sin conocer
     * su estado original.
     */
    suspend fun emergencyUnforce(context: Context): DozeActionResult =
        mutex.withLock {
            if (appliedState(context) != null) {
                handleLocked(
                    context,
                    Doze250.Config(),
                    Doze250.Trigger.CONFIG_DESACTIVADA
                )
            } else {
                val out = shell(context, Doze250.CMD_UNFORCE)
                val outcome = if (Doze250.isShellFailure(out)) {
                    shellFailureOutcome(context, out)
                } else {
                    DozeFeatureOutcome.RESTAURADO
                }
                DozeActionResult(
                    decision = Doze250.Decision(
                        restoreQuickDoze = true,
                        clearAppliedState = true,
                        reason = Doze250.Reason.CONFIG_DESACTIVADA
                    ),
                    powerSaver = DozeFeatureOutcome.NO_APLICA,
                    sync = DozeFeatureOutcome.NO_APLICA,
                    quickDoze = outcome,
                    message = if (outcome == DozeFeatureOutcome.RESTAURADO) {
                        "Doze forzado retirado. Si el ahorro o la " +
                            "sincronización quedaron cambiados por otra " +
                            "vía, Baterion no conoce su estado original " +
                            "y no los ha tocado."
                    } else {
                        "No se pudo retirar el doze forzado: hace falta " +
                            "Shizuku activo y autorizado. Reiniciar el " +
                            "teléfono también lo retira."
                    },
                    appliedState = null
                )
            }
        }

    private suspend fun handle(
        context: Context,
        config: Doze250.Config,
        trigger: Doze250.Trigger
    ): DozeActionResult = mutex.withLock { handleLocked(context, config, trigger) }

    private data class Step(
        val outcome: DozeFeatureOutcome,
        val state: Doze250.AppliedState,
        val detail: String = ""
    )

    private suspend fun handleLocked(
        context: Context,
        config: Doze250.Config,
        trigger: Doze250.Trigger
    ): DozeActionResult {
        val now = System.currentTimeMillis()
        val applied = appliedState(context)
        val snap = snapshot(context)
        val decision = Doze250.decide(config, applied, snap, trigger, now)
        val details = mutableListOf<String>()

        var powerOutcome = defaultOutcome(
            config.powerSaverOnScreenOff, applied?.powerSaverByUs == true
        )
        var syncOutcome = defaultOutcome(
            config.syncOffOnScreenOff, applied?.syncOffByUs == true
        )
        var dozeOutcome = defaultOutcome(
            config.quickDozeOn, applied?.quickDozeByUs == true
        )
        var state: Doze250.AppliedState? = applied

        if (decision.anyApply) {
            // Freno de reintentos solo para reconcile/tick: el evento
            // real de pantalla apagada siempre intenta al momento.
            val lastAttempt = prefs(context).getLong(KEY_LAST_APPLY_ATTEMPT, 0L)
            if (trigger == Doze250.Trigger.RECONCILE_MONITOR &&
                now - lastAttempt < RETRY_THROTTLE_MS
            ) {
                return result(
                    decision, powerOutcome, syncOutcome, dozeOutcome,
                    listOf("Reintento en espera para no despertar el teléfono seguido."),
                    state
                )
            }
            prefs(context).edit()
                .putLong(KEY_LAST_APPLY_ATTEMPT, now).commit()

            // Originales guardados ANTES de tocar nada.
            var planned = Doze250.planAppliedState(
                config = config,
                snapshot = snap,
                nowMs = now,
                deviceIdleWasEnabled = null,
                deviceIdleConstantsOriginal = readDeviceIdleConstants(context)
            )
            saveApplied(context, planned)

            // Doze el último: forzar idle puede suspender este proceso.
            if (decision.applyPowerSaver) {
                val step = applyPowerSaver(context, planned)
                powerOutcome = step.outcome
                planned = step.state
                if (step.detail.isNotEmpty()) details += step.detail
                saveApplied(context, planned)
            }
            if (decision.applySyncOff) {
                val step = applySyncOff(planned)
                syncOutcome = step.outcome
                planned = step.state
                if (step.detail.isNotEmpty()) details += step.detail
                saveApplied(context, planned)
            }
            if (decision.applyQuickDoze) {
                val step = applyQuickDoze(context, config, planned)
                dozeOutcome = step.outcome
                planned = step.state
                if (step.detail.isNotEmpty()) details += step.detail
            }
            state = if (planned.anyApplied) {
                saveApplied(context, planned)
                planned
            } else {
                clearApplied(context)
                null
            }
            return result(
                decision, powerOutcome, syncOutcome, dozeOutcome, details, state
            )
        }

        if (decision.anyRestore && applied != null) {
            var current = applied
            // Doze el primero: salir de idle antes de tocar lo demás.
            if (decision.restoreQuickDoze) {
                val step = restoreQuickDoze(context, current, trigger)
                dozeOutcome = step.outcome
                current = step.state
                if (step.detail.isNotEmpty()) details += step.detail
                saveApplied(context, current)
            }
            if (decision.restoreSync) {
                val step = restoreSync(current)
                syncOutcome = step.outcome
                current = step.state
                if (step.detail.isNotEmpty()) details += step.detail
                saveApplied(context, current)
            }
            if (decision.restorePowerSaver) {
                val step = restorePowerSaver(context, current)
                powerOutcome = step.outcome
                current = step.state
                if (step.detail.isNotEmpty()) details += step.detail
            }
            state = if (current.anyApplied) {
                // Queda algo sin restaurar (p. ej. Shizuku caído): se
                // conserva el estado para que reconcile lo reintente.
                saveApplied(context, current)
                current
            } else {
                clearApplied(context)
                null
            }
            return result(
                decision, powerOutcome, syncOutcome, dozeOutcome, details, state
            )
        }

        // Sin aplicar ni restaurar: vigilar mantenimiento y reintentar
        // lo que quedó sin aplicar (p. ej. Shizuku volvió) con freno.
        if (applied != null && !snap.screenOn) {
            val watched = watchMaintenanceAndRetry(
                context, config, applied, snap, now
            )
            state = watched.state
            watched.dozeOutcome?.let { dozeOutcome = it }
            watched.powerOutcome?.let { powerOutcome = it }
            watched.syncOutcome?.let { syncOutcome = it }
            details += watched.details
        }

        return result(
            decision, powerOutcome, syncOutcome, dozeOutcome, details, state
        )
    }

    private fun defaultOutcome(
        enabledInConfig: Boolean,
        appliedByUs: Boolean
    ): DozeFeatureOutcome = when {
        appliedByUs -> DozeFeatureOutcome.SIN_CAMBIO
        enabledInConfig -> DozeFeatureOutcome.SIN_CAMBIO
        else -> DozeFeatureOutcome.NO_APLICA
    }

    private fun result(
        decision: Doze250.Decision,
        powerOutcome: DozeFeatureOutcome,
        syncOutcome: DozeFeatureOutcome,
        dozeOutcome: DozeFeatureOutcome,
        details: List<String>,
        state: Doze250.AppliedState?
    ): DozeActionResult {
        val message = buildString {
            append(decision.reason.labelEs)
            append(".")
            for (detail in details.filter { it.isNotBlank() }) {
                append(" ")
                append(detail)
            }
        }
        return DozeActionResult(
            decision = decision,
            powerSaver = powerOutcome,
            sync = syncOutcome,
            quickDoze = dozeOutcome,
            message = message,
            appliedState = state
        )
    }

    private data class WatchResult(
        val state: Doze250.AppliedState?,
        val powerOutcome: DozeFeatureOutcome? = null,
        val syncOutcome: DozeFeatureOutcome? = null,
        val dozeOutcome: DozeFeatureOutcome? = null,
        val details: List<String> = emptyList()
    )

    /**
     * Con pantalla apagada y algo aplicado: si el doze salió a
     * mantenimiento/activo, reforzar según configuración; si alguna
     * función activada no llegó a aplicarse, reintentarla. Todo con
     * freno para no atar Shizuku ni despertar el teléfono seguido; en
     * doze profundo el propio sistema suspende el tick hasta la
     * ventana de mantenimiento, que es cuando esto puede correr.
     */
    private suspend fun watchMaintenanceAndRetry(
        context: Context,
        config: Doze250.Config,
        applied: Doze250.AppliedState,
        snap: Doze250.Snapshot,
        now: Long
    ): WatchResult {
        val chargingBlock = config.ignoreWhileCharging &&
            (snap.charging || snap.pluggedIn)
        if (chargingBlock) return WatchResult(applied)
        if (now - applied.lastDozeCheckAtMs < DOZE_CHECK_THROTTLE_MS) {
            return WatchResult(applied)
        }

        var current = applied.copy(lastDozeCheckAtMs = now)
        val details = mutableListOf<String>()
        var powerOutcome: DozeFeatureOutcome? = null
        var syncOutcome: DozeFeatureOutcome? = null
        var dozeOutcome: DozeFeatureOutcome? = null

        // Reintentos de lo no aplicado (baratos: primero se relee).
        if (config.powerSaverOnScreenOff && !current.powerSaverByUs &&
            readLowPowerSetting(context) != 1
        ) {
            // Original = el de ahora, antes de reintentar: si el
            // ahorro era del usuario y lo apagó, no se le reenciende
            // al desbloquear por un original viejo.
            val step = applyPowerSaver(
                context,
                current.copy(
                    powerSaverByUs = true,
                    lowPowerOriginal = readLowPowerSetting(context)
                )
            )
            powerOutcome = step.outcome
            current = step.state.copy(lastDozeCheckAtMs = now)
            if (step.detail.isNotEmpty()) details += step.detail
        }
        if (config.syncOffOnScreenOff && !current.syncOffByUs &&
            readMasterSync() == true
        ) {
            val step = applySyncOff(
                current.copy(syncOffByUs = true, masterSyncOriginal = true)
            )
            syncOutcome = step.outcome
            current = step.state.copy(lastDozeCheckAtMs = now)
            if (step.detail.isNotEmpty()) details += step.detail
        }
        if (config.quickDozeOn && !current.quickDozeByUs) {
            val provisional = current.copy(
                quickDozeByUs = true,
                constantsChangedByUs = true,
                deviceIdleConstantsOriginal =
                    current.deviceIdleConstantsOriginal
                        ?: readDeviceIdleConstants(context),
                forcedAtMs = now
            )
            saveApplied(context, provisional)
            val step = applyQuickDoze(context, config, provisional)
            dozeOutcome = step.outcome
            current = step.state.copy(lastDozeCheckAtMs = now)
            if (step.detail.isNotEmpty()) details += step.detail
        }

        // Vigilancia de mantenimiento del doze ya aplicado.
        if (current.quickDozeByUs) {
            val deepState = Doze250.parseStateOutput(
                shell(context, Doze250.CMD_GET_DEEP)
            )
            if (deepState != null) {
                current = current.copy(
                    maintenanceSeenAtMs = when {
                        deepState == "IDLE_MAINTENANCE" &&
                            current.maintenanceSeenAtMs == 0L -> now
                        deepState != "IDLE_MAINTENANCE" -> 0L
                        else -> current.maintenanceSeenAtMs
                    }
                )
                val action = Doze250.maintenanceDecision(
                    config, current, snap.copy(dozeState = deepState), now
                )
                if (action == Doze250.MaintenanceAction.REFORZAR) {
                    val out = shell(context, Doze250.CMD_FORCE_IDLE)
                    if (Doze250.isShellFailure(out)) {
                        dozeOutcome = shellFailureOutcome(context, out)
                        details += "El sistema salió de doze ($deepState) y " +
                            "no se pudo volver a forzar sin Shizuku."
                    } else {
                        dozeOutcome = DozeFeatureOutcome.APLICADO
                        current = current.copy(
                            forcedAtMs = now,
                            maintenanceSeenAtMs = 0L
                        )
                        details += "Ventana de mantenimiento cerrada: " +
                            "doze forzado de nuevo."
                    }
                }
            }
        }

        val finalState = if (current.anyApplied) {
            saveApplied(context, current)
            current
        } else {
            clearApplied(context)
            null
        }
        return WatchResult(
            finalState, powerOutcome, syncOutcome, dozeOutcome, details
        )
    }

    // ---- 6a. Ahorro de energía (low_power) ----

    private fun readLowPowerSetting(context: Context): Int? = try {
        Settings.Global.getString(context.contentResolver, "low_power")
            ?.toIntOrNull()
    } catch (e: Exception) {
        null
    }

    private suspend fun ensureWriteSecureSettings(context: Context): Boolean =
        ChargeLimit.hasPermission(context) ||
            ChargeLimit.grantViaShizuku(context)

    /** Escribe low_power por Settings y, si no queda, por shell. */
    private suspend fun writeLowPower(context: Context, on: Boolean): Boolean {
        val value = if (on) 1 else 0
        if (ensureWriteSecureSettings(context)) {
            try {
                Settings.Global.putInt(
                    context.contentResolver, "low_power", value
                )
            } catch (e: Exception) { /* se intenta por shell abajo */ }
        }
        if (readLowPowerSetting(context) == value) return true
        val out = shell(context, Doze250.cmdPutLowPower(on))
        return !Doze250.isShellFailure(out) &&
            readLowPowerSetting(context) == value
    }

    private suspend fun applyPowerSaver(
        context: Context,
        state: Doze250.AppliedState
    ): Step {
        if (readLowPowerSetting(context) == 1) {
            return Step(
                DozeFeatureOutcome.YA_ESTABA_ASI,
                state.copy(powerSaverByUs = false),
                "El ahorro de energía ya estaba activado por ti: no se " +
                    "apagará al desbloquear."
            )
        }
        if (!writeLowPower(context, true)) {
            val outcome = if (availability(context) != DozeShellAvailability.LISTO &&
                !ChargeLimit.hasPermission(context)
            ) {
                DozeFeatureOutcome.SIN_SHIZUKU
            } else {
                DozeFeatureOutcome.SIN_PERMISO
            }
            return Step(
                outcome,
                state.copy(powerSaverByUs = false),
                "No se pudo activar el ahorro de energía: falta el " +
                    "permiso vía Shizuku o este teléfono no acepta la " +
                    "clave low_power."
            )
        }
        // El ajuste puede tardar un instante en reflejarse en el modo.
        delay(400L)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return if (pm?.isPowerSaveMode == true) {
            Step(
                DozeFeatureOutcome.APLICADO,
                state.copy(powerSaverByUs = true),
                "Ahorro de energía activado y confirmado por el sistema."
            )
        } else {
            Step(
                DozeFeatureOutcome.NO_CONFIRMADO,
                state.copy(powerSaverByUs = true),
                "Se escribió low_power=1 pero el sistema no confirma " +
                    "ahorro activo. En Samsung One UI el ahorro propio " +
                    "puede exigir activarlo en Ajustes/panel rápido o " +
                    "un servicio de accesibilidad; Baterion no usa " +
                    "accesibilidad, así que no se afirma que quedó activo."
            )
        }
    }

    private suspend fun restorePowerSaver(
        context: Context,
        state: Doze250.AppliedState
    ): Step {
        val target = state.lowPowerOriginal ?: 0
        return if (writeLowPower(context, target == 1)) {
            Step(
                DozeFeatureOutcome.RESTAURADO,
                state.copy(powerSaverByUs = false),
                "Ahorro de energía restaurado a como estaba."
            )
        } else {
            Step(
                DozeFeatureOutcome.SIN_PERMISO,
                state,
                "No se pudo restaurar el ahorro de energía; se " +
                    "reintentará al abrir Baterion. También puedes " +
                    "apagarlo en Ajustes → Batería."
            )
        }
    }

    // ---- 6b. Sincronización automática (master sync) ----

    private fun readMasterSync(): Boolean? = try {
        ContentResolver.getMasterSyncAutomatically()
    } catch (e: SecurityException) {
        null
    } catch (e: Exception) {
        null
    }

    private fun applySyncOff(state: Doze250.AppliedState): Step {
        val current = readMasterSync()
        if (current == false) {
            return Step(
                DozeFeatureOutcome.YA_ESTABA_ASI,
                state.copy(syncOffByUs = false),
                "La sincronización automática ya estaba desactivada " +
                    "por ti: no se activará al desbloquear."
            )
        }
        if (current == null) {
            return Step(
                DozeFeatureOutcome.SIN_PERMISO,
                state.copy(syncOffByUs = false),
                syncPermissionDetail()
            )
        }
        return try {
            ContentResolver.setMasterSyncAutomatically(false)
            if (readMasterSync() == false) {
                Step(
                    DozeFeatureOutcome.APLICADO,
                    state.copy(syncOffByUs = true),
                    "Sincronización automática desactivada con la " +
                        "pantalla apagada."
                )
            } else {
                Step(
                    DozeFeatureOutcome.NO_CONFIRMADO,
                    state.copy(syncOffByUs = true),
                    "Se pidió desactivar la sincronización automática " +
                        "pero el sistema no lo confirma al releer."
                )
            }
        } catch (e: SecurityException) {
            Step(
                DozeFeatureOutcome.SIN_PERMISO,
                state.copy(syncOffByUs = false),
                syncPermissionDetail()
            )
        }
    }

    private fun restoreSync(state: Doze250.AppliedState): Step {
        val target = state.masterSyncOriginal ?: true
        return try {
            ContentResolver.setMasterSyncAutomatically(target)
            if (readMasterSync() == target) {
                Step(
                    DozeFeatureOutcome.RESTAURADO,
                    state.copy(syncOffByUs = false),
                    "Sincronización automática restaurada a como estaba."
                )
            } else {
                Step(
                    DozeFeatureOutcome.NO_CONFIRMADO,
                    state,
                    "Se pidió restaurar la sincronización automática " +
                        "pero el sistema no lo confirma; se reintentará."
                )
            }
        } catch (e: SecurityException) {
            Step(
                DozeFeatureOutcome.SIN_PERMISO,
                state,
                syncPermissionDetail() +
                    " La sincronización sigue desactivada hasta " +
                    "restaurarla o activarla en Ajustes → Cuentas."
            )
        }
    }

    private fun syncPermissionDetail(): String =
        "Android no deja tocar la sincronización automática: faltan " +
            "READ_SYNC_SETTINGS/WRITE_SYNC_SETTINGS en el manifiesto " +
            "(permisos normales de instalación). Sin eso no se toca nada."

    // ---- 7. Doze rápido (dumpsys deviceidle + constantes) ----

    private fun readDeviceIdleConstants(context: Context): String? = try {
        Settings.Global.getString(
            context.contentResolver, "device_idle_constants"
        )?.takeIf { it.isNotBlank() && it != "null" }
    } catch (e: Exception) {
        null
    }

    /**
     * Escribe device_idle_constants (null = borrar la clave, que es
     * como estaba si no existía) por Settings o por shell, y confirma
     * releyendo. Comparación por mapa parseado: el sistema puede
     * guardar la cadena tal cual o reordenada.
     */
    private suspend fun writeDeviceIdleConstants(
        context: Context,
        value: String?
    ): Boolean {
        if (ensureWriteSecureSettings(context)) {
            try {
                Settings.Global.putString(
                    context.contentResolver, "device_idle_constants", value
                )
            } catch (e: Exception) { /* shell abajo */ }
        }
        if (constantsMatch(readDeviceIdleConstants(context), value)) return true
        val command = if (value == null) {
            Doze250.CMD_DELETE_DEVICE_IDLE_CONSTANTS
        } else {
            Doze250.cmdPutDeviceIdleConstants(value) ?: return false
        }
        val out = shell(context, command)
        return !Doze250.isShellFailure(out) &&
            constantsMatch(readDeviceIdleConstants(context), value)
    }

    private fun constantsMatch(current: String?, expected: String?): Boolean =
        Doze250.parseDeviceIdleConstants(current) ==
            Doze250.parseDeviceIdleConstants(expected)

    private suspend fun applyQuickDoze(
        context: Context,
        config: Doze250.Config,
        state: Doze250.AppliedState
    ): Step {
        val overrides = Doze250.deviceIdleConstantOverrides(config)
            ?: return Step(
                DozeFeatureOutcome.ERROR,
                state.copy(quickDozeByUs = false, constantsChangedByUs = false),
                "Intervalo de mantenimiento inválido " +
                    "(${config.maintenanceIntervalMinutes} min; válido " +
                    "5 a 1440): no se forzó doze con un intervalo inventado."
            )

        val dump = shell(context, Doze250.CMD_DUMP)
        if (Doze250.isShellFailure(dump)) {
            return Step(
                shellFailureOutcome(context, dump),
                state.copy(quickDozeByUs = false, constantsChangedByUs = false),
                shellFailureDetail(context, dump, "forzar doze")
            )
        }
        val info = Doze250.parseDeviceIdleDump(dump)
        var current = state.copy(
            deviceIdleWasEnabled = info.enabled ?: state.deviceIdleWasEnabled
        )

        if (info.enabled == false) {
            val enableOut = shell(context, Doze250.CMD_ENABLE)
            if (Doze250.isShellFailure(enableOut)) {
                return Step(
                    shellFailureOutcome(context, enableOut),
                    current.copy(
                        quickDozeByUs = false, constantsChangedByUs = false
                    ),
                    "El controlador de doze estaba desactivado y no se " +
                        "pudo activar vía Shizuku."
                )
            }
        }

        val merged = Doze250.mergeDeviceIdleConstants(
            current.deviceIdleConstantsOriginal, overrides
        )
        val constantsOk = writeDeviceIdleConstants(context, merged)
        current = current.copy(constantsChangedByUs = constantsOk)

        val forceOut = shell(context, Doze250.CMD_FORCE_IDLE)
        if (Doze250.isShellFailure(forceOut)) {
            // No dejar constantes cambiadas si el doze no se forzó.
            if (constantsOk) {
                writeDeviceIdleConstants(
                    context, current.deviceIdleConstantsOriginal
                )
            }
            if (info.enabled == false) shell(context, Doze250.CMD_DISABLE)
            return Step(
                shellFailureOutcome(context, forceOut),
                current.copy(
                    quickDozeByUs = false, constantsChangedByUs = false
                ),
                shellFailureDetail(context, forceOut, "forzar doze")
            )
        }

        val forced = Doze250.parseForceOutput(
            shell(context, Doze250.CMD_GET_FORCE)
        )
        current = current.copy(
            quickDozeByUs = true,
            forcedAtMs = System.currentTimeMillis()
        )
        val maintenanceDetail = when (config.maintenanceMode) {
            Doze250.MaintenanceMode.SIN_MANTENIMIENTO ->
                "Sin mantenimiento en la práctica: primera ventana " +
                    "empujada a 24 h y refuerzo si el sistema sale de " +
                    "doze. Alarmas exactas, llamadas y apps en lista " +
                    "blanca pueden seguir despertando el teléfono."
            Doze250.MaintenanceMode.INTERVALO ->
                "Ventana de mantenimiento cada " +
                    "${config.maintenanceIntervalMinutes} min según " +
                    "las constantes del sistema."
        }
        return when {
            forced == true && constantsOk -> Step(
                DozeFeatureOutcome.APLICADO, current,
                "Doze forzado y confirmado por el sistema. $maintenanceDetail"
            )
            forced == true && !constantsOk -> Step(
                DozeFeatureOutcome.NO_CONFIRMADO, current,
                "Doze forzado y confirmado, pero no se pudieron fijar " +
                    "las constantes de mantenimiento: el intervalo " +
                    "será el de fábrica."
            )
            forced == false -> Step(
                DozeFeatureOutcome.NO_CONFIRMADO, current,
                "Se pidió force-idle pero el sistema dice que no está " +
                    "forzado al releer. Se intentará retirar igual al " +
                    "desbloquear."
            )
            else -> Step(
                DozeFeatureOutcome.NO_CONFIRMADO, current,
                "Se pidió force-idle pero no se pudo verificar el " +
                    "estado forzado. Se intentará retirar igual al " +
                    "desbloquear."
            )
        }
    }

    private suspend fun restoreQuickDoze(
        context: Context,
        state: Doze250.AppliedState,
        trigger: Doze250.Trigger
    ): Step {
        val unforceOut = shell(context, Doze250.CMD_UNFORCE)
        if (Doze250.isShellFailure(unforceOut)) {
            // Tras reiniciar, force-idle ya no existe aunque Shizuku
            // siga caído: esa parte se da por restaurada y solo quedan
            // las constantes por devolver.
            if (trigger == Doze250.Trigger.ARRANQUE) {
                val constantsStep = restoreConstantsOnly(context, state)
                return Step(
                    constantsStep.outcome,
                    constantsStep.state.copy(quickDozeByUs = false),
                    "Tras el reinicio el doze forzado ya no existe. " +
                        constantsStep.detail
                )
            }
            return Step(
                shellFailureOutcome(context, unforceOut),
                state,
                "No se pudo retirar el doze forzado sin Shizuku: las " +
                    "apps en segundo plano seguirán restringidas hasta " +
                    "que Shizuku vuelva o reinicies el teléfono. Se " +
                    "reintentará al abrir Baterion."
            )
        }

        val stillForced = Doze250.parseForceOutput(
            shell(context, Doze250.CMD_GET_FORCE)
        )
        if (stillForced == true) {
            return Step(
                DozeFeatureOutcome.NO_CONFIRMADO,
                state,
                "Se pidió retirar el doze forzado pero el sistema " +
                    "sigue marcándolo forzado; se reintentará."
            )
        }

        var current = state.copy(
            quickDozeByUs = false,
            forcedAtMs = 0L,
            maintenanceSeenAtMs = 0L
        )
        val details = mutableListOf("Doze forzado retirado.")

        if (current.constantsChangedByUs) {
            val constantsOk = writeDeviceIdleConstants(
                context, current.deviceIdleConstantsOriginal
            )
            if (constantsOk) {
                current = current.copy(constantsChangedByUs = false)
                details += "Constantes de mantenimiento restauradas."
            } else {
                details += "No se pudieron restaurar las constantes " +
                    "de mantenimiento; se reintentará al abrir Baterion."
                return Step(
                    DozeFeatureOutcome.NO_CONFIRMADO,
                    current,
                    details.joinToString(" ")
                )
            }
        }

        if (current.deviceIdleWasEnabled == false) {
            // Estaba desactivado antes de nosotros: devolverlo así.
            // Si falla, queda activado, que es el estado de fábrica.
            val disableOut = shell(context, Doze250.CMD_DISABLE)
            if (Doze250.isShellFailure(disableOut)) {
                details += "El controlador de doze quedó activado " +
                    "(estado normal de Android) aunque antes estaba " +
                    "desactivado."
            }
        }

        return Step(
            DozeFeatureOutcome.RESTAURADO,
            current,
            details.joinToString(" ")
        )
    }

    private suspend fun restoreConstantsOnly(
        context: Context,
        state: Doze250.AppliedState
    ): Step {
        if (!state.constantsChangedByUs) {
            return Step(DozeFeatureOutcome.RESTAURADO, state, "")
        }
        val ok = writeDeviceIdleConstants(
            context, state.deviceIdleConstantsOriginal
        )
        return if (ok) {
            Step(
                DozeFeatureOutcome.RESTAURADO,
                state.copy(constantsChangedByUs = false),
                "Constantes de mantenimiento restauradas."
            )
        } else {
            Step(
                DozeFeatureOutcome.NO_CONFIRMADO,
                state,
                "Constantes de mantenimiento aún sin restaurar; se " +
                    "reintentará al abrir Baterion."
            )
        }
    }

    // ---- Shell / Shizuku ----

    fun availability(context: Context): DozeShellAvailability =
        when (WakelockReader.state(context)) {
            WakelockState.LISTO -> DozeShellAvailability.LISTO
            WakelockState.NO_INSTALADO -> DozeShellAvailability.NO_INSTALADO
            WakelockState.NO_ACTIVO -> DozeShellAvailability.NO_ACTIVO
            WakelockState.SIN_AUTORIZAR -> DozeShellAvailability.SIN_AUTORIZAR
            else -> DozeShellAvailability.ERROR
        }

    private fun availabilityDetail(availability: DozeShellAvailability): String =
        when (availability) {
            DozeShellAvailability.LISTO -> "Shizuku listo."
            DozeShellAvailability.NO_INSTALADO ->
                "Shizuku no está instalado: sin él no hay doze forzado " +
                    "ni lista blanca."
            DozeShellAvailability.NO_ACTIVO ->
                "Shizuku está instalado pero no activo: actívalo y " +
                    "vuelve a intentarlo."
            DozeShellAvailability.SIN_AUTORIZAR ->
                "Shizuku está activo pero Baterion no está autorizado " +
                    "en Shizuku."
            DozeShellAvailability.ERROR ->
                "No se pudo comprobar el estado de Shizuku."
        }

    private suspend fun shell(context: Context, command: String): String =
        WakelockReader.shell(context, command)

    private fun shellFailureOutcome(
        context: Context,
        output: String
    ): DozeFeatureOutcome = when {
        Doze250.isWhitelistMissing(output) ->
            DozeFeatureOutcome.FALTA_LISTA_BLANCA
        availability(context) != DozeShellAvailability.LISTO ->
            DozeFeatureOutcome.SIN_SHIZUKU
        else -> DozeFeatureOutcome.ERROR
    }

    private fun shellFailureDetail(
        context: Context,
        output: String,
        actionEs: String
    ): String = when {
        Doze250.isWhitelistMissing(output) ->
            "No se pudo $actionEs: el comando aún no está en la lista " +
                "blanca de Shizuku de esta versión (falta ampliarla en " +
                "WakelockUserService). No se aplicó nada de doze."
        availability(context) != DozeShellAvailability.LISTO ->
            "No se pudo $actionEs. " +
                availabilityDetail(availability(context))
        else ->
            "No se pudo $actionEs: el sistema rechazó el comando " +
                "de doze en este teléfono."
    }

    // ---- Lista blanca de doze: ver y gestionar ----

    /**
     * Apps exentas de doze según `dumpsys deviceidle whitelist`
     * (sistema, sistema excepto doze y añadidas por el usuario).
     * Sin Shizuku la lista queda vacía y se dice por qué.
     */
    suspend fun readWhitelist(context: Context): WhitelistResult {
        val availability = availability(context)
        if (availability != DozeShellAvailability.LISTO) {
            return WhitelistResult(
                availability,
                DozeReadOutcome.SIN_SHIZUKU,
                message = availabilityDetail(availability)
            )
        }
        val out = shell(context, Doze250.CMD_WHITELIST)
        if (Doze250.isShellFailure(out)) {
            return WhitelistResult(
                availability,
                if (Doze250.isWhitelistMissing(out)) {
                    DozeReadOutcome.FALTA_LISTA_BLANCA
                } else {
                    DozeReadOutcome.ERROR
                },
                message = shellFailureDetail(
                    context, out, "leer la lista blanca de doze"
                )
            )
        }
        val entries = Doze250.parseWhitelistOutput(out)
        return WhitelistResult(
            availability,
            if (entries.isEmpty()) DozeReadOutcome.SIN_DATOS else DozeReadOutcome.OK,
            entries,
            if (entries.isEmpty()) {
                "El sistema no devolvió ninguna app en la lista blanca " +
                    "de doze (o este fabricante no la imprime así)."
            } else {
                "${entries.size} apps exentas de doze según el sistema."
            }
        )
    }

    /**
     * Añade/quita una app de la lista blanca de usuario
     * (`whitelist +paquete` / `-paquete`) y confirma releyendo la
     * lista. Las entradas del sistema no se pueden quitar así y se
     * dice; añadir una app que el sistema ya exime es YA_ESTABA_ASI.
     */
    suspend fun setWhitelisted(
        context: Context,
        packageName: String,
        whitelisted: Boolean
    ): WhitelistChangeResult = mutex.withLock {
        if (!Doze250.isValidPackageName(packageName)) {
            return@withLock WhitelistChangeResult(
                DozeFeatureOutcome.ERROR,
                message = "«$packageName» no es un nombre de paquete válido."
            )
        }
        val before = readWhitelist(context)
        if (before.outcome != DozeReadOutcome.OK &&
            before.outcome != DozeReadOutcome.SIN_DATOS
        ) {
            return@withLock WhitelistChangeResult(
                when (before.outcome) {
                    DozeReadOutcome.FALTA_LISTA_BLANCA ->
                        DozeFeatureOutcome.FALTA_LISTA_BLANCA
                    DozeReadOutcome.SIN_SHIZUKU ->
                        DozeFeatureOutcome.SIN_SHIZUKU
                    else -> DozeFeatureOutcome.ERROR
                },
                before.entries,
                before.message
            )
        }
        val existing = before.entries.filter { it.packageName == packageName }
        if (whitelisted && existing.isNotEmpty()) {
            return@withLock WhitelistChangeResult(
                DozeFeatureOutcome.YA_ESTABA_ASI,
                before.entries,
                "$packageName ya estaba exenta de doze " +
                    "(${existing.first().kind.labelEs.lowercase()})."
            )
        }
        if (!whitelisted && existing.isEmpty()) {
            return@withLock WhitelistChangeResult(
                DozeFeatureOutcome.YA_ESTABA_ASI,
                before.entries,
                "$packageName no estaba en la lista blanca de doze."
            )
        }
        if (!whitelisted && existing.none { it.removable }) {
            return@withLock WhitelistChangeResult(
                DozeFeatureOutcome.ERROR,
                before.entries,
                "$packageName está exenta por el sistema " +
                    "(${existing.first().kind.labelEs.lowercase()}): " +
                    "esa exención no se puede quitar con la lista " +
                    "blanca de usuario."
            )
        }

        val command = if (whitelisted) {
            Doze250.cmdWhitelistAdd(packageName)
        } else {
            Doze250.cmdWhitelistRemove(packageName)
        } ?: return@withLock WhitelistChangeResult(
            DozeFeatureOutcome.ERROR,
            before.entries,
            "«$packageName» no es un nombre de paquete válido."
        )
        val out = shell(context, command)
        if (Doze250.isShellFailure(out)) {
            return@withLock WhitelistChangeResult(
                shellFailureOutcome(context, out),
                before.entries,
                shellFailureDetail(
                    context, out,
                    if (whitelisted) {
                        "añadir $packageName a la lista blanca"
                    } else {
                        "quitar $packageName de la lista blanca"
                    }
                )
            )
        }

        val after = readWhitelist(context)
        val afterEntries = after.entries.filter { it.packageName == packageName }
        val confirmed = if (whitelisted) {
            afterEntries.isNotEmpty()
        } else {
            afterEntries.none { it.removable }
        }
        val selfWarning = if (whitelisted &&
            packageName == context.packageName
        ) {
            " Ojo: Baterion en lista blanca no entrará en doze y " +
                "gastará más en reposo."
        } else {
            ""
        }
        WhitelistChangeResult(
            if (confirmed) {
                DozeFeatureOutcome.APLICADO
            } else {
                DozeFeatureOutcome.NO_CONFIRMADO
            },
            after.entries,
            when {
                confirmed && whitelisted ->
                    "$packageName añadida a la lista blanca de doze y " +
                        "confirmado al releer.$selfWarning"
                confirmed && afterEntries.isNotEmpty() ->
                    "$packageName quitada de la lista blanca de " +
                        "usuario, pero el sistema la sigue eximiendo " +
                        "(${afterEntries.first().kind.labelEs.lowercase()})."
                confirmed ->
                    "$packageName quitada de la lista blanca de doze " +
                        "y confirmado al releer."
                else ->
                    "Se pidió el cambio en la lista blanca pero no se " +
                        "confirma al releerla."
            }
        )
    }

    // ---- Estado y registros recientes de doze ----

    /** Dump completo parseado: estado, forzado, lista blanca, historial. */
    suspend fun readDeviceIdle(context: Context): DeviceIdleResult {
        val availability = availability(context)
        if (availability != DozeShellAvailability.LISTO) {
            return DeviceIdleResult(
                availability,
                DozeReadOutcome.SIN_SHIZUKU,
                message = availabilityDetail(availability)
            )
        }
        val out = shell(context, Doze250.CMD_DUMP)
        if (Doze250.isShellFailure(out)) {
            return DeviceIdleResult(
                availability,
                if (Doze250.isWhitelistMissing(out)) {
                    DozeReadOutcome.FALTA_LISTA_BLANCA
                } else {
                    DozeReadOutcome.ERROR
                },
                message = shellFailureDetail(
                    context, out, "leer el estado de doze"
                )
            )
        }
        val info = Doze250.parseDeviceIdleDump(out)
        val hasData = info.state != null || info.lightState != null ||
            info.forceIdle != null || info.enabled != null
        return DeviceIdleResult(
            availability,
            if (hasData) DozeReadOutcome.OK else DozeReadOutcome.SIN_DATOS,
            info,
            if (hasData) {
                "Estado de doze leído del sistema: profundo " +
                    "${info.state ?: "?"}, ligero ${info.lightState ?: "?"}" +
                    if (info.forceIdle == true) ", forzado." else "."
            } else {
                "El sistema devolvió el dump de doze pero sin los " +
                    "campos conocidos en este fabricante/versión."
            }
        )
    }

    /**
     * Registros recientes del historial de doze, tal como los imprime
     * `dumpsys deviceidle`. Si este fabricante no imprime historial,
     * SIN_DATOS y lista vacía: no se rellena con nada inventado.
     */
    suspend fun readRecentDozeRecords(
        context: Context,
        limit: Int = 30
    ): DozeRecordsResult {
        val availability = availability(context)
        if (availability != DozeShellAvailability.LISTO) {
            return DozeRecordsResult(
                availability,
                DozeReadOutcome.SIN_SHIZUKU,
                message = availabilityDetail(availability)
            )
        }
        val out = shell(context, Doze250.CMD_DUMP)
        if (Doze250.isShellFailure(out)) {
            return DozeRecordsResult(
                availability,
                if (Doze250.isWhitelistMissing(out)) {
                    DozeReadOutcome.FALTA_LISTA_BLANCA
                } else {
                    DozeReadOutcome.ERROR
                },
                message = shellFailureDetail(
                    context, out, "leer los registros de doze"
                )
            )
        }
        val info = Doze250.parseDeviceIdleDump(out)
        val records = Doze250.parseDozeHistory(out, limit)
        return DozeRecordsResult(
            availability,
            if (records.isEmpty()) DozeReadOutcome.SIN_DATOS else DozeReadOutcome.OK,
            records,
            info,
            if (records.isEmpty()) {
                "Este teléfono no imprime historial de doze en " +
                    "dumpsys deviceidle: no hay registros que mostrar."
            } else {
                "${records.size} registros recientes de doze del sistema."
            }
        )
    }

    // ---- Acciones manuales (botones de la UI) ----

    /**
     * Avanza la máquina de estados de doze un paso (`step` / `step
     * light`) y relee el estado. No fuerza ni deja estado guardado:
     * el sistema saldrá solo al encender pantalla o por alarmas.
     * Para doze inmediato y vigilado usa [forceIdleNow].
     */
    suspend fun stepDoze(
        context: Context,
        light: Boolean = false
    ): DozeStepResult {
        val out = shell(
            context,
            if (light) Doze250.CMD_STEP_LIGHT else Doze250.CMD_STEP
        )
        if (Doze250.isShellFailure(out)) {
            return DozeStepResult(
                shellFailureOutcome(context, out),
                message = shellFailureDetail(
                    context, out, "avanzar el doze un paso"
                )
            )
        }
        val stateAfter = Doze250.parseStateOutput(
            shell(
                context,
                if (light) Doze250.CMD_GET_LIGHT else Doze250.CMD_GET_DEEP
            )
        )
        return DozeStepResult(
            DozeFeatureOutcome.APLICADO,
            stateAfter,
            "Doze avanzado un paso" +
                (stateAfter?.let { ": ahora está en $it." }
                    ?: ", sin poder releer el estado.")
        )
    }

    /**
     * Doze rápido manual ahora mismo (aunque la pantalla esté
     * encendida), con el mismo guardado de estado que el automático:
     * reconcile/desbloqueo lo retirará. Si ya estaba aplicado por la
     * función automática, no se duplican originales.
     */
    suspend fun forceIdleNow(
        context: Context,
        config: Doze250.Config
    ): DozeActionResult = mutex.withLock {
        val now = System.currentTimeMillis()
        val existing = appliedState(context)
        if (existing?.quickDozeByUs == true) {
            return@withLock DozeActionResult(
                decision = Doze250.Decision(
                    reason = Doze250.Reason.SIGUE_APLICADO
                ),
                powerSaver = DozeFeatureOutcome.SIN_CAMBIO,
                sync = DozeFeatureOutcome.SIN_CAMBIO,
                quickDoze = DozeFeatureOutcome.YA_ESTABA_ASI,
                message = "El doze ya estaba forzado por Baterion.",
                appliedState = existing
            )
        }
        val base = existing ?: Doze250.planAppliedState(
            config = config.copy(
                powerSaverOnScreenOff = false,
                syncOffOnScreenOff = false,
                quickDozeOn = true
            ),
            snapshot = snapshot(context),
            nowMs = now,
            deviceIdleWasEnabled = null,
            deviceIdleConstantsOriginal = readDeviceIdleConstants(context)
        )
        val provisional = base.copy(
            quickDozeByUs = true,
            constantsChangedByUs = true,
            deviceIdleConstantsOriginal =
                base.deviceIdleConstantsOriginal
                    ?: readDeviceIdleConstants(context),
            forcedAtMs = now
        )
        saveApplied(context, provisional)
        val step = applyQuickDoze(
            context, config.copy(quickDozeOn = true), provisional
        )
        val finalState = if (step.state.anyApplied) {
            saveApplied(context, step.state)
            step.state
        } else {
            clearApplied(context)
            null
        }
        DozeActionResult(
            decision = Doze250.Decision(
                applyQuickDoze = true,
                reason = Doze250.Reason.APLICAR_PANTALLA_APAGADA
            ),
            powerSaver = DozeFeatureOutcome.NO_APLICA,
            sync = DozeFeatureOutcome.NO_APLICA,
            quickDoze = step.outcome,
            message = step.detail.ifBlank { "Doze manual procesado." },
            appliedState = finalState
        )
    }

    /**
     * Retira solo el doze forzado (y sus constantes), dejando ahorro/
     * sincronización como estén. Sin estado guardado, unforce directo.
     */
    suspend fun unforceNow(context: Context): DozeActionResult =
        mutex.withLock {
            val existing = appliedState(context)
            if (existing == null ||
                (!existing.quickDozeByUs && !existing.constantsChangedByUs)
            ) {
                val out = shell(context, Doze250.CMD_UNFORCE)
                val outcome = if (Doze250.isShellFailure(out)) {
                    shellFailureOutcome(context, out)
                } else {
                    DozeFeatureOutcome.RESTAURADO
                }
                return@withLock DozeActionResult(
                    decision = Doze250.Decision(
                        restoreQuickDoze = true,
                        reason = Doze250.Reason.CONFIG_DESACTIVADA
                    ),
                    powerSaver = DozeFeatureOutcome.NO_APLICA,
                    sync = DozeFeatureOutcome.NO_APLICA,
                    quickDoze = outcome,
                    message = if (outcome == DozeFeatureOutcome.RESTAURADO) {
                        "Doze forzado retirado."
                    } else {
                        shellFailureDetail(
                            context, out, "retirar el doze forzado"
                        )
                    },
                    appliedState = existing
                )
            }
            val step = restoreQuickDoze(
                context, existing, Doze250.Trigger.MANUAL
            )
            val finalState = if (step.state.anyApplied) {
                saveApplied(context, step.state)
                step.state
            } else {
                clearApplied(context)
                null
            }
            DozeActionResult(
                decision = Doze250.Decision(
                    restoreQuickDoze = true,
                    clearAppliedState = finalState == null,
                    reason = Doze250.Reason.CONFIG_DESACTIVADA
                ),
                powerSaver = DozeFeatureOutcome.NO_APLICA,
                sync = DozeFeatureOutcome.NO_APLICA,
                quickDoze = step.outcome,
                message = step.detail.ifBlank { "Doze procesado." },
                appliedState = finalState
            )
        }
}

/**
 * Receptor dinámico para MonitorService: pantalla apagada/encendida,
 * desbloqueo y enchufe. Estos broadcasts no se pueden declarar en el
 * manifiesto de forma fiable (SCREEN_ON/OFF y USER_PRESENT son
 * dinámicos), por eso vive mientras vive el monitor y [DozeControl.
 * reconcile] cubre los huecos si el monitor muere.
 *
 * [configProvider] debe ser barato y no bloquear: devolver la última
 * configuración conocida (p. ej. cacheada por el monitor al leer
 * PrefsStore), no leer disco/red en el hilo del broadcast.
 */
class Doze250Receiver(
    private val configProvider: () -> Doze250.Config
) : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val config = runCatching { configProvider() }
            .getOrDefault(Doze250.Config())
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    Intent.ACTION_SCREEN_OFF ->
                        DozeControl.onScreenOff(context, config)
                    Intent.ACTION_SCREEN_ON ->
                        DozeControl.onScreenOn(context, config)
                    Intent.ACTION_USER_PRESENT ->
                        DozeControl.onUserPresent(context, config)
                    Intent.ACTION_POWER_CONNECTED ->
                        DozeControl.onChargingChanged(context, config, true)
                    Intent.ACTION_POWER_DISCONNECTED ->
                        DozeControl.onChargingChanged(context, config, false)
                }
            } catch (e: Exception) {
                // Un fallo aquí no debe tumbar el monitor; reconcile
                // en el siguiente tick/apertura lo reintenta.
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun intentFilter(): IntentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }

        /** Registra como no exportado; guardar el receptor para soltarlo. */
        fun register(context: Context, receiver: Doze250Receiver) {
            ContextCompat.registerReceiver(
                context,
                receiver,
                intentFilter(),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        fun unregister(context: Context, receiver: Doze250Receiver) {
            try {
                context.unregisterReceiver(receiver)
            } catch (e: Exception) {
                // Ya estaba desregistrado.
            }
        }
    }
}
