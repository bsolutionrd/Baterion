package com.baterion.app.data

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.ContentResolver
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.baterion.app.db.BaterionDb
import com.baterion.app.domain.Calc
import com.baterion.app.domain.Doze250
import com.baterion.app.domain.Extras250Logic
import com.baterion.app.domain.Hz250
import com.baterion.app.domain.Mods250Logic
import com.baterion.app.domain.Prefs
import com.baterion.app.domain.Profiles250
import com.baterion.app.domain.ResolutionPreset
import java.util.Calendar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Integrador de Mods 2.5.0: une los bloques A–E con la app.
 *
 * - La configuración vive en [Prefs] (DataStore, ver PrefsStore).
 * - El estado runtime (originales de brillo/sync/doze/límite puestos
 *   por perfiles, radios apagadas por nosotros, foto del ultra
 *   ahorro, historial de Hz, límite desactivado temporalmente) vive
 *   en SharedPreferences propio, igual que DozeControl/Extras250:
 *   así el tick de [Repository] no lo pisa y sobrevive a que el
 *   monitor muera; [reconcile] al abrir/arrancar/boot lo restaura o
 *   reaplica según la configuración guardada.
 * - Interruptor maestro apagado: restaura Hz, doze/pantalla apagada,
 *   extras, radios, límite puesto por Mods y sale del ultra ahorro.
 *   Encendido o «recargar perfiles»: reaplica lo guardado.
 * - Nada se afirma sin confirmación del sistema: cada acción
 *   devuelve el texto honesto de su bloque.
 */
object Mods250 {

    private const val PREFS = "baterion_mods250"
    private val mutex = Mutex()
    private val netMeter = NetworkSpeedMeter()

    enum class Trigger {
        APERTURA, MONITOR, ARRANQUE, MANUAL,
        /** Pantalla/enchufe/desbloqueo: sin freno de 20 s, pero sí
         *  respeta la pausa tras un toque manual de Hz (2.7.6). */
        EVENTO
    }

    // ---- Runtime (SharedPreferences propio) ----

    private fun rp(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun getS(context: Context, key: String): String? =
        rp(context).getString(key, null)

    private fun putS(context: Context, key: String, value: String?) {
        val e = rp(context).edit()
        if (value == null) e.remove(key) else e.putString(key, value)
        e.commit()
    }

    private fun getB(context: Context, key: String): Boolean =
        rp(context).getBoolean(key, false)

    private fun putB(context: Context, key: String, value: Boolean) {
        rp(context).edit().putBoolean(key, value).commit()
    }

    private fun getL(context: Context, key: String): Long =
        rp(context).getLong(key, 0L)

    private fun putL(context: Context, key: String, value: Long) {
        rp(context).edit().putLong(key, value).commit()
    }

    fun limitTempDisabled(context: Context): Boolean =
        getB(context, "limit_temp_disabled")

    fun clearLimitTempDisabled(context: Context) {
        putB(context, "limit_temp_disabled", false)
    }

    /** true si el límite puesto en el sistema lo puso un horario
     *  múltiple: al acabar la ventana hay que retirarlo si no hay
     *  otro límite vigente (ensureChargeLimit). */
    fun scheduleLimitApplied(context: Context): Boolean =
        getB(context, "schedule_limit_applied")

    fun setScheduleLimitApplied(context: Context, applied: Boolean) {
        putB(context, "schedule_limit_applied", applied)
    }

    /**
     * Protección de Samsung que había antes de la pausa por calor
     * (2.7.5), para restaurarla tal cual al enfriar: si había
     * Básica, vuelve Básica. Triple (protect, umbral, modo de
     * pausa); null si no hay pausa registrada. Solo se restaura
     * si la pausa fue con límite: con modo de paso la protección
     * no se tocó y no hay nada que deshacer.
     */
    fun heatPausePrior(context: Context): Triple<Int?, Int?, String?>? {
        val raw = getS(context, "heat_pause_prior") ?: return null
        val parts = raw.split("|")
        if (parts.size !in 2..3) return null
        return Triple(
            parts[0].toIntOrNull(), parts[1].toIntOrNull(),
            parts.getOrNull(2)?.takeIf { it.isNotBlank() }
        )
    }

    fun setHeatPausePrior(
        context: Context, protect: Int?, threshold: Int?,
        mode: String? = null
    ) {
        putS(
            context, "heat_pause_prior",
            if (protect == null && threshold == null && mode == null) null
            else "${protect ?: ""}|${threshold ?: ""}|${mode ?: ""}"
        )
    }

    fun hzHistory(context: Context): Profiles250.HzHistory =
        Profiles250.HzHistory.decode(getS(context, "hz_history"))

    fun clearHzHistory(context: Context) {
        putS(context, "hz_history", null)
        putL(context, "hz_history_last_at", 0L)
    }

    fun appliedMods(context: Context): Mods250Logic.AppliedMods =
        Mods250Logic.AppliedMods(
            hzOriginalSaved = HzControl.savedOriginal(context) != null,
            dozeApplied = DozeControl.appliedState(context) != null,
            extrasOriginals = Extras250.pendingOriginalCount(context),
            radiosOffSaved = getS(context, "radio_screenoff_prev") != null ||
                getS(context, "radio_sleep_prev") != null ||
                getS(context, "profile_data_before") != null,
            limitAppliedByMods = getS(context, "limit_before") != null,
            ultraActive = getS(context, "ultra_snapshot") != null,
            // Original guardado: el maestro apagado lo restaura.
            statusBarOriginalSaved =
                StatusBarBatteryControl.hasOriginals(context)
        )

    // ---- Configuración derivada de Prefs ----

    fun dozeConfig(prefs: Prefs): Doze250.Config = Doze250.Config(
        powerSaverOnScreenOff = prefs.screenOffSaverOn,
        syncOffOnScreenOff = prefs.screenOffSyncOffOn,
        quickDozeOn = prefs.quickDozeOn,
        maintenanceMode = runCatching {
            Doze250.MaintenanceMode.valueOf(prefs.dozeMaintenanceMode)
        }.getOrDefault(Doze250.MaintenanceMode.INTERVALO),
        maintenanceIntervalMinutes = prefs.dozeMaintenanceMinutes,
        ignoreWhileCharging = prefs.dozeIgnoreCharging
    )

    fun hzRanges(prefs: Prefs): Hz250.HzRanges = Hz250.HzRanges(
        normal = Hz250.HzRange(prefs.hzNormalMin, prefs.hzNormalMax),
        ahorro = Hz250.HzRange(prefs.hzSaverMin, prefs.hzSaverMax),
        bateriaBaja = Hz250.HzRange(prefs.hzLowMin, prefs.hzLowMax)
    )

    fun profiles(prefs: Prefs): List<Profiles250.FullProfile> =
        Profiles250.decodeProfiles(prefs.profiles250)

    private fun minuteAndDay(now: Long): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        // Calendar: domingo=1..sábado=7 -> Profiles250: lunes=1..domingo=7.
        val day = when (val d = cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SUNDAY -> 7
            else -> d - 1
        }
        return minute to day
    }

    /** Perfil vigente (app > hora > manual) según interruptores. */
    fun resolvedProfile(
        context: Context,
        prefs: Prefs,
        now: Long = System.currentTimeMillis()
    ): Pair<Profiles250.FullProfile?, Profiles250.ProfileSource> {
        val (minute, day) = minuteAndDay(now)
        val manual = Profiles250.ProfileId.entries
            .firstOrNull { it.name == prefs.manualProfileId }
        val foreground = if (prefs.profileByAppOn) {
            HzControl.foregroundPackage(context)
        } else null
        return Profiles250.resolveFullProfile(
            profiles = profiles(prefs),
            manualProfileId = manual,
            minuteOfDay = minute,
            dayOfWeek = day,
            windows = if (prefs.profileByTimeOn) {
                Profiles250.decodeWindows(prefs.profileWindows)
            } else emptyList(),
            foregroundPackage = foreground,
            appRules = if (prefs.profileByAppOn) {
                Profiles250.decodeAppRules(prefs.profileAppRules)
            } else emptyList()
        )
    }

    // ---- Reconcile principal (abrir / tick / boot) ----

    /**
     * Red de seguridad: si el maestro está apagado restaura lo que
     * quede aplicado; si está encendido reaplica lo guardado (Hz
     * efectivo, doze, radios por horario, perfil vigente, brillo por
     * calor, historial de Hz, respaldo y estadísticas cuando toquen,
     * aviso de datos de noche). Devuelve alertas a notificar.
     * Idempotente y con frenos para no atar Shizuku en cada tick.
     */
    @Volatile private var lastMonitorReconcileAt = 0L

    suspend fun reconcile(
        context: Context,
        trigger: Trigger = Trigger.MONITOR,
        now: Long = System.currentTimeMillis()
    ): List<AlertEvent> {
        // La UI llama a tick cada 2 s: el reconcile de monitor se
        // frena a cada 20 s (el monitor real va cada 60 s). Los
        // eventos de pantalla/enchufe usan MANUAL y no se frenan.
        if (trigger == Trigger.MONITOR &&
            now - lastMonitorReconcileAt < 20_000L
        ) return emptyList()
        if (trigger == Trigger.MONITOR) lastMonitorReconcileAt = now
        return mutex.withLock { reconcileLocked(context, trigger, now) }
    }

    private suspend fun reconcileLocked(
        context: Context,
        trigger: Trigger,
        now: Long
    ): List<AlertEvent> {
        val alerts = mutableListOf<AlertEvent>()
        val store = PrefsStore(context)
        val prefs = store.prefs.first()
        // 2.6.6: «Batería en la barra» retirado. Si una versión
        // anterior cambió claves, restaurar el original guardado
        // (reintenta en cada reconcile hasta confirmar; sin Shizuku
        // el original queda guardado, no se pierde).
        if (StatusBarBatteryControl.hasOriginals(context) ||
            prefs.statusBarBatteryOption.isNotBlank()
        ) {
            val restored = runCatching {
                StatusBarBatteryControl.restoreOriginal(context)
            }.getOrNull()
            if (restored?.confirmed == true) {
                store.update { it.copy(statusBarBatteryOption = "") }
            }
        }
        if (!prefs.modsMasterOn) {
            restoreAllLocked(context, prefs)
            return alerts
        }
        // El flag interno de Extras nace apagado: sincronizarlo con el
        // maestro real para que sus controles no se bloqueen solos.
        if (!Extras250.masterSwitchOn(context)) {
            runCatching { Extras250.setMasterSwitch(context, true) }
        }
        // 2.6.5: limpiar la elección del icono propio de 2.6.4
        // (el servicio ya no existe; nada se rearranca).
        runCatching {
            StatusBarBatteryControl.clearLegacyOverlayPref(context)
        }
        val snap = BatteryReader.read(context)
        val screenOn = BatteryReader.isScreenOn(context)

        // Doze / pantalla apagada (su propio reconcile decide).
        val dozeTrigger = when (trigger) {
            Trigger.ARRANQUE -> Doze250.Trigger.ARRANQUE
            Trigger.APERTURA -> Doze250.Trigger.RECONCILE_APERTURA
            else -> Doze250.Trigger.RECONCILE_MONITOR
        }
        runCatching { DozeControl.reconcile(context, dozeConfig(prefs), dozeTrigger) }

        // Perfil vigente: acciones no-Hz solo cuando cambia la clave.
        val (profile, source) = resolvedProfile(context, prefs, now)
        if (!prefs.ultraOn) {
            applyProfileIfChangedLocked(context, prefs, profile, source, force = false)
        }

        // Hz efectivo: AOD > térmica > app > contexto/perfil/ultra.
        // Ningún fallo de Hz tumba el reconcile ni la app (2.7.6).
        try {
            applyEffectiveHzLocked(
                context, prefs, profile, snap.level, snap.pluggedIn,
                snap.tempC, screenOn, now, trigger
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Se reintenta en el próximo reconcile, con freno.
        }

        // Brillo por temperatura.
        applyBrightnessTempLocked(context, prefs, snap.tempC)

        // Radios por horario de dormir.
        applyRadioSleepLocked(context, prefs, now)

        // Historial de Hz muestreando el Hz real del panel.
        if (prefs.hzHistoryOn) sampleHzHistory(context, now)

        // Respaldo automático y estadísticas cuando toquen (freno 1 h).
        if (now - getL(context, "backup_stats_check_at") >= 3600_000L) {
            putL(context, "backup_stats_check_at", now)
            runCatching { maybeBackupLocked(context, prefs, now) }
            runCatching { maybeStatsLocked(context, prefs, now) }
        }

        // Aviso de datos de noche (una vez por día, por la mañana o
        // dentro de la ventana si ya hay gasto medido).
        nightDataAlertLocked(context, prefs, now)?.let { alerts += it }
        return alerts
    }

    // ---- Eventos de pantalla / enchufe (MonitorService) ----

    suspend fun onScreenOff(context: Context) {
        val prefs = PrefsStore(context).prefs.first()
        if (!prefs.modsMasterOn) return
        runCatching { DozeControl.onScreenOff(context, dozeConfig(prefs)) }
        val cfg = Profiles250.decodeScreenOffConfig(prefs.screenOffDataConfig)
        if (cfg.enabled && getS(context, "radio_screenoff_prev") == null) {
            if (cfg.delaySeconds > 0) delay(cfg.delaySeconds * 1000L)
            if (!BatteryReader.isScreenOn(context)) {
                val charging = BatteryReader.read(context).pluggedIn
                val session = runCatching {
                    RadioControl.onScreenOff(context, cfg, charging, prefs.radioSlot)
                }.getOrNull()
                if (session != null) {
                    putS(context, "radio_screenoff_prev", session.encodePrevious())
                }
            }
        }
        runCatching { reconcile(context, Trigger.EVENTO) }
    }

    suspend fun onScreenOn(context: Context) {
        val prefs = PrefsStore(context).prefs.first()
        if (prefs.modsMasterOn) {
            runCatching { DozeControl.onScreenOn(context, dozeConfig(prefs)) }
        }
    }

    suspend fun onUserPresent(context: Context) {
        val prefs = PrefsStore(context).prefs.first()
        if (!prefs.modsMasterOn) return
        runCatching { DozeControl.onUserPresent(context, dozeConfig(prefs)) }
        // Restaurar radios apagadas por pantalla apagada.
        getS(context, "radio_screenoff_prev")?.let { encoded ->
            val previous = Profiles250.decodeRadioState(encoded)
            if (previous != null && !previous.isEmpty) {
                val results = runCatching {
                    RadioControl.onUnlock(context, previous, prefs.radioSlot)
                }.getOrDefault(emptyList())
                if (results.all { it.confirmed }) {
                    putS(context, "radio_screenoff_prev", null)
                }
            } else {
                putS(context, "radio_screenoff_prev", null)
            }
        }
        runCatching { reconcile(context, Trigger.EVENTO) }
    }

    suspend fun onPowerChanged(context: Context, pluggedIn: Boolean) {
        val prefs = PrefsStore(context).prefs.first()
        if (prefs.modsMasterOn) {
            runCatching {
                DozeControl.onChargingChanged(context, dozeConfig(prefs), pluggedIn)
            }
        }
        if (!pluggedIn && Mods250Logic.shouldReactivateLimitOnUnplug(
                prefs.limitReactivateOnUnplug, limitTempDisabled(context), true
            )
        ) {
            putB(context, "limit_temp_disabled", false)
            runCatching { Repository(context).ensureChargeLimit() }
        }
        runCatching { reconcile(context, Trigger.EVENTO) }
    }

    // ---- Hz efectivo ----

    private suspend fun applyEffectiveHzLocked(
        context: Context,
        prefs: Prefs,
        profile: Profiles250.FullProfile?,
        level: Int,
        pluggedIn: Boolean,
        tempC: Double,
        screenOn: Boolean,
        now: Long,
        trigger: Trigger = Trigger.MONITOR
    ) {
        // Tras tocar un modo a mano, el monitor se aparta un rato
        // (2.7.6): ni reaplica ni restaura encima del toque. El
        // reconcile MANUAL de editar sliders sí aplica al instante.
        if (trigger != Trigger.MANUAL &&
            HzControl.isManualCooldown(context, now)
        ) return
        val ultraCfg = Profiles250.decodeUltraConfig(prefs.ultraConfig)
        val hzWanted = prefs.hzControlOn || profile != null || prefs.ultraOn
        if (!hzWanted) {
            // Nadie pide Hz: si Baterion los cambió antes, restaurar.
            if (HzControl.savedOriginal(context) != null) {
                runCatching { HzControl.restoreOriginal(context) }
            }
            putB(context, "hz_thermal_limited", false)
            return
        }
        val monitor = HzControl.monitor(context)
        // Lista efectiva con el máximo recordado: en Estándar la
        // lista viene recortada a 60 y no debe recortar el objetivo.
        val supported = monitor.effectiveSupportedIntHz
        // Base: ultra > perfil > rangos por contexto.
        val baseMode: Hz250.HzMode
        val ranges: Hz250.HzRanges
        when {
            prefs.ultraOn -> {
                baseMode = Hz250.HzMode.ADAPTABLE
                val r = Hz250.HzRange(10, ultraCfg.hzCap)
                ranges = Hz250.HzRanges(r, r, r)
            }
            profile != null -> {
                baseMode = profile.hzMode
                ranges = Hz250.HzRanges(
                    profile.hzRange, profile.hzRange, profile.hzRange
                )
            }
            else -> {
                baseMode = Hz250.HzMode.fromCode(prefs.hzModeCode)
                    ?: Hz250.HzMode.ADAPTABLE
                ranges = hzRanges(prefs)
            }
        }
        val contextHz = Hz250.contextFor(
            powerSaveOn = HzControl.isPowerSaveOn(context),
            batteryLevelPct = level,
            charging = pluggedIn,
            lowBatteryPct = prefs.hzLowBatteryPct
        )
        val aodActive = !screenOn &&
            (Context240.aodOn(context) == true ||
                monitor.displayState == 3 || monitor.displayState == 4)
        val thermalCfg = Hz250.ThermalHzConfig(
            enabled = prefs.hzThermalOn,
            thresholdC = prefs.hzThermalThresholdC.toDouble(),
            limitHz = prefs.hzThermalLimitHz,
            hysteresisC = prefs.hzThermalHysteresisC.toDouble()
        )
        val wasLimited = getB(context, "hz_thermal_limited")
        val baseTarget = Hz250.HzTarget(baseMode, ranges.forContext(contextHz))
        val thermal = Hz250.evaluateThermal(tempC, wasLimited, thermalCfg, baseTarget)
        val foreground = if (prefs.hzPerAppOn) {
            HzControl.foregroundPackage(context)
        } else null
        val target = Hz250.resolveEffective(
            baseMode = baseMode,
            ranges = ranges,
            context = contextHz,
            foregroundPackage = foreground,
            profiles = if (prefs.hzPerAppOn) {
                Hz250.decodeProfiles(prefs.hzAppProfiles)
            } else emptyList(),
            aod = Hz250.AodHzConfig(
                enabled = prefs.hzAodOn,
                hz = prefs.hzAodHz,
                ignoreWhileCharging = prefs.hzAodIgnoreCharging
            ),
            aodActive = aodActive,
            charging = pluggedIn,
            thermal = thermalCfg,
            thermalLimited = thermal.limited,
            supportedHz = supported
        )
        // Ya está así: no escribir (y la térmica queda como decidió).
        if (HzControl.readSnapshot(context).matches(target)) {
            putB(context, "hz_thermal_limited", thermal.limited)
            return
        }
        // Freno si el sistema lo rechazó hace poco con el mismo
        // objetivo: no reaplicar en bucle lo rechazado (2.7.6).
        val failKey = target.toString()
        if (HzControl.recentlyRejected(context, target, now)) return
        if (getS(context, "hz_fail_key") == failKey &&
            now - getL(context, "hz_fail_at") < 15 * 60_000L
        ) return
        val result = runCatching { HzControl.applyTarget(context, target) }
            .getOrNull() ?: return
        if (result.applied) {
            putB(context, "hz_thermal_limited", thermal.limited)
            putS(context, "hz_fail_key", null)
        } else {
            putS(context, "hz_fail_key", failKey)
            putL(context, "hz_fail_at", now)
        }
    }

    private fun sampleHzHistory(context: Context, now: Long) {
        val current = HzControl.monitor(context).currentHz ?: return
        val lastAt = getL(context, "hz_history_last_at")
        putL(context, "hz_history_last_at", now)
        if (lastAt <= 0L) return
        val duration = now - lastAt
        // Tramos imposibles (monitor dormido horas) no se rellenan.
        if (duration <= 0L || duration > 10 * 60_000L) return
        val updated = hzHistory(context)
            .add(kotlin.math.round(current).toInt(), duration, now)
        putS(context, "hz_history", updated.encode())
    }

    /** Texto de velocidad de red para la notificación, o null. */
    fun netSpeedText(context: Context, prefs: Prefs): String? {
        if (!prefs.modsMasterOn || !prefs.netSpeedNotifOn) {
            netMeter.reset()
            return null
        }
        val speed = netMeter.sample() ?: return null
        return Extras250Logic.networkNotificationText(speed)
    }

    // ---- Brillo / sincronización / doze (perfiles y ultra) ----

    fun brightnessPct(context: Context): Int? = Context240.brightnessPct(context)

    private fun brightnessMode(context: Context): Int? = try {
        Settings.System.getInt(
            context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE
        )
    } catch (e: Exception) { null }

    /** Brillo fijo en %; guarda el original la primera vez. */
    fun applyBrightnessPct(context: Context, pct: Int): String {
        if (!AppActions.canWriteSettings(context)) {
            return "Falta el permiso «Modificar ajustes del sistema» " +
                "para cambiar el brillo; concédelo en Ajustes y reintenta."
        }
        if (getS(context, "brightness_before") == null) {
            val beforePct = brightnessPct(context)
            val beforeMode = brightnessMode(context)
            if (beforePct != null) {
                putS(context, "brightness_before", "$beforePct|${beforeMode ?: ""}")
            }
        }
        return if (writeBrightness(context, pct)) {
            "Brillo fijo al ${pct.coerceIn(1, 100)} %, confirmado por el sistema."
        } else {
            "El sistema no confirmó el cambio de brillo."
        }
    }

    private fun writeBrightness(context: Context, pct: Int): Boolean = try {
        val cr = context.contentResolver
        Settings.System.putInt(
            cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        Settings.System.putInt(
            cr, Settings.System.SCREEN_BRIGHTNESS,
            (pct.coerceIn(1, 100) * 255 / 100).coerceIn(1, 255)
        )
        brightnessPct(context)?.let { kotlin.math.abs(it - pct) <= 2 } == true
    } catch (e: Exception) { false }

    private fun restoreBrightness(context: Context): String? {
        val saved = getS(context, "brightness_before") ?: return null
        val parts = saved.split("|")
        val pct = parts.getOrNull(0)?.toIntOrNull() ?: return null
        if (!AppActions.canWriteSettings(context)) {
            return "Brillo sin restaurar: falta el permiso de modificar ajustes."
        }
        val ok = writeBrightness(context, pct)
        val mode = parts.getOrNull(1)?.toIntOrNull()
        if (ok && mode != null) {
            runCatching {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE, mode
                )
            }
        }
        if (ok) putS(context, "brightness_before", null)
        return if (ok) "Brillo restaurado al $pct % de antes."
        else "El sistema no confirmó restaurar el brillo."
    }

    fun masterSync(context: Context): Boolean? = try {
        ContentResolver.getMasterSyncAutomatically()
    } catch (e: Exception) { null }

    fun applyMasterSync(context: Context, on: Boolean): String {
        if (getS(context, "sync_before") == null) {
            masterSync(context)?.let { putS(context, "sync_before", if (it) "1" else "0") }
        }
        return try {
            ContentResolver.setMasterSyncAutomatically(on)
            if (masterSync(context) == on) {
                if (on) "Sincronización automática activada y confirmada."
                else "Sincronización automática desactivada y confirmada; " +
                    "correo y copias pueden llegar tarde."
            } else {
                "Se pidió el cambio de sincronización pero el sistema " +
                    "no lo confirma al leerlo."
            }
        } catch (e: SecurityException) {
            "Falta el permiso de sincronización en el manifiesto; no se tocó nada."
        } catch (e: Exception) {
            "No se pudo cambiar la sincronización: ${e.message}"
        }
    }

    private fun restoreMasterSync(context: Context): String? {
        val saved = getS(context, "sync_before") ?: return null
        val msg = applyMasterSync(context, saved == "1")
        if (masterSync(context) == (saved == "1")) putS(context, "sync_before", null)
        return msg
    }

    private suspend fun applyDozeEnabled(context: Context, on: Boolean): String {
        if (getS(context, "doze_before") == null) {
            DozeControl.readDeviceIdle(context).info?.enabled?.let {
                putS(context, "doze_before", if (it) "1" else "0")
            }
        }
        val cmd = if (on) Doze250.CMD_ENABLE else Doze250.CMD_DISABLE
        val out = WakelockReader.shell(context, cmd)
        if (Doze250.isShellFailure(out)) {
            return "No se pudo ${if (on) "activar" else "desactivar"} Doze: " +
                "hace falta Shizuku activo y autorizado."
        }
        val nowEnabled = DozeControl.readDeviceIdle(context).info?.enabled
        return when {
            nowEnabled == on ->
                if (on) "Doze activado y confirmado por el sistema."
                else "Doze desactivado y confirmado; el teléfono gastará más en reposo."
            nowEnabled == null ->
                "Se pidió ${if (on) "activar" else "desactivar"} Doze pero " +
                    "no se pudo confirmar leyendo el estado."
            else -> "El sistema sigue mostrando Doze " +
                if (nowEnabled) "activado." else "desactivado."
        }
    }

    private suspend fun restoreDozeEnabled(context: Context): String? {
        val saved = getS(context, "doze_before") ?: return null
        val msg = applyDozeEnabled(context, saved == "1")
        val nowEnabled = DozeControl.readDeviceIdle(context).info?.enabled
        if (nowEnabled == (saved == "1")) putS(context, "doze_before", null)
        return msg
    }

    // ---- Límite puesto por Mods (perfiles/ultra) ----

    private fun captureLimitBefore(context: Context, prefs: Prefs) {
        if (getS(context, "limit_before") != null) return
        val sys = ChargeLimit.read(context)
        // Sistema + preferencias: restaurar no debe pisar el límite
        // manual que el usuario tenía en Ajustes/Cargando.
        putS(
            context, "limit_before",
            "${sys.protectBattery ?: ""}|${sys.threshold ?: ""}|" +
                "${sys.rechargeLevel ?: ""}|${if (prefs.chargeLimitOn) 1 else 0}|" +
                "${prefs.chargeLimitPct}|${prefs.rechargeLevelPct}"
        )
    }

    private suspend fun applyLimitFromMods(
        context: Context,
        prefs: Prefs,
        limitPct: Int,
        rechargePct: Int?
    ): String {
        captureLimitBefore(context, prefs)
        val store = PrefsStore(context)
        return if (limitPct == 0) {
            store.update { it.copy(chargeLimitOn = false) }
            ChargeLimit.disable(context)
        } else {
            val recharge = rechargePct ?: prefs.rechargeLevelPct
            store.update {
                it.copy(
                    chargeLimitOn = true,
                    chargeLimitPct = limitPct.coerceIn(40, 100),
                    rechargeLevelPct = recharge.coerceIn(40, limitPct.coerceIn(40, 100))
                )
            }
            ChargeLimit.apply(context, limitPct, recharge, true)
        }
    }

    private suspend fun restoreLimitFromMods(context: Context): String? {
        val saved = getS(context, "limit_before") ?: return null
        val parts = saved.split("|")
        val protect = parts.getOrNull(0)?.toIntOrNull()
        val threshold = parts.getOrNull(1)?.toIntOrNull()
        val recharge = parts.getOrNull(2)?.toIntOrNull()
        val store = PrefsStore(context)
        val prefsOn = parts.getOrNull(3)?.toIntOrNull()
        val prefsPct = parts.getOrNull(4)?.toIntOrNull()
        val prefsRecharge = parts.getOrNull(5)?.toIntOrNull()
        val msg = if (protect == 1 && threshold != null) {
            store.update {
                it.copy(
                    chargeLimitOn = prefsOn?.let { v -> v == 1 } ?: true,
                    chargeLimitPct = (prefsPct ?: threshold).coerceIn(40, 100),
                    rechargeLevelPct = (prefsRecharge ?: recharge
                        ?: it.rechargeLevelPct)
                        .coerceIn(40, (prefsPct ?: threshold).coerceIn(40, 100))
                )
            }
            ChargeLimit.apply(context, threshold, recharge ?: threshold, recharge != null)
        } else {
            store.update {
                it.copy(
                    chargeLimitOn = prefsOn?.let { v -> v == 1 } ?: false,
                    chargeLimitPct = (prefsPct ?: it.chargeLimitPct)
                        .coerceIn(40, 100),
                    rechargeLevelPct = (prefsRecharge ?: it.rechargeLevelPct)
                        .coerceIn(40, 100)
                )
            }
            // 2.7.5: restaurar el modo exacto que había (Básica
            // incluida), no apagar la protección con un 0.
            if (protect != null) {
                if (ChargeLimit.restoreProtection(context, protect, threshold)) {
                    "Protección de Samsung restaurada a como estaba " +
                        "antes del perfil."
                } else {
                    "No se pudo confirmar la restauración de la " +
                        "protección de Samsung."
                }
            } else {
                ChargeLimit.disable(context)
            }
        }
        // Solo olvidar el original si el sistema quedó como estaba.
        val sys = ChargeLimit.read(context)
        val restored = when {
            protect == 1 && threshold != null ->
                sys.protectBattery == 1 && sys.threshold == threshold
            protect != null -> sys.protectBattery == protect
            else -> sys.protectBattery != 1
        }
        if (restored) putS(context, "limit_before", null)
        return msg
    }

    /** Desactivar el límite temporalmente (hasta reactivar/desconectar). */
    suspend fun setLimitTempDisabled(context: Context, disabled: Boolean): String {
        putB(context, "limit_temp_disabled", disabled)
        return if (disabled) {
            val msg = ChargeLimit.disable(context)
            "Límite desactivado temporalmente. $msg" +
                if (PrefsStore(context).prefs.first().limitReactivateOnUnplug) {
                    " Volverá solo al desconectar el cargador."
                } else {
                    " Reactívalo aquí cuando quieras."
                }
        } else {
            Repository(context).ensureChargeLimit()
            "Límite reactivado: se reaplica el vigente según la precedencia."
        }
    }

    // ---- Perfiles completos ----

    private fun profileKey(
        profile: Profiles250.FullProfile?,
        source: Profiles250.ProfileSource
    ): String = if (profile == null) "ninguno" else
        "${profile.id.name}|${source.name}|" +
            Profiles250.encodeProfiles(listOf(profile)).hashCode()

    private suspend fun applyProfileIfChangedLocked(
        context: Context,
        prefs: Prefs,
        profile: Profiles250.FullProfile?,
        source: Profiles250.ProfileSource,
        force: Boolean
    ): String? {
        val key = profileKey(profile, source)
        if (!force && getS(context, "last_profile_key") == key) return null
        putS(context, "last_profile_key", key)
        // El perfil anterior (o el mismo editado) deja de mandar:
        // primero volver a los originales y luego aplicar el nuevo,
        // para no dejar brillo/sync/doze/límite/datos colgados.
        val restored = restoreProfileOriginalsLocked(context, prefs)
        if (profile == null) return restored.ifBlank { null }
        val applied = executeProfileActionsLocked(context, prefs, profile)
        return listOf(restored, applied).filter { it.isNotBlank() }
            .joinToString(" ").ifBlank { null }
    }

    /** Vuelve brillo/sync/doze/límite/datos de perfil a su original. */
    private suspend fun restoreProfileOriginalsLocked(
        context: Context,
        prefs: Prefs
    ): String {
        val messages = mutableListOf<String>()
        restoreBrightness(context)?.let { messages += it }
        restoreMasterSync(context)?.let { messages += it }
        restoreDozeEnabled(context)?.let { messages += it }
        restoreLimitFromMods(context)?.let { messages += it }
        restoreProfileDataLocked(context, prefs)?.let { messages += it }
        return messages.joinToString(" ")
    }

    private suspend fun restoreProfileDataLocked(
        context: Context,
        prefs: Prefs
    ): String? {
        val saved = getS(context, "profile_data_before") ?: return null
        val parts = saved.split("|")
        val dataBefore = parts.getOrNull(0)?.toIntOrNull()
        val fiveGBefore = parts.getOrNull(1)?.toIntOrNull()
        val messages = mutableListOf<String>()
        var allConfirmed = true
        if (dataBefore != null) {
            val result = runCatching {
                RadioControl.execute(
                    context,
                    Profiles250.RadioAction(
                        Profiles250.RadioKind.DATOS, dataBefore == 1,
                        "Restaurar datos móviles de antes del perfil"
                    ),
                    prefs.radioSlot
                )
            }.getOrNull()
            messages += result?.detail
                ?: "Datos móviles sin restaurar (sin confirmación)."
            if (result?.confirmed != true) allConfirmed = false
        }
        if (fiveGBefore != null) {
            val result = runCatching {
                RadioControl.execute(
                    context,
                    Profiles250.RadioAction(
                        Profiles250.RadioKind.CINCO_G, fiveGBefore == 1,
                        "Restaurar 5G de antes del perfil"
                    ),
                    prefs.radioSlot
                )
            }.getOrNull()
            messages += result?.detail ?: "5G sin restaurar (sin confirmación)."
            if (result?.confirmed != true) allConfirmed = false
        }
        if (allConfirmed) putS(context, "profile_data_before", null)
        return messages.joinToString(" ").ifBlank { null }
    }

    /** Aplica un perfil ahora (un toque) y lo deja como manual. */
    suspend fun applyProfileNow(
        context: Context,
        id: Profiles250.ProfileId
    ): String = mutex.withLock {
        val store = PrefsStore(context)
        var prefs = store.prefs.first()
        if (!prefs.modsMasterOn) {
            return@withLock "El interruptor maestro de Mods está apagado: " +
                "enciéndelo para aplicar perfiles."
        }
        store.update { it.copy(manualProfileId = id.name, ultraOn = false) }
        if (getS(context, "ultra_snapshot") != null) {
            exitUltraLocked(context, prefs)
            prefs = store.prefs.first()
        }
        val profile = profiles(prefs).firstOrNull { it.id == id }
            ?: Profiles250.defaultProfile(id)
        putS(
            context, "last_profile_key",
            profileKey(profile, Profiles250.ProfileSource.MANUAL)
        )
        restoreProfileOriginalsLocked(context, prefs)
        val msg = executeProfileActionsLocked(context, prefs, profile)
        // Hz del perfil (con AOD/térmica por encima en el reconcile).
        reconcileLocked(context, Trigger.MANUAL, System.currentTimeMillis())
        "Perfil ${profile.name} aplicado. $msg"
    }

    /** Recargar perfiles: reaplica el vigente y todo lo guardado. */
    suspend fun reloadProfiles(context: Context): String = mutex.withLock {
        val prefs = PrefsStore(context).prefs.first()
        if (!prefs.modsMasterOn) {
            return@withLock "El interruptor maestro está apagado; " +
                "no se reaplica nada hasta encenderlo."
        }
        putS(context, "last_profile_key", null)
        putS(context, "hz_fail_key", null)
        reconcileLocked(context, Trigger.MANUAL, System.currentTimeMillis())
        val (profile, source) = resolvedProfile(context, prefs)
        if (profile == null) {
            "Perfiles recargados: ahora no manda ningún perfil " +
                "(sin regla de app/hora ni manual) y se reaplicó lo guardado."
        } else {
            "Perfiles recargados: manda ${profile.name} " +
                "(${source.name.lowercase()}) y se reaplicó lo guardado."
        }
    }

    private suspend fun executeProfileActionsLocked(
        context: Context,
        prefs: Prefs,
        profile: Profiles250.FullProfile
    ): String {
        val supported = HzControl.monitor(context).effectiveSupportedIntHz
        val messages = mutableListOf<String>()
        for (action in Profiles250.planApply(profile, supported)) {
            when (action.type) {
                Profiles250.ProfileActionType.HZ -> Unit // reconcile Hz
                Profiles250.ProfileActionType.BRILLO ->
                    action.intValue?.let { messages += applyBrightnessPct(context, it) }
                Profiles250.ProfileActionType.SYNC ->
                    action.boolValue?.let { messages += applyMasterSync(context, it) }
                Profiles250.ProfileActionType.DATOS -> {
                    val mode = action.dataMode ?: Profiles250.DataMode.NO_TOCAR
                    if (mode != Profiles250.DataMode.NO_TOCAR &&
                        getS(context, "profile_data_before") == null
                    ) {
                        val before = runCatching {
                            RadioControl.readStateWithShell(context, prefs.radioSlot)
                        }.getOrNull()
                        if (before != null &&
                            (before.dataEnabled != null || before.fiveGAllowed != null)
                        ) {
                            putS(
                                context, "profile_data_before",
                                "${before.dataEnabled?.let { if (it) 1 else 0 } ?: ""}|" +
                                    (before.fiveGAllowed?.let { if (it) 1 else 0 }
                                        ?: "")
                            )
                        }
                    }
                    for (radio in Profiles250.radioActionsForDataMode(mode)) {
                        val result = runCatching {
                            RadioControl.execute(context, radio, prefs.radioSlot)
                        }.getOrNull()
                        messages += result?.detail
                            ?: "No se pudo ejecutar ${radio.description}."
                    }
                }
                Profiles250.ProfileActionType.DOZE ->
                    action.boolValue?.let { messages += applyDozeEnabled(context, it) }
                Profiles250.ProfileActionType.LIMITE_CARGA ->
                    action.intValue?.let {
                        messages += applyLimitFromMods(
                            context, prefs, it, action.secondaryIntValue
                        )
                    }
                Profiles250.ProfileActionType.QUITAR_LIMITE_CARGA ->
                    messages += applyLimitFromMods(context, prefs, 0, null)
                Profiles250.ProfileActionType.RESOLUCION -> Unit
            }
        }
        return messages.joinToString(" ")
    }

    // ---- Ultra ahorro ----

    suspend fun setUltra(context: Context, on: Boolean): String = mutex.withLock {
        val store = PrefsStore(context)
        val prefs = store.prefs.first()
        if (on && !prefs.modsMasterOn) {
            return@withLock "El interruptor maestro de Mods está apagado: " +
                "enciéndelo para usar el ultra ahorro."
        }
        if (on) enterUltraLocked(context, prefs) else exitUltraLocked(context, prefs)
    }

    private suspend fun enterUltraLocked(context: Context, prefs: Prefs): String {
        if (getS(context, "ultra_snapshot") != null) {
            return "El ultra ahorro ya estaba activo."
        }
        val hzSnap = HzControl.readSnapshot(context)
        val limitSys = ChargeLimit.read(context)
        val resolution = runCatching { Extras250.readResolution(context) }.getOrNull()
        val snapshot = Profiles250.DeviceSnapshot(
            hzModeCode = hzSnap.modeCode,
            hzMin = hzSnap.minHz?.let { kotlin.math.round(it).toInt() },
            hzMax = hzSnap.peakHz?.let { kotlin.math.round(it).toInt() },
            brightnessPct = brightnessPct(context),
            syncEnabled = masterSync(context),
            chargeLimitPct = if (limitSys.protectBattery == 1) {
                limitSys.threshold
            } else 0,
            rechargePct = limitSys.rechargeLevel,
            resolutionLabel = resolution?.preset?.label
                ?: resolution?.effective?.label
        )
        // Foto ANTES de tocar nada: si el proceso muere, salir restaura.
        putS(context, "ultra_snapshot", snapshot.encode())
        PrefsStore(context).update { it.copy(ultraOn = true) }
        val cfg = Profiles250.decodeUltraConfig(prefs.ultraConfig)
        val plan = Profiles250.planUltra(
            snapshot, cfg, HzControl.monitor(context).effectiveSupportedIntHz
        )
        val messages = mutableListOf<String>()
        for (action in plan.apply) {
            when (action.type) {
                Profiles250.ProfileActionType.HZ -> Unit // reconcile Hz
                Profiles250.ProfileActionType.RESOLUCION -> {
                    val result = runCatching {
                        Extras250.applyResolutionPreset(context, ResolutionPreset.HD_PLUS)
                    }.getOrNull()
                    messages += result?.message
                        ?: "No se pudo bajar la resolución a HD+."
                    if (result?.ok == true) {
                        PrefsStore(context).update {
                            it.copy(resolutionPreset = ResolutionPreset.HD_PLUS.name)
                        }
                    }
                }
                Profiles250.ProfileActionType.BRILLO ->
                    action.intValue?.let { messages += applyBrightnessPct(context, it) }
                Profiles250.ProfileActionType.SYNC ->
                    action.boolValue?.let { messages += applyMasterSync(context, it) }
                Profiles250.ProfileActionType.LIMITE_CARGA ->
                    action.intValue?.let {
                        messages += applyLimitFromMods(
                            context, prefs, it, action.secondaryIntValue
                        )
                    }
                else -> Unit
            }
        }
        reconcileLocked(
            context, Trigger.MANUAL, System.currentTimeMillis()
        )
        return "Ultra ahorro activado. " + messages.joinToString(" ") +
            if (plan.warnings.isNotEmpty()) {
                " Avisos: " + plan.warnings.joinToString(" ")
            } else ""
    }

    private suspend fun exitUltraLocked(context: Context, prefs: Prefs): String {
        val snapshot = Profiles250.DeviceSnapshot
            .decode(getS(context, "ultra_snapshot"))
        PrefsStore(context).update { it.copy(ultraOn = false) }
        if (snapshot == null) {
            return "El ultra ahorro no estaba activo; no había foto que restaurar."
        }
        val cfg = Profiles250.decodeUltraConfig(prefs.ultraConfig)
        val plan = Profiles250.planUltra(snapshot, cfg)
        val messages = mutableListOf<String>()
        for (action in plan.restore) {
            when (action.type) {
                Profiles250.ProfileActionType.HZ -> {
                    // Si no hay control Hz ni perfil, reconcile restaura
                    // el original guardado por HzControl.
                    val mode = Hz250.HzMode.fromCode(snapshot.hzModeCode)
                    if (mode != null && snapshot.hzMin != null && snapshot.hzMax != null) {
                        val result = runCatching {
                            HzControl.applyTarget(
                                context,
                                Hz250.HzTarget(
                                    mode,
                                    Hz250.HzRange(snapshot.hzMin, snapshot.hzMax)
                                )
                            )
                        }.getOrNull()
                        messages += result?.message ?: "Hz sin restaurar."
                    }
                }
                Profiles250.ProfileActionType.RESOLUCION -> {
                    val report = runCatching {
                        Extras250.restoreResolution(context)
                    }.getOrNull()
                    messages += if (report?.complete == true) {
                        "Resolución restaurada a la original registrada."
                    } else {
                        "La resolución no se pudo restaurar del todo; " +
                            "usa el interruptor maestro para reintentarlo."
                    }
                    if (report?.complete == true) {
                        PrefsStore(context).update { it.copy(resolutionPreset = "") }
                    }
                }
                Profiles250.ProfileActionType.BRILLO -> {
                    val pct = snapshot.brightnessPct
                    if (pct != null && AppActions.canWriteSettings(context) &&
                        writeBrightness(context, pct)
                    ) {
                        messages += "Brillo como estaba: $pct %."
                    } else {
                        restoreBrightness(context)?.let { messages += it }
                    }
                }
                Profiles250.ProfileActionType.SYNC -> {
                    val sync = snapshot.syncEnabled
                    if (sync != null) {
                        messages += applyMasterSync(context, sync)
                    } else {
                        restoreMasterSync(context)?.let { messages += it }
                    }
                }
                Profiles250.ProfileActionType.LIMITE_CARGA,
                Profiles250.ProfileActionType.QUITAR_LIMITE_CARGA -> {
                    // 2.7.5: si hay foto exacta previa (Básica
                    // incluida) manda esa, no el 0 de la foto ultra.
                    val restoredExact = restoreLimitFromMods(context)
                    val limit = snapshot.chargeLimitPct
                    if (restoredExact != null) {
                        messages += restoredExact
                    } else if (limit != null) {
                        messages += applyLimitFromMods(
                            context, prefs, limit, snapshot.rechargePct
                        )
                    } else {
                        restoreLimitFromMods(context)?.let { messages += it }
                    }
                }
                else -> Unit
            }
        }
        putS(context, "ultra_snapshot", null)
        putS(context, "last_profile_key", null)
        return "Ultra ahorro desactivado. " + messages.joinToString(" ")
    }

    // ---- Interruptor maestro ----

    suspend fun setMaster(context: Context, on: Boolean): String = mutex.withLock {
        val store = PrefsStore(context)
        val prefs = store.prefs.first()
        if (on) {
            store.update { it.copy(modsMasterOn = true) }
            runCatching { Extras250.setMasterSwitch(context, true) }
            putS(context, "last_profile_key", null)
            putS(context, "hz_fail_key", null)
            // Reaplicar extras guardados.
            val fresh = store.prefs.first()
            val messages = mutableListOf<String>()
            if (fresh.animOn) {
                messages += runCatching {
                    Extras250.applyAnimationScales(
                        context, fresh.animAnimatorPct,
                        fresh.animWindowPct, fresh.animTransitionPct
                    ).message
                }.getOrDefault("Animaciones sin reaplicar.")
            }
            if (fresh.forceResizableOn) {
                messages += runCatching {
                    Extras250.applyForceResizable(context, true).message
                }.getOrDefault("Redimensionables sin reaplicar.")
            }
            if (fresh.extraBrightnessOn) {
                messages += runCatching {
                    Extras250.applyExtraBrightness(context, true).message
                }.getOrDefault("Brillo extra sin reaplicar.")
            }
            val preset = ResolutionPreset.entries
                .firstOrNull { it.name == fresh.resolutionPreset }
            if (preset != null) {
                messages += runCatching {
                    Extras250.applyResolutionPreset(context, preset).message
                }.getOrDefault("Resolución sin reaplicar.")
            }
            if (fresh.ultraOn && getS(context, "ultra_snapshot") == null) {
                messages += enterUltraLocked(context, fresh)
            }
            reconcileLocked(context, Trigger.MANUAL, System.currentTimeMillis())
            "Interruptor maestro activado: se reaplicó lo guardado. " +
                messages.joinToString(" ")
        } else {
            store.update { it.copy(modsMasterOn = false) }
            val msg = restoreAllLocked(context, prefs)
            "Interruptor maestro apagado. $msg"
        }
    }

    /** Restaura todo lo aplicado por Mods a sus originales. */
    private suspend fun restoreAllLocked(context: Context, prefs: Prefs): String {
        val applied = appliedMods(context)
        val plan = Mods250Logic.masterPlan(masterOn = false, applied = applied)
        val hasProfileOriginals = listOf(
            "brightness_before", "sync_before", "doze_before",
            "profile_data_before"
        ).any { getS(context, it) != null }
        val hasBrightnessTemp =
            (getS(context, "brightness_temp_level") ?: "NORMAL") != "NORMAL"
        if (plan.isEmpty() && !prefs.ultraOn && !hasProfileOriginals &&
            !hasBrightnessTemp && !limitTempDisabled(context)
        ) {
            return "No había nada aplicado por Mods que restaurar."
        }
        val messages = mutableListOf<String>()
        for (action in plan) {
            when (action) {
                Mods250Logic.MasterAction.SALIR_ULTRA ->
                    messages += exitUltraLocked(context, prefs)
                Mods250Logic.MasterAction.RESTAURAR_HZ ->
                    messages += runCatching {
                        HzControl.restoreOriginal(context).message
                    }.getOrDefault("Hz sin restaurar.")
                Mods250Logic.MasterAction.RESTAURAR_DOZE ->
                    messages += runCatching {
                        DozeControl.disableAll(context).message
                    }.getOrDefault("Doze sin restaurar.")
                Mods250Logic.MasterAction.RESTAURAR_EXTRAS -> {
                    val report = runCatching {
                        Extras250.setMasterSwitch(context, false)
                    }.getOrNull()
                    messages += when {
                        report == null -> "Extras sin restaurar."
                        report.complete ->
                            "Extras restaurados (${report.restored} valores)."
                        else -> "Extras restaurados en parte: " +
                            "${report.restored} bien, ${report.failed} sin " +
                            "confirmar; quedan registrados para reintentar."
                    }
                    if (report?.complete == true) {
                        PrefsStore(context).update { it.copy(resolutionPreset = "") }
                    }
                }
                Mods250Logic.MasterAction.RESTAURAR_RADIOS -> {
                    for (key in listOf("radio_screenoff_prev", "radio_sleep_prev")) {
                        val previous = Profiles250.decodeRadioState(getS(context, key))
                        if (previous != null && !previous.isEmpty) {
                            val results = runCatching {
                                RadioControl.onUnlock(context, previous, prefs.radioSlot)
                            }.getOrDefault(emptyList())
                            messages += results.joinToString(" ") { it.detail }
                            if (results.all { it.confirmed }) putS(context, key, null)
                        } else {
                            putS(context, key, null)
                        }
                    }
                }
                Mods250Logic.MasterAction.RESTAURAR_LIMITE ->
                    restoreLimitFromMods(context)?.let { messages += it }
                Mods250Logic.MasterAction.RESTAURAR_BARRA_BATERIA -> {
                    val result = runCatching {
                        StatusBarBatteryControl.restoreOriginal(context)
                    }.getOrNull()
                    messages += result?.message
                        ?: "Batería en la barra sin restaurar."
                    if (result?.confirmed == true) {
                        PrefsStore(context).update {
                            it.copy(statusBarBatteryOption = "")
                        }
                    }
                }
                Mods250Logic.MasterAction.REAPLICAR_GUARDADO -> Unit
            }
        }
        if (prefs.ultraOn && getS(context, "ultra_snapshot") == null) {
            PrefsStore(context).update { it.copy(ultraOn = false) }
        }
        // Originales de perfil que no entraron en el plan (brillo/sync/doze).
        restoreBrightness(context)?.let { messages += it }
        restoreMasterSync(context)?.let { messages += it }
        restoreDozeEnabled(context)?.let { messages += it }
        restoreProfileDataLocked(context, prefs)?.let { messages += it }
        // Brillo por calor: volver al de antes si estaba reducido.
        if ((getS(context, "brightness_temp_level") ?: "NORMAL") != "NORMAL") {
            val before = getS(context, "brightness_temp_before")?.toIntOrNull()
            if (before != null && AppActions.canWriteSettings(context) &&
                writeBrightness(context, before)
            ) {
                messages += "Brillo por temperatura restaurado al $before %."
                putS(context, "brightness_temp_before", null)
            }
            putS(context, "brightness_temp_level", "NORMAL")
        }
        // Límite desactivado temporalmente: el maestro apagado lo
        // reactiva y reaplica el límite normal vigente.
        if (limitTempDisabled(context)) {
            putB(context, "limit_temp_disabled", false)
            runCatching { Repository(context).ensureChargeLimit() }
            messages += "Límite temporal reactivado al apagar el maestro."
        }
        putB(context, "hz_thermal_limited", false)
        putS(context, "last_profile_key", null)
        return messages.filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { "Todo restaurado a como estaba antes de Mods." }
    }

    // ---- Radios por horario / brillo por calor ----

    private suspend fun applyRadioSleepLocked(
        context: Context,
        prefs: Prefs,
        now: Long
    ) {
        val cfg = Profiles250.decodeRadioSleepConfig(prefs.radioSleepConfig)
        val savedEncoded = getS(context, "radio_sleep_prev")
        val saved = Profiles250.decodeRadioState(savedEncoded)
        if (!cfg.enabled && saved == null) return
        val (minute, day) = minuteAndDay(now)
        val outcome = runCatching {
            RadioControl.applySleepSchedule(
                context, cfg, minute, day, saved, prefs.radioSlot
            )
        }.getOrNull() ?: return
        when (outcome.action) {
            RadioControl.SleepAction.APAGADO ->
                outcome.session?.let {
                    putS(context, "radio_sleep_prev", it.encodePrevious())
                }
            RadioControl.SleepAction.RESTAURADO ->
                if (outcome.results.all { it.confirmed }) {
                    putS(context, "radio_sleep_prev", null)
                }
            RadioControl.SleepAction.SIN_CAMBIO -> {
                // Fuera de horario con marcador vacío: limpiar.
                if (saved != null && saved.isEmpty &&
                    !(cfg.enabled && cfg.isSleepAt(minute, day))
                ) {
                    putS(context, "radio_sleep_prev", null)
                }
            }
        }
    }

    private fun applyBrightnessTempLocked(
        context: Context,
        prefs: Prefs,
        tempC: Double
    ) {
        val cfg = Profiles250.decodeBrightnessTempConfig(prefs.brightnessTempConfig)
        val level = runCatching {
            Profiles250.BrightnessLevel.valueOf(
                getS(context, "brightness_temp_level") ?: "NORMAL"
            )
        }.getOrDefault(Profiles250.BrightnessLevel.NORMAL)
        if (!cfg.enabled && level == Profiles250.BrightnessLevel.NORMAL) return
        val before = getS(context, "brightness_temp_before")?.toIntOrNull()
        val decision = Profiles250.evaluateBrightnessTemp(
            tempC = tempC,
            currentLevel = level,
            currentBrightnessPct = brightnessPct(context),
            beforePct = before,
            config = cfg
        )
        if (decision.changed && decision.targetPct != null) {
            if (AppActions.canWriteSettings(context)) {
                writeBrightness(context, decision.targetPct)
            }
        }
        putS(context, "brightness_temp_level", decision.level.name)
        putS(
            context, "brightness_temp_before",
            decision.storedBeforePct?.toString()
        )
    }

    // ---- Aviso de datos de noche ----

    private fun nightDataAlertLocked(
        context: Context,
        prefs: Prefs,
        now: Long
    ): AlertEvent? {
        val cfg = Profiles250.decodeNightDataConfig(prefs.nightDataConfig)
        if (!cfg.enabled) return null
        val (minute, day) = minuteAndDay(now)
        val inWindow = cfg.isNightAt(minute, day)
        // Evaluar dentro de la ventana o en la hora siguiente a su fin
        // (resumen de la noche pasada), una vez por día.
        val afterWindow = Profiles250.windowActive(
            cfg.endMinute, (cfg.endMinute + 60) % 1440, 0, minute, null
        )
        if (!inWindow && !afterWindow) return null
        val today = Calendar.getInstance().apply { timeInMillis = now }
            .let { "${it.get(Calendar.YEAR)}-${it.get(Calendar.DAY_OF_YEAR)}" }
        if (getS(context, "night_data_alert_day") == today) return null
        val usages = nightDataUsages(context, cfg, now) ?: return null
        val alerts = Profiles250.evaluateNightData(
            usages = usages,
            minuteOfDay = minute,
            dayOfWeek = day,
            config = cfg,
            checkWindow = inWindow
        )
        if (alerts.isEmpty()) return null
        putS(context, "night_data_alert_day", today)
        val top = alerts.first()
        return AlertEvent(
            id = Repository.ID_NIGHT_DATA,
            title = "Datos de noche en segundo plano",
            text = top.message +
                if (alerts.size > 1) {
                    " Y ${alerts.size - 1} app(s) más sobre el mínimo."
                } else "",
            urgent = false
        )
    }

    /**
     * Uso de datos por app en la ventana nocturna vía
     * NetworkStatsManager (exige Acceso de uso, ya concedido para
     * otras funciones). Sin acceso o sin datos: null, no se inventa.
     * El desglose primer/segundo plano lo da el sistema (state).
     */
    private fun nightDataUsages(
        context: Context,
        cfg: Profiles250.NightDataConfig,
        now: Long
    ): List<Profiles250.AppDataUsage>? {
        if (!UsageReader.hasAccess(context)) return null
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val minuteNow = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        // Inicio de la ventana: hoy si ya pasó su inicio, ayer si cruza.
        val startCal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, cfg.startMinute / 60)
            set(Calendar.MINUTE, cfg.startMinute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (minuteNow < cfg.startMinute) {
            startCal.add(Calendar.DAY_OF_YEAR, -1)
        }
        val from = startCal.timeInMillis
        if (from >= now) return null
        return try {
            val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE)
                as NetworkStatsManager
            val stats = nsm.querySummary(
                ConnectivityManager.TYPE_MOBILE, null, from, now
            )
            val byUid = mutableMapOf<Int, LongArray>() // rx, tx, bgRx, bgTx
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val arr = byUid.getOrPut(bucket.uid) { LongArray(4) }
                arr[0] += bucket.rxBytes
                arr[1] += bucket.txBytes
                if (bucket.state == NetworkStats.Bucket.STATE_DEFAULT) {
                    arr[2] += bucket.rxBytes
                    arr[3] += bucket.txBytes
                }
            }
            stats.close()
            val pm = context.packageManager
            byUid.mapNotNull { (uid, arr) ->
                val pkg = pm.getPackagesForUid(uid)?.firstOrNull()
                    ?: return@mapNotNull null
                val label = runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrNull()
                Profiles250.AppDataUsage(
                    packageName = pkg,
                    label = label,
                    totalRxBytes = arr[0],
                    totalTxBytes = arr[1],
                    backgroundRxBytes = arr[2],
                    backgroundTxBytes = arr[3]
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    // ---- Respaldo automático SAF ----

    private fun backupSettingsMap(prefs: Prefs): Map<String, String> = mapOf(
        "modsMasterOn" to prefs.modsMasterOn.toString(),
        "hzControlOn" to prefs.hzControlOn.toString(),
        "hzModeCode" to prefs.hzModeCode.toString(),
        "hzNormalMin" to prefs.hzNormalMin.toString(),
        "hzNormalMax" to prefs.hzNormalMax.toString(),
        "hzSaverMin" to prefs.hzSaverMin.toString(),
        "hzSaverMax" to prefs.hzSaverMax.toString(),
        "hzLowMin" to prefs.hzLowMin.toString(),
        "hzLowMax" to prefs.hzLowMax.toString(),
        "hzLowBatteryPct" to prefs.hzLowBatteryPct.toString(),
        "hzPerAppOn" to prefs.hzPerAppOn.toString(),
        "hzAodOn" to prefs.hzAodOn.toString(),
        "hzAodHz" to prefs.hzAodHz.toString(),
        "hzThermalOn" to prefs.hzThermalOn.toString(),
        "hzThermalThresholdC" to prefs.hzThermalThresholdC.toString(),
        "hzThermalLimitHz" to prefs.hzThermalLimitHz.toString(),
        "screenOffSaverOn" to prefs.screenOffSaverOn.toString(),
        "screenOffSyncOffOn" to prefs.screenOffSyncOffOn.toString(),
        "quickDozeOn" to prefs.quickDozeOn.toString(),
        "dozeMaintenanceMode" to prefs.dozeMaintenanceMode,
        "dozeMaintenanceMinutes" to prefs.dozeMaintenanceMinutes.toString(),
        "limitSchedules" to prefs.limitSchedules,
        "limitReactivateOnUnplug" to prefs.limitReactivateOnUnplug.toString(),
        "chargeStartNotifyOn" to prefs.chargeStartNotifyOn.toString(),
        "animOn" to prefs.animOn.toString(),
        "animAnimatorPct" to prefs.animAnimatorPct.toString(),
        "animWindowPct" to prefs.animWindowPct.toString(),
        "animTransitionPct" to prefs.animTransitionPct.toString(),
        "forceResizableOn" to prefs.forceResizableOn.toString(),
        "extraBrightnessOn" to prefs.extraBrightnessOn.toString(),
        "netSpeedNotifOn" to prefs.netSpeedNotifOn.toString(),
        "resolutionPreset" to prefs.resolutionPreset,
        "profiles250" to prefs.profiles250,
        "manualProfileId" to prefs.manualProfileId,
        "profileByTimeOn" to prefs.profileByTimeOn.toString(),
        "profileByAppOn" to prefs.profileByAppOn.toString(),
        "profileWindows" to prefs.profileWindows,
        "profileAppRules" to prefs.profileAppRules,
        "screenOffDataConfig" to prefs.screenOffDataConfig,
        "radioSleepConfig" to prefs.radioSleepConfig,
        "radioSlot" to prefs.radioSlot.toString(),
        "ultraConfig" to prefs.ultraConfig,
        "brightnessTempConfig" to prefs.brightnessTempConfig,
        "nightDataConfig" to prefs.nightDataConfig,
        "chargeLimitOn" to prefs.chargeLimitOn.toString(),
        "chargeLimitPct" to prefs.chargeLimitPct.toString(),
        "rechargeLevelPct" to prefs.rechargeLevelPct.toString(),
        "capacityMah" to prefs.capacityMah.toString()
    )

    private suspend fun backupJson(context: Context, prefs: Prefs, now: Long): String {
        val dao = BaterionDb.get(context).dao()
        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()
        return Backup250.buildBackupJson(
            createdAtMs = now,
            appVersion = versionName,
            profiles = Hz250.decodeProfiles(prefs.hzAppProfiles),
            settings = backupSettingsMap(prefs),
            samples = dao.samplesSinceOnce(0L),
            readings = dao.readingsOnce(),
            charges = dao.chargeSessionsOnce(),
            uses = dao.useSessions().first(),
            nights = dao.nightReportsOnce()
        )
    }

    private suspend fun maybeBackupLocked(
        context: Context,
        prefs: Prefs,
        now: Long
    ): String? {
        val config = Backup250.BackupConfig(
            enabled = prefs.backupOn,
            intervalHours = prefs.backupIntervalHours,
            lastBackupAt = getL(context, "backup_last_at"),
            uriString = prefs.backupUri.ifBlank { null }
        )
        val outcome = Backup250.maybeRunBackup(context, config, now) {
            backupJson(context, prefs, now)
        }
        return when (outcome) {
            is Backup250.BackupOutcome.Done -> {
                val v = Features266BData.verifyBackupAt(
                    context, Uri.parse(prefs.backupUri), outcome.at,
                    outcome.bytes
                )
                recordBackup266(context, v.ok, outcome.bytes, v.message)
                if (v.ok) {
                    putL(context, "backup_last_at", outcome.at)
                    putS(context, "backup_last_result",
                        "OK verificado ${outcome.bytes} bytes")
                    "Respaldo automático escrito y verificado " +
                        "(${outcome.bytes} bytes)."
                } else {
                    putS(context, "backup_last_result",
                        "Sin verificar: ${v.message}")
                    "Respaldo escrito pero no verificado: ${v.message}"
                }
            }
            is Backup250.BackupOutcome.Failed -> {
                putS(
                    context, "backup_last_result",
                    "Falló: ${outcome.error.message}"
                )
                "El respaldo automático falló (${outcome.error.message}); " +
                    "revisa el archivo elegido en Mods."
            }
            is Backup250.BackupOutcome.Skipped -> null
        }
    }

    private fun recordBackup266(
        context: Context, ok: Boolean, bytes: Long, detail: String
    ) {
        val now = System.currentTimeMillis()
        val history = com.baterion.app.domain.Features266B
            .appendBackupHistory(
                getS(context, "backup_history266"),
                com.baterion.app.domain.Features266B.BackupHistoryEntry(
                    now, ok, bytes, detail
                )
            )
        putS(context, "backup_history266", history)
        if (!ok) {
            val decision = Features266BData.notifyBackupFailureIfDue(
                context, history, getL(context, "backup_last_alert266"), now
            )
            if (decision.notify) {
                putL(context, "backup_last_alert266", now)
            }
        }
    }

    fun backupHistory266(context: Context): String =
        getS(context, "backup_history266") ?: ""

    fun backupLastAt(context: Context): Long = getL(context, "backup_last_at")
    fun backupLastResult(context: Context): String? =
        getS(context, "backup_last_result")

    /** Respaldo ahora mismo (botón), aunque no toque por intervalo. */
    suspend fun runBackupNow(context: Context): String = mutex.withLock {
        val prefs = PrefsStore(context).prefs.first()
        if (prefs.backupUri.isBlank()) {
            return@withLock "Elige primero el archivo de respaldo (SAF)."
        }
        val now = System.currentTimeMillis()
        val config = Backup250.BackupConfig(
            enabled = true,
            intervalHours = prefs.backupIntervalHours,
            lastBackupAt = 0L,
            uriString = prefs.backupUri
        )
        when (val outcome = Backup250.maybeRunBackup(context, config, now) {
            backupJson(context, prefs, now)
        }) {
            is Backup250.BackupOutcome.Done -> {
                val v = Features266BData.verifyBackupAt(
                    context, Uri.parse(prefs.backupUri), outcome.at,
                    outcome.bytes
                )
                recordBackup266(context, v.ok, outcome.bytes, v.message)
                if (v.ok) {
                    putL(context, "backup_last_at", outcome.at)
                    putS(context, "backup_last_result",
                        "OK verificado ${outcome.bytes} bytes")
                    "Respaldo escrito y verificado en tu archivo " +
                        "(${outcome.bytes} bytes)."
                } else {
                    putS(context, "backup_last_result",
                        "Sin verificar: ${v.message}")
                    "Respaldo escrito pero no verificado: ${v.message}"
                }
            }
            is Backup250.BackupOutcome.Failed ->
                "No se pudo escribir el respaldo: ${outcome.error.message}. " +
                    "Elige el archivo otra vez si lo moviste o borraste."
            is Backup250.BackupOutcome.Skipped ->
                "Respaldo no escrito: ${outcome.reason}."
        }
    }

    /** Restaurar un respaldo: historial + perfiles Hz + ajustes Mods. */
    suspend fun restoreBackup(context: Context, uri: Uri): String = mutex.withLock {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)
                ?.bufferedReader()?.readText()
        }.getOrNull() ?: return@withLock "No se pudo leer ese archivo."
        val data = Backup250.parseBackup(text)
            ?: return@withLock "Ese archivo no es un respaldo de Baterion válido."
        val dao = BaterionDb.get(context).dao()
        data.history?.let { h ->
            h.samples.forEach { runCatching { dao.insertSample(it) } }
            h.readings.forEach { runCatching { dao.insertReading(it) } }
            h.charges.forEach { runCatching { dao.insertCharge(it) } }
            h.uses.forEach { runCatching { dao.insertUse(it) } }
            h.nights.forEach { runCatching { dao.insertNight(it) } }
        }
        val s = data.settings
        fun bool(key: String, fallback: Boolean): Boolean =
            s[key]?.toBooleanStrictOrNull() ?: fallback
        fun int(key: String, fallback: Int): Int =
            s[key]?.toIntOrNull() ?: fallback
        PrefsStore(context).update { p ->
            p.copy(
                hzControlOn = bool("hzControlOn", p.hzControlOn),
                hzModeCode = int("hzModeCode", p.hzModeCode),
                hzNormalMin = int("hzNormalMin", p.hzNormalMin),
                hzNormalMax = int("hzNormalMax", p.hzNormalMax),
                hzSaverMin = int("hzSaverMin", p.hzSaverMin),
                hzSaverMax = int("hzSaverMax", p.hzSaverMax),
                hzLowMin = int("hzLowMin", p.hzLowMin),
                hzLowMax = int("hzLowMax", p.hzLowMax),
                hzLowBatteryPct = int("hzLowBatteryPct", p.hzLowBatteryPct),
                hzPerAppOn = bool("hzPerAppOn", p.hzPerAppOn),
                hzAppProfiles = Hz250.encodeProfiles(data.profiles),
                hzAodOn = bool("hzAodOn", p.hzAodOn),
                hzAodHz = int("hzAodHz", p.hzAodHz),
                hzThermalOn = bool("hzThermalOn", p.hzThermalOn),
                hzThermalThresholdC = int("hzThermalThresholdC", p.hzThermalThresholdC),
                hzThermalLimitHz = int("hzThermalLimitHz", p.hzThermalLimitHz),
                screenOffSaverOn = bool("screenOffSaverOn", p.screenOffSaverOn),
                screenOffSyncOffOn = bool("screenOffSyncOffOn", p.screenOffSyncOffOn),
                quickDozeOn = bool("quickDozeOn", p.quickDozeOn),
                dozeMaintenanceMode = s["dozeMaintenanceMode"] ?: p.dozeMaintenanceMode,
                dozeMaintenanceMinutes = int(
                    "dozeMaintenanceMinutes", p.dozeMaintenanceMinutes
                ),
                limitSchedules = s["limitSchedules"] ?: p.limitSchedules,
                limitReactivateOnUnplug = bool(
                    "limitReactivateOnUnplug", p.limitReactivateOnUnplug
                ),
                chargeStartNotifyOn = bool("chargeStartNotifyOn", p.chargeStartNotifyOn),
                animOn = bool("animOn", p.animOn),
                animAnimatorPct = int("animAnimatorPct", p.animAnimatorPct),
                animWindowPct = int("animWindowPct", p.animWindowPct),
                animTransitionPct = int("animTransitionPct", p.animTransitionPct),
                forceResizableOn = bool("forceResizableOn", p.forceResizableOn),
                extraBrightnessOn = bool("extraBrightnessOn", p.extraBrightnessOn),
                netSpeedNotifOn = bool("netSpeedNotifOn", p.netSpeedNotifOn),
                resolutionPreset = s["resolutionPreset"] ?: p.resolutionPreset,
                profiles250 = s["profiles250"] ?: p.profiles250,
                manualProfileId = s["manualProfileId"] ?: p.manualProfileId,
                profileByTimeOn = bool("profileByTimeOn", p.profileByTimeOn),
                profileByAppOn = bool("profileByAppOn", p.profileByAppOn),
                profileWindows = s["profileWindows"] ?: p.profileWindows,
                profileAppRules = s["profileAppRules"] ?: p.profileAppRules,
                screenOffDataConfig = s["screenOffDataConfig"] ?: p.screenOffDataConfig,
                radioSleepConfig = s["radioSleepConfig"] ?: p.radioSleepConfig,
                radioSlot = int("radioSlot", p.radioSlot),
                ultraConfig = s["ultraConfig"] ?: p.ultraConfig,
                brightnessTempConfig = s["brightnessTempConfig"]
                    ?: p.brightnessTempConfig,
                nightDataConfig = s["nightDataConfig"] ?: p.nightDataConfig,
                chargeLimitOn = bool("chargeLimitOn", p.chargeLimitOn),
                chargeLimitPct = int("chargeLimitPct", p.chargeLimitPct),
                rechargeLevelPct = int("rechargeLevelPct", p.rechargeLevelPct),
                capacityMah = int("capacityMah", p.capacityMah)
            )
        }
        putS(context, "last_profile_key", null)
        reconcileLocked(context, Trigger.MANUAL, System.currentTimeMillis())
        val whenText = if (data.createdAt > 0L) {
            " del " + java.text.SimpleDateFormat(
                "d MMM yyyy, h:mm a", java.util.Locale("es")
            ).format(java.util.Date(data.createdAt))
        } else ""
        "Respaldo$whenText restaurado: historial, " +
            "${data.profiles.size} perfiles Hz por app y ajustes de Mods. " +
            "El interruptor maestro, la comunidad/estadísticas y el " +
            "archivo de respaldo no se restauran (se quedan como están). " +
            "Revisa los interruptores antes de darlo por bueno."
    }

    // ---- Estadísticas anónimas (opt-in = communityOn) ----

    private suspend fun statsPayload(
        context: Context,
        prefs: Prefs
    ): Stats250.StatsPayload? {
        val dao = BaterionDb.get(context).dao()
        val night = dao.nightReportsOnce().firstOrNull() ?: return null
        val health = Calc.median(dao.readingsOnce().take(7).map { it.mah })
            ?.let { Calc.healthPercent(it, prefs.capacityMah) }
        val maxHz = if (prefs.hzControlOn) prefs.hzNormalMax
        else HzControl.monitor(context).panelMaxHz
        return Stats250.StatsPayload(
            model = Build.MODEL ?: "Android",
            nightDrainPerHour = night.perHour,
            healthPercent = health,
            hzBand = Stats250.hzBandFor(maxHz),
            limitPct = if (prefs.chargeLimitOn) prefs.chargeLimitPct else null
        )
    }

    private suspend fun maybeStatsLocked(
        context: Context,
        prefs: Prefs,
        now: Long
    ): String? {
        if (!prefs.communityOn) return null
        val config = Stats250.StatsConfig(
            optIn = true,
            lastSentAt = getL(context, "stats_last_at"),
            intervalDays = prefs.statsIntervalDays
        )
        if (!Stats250.shouldSend(config, now)) return null
        val payload = statsPayload(context, prefs) ?: return null
        return when (val outcome = Stats250.submitIfOptedIn(config, now) { payload }) {
            is Stats250.StatsOutcome.Sent -> {
                putL(context, "stats_last_at", outcome.at)
                "Estadísticas anónimas enviadas."
            }
            is Stats250.StatsOutcome.Failed ->
                "Estadísticas sin enviar: ${outcome.error.message}"
            is Stats250.StatsOutcome.Skipped -> null
        }
    }

    fun statsLastAt(context: Context): Long = getL(context, "stats_last_at")

    /** Envío/consulta manual desde Mods (respeta el opt-in). */
    suspend fun submitStatsNow(context: Context): String = mutex.withLock {
        val prefs = PrefsStore(context).prefs.first()
        if (!prefs.communityOn) {
            return@withLock "Activa primero la comunidad/estadísticas " +
                "anónimas (apagada por defecto): sin eso no sale nada."
        }
        val payload = statsPayload(context, prefs)
            ?: return@withLock "Aún no hay una noche medida para compartir."
        val now = System.currentTimeMillis()
        val config = Stats250.StatsConfig(
            optIn = true, lastSentAt = 0L, intervalDays = prefs.statsIntervalDays
        )
        when (val outcome = Stats250.submitIfOptedIn(config, now) { payload }) {
            is Stats250.StatsOutcome.Sent -> {
                putL(context, "stats_last_at", outcome.at)
                val st = outcome.stats
                if (!st.enoughData) {
                    "Aporte anónimo enviado. Todavía hay pocos datos de tu " +
                        "modelo (${st.count}); con ${Stats250.MIN_COUNT} o más " +
                        "se verán promedios en el panel."
                } else {
                    "Aporte anónimo enviado. Tu modelo (${st.count} teléfonos): " +
                        "drenaje nocturno promedio " +
                        (st.avgDrainPerHour?.let { Calc.fmt1(it) + " %/h" }
                            ?: "sin dato") +
                        ", salud promedio " +
                        (st.avgHealthPercent?.let { Calc.fmt1(it) + "%" }
                            ?: "sin dato") +
                        ", límite promedio " +
                        (st.avgLimitPct?.let { Calc.fmt1(it) + "%" } ?: "sin dato") +
                        ". Panel: ${Stats250.PANEL_URL}"
                }
            }
            is Stats250.StatsOutcome.Failed ->
                "No se pudo enviar: ${outcome.error.message}. Revisa tu conexión."
            is Stats250.StatsOutcome.Skipped ->
                "No se envió: ${outcome.reason}."
        }
    }
}
