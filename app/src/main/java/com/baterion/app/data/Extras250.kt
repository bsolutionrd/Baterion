package com.baterion.app.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.baterion.app.domain.AnimationKind
import com.baterion.app.domain.BatterySystemInfo
import com.baterion.app.domain.DisplaySize
import com.baterion.app.domain.Extras250Logic
import com.baterion.app.domain.NetworkSpeed
import com.baterion.app.domain.OriginalTarget
import com.baterion.app.domain.OriginalValue
import com.baterion.app.domain.ResolutionPreset
import com.baterion.app.domain.RestoreAction
import com.baterion.app.domain.SettingNamespace
import com.baterion.app.domain.TrafficSample
import com.baterion.app.domain.WmDensityState
import com.baterion.app.domain.WmSizeState
import java.io.File

/**
 * Bloque C de Baterion 2.5.0: información de batería del sistema y
 * extras (animaciones, actividades redimensionables, brillo extra,
 * velocidad de red, resolución), con registro de valores originales
 * para el interruptor maestro. La lógica pura vive en
 * `domain/Extras250Logic.kt`; aquí solo se toca el teléfono.
 *
 * Vías reales, sin inventar:
 *  - Ajustes globales/seguros: escritura directa con
 *    WRITE_SECURE_SETTINGS (concedido una vez vía Shizuku, igual que
 *    [ChargeLimit]) y verificación por lectura de vuelta.
 *  - `dumpsys battery`, nodos sysfs vía shell y `wm size/density`:
 *    necesitan ampliar la lista blanca de
 *    `WakelockUserService.runWhitelisted` con
 *    [Extras250Logic.REQUIRED_SHELL_WHITELIST] (y subir la versión del
 *    UserService). Mientras tanto esas llamadas devuelven
 *    «ERROR:no permitido» y aquí se dice tal cual, sin fingir éxito.
 *  - Brillo extra: solo si la clave ya existe en el teléfono. Escribir
 *    una clave inventada la crearía en el proveedor de ajustes y la
 *    lectura de vuelta daría una falsa confirmación.
 *
 * Antes de cambiar cualquier clave se captura su valor original (o su
 * ausencia) en el registro persistente; el primer original manda. El
 * interruptor maestro apagado restaura todo el registro y solo olvida
 * lo que el sistema confirmó restaurado.
 */

enum class ExtrasStatus {
    OK, PARCIAL, SIN_PERMISO, SIN_SHIZUKU, NO_EXPUESTO, RECHAZADO,
    VALOR_INVALIDO, ERROR
}

data class ExtrasResult(
    val status: ExtrasStatus,
    /** Texto honesto listo para la UI. */
    val message: String,
    val details: List<String> = emptyList()
) {
    val ok: Boolean get() = status == ExtrasStatus.OK
}

data class RestoreDetail(val id: String, val ok: Boolean, val detail: String)

data class RestoreReport(
    val restored: Int,
    val failed: Int,
    val details: List<RestoreDetail> = emptyList()
) {
    val complete: Boolean get() = failed == 0
}

/** Escalas actuales en %; null = clave ausente (defecto del sistema). */
data class AnimationScalesState(
    val animatorPercent: Int?,
    val windowPercent: Int?,
    val transitionPercent: Int?
) {
    fun percent(kind: AnimationKind): Int? = when (kind) {
        AnimationKind.ANIMATOR -> animatorPercent
        AnimationKind.WINDOW -> windowPercent
        AnimationKind.TRANSITION -> transitionPercent
    }
}

data class ExtraBrightnessState(
    /** true solo si una clave candidata ya existe en el teléfono. */
    val supported: Boolean,
    val on: Boolean?,
    val namespace: SettingNamespace?,
    val key: String?,
    val rawValue: String?
)

data class ResolutionState(
    val physical: DisplaySize?,
    val overrideSize: DisplaySize?,
    val effective: DisplaySize?,
    val physicalDensity: Int?,
    val overrideDensity: Int?,
    val effectiveDensity: Int?,
    /** Preset del tamaño efectivo; null si es personalizado/desconocido. */
    val preset: ResolutionPreset?,
    /** De dónde salió la lectura («wm (Shizuku)» o DisplayMetrics). */
    val source: String,
    /** true si `wm` respondió vía Shizuku (hace falta para cambiar). */
    val shellAvailable: Boolean
)

object Extras250 {

    private const val PREFS_NAME = "baterion_extras250"
    private const val KEY_ORIGINALS = "originals_encoded"
    private const val KEY_MASTER_ON = "master_on"

    private val registryLock = Any()

    private val SYSFS_NODES = listOf(
        "technology", "charge_full_design", "charge_full", "cycle_count",
        "health", "fg_asoc", "batt_asoc", "fg_fullcapnom",
        "manufacture_date", "production_date", "first_use_date"
    )

    /** Nodos que merece la pena pedir por shell si dumpsys no los dio. */
    private val SYSFS_SHELL_NODES = listOf(
        "charge_full_design", "cycle_count", "fg_asoc", "batt_asoc",
        "manufacture_date", "production_date", "first_use_date"
    )

    // -----------------------------------------------------------------
    // Registro de originales e interruptor maestro
    // -----------------------------------------------------------------

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Valores originales registrados (pendientes de restaurar). */
    fun originals(context: Context): List<OriginalValue> =
        synchronized(registryLock) {
            Extras250Logic.decodeOriginals(prefs(context).getString(KEY_ORIGINALS, null))
        }

    fun pendingOriginalCount(context: Context): Int = originals(context).size

    fun masterSwitchOn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MASTER_ON, false)

    private fun persistOriginals(
        context: Context,
        originals: List<OriginalValue>
    ): Boolean = synchronized(registryLock) {
        prefs(context).edit()
            .putString(KEY_ORIGINALS, Extras250Logic.encodeOriginals(originals))
            .commit()
    }

    private fun persistMasterOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_MASTER_ON, on).apply()
    }

    /**
     * Captura originales antes de escribir. El primer original manda
     * (ver [Extras250Logic.mergeOriginals]) y se guarda con commit:
     * si no se pudo persistir, no se toca el sistema.
     */
    private fun captureOriginals(
        context: Context,
        captured: List<OriginalValue>
    ): Boolean = synchronized(registryLock) {
        val current = Extras250Logic.decodeOriginals(
            prefs(context).getString(KEY_ORIGINALS, null)
        )
        val merged = Extras250Logic.mergeOriginals(current, captured)
        prefs(context).edit()
            .putString(KEY_ORIGINALS, Extras250Logic.encodeOriginals(merged))
            .commit()
    }

    /**
     * Interruptor maestro. Encender solo marca el estado: reaplicar
     * cada extra con la elección guardada es cosa de la UI que conoce
     * esas elecciones. Apagar restaura TODO el registro; si algo no se
     * confirma, queda registrado para reintentar y el interruptor
     * sigue encendido hasta completar la restauración.
     */
    suspend fun setMasterSwitch(context: Context, on: Boolean): RestoreReport {
        if (on) {
            persistMasterOn(context, true)
            return RestoreReport(
                restored = 0, failed = 0,
                details = listOf(
                    RestoreDetail(
                        "master", true,
                        "Interruptor maestro activado; cada extra se aplica " +
                            "desde su control."
                    )
                )
            )
        }
        return restoreAll(context)
    }

    /** Restaura todos los originales registrados. */
    suspend fun restoreAll(context: Context): RestoreReport =
        restoreKeys(context, originals(context).map { it.id }.toSet())

    /**
     * Restaura solo las claves pedidas (ids `target:key`, p. ej.
     * «global:animator_duration_scale» o «wm_size:size»). Lo confirmado
     * sale del registro; lo que falle se queda para reintentar.
     */
    suspend fun restoreKeys(context: Context, ids: Set<String>): RestoreReport {
        val pending = originals(context).filter { it.id in ids }
        if (pending.isEmpty()) {
            return RestoreReport(0, 0, listOf(
                RestoreDetail("registro", true, "No había valores que restaurar.")
            ))
        }
        val details = mutableListOf<RestoreDetail>()
        val restoredIds = mutableSetOf<String>()
        for (action in Extras250Logic.restorePlan(pending)) {
            val detail = executeRestore(context, action)
            details += detail
            if (detail.ok) restoredIds += action.id
        }
        val remaining = originals(context).filter { it.id !in restoredIds }
        persistOriginals(context, remaining)
        if (remaining.isEmpty()) persistMasterOn(context, false)
        return RestoreReport(
            restored = restoredIds.size,
            failed = pending.size - restoredIds.size,
            details = details
        )
    }

    private suspend fun executeRestore(
        context: Context,
        action: RestoreAction
    ): RestoreDetail = when (action.target) {
        OriginalTarget.WM_SIZE -> {
            val command = if (action.value == null) {
                Extras250Logic.WM_SIZE_RESET_COMMAND
            } else {
                val size = Extras250Logic.parseWmSize(
                    "Override size: ${action.value}"
                ).overrideSize
                size?.let { Extras250Logic.wmSizeCommand(it) }
            }
            if (command == null) {
                RestoreDetail(action.id, false, "Valor original no válido: ${action.value}")
            } else {
                val out = WakelockReader.shell(context, command)
                val state = readResolutionShell(context)
                val expected = action.value?.let {
                    Extras250Logic.parseWmSize("Override size: $it").overrideSize
                }
                val ok = !out.startsWith("ERROR") && state != null &&
                    state.first.overrideSize == expected
                RestoreDetail(
                    action.id, ok,
                    if (ok) "Resolución restaurada y confirmada por wm."
                    else "No se pudo confirmar la restauración de resolución ($out)."
                )
            }
        }
        OriginalTarget.WM_DENSITY -> {
            val density = action.value?.toIntOrNull()
            val command = if (action.value == null) {
                Extras250Logic.WM_DENSITY_RESET_COMMAND
            } else {
                density?.let { Extras250Logic.wmDensityCommand(it) }
            }
            if (command == null) {
                RestoreDetail(action.id, false, "Valor original no válido: ${action.value}")
            } else {
                val out = WakelockReader.shell(context, command)
                val state = readResolutionShell(context)
                val ok = !out.startsWith("ERROR") && state != null &&
                    state.second.overrideDensity == density
                RestoreDetail(
                    action.id, ok,
                    if (ok) "Densidad restaurada y confirmada por wm."
                    else "No se pudo confirmar la restauración de densidad ($out)."
                )
            }
        }
        OriginalTarget.GLOBAL, OriginalTarget.SYSTEM, OriginalTarget.SECURE -> {
            val namespace = SettingNamespace.entries
                .first { it.target == action.target }
            restoreSettingValue(context, namespace, action.key, action.value)
                .let { (ok, detail) -> RestoreDetail(action.id, ok, detail) }
        }
    }

    /**
     * Deja una clave en [value] (null = como si no existiera: borrarla
     * vía shell; si el sistema no deja borrarla y hay defecto conocido,
     * escribe el defecto y lo dice). Devuelve confirmación por lectura.
     */
    private suspend fun restoreSettingValue(
        context: Context,
        namespace: SettingNamespace,
        key: String,
        value: String?
    ): Pair<Boolean, String> {
        if (value != null) {
            val ok = writeSetting(context, namespace, key, value)
            return ok to if (ok) {
                "«$key» restaurado a $value y confirmado."
            } else {
                "No se pudo confirmar «$key» = $value en este teléfono."
            }
        }
        val deleteCommand = Extras250Logic.settingsDeleteCommand(namespace, key)
        if (deleteCommand != null) {
            val out = WakelockReader.shell(context, deleteCommand)
            if (!out.startsWith("ERROR") &&
                readSetting(context, namespace, key) == null
            ) {
                return true to "«$key» borrado: vuelve al defecto del sistema."
            }
        }
        val fallback = Extras250Logic.defaultSettingValue(namespace, key)
        if (fallback != null && writeSetting(context, namespace, key, fallback)) {
            return true to "«$key» no existía y no se pudo borrar; " +
                "quedó en su valor por defecto ($fallback), que equivale " +
                "a no haberlo tocado."
        }
        return false to "No se pudo restaurar «$key» a su estado original."
    }

    // -----------------------------------------------------------------
    // Ajustes del sistema: lectura/escritura verificada
    // -----------------------------------------------------------------

    /** Valor crudo de una clave, o null si no existe / no se puede leer. */
    fun readSetting(
        context: Context,
        namespace: SettingNamespace,
        key: String
    ): String? = try {
        val cr = context.contentResolver
        when (namespace) {
            SettingNamespace.GLOBAL -> Settings.Global.getString(cr, key)
            SettingNamespace.SYSTEM -> Settings.System.getString(cr, key)
            SettingNamespace.SECURE -> Settings.Secure.getString(cr, key)
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Escribe y confirma por lectura de vuelta. Primero directo (con
     * WRITE_SECURE_SETTINGS para global/secure; system exige además
     * poder escribir ajustes del sistema), después por shell Shizuku
     * si la lista blanca lo permite.
     */
    private suspend fun writeSetting(
        context: Context,
        namespace: SettingNamespace,
        key: String,
        value: String
    ): Boolean {
        try {
            val cr = context.contentResolver
            when (namespace) {
                SettingNamespace.GLOBAL -> Settings.Global.putString(cr, key, value)
                SettingNamespace.SECURE -> Settings.Secure.putString(cr, key, value)
                SettingNamespace.SYSTEM ->
                    if (Settings.System.canWrite(context)) {
                        Settings.System.putString(cr, key, value)
                    }
            }
        } catch (e: Exception) { /* se intenta por shell abajo */ }
        if (Extras250Logic.settingValuesEqual(
                value, readSetting(context, namespace, key)
            )
        ) return true
        val command = Extras250Logic.settingsPutCommand(namespace, key, value)
            ?: return false
        val out = WakelockReader.shell(context, command)
        return !out.startsWith("ERROR") && Extras250Logic.settingValuesEqual(
            value, readSetting(context, namespace, key)
        )
    }

    private data class SettingWrite(
        val namespace: SettingNamespace,
        val key: String,
        val value: String
    )

    /**
     * Aplica un lote de ajustes con captura de originales previa y
     * vuelta atrás si alguno no se confirma: o queda todo como se
     * pidió, o queda como estaba antes de la llamada (el registro de
     * originales, en cualquier caso, conserva el estado pre-Baterion).
     */
    private suspend fun applySettings(
        context: Context,
        writes: List<SettingWrite>,
        successMessage: String,
        failureMessage: String
    ): ExtrasResult {
        if (writes.isEmpty()) {
            return ExtrasResult(ExtrasStatus.VALOR_INVALIDO, "Nada que aplicar.")
        }
        if (!ChargeLimit.hasPermission(context) &&
            WakelockReader.state(context) != WakelockState.LISTO
        ) {
            return ExtrasResult(
                ExtrasStatus.SIN_PERMISO,
                "Falta el permiso: activa Shizuku, autoriza a Baterion y " +
                    "vuelve a intentarlo. Sin eso Android no deja escribir " +
                    "estos ajustes del sistema."
            )
        }
        if (!ChargeLimit.hasPermission(context)) {
            // Concesión única vía Shizuku; si falla, aún puede funcionar
            // la vía shell si la lista blanca la permite.
            ChargeLimit.grantViaShizuku(context)
        }
        val captured = writes.map {
            OriginalValue(
                it.namespace.target, it.key,
                readSetting(context, it.namespace, it.key)
            )
        }
        if (!captureOriginals(context, captured)) {
            return ExtrasResult(
                ExtrasStatus.ERROR,
                "No se pudo guardar el valor original; no se tocó nada " +
                    "para poder restaurar después."
            )
        }
        val preCall = captured.associate { it.id to it.value }
        val changed = mutableListOf<SettingWrite>()
        for (write in writes) {
            if (writeSetting(context, write.namespace, write.key, write.value)) {
                changed += write
            } else {
                // Vuelta atrás de lo ya cambiado en esta llamada.
                for (done in changed.asReversed()) {
                    restoreSettingValue(
                        context, done.namespace, done.key,
                        preCall["${done.namespace.target.id}:${done.key}"]
                    )
                }
                return ExtrasResult(
                    ExtrasStatus.RECHAZADO, failureMessage,
                    listOf("Clave no confirmada: ${write.key}")
                )
            }
        }
        persistMasterOn(context, true)
        return ExtrasResult(ExtrasStatus.OK, successMessage)
    }

    // -----------------------------------------------------------------
    // 10. Información de batería del sistema
    // -----------------------------------------------------------------

    /**
     * Lo que se puede leer sin Shizuku: BatteryManager (tecnología,
     * salud cualitativa, ciclos si Android 14+ los expone),
     * PowerProfile (capacidad típica de diseño), sysfs legible
     * (capacidad plena) y, si se pasa, el % de salud que el usuario
     * copió de Ajustes (etiquetado como introducido por él, nunca
     * como lectura del sistema).
     */
    fun batterySystemInfoLocal(
        context: Context,
        settingsHealthPercent: Int? = null
    ): BatterySystemInfo =
        Extras250Logic.mergeBatteryInfo(localBatteryEntries(context, settingsHealthPercent))

    private fun localBatteryEntries(
        context: Context,
        settingsHealthPercent: Int?
    ): List<Pair<String, BatterySystemInfo>> {
        val intent = try {
            context.registerReceiver(
                null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
        } catch (e: Exception) {
            null
        }
        val technology = intent
            ?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("unknown", true) }
        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        val healthLabel = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Buena"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Sobrecalentada"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Muerta"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Sobrevoltaje"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE ->
                "Fallo sin especificar"
            BatteryManager.BATTERY_HEALTH_COLD -> "Fría"
            else -> null
        }
        val cycleCount = if (Build.VERSION.SDK_INT >= 34) {
            intent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)
                ?.takeIf { it >= 0 }
        } else {
            null
        }
        val entries = mutableListOf<Pair<String, BatterySystemInfo>>()
        entries += "Android (BatteryManager)" to BatterySystemInfo(
            technology = technology,
            healthLabel = healthLabel,
            cycleCount = cycleCount
        )
        entries += "Android (PowerProfile)" to BatterySystemInfo(
            typicalMah = BatteryReader.designCapacityMah(context)
        )
        entries += "sysfs" to BatterySystemInfo(
            fullMah = BatteryReader.readSysfsFullMah()
        )
        if (settingsHealthPercent != null && settingsHealthPercent in 1..100) {
            entries += "Ajustes (valor introducido por el usuario)" to
                BatterySystemInfo(healthSettingsPercent = settingsHealthPercent)
        }
        return entries
    }

    /**
     * Información completa: dumpsys battery y nodos sysfs vía Shizuku
     * (si la lista blanca ya los permite), sysfs directo y vías
     * locales, fundidos por prioridad con la fuente de cada campo.
     * Fabricación, calibración y primer uso solo aparecen si el
     * sistema los expone de verdad; si no, quedan en null.
     *
     * Ojo: pedir los nodos sysfs por shell es una llamada Shizuku por
     * nodo; es para una acción explícita del usuario, no para sondeo.
     */
    suspend fun batterySystemInfo(
        context: Context,
        settingsHealthPercent: Int? = null
    ): BatterySystemInfo {
        val entries = mutableListOf<Pair<String, BatterySystemInfo>>()
        if (WakelockReader.state(context) == WakelockState.LISTO) {
            val dump = WakelockReader.shell(
                context, Extras250Logic.DUMPSYS_BATTERY_COMMAND
            )
            if (!dump.startsWith("ERROR")) {
                val fromDumpsys = Extras250Logic.parseDumpsysBattery(dump)
                entries += "dumpsys battery (Shizuku)" to fromDumpsys
                // Solo si dumpsys funcionó (lista blanca presente) se
                // piden los nodos que faltan; si no, cada llamada
                // fallaría igual y no se insiste.
                val missing = fromDumpsys.manufactureDateRaw == null ||
                    fromDumpsys.firstUseDateRaw == null ||
                    fromDumpsys.cycleCount == null ||
                    fromDumpsys.nominalMah == null ||
                    fromDumpsys.healthSettingsPercent == null
                if (missing) {
                    val nodes = mutableMapOf<String, String>()
                    for (node in SYSFS_SHELL_NODES) {
                        val out = WakelockReader.shell(
                            context,
                            "cat /sys/class/power_supply/battery/$node"
                        )
                        if (!out.startsWith("ERROR") && out.isNotBlank() &&
                            out != "OK"
                        ) {
                            nodes[node] = out.trim()
                        }
                    }
                    if (nodes.isNotEmpty()) {
                        entries += "sysfs (Shizuku)" to
                            Extras250Logic.parseSysfsBattery(nodes)
                    }
                }
            }
        }
        val directNodes = readSysfsNodesDirect()
        if (directNodes.isNotEmpty()) {
            entries += "sysfs" to Extras250Logic.parseSysfsBattery(directNodes)
        }
        entries += localBatteryEntries(context, settingsHealthPercent)
        return Extras250Logic.mergeBatteryInfo(entries)
    }

    /** Nodos sysfs legibles sin privilegios; en Samsung suelen faltar. */
    private fun readSysfsNodesDirect(): Map<String, String> {
        val bases = try {
            File("/sys/class/power_supply").listFiles()
                ?.sortedByDescending { it.name == "battery" }
                ?.map { it.absolutePath }
                ?: listOf("/sys/class/power_supply/battery")
        } catch (e: Exception) {
            listOf("/sys/class/power_supply/battery")
        }
        val nodes = mutableMapOf<String, String>()
        for (node in SYSFS_NODES) {
            for (base in bases) {
                try {
                    val raw = File("$base/$node").readText().trim()
                    if (raw.isNotEmpty()) {
                        nodes[node] = raw
                        break
                    }
                } catch (e: Exception) { /* no accesible en este teléfono */ }
            }
        }
        return nodes
    }

    // -----------------------------------------------------------------
    // 11a. Escalas de animación (animador / ventana / transición)
    // -----------------------------------------------------------------

    fun readAnimationScales(context: Context): AnimationScalesState =
        AnimationScalesState(
            animatorPercent = Extras250Logic.animationScaleToPercent(
                readSetting(context, SettingNamespace.GLOBAL, AnimationKind.ANIMATOR.key)
            ),
            windowPercent = Extras250Logic.animationScaleToPercent(
                readSetting(context, SettingNamespace.GLOBAL, AnimationKind.WINDOW.key)
            ),
            transitionPercent = Extras250Logic.animationScaleToPercent(
                readSetting(
                    context, SettingNamespace.GLOBAL, AnimationKind.TRANSITION.key
                )
            )
        )

    /**
     * Aplica las escalas pedidas en % (0–200; null = no tocar esa).
     * Guarda los originales antes y confirma por lectura de vuelta.
     */
    suspend fun applyAnimationScales(
        context: Context,
        animatorPercent: Int? = null,
        windowPercent: Int? = null,
        transitionPercent: Int? = null
    ): ExtrasResult {
        val requested = listOf(
            AnimationKind.ANIMATOR to animatorPercent,
            AnimationKind.WINDOW to windowPercent,
            AnimationKind.TRANSITION to transitionPercent
        ).filter { it.second != null }
        if (requested.isEmpty()) {
            return ExtrasResult(ExtrasStatus.VALOR_INVALIDO, "Nada que aplicar.")
        }
        val writes = mutableListOf<SettingWrite>()
        for ((kind, percent) in requested) {
            val scale = percent?.let {
                Extras250Logic.animationPercentToScaleString(it)
            } ?: return ExtrasResult(
                ExtrasStatus.VALOR_INVALIDO,
                "Escala fuera de rango: usa de 0% a 200%."
            )
            writes += SettingWrite(SettingNamespace.GLOBAL, kind.key, scale)
        }
        val summary = requested.joinToString(", ") {
            "${it.first.label.lowercase()} ${it.second}%"
        }
        return applySettings(
            context, writes,
            successMessage = "Animaciones aplicadas y confirmadas: $summary. " +
                "El original quedó guardado para restaurar.",
            failureMessage = "Tu teléfono no confirmó el cambio de " +
                "animaciones; quedó como estaba."
        )
    }

    /** Restaura las tres escalas a su valor original registrado. */
    suspend fun restoreAnimationScales(context: Context): RestoreReport =
        restoreKeys(
            context,
            AnimationKind.entries.map { "global:${it.key}" }.toSet()
        )

    // -----------------------------------------------------------------
    // 11b. Forzar actividades redimensionables
    // -----------------------------------------------------------------

    /** true/false si la clave existe; null si nunca se ha tocado. */
    fun readForceResizable(context: Context): Boolean? =
        readSetting(context, SettingNamespace.GLOBAL, Extras250Logic.FORCE_RESIZABLE_KEY)
            ?.trim()?.toIntOrNull()?.let { it != 0 }

    suspend fun applyForceResizable(context: Context, on: Boolean): ExtrasResult =
        applySettings(
            context,
            listOf(
                SettingWrite(
                    SettingNamespace.GLOBAL,
                    Extras250Logic.FORCE_RESIZABLE_KEY,
                    if (on) "1" else "0"
                )
            ),
            successMessage = if (on) {
                "Actividades redimensionables forzadas y confirmado por el " +
                    "sistema. Algunas apps solo lo notan al reabrirlas."
            } else {
                "Forzado de actividades redimensionables apagado y confirmado."
            },
            failureMessage = "Tu teléfono no confirmó el cambio de " +
                "actividades redimensionables; quedó como estaba."
        )

    // -----------------------------------------------------------------
    // 11c. Brillo extra
    // -----------------------------------------------------------------

    /** Solo hay soporte si una clave candidata ya existe en el teléfono. */
    fun readExtraBrightness(context: Context): ExtraBrightnessState {
        for (candidate in Extras250Logic.EXTRA_BRIGHTNESS_CANDIDATES) {
            val raw = readSetting(context, candidate.namespace, candidate.key)
            if (raw != null) {
                val on = raw.trim().toDoubleOrNull()?.let { it != 0.0 }
                return ExtraBrightnessState(
                    supported = true, on = on,
                    namespace = candidate.namespace, key = candidate.key,
                    rawValue = raw
                )
            }
        }
        return ExtraBrightnessState(false, null, null, null, null)
    }

    suspend fun applyExtraBrightness(context: Context, on: Boolean): ExtrasResult {
        val state = readExtraBrightness(context)
        val namespace = state.namespace
        val key = state.key
        if (!state.supported || namespace == null || key == null) {
            return ExtrasResult(
                ExtrasStatus.NO_EXPUESTO,
                "Este teléfono no expone el ajuste de brillo extra por " +
                    "ninguna clave conocida, así que no se escribió nada. " +
                    "Si Ajustes → Pantalla tiene «Brillo adicional», " +
                    "actívalo una vez ahí y vuelve a intentarlo: a veces " +
                    "la clave solo aparece tras el primer uso."
            )
        }
        return applySettings(
            context,
            listOf(SettingWrite(namespace, key, if (on) "1" else "0")),
            successMessage = if (on) {
                "Brillo extra activado y confirmado por el sistema."
            } else {
                "Brillo extra desactivado y confirmado por el sistema."
            },
            failureMessage = "El sistema rechazó el cambio de brillo " +
                "extra; quedó como estaba. Puede que este modelo solo " +
                "lo permita desde Ajustes."
        )
    }

    // -----------------------------------------------------------------
    // 11d. Resolución QHD+ / FHD+ / HD+ vía wm (Shizuku)
    // -----------------------------------------------------------------

    /** Resolución efectiva según Android, sin Shizuku (sin nativa). */
    fun readResolutionLocal(context: Context): ResolutionState {
        val metrics = context.resources.displayMetrics
        val effective = DisplaySize(metrics.widthPixels, metrics.heightPixels)
            .takeIf { Extras250Logic.isValidDisplaySize(it) }
        return ResolutionState(
            physical = null,
            overrideSize = null,
            effective = effective,
            physicalDensity = null,
            overrideDensity = null,
            effectiveDensity = metrics.densityDpi.takeIf { it in 120..800 },
            preset = null,
            source = "Android (DisplayMetrics)",
            shellAvailable = false
        )
    }

    private suspend fun readResolutionShell(
        context: Context
    ): Pair<WmSizeState, WmDensityState>? {
        val sizeOut = WakelockReader.shell(
            context, Extras250Logic.WM_SIZE_GET_COMMAND
        )
        if (sizeOut.startsWith("ERROR")) return null
        val densityOut = WakelockReader.shell(
            context, Extras250Logic.WM_DENSITY_GET_COMMAND
        )
        val density = if (densityOut.startsWith("ERROR")) {
            WmDensityState(null, null)
        } else {
            Extras250Logic.parseWmDensity(densityOut)
        }
        return Extras250Logic.parseWmSize(sizeOut) to density
    }

    /**
     * Resolución con nativa y override reales si `wm` responde vía
     * Shizuku; si no, la efectiva local y [ResolutionState.shellAvailable]
     * en false (cambiarla exige Shizuku con la lista blanca ampliada).
     */
    suspend fun readResolution(context: Context): ResolutionState {
        val shell = if (WakelockReader.state(context) == WakelockState.LISTO) {
            readResolutionShell(context)
        } else {
            null
        } ?: return readResolutionLocal(context)
        val (size, density) = shell
        val physicalSize = size.physical
        val effectiveSize = size.effective
        val preset = if (physicalSize != null && effectiveSize != null) {
            Extras250Logic.classifyResolution(physicalSize, effectiveSize)
        } else {
            null
        }
        return ResolutionState(
            physical = size.physical,
            overrideSize = size.overrideSize,
            effective = size.effective,
            physicalDensity = density.physicalDensity,
            overrideDensity = density.overrideDensity,
            effectiveDensity = density.effectiveDensity,
            preset = preset,
            source = "wm (Shizuku)",
            shellAvailable = true
        )
    }

    /**
     * Cambia la resolución al preset con `wm size/density`, guardando
     * antes el override original (o su ausencia) para revertir.
     * Sin nativa confirmada por `wm` no se escribe a ciegas: tratar la
     * resolución efectiva como nativa impediría volver a QHD+ si ya
     * hubiera un override menor puesto por otra vía.
     */
    suspend fun applyResolutionPreset(
        context: Context,
        preset: ResolutionPreset
    ): ExtrasResult {
        if (WakelockReader.state(context) != WakelockState.LISTO) {
            return ExtrasResult(
                ExtrasStatus.SIN_SHIZUKU,
                "Cambiar la resolución exige Shizuku activo y autorizado."
            )
        }
        val shell = readResolutionShell(context) ?: return ExtrasResult(
            ExtrasStatus.SIN_SHIZUKU,
            "El sistema no dejó leer la resolución con wm. Puede faltar " +
                "ampliar la lista blanca de Shizuku de Baterion; no se " +
                "cambió nada."
        )
        val (size, density) = shell
        val physical = size.physical ?: return ExtrasResult(
            ExtrasStatus.NO_EXPUESTO,
            "wm no declaró la resolución nativa; no se cambia a ciegas."
        )
        val target = Extras250Logic.resolutionPresetSize(physical, preset)
            ?: return ExtrasResult(
                ExtrasStatus.VALOR_INVALIDO,
                "${preset.label} supera la resolución nativa de este " +
                    "teléfono (${physical.label}); no se escala por encima " +
                    "del panel."
            )
        val targetDensity = density.physicalDensity?.let {
            Extras250Logic.resolutionPresetDensity(physical, it, target)
        }
        if (size.effective == target && size.overrideSize == null &&
            (targetDensity == null || density.overrideDensity == null)
        ) {
            return ExtrasResult(
                ExtrasStatus.OK,
                "Ya estás en ${preset.label} (${target.label}) sin override."
            )
        }
        val captured = listOf(
            OriginalValue(OriginalTarget.WM_SIZE, "size", size.overrideSize?.toString()),
            OriginalValue(
                OriginalTarget.WM_DENSITY, "density",
                density.overrideDensity?.toString()
            )
        )
        if (!captureOriginals(context, captured)) {
            return ExtrasResult(
                ExtrasStatus.ERROR,
                "No se pudo guardar la resolución original; no se tocó nada."
            )
        }
        val sizeCommand = if (target == physical) {
            Extras250Logic.WM_SIZE_RESET_COMMAND
        } else {
            Extras250Logic.wmSizeCommand(target)
        } ?: return ExtrasResult(
            ExtrasStatus.VALOR_INVALIDO, "Tamaño destino no válido."
        )
        val densityCommand = when {
            targetDensity == null -> null
            targetDensity == density.physicalDensity ->
                Extras250Logic.WM_DENSITY_RESET_COMMAND
            else -> Extras250Logic.wmDensityCommand(targetDensity)
        }
        val sizeOut = WakelockReader.shell(context, sizeCommand)
        val densityOut = if (!sizeOut.startsWith("ERROR") && densityCommand != null) {
            WakelockReader.shell(context, densityCommand)
        } else {
            "OK"
        }
        val after = readResolutionShell(context)
        val expectedOverride = if (target == physical) null else target
        val expectedDensityOverride =
            if (densityCommand == null) density.overrideDensity
            else if (targetDensity == density.physicalDensity) null
            else targetDensity
        val confirmed = !sizeOut.startsWith("ERROR") &&
            !densityOut.startsWith("ERROR") && after != null &&
            after.first.overrideSize == expectedOverride &&
            after.second.overrideDensity == expectedDensityOverride
        if (!confirmed) {
            restoreWmOverrides(context, size.overrideSize, density.overrideDensity)
            return ExtrasResult(
                ExtrasStatus.RECHAZADO,
                "El sistema no confirmó ${preset.label}; se intentó " +
                    "volver a la resolución anterior. Si la pantalla se " +
                    "ve rara, restaura desde el interruptor maestro.",
                listOf("wm size: $sizeOut", "wm density: $densityOut")
            )
        }
        persistMasterOn(context, true)
        return ExtrasResult(
            ExtrasStatus.OK,
            "Resolución ${preset.label} (${target.label}) aplicada y " +
                "confirmada por wm. Algunas apps se reinician al cambiar; " +
                "si cambias la resolución en Ajustes de Samsung, ese " +
                "ajuste puede pisar este override.",
            listOfNotNull(
                targetDensity?.let { "Densidad: $it dpi" },
                "Original guardado para restaurar."
            )
        )
    }

    /** Vuelta atrás best-effort del override de wm a un estado dado. */
    private suspend fun restoreWmOverrides(
        context: Context,
        overrideSize: DisplaySize?,
        overrideDensity: Int?
    ) {
        val densityCommand = if (overrideDensity == null) {
            Extras250Logic.WM_DENSITY_RESET_COMMAND
        } else {
            Extras250Logic.wmDensityCommand(overrideDensity)
        }
        if (densityCommand != null) WakelockReader.shell(context, densityCommand)
        val sizeCommand = if (overrideSize == null) {
            Extras250Logic.WM_SIZE_RESET_COMMAND
        } else {
            Extras250Logic.wmSizeCommand(overrideSize)
        }
        if (sizeCommand != null) WakelockReader.shell(context, sizeCommand)
    }

    /** Restaura resolución y densidad originales registradas. */
    suspend fun restoreResolution(context: Context): RestoreReport =
        restoreKeys(context, setOf("wm_size:size", "wm_density:density"))
}

/**
 * Medidor de velocidad de red real para la notificación: contadores
 * acumulados de [TrafficStats] (todas las interfaces) y delta entre
 * muestras. La primera muestra devuelve null (aún no hay delta); si el
 * contador se reinicia o el teléfono no lo soporta, también null y la
 * notificación no debe mostrar una velocidad inventada.
 *
 * Uso: una instancia en el servicio de monitor, [sample] cada ~1 s.
 */
class NetworkSpeedMeter {

    private var previous: TrafficSample? = null
    private var lastSpeed: NetworkSpeed? = null

    @Synchronized
    fun sample(
        nowMs: Long = SystemClock.elapsedRealtime(),
        smooth: Boolean = true
    ): NetworkSpeed? {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx == TrafficStats.UNSUPPORTED.toLong() ||
            tx == TrafficStats.UNSUPPORTED.toLong() || rx < 0L || tx < 0L
        ) {
            previous = null
            lastSpeed = null
            return null
        }
        val current = TrafficSample(nowMs, rx, tx)
        val prev = previous
        if (prev == null) {
            previous = current
            return null
        }
        if (nowMs - prev.timeMs < 100L) return lastSpeed
        val speed = Extras250Logic.networkSpeed(prev, current)
        previous = current
        lastSpeed = when {
            speed == null -> null
            smooth -> Extras250Logic.smoothNetworkSpeed(lastSpeed, speed)
            else -> speed
        }
        return lastSpeed
    }

    @Synchronized
    fun reset() {
        previous = null
        lastSpeed = null
    }
}
