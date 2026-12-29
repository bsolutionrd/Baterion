package com.baterion.app.data

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.baterion.app.IWakelockService
import com.baterion.app.domain.Calc
import com.baterion.app.domain.WakelockInfo
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Wakelocks reales con Shizuku, sin root.
 *
 * Android no entrega los wakelocks a apps normales. Con Shizuku activo y
 * autorizado por el usuario, un UserService corre con identidad shell y
 * lee `dumpsys batterystats` / `dumpsys power`; aquí solo se parsea esa
 * salida real (Calc.parseWakelocks). Sin Shizuku, sin autorización o sin
 * líneas reales, el estado es honesto y la lista queda vacía.
 */
enum class WakelockState {
    NO_INSTALADO, NO_ACTIVO, SIN_AUTORIZAR, CARGANDO, LISTO, SIN_DATOS, ERROR
}

data class WakelockResult(
    val state: WakelockState,
    val wakelocks: List<WakelockInfo> = emptyList()
)

/**
 * Corre dentro del proceso que Shizuku lanza como shell. Solo filtra las
 * líneas de wakelocks (y su UID) para no pasar megabytes por Binder.
 * No usa Context de la app: ese proceso no es la app.
 */
class WakelockUserService() : IWakelockService.Stub() {

    // Shizuku puede instanciar con o sin Context según la versión.
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : this()

    override fun destroy() {
        System.exit(0)
    }

    override fun runWhitelisted(command: String?): String {
        val cmd = command?.trim() ?: return "ERROR"
        // Lista blanca cerrada: cada regex es un comando exacto o una
        // familia acotada sin texto libre (sin inyección posible: los
        // valores son dígitos, claves fijas o paquetes validados).
        val allowed = listOf(
            Regex("^pm grant com\\.baterion\\.app android\\.permission\\.WRITE_SECURE_SETTINGS$"),
            Regex("^settings put global (protect_battery|battery_protection_threshold|battery_protection_recharge_level) [0-9]{1,3}$"),
            Regex("^settings put system pass_through [01]$"),
            Regex("^settings get (global|system) (protect_battery|battery_protection_threshold|battery_protection_recharge_level|pass_through)$"),
            // 2.5.0 Hz (bloque A): modo y rango de refresco.
            Regex("^settings (put|get|delete) secure refresh_rate_mode( [0-2])?$"),
            Regex("^settings (put|get|delete) system (peak_refresh_rate|min_refresh_rate)( [0-9]+(\\.[0-9]+)?)?$"),
            // 2.5.0 Doze/pantalla apagada (bloque B, Doze250.REQUIRED_SHELL_WHITELIST).
            Regex(
                "^dumpsys deviceidle( force-idle| force-light-idle| unforce" +
                    "| step( light| deep)?| enable| disable" +
                    "| get( light| deep| force)?" +
                    "| whitelist( [+-][a-zA-Z0-9_.]+)?)?$"
            ),
            Regex("^settings put global low_power [01]$"),
            Regex("^settings get global low_power$"),
            Regex("^settings put global device_idle_constants [A-Za-z0-9_=.,-]+$"),
            Regex("^settings get global device_idle_constants$"),
            Regex("^settings delete global device_idle_constants$"),
            // 2.5.0 Extras (bloque C, Extras250Logic.REQUIRED_SHELL_WHITELIST).
            Regex("^dumpsys battery$"),
            Regex(
                "^cat /sys/class/power_supply/battery/" +
                    "(charge_full_design|charge_full|cycle_count|technology|health|" +
                    "fg_asoc|batt_asoc|fg_fullcapnom|manufacture_date|production_date|" +
                    "first_use_date)$"
            ),
            Regex("^wm size( [0-9]{3,4}x[0-9]{3,4}| reset)?$"),
            Regex("^wm density( [0-9]{2,3}| reset)?$"),
            Regex(
                "^settings (put|get|delete) (global|system|secure) " +
                    "(animator_duration_scale|window_animation_scale|" +
                    "transition_animation_scale|force_resizable_activities|" +
                    "extra_brightness)( [0-9]+(\\.[0-9]+)?)?$"
            ),
            // 2.5.0 Radios (bloque D, RadioControl.REQUIRED_WHITELIST_REGEXES).
            Regex("^svc (data|wifi|bluetooth|nfc) (enable|disable)$"),
            Regex("^cmd phone set-allowed-network-types-for-users -s [0-9] [0-9]{1,7}$"),
            Regex("^cmd phone get-allowed-network-types-for-users -s [0-9]$"),
            // 2.6.0 Modo avión nocturno: comando exacto, sin texto libre.
            Regex("^cmd connectivity airplane-mode (enable|disable)$"),
            Regex("^settings put global airplane_mode_on [01]$"),
            Regex("^settings get global airplane_mode_on$"),
            Regex("^am broadcast -a android\\.intent\\.action\\.AIRPLANE_MODE --ez state (true|false)$"),
            // 2.6.0 Ahorro por app: cubo de reposo exacto por paquete validado.
            Regex("^am set-standby-bucket [a-zA-Z0-9_.]+ (active|working_set|frequent|rare|restricted)$"),
            Regex("^am get-standby-bucket [a-zA-Z0-9_.]+$"),
            // 2.7.5 vigilante de apps gastonas: fondo por appops.
            Regex(
                "^appops set [a-zA-Z][a-zA-Z0-9_.]* " +
                    "RUN_IN_BACKGROUND (ignore|allow)$"
            ),
            Regex(
                "^appops get [a-zA-Z][a-zA-Z0-9_.]* RUN_IN_BACKGROUND$"
            ),
            // 2.6.1 Batería en la barra (StatusBarBattery.REQUIRED_SHELL_WHITELIST):
            // claves exactas de porcentaje e icon_blacklist acotada.
            Regex(
                "^settings (put|get|delete) system " +
                    "(status_bar_show_battery_percent|" +
                    "display_battery_percentage)( [0-9]{1,3})?$"
            ),
            Regex(
                "^settings (put|get|delete) secure icon_blacklist" +
                    "( [A-Za-z0-9_,.-]+)?$"
            )
        )
        if (allowed.none { it.matches(cmd) }) return "ERROR:no permitido"
        return try {
            val process = ProcessBuilder("sh", "-c", cmd)
                .redirectErrorStream(true).start()
            val out = process.inputStream.bufferedReader().readText().trim()
            val code = process.waitFor()
            if (code == 0) out.ifEmpty { "OK" } else "ERROR:$code $out"
        } catch (e: Exception) {
            "ERROR:${e.message}"
        }
    }

    override fun wakelockDump(): String {
        val out = StringBuilder()
        out.append(runFiltered(arrayOf("dumpsys", "batterystats", "--charged")))
        if (!out.contains("Wake lock", ignoreCase = true)) {
            out.append(runFiltered(arrayOf("dumpsys", "power")))
        }
        return out.toString()
    }

    private fun runFiltered(command: Array<String>): String = try {
        val process = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .start()
        val filtered = StringBuilder()
        process.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.startsWith("UID ") ||
                    trimmed.contains("Wake lock", ignoreCase = true) ||
                    trimmed.contains("PARTIAL_WAKE_LOCK")
                ) {
                    filtered.appendLine(trimmed)
                    if (filtered.length > 512 * 1024) break
                }
            }
        }
        process.waitFor()
        filtered.toString()
    } catch (e: Exception) {
        ""
    }
}

object WakelockReader {

    private const val REQUEST_CODE = 2101

    fun state(context: Context): WakelockState = when {
        !UsageReader.shizukuInstalled(context) -> WakelockState.NO_INSTALADO
        !runCatching { Shizuku.pingBinder() }.getOrDefault(false) ->
            WakelockState.NO_ACTIVO
        !isAuthorized() -> WakelockState.SIN_AUTORIZAR
        else -> WakelockState.LISTO
    }

    fun isAuthorized(): Boolean = try {
        !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Exception) {
        false
    }

    /** Pide la autorización de Shizuku; el resultado llega por [onResult]. */
    fun requestAuthorization(onResult: (Boolean) -> Unit) {
        try {
            if (Shizuku.isPreV11()) {
                onResult(false)
                return
            }
            val listener = object : Shizuku.OnRequestPermissionResultListener {
                override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                    if (requestCode != REQUEST_CODE) return
                    Shizuku.removeRequestPermissionResultListener(this)
                    onResult(grantResult == PackageManager.PERMISSION_GRANTED)
                }
            }
            Shizuku.addRequestPermissionResultListener(listener)
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (e: Exception) {
            onResult(false)
        }
    }

    /** Ejecuta un comando de la lista blanca vía Shizuku (2.2.0). */
    suspend fun shell(
        context: Context,
        command: String,
        timeoutMs: Long = 15_000L
    ): String {
        if (state(context) != WakelockState.LISTO) return "ERROR:sin shizuku"
        return withTimeoutOrNull(timeoutMs.coerceAtLeast(1_000L)) {
            bindAndRun(context, command)
        } ?: "ERROR:tiempo agotado"
    }

    private suspend fun bindAndRun(context: Context, command: String): String =
        suspendCancellableCoroutine { cont ->
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, WakelockUserService::class.java.name)
            ).daemon(false).processNameSuffix("wakelocks").debuggable(false).version(5)
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val out = try {
                        if (binder != null && binder.pingBinder()) {
                            IWakelockService.Stub.asInterface(binder).runWhitelisted(command)
                        } else "ERROR"
                    } catch (e: Exception) { "ERROR:${e.message}" }
                    try { Shizuku.unbindUserService(args, this, true) } catch (e: Exception) {}
                    if (cont.isActive) cont.resume(out)
                }
                override fun onServiceDisconnected(name: ComponentName?) {
                    if (cont.isActive) cont.resume("ERROR")
                }
            }
            cont.invokeOnCancellation {
                try { Shizuku.unbindUserService(args, connection, true) } catch (e: Exception) {}
            }
            try { Shizuku.bindUserService(args, connection) }
            catch (e: Exception) { if (cont.isActive) cont.resume("ERROR") }
        }

    /** Lee los wakelocks reales; nunca inventa si algo falta. */
    suspend fun read(context: Context): WakelockResult {
        val initial = state(context)
        if (initial != WakelockState.LISTO) return WakelockResult(initial)
        val dump = withTimeoutOrNull(30_000L) { bindAndDump(context) }
            ?: return WakelockResult(WakelockState.ERROR)
        val wakelocks = Calc.parseWakelocks(dump)
        return if (wakelocks.isEmpty()) {
            WakelockResult(WakelockState.SIN_DATOS)
        } else {
            WakelockResult(WakelockState.LISTO, wakelocks)
        }
    }

    private suspend fun bindAndDump(context: Context): String =
        suspendCancellableCoroutine { cont ->
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, WakelockUserService::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("wakelocks")
                .debuggable(false)
                .version(5)
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val dump = try {
                        if (binder != null && binder.pingBinder()) {
                            IWakelockService.Stub.asInterface(binder).wakelockDump()
                        } else {
                            ""
                        }
                    } catch (e: Exception) {
                        ""
                    }
                    try {
                        Shizuku.unbindUserService(args, this, true)
                    } catch (e: Exception) { /* el proceso muere solo */ }
                    if (cont.isActive) cont.resume(dump)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    if (cont.isActive) cont.resume("")
                }
            }
            cont.invokeOnCancellation {
                try {
                    Shizuku.unbindUserService(args, connection, true)
                } catch (e: Exception) { /* nada que soltar */ }
            }
            try {
                Shizuku.bindUserService(args, connection)
            } catch (e: Exception) {
                if (cont.isActive) cont.resume("")
            }
        }
}
