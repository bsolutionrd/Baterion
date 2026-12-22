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

/** Registro horario de nivel: la curva del día no depende de abrir la app. */
class LevelWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val repo = Repository(applicationContext)
            repo.tick().forEach { AlertNotifier.show(applicationContext, it) }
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
            LevelWorker.schedule(context)
            UpdateWorker.schedule(context)
            MonitorService.startIfEnabled(context)
        }
    }
}
