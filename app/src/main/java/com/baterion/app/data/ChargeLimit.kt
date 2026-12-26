package com.baterion.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.baterion.app.domain.Calc

/**
 * Limitar carga a tu gusto + modo de paso (2.2.0), como Galaxy Max Hz:
 * no es Baterion quien corta la carga, es el limitador integrado de
 * Samsung. Se escribe en sus ajustes del sistema:
 *  - global protect_battery (0 apagado, 1 máxima)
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
    suspend fun grantViaShizuku(context: Context): Boolean {
        if (hasPermission(context)) return true
        val out = WakelockReader.shell(
            context,
            "pm grant com.baterion.app android.permission.WRITE_SECURE_SETTINGS"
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
        return !Calc.chargeLimitNeedsReapply(
            true, now.protectBattery, now.threshold, now.rechargeLevel,
            limitPct, rechargePct, applyRecharge
        )
    }

    /**
     * Pausa la carga por calor (2.3.0): primero modo de paso (omitir
     * batería) si el sistema lo confirma por lectura; si no, baja el
     * límite al nivel actual para que Samsung pare ahí. Devuelve cómo
     * quedó pausada ("paso"/"limite") o null si no se pudo confirmar.
     */
    suspend fun pauseByHeat(context: Context, level: Int): String? {
        if (!hasPermission(context) && !grantViaShizuku(context)) return null
        if (putPassThrough(context, true)) return "paso"
        val cap = level.coerceIn(40, 100)
        if (!putGlobal(context, "battery_protection_threshold", cap)) return null
        if (!putGlobal(context, "protect_battery", 1)) return null
        return "limite"
    }

    /** Desactiva el límite y vuelve a Samsung normal. */
    suspend fun disable(context: Context): String {
        if (!hasPermission(context) && !grantViaShizuku(context)) {
            return "Falta el permiso vía Shizuku para desactivarlo desde aquí; " +
                "puedes hacerlo en Ajustes → Batería → Protección de batería."
        }
        putPassThrough(context, false)
        return if (putGlobal(context, "protect_battery", 0)) {
            "Límite desactivado: Samsung vuelve a cargar normal hasta el 100%."
        } else {
            "No se pudo confirmar la desactivación en este teléfono."
        }
    }
}
