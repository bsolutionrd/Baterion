package com.baterion.app.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.baterion.app.data.AlertNotifier
import com.baterion.app.data.Repository
import com.baterion.app.service.MonitorService
import com.baterion.app.widget.BaterionWidget
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

/** Registro horario de nivel: la curva del día no depende de abrir la app. */
class LevelWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val repo = Repository(applicationContext)
            repo.tick().forEach { AlertNotifier.show(applicationContext, it) }
            runCatching {
                com.baterion.app.data.Mods250.reconcile(
                    applicationContext,
                    com.baterion.app.data.Mods250.Trigger.MONITOR
                ).forEach { AlertNotifier.show(applicationContext, it) }
            }
            repo.recordSample()
            BaterionWidget.refresh(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<LevelWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "baterion-level-record", ExistingPeriodicWorkPolicy.KEEP, request
            )
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            // goAsync (2.1.4): startIfEnabled lee preferencias en una
            // corrutina; sin goAsync el proceso podía morir al volver de
            // onReceive y el monitor no rearrancaba tras actualizar la
            // app o reiniciar, dejando solo el worker diferible.
            val pending = goAsync()
            val appContext = context.applicationContext
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
                .launch {
                    try {
                        LevelWorker.schedule(appContext)
                        UpdateWorker.schedule(appContext, soon = true)
                        // Mods 2.5.0 tras reiniciar: restaurar lo que
                        // sobrevivió (low_power, sync, constantes) y
                        // reaplicar lo guardado; nunca dejar estado roto.
                        runCatching {
                            com.baterion.app.data.Mods250.reconcile(
                                appContext,
                                com.baterion.app.data.Mods250.Trigger.ARRANQUE
                            )
                        }
                        // «Solo icono» moderno (2.6.4): rearrancar el
                        // icono propio si estaba elegido y el permiso
                        // de overlay sigue concedido. El reconcile de
                        // arriba ya lo intenta; esto lo deja explícito
                        // tras reiniciar/actualizar.
                        runCatching {
                            com.baterion.app.data
                                .StatusBarBatteryControl
                                .restartOverlayIfWanted(appContext)
                        }
                        // Tras reiniciar/actualizar, reaplicar el límite
                        // guardado si Samsung lo reinició (2.2.1).
                        Repository(appContext).ensureChargeLimit()
                        MonitorService.startIfEnabledNow(appContext)
                    } catch (e: Exception) {
                        // Sin permiso de servicio aún: al abrir la app se
                        // arranca; el worker queda como respaldo.
                    } finally {
                        pending.finish()
                    }
                }
        }
    }
}
