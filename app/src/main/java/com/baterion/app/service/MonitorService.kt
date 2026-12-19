package com.baterion.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.baterion.app.MainActivity
import com.baterion.app.R
import com.baterion.app.data.AlertEvent
import com.baterion.app.data.BatteryReader
import com.baterion.app.data.Repository
import com.baterion.app.domain.Calc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Monitor de batería: registra cargas, tiempo de pantalla desde la desconexión
 * y consumo en reposo, con notificación permanente visible. Todo local.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannels()
        startForegroundWith(notification("Baterion", "Monitor de batería activo"))
        if (loop?.isActive != true) {
            loop = scope.launch {
                val repo = Repository(this@MonitorService)
                var tickCount = 0
                while (isActive) {
                    try {
                        val prefs = repo.prefsStore.prefs.first()
                        if (!prefs.monitorOn) {
                            stopSelf()
                            break
                        }
                        val alerts = repo.tick()
                        alerts.forEach { showAlert(it) }
                        if (tickCount % 5 == 0) repo.recordSample()
                        tickCount++
                        val snap = BatteryReader.read(this@MonitorService)
                        val s = repo.prefsStore.session.first()
                        val (title, text) = notificationText(snap.level, snap.charging, s)
                        val nm = getSystemService(NotificationManager::class.java)
                        nm.notify(NOTIF_ID, notification(title, text, prefs.hideNotification))
                    } catch (e: Exception) {
                        // Un fallo de lectura no debe tumbar el monitor.
                    }
                    delay(60_000L)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        loop?.cancel()
        super.onDestroy()
    }

    private fun notificationText(
        level: Int, charging: Boolean,
        s: com.baterion.app.data.SessionState
    ): Pair<String, String> {
        if (charging) {
            val mins = if (s.chargeStartTime > 0)
                (System.currentTimeMillis() - s.chargeStartTime) / 60000L else 0
            return "Cargando · $level%" to
                "Desde ${s.chargeStartLevel}% hace ${Calc.fmtDuration(mins)}"
        }
        val sinceMin = if (s.unplugTime > 0)
            (System.currentTimeMillis() - s.unplugTime) / 60000L else 0
        val used = (s.unplugLevel - level).coerceAtLeast(0)
        val title = "Con batería · ${Calc.fmtDuration(sinceMin)}" +
            if (s.unplugTime > 0) " desde las ${Calc.fmtTime(s.unplugTime)}" else ""
        val text = "Pantalla encendida ${Calc.fmtDuration(s.screenOnSec / 60)} · " +
            "$used% usado desde que se desconectó"
        return title to text
    }

    private fun notification(title: String, text: String, discreet: Boolean = false): Notification {
        val pending = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (discreet) "Baterion" else title)
            .setContentText(if (discreet) "Monitor de batería activo" else text)
            .setContentIntent(pending)
            .setOngoing(true)
            .setShowWhen(false)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun showAlert(alert: AlertEvent) {
        val pending = PendingIntent.getActivity(
            this, alert.title.hashCode(), Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(alert.title.hashCode(), notif)
    }

    private fun startForegroundWith(notif: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        // Sin badge en el icono aunque la notificación esté activa: el canal
        // se crea con setShowBadge(false). Como eso no se puede cambiar en un
        // canal ya creado, los canales viejos (con badge) se borran y se usan
        // canales nuevos sin badge.
        nm.deleteNotificationChannel(OLD_CHANNEL_MONITOR)
        nm.deleteNotificationChannel(OLD_CHANNEL_ALERTS)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MONITOR, "Monitor de batería", NotificationManager.IMPORTANCE_LOW)
                .apply {
                    description = "Notificación permanente del monitor de Baterion"
                    setShowBadge(false)
                }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Alertas de batería", NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    description = "Alertas de carga, temperatura y resumen matutino"
                    setShowBadge(false)
                }
        )
    }

    companion object {
        private const val NOTIF_ID = 1001
        private const val CHANNEL_MONITOR = "baterion_monitor_sin_badge"
        private const val CHANNEL_ALERTS = "baterion_alerts_sin_badge"
        private const val OLD_CHANNEL_MONITOR = "baterion_monitor"
        private const val OLD_CHANNEL_ALERTS = "baterion_alerts"

        fun start(context: Context) {
            val intent = Intent(context, MonitorService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
        }

        fun startIfEnabled(context: Context) {
            val scope = CoroutineScope(Dispatchers.IO)
            scope.launch {
                val prefs = Repository(context).prefsStore.prefs.first()
                if (prefs.monitorOn) {
                    try { start(context) } catch (e: Exception) { /* sin permiso aún */ }
                }
            }
        }
    }
}
