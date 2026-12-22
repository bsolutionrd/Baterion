package com.baterion.app.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.baterion.app.BaterionApp
import com.baterion.app.data.AlertNotifier
import com.baterion.app.data.PrefsStore
import com.baterion.app.data.UpdateCheckDecision
import com.baterion.app.data.UpdateChecker
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Comprobación de actualizaciones en segundo plano cada ~2 horas, solo con
 * conexión. Si hay una versión nueva y el usuario está fuera de la app, le
 * llega una notificación de «actualización disponible», una sola vez por
 * versión. La única conexión es leer update.json en la web oficial; no se
 * envía ningún dato del teléfono.
 *
 * Corrección 2.0.10: antes era cada 12 h con ExistingPeriodicWorkPolicy.KEEP
 * y constraint de batería no baja; además, si el ciclo coincidía con la app
 * en primer plano o fallaba la red, se consumía sin avisar y tocaba esperar
 * otras 12 h. Ahora la especificación se actualiza al instalar una versión
 * nueva (UPDATE), no hay constraint de batería, y esos casos reintentan.
 */
class UpdateWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val ctx = applicationContext
            val store = PrefsStore(ctx)
            val prefs = store.prefs.first()
            if (!prefs.updateNotifyOn) return Result.success()
            // Dentro de la app manda el banner; no consumir el ciclo:
            // reintentar cuando el usuario salga.
            if (BaterionApp.isForeground) return Result.retry()
            val info = UpdateChecker.fetch()
            val installedCode = runCatching {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                    .longVersionCode.toInt()
            }.getOrDefault(0)
            val session = store.session.first()
            when (UpdateChecker.decideBackgroundCheck(
                info = info,
                installedVersionCode = installedCode,
                lastNotifiedVersionCode = session.lastNotifiedUpdateCode,
                notifyEnabled = prefs.updateNotifyOn,
                isForeground = false
            )) {
                UpdateCheckDecision.RETRY -> Result.retry()
                UpdateCheckDecision.NOTIFY -> {
                    // Solo marcar como avisada si la notificación se pudo
                    // publicar de verdad (permiso y canal activos); si no,
                    // el próximo ciclo lo vuelve a intentar.
                    if (AlertNotifier.showUpdate(ctx, info!!)) {
                        store.updateSession {
                            it.copy(lastNotifiedUpdateCode = info.versionCode)
                        }
                        Result.success()
                    } else {
                        // No se pudo publicar (permiso/canal): reintentar
                        // en vez de esperar al siguiente ciclo (2.1.1).
                        Result.retry()
                    }
                }
                UpdateCheckDecision.DONE -> Result.success()
            }
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_NAME = "baterion-update-check"
        private const val SOON_NAME = "baterion-update-check-soon"
        private const val EXIT_NAME = "baterion-update-check-exit"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val periodic = PeriodicWorkRequestBuilder<UpdateWorker>(
                2, TimeUnit.HOURS, 30, TimeUnit.MINUTES
            ).setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES
                )
                .build()
            // UPDATE, no KEEP: al instalar una versión nueva de Baterion la
            // especificación (intervalo y constraints) debe ser la nueva,
            // no la que quedó programada por una versión anterior.
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_NAME, ExistingPeriodicWorkPolicy.UPDATE, periodic
            )
            // Comprobación cercana tras abrir/actualizar/reiniciar: si el
            // usuario sigue dentro de la app, el worker reintenta al salir.
            val soon = OneTimeWorkRequestBuilder<UpdateWorker>()
                .setConstraints(constraints)
                .setInitialDelay(5, TimeUnit.MINUTES)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                SOON_NAME, ExistingWorkPolicy.KEEP, soon
            )
        }

        /**
         * Aviso al salir (2.1.1): si la actualización se detectó dentro de
         * la app y el usuario sale sin actualizar ni pulsar «Ahora no», al
         * minuto se comprueba fuera y llega la notificación. La decisión
         * final (no repetir la misma versión, permiso, canal) la toma el
         * worker con decideBackgroundCheck.
         */
        fun scheduleAfterExit(context: Context) {
            val pending = BaterionApp.pendingUpdateCode
            if (pending <= 0) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val exit = OneTimeWorkRequestBuilder<UpdateWorker>()
                .setConstraints(constraints)
                .setInitialDelay(1, TimeUnit.MINUTES)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                EXIT_NAME, ExistingWorkPolicy.REPLACE, exit
            )
        }
    }
}
