package com.baterion.app.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.baterion.app.domain.Extras250Logic
import com.baterion.app.domain.OriginalValue
import com.baterion.app.domain.SettingNamespace
import com.baterion.app.domain.StatusBarBattery

/**
 * «Batería en la barra» 2.6.1: escribe las claves públicas de
 * porcentaje/icono vía shell de Shizuku ([WakelockReader.shell],
 * lista blanca cerrada en [WakelockUserService]) y confirma cada
 * escritura leyendo el proveedor de ajustes de vuelta.
 *
 * Antes del primer cambio guarda los valores originales (claves de
 * porcentaje + `icon_blacklist`, incluida su ausencia) en prefs
 * propias; el primer original manda, así «Restaurar original» y el
 * interruptor maestro de Mods vuelven al estado previo a Baterion,
 * no a un paso intermedio.
 *
 * Sin Shizuku listo no se escribe nada: se explica y se guía al
 * ajuste del sistema según la marca. Y aunque la clave se confirme
 * por lectura, la marca puede ignorarla en la barra: el mensaje lo
 * dice y la confirmación visual es del usuario.
 */
object StatusBarBatteryControl {

    private const val PREFS_NAME = "baterion_statusbar_battery"
    private const val KEY_ORIGINALS = "originals_encoded"

    /** Resultado listo para la UI; [confirmed] solo con lectura OK. */
    data class Result(val confirmed: Boolean, val message: String)

    /** Estado leído del teléfono, sin tocar nada. */
    data class State(
        val manufacturer: String,
        val model: String,
        val brand: StatusBarBattery.Brand,
        /** Valor crudo de cada clave de porcentaje de la marca. */
        val percentValues: Map<String, String?>,
        val iconBlacklist: String?,
        val iconHidden: Boolean,
        val originalSaved: Boolean,
        val shizukuReady: Boolean
    )

    fun brand(): StatusBarBattery.Brand = StatusBarBattery.detectBrand(
        Build.MANUFACTURER, Build.BRAND, Build.MODEL
    )

    fun readState(context: Context): State {
        val brand = brand()
        val blacklist = readSetting(
            context, SettingNamespace.SECURE,
            StatusBarBattery.KEY_ICON_BLACKLIST
        )
        return State(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            brand = brand,
            percentValues = brand.percentKeys.associateWith { key ->
                readSetting(context, SettingNamespace.SYSTEM, key)
            },
            iconBlacklist = blacklist,
            iconHidden = StatusBarBattery.iconHidden(blacklist),
            originalSaved = originals(context).isNotEmpty(),
            shizukuReady = WakelockReader.state(context) ==
                WakelockState.LISTO
        )
    }

    fun originals(context: Context): List<OriginalValue> =
        Extras250Logic.decodeOriginals(
            prefs(context).getString(KEY_ORIGINALS, null)
        )

    fun hasOriginals(context: Context): Boolean =
        originals(context).isNotEmpty()

    /**
     * Aplica [option]. Si alguna clave no se confirma por lectura,
     * vuelve a los valores previos a esta llamada y lo dice: nunca
     * queda un «aplicado» a medias dado por bueno.
     */
    suspend fun apply(
        context: Context,
        option: StatusBarBattery.Option
    ): Result {
        val brand = brand()
        if (WakelockReader.state(context) != WakelockState.LISTO) {
            return Result(false, StatusBarBattery.guideText(brand))
        }
        // Captura previa: originales (primer cambio manda) y foto de
        // antes de esta llamada para la vuelta atrás si algo falla.
        val tracked = StatusBarBattery.trackedKeys(brand)
        val preCall = tracked.map { (namespace, key) ->
            OriginalValue(
                namespace.target, key, readSetting(context, namespace, key)
            )
        }
        val merged = Extras250Logic.mergeOriginals(
            originals(context), preCall
        )
        if (!persistOriginals(context, merged)) {
            return Result(
                false,
                "No se pudo guardar el valor original de la barra; " +
                    "no se tocó nada para poder restaurar después."
            )
        }
        val currentBlacklist = preCall.firstOrNull {
            it.key == StatusBarBattery.KEY_ICON_BLACKLIST
        }?.value
        val writes = StatusBarBattery.plan(brand, option, currentBlacklist)
        val failed = executeAndVerify(context, writes)
        if (failed.isEmpty()) {
            return Result(
                true, StatusBarBattery.appliedMessage(brand, option)
            )
        }
        // Vuelta atrás a la foto previa a esta llamada.
        val rollbackFailed = executeAndVerify(
            context, StatusBarBattery.restorePlan(preCall)
        )
        val message = StatusBarBattery.rejectedMessage(brand, option) +
            if (rollbackFailed.isEmpty()) {
                ""
            } else {
                " Ojo: la vuelta atrás tampoco se confirmó en " +
                    "${rollbackFailed.size} clave(s); usa «Restaurar " +
                    "original» con Shizuku activo."
            }
        return Result(false, message)
    }

    /**
     * Restaura los originales guardados y los olvida solo si el
     * sistema confirma cada clave por lectura; lo que falle queda
     * registrado para reintentar.
     */
    suspend fun restoreOriginal(context: Context): Result {
        val brand = brand()
        val saved = originals(context)
        if (saved.isEmpty()) {
            return Result(
                true,
                "No hay original de la barra guardado: Baterion aún " +
                    "no ha cambiado estas claves en este teléfono."
            )
        }
        if (WakelockReader.state(context) != WakelockState.LISTO) {
            return Result(
                false,
                "Para restaurar la barra hace falta Shizuku activo y " +
                    "autorizado; el original sigue guardado. " +
                    "O hazlo a mano en tu ${brand.label}: " +
                    "${brand.systemGuide}."
            )
        }
        val writes = StatusBarBattery.restorePlan(saved)
        val failedIds = executeAndVerify(context, writes)
            .map { it.id }.toSet()
        val remaining = saved.filter { it.id in failedIds }
        persistOriginals(context, remaining)
        return if (remaining.isEmpty()) {
            Result(
                true,
                "Barra restaurada a como estaba antes de Baterion y " +
                    "confirmada por lectura. Mira tu barra de estado " +
                    "para la confirmación visual."
            )
        } else {
            Result(
                false,
                "La barra se restauró en parte: " +
                    "${saved.size - remaining.size} de ${saved.size} " +
                    "claves confirmadas; el resto sigue guardado " +
                    "para reintentar con Shizuku activo."
            )
        }
    }

    /**
     * Ejecuta las escrituras por shell y verifica cada una leyendo
     * el proveedor. Devuelve las que no se confirmaron.
     */
    private suspend fun executeAndVerify(
        context: Context,
        writes: List<StatusBarBattery.SettingWrite>
    ): List<StatusBarBattery.SettingWrite> {
        val failed = mutableListOf<StatusBarBattery.SettingWrite>()
        for (write in writes) {
            val command = StatusBarBattery.shellCommand(write)
            val out = if (command == null) {
                "ERROR:valor fuera de la lista blanca"
            } else {
                WakelockReader.shell(context, command)
            }
            val readBack = readSetting(context, write.namespace, write.key)
            if (out.startsWith("ERROR") ||
                !StatusBarBattery.matchesExpected(write, readBack)
            ) {
                failed += write
            }
        }
        return failed
    }

    private fun readSetting(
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

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun persistOriginals(
        context: Context,
        originals: List<OriginalValue>
    ): Boolean = prefs(context).edit()
        .putString(KEY_ORIGINALS, Extras250Logic.encodeOriginals(originals))
        .commit()
}
