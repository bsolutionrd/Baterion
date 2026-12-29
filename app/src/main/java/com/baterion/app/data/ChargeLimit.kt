package com.baterion.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.baterion.app.domain.Calc

/**
 * Limitar carga a tu gusto + modo de paso (2.2.0), como Galaxy Max Hz:
 * no es Baterion quien corta la carga, es el limitador integrado de
 * Samsung. Se escribe en sus ajustes del sistema:
 *  - global protect_battery (0 apagado, 1 Máxima, 3/4 Básica
 *    según One UI; ver Protection275: Básica se respeta)
 *  - global battery_protection_threshold (carga máxima %)
 *  - global battery_protection_recharge_level (nivel de recarga %)
 *  - system pass_through (0/1, omitir batería con cargador programable)
 * Escribirlos exige WRITE_SECURE_SETTINGS, que se concede una vez vía
 * el modo avanzado Shizuku ya existente (shell: pm grant). Tras cada
 * escritura se lee de vuelta y solo se afirma lo que el sistema
 * confirme; si la clave no existe o el modelo la rechaza, se dice.
 */
data class ChargeLimitState(
    val protectBattery: Int? = null,
    val threshold: Int? = null,
    val rechargeLevel: Int? = null,
    val passThrough: Int? = null,
    val hasPermission: Boolean = false
) {
    val supported: Boolean get() = protectBattery != null
}

object ChargeLimit {

    private const val PREFS = "baterion_charge_limit"
    private const val KEY_APPLIED_THRESHOLD = "applied_threshold"

    /**
     * Umbral de la Máxima que Baterion confirmó haber puesto, o
     * null. Solo esa Máxima puede retirarla el monitor solo; una
     * Máxima puesta a mano en Samsung no se toca (2.7.5).
     */
    fun appliedByBaterionThreshold(context: Context): Int? {
        val v = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_APPLIED_THRESHOLD, -1)
        return v.takeIf { it in 40..100 }
    }

    fun markAppliedByBaterion(context: Context, threshold: Int?) {
        val e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (threshold == null) e.remove(KEY_APPLIED_THRESHOLD)
        else e.putInt(KEY_APPLIED_THRESHOLD, threshold.coerceIn(40, 100))
        e.commit()
    }

    fun read(context: Context): ChargeLimitState {
        val cr = context.contentResolver
        fun global(key: String): Int? = try {
            Settings.Global.getString(cr, key)?.toIntOrNull()
        } catch (e: Exception) { null }
        fun system(key: String): Int? = try {
            Settings.System.getString(cr, key)?.toIntOrNull()
        } catch (e: Exception) { null }
        return ChargeLimitState(
            protectBattery = global("protect_battery"),
            threshold = global("battery_protection_threshold"),
            rechargeLevel = global("battery_protection_recharge_level"),
            passThrough = system("pass_through"),
            hasPermission = hasPermission(context)
        )
    }

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") ==
            PackageManager.PERMISSION_GRANTED

    /** Concede el permiso vía Shizuku (una vez). Devuelve true si quedó. */
    suspend fun grantViaShizuku(
        context: Context,
        timeoutMs: Long = 15_000L
    ): Boolean {
        if (hasPermission(context)) return true
        val out = WakelockReader.shell(
            context,
            "pm grant com.baterion.app android.permission.WRITE_SECURE_SETTINGS",
            timeoutMs = timeoutMs
        )
        return !out.startsWith("ERROR") && hasPermission(context)
    }

    private suspend fun putGlobal(context: Context, key: String, value: Int): Boolean {
        if (hasPermission(context)) {
            try {
                Settings.Global.putInt(context.contentResolver, key, value)
            } catch (e: Exception) { /* se intenta por shell abajo */ }
        }
        if (read(context).let {
                when (key) {
                    "protect_battery" -> it.protectBattery
                    "battery_protection_threshold" -> it.threshold
                    else -> it.rechargeLevel
                } == value
            }
        ) return true
        val out = WakelockReader.shell(context, "settings put global $key $value")
        if (out.startsWith("ERROR")) return false
        val back = read(context)
        return when (key) {
            "protect_battery" -> back.protectBattery == value
            "battery_protection_threshold" -> back.threshold == value
            else -> back.rechargeLevel == value
        }
    }

    suspend fun putPassThrough(context: Context, on: Boolean): Boolean {
        val value = if (on) 1 else 0
        if (hasPermission(context)) {
            try {
                Settings.System.putInt(context.contentResolver, "pass_through", value)
            } catch (e: Exception) { /* shell abajo */ }
        }
        if (read(context).passThrough == value) return true
        val out = WakelockReader.shell(context, "settings put system pass_through $value")
        return !out.startsWith("ERROR") && read(context).passThrough == value
    }

    /**
     * Aplica el límite elegido. Devuelve texto honesto de resultado:
     * confirmado por lectura de vuelta, o el motivo del fallo.
     */
    suspend fun apply(
        context: Context, limitPct: Int, rechargePct: Int, applyRecharge: Boolean
    ): String {
        val (limit, recharge, _) = Calc.validChargeThresholds(limitPct, rechargePct, 85)
        if (!hasPermission(context) && !grantViaShizuku(context)) {
            return "Falta el permiso: activa Shizuku, autoriza a Baterion " +
                "y vuelve a intentarlo. Sin ese permiso Android no deja " +
                "escribir el limitador de Samsung."
        }
        // Umbral primero, modo después (como hace el propio sistema).
        if (!putGlobal(context, "battery_protection_threshold", limit)) {
            return "Tu teléfono no aceptó el límite de $limit%: puede que " +
                "este modelo o versión no exponga esa clave. No se aplicó nada."
        }
        if (applyRecharge) {
            putGlobal(context, "battery_protection_recharge_level", recharge)
        }
        if (!putGlobal(context, "protect_battery", 1)) {
            return "Se escribió el umbral pero no se pudo activar la " +
                "protección de batería. Revisa Ajustes → Batería → " +
                "Protección de batería."
        }
        val now = read(context)
        markAppliedByBaterion(context, now.threshold ?: limit)
        return "Límite activo y confirmado por el sistema: carga máxima " +
            "${now.threshold ?: limit}%" +
            if (applyRecharge) ", recarga desde ${now.rechargeLevel ?: recharge}%."
            else "."
    }

    /**
     * Reaplica solo el límite guardado si el sistema ya no lo tiene
     * (2.2.1): Samsung puede reiniciar protect_battery/umbral y antes
     * el usuario tenía que volver a tocar «Aplicar límite» cada día.
     * Solo con la intención activada; sin permiso intenta concederlo
     * vía Shizuku y, si no se puede, devuelve false sin molestar.
     * No toca pass_through: reaplicar el límite no apaga el modo de paso.
     */
    suspend fun ensureApplied(
        context: Context, enabled: Boolean, limitPct: Int,
        rechargePct: Int, applyRecharge: Boolean
    ): Boolean {
        val sys = read(context)
        if (!Calc.chargeLimitNeedsReapply(
                enabled, sys.protectBattery, sys.threshold,
                sys.rechargeLevel, limitPct, rechargePct, applyRecharge
            )
        ) return enabled
        if (!hasPermission(context) && !grantViaShizuku(context)) return false
        val (limit, recharge, _) = Calc.validChargeThresholds(limitPct, rechargePct, 85)
        if (!putGlobal(context, "battery_protection_threshold", limit)) return false
        if (applyRecharge) {
            putGlobal(context, "battery_protection_recharge_level", recharge)
        }
        if (!putGlobal(context, "protect_battery", 1)) return false
        val now = read(context)
        val ok = !Calc.chargeLimitNeedsReapply(
            true, now.protectBattery, now.threshold, now.rechargeLevel,
            limitPct, rechargePct, applyRecharge
        )
        if (ok) markAppliedByBaterion(context, now.threshold)
        return ok
    }

    /** Resultado de pausar por calor, con lo que había antes. */
    data class HeatPauseResult(
        /** "paso" (omitir) o "limite" (Máxima al nivel actual). */
        val mode: String,
        val priorProtect: Int?,
        val priorThreshold: Int?
    )

    /**
     * Pausa la carga por calor (2.3.0): primero modo de paso (omitir
     * batería) si el sistema lo confirma por lectura; si no, baja el
     * límite al nivel actual para que Samsung pare ahí. Devuelve
     * cómo quedó pausada y qué protección había antes, para poder
     * restaurarla tal cual al enfriar (2.7.5: si había Básica,
     * vuelve Básica, no Máxima ni apagada). Null si no se confirmó.
     * Es una función explícita de seguridad: puede poner Máxima
     * encima de Básica solo mientras dura la pausa.
     */
    suspend fun pauseByHeatCapturing(
        context: Context, level: Int
    ): HeatPauseResult? {
        if (!hasPermission(context) && !grantViaShizuku(context)) return null
        val prior = read(context)
        if (putPassThrough(context, true)) {
            return HeatPauseResult("paso", prior.protectBattery, prior.threshold)
        }
        val cap = level.coerceIn(40, 100)
        if (!putGlobal(context, "battery_protection_threshold", cap)) return null
        if (!putGlobal(context, "protect_battery", 1)) return null
        markAppliedByBaterion(context, cap)
        return HeatPauseResult("limite", prior.protectBattery, prior.threshold)
    }

    suspend fun pauseByHeat(context: Context, level: Int): String? =
        pauseByHeatCapturing(context, level)?.mode

    /**
     * Restaura una protección de Samsung tal cual estaba: mismo
     * `protect_battery` (incluida Básica 3/4) y mismo umbral si
     * había. True solo si la lectura de vuelta lo confirma.
     */
    suspend fun restoreProtection(
        context: Context, protect: Int?, threshold: Int?
    ): Boolean {
        if (protect == null) return false
        if (!hasPermission(context) && !grantViaShizuku(context)) return false
        if (threshold != null) {
            putGlobal(context, "battery_protection_threshold", threshold)
        }
        if (!putGlobal(context, "protect_battery", protect)) return false
        val now = read(context)
        val ok = now.protectBattery == protect &&
            (threshold == null || now.threshold == threshold)
        if (ok) {
            markAppliedByBaterion(
                context, if (protect == 1) now.threshold else null
            )
        }
        return ok
    }

    /**
     * Retira la Máxima y vuelve a Samsung normal. Si Samsung
     * muestra Básica (u otro modo) no escribe `protect_battery`:
     * desactivar el límite de Baterion no debe apagar la Básica
     * que el usuario eligió en Samsung (2.7.5).
     */
    suspend fun disable(context: Context): String {
        val sys = read(context)
        if (sys.protectBattery != null && sys.protectBattery != 1) {
            putPassThrough(context, false)
            markAppliedByBaterion(context, null)
            return if (sys.protectBattery == 0) {
                "La protección de Samsung ya estaba apagada; " +
                    "carga normal hasta el 100%."
            } else {
                "No había Máxima puesta: tu Básica de Samsung " +
                    "queda como está y carga hasta el 100%."
            }
        }
        if (!hasPermission(context) && !grantViaShizuku(context)) {
            return "Falta el permiso vía Shizuku para desactivarlo desde aquí; " +
                "puedes hacerlo en Ajustes → Batería → Protección de batería."
        }
        putPassThrough(context, false)
        return if (putGlobal(context, "protect_battery", 0)) {
            markAppliedByBaterion(context, null)
            "Límite desactivado: Samsung vuelve a cargar normal hasta el 100%."
        } else {
            "No se pudo confirmar la desactivación en este teléfono."
        }
    }
}
