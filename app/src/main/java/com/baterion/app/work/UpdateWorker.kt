package com.baterion.app.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.baterion.app.BaterionApp
import com.baterion.app.data.AlertNotifier
import com.baterion.app.data.PrefsStore
import com.baterion.app.data.UpdateChecker
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Comprobación de actualizaciones en segundo plano, cada ~12 horas y solo
 * con conexión y batería no baja, para respetar la batería. Si hay una
 * versión nueva y el usuario está fuera de la app, le llega una
 * notificación de «actualización disponible», una sola vez por versión.
 * La única conexión es leer update.json en la web oficial; no se envía
 * ningún dato del teléfono.
 */
class UpdateWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val ctx = applicationContext
            val store = PrefsStore(ctx)
            val prefs = store.prefs.first()
            if (!prefs.updateNotifyOn) return Result.success()
            // Dentro de la app manda el banner automático, no la notificación.
            if (BaterionApp.isForeground) return Result.success()
            val info = UpdateChecker.fetch() ?: return Result.success()
            val installedCode = runCatching {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                    .longVersionCode.toInt()
            }.getOrDefault(0)
            val session = store.session.first()
            if (UpdateChecker.shouldNotify(
                    info, installedCode,
                    session.lastNotifiedUpdateCode, prefs.updateNotifyOn
                )
            ) {
                AlertNotifier.showUpdate(ctx, info)
                store.updateSession {
                    it.copy(lastNotifiedUpdateCode = info.versionCode)
                }
            }
            Result.success()
        } catch (e: Exception) {
            Result.success()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(
                12, TimeUnit.HOURS
            ).setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "baterion-update-check", ExistingPeriodicWorkPolicy.KEEP, request
            )
        }
    }
}
