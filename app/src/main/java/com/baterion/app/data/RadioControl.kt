package com.baterion.app.data

import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.provider.Settings
import android.telephony.TelephonyManager
import com.baterion.app.domain.Profiles250
import kotlinx.coroutines.delay

/**
 * Ejecución de radios del bloque D de la 2.5.0: datos/5G con
 * pantalla apagada y Wi-Fi/Bluetooth/NFC al dormir, restaurando el
 * estado previo al desbloquear/despertar. Los planes y la lógica
 * pura viven en [Profiles250]; aquí solo se lee el estado real, se
 * pide el cambio vía Shizuku (identidad shell, sin root) y se
 * confirma por lectura de vuelta. Lo que no se confirma se dice:
 * ningún resultado afirma un cambio que el sistema no confirmó.
 *
 * Mecanismo (comandos públicos de AOSP, implementación propia):
 *  - `svc data|wifi|bluetooth|nfc enable|disable`
 *  - 5G: `cmd phone set-allowed-network-types-for-users -s <slot>
 *    <máscara>` quitando el bit NR, y su lectura con
 *    `get-allowed-network-types-for-users` si el teléfono lo expone.
 *
 * IMPORTANTE para quien integra: la lista blanca actual de
 * [WakelockUserService.runWhitelisted] NO incluye estos comandos,
 * así que hoy [WakelockReader.shell] responde «ERROR:no permitido»
 * y aquí eso se devuelve como [RadioStatus.NO_PERMITIDO_AUN], sin
 * tocar nada. Hay que añadir a esa lista las expresiones exactas
 * de [REQUIRED_WHITELIST_REGEXES] (y, si se ejecutan Doze/HD+ del
 * plan de perfil/ultra, las de [OPTIONAL_WHITELIST_REGEXES]).
 *
 * Límites honestos de Android:
 *  - Sin Shizuku activo y autorizado no hay forma de apagar
 *    Wi-Fi/Bluetooth/NFC/datos desde una app normal (desde
 *    Android 10 las APIs públicas de Wi-Fi están cerradas y
 *    Bluetooth/NFC exigen permisos de sistema). Se devuelve
 *    [RadioStatus.SIN_SHIZUKU] con el motivo, no se finge.
 *  - `svc nfc` no existe en todas las versiones: si el comando no
 *    existe, [RadioStatus.NO_SOPORTADO].
 *  - El 5G depende del teléfono, la SIM y el operador: quitar el
 *    bit NR puede ser ignorado o revertido por la telefonía. Solo
 *    se confirma si la máscara leída de vuelta lo confirma; si no
 *    se puede leer, [RadioStatus.NO_CONFIRMADO].
 *  - Doble SIM: `svc data` actúa sobre la SIM de datos
 *    predeterminada y `cmd phone -s <slot>` sobre el slot pedido
 *    (0 por defecto). Verificar en el teléfono cuál es la SIM de
 *    datos antes de darlo por bueno.
 *  - Leer Bluetooth puede exigir BLUETOOTH_CONNECT (Android 12+)
 *    y NFC el permiso NFC, que hoy no están en el manifiesto: sin
 *    ellos la lectura devuelve null (desconocido) y el plan salta
 *    esa radio en vez de apagarla a ciegas.
 */
object RadioControl {

    /**
     * Expresiones exactas que quien integra debe añadir a la lista
     * blanca de [WakelockUserService.runWhitelisted]. Sin esto,
     * todo devuelve [RadioStatus.NO_PERMITIDO_AUN].
     */
    val REQUIRED_WHITELIST_REGEXES: List<String> = listOf(
        "^svc (data|wifi|bluetooth|nfc) (enable|disable)$",
        "^cmd phone set-allowed-network-types-for-users -s [0-9] [0-9]{1,7}$",
        "^cmd phone get-allowed-network-types-for-users -s [0-9]$"
    )

    /**
     * Solo si quien integra ejecuta también Doze y resolución HD+
     * de los planes de [Profiles250] vía shell. Sincronización y
     * brillo NO necesitan shell: ContentResolver
     * .setMasterSyncAutomatically y Settings.System (WRITE_SETTINGS
     * ya está en el manifiesto; ver AppActions.canWriteSettings).
     * `wm size` puede descuadrar apps y densidad: verificar en el
     * teléfono y ofrecer siempre el reset.
     */
    val OPTIONAL_WHITELIST_REGEXES: List<String> = listOf(
        "^dumpsys deviceidle (enable|disable)$",
        "^wm size (reset|[0-9]{3,4}x[0-9]{3,4})$",
        "^wm density (reset|[0-9]{2,3})$"
    )

    /** Bit NR (5G) en la máscara de tipos de red permitidos. */
    const val NR_BIT: Int = 1 shl 19

    /** Todos los tipos 1..20 (incluye NR). */
    const val ALL_NETWORK_TYPES_MASK: Int = (1 shl 20) - 1

    /** Máscara sin NR: limitar a 4G y por debajo. */
    const val MASK_WITHOUT_5G: Int = ALL_NETWORK_TYPES_MASK and NR_BIT.inv()

    enum class RadioStatus {
        /** El sistema confirmó el cambio por lectura de vuelta. */
        CONFIRMADO,

        /** Ya estaba como se pedía; no hizo falta tocar nada. */
        YA_ESTABA,

        /** El comando se aceptó pero la lectura no lo confirma. */
        NO_CONFIRMADO,

        /** Shizuku/shell rechazó el comando. */
        RECHAZADO,

        /** El comando no existe en este teléfono/versión. */
        NO_SOPORTADO,

        /** Shizuku no instalado, no activo o sin autorizar. */
        SIN_SHIZUKU,

        /** Falta añadir el comando a la lista blanca (integrador). */
        NO_PERMITIDO_AUN
    }

    data class RadioResult(
        val kind: Profiles250.RadioKind,
        val requestedOn: Boolean,
        val status: RadioStatus,
        val detail: String
    ) {
        val confirmed: Boolean
            get() = status == RadioStatus.CONFIRMADO ||
                status == RadioStatus.YA_ESTABA
    }

    /**
     * Sesión de apagado: [previous] es el estado previo SOLO de lo
     * que se confirmó apagado. Es lo que hay que guardar en
     * DataStore ([encodePrevious]) para restaurar después; si algo
     * falló, no entra, para no encender luego lo que nunca se apagó.
     */
    data class RadioSession(
        val previous: Profiles250.RadioState,
        val results: List<RadioResult>
    ) {
        fun encodePrevious(): String = Profiles250.encodeRadioState(previous)
        val nothingToRestore: Boolean get() = previous.isEmpty
    }

    // ================================================================
    // Lectura del estado real (null = no se pudo leer)
    // ================================================================

    /**
     * Estado legible sin shell. El 5G queda null: sin Shizuku no se
     * puede leer la máscara de tipos permitidos.
     */
    fun readState(context: Context): Profiles250.RadioState =
        Profiles250.RadioState(
            dataEnabled = readDataEnabled(context),
            wifiEnabled = readWifiEnabled(context),
            bluetoothEnabled = readBluetoothEnabled(context),
            nfcEnabled = readNfcEnabled(context),
            fiveGAllowed = null
        )

    /**
     * Como [readState] más el 5G leído vía shell si Shizuku está
     * listo y el teléfono expone la lectura. Si no, 5G null y el
     * plan de limitar a 4G lo saltará por desconocido, salvo que
     * quien integra decida intentarlo a ciegas con [execute]
     * directo (entonces el resultado será NO_CONFIRMADO si no se
     * puede verificar).
     */
    suspend fun readStateWithShell(
        context: Context,
        slot: Int = 0
    ): Profiles250.RadioState {
        val base = readState(context)
        val mask = readAllowedNetworkMask(context, slot) ?: return base
        return base.copy(
            fiveGAllowed = mask and NR_BIT != 0,
            allowedNetworkMask = mask
        )
    }

    private fun readDataEnabled(context: Context): Boolean? {
        // La clave global refleja el interruptor del usuario y se
        // puede leer sin permisos; en doble SIM puede haber claves
        // por SIM (mobile_data1/2) y esta es la general.
        try {
            val v = Settings.Global.getString(
                context.contentResolver, "mobile_data"
            )?.toIntOrNull()
            if (v != null) return v != 0
        } catch (e: Exception) { /* se intenta por telefonía */ }
        return try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE)
                as? TelephonyManager
            tm?.isDataEnabled
        } catch (e: Exception) {
            null
        }
    }

    private fun readWifiEnabled(context: Context): Boolean? = try {
        val wm = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wm?.isWifiEnabled
    } catch (e: Exception) {
        null
    }

    private fun readBluetoothEnabled(context: Context): Boolean? = try {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE)
            as? BluetoothManager
        // Sin adaptador (sin hardware) o sin BLUETOOTH_CONNECT en
        // Android 12+ esto puede dar null o lanzar: desconocido.
        bm?.adapter?.isEnabled
    } catch (e: Exception) {
        null
    }

    private fun readNfcEnabled(context: Context): Boolean? = try {
        // Sin hardware NFC el adaptador es null; sin permiso NFC
        // puede lanzar. En ambos casos: desconocido, no «apagado».
        NfcAdapter.getDefaultAdapter(context)?.isEnabled
    } catch (e: Exception) {
        null
    }

    /**
     * Máscara de tipos de red permitidos del slot, o null si no se
     * pudo leer (sin Shizuku, comando inexistente o salida rara).
     */
    suspend fun readAllowedNetworkMask(context: Context, slot: Int = 0): Int? {
        if (WakelockReader.state(context) != WakelockState.LISTO) return null
        val out = WakelockReader.shell(
            context,
            "cmd phone get-allowed-network-types-for-users -s ${slot.coerceIn(0, 9)}"
        )
        if (out.startsWith("ERROR")) return null
        // La salida puede traer texto alrededor: primer entero válido.
        return Regex("[0-9]{1,7}").find(out)?.value?.toIntOrNull()
            ?.takeIf { it in 0..ALL_NETWORK_TYPES_MASK }
    }

    // ================================================================
    // Ejecución de una acción / un plan
    // ================================================================

    private fun commandFor(
        action: Profiles250.RadioAction,
        slot: Int,
        previousMask: Int?
    ): String {
        val onOff = if (action.turnOn) "enable" else "disable"
        return when (action.kind) {
            Profiles250.RadioKind.DATOS -> "svc data $onOff"
            Profiles250.RadioKind.WIFI -> "svc wifi $onOff"
            Profiles250.RadioKind.BLUETOOTH -> "svc bluetooth $onOff"
            Profiles250.RadioKind.NFC -> "svc nfc $onOff"
            Profiles250.RadioKind.CINCO_G -> {
                val mask = if (action.turnOn) {
                    previousMask ?: ALL_NETWORK_TYPES_MASK
                } else {
                    MASK_WITHOUT_5G
                }
                "cmd phone set-allowed-network-types-for-users " +
                    "-s ${slot.coerceIn(0, 9)} $mask"
            }
        }
    }

    private fun shizukuDetail(state: WakelockState): String = when (state) {
        WakelockState.NO_INSTALADO ->
            "Shizuku no está instalado: Android no deja a una app " +
                "normal cambiar estas radios sin él."
        WakelockState.NO_ACTIVO ->
            "Shizuku está instalado pero no activo: actívalo y " +
                "vuelve a intentarlo."
        WakelockState.SIN_AUTORIZAR ->
            "Falta autorizar a Baterion en Shizuku."
        else -> "Shizuku no está listo."
    }

    /**
     * Ejecuta una acción y verifica por lectura de vuelta (con
     * reintentos cortos: Wi-Fi/Bluetooth tardan un poco en cambiar
     * de estado). [previousMask] solo para restaurar el 5G tal
     * cual estaba; sin él se restaura permitiendo todos los tipos.
     */
    suspend fun execute(
        context: Context,
        action: Profiles250.RadioAction,
        slot: Int = 0,
        previousMask: Int? = null,
        verifyAttempts: Int = 4
    ): RadioResult {
        val kind = action.kind
        // Ya estaba así y se pudo leer: no hace falta ni Shizuku.
        if (kind != Profiles250.RadioKind.CINCO_G &&
            readState(context).valueFor(kind) == action.turnOn
        ) {
            return RadioResult(
                kind, action.turnOn, RadioStatus.YA_ESTABA,
                "${kind.label} ya estaba " +
                    if (action.turnOn) "encendido." else "apagado."
            )
        }
        val state = WakelockReader.state(context)
        if (state != WakelockState.LISTO) {
            return RadioResult(
                kind, action.turnOn, RadioStatus.SIN_SHIZUKU,
                shizukuDetail(state)
            )
        }
        if (kind == Profiles250.RadioKind.CINCO_G) {
            val mask = readAllowedNetworkMask(context, slot)
            if (mask != null && (mask and NR_BIT != 0) == action.turnOn) {
                return RadioResult(
                    kind, action.turnOn, RadioStatus.YA_ESTABA,
                    if (action.turnOn) "El 5G ya estaba permitido."
                    else "El 5G ya estaba limitado a 4G."
                )
            }
        }
        val command = commandFor(action, slot, previousMask)
        val out = WakelockReader.shell(context, command)
        when {
            out == "ERROR:no permitido" -> return RadioResult(
                kind, action.turnOn, RadioStatus.NO_PERMITIDO_AUN,
                "El comando «$command» aún no está en la lista blanca " +
                    "de Shizuku de Baterion; no se tocó nada."
            )
            out.startsWith("ERROR:sin shizuku") -> return RadioResult(
                kind, action.turnOn, RadioStatus.SIN_SHIZUKU,
                shizukuDetail(WakelockReader.state(context))
            )
            out.startsWith("ERROR") -> {
                val lower = out.lowercase()
                val unsupported = "unknown command" in lower ||
                    "not found" in lower || "usage" in lower ||
                    "no such" in lower
                return RadioResult(
                    kind, action.turnOn,
                    if (unsupported) RadioStatus.NO_SOPORTADO
                    else RadioStatus.RECHAZADO,
                    if (unsupported) {
                        "Este teléfono no expone «$command» " +
                            "(${out.take(120)}). No se tocó nada."
                    } else {
                        "El sistema rechazó «$command» " +
                            "(${out.take(120)}). No se tocó nada."
                    }
                )
            }
        }
        // Comando aceptado: confirmar por lectura de vuelta.
        val attempts = verifyAttempts.coerceIn(1, 10)
        repeat(attempts) { attempt ->
            if (attempt > 0) delay(400)
            val now: Boolean? = if (kind == Profiles250.RadioKind.CINCO_G) {
                readAllowedNetworkMask(context, slot)
                    ?.let { it and NR_BIT != 0 }
            } else {
                readState(context).valueFor(kind)
            }
            if (now == action.turnOn) {
                return RadioResult(
                    kind, action.turnOn, RadioStatus.CONFIRMADO,
                    when {
                        kind == Profiles250.RadioKind.CINCO_G && action.turnOn ->
                            "5G permitido de nuevo, confirmado por el sistema."
                        kind == Profiles250.RadioKind.CINCO_G ->
                            "Limitado a 4G, confirmado por el sistema."
                        action.turnOn ->
                            "${kind.label} encendido, confirmado por el sistema."
                        else ->
                            "${kind.label} apagado, confirmado por el sistema."
                    }
                )
            }
            if (now == null && attempt == attempts - 1) {
                return RadioResult(
                    kind, action.turnOn, RadioStatus.NO_CONFIRMADO,
                    "Se pidió el cambio de ${kind.label} pero no se " +
                        "pudo leer el estado para confirmarlo."
                )
            }
        }
        return RadioResult(
            kind, action.turnOn, RadioStatus.NO_CONFIRMADO,
            "Se pidió el cambio de ${kind.label} pero el sistema " +
                "sigue mostrando el estado anterior; puede tardar o " +
                "este teléfono puede ignorarlo."
        )
    }

    /**
     * Ejecuta un plan en orden y devuelve la sesión con el estado
     * previo recortado a lo confirmado apagado (para guardar y
     * restaurar luego). En planes de restauración, [previous] del
     * resultado no se usa: quien integra borra lo guardado si todo
     * confirmó, o conserva lo que siga sin restaurar.
     */
    suspend fun applyPlan(
        context: Context,
        plan: Profiles250.RadioPlan,
        slot: Int = 0
    ): RadioSession {
        val results = mutableListOf<RadioResult>()
        var confirmedPrevious = Profiles250.RadioState()
        for (action in plan.actions) {
            val result = execute(
                context, action, slot,
                previousMask = plan.previousToSave.allowedNetworkMask
            )
            results += result
            if (!action.turnOn && result.confirmed &&
                plan.previousToSave.valueFor(action.kind) == true
            ) {
                confirmedPrevious =
                    confirmedPrevious.withValue(action.kind, true)
                if (action.kind == Profiles250.RadioKind.CINCO_G) {
                    confirmedPrevious = confirmedPrevious.copy(
                        allowedNetworkMask =
                            plan.previousToSave.allowedNetworkMask,
                        preferredNetworkMode =
                            plan.previousToSave.preferredNetworkMode
                    )
                }
            }
        }
        return RadioSession(confirmedPrevious, results)
    }

    // ================================================================
    // 3. Pantalla apagada / desbloqueo
    // ================================================================

    /**
     * Al apagarse la pantalla: apaga datos o limita a 4G según la
     * config y devuelve la sesión a guardar (null = la función no
     * aplica: apagada o cargando). [charging] lo pasa quien
     * integra (p. ej. HzControl.isCharging) para no duplicar
     * lecturas. La espera [Profiles250.ScreenOffDataConfig.delaySeconds]
     * y el registro de pantalla/desbloqueo son del integrador.
     */
    suspend fun onScreenOff(
        context: Context,
        config: Profiles250.ScreenOffDataConfig,
        charging: Boolean,
        slot: Int = 0
    ): RadioSession? {
        val current = if (
            config.mode == Profiles250.ScreenOffDataMode.SOLO_4G
        ) {
            readStateWithShell(context, slot)
        } else {
            readState(context)
        }
        val plan = Profiles250.planScreenOff(config, current, charging)
            ?: return null
        return applyPlan(context, plan, slot)
    }

    /**
     * Al desbloquear: restaura lo que la sesión guardada dice que
     * estaba encendido. Devuelve los resultados; si alguno no
     * confirmó, quien integra conserva esa parte guardada para
     * reintentar en el próximo desbloqueo.
     */
    suspend fun onUnlock(
        context: Context,
        previous: Profiles250.RadioState,
        slot: Int = 0
    ): List<RadioResult> {
        if (previous.isEmpty) return emptyList()
        val current = readStateWithShell(context, slot)
        val plan = Profiles250.planUnlock(previous, current)
        return applyPlan(context, plan, slot).results
    }

    // ================================================================
    // 4. Dormir / despertar por horario
    // ================================================================

    enum class SleepAction { APAGADO, RESTAURADO, SIN_CAMBIO }

    data class SleepOutcome(
        val action: SleepAction,
        /** Sesión a guardar si [action] es APAGADO; si no, null. */
        val session: RadioSession?,
        val results: List<RadioResult>
    )

    /**
     * Evalúa el horario de dormir una vez (quien integra lo llama
     * al cambiar la hora, al desbloquear o con un worker):
     *  - Hora de dormir y sin sesión guardada: apaga lo elegido y
     *    devuelve la sesión a guardar.
     *  - Hora de dormir con sesión ya guardada: SIN_CAMBIO. Si el
     *    usuario encendió algo a mano de noche, se respeta; no se
     *    vuelve a apagar.
     *  - Fuera de horario (o función apagada) con sesión guardada:
     *    restaura lo previo; quien integra borra lo guardado si
     *    todo confirmó.
     */
    suspend fun applySleepSchedule(
        context: Context,
        config: Profiles250.RadioSleepConfig,
        minuteOfDay: Int,
        dayOfWeek: Int? = null,
        previousSaved: Profiles250.RadioState? = null,
        slot: Int = 0
    ): SleepOutcome {
        val sleeping = config.enabled &&
            config.isSleepAt(minuteOfDay, dayOfWeek)
        return when {
            sleeping && previousSaved == null -> {
                val plan = Profiles250.planRadioSleep(
                    config, readState(context), minuteOfDay, dayOfWeek
                )
                if (plan == null) {
                    SleepOutcome(SleepAction.SIN_CAMBIO, null, emptyList())
                } else {
                    val session = applyPlan(context, plan, slot)
                    SleepOutcome(SleepAction.APAGADO, session, session.results)
                }
            }
            !sleeping && previousSaved != null && !previousSaved.isEmpty -> {
                val results = onUnlock(context, previousSaved, slot)
                SleepOutcome(SleepAction.RESTAURADO, null, results)
            }
            else -> SleepOutcome(SleepAction.SIN_CAMBIO, null, emptyList())
        }
    }
}
