package com.baterion.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.baterion.app.BaterionApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Comprobación de actualización con notificación fuera de la app,
 * compartida por el monitor (cada ~5 minutos, 2.1.4) y por
 * UpdateWorker (respaldo cada ~15 minutos). Serializada con un mutex para
 * que monitor y worker no notifiquen la misma versión dos veces.
 *
 * Devuelve NOTIFY si la notificación se publicó (y la versión quedó
 * marcada en lastNotifiedUpdateCode), RETRY si no se pudo comprobar o
 * publicar (sin conexión, manifiesto ilegible, app en primer plano,
 * permiso/canal de notificaciones desactivado) y DONE si no hay nada
 * que avisar (interruptor apagado, ya instalada o ya avisada/descartada
 * con «Ahora no», que también marca lastNotifiedUpdateCode).
 */
object UpdateNotifier {

    private val mutex = Mutex()

    suspend fun checkAndNotify(context: Context): UpdateCheckDecision =
        mutex.withLock {
            val ctx = context.applicationContext
            val store = PrefsStore(ctx)
            val prefs = store.prefs.first()
            if (!prefs.updateNotifyOn) return@withLock UpdateCheckDecision.DONE
            // Dentro de la app manda el banner; el aviso al salir (2.1.1)
            // y la siguiente comprobación del monitor cubren la salida.
            if (BaterionApp.isForeground) return@withLock UpdateCheckDecision.RETRY
            val installedCode = runCatching {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                    .longVersionCode.toInt()
            }.getOrDefault(0)
            if (!hasConnection(ctx)) {
                recordCheck(store, "sin conexión")
                return@withLock UpdateCheckDecision.RETRY
            }
            val info = UpdateChecker.fetch()
            // Diagnóstico honesto para Ajustes: hora y resultado de cada
            // comprobación real, la haga el monitor o el worker.
            recordCheck(
                store, UpdateChecker.checkResultText(info, installedCode)
            )
            val session = store.session.first()
            val decision = UpdateChecker.decideMonitorCheck(
                info = info,
                installedVersionCode = installedCode,
                lastNotifiedVersionCode = session.lastNotifiedUpdateCode,
                notifyEnabled = prefs.updateNotifyOn,
                isForeground = false,
                hasConnection = true
            )
            when (decision) {
                UpdateCheckDecision.NOTIFY -> {
                    // Solo marcar como avisada si la notificación se pudo
                    // publicar de verdad (permiso y canal activos); si no,
                    // se reintenta en pocos minutos.
                    if (AlertNotifier.showUpdate(ctx, info!!)) {
                        store.updateSession {
                            it.copy(lastNotifiedUpdateCode = info.versionCode)
                        }
                        UpdateCheckDecision.NOTIFY
                    } else {
                        UpdateCheckDecision.RETRY
                    }
                }
                else -> decision
            }
        }

    private suspend fun recordCheck(store: PrefsStore, result: String) {
        runCatching {
            store.updateSession {
                it.copy(
                    lastUpdateCheckAt = System.currentTimeMillis(),
                    lastUpdateCheckResult = result
                )
            }
        }
    }

    /** ¿Hay una red con capacidad de internet? Solo para no gastar
     *  intentos sin conexión; la única conexión sigue siendo update.json. */
    fun hasConnection(context: Context): Boolean = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm?.activeNetwork
        val caps = network?.let { cm.getNetworkCapabilities(it) }
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (e: Exception) {
        // Sin poder saberlo, se intenta la descarga y decide su resultado.
        true
    }
}
