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
class WakelockUserService : IWakelockService.Stub() {

    // Shizuku puede instanciar con o sin Context según la versión.
    constructor() : super()
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun destroy() {
        System.exit(0)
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
                .version(1)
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
