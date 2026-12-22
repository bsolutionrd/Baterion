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
import com.baterion.app.data.UpdateCheckDecision
import com.baterion.app.data.UpdateNotifier
import java.util.concurrent.TimeUnit

/**
 * Comprobación de actualizaciones en segundo plano cada ~15 minutos
 * (mínimo de WorkManager), solo con conexión, como respaldo del monitor
 * (2.1.4), que comprueba cada ~5 minutos sin depender de que
 * Android/One UI ejecute WorkManager a
 * tiempo. Si hay una versión nueva y el usuario está fuera de la app, le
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
        // Respaldo del monitor (2.1.2): la comprobación y la notificación
        // son las mismas, serializadas en UpdateNotifier para no duplicar.
        return try {
            when (UpdateNotifier.checkAndNotify(applicationContext)) {
                UpdateCheckDecision.RETRY -> Result.retry()
                else -> Result.success()
            }
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_NAME = "baterion-update-check"
        private const val SOON_NAME = "baterion-update-check-soon"
        private const val EXIT_NAME = "baterion-update-check-exit"

        fun schedule(context: Context, soon: Boolean = false) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val periodic = PeriodicWorkRequestBuilder<UpdateWorker>(
                15, TimeUnit.MINUTES, 5, TimeUnit.MINUTES
            ).setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.LINEAR, 5, TimeUnit.MINUTES
                )
                .build()
            // UPDATE, no KEEP: al instalar una versión nueva de Baterion la
            // especificación (intervalo y constraints) debe ser la nueva,
            // no la que quedó programada por una versión anterior.
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_NAME, ExistingPeriodicWorkPolicy.UPDATE, periodic
            )
            // Comprobación cercana tras actualizar/reiniciar (no en cada
            // arranque del proceso: BaterionApp.onCreate llamaba schedule()
            // siempre y el REPLACE reiniciaba el retardo una y otra vez).
            if (!soon) return
            val soonWork = OneTimeWorkRequestBuilder<UpdateWorker>()
                .setConstraints(constraints)
                .setInitialDelay(1, TimeUnit.MINUTES)
                .setBackoffCriteria(
                    BackoffPolicy.LINEAR, 5, TimeUnit.MINUTES
                )
                .build()
            // REPLACE, no KEEP: con KEEP, una comprobación cercana vieja
            // (p. ej. en backoff de una versión anterior) impedía programar
            // la nueva tras actualizar/reiniciar y el aviso no salía.
            WorkManager.getInstance(context).enqueueUniqueWork(
                SOON_NAME, ExistingWorkPolicy.REPLACE, soonWork
            )
        }

        /**
         * Aviso al salir (2.1.1): si la actualización se detectó dentro de
         * la app y el usuario sale sin actualizar ni pulsar «Ahora no», al
         * minuto se comprueba fuera y llega la notificación. La decisión
         * final (no repetir la misma versión, permiso, canal) la toma el
         * UpdateNotifier, compartida con el monitor.
         */
        fun scheduleAfterExit(context: Context) {
            val pending = BaterionApp.pendingUpdateCode
            if (pending <= 0) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val exit = OneTimeWorkRequestBuilder<UpdateWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.LINEAR, 5, TimeUnit.MINUTES
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                EXIT_NAME, ExistingWorkPolicy.REPLACE, exit
            )
        }
    }
}
