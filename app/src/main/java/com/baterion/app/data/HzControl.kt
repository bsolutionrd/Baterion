package com.baterion.app.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import com.baterion.app.domain.Hz250
import com.baterion.app.domain.Hz250.HzMode
import com.baterion.app.domain.Hz250.HzRange
import com.baterion.app.domain.Hz250.HzSnapshot
import com.baterion.app.domain.Hz250.HzTable
import com.baterion.app.domain.Hz250.HzTarget
import com.baterion.app.domain.Hz250.HzWrite

/**
 * Control de Hz (2.5.0, bloque A): escribe las claves públicas de
 * Samsung/AOSP — `secure refresh_rate_mode` (0 Estándar, 1 Adaptable,
 * 2 Alto) y `system peak_refresh_rate` / `system min_refresh_rate`
 * (flotantes "120.0") — con el mismo mecanismo que [ChargeLimit]:
 * WRITE_SECURE_SETTINGS concedido una vez vía el Shizuku ya existente
 * (shell: pm grant), escritura directa y verificación por lectura de
 * vuelta. Solo se afirma lo que el sistema confirma; si el modelo
 * rechaza o corrige un valor, el resultado lo dice y se intenta
 * volver a como estaba antes de tocar.
 *
 * Antes de la primera escritura se guardan los valores originales
 * (incluido "la clave no existía") para poder restaurarlos tal cual
 * con [restoreOriginal]. La lógica de qué escribir y en qué orden es
 * pura y vive en [Hz250]; aquí solo se toca Android.
 *
 * Integración pendiente fuera de este archivo (otro agente): la lista
 * blanca de `WakelockUserService.runWhitelisted` aún no permite los
 * comandos `settings put/get/delete` de estas claves, así que el
 * respaldo por shell de [writeOne] devolverá "no permitido" hasta
 * añadirlos (y subir la versión del UserService). La vía principal
 * (permiso concedido + escritura directa) no depende de eso.
 */
object HzControl {

    private const val PREFS = "baterion_hz250"
    private const val KEY_ORIGINAL = "original_snapshot"
    private const val KEY_LAST_APPLIED = "last_applied"

    // ---- Lectura del sistema ----

    data class HzSystemState(
        val snapshot: HzSnapshot,
        val hasSecurePermission: Boolean,
        val canWriteSystem: Boolean,
        val shizuku: WakelockState
    ) {
        val mode: HzMode? get() = snapshot.mode
        /** true si alguna clave existe: el modelo expone el control. */
        val exposed: Boolean get() = !snapshot.isEmpty
    }

    /** Valores actuales de las tres claves (null = clave ausente). */
    fun readSnapshot(context: Context): HzSnapshot {
        val cr = context.contentResolver
        fun secure(key: String): String? = try {
            Settings.Secure.getString(cr, key)
        } catch (e: Exception) { null }
        fun system(key: String): String? = try {
            Settings.System.getString(cr, key)
        } catch (e: Exception) { null }
        return HzSnapshot(
            modeCode = secure(Hz250.KEY_MODE)?.toIntOrNull(),
            peakHz = system(Hz250.KEY_PEAK)?.toFloatOrNull(),
            minHz = system(Hz250.KEY_MIN)?.toFloatOrNull()
        )
    }

    fun readState(context: Context): HzSystemState = HzSystemState(
        snapshot = readSnapshot(context),
        hasSecurePermission = ChargeLimit.hasPermission(context),
        canWriteSystem = try {
            Settings.System.canWrite(context)
        } catch (e: Exception) { false },
        shizuku = WakelockReader.state(context)
    )

    // ---- Monitor Hz real ----

    /**
     * Hz reales del panel según el Display, sin inventar: [currentHz]
     * es el modo activo ahora mismo (en Adaptable cambia con el
     * contenido, así que es una foto, no una promesa) y [supportedHz]
     * los modos que el panel declara. Null/vacío si Android no lo da.
     */
    data class HzMonitor(
        val currentHz: Float?,
        val supportedHz: List<Float>,
        val displayState: Int?
    ) {
        val supportedIntHz: List<Int>
            get() = supportedHz.map { kotlin.math.round(it).toInt() }
                .distinct().sorted()
        val isOn: Boolean get() = displayState == Display.STATE_ON
    }

    fun monitor(context: Context): HzMonitor {
        val display = try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            dm.getDisplay(Display.DEFAULT_DISPLAY)
        } catch (e: Exception) { null }
            ?: return HzMonitor(null, emptyList(), null)
        val modes = try {
            display.supportedModes?.map { it.refreshRate } ?: emptyList()
        } catch (e: Exception) { emptyList() }
        val current = try {
            display.mode?.refreshRate?.takeIf { it > 0f }
        } catch (e: Exception) { null }
        return HzMonitor(
            currentHz = current,
            supportedHz = modes.filter { it > 0f }.distinct().sorted(),
            displayState = try { display.state } catch (e: Exception) { null }
        )
    }

    /**
     * Avisa cuando el Display cambia (modo/Hz incluido) para refrescar
     * el monitor sin sondear. Devuelve el listener para soltarlo con
     * [unregisterDisplayListener]; null si no se pudo registrar.
     */
    fun registerDisplayListener(
        context: Context,
        onChanged: () -> Unit
    ): DisplayManager.DisplayListener? = try {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) onChanged()
            }
        }
        dm.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        listener
    } catch (e: Exception) { null }

    fun unregisterDisplayListener(
        context: Context,
        listener: DisplayManager.DisplayListener?
    ) {
        if (listener == null) return
        try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            dm.unregisterDisplayListener(listener)
        } catch (e: Exception) { /* ya soltado */ }
    }

    // ---- Contexto (ahorro / carga) ----

    fun isPowerSaveOn(context: Context): Boolean = try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isPowerSaveMode
    } catch (e: Exception) { false }

    fun isCharging(context: Context): Boolean = try {
        val intent = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    } catch (e: Exception) { false }

    // ---- Originales: guardar antes de tocar, restaurar tal cual ----

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Originales guardados, o null si aún no se ha tocado nada. */
    fun savedOriginal(context: Context): HzSnapshot? =
        Hz250.decodeSnapshot(prefs(context).getString(KEY_ORIGINAL, null))

    /**
     * Guarda los valores actuales como originales solo si aún no hay
     * unos guardados: la primera foto es la buena, las escrituras
     * siguientes no deben pisarla con valores ya modificados por
     * Baterion. Devuelve los originales vigentes.
     */
    fun saveOriginalIfAbsent(context: Context): HzSnapshot {
        savedOriginal(context)?.let { return it }
        val now = readSnapshot(context)
        prefs(context).edit()
            .putString(KEY_ORIGINAL, Hz250.encodeSnapshot(now))
            .apply()
        return now
    }

    /** Olvida los originales guardados (tras restaurar o a petición). */
    fun clearSavedOriginal(context: Context) {
        prefs(context).edit()
            .remove(KEY_ORIGINAL)
            .remove(KEY_LAST_APPLIED)
            .apply()
    }

    // ---- Escritura con verificación ----

    enum class HzApplyStatus {
        /** Todo confirmado por lectura de vuelta. */
        OK,
        /** Ya estaba así; no se escribió nada. */
        SIN_CAMBIOS,
        /** Parte confirmada y parte no (ver mensaje). */
        PARCIAL,
        /** El sistema no aceptó/confirmó nada de lo pedido. */
        RECHAZADO,
        /** Falta WRITE_SECURE_SETTINGS y Shizuku no pudo concederlo. */
        SIN_PERMISO
    }

    data class HzApplyResult(
        val status: HzApplyStatus,
        /** Texto honesto listo para mostrar tal cual. */
        val message: String,
        val before: HzSnapshot,
        val after: HzSnapshot,
        val target: HzTarget? = null
    ) {
        val applied: Boolean
            get() = status == HzApplyStatus.OK || status == HzApplyStatus.SIN_CAMBIOS
    }

    /**
     * Aplica [target] (modo + rango): guarda originales si es la
     * primera vez, escribe en el orden seguro de [Hz250.planWrites] y
     * verifica leyendo de vuelta. Si algo no se confirma, intenta
     * volver a los valores de antes de esta llamada y lo cuenta.
     */
    suspend fun applyTarget(context: Context, target: HzTarget): HzApplyResult {
        val clean = target.sanitized()
        val before = readSnapshot(context)
        val writes = Hz250.planWrites(before, clean)
        if (writes.isEmpty()) {
            rememberApplied(context, clean)
            return HzApplyResult(
                HzApplyStatus.SIN_CAMBIOS,
                "Ya estaba en $clean; no se tocó nada.",
                before, before, clean
            )
        }
        if (!ensurePermission(context)) {
            return HzApplyResult(
                HzApplyStatus.SIN_PERMISO,
                "Falta el permiso: activa Shizuku, autoriza a Baterion " +
                    "y vuelve a intentarlo. Sin ese permiso Android no " +
                    "deja cambiar los Hz.",
                before, before, clean
            )
        }
        saveOriginalIfAbsent(context)
        return executeWrites(
            context, writes, before, clean,
            okMessage = "Hz aplicados y confirmados por el sistema: $clean.",
            rollbackTo = before
        )
    }

    /**
     * Cambia solo el modo: escribe únicamente `refresh_rate_mode` y
     * no toca el rango (si las claves de rango no existen, no se
     * inventan valores para ellas).
     */
    suspend fun applyMode(context: Context, mode: HzMode): HzApplyResult {
        val now = readSnapshot(context)
        val writes = if (now.modeCode == mode.code) emptyList() else listOf(
            HzWrite(HzTable.SECURE, Hz250.KEY_MODE, mode.code.toString())
        )
        return applyPartial(
            context, writes,
            okMessage = "Modo ${mode.label} aplicado y confirmado por el sistema.",
            sinCambiosMessage = "Ya estaba en modo ${mode.label}; no se tocó nada."
        )
    }

    /** Cambia solo el rango mín–máx: no toca el modo actual. */
    suspend fun applyRange(context: Context, range: HzRange): HzApplyResult {
        val now = readSnapshot(context)
        val clean = range.sanitized()
        // Plan completo con el modo actual (o el pedido si no hay modo
        // legible) y quedarse solo con las escrituras de rango.
        val writes = Hz250.planWrites(
            now, HzTarget(now.mode ?: HzMode.ADAPTABLE, clean)
        ).filter { it.table == HzTable.SYSTEM }
        return applyPartial(
            context, writes,
            okMessage = "Rango $clean aplicado y confirmado por el sistema.",
            sinCambiosMessage = "Ya estaba en $clean; no se tocó nada."
        )
    }

    /** Escrituras sueltas (solo modo o solo rango) con la misma
     *  verificación, originales y vuelta atrás que [applyTarget]. */
    private suspend fun applyPartial(
        context: Context,
        writes: List<HzWrite>,
        okMessage: String,
        sinCambiosMessage: String
    ): HzApplyResult {
        val before = readSnapshot(context)
        if (writes.isEmpty()) {
            return HzApplyResult(
                HzApplyStatus.SIN_CAMBIOS, sinCambiosMessage, before, before
            )
        }
        if (!ensurePermission(context)) {
            return HzApplyResult(
                HzApplyStatus.SIN_PERMISO,
                "Falta el permiso: activa Shizuku, autoriza a Baterion " +
                    "y vuelve a intentarlo. Sin ese permiso Android no " +
                    "deja cambiar los Hz.",
                before, before
            )
        }
        saveOriginalIfAbsent(context)
        return executeWrites(
            context, writes, before, target = null,
            okMessage = okMessage, rollbackTo = before
        )
    }

    /**
     * Vuelve a los valores originales guardados (borrando las claves
     * que no existían). Solo olvida la foto si la restauración quedó
     * confirmada por lectura; si no, la conserva para reintentar.
     */
    suspend fun restoreOriginal(context: Context): HzApplyResult {
        val before = readSnapshot(context)
        val original = savedOriginal(context)
            ?: return HzApplyResult(
                HzApplyStatus.SIN_CAMBIOS,
                "No hay valores originales guardados: Baterion no ha " +
                    "cambiado los Hz o ya se restauraron.",
                before, before
            )
        val writes = Hz250.planRestore(before, original)
        if (writes.isEmpty()) {
            clearSavedOriginal(context)
            return HzApplyResult(
                HzApplyStatus.SIN_CAMBIOS,
                "Los Hz ya están como estaban antes de Baterion.",
                before, before
            )
        }
        if (!ensurePermission(context)) {
            return HzApplyResult(
                HzApplyStatus.SIN_PERMISO,
                "Falta el permiso vía Shizuku para restaurar los Hz " +
                    "desde aquí; puedes hacerlo en Ajustes → Pantalla " +
                    "→ Suavidad de movimiento.",
                before, before
            )
        }
        val result = executeWrites(
            context, writes, before, target = null,
            okMessage = "Hz restaurados a como estaban antes de Baterion " +
                "y confirmados por el sistema.",
            rollbackTo = null
        )
        if (result.status == HzApplyStatus.OK) clearSavedOriginal(context)
        return result
    }

    /**
     * Ejecuta [writes], verifica por lectura y, si algo no se
     * confirma y hay [rollbackTo], intenta deshacer esta llamada.
     */
    private suspend fun executeWrites(
        context: Context,
        writes: List<HzWrite>,
        before: HzSnapshot,
        target: HzTarget?,
        okMessage: String,
        rollbackTo: HzSnapshot?
    ): HzApplyResult {
        for (write in writes) writeOne(context, write)
        val after = readSnapshot(context)
        val unverified = Hz250.unverifiedWrites(writes, after)
        if (unverified.isEmpty()) {
            if (target != null) rememberApplied(context, target)
            return HzApplyResult(HzApplyStatus.OK, okMessage, before, after, target)
        }
        // Algo no quedó como se pidió: intentar volver a como estaba.
        var rolledBack = false
        var final = after
        if (rollbackTo != null) {
            val undo = Hz250.planRestore(after, rollbackTo)
            if (undo.isNotEmpty()) {
                for (write in undo) writeOne(context, write)
                final = readSnapshot(context)
                rolledBack = Hz250.unverifiedWrites(undo, final).isEmpty()
            } else {
                rolledBack = true
            }
        }
        val confirmed = writes.size - unverified.size
        val detail = unverified.joinToString(", ") { it.key }
        val status = if (confirmed > 0 && !rolledBack) {
            HzApplyStatus.PARCIAL
        } else {
            HzApplyStatus.RECHAZADO
        }
        val message = when {
            rolledBack ->
                "Tu teléfono no aceptó el cambio de Hz ($detail no se " +
                    "confirmó al leer de vuelta). Se volvió a como estaba; " +
                    "puede que este modelo o el ahorro de energía limite " +
                    "los Hz."
            confirmed > 0 ->
                "Cambio de Hz parcial: se confirmó parte, pero $detail " +
                    "no quedó como se pidió y no se pudo deshacer del " +
                    "todo. Revisa el monitor de Hz para ver cómo quedó."
            else ->
                "Tu teléfono no aceptó el cambio de Hz ($detail no se " +
                    "confirmó al leer de vuelta) y tampoco se pudo " +
                    "confirmar la vuelta atrás."
        }
        return HzApplyResult(status, message, before, final, target)
    }

    private suspend fun ensurePermission(context: Context): Boolean =
        ChargeLimit.hasPermission(context) || ChargeLimit.grantViaShizuku(context)

    /**
     * Una escritura: directa con el permiso concedido y, si la lectura
     * no la confirma, respaldo por shell vía Shizuku (ver nota de
     * integración en la cabecera: hoy la lista blanca lo rechaza).
     * Borrar = putString null / `settings delete`.
     */
    private suspend fun writeOne(context: Context, write: HzWrite) {
        val cr = context.contentResolver
        try {
            when (write.table) {
                HzTable.SECURE -> Settings.Secure.putString(cr, write.key, write.value)
                HzTable.SYSTEM -> Settings.System.putString(cr, write.key, write.value)
            }
        } catch (e: Exception) { /* se intenta por shell abajo */ }
        if (Hz250.unverifiedWrites(listOf(write), readSnapshot(context)).isEmpty()) return
        val table = if (write.table == HzTable.SECURE) "secure" else "system"
        val command = if (write.value == null) {
            "settings delete $table ${write.key}"
        } else {
            "settings put $table ${write.key} ${write.value}"
        }
        WakelockReader.shell(context, command)
    }

    // ---- Último objetivo aplicado (evitar reescribir en cada sondeo) ----

    private fun rememberApplied(context: Context, target: HzTarget) {
        prefs(context).edit()
            .putString(
                KEY_LAST_APPLIED,
                "${target.mode.code}|${target.range.sanitized().minHz}|" +
                    "${target.range.sanitized().maxHz}|${target.source.name}"
            )
            .apply()
    }

    /** Último objetivo que Baterion confirmó, o null si ninguno. */
    fun lastApplied(context: Context): HzTarget? {
        val parts = prefs(context).getString(KEY_LAST_APPLIED, null)
            ?.split("|") ?: return null
        if (parts.size != 4) return null
        val mode = HzMode.fromCode(parts[0].toIntOrNull()) ?: return null
        val min = parts[1].toIntOrNull() ?: return null
        val max = parts[2].toIntOrNull() ?: return null
        val source = try {
            Hz250.HzSource.valueOf(parts[3])
        } catch (e: Exception) { Hz250.HzSource.BASE }
        return HzTarget(mode, HzRange(min, max), source)
    }

    // ---- Hz por app ----

    /**
     * Paquete en primer plano vía Acceso de uso (el mismo permiso que
     * ya usa Baterion), o null sin acceso o sin dato reciente. Nunca
     * se inventa: sin dato, el llamador mantiene el objetivo base.
     */
    fun foregroundPackage(context: Context): String? {
        if (!UsageReader.hasAccess(context)) return null
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE)
                as UsageStatsManager
            val now = System.currentTimeMillis()
            // Eventos recientes: el último paso a primer plano manda.
            val events = usm.queryEvents(now - 5 * 60_000L, now)
            val event = UsageEvents.Event()
            var lastPkg: String? = null
            var lastTime = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val foreground = if (Build.VERSION.SDK_INT >= 29) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (foreground && event.timeStamp >= lastTime) {
                    lastTime = event.timeStamp
                    lastPkg = event.packageName
                }
            }
            if (lastPkg != null) return lastPkg
            // Respaldo: app usada más recientemente, si es de hace poco.
            val stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, now - 10 * 60_000L, now
            ) ?: return null
            val top = stats.maxByOrNull { it.lastTimeUsed } ?: return null
            if (now - top.lastTimeUsed > 3 * 60_000L) null else top.packageName
        } catch (e: Exception) { null }
    }

    /**
     * Aplica el perfil de la app en primer plano o, si no tiene
     * perfil, restaura el objetivo [base]. Pensado para llamarse en
     * cada sondeo del MonitorService: si el sistema ya está en el
     * objetivo resuelto no escribe nada (SIN_CAMBIOS).
     */
    suspend fun applyForForeground(
        context: Context,
        foregroundPackage: String?,
        profiles: List<Hz250.AppHzProfile>,
        base: HzTarget
    ): HzApplyResult {
        val target = Hz250.resolveForApp(foregroundPackage, profiles, base)
        return applyTarget(context, target)
    }

    // ---- AOD y térmica (atajos sobre la lógica pura) ----

    /**
     * AOD Hz bajo: si toca (ver [Hz250.aodTarget]) aplica el objetivo
     * AOD; si no toca y lo último aplicado fue el AOD, restaura
     * [base]. Si no toca y no veníamos del AOD, no escribe nada.
     */
    suspend fun applyAod(
        context: Context,
        config: Hz250.AodHzConfig,
        aodActive: Boolean,
        charging: Boolean,
        base: HzTarget
    ): HzApplyResult {
        val target = Hz250.aodTarget(config, aodActive, charging)
        if (target != null) return applyTarget(context, target)
        val before = readSnapshot(context)
        return if (lastApplied(context)?.source == Hz250.HzSource.AOD) {
            applyTarget(context, base)
        } else {
            HzApplyResult(
                HzApplyStatus.SIN_CAMBIOS,
                "AOD sin cambio de Hz.",
                before, before, base
            )
        }
    }

    data class ThermalApplyResult(
        val decision: Hz250.ThermalDecision,
        /** Null si la decisión no exigía escribir nada. */
        val apply: HzApplyResult?
    ) {
        /**
         * Estado a guardar para la próxima lectura: si la escritura
         * falló no se da el cambio por hecho, así el próximo sondeo
         * reintenta en vez de quedarse limitado (o sin limitar) para
         * siempre.
         */
        fun effectiveLimited(previouslyLimited: Boolean): Boolean =
            if (apply == null || apply.applied) decision.limited
            else previouslyLimited
    }

    /**
     * Protección térmica: evalúa [tempC] contra el estado que el
     * llamador mantiene ([currentlyLimited], p. ej. en MonitorService)
     * y solo escribe cuando el estado cambia (limitar al pasar el
     * umbral, restaurar [base] al enfriar). El llamador guarda
     * `effectiveLimited(...)` para la próxima lectura.
     */
    suspend fun applyThermal(
        context: Context,
        tempC: Double?,
        currentlyLimited: Boolean,
        config: Hz250.ThermalHzConfig,
        base: HzTarget
    ): ThermalApplyResult {
        val decision = Hz250.evaluateThermal(tempC, currentlyLimited, config, base)
        if (!decision.changed) return ThermalApplyResult(decision, null)
        return ThermalApplyResult(decision, applyTarget(context, decision.target))
    }
}
