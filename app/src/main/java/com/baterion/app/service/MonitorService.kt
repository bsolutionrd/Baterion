package com.baterion.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.baterion.app.BaterionApp
import com.baterion.app.MainActivity
import com.baterion.app.R
import com.baterion.app.data.AlertNotifier
import com.baterion.app.data.BatteryReader
import com.baterion.app.data.HzControl
import com.baterion.app.data.Mods250
import com.baterion.app.data.Repository
import com.baterion.app.data.UpdateCheckDecision
import com.baterion.app.data.UpdateNotifier
import com.baterion.app.domain.Calc
import com.baterion.app.widget.BaterionWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Monitor de batería: registra cargas, tiempo de pantalla desde la desconexión
 * y consumo en reposo, con notificación permanente visible. Todo local,
 * salvo la comprobación de actualización cada ~1 minuto (2.1.5): lee
 * update.json en la web oficial y, si hay versión nueva y la app no está
 * en primer plano, publica la notificación de actualización una vez por
 * versión, sin depender de que Android ejecute WorkManager a tiempo
 * (este queda como respaldo). Respeta el interruptor de Ajustes, el
 * «Ahora no» explícito y lastNotifiedUpdateCode.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var loop: Job? = null

    // Modo bolsillo (2.2.0): sensor de proximidad solo si el interruptor
    // está encendido; es de bajo consumo y se desregistra al apagarlo.
    private var pocketListener: SensorEventListener? = null
    @Volatile private var pocketNearSince: Long = 0L
    @Volatile private var pocketLastFiredAt: Long = 0L
    @Volatile private var pocketEnabled: Boolean = false

    /** Próxima comprobación de actualización del monitor (2.1.2).
     *  0 = en el primer tick tras arrancar el monitor. */
    @Volatile
    private var nextUpdateCheckAt: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    // Mods 2.5.0: pantalla apagada/encendida, desbloqueo y enchufe
    // para doze, radios, AOD y reactivar el límite al desconectar.
    private var modsReceiver: BroadcastReceiver? = null

    /** Último nivel visto: el modo de paso reacciona al cambiar el
     *  nivel (2.7.4), no solo al enchufar o en el tick de 1 min. */
    @Volatile private var lastBatteryLevel: Int = -1

    private fun registerModsReceiver() {
        if (modsReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val action = intent.action ?: return
                scope.launch {
                    runCatching {
                        when (action) {
                            Intent.ACTION_SCREEN_OFF ->
                                Mods250.onScreenOff(this@MonitorService)
                            Intent.ACTION_SCREEN_ON ->
                                Mods250.onScreenOn(this@MonitorService)
                            Intent.ACTION_USER_PRESENT ->
                                Mods250.onUserPresent(this@MonitorService)
                            Intent.ACTION_POWER_CONNECTED -> {
                                Mods250.onPowerChanged(this@MonitorService, true)
                                Repository(this@MonitorService)
                                    .reconcilePassThrough()
                            }
                            Intent.ACTION_POWER_DISCONNECTED -> {
                                Mods250.onPowerChanged(this@MonitorService, false)
                                // Desenchufado: bypass apagado (2.7.4).
                                Repository(this@MonitorService)
                                    .reconcilePassThrough()
                            }
                            Intent.ACTION_BATTERY_CHANGED -> {
                                // Al llegar al umbral/límite enchufado
                                // se activa; por debajo se apaga para
                                // que cargue normal (2.7.4).
                                val level = intent.getIntExtra(
                                    android.os.BatteryManager.EXTRA_LEVEL, -1
                                )
                                val scale = intent.getIntExtra(
                                    android.os.BatteryManager.EXTRA_SCALE, 100
                                )
                                val pct = if (level >= 0 && scale > 0)
                                    level * 100 / scale else -1
                                if (pct >= 0 && pct != lastBatteryLevel) {
                                    lastBatteryLevel = pct
                                    Repository(this@MonitorService)
                                        .reconcilePassThrough()
                                }
                            }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
            modsReceiver = receiver
        } catch (e: Exception) {
            // Sin receptor, el tick reconcilia igual cada minuto.
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannels()
        registerModsReceiver()
        startForegroundWith(notification("Baterion", "Monitor de batería activo"))
        if (loop?.isActive != true) {
            loop = scope.launch {
                // Al arrancar el monitor: restaurar/reaplicar Mods.
                runCatching {
                    Mods250.reconcile(this@MonitorService, Mods250.Trigger.APERTURA)
                        .forEach { AlertNotifier.show(this@MonitorService, it) }
                }
                val repo = Repository(this@MonitorService)
                var tickCount = 0
                while (isActive) {
                    try {
                        val prefs = repo.prefsStore.prefs.first()
                        pocketEnabled = prefs.pocketModeOn || prefs.pocketProOn
                        syncPocketSensor(prefs.pocketModeOn || prefs.pocketProOn)
                        if (!prefs.monitorOn) {
                            stopSelf()
                            break
                        }
                        // Actualización primero: un tick lento o con fallo
                        // no debe retrasar el aviso (2.1.4).
                        maybeCheckUpdate(prefs.updateNotifyOn)
                        val alerts = repo.tick()
                        alerts.forEach { AlertNotifier.show(this@MonitorService, it) }
                        if (tickCount % 5 == 0) { repo.recordSample(); BaterionWidget.refresh(this@MonitorService) }
                        tickCount++
                        val snap = BatteryReader.read(this@MonitorService)
                        val s = repo.prefsStore.session.first()
                        val healthPct = repo.healthPercentForNotification()
                        val (title, baseText) = notificationText(
                            snap.level, snap.pluggedIn, snap.charging, s, healthPct
                        )
                        // Mods 2.5.0: monitor de Hz reales y velocidad
                        // de red en la notificación, si están activados.
                        val hzSuffix = if (prefs.modsMasterOn && prefs.hzMonitorOn) {
                            HzControl.monitor(this@MonitorService).currentHz
                                ?.let { " · ${kotlin.math.round(it)} Hz" } ?: ""
                        } else ""
                        val netSuffix = Mods250.netSpeedText(this@MonitorService, prefs)
                            ?.let { " · $it" } ?: ""
                        // 2.6.0 notificación persistente configurable.
                        val effLimit = runCatching {
                            repo.effectiveLimit(prefs, snap, s)
                        }.getOrNull()
                        val cfgSuffix = buildString {
                            if (prefs.notifShowLimit) {
                                append(
                                    effLimit?.let { " · Límite $it%" }
                                        ?: " · Sin límite"
                                )
                            }
                            if (prefs.notifShowTemp) {
                                append(" · ${Calc.fmt1(snap.tempC)} °C")
                            }
                            if (prefs.notifShowHz && hzSuffix.isEmpty()) {
                                HzControl.monitor(this@MonitorService)
                                    .currentHz?.let {
                                        append(" · ${kotlin.math.round(it)} Hz")
                                    }
                            }
                        }
                        val drainRate = if (s.unplugTime > 0 && !snap.pluggedIn) {
                            val mins = (System.currentTimeMillis() - s.unplugTime) / 60000.0
                            if (mins >= 30) (s.unplugLevel - snap.level).coerceAtLeast(0) / (mins / 60.0) else null
                        } else null
                        val etaMin = snap.currentMa?.takeIf { it != 0 }?.let { cur ->
                            val counter = snap.chargeCounterMah
                            if (counter != null) {
                                val full = prefs.capacityMah
                                val mah = if (snap.charging) (full - counter).coerceAtLeast(0) else counter
                                (mah.toDouble() / kotlin.math.abs(cur) * 60).toLong()
                            } else null
                        }
                        val extra270 = com.baterion.app.domain.Redesign270.notificationExtra(
                            prefs.notifShowDrain, drainRate,
                            prefs.notifShowCurrent, snap.currentMa,
                            prefs.notifShowVoltage, snap.voltageV,
                            prefs.notifShowEta, etaMin
                        )
                        val text = baseText + hzSuffix + netSuffix + cfgSuffix + extra270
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

    /**
     * Comprobación de actualización desde el monitor (2.1.4), cada
     * ~1 minuto (cada tick) y solo con conexión. Fuera de la app notifica una vez
     * por versión; dentro manda el banner y se reprograma a los pocos
     * minutos para avisar al salir si no se actualizó. Si no se pudo
     * comprobar o publicar, reintenta en pocos minutos en vez de
     * esperar al siguiente ciclo. Con el interruptor apagado no gasta
     * red y queda debida para cuando se encienda.
     */
    private suspend fun maybeCheckUpdate(notifyEnabled: Boolean) {
        if (!notifyEnabled) return
        val now = System.currentTimeMillis()
        if (now < nextUpdateCheckAt) return
        if (BaterionApp.isForeground) {
            nextUpdateCheckAt = now + UPDATE_RETRY_MS
            return
        }
        if (!UpdateNotifier.hasConnection(this)) {
            // Sin conexión no se intenta; se reintenta en pocos minutos.
            nextUpdateCheckAt = now + UPDATE_RETRY_MS
            return
        }
        nextUpdateCheckAt = now + when (
            UpdateNotifier.checkAndNotify(this)
        ) {
            UpdateCheckDecision.RETRY -> UPDATE_RETRY_MS
            else -> UPDATE_CHECK_INTERVAL_MS
        }
    }

    private fun syncPocketSensor(enabled: Boolean) {
        val sm = getSystemService(SensorManager::class.java) ?: return
        if (!enabled) {
            pocketListener?.let { sm.unregisterListener(it) }
            pocketListener = null
            pocketNearSince = 0L
            return
        }
        if (pocketListener != null) return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY) ?: return
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val value = event?.values?.firstOrNull() ?: return
                val near = value < sensor.maximumRange
                val now = System.currentTimeMillis()
                if (!near) { pocketNearSince = 0L; return }
                if (pocketNearSince == 0L) pocketNearSince = now
                val pm = getSystemService(PowerManager::class.java)
                val screenOn = pm?.isInteractive == true
                if (Calc.pocketShouldAlert(
                        pocketEnabled, screenOn, true,
                        pocketNearSince, now, pocketLastFiredAt
                    )
                ) {
                    pocketLastFiredAt = now
                    AlertNotifier.show(
                        this@MonitorService,
                        com.baterion.app.data.AlertEvent(
                            Repository.ID_POCKET,
                            "Pantalla encendida en el bolsillo",
                            "Lleva más de un minuto encendida y tapada: eso " +
                                "drena sin que lo notes. Bloquea el teléfono " +
                                "antes de guardarlo."
                        )
                    )
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        pocketListener = listener
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onDestroy() {
        modsReceiver?.let {
            try { unregisterReceiver(it) } catch (e: Exception) {}
        }
        modsReceiver = null
        loop?.cancel()
        syncPocketSensor(false)
        super.onDestroy()
    }

    private fun notificationText(
        level: Int, pluggedIn: Boolean, charging: Boolean,
        s: com.baterion.app.data.SessionState,
        healthPct: Double? = null
    ): Pair<String, String> {
        // 2.4.0: salud real en la notificación del monitor.
        val healthSuffix = healthPct?.let { " · Salud ${Calc.fmt1(it)}%" } ?: ""
        if (pluggedIn) {
            val mins = if (s.chargeStartTime > 0)
                (System.currentTimeMillis() - s.chargeStartTime) / 60000L else 0
            return (if (charging) "Cargando · $level%" else "Conectado · $level%") to
                "Desde ${s.chargeStartLevel}% hace ${Calc.fmtDuration(mins)}$healthSuffix"
        }
        val sinceMin = if (s.unplugTime > 0)
            (System.currentTimeMillis() - s.unplugTime) / 60000L else 0
        val used = (s.unplugLevel - level).coerceAtLeast(0)
        val title = "Con batería · ${Calc.fmtDuration(sinceMin)}" +
            if (s.unplugTime > 0) " desde las ${Calc.fmtTime(s.unplugTime)}" else ""
        val text = "Pantalla encendida ${Calc.fmtDuration(s.screenOnSec / 60)} · " +
            "$used% usado desde que se desconectó$healthSuffix"
        return title to text
    }

    private fun notification(title: String, text: String, discreet: Boolean = false): Notification {
        val pending = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, AlertNotifier.CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (discreet) "Baterion" else title)
            .setContentText(if (discreet) "Monitor de batería activo" else text)
            .setContentIntent(pending)
            .setOngoing(true)
            .setShowWhen(false)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            // Permanente y silenciosa: no se puentea al reloj.
            .setLocalOnly(true)
            .build()
    }

    private fun startForegroundWith(notif: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun createChannels() = AlertNotifier.ensureChannels(this)

    companion object {
        private const val NOTIF_ID = 1001
        private const val UPDATE_CHECK_INTERVAL_MS =
            com.baterion.app.data.UpdateChecker.MONITOR_CHECK_INTERVAL_MS
        private const val UPDATE_RETRY_MS =
            com.baterion.app.data.UpdateChecker.MONITOR_RETRY_MS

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
            scope.launch { startIfEnabledNow(context) }
        }

        /** Versión suspendida para BootReceiver con goAsync (2.1.4). */
        suspend fun startIfEnabledNow(context: Context) {
            val prefs = Repository(context).prefsStore.prefs.first()
            if (prefs.monitorOn) {
                try { start(context) } catch (e: Exception) { /* sin permiso aún */ }
            }
        }
    }
}
