package com.baterion.app.data

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.baterion.app.R
import com.baterion.app.domain.Calc
import com.baterion.app.domain.Features260Extra
import com.baterion.app.domain.Mods250Logic
import com.baterion.app.domain.Prefs
import com.baterion.app.service.ChargeLimitTile
import com.baterion.app.service.PassThroughTile
import java.util.function.Consumer
import kotlinx.coroutines.flow.first

/**
 * Baterion 2.6.0, pieza D (funciones 11-20): capa de datos.
 *
 * Solo lecturas y helpers registrables; no toca MonitorService,
 * PrefsStore ni la UI. La integración decide cuándo llamar a cada
 * cosa y dónde guardar el estado (ver reporte de la pieza).
 * La lógica de decisión vive en [Features260Extra] (pura, testeada).
 */

// =====================================================================
// 12 + 14. Códigos reales de batería (salud, enchufe) que
// BatterySnapshot no guarda: se leen del intent pegajoso.
// =====================================================================

object BatterySignals260 {

    data class Snapshot(
        val healthCode: Int,
        val pluggedCode: Int,
        val levelPct: Int,
        val charging: Boolean,
        val present: Boolean,
        val tempC: Double,
        val voltageV: Double,
        val plugType: Features260Extra.PlugType,
        val assessment: Features260Extra.BatterySignalAssessment,
        val wireless: Features260Extra.WirelessDecision
    )

    /** EXTRA_PLUGGED crudo (4 = inalámbrico Qi); 0 si no hay lectura. */
    fun pluggedCode(context: Context): Int {
        val intent = stickyBatteryIntent(context) ?: return 0
        return intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
    }

    fun read(
        context: Context,
        healthPercent: Double? = null,
        wirelessEnabled: Boolean = false,
        wirelessLimitPct: Int? = null,
        wirelessHeatAlreadyFired: Boolean = false
    ): Snapshot {
        val intent = stickyBatteryIntent(context)
        val levelRaw = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val level = if (levelRaw >= 0 && scale > 0) levelRaw * 100 / scale else 0
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
            ?.takeIf { it > 0 } ?: Features260Extra.HEALTH_UNKNOWN
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val tempC = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val voltageV = (intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000.0
        val present = intent?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: true
        return Snapshot(
            healthCode = healthCode,
            pluggedCode = plugged,
            levelPct = level,
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL,
            present = present,
            tempC = tempC,
            voltageV = voltageV,
            plugType = Features260Extra.plugType(plugged),
            assessment = Features260Extra.batterySignals(
                healthCode = healthCode,
                tempC = tempC,
                voltageV = voltageV,
                present = present,
                levelPct = level,
                healthPercent = healthPercent
            ),
            wireless = Features260Extra.wirelessDecision(
                pluggedCode = plugged,
                levelPct = level,
                tempC = tempC,
                enabled = wirelessEnabled,
                configuredLimitPct = wirelessLimitPct,
                alreadyFired = wirelessHeatAlreadyFired
            )
        )
    }

    private fun stickyBatteryIntent(context: Context): Intent? = try {
        context.applicationContext.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
    } catch (e: Exception) {
        null
    }
}

// =====================================================================
// 11 + 15. Tendencia de salud y estadísticas por cargador desde la
// base de datos existente (sin tablas nuevas).
// =====================================================================

object HealthTrend260 {

    /**
     * Tendencia desde las lecturas firmes guardadas (full_readings)
     * contra la capacidad configurada, igual que la pantalla de
     * Salud. Sin 3 meses firmes devuelve SIN_DATOS, no una fecha.
     */
    suspend fun load(
        context: Context,
        now: Long = System.currentTimeMillis()
    ): Features260Extra.HealthTrend {
        val repo = Repository(context)
        val capacity = repo.prefsStore.prefs.first().capacityMah
        val points = repo.readings().first().mapNotNull { reading ->
            Calc.healthPercent(reading.mah, capacity)?.let { pct ->
                Triple(reading.time, pct, true)
            }
        }
        return Features260Extra.healthTrendFromPoints(points, now)
    }
}

object ChargerStats260 {

    /**
     * Estadísticas por firma de cargador desde charge_sessions. La
     * tabla no guarda el tipo de enchufe, así que las sesiones
     * históricas salen como «tipo no registrado»; para separar Qi de
     * cable en el futuro haría falta guardar EXTRA_PLUGGED al cerrar
     * la sesión (integración, no esta pieza).
     */
    suspend fun load(context: Context): List<Features260Extra.ChargerStats> {
        val sessions = Repository(context).chargeSessions().first().map {
            com.baterion.app.domain.ChargeSessionInfo(
                start = it.start, end = it.end,
                fromLevel = it.fromLevel, toLevel = it.toLevel,
                maxWatts = it.maxWatts, maxTempC = it.maxTempC,
                estCapacityMah = it.estCapacityMah
            )
        }
        return Features260Extra.chargerStats(sessions)
    }
}

// =====================================================================
// 13. Modo bolsillo mejorado: sensor de proximidad registrable.
// No toca MonitorService: la integración lo crea, lo enciende con el
// interruptor y recibe las decisiones (avisar). Nunca apaga la
// pantalla por sí mismo: canTurnOff queda en false hasta que exista
// un mecanismo real (administrador de dispositivo/accesibilidad).
// =====================================================================

class PocketProximityWatcher(
    context: Context,
    private val onDecision: (Features260Extra.PocketDecision) -> Unit
) {
    private val appContext = context.applicationContext

    var alertAfterMs: Long = 60_000L
    var turnOffAfterMs: Long = 180_000L
    var cooldownMs: Long = 30L * 60_000L

    @Volatile private var nearSince: Long = 0L
    @Volatile private var lastFiredAt: Long = 0L
    @Volatile private var listener: SensorEventListener? = null

    fun hasSensor(): Boolean =
        sensorManager()?.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null

    fun isRunning(): Boolean = listener != null

    /** Registra el sensor (bajo consumo). false si no hay sensor o
     *  Android rechaza el registro: la UI debe decirlo, no fingirlo. */
    @Synchronized
    fun start(): Boolean {
        if (listener != null) return true
        val sm = sensorManager() ?: return false
        val sensor = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY) ?: return false
        val newListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val value = event?.values?.firstOrNull() ?: return
                val now = System.currentTimeMillis()
                val near = Features260Extra.pocketIsNear(value, sensor.maximumRange)
                if (!near) {
                    nearSince = 0L
                    return
                }
                if (nearSince == 0L) nearSince = now
                val pm = appContext.getSystemService(PowerManager::class.java)
                val decision = Features260Extra.pocketDecision(
                    enabled = true,
                    screenOn = pm?.isInteractive == true,
                    proximityNear = true,
                    nearSince = nearSince,
                    now = now,
                    lastFiredAt = lastFiredAt,
                    alertAfterMs = alertAfterMs,
                    turnOffAfterMs = turnOffAfterMs,
                    cooldownMs = cooldownMs,
                    canTurnOff = false
                )
                if (decision.action != Features260Extra.PocketAction.NADA) {
                    lastFiredAt = now
                    onDecision(decision)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        val registered = try {
            sm.registerListener(newListener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        } catch (e: Exception) {
            false
        }
        if (registered) listener = newListener
        return registered
    }

    @Synchronized
    fun stop() {
        val current = listener ?: return
        try {
            sensorManager()?.unregisterListener(current)
        } catch (e: Exception) { /* ya desregistrado */ }
        listener = null
        nearSince = 0L
    }

    private fun sensorManager(): SensorManager? = try {
        appContext.getSystemService(SensorManager::class.java)
    } catch (e: Exception) {
        null
    }
}

// =====================================================================
// 16. Ahorro por app vía Shizuku. La lista blanca de
// WakelockUserService ya permite exactamente
//   am set-standby-bucket <paquete> (active|working_set|frequent|rare|restricted)
//   am get-standby-bucket <paquete>
// así que no hace falta ampliarla. Sin Shizuku no se aplica nada y
// el plan guiado manda a los ajustes de Samsung.
// =====================================================================

object AppSaving260 {

    enum class State {
        APLICADO, APLICADO_SIN_VERIFICAR, NO_APLICADO,
        SIN_SHIZUKU, PAQUETE_INVALIDO
    }

    data class Result(
        val state: State,
        val requestedBucket: Features260Extra.StandbyBucket,
        /** Cubo leído tras aplicar; null si no se pudo verificar. */
        val verifiedBucket: Features260Extra.StandbyBucket?,
        val command: String?,
        val message: String
    )

    /** Cubo actual de la app, o null sin Shizuku/paquete inválido. */
    suspend fun readBucket(
        context: Context,
        packageName: String
    ): Features260Extra.StandbyBucket? {
        val command = Features260Extra.standbyBucketQueryCommand(packageName)
            ?: return null
        if (WakelockReader.state(context) != WakelockState.LISTO) return null
        val out = WakelockReader.shell(context, command)
        return Features260Extra.parseStandbyBucket(out)
    }

    /**
     * Aplica el cubo y lo verifica leyéndolo de vuelta. Solo dice
     * APLICADO si la lectura confirma el cubo pedido: Android puede
     * rechazar el cambio (apps del sistema, restricciones del
     * fabricante) y eso se declara, no se finge.
     */
    suspend fun apply(
        context: Context,
        packageName: String,
        bucket: Features260Extra.StandbyBucket
    ): Result {
        val command = Features260Extra.standbyBucketCommand(packageName, bucket)
            ?: return Result(
                State.PAQUETE_INVALIDO, bucket, null, null,
                "Nombre de paquete no válido: no se ejecutó ningún comando."
            )
        val shizuku = WakelockReader.state(context)
        if (shizuku != WakelockState.LISTO) {
            return Result(
                State.SIN_SHIZUKU, bucket, null, command,
                when (shizuku) {
                    WakelockState.NO_INSTALADO ->
                        "Shizuku no está instalado. Sin él, hazlo en " +
                            "Ajustes → Cuidado del dispositivo → Batería → " +
                            "Límites de uso en segundo plano."
                    WakelockState.NO_ACTIVO ->
                        "Shizuku está instalado pero no activo. Inícialo " +
                            "y vuelve a intentarlo, o usa los ajustes de " +
                            "Samsung."
                    WakelockState.SIN_AUTORIZAR ->
                        "Shizuku no ha autorizado a Baterion todavía."
                    else -> "Shizuku no está listo ahora mismo."
                }
            )
        }
        val out = WakelockReader.shell(context, command)
        if (out.startsWith("ERROR")) {
            return Result(
                State.NO_APLICADO, bucket, null, command,
                "Android rechazó el cambio ($out). No se aplicó nada; " +
                    "prueba en los ajustes de Samsung."
            )
        }
        val verified = readBucket(context, packageName)
        return when {
            verified == bucket -> Result(
                State.APLICADO, bucket, verified, command,
                "Reposo «${bucket.label}» aplicado y verificado. " +
                    bucket.detail
            )
            verified != null -> Result(
                State.NO_APLICADO, bucket, verified, command,
                "Se pidió «${bucket.label}» pero la app quedó en " +
                    "«${verified.label}»: el sistema no aceptó el cambio."
            )
            else -> Result(
                State.APLICADO_SIN_VERIFICAR, bucket, null, command,
                "El comando se ejecutó pero no se pudo leer el cubo de " +
                    "vuelta: no se da por verificado."
            )
        }
    }
}

// =====================================================================
// 17. Texto de la notificación persistente desde la lectura actual.
// El monitor sigue construyendo su notificación; la integración le
// pasa este texto cuando el usuario configure los flags.
// =====================================================================

object PersistentNotif260 {

    fun text(
        context: Context,
        config: Features260Extra.PersistentNotifConfig,
        limitPct: Int?,
        currentHz: Double? = null
    ): Features260Extra.NotifText {
        val snap = BatteryReader.read(context)
        return Features260Extra.persistentNotificationText(
            config = config,
            input = Features260Extra.PersistentNotifInput(
                levelPct = snap.level,
                charging = snap.charging,
                pluggedIn = snap.pluggedIn,
                limitPct = limitPct,
                currentHz = currentHz,
                tempC = snap.tempC
            )
        )
    }
}

// =====================================================================
// 18. Historial de límites: puente con la decisión de Mods250.
// Guardar la cadena codificada es de la integración (nueva clave en
// PrefsStore); aquí solo se construye la entrada y se añade.
// =====================================================================

object LimitHistory260 {

    /**
     * Traduce la fuente de [Mods250Logic.LimitDecision]. BASE mezcla
     * horario/cargador/manual y no se puede afinar sin más datos: se
     * guarda como DESCONOCIDA antes que inventar «manual». Si la
     * integración sabe la fuente fina, que pase la suya a [record].
     */
    fun fromModsSource(
        source: Mods250Logic.LimitSource
    ): Features260Extra.LimitSource = when (source) {
        Mods250Logic.LimitSource.VIAJE -> Features260Extra.LimitSource.VIAJE
        Mods250Logic.LimitSource.WIFI -> Features260Extra.LimitSource.WIFI
        Mods250Logic.LimitSource.CINE -> Features260Extra.LimitSource.CINE
        Mods250Logic.LimitSource.LENTA_NOCHE ->
            Features260Extra.LimitSource.LENTA_NOCHE
        Mods250Logic.LimitSource.HORARIO_MULTIPLE ->
            Features260Extra.LimitSource.HORARIO_MULTIPLE
        Mods250Logic.LimitSource.BASE,
        Mods250Logic.LimitSource.NINGUNO ->
            Features260Extra.LimitSource.DESCONOCIDA
    }

    /** Entrada desde la decisión vigente; null si no hay límite. */
    fun entryFromDecision(
        decision: Mods250Logic.LimitDecision,
        now: Long = System.currentTimeMillis()
    ): Features260Extra.LimitHistoryEntry? {
        val limit = decision.limitPct ?: return null
        return Features260Extra.LimitHistoryEntry(
            appliedAt = now,
            limitPct = limit,
            source = fromModsSource(decision.source)
        )
    }

    /** Añade al historial codificado (con anti-duplicado de 1 min). */
    fun record(
        encoded: String,
        limitPct: Int,
        source: Features260Extra.LimitSource,
        now: Long = System.currentTimeMillis()
    ): String = Features260Extra.appendLimitHistory(
        encoded,
        Features260Extra.LimitHistoryEntry(now, limitPct, source)
    )
}

// =====================================================================
// 19. Autonomía antes/después: puente con los ritmos ya guardados
// en Prefs (drainBeforePerHour/drainAfterPerHour, sin fecha ni
// duración: el informe lo declara) y el intent de compartir.
// =====================================================================

object Autonomy260 {

    fun compareFromPrefs(prefs: Prefs): Features260Extra.AutonomyComparison? {
        val before = prefs.drainBeforePerHour?.takeIf { it > 0 } ?: return null
        val after = prefs.drainAfterPerHour?.takeIf { it > 0 } ?: return null
        return Features260Extra.compareAutonomy(
            before = Features260Extra.AutonomyMeasurement(
                label = "Antes", measuredAt = 0L, drainPerHour = before
            ),
            after = Features260Extra.AutonomyMeasurement(
                label = "Después", measuredAt = 0L, drainPerHour = after
            )
        )
    }

    /** Intent de compartir el informe (la actividad lo lanza). */
    fun shareIntent(reportText: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Prueba de autonomía — Baterion")
            putExtra(Intent.EXTRA_TEXT, reportText)
        }
        return Intent.createChooser(send, "Compartir informe")
    }
}

// =====================================================================
// 20. Accesos bloqueo/AOD: sondeo real e intents a ajustes.
// Los tiles ya existen (ChargeLimitTile/PassThroughTile) y los
// atajos del icono también (shortcuts.xml): aquí solo se comprueba
// qué hay y se ofrece pedir la instalación del tile (Android 13+).
// =====================================================================

object LockAod260 {

    private const val AOD_PACKAGE = "com.samsung.android.app.aodservice"
    private const val AOD_ACTIVITY =
        "com.samsung.android.app.aodservice.settings.AodSettingsActivity"

    /** ¿Existe la pantalla de AOD de Samsung en este teléfono? */
    fun aodSettingsAvailable(context: Context): Boolean = try {
        val intent = Intent().setComponent(ComponentName(AOD_PACKAGE, AOD_ACTIVITY))
        context.packageManager.resolveActivity(intent, 0) != null
    } catch (e: Exception) {
        false
    }

    fun probe(context: Context): Features260Extra.LockAodAccess =
        Features260Extra.lockAodAccess(
            sdkInt = Build.VERSION.SDK_INT,
            aodSettingsAvailable = aodSettingsAvailable(context),
            tilesRegistered = true,
            shortcutsAvailable = true
        )

    /** Intent a los ajustes de AOD de Samsung, o de pantalla si no hay. */
    fun aodSettingsIntent(context: Context): Intent =
        if (aodSettingsAvailable(context)) {
            Intent().setComponent(ComponentName(AOD_PACKAGE, AOD_ACTIVITY))
        } else {
            Intent(Settings.ACTION_DISPLAY_SETTINGS)
        }

    fun openAodSettings(context: Context): Boolean =
        AppActions.openAlwaysOnDisplay(context)

    fun lockSettingsIntent(): Intent = Intent(Settings.ACTION_SECURITY_SETTINGS)

    fun openLockSettings(context: Context): Boolean = try {
        context.startActivity(
            lockSettingsIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    } catch (e: Exception) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e2: Exception) {
            false
        }
    }

    /**
     * Pide al sistema que ofrezca añadir el tile al panel (Android
     * 13+). true = la petición salió; el usuario decide en el
     * diálogo del sistema, así que no significa «tile añadido».
     */
    fun requestAddTile(
        context: Context,
        route: Features260Extra.AccessRoute
    ): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val (tileClass, label) = when (route) {
            Features260Extra.AccessRoute.TILE_LIMITE ->
                ChargeLimitTile::class.java to "Límite de carga"
            Features260Extra.AccessRoute.TILE_MODO_PASO ->
                PassThroughTile::class.java to "Modo de paso"
            else -> return false
        }
        return try {
            val sbm = context.getSystemService(StatusBarManager::class.java)
                ?: return false
            sbm.requestAddTileService(
                ComponentName(context, tileClass),
                label,
                Icon.createWithResource(context, R.drawable.ic_notification),
                context.mainExecutor,
                Consumer<Int> { /* el resultado lo ve el usuario en el diálogo */ }
            )
            true
        } catch (e: Exception) {
            false
        }
    }
}
