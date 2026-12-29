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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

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
 * 2.7.6: en Estándar `supportedModes` viene recortado a 60 Hz, así
 * que el máximo real del panel se recuerda para siempre (nunca
 * baja) y los presets se ajustan a ese máximo, no a la lista
 * recortada. Las escrituras son directas con el permiso concedido,
 * sin cadena de respaldo por shell (cada shell tardaba hasta 15 s
 * por escritura y la suma, con la vuelta atrás, dejaba la app
 * colgada): como mucho un shell para conceder el permiso, tope
 * total de [Hz250.APPLY_TIMEOUT_MS] por aplicación y ninguna
 * excepción sale de aquí.
 */
object HzControl {

    private const val PREFS = "baterion_hz250"
    private const val KEY_ORIGINAL = "original_snapshot"
    private const val KEY_LAST_APPLIED = "last_applied"
    private const val KEY_PANEL_MAX = "panel_max_hz"
    private const val KEY_MANUAL_UNTIL = "manual_cooldown_until_ms"
    private const val KEY_REJECTED = "rejected_target"
    private const val KEY_REJECTED_AT = "rejected_at_ms"

    /** Serializa las aplicaciones de Hz: un toque nuevo espera a que
     *  el anterior suelte (o se cancele) en vez de escribir a la vez. */
    private val applyMutex = Mutex()

    @Volatile private var manualCooldownUntilMs: Long = 0L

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
        val snapshot = HzSnapshot(
            modeCode = secure(Hz250.KEY_MODE)?.toIntOrNull(),
            peakHz = system(Hz250.KEY_PEAK)?.toFloatOrNull(),
            minHz = system(Hz250.KEY_MIN)?.toFloatOrNull()
        )
        // Semilla del máximo del panel: un peak >60 confirmado por
        // el sistema en Adaptable/Alto solo existe si el panel lo
        // da (tope 120: un slider puesto a mano en 240 no inventa
        // un panel de 240).
        val peak = snapshot.peakHz?.let { kotlin.math.round(it).toInt() }
        if (peak != null && peak in 61..120 &&
            snapshot.mode != HzMode.ESTANDAR
        ) {
            rememberPanelHz(context, listOf(peak))
        }
        return snapshot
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
        val displayState: Int?,
        /** Máximo real del panel recordado (nunca baja, 2.7.6). */
        val panelMaxHz: Int? = null
    ) {
        /** Lista tal como la declara el Display ahora (en Estándar
         *  viene recortada a 60: es para mostrar, no para ajustar). */
        val supportedIntHz: List<Int>
            get() = supportedHz.map { kotlin.math.round(it).toInt() }
                .distinct().sorted()
        /** Lista para ajustar presets/rangos: la actual más el
         *  máximo recordado del panel. */
        val effectiveSupportedIntHz: List<Int>
            get() = Hz250.effectiveSupportedHz(supportedIntHz, panelMaxHz)
        val isOn: Boolean get() = displayState == Display.STATE_ON
    }

    fun monitor(context: Context): HzMonitor {
        val display = try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            dm.getDisplay(Display.DEFAULT_DISPLAY)
        } catch (e: Exception) { null }
            ?: return HzMonitor(null, emptyList(), null, panelMaxHz(context))
        val modes = try {
            display.supportedModes?.map { it.refreshRate } ?: emptyList()
        } catch (e: Exception) { emptyList() }
        val current = try {
            display.mode?.refreshRate?.takeIf { it > 0f }
        } catch (e: Exception) { null }
        val supported = modes.filter { it > 0f }.distinct().sorted()
        // Todo Hz que el Display declara o muestra alimenta el
        // máximo recordado; en Estándar la lista baja a 60 pero el
        // recuerdo no baja con ella.
        val observed = (supported + listOfNotNull(current))
            .map { kotlin.math.round(it).toInt() }
        return HzMonitor(
            currentHz = current,
            supportedHz = supported,
            displayState = try { display.state } catch (e: Exception) { null },
            panelMaxHz = rememberPanelHz(context, observed)
        )
    }

    /**
     * Máximo Hz real del panel, recordado entre sesiones y modos:
     * si alguna vez se vieron 120, sigue siendo 120 aunque en
     * Estándar `supportedModes` tope en 60. Se siembra también de
     * los originales guardados y del último objetivo confirmado
     * (tope 120 en ambos) para quien actualiza ya en Estándar.
     */
    fun panelMaxHz(context: Context): Int? {
        val stored = prefs(context).getInt(KEY_PANEL_MAX, 0)
            .takeIf { it in Hz250.MIN_HZ..Hz250.MAX_HZ }
        val seeds = listOfNotNull(
            savedOriginal(context)?.peakHz
                ?.let { kotlin.math.round(it).toInt() }
                ?.takeIf { it in 61..120 },
            lastApplied(context)?.range?.maxHz?.takeIf { it in 61..120 }
        )
        return Hz250.mergedPanelMaxHz(stored, seeds)
    }

    /** Anota Hz vistos del panel; el máximo guardado nunca baja. */
    fun rememberPanelHz(context: Context, observedHz: Collection<Int>): Int? {
        val merged = Hz250.mergedPanelMaxHz(panelMaxHz(context), observedHz)
        if (merged != null &&
            prefs(context).getInt(KEY_PANEL_MAX, 0) != merged
        ) {
            prefs(context).edit().putInt(KEY_PANEL_MAX, merged).apply()
        }
        return merged
    }

    // ---- Toque manual: el monitor no pelea (2.7.6) ----

    /** Marca un toque manual de Hz: el monitor se aparta un rato. */
    fun noteManualHzApply(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val until = nowMs + Hz250.MANUAL_COOLDOWN_MS
        manualCooldownUntilMs = until
        prefs(context).edit().putLong(KEY_MANUAL_UNTIL, until).apply()
    }

    fun manualCooldownUntil(context: Context): Long = maxOf(
        manualCooldownUntilMs,
        prefs(context).getLong(KEY_MANUAL_UNTIL, 0L)
    )

    fun isManualCooldown(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = nowMs < manualCooldownUntil(context)

    /** Objetivo que el sistema rechazó hace poco (freno del monitor). */
    fun recentlyRejected(
        context: Context,
        target: HzTarget,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = Hz250.monitorShouldSkipHz(
        nowMs = nowMs,
        manualCooldownUntilMs = 0L,
        rejectedTargetKey = prefs(context).getString(KEY_REJECTED, null),
        rejectedAtMs = prefs(context).getLong(KEY_REJECTED_AT, 0L),
        targetKey = target.toString()
    )

    private fun noteRejected(context: Context, target: HzTarget?) {
        if (target == null) return
        prefs(context).edit()
            .putString(KEY_REJECTED, target.toString())
            .putLong(KEY_REJECTED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun clearRejected(context: Context) {
        prefs(context).edit()
            .remove(KEY_REJECTED).remove(KEY_REJECTED_AT).apply()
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
     * Envoltorio de toda aplicación de Hz (2.7.6): serializada con
     * [applyMutex], tope total [Hz250.APPLY_TIMEOUT_MS] y ninguna
     * excepción sale (salvo cancelación, que es el toque nuevo
     * reemplazando al anterior). Antes una cadena de shells de 15 s
     * por escritura, con vuelta atrás, colgaba la app ~12 s o más.
     */
    private suspend fun guardedApply(
        context: Context,
        target: HzTarget?,
        block: suspend () -> HzApplyResult
    ): HzApplyResult {
        val before = runCatching { readSnapshot(context) }
            .getOrDefault(HzSnapshot())
        return try {
            val result = withTimeoutOrNull(Hz250.APPLY_TIMEOUT_MS) {
                applyMutex.withLock { block() }
            } ?: HzApplyResult(
                HzApplyStatus.RECHAZADO,
                "El cambio de Hz tardó demasiado y se detuvo para " +
                    "no colgar la app. No se marcó como aplicado; " +
                    "revisa el monitor de Hz para ver cómo quedó.",
                before,
                runCatching { readSnapshot(context) }.getOrDefault(before),
                target
            )
            if (result.applied) clearRejected(context)
            else if (result.status == HzApplyStatus.RECHAZADO ||
                result.status == HzApplyStatus.PARCIAL
            ) noteRejected(context, target ?: result.target)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            noteRejected(context, target)
            HzApplyResult(
                HzApplyStatus.RECHAZADO,
                "No se pudo aplicar el cambio de Hz (${e.message ?: "error"}). " +
                    "No se marcó como aplicado.",
                before,
                runCatching { readSnapshot(context) }.getOrDefault(before),
                target
            )
        }
    }

    /**
     * Aplica [target] (modo + rango): guarda originales si es la
     * primera vez, escribe en el orden seguro de [Hz250.planWrites] y
     * verifica leyendo de vuelta. Si algo no se confirma, intenta
     * volver a los valores de antes de esta llamada y lo cuenta.
     */
    suspend fun applyTarget(context: Context, target: HzTarget): HzApplyResult =
        guardedApply(context, target.sanitized()) {
            applyTargetLocked(context, target)
        }

    private suspend fun applyTargetLocked(
        context: Context,
        target: HzTarget
    ): HzApplyResult {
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
     * Aplica un modo como en Samsung (2.7.5): modo + rango del
     * preset ([Hz250.presetTarget]: Estándar 60 fijo, Adaptable
     * 60–120, Alto 120 fijo, ajustado al panel real), con
     * verificación por lectura de vuelta. Antes solo escribía
     * `refresh_rate_mode` y dejaba el rango anterior, así que
     * tocar Estándar/Alto no cambiaba la pantalla.
     */
    suspend fun applyMode(context: Context, mode: HzMode): HzApplyResult {
        // Con el máximo recordado: en Estándar la lista viene
        // recortada a 60 y Alto/Adaptable no deben caer a 60.
        val mon = runCatching { monitor(context) }.getOrNull()
        val target = Hz250.presetTarget(
            mode,
            mon?.supportedIntHz ?: emptyList(),
            mon?.panelMaxHz ?: panelMaxHz(context)
        )
        val result = applyTarget(context, target)
        return if (result.applied) {
            result.copy(
                message = "Modo ${mode.label} aplicado y confirmado " +
                    "por el sistema: rango real " +
                    Hz250.actualRangeText(result.after) + "."
            )
        } else {
            result
        }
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
    ): HzApplyResult = guardedApply(context, null) {
        applyPartialLocked(context, writes, okMessage, sinCambiosMessage)
    }

    private suspend fun applyPartialLocked(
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
    suspend fun restoreOriginal(context: Context): HzApplyResult =
        guardedApply(context, null) { restoreOriginalLocked(context) }

    private suspend fun restoreOriginalLocked(context: Context): HzApplyResult {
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
        // 2.7.7: modo primero, pausa breve para que Samsung
        // reescriba peak/min a sus valores del modo nuevo, y solo
        // entonces el rango pedido. Al revés el sistema pisaba el
        // rango y nada se confirmaba.
        val modeWrites = writes.filter { it.key == Hz250.KEY_MODE }
        val rangeWrites = writes.filter { it.key != Hz250.KEY_MODE }
        for (write in modeWrites) writeOne(context, write)
        if (modeWrites.isNotEmpty() && rangeWrites.isNotEmpty()) {
            kotlinx.coroutines.delay(450L)
        }
        for (write in rangeWrites) writeOne(context, write)
        var after = readSnapshot(context)
        var unverified = Hz250.unverifiedWrites(writes, after)
        if (unverified.isNotEmpty()) {
            // Una relectura breve y, si el rango quedó pisado por
            // la normalización de Samsung, una sola reescritura
            // del rango (ya con el modo asentado) antes de
            // declarar rechazo. Sin shells ni esperas largas.
            kotlinx.coroutines.delay(350L)
            after = readSnapshot(context)
            unverified = Hz250.unverifiedWrites(writes, after)
            val rangeRetry = unverified.filter { it.key != Hz250.KEY_MODE }
            if (rangeRetry.isNotEmpty()) {
                for (write in rangeRetry) writeOne(context, write)
                kotlinx.coroutines.delay(250L)
                after = readSnapshot(context)
                unverified = Hz250.unverifiedWrites(writes, after)
            }
        }
        // Confirmado = modo + tope (el mínimo lo normaliza
        // Samsung); sin objetivo, todas las escrituras.
        val confirmedAll = unverified.isEmpty() ||
            (target != null && Hz250.targetConfirmed(target, after))
        if (confirmedAll) {
            if (target != null) rememberApplied(context, target)
            return HzApplyResult(HzApplyStatus.OK, okMessage, before, after, target)
        }
        // Algo no quedó como se pidió: intentar volver a como estaba.
        var rolledBack = false
        var final = after
        if (rollbackTo != null) {
            val undo = Hz250.planRestore(after, rollbackTo)
            if (undo.isNotEmpty()) {
                for (write in undo.filter { it.key == Hz250.KEY_MODE }) {
                    writeOne(context, write)
                }
                if (undo.any { it.key == Hz250.KEY_MODE }) {
                    kotlinx.coroutines.delay(450L)
                }
                for (write in undo.filter { it.key != Hz250.KEY_MODE }) {
                    writeOne(context, write)
                }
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

    /**
     * Permiso directo o un solo shell para concederlo (tope 5 s).
     * Con permiso directo no hay shell de respaldo: si Samsung
     * rechaza el valor, el mismo `settings put` por shell da el
     * mismo resultado y solo sumaba hasta 15 s por escritura.
     */
    private suspend fun ensurePermission(context: Context): Boolean =
        ChargeLimit.hasPermission(context) ||
            ChargeLimit.grantViaShizuku(context, timeoutMs = 5_000L)

    /**
     * Una escritura directa con el permiso concedido. Borrar =
     * putString null. La confirmación es la lectura de vuelta de
     * [executeWrites]; aquí ninguna excepción sale.
     */
    private fun writeOne(context: Context, write: HzWrite) {
        try {
            val cr = context.contentResolver
            when (write.table) {
                HzTable.SECURE -> Settings.Secure.putString(cr, write.key, write.value)
                HzTable.SYSTEM -> Settings.System.putString(cr, write.key, write.value)
            }
        } catch (e: Throwable) { /* la lectura de vuelta lo dirá */ }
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
