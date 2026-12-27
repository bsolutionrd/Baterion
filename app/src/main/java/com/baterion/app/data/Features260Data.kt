package com.baterion.app.data

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.baterion.app.domain.Features260
import kotlinx.coroutines.delay

/**
 * Parte Android de las funciones 2.6.0 (pieza A): próxima alarma,
 * modo avión de noche vía Shizuku, No molestar por batería y aviso
 * de «olvidaste enchufar». La lógica de decisión vive en
 * [Features260] (pura y probada); aquí solo se lee el estado real,
 * se pide el cambio y se confirma por lectura de vuelta. Lo que no
 * se confirma se dice: ningún resultado afirma un cambio que el
 * sistema no confirmó.
 *
 * MODO AVIÓN — IMPORTANTE para quien integra: la lista blanca actual
 * de [WakelockUserService.runWhitelisted] NO permite los comandos de
 * modo avión (hoy solo `svc data|wifi|bluetooth|nfc`, ajustes del
 * limitador/Hz/doze/radios). Por eso [setAirplaneMode] hoy devuelve
 * [AirplaneStatus.NO_PERMITIDO_AUN] sin tocar nada, igual que hacía
 * RadioControl antes de ampliar la lista. Para activarlo hay que
 * añadir a esa lista las expresiones exactas de
 * [REQUIRED_WHITELIST_REGEXES]; los comandos exactos que se
 * ejecutarían son:
 *   settings put global airplane_mode_on 1
 *   am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true
 *   settings put global airplane_mode_on 0
 *   am broadcast -a android.intent.action.AIRPLANE_MODE --ez state false
 * (Escribir solo el ajuste no basta: sin el broadcast las radios no
 * cambian. En algunos Android recientes también existe
 * `cmd connectivity airplane-mode enable|disable`; no se usa aquí
 * para no depender de una variante que no está en todos los
 * teléfonos. Verificar en el S25+ antes de darlo por bueno.)
 *
 * NO MOLESTAR: cambiar el filtro de interrupción exige el acceso a
 * No molestar que el usuario concede a mano en los ajustes del
 * sistema ([dndAccessSettingsIntent]). Sin ese acceso se devuelve
 * [DndStatus.SIN_ACCESO] y no se finge nada.
 */
object Features260Data {

    // ===============================================================
    // Próxima alarma (despertador inteligente)
    // ===============================================================

    /**
     * Instante de la próxima alarma del sistema (epoch ms), o null
     * si no hay ninguna. Es la próxima alarma de cualquier app de
     * reloj: Android no dice de cuál ni si es «tu despertador».
     */
    fun nextAlarmMillis(context: Context): Long? = try {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        am?.nextAlarmClock?.triggerTime?.takeIf { it > 0L }
    } catch (e: Exception) {
        null
    }

    /** Decisión completa del despertador inteligente, ya con la alarma real. */
    fun smartAlarmDecision(
        context: Context,
        enabled: Boolean,
        now: Long = System.currentTimeMillis(),
        leadMinutes: Int = 0
    ): Features260.SmartAlarmDecision = Features260.smartAlarmDecision(
        enabled = enabled,
        nextAlarmMillis = nextAlarmMillis(context),
        now = now,
        leadMinutes = leadMinutes
    )

    // ===============================================================
    // Modo avión vía Shizuku
    // ===============================================================

    /**
     * Expresiones exactas que quien integra debe añadir a la lista
     * blanca de [WakelockUserService.runWhitelisted]. Sin esto,
     * [setAirplaneMode] devuelve [AirplaneStatus.NO_PERMITIDO_AUN].
     */
    val REQUIRED_WHITELIST_REGEXES: List<String> = listOf(
        "^settings put global airplane_mode_on [01]$",
        "^am broadcast -a android\\.intent\\.action\\.AIRPLANE_MODE " +
            "--ez state (true|false)$"
    )

    enum class AirplaneStatus {
        /** El sistema confirmó el cambio por lectura de vuelta. */
        CONFIRMADO,

        /** Ya estaba como se pedía; no se tocó nada ni es nuestro. */
        YA_ESTABA,

        /** Se pidió pero la lectura no lo confirma; se restauró el previo. */
        NO_CONFIRMADO,

        /** Shizuku/shell rechazó el comando. */
        RECHAZADO,

        /** Shizuku no instalado, no activo o sin autorizar. */
        SIN_SHIZUKU,

        /** Falta añadir el comando a la lista blanca (integrador). */
        NO_PERMITIDO_AUN
    }

    data class AirplaneResult(
        val status: AirplaneStatus,
        val requestedOn: Boolean,
        /** Estado leído antes de tocar nada; null si no se pudo leer. */
        val previousOn: Boolean?,
        /**
         * true solo si Baterion lo cambió y quedó confirmado: es lo
         * que hay que guardar (Features260.encodeAirplaneSession)
         * para restaurarlo después. Si ya estaba así, false: no es
         * nuestro y no hay que apagarlo luego.
         */
        val appliedByUs: Boolean,
        val detail: String
    )

    /** Modo avión actual según el ajuste global; null si no se pudo leer. */
    fun readAirplaneMode(context: Context): Boolean? = try {
        Settings.Global.getInt(
            context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, -1
        ).takeIf { it == 0 || it == 1 }?.let { it == 1 }
    } catch (e: Exception) {
        null
    }

    private fun airplaneCommands(on: Boolean): Pair<String, String> =
        "settings put global airplane_mode_on ${if (on) 1 else 0}" to
            "am broadcast -a android.intent.action.AIRPLANE_MODE " +
            "--ez state $on"

    private fun shizukuDetail(state: WakelockState): String = when (state) {
        WakelockState.NO_INSTALADO ->
            "Shizuku no está instalado: Android no deja a una app " +
                "normal cambiar el modo avión sin él."
        WakelockState.NO_ACTIVO ->
            "Shizuku está instalado pero no activo: actívalo y " +
                "vuelve a intentarlo."
        WakelockState.SIN_AUTORIZAR ->
            "Falta autorizar a Baterion en Shizuku."
        else -> "Shizuku no está listo."
    }

    /**
     * Pone o quita el modo avión vía Shizuku y verifica por lectura
     * de vuelta. Guarda el estado previo en el resultado; si algún
     * paso falla después de cambiar el ajuste, intenta restaurar el
     * estado previo antes de devolver el fallo: nunca se deja
     * puesto a medias.
     */
    suspend fun setAirplaneMode(context: Context, on: Boolean): AirplaneResult {
        val previous = readAirplaneMode(context)
        if (previous == on) {
            return AirplaneResult(
                AirplaneStatus.YA_ESTABA, on, previous, appliedByUs = false,
                detail = "El modo avión ya estaba " +
                    if (on) "encendido." else "apagado."
            )
        }
        val state = WakelockReader.state(context)
        if (state != WakelockState.LISTO) {
            return AirplaneResult(
                AirplaneStatus.SIN_SHIZUKU, on, previous, appliedByUs = false,
                detail = shizukuDetail(state)
            )
        }
        val (putCmd, broadcastCmd) = airplaneCommands(on)
        val putOut = WakelockReader.shell(context, putCmd)
        if (putOut.startsWith("ERROR")) {
            return AirplaneResult(
                status = if (putOut.contains("no permitido")) {
                    AirplaneStatus.NO_PERMITIDO_AUN
                } else {
                    AirplaneStatus.RECHAZADO
                },
                requestedOn = on, previousOn = previous, appliedByUs = false,
                detail = if (putOut.contains("no permitido")) {
                    "Falta permitir el comando de modo avión en la " +
                        "lista blanca de Shizuku. No se tocó nada."
                } else {
                    "El teléfono rechazó cambiar el modo avión. " +
                        "No se aplicó nada."
                }
            )
        }
        // El ajuste ya cambió: si el broadcast falla, se restaura el
        // estado previo para no dejarlo puesto sin radios apagadas
        // (o al revés).
        val broadcastOut = WakelockReader.shell(context, broadcastCmd)
        if (broadcastOut.startsWith("ERROR")) {
            restoreAirplaneSetting(context, previous)
            return AirplaneResult(
                status = if (broadcastOut.contains("no permitido")) {
                    AirplaneStatus.NO_PERMITIDO_AUN
                } else {
                    AirplaneStatus.RECHAZADO
                },
                requestedOn = on, previousOn = previous, appliedByUs = false,
                detail = "No se pudo completar el cambio de modo " +
                    "avión y se dejó como estaba."
            )
        }
        // Verificación por lectura de vuelta, con reintentos cortos:
        // las radios tardan un poco en cambiar de estado.
        repeat(4) {
            if (readAirplaneMode(context) == on) {
                return AirplaneResult(
                    AirplaneStatus.CONFIRMADO, on, previous,
                    appliedByUs = previous != on,
                    detail = "Modo avión " +
                        if (on) "encendido." else "apagado."
                )
            }
            delay(300)
        }
        restoreAirplaneSetting(context, previous)
        return AirplaneResult(
            AirplaneStatus.NO_CONFIRMADO, on, previous, appliedByUs = false,
            detail = "Se pidió el modo avión pero el teléfono no lo " +
                "confirmó; se dejó como estaba."
        )
    }

    /** Repone el ajuste previo (y avisa a las radios) tras un fallo. */
    private suspend fun restoreAirplaneSetting(context: Context, previous: Boolean?) {
        // Sin estado previo leído, lo seguro es apagarlo: es el
        // estado normal del teléfono y el que el usuario espera.
        val target = previous ?: false
        if (readAirplaneMode(context) == target) return
        val (putCmd, broadcastCmd) = airplaneCommands(target)
        WakelockReader.shell(context, putCmd)
        WakelockReader.shell(context, broadcastCmd)
    }

    /**
     * Restaura el modo avión a como estaba antes de que Baterion lo
     * pusiera. Solo debe llamarse si el estado guardado dice
     * appliedByUs; [previousOn] null restaura a apagado (ver
     * [restoreAirplaneSetting]).
     */
    suspend fun restoreAirplaneMode(
        context: Context,
        previousOn: Boolean?
    ): AirplaneResult = setAirplaneMode(context, previousOn ?: false)

    // ===============================================================
    // No molestar por batería baja
    // ===============================================================

    /** ¿El usuario concedió a Baterion el acceso a No molestar? */
    fun dndAccessGranted(context: Context): Boolean = try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? NotificationManager
        nm?.isNotificationPolicyAccessGranted == true
    } catch (e: Exception) {
        false
    }

    /**
     * Filtro de interrupción actual (NotificationManager
     * .INTERRUPTION_FILTER_*), o null sin acceso o si no se pudo leer.
     */
    fun currentInterruptionFilter(context: Context): Int? {
        if (!dndAccessGranted(context)) return null
        return try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager
            nm?.currentInterruptionFilter
                ?.takeIf { it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }
        } catch (e: Exception) {
            null
        }
    }

    /** true/false si No molestar está puesto; null si no se sabe. */
    fun isDndOn(context: Context): Boolean? =
        currentInterruptionFilter(context)?.let {
            it != NotificationManager.INTERRUPTION_FILTER_ALL
        }

    /**
     * Intent a la pantalla del sistema donde el usuario concede el
     * acceso a No molestar. Sin FLAG_ACTIVITY_NEW_TASK, como los
     * demás intents que se lanzan desde la actividad; si se lanza
     * desde un servicio, quien integra añade la bandera.
     */
    fun dndAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    enum class DndStatus {
        /** El sistema confirmó el cambio por lectura de vuelta. */
        CONFIRMADO,

        /** Ya estaba como se pedía; no se tocó nada ni es nuestro. */
        YA_ESTABA,

        /** Falta el acceso a No molestar (lo concede el usuario). */
        SIN_ACCESO,

        /** El sistema rechazó el cambio. */
        RECHAZADO,

        /** Se pidió pero la lectura no lo confirma. */
        NO_CONFIRMADO
    }

    data class DndResult(
        val status: DndStatus,
        val requestedOn: Boolean,
        /** Filtro leído antes de tocar nada; null si no se pudo leer. */
        val previousFilter: Int?,
        /**
         * true solo si Baterion lo puso y quedó confirmado: es lo que
         * hay que guardar para restaurarlo. Si ya estaba puesto por
         * el usuario, false: no se le apaga después.
         */
        val appliedByUs: Boolean,
        val detail: String
    )

    /**
     * Pone o quita No molestar. Al ponerlo usa el filtro de
     * prioridad (el No molestar normal: pasan alarmas y contactos
     * prioritarios según lo que el usuario tenga configurado). Al
     * quitarlo repone [previousFilter] si es un filtro válido; si
     * no, deja pasar todo (INTERRUPTION_FILTER_ALL). Solo debe
     * quitarse si lo puso Baterion (appliedByUs guardado).
     */
    fun setDnd(
        context: Context,
        on: Boolean,
        previousFilter: Int? = null
    ): DndResult {
        if (!dndAccessGranted(context)) {
            return DndResult(
                DndStatus.SIN_ACCESO, on, previousFilter = null,
                appliedByUs = false,
                detail = "Falta el acceso a No molestar: concédelo a " +
                    "Baterion en los ajustes del sistema y vuelve a " +
                    "intentarlo."
            )
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? NotificationManager
            ?: return DndResult(
                DndStatus.RECHAZADO, on, previousFilter = null,
                appliedByUs = false,
                detail = "No se pudo leer el estado de No molestar."
            )
        val current = currentInterruptionFilter(context)
        if (on && current != null &&
            current != NotificationManager.INTERRUPTION_FILTER_ALL
        ) {
            return DndResult(
                DndStatus.YA_ESTABA, on, current, appliedByUs = false,
                detail = "No molestar ya estaba puesto; no se tocó."
            )
        }
        if (!on && current == NotificationManager.INTERRUPTION_FILTER_ALL) {
            return DndResult(
                DndStatus.YA_ESTABA, on, current, appliedByUs = false,
                detail = "No molestar ya estaba quitado."
            )
        }
        val target = if (on) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        } else {
            previousFilter?.takeIf {
                it == NotificationManager.INTERRUPTION_FILTER_ALL ||
                    it == NotificationManager.INTERRUPTION_FILTER_PRIORITY ||
                    it == NotificationManager.INTERRUPTION_FILTER_NONE ||
                    it == NotificationManager.INTERRUPTION_FILTER_ALARMS
            } ?: NotificationManager.INTERRUPTION_FILTER_ALL
        }
        try {
            nm.setInterruptionFilter(target)
        } catch (e: SecurityException) {
            return DndResult(
                DndStatus.SIN_ACCESO, on, current, appliedByUs = false,
                detail = "Android no dejó cambiar No molestar: falta " +
                    "el acceso en los ajustes del sistema."
            )
        } catch (e: Exception) {
            return DndResult(
                DndStatus.RECHAZADO, on, current, appliedByUs = false,
                detail = "El teléfono rechazó cambiar No molestar."
            )
        }
        val back = currentInterruptionFilter(context)
        val confirmed = if (on) {
            back != null && back != NotificationManager.INTERRUPTION_FILTER_ALL
        } else {
            back == target
        }
        return if (confirmed) {
            DndResult(
                DndStatus.CONFIRMADO, on, current,
                appliedByUs = on && current ==
                    NotificationManager.INTERRUPTION_FILTER_ALL,
                detail = if (on) {
                    "No molestar puesto por batería baja."
                } else {
                    "No molestar quitado: la batería se recuperó."
                }
            )
        } else {
            DndResult(
                DndStatus.NO_CONFIRMADO, on, current, appliedByUs = false,
                detail = "Se pidió cambiar No molestar pero el " +
                    "teléfono no lo confirmó."
            )
        }
    }

    // ===============================================================
    // Aviso «olvidaste enchufar»
    // ===============================================================

    /** ID propio, fuera del rango 2001–2017 de Repository y del 4001. */
    const val ID_PLUG_REMINDER = 2601

    /**
     * Publica el aviso de enchufar reusando el patrón de
     * [AlertNotifier] (canal de alertas: suena, vibra y llega al
     * reloj, sin badge). Quien integra decide antes con
     * [Features260.shouldRemindPlugIn] y marca el día como avisado
     * solo tras publicar.
     */
    fun showPlugReminder(context: Context, level: Int) {
        AlertNotifier.show(
            context,
            AlertEvent(
                id = ID_PLUG_REMINDER,
                title = "¿Olvidaste enchufar el teléfono?",
                text = Features260.plugReminderText(level),
                urgent = true
            )
        )
    }
}
