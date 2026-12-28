package com.baterion.app.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.baterion.app.domain.SettingNamespace
import com.baterion.app.domain.StatusBarBattery
import com.baterion.app.domain.StatusBarIcons266
import kotlinx.coroutines.delay

/**
 * «Iconos de la barra» (2.6.6, parte A): escribe `icon_blacklist`
 * vía los mecanismos que ya existen — directo con el permiso
 * WRITE_SECURE_SETTINGS concedido una vez vía Shizuku
 * ([ChargeLimit.grantViaShizuku], la vía del límite de carga y de
 * «Batería en la barra») y, si no se confirma, por shell de Shizuku
 * ([WakelockReader.shell]).
 *
 * LISTA BLANCA: no hace falta ningún comando nuevo. La regex
 * `^settings (put|get|delete) secure icon_blacklist( [A-Za-z0-9_,.-]+)?$`
 * ya está en `WakelockUserService.runWhitelisted` (data/Wakelocks.kt,
 * desde 2.6.1 para el slot «battery») y esta función escribe la
 * misma clave con el mismo formato acotado. Comandos exactos que se
 * pueden ejecutar, p. ej.:
 *   settings put secure icon_blacklist alarm_clock,nfc,nfc_on
 *   settings delete secure icon_blacklist
 *
 * Antes del primer cambio guarda el original de la clave en prefs
 * propias (el primero manda); restaurar repone solo los iconos
 * gestionados del original y preserva el resto actual, para no
 * pisar lo que «Batería en la barra» haya cambiado después.
 *
 * Sin Shizuku listo y sin el permiso ya concedido no se escribe
 * nada: se explica y se guía. Y aunque la clave se confirme por
 * lectura, la marca (Samsung en particular) puede ignorarla al
 * dibujar la barra: el mensaje lo dice y la confirmación visual es
 * del usuario.
 */
object StatusBarIcons266Data {

    private const val PREFS_NAME = "baterion_statusbar_icons266"
    private const val KEY_ORIGINAL = "original_encoded"

    /** Resultado listo para la UI; [confirmed] solo con lectura OK. */
    data class Result(
        val confirmed: Boolean,
        val message: String,
        /** Iconos que la lectura de vuelta oculta tras el intento. */
        val hiddenNow: Set<StatusBarIcons266.Icon> = emptySet()
    )

    /** Estado leído del teléfono, sin tocar nada. */
    data class State(
        val manufacturer: String,
        val model: String,
        val brand: StatusBarBattery.Brand,
        /** Valor crudo de `icon_blacklist`; null = clave ausente. */
        val iconBlacklist: String?,
        /** Iconos gestionados que la lista actual oculta. */
        val hidden: Set<StatusBarIcons266.Icon>,
        /** Slots presentes que esta función no gestiona (battery…). */
        val unmanagedSlots: List<String>,
        val originalSaved: Boolean,
        val shizukuReady: Boolean,
        /** WRITE_SECURE_SETTINGS ya concedido (vía directa sin shell). */
        val hasSecurePermission: Boolean,
        val sdkInt: Int = Build.VERSION.SDK_INT
    )

    fun brand(): StatusBarBattery.Brand = StatusBarBatteryControl.brand()

    fun readState(context: Context): State {
        val brand = brand()
        val raw = readBlacklist(context)
        return State(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            brand = brand,
            iconBlacklist = raw,
            hidden = StatusBarIcons266.hiddenIcons(raw, brand),
            unmanagedSlots = StatusBarIcons266.unmanagedSlots(raw),
            originalSaved = StatusBarIcons266
                .decodeOriginal(originalEncoded(context)).saved,
            shizukuReady = WakelockReader.state(context) ==
                WakelockState.LISTO,
            hasSecurePermission = ChargeLimit.hasPermission(context)
        )
    }

    fun originalEncoded(context: Context): String? =
        prefs(context).getString(KEY_ORIGINAL, null)

    fun hasOriginal(context: Context): Boolean =
        StatusBarIcons266.decodeOriginal(originalEncoded(context)).saved

    /**
     * Aplica la selección [hide]. Si la lectura de vuelta no confirma
     * exactamente lo pedido, se intenta volver a la lista previa a
     * esta llamada y se dice: nunca queda un «aplicado» a medias
     * dado por bueno.
     */
    suspend fun apply(
        context: Context,
        hide: Set<StatusBarIcons266.Icon>
    ): Result {
        val brand = brand()
        val shizukuReady = WakelockReader.state(context) ==
            WakelockState.LISTO
        if (!shizukuReady && !ChargeLimit.hasPermission(context)) {
            return Result(
                false,
                StatusBarIcons266.guideText(brand),
                hiddenNow = StatusBarIcons266.hiddenIcons(
                    readBlacklist(context), brand
                )
            )
        }
        val preCallRaw = readBlacklist(context)
        // Original: el primero manda (estado previo a Baterion).
        val merged = StatusBarIcons266.mergeOriginal(
            originalEncoded(context), preCallRaw
        )
        if (!persistOriginal(context, merged)) {
            return Result(
                false,
                "No se pudo guardar el valor original de la barra; " +
                    "no se tocó nada para poder restaurar después.",
                hiddenNow = StatusBarIcons266.hiddenIcons(preCallRaw, brand)
            )
        }
        // Concesión única del permiso (como el límite de carga); si
        // no se concede, queda la vía shell.
        if (shizukuReady && !ChargeLimit.hasPermission(context)) {
            ChargeLimit.grantViaShizuku(context)
        }
        val write = StatusBarIcons266.planWrite(preCallRaw, hide, brand)
        val readBack = writeAndReadBack(context, write.value)
        val verification = StatusBarIcons266.verify(hide, readBack, brand)
        if (verification.confirmed) {
            return Result(
                true,
                StatusBarIcons266.appliedMessage(brand, hide),
                hiddenNow = verification.hiddenConfirmed
            )
        }
        // No confirmado: vuelta a la lista previa a esta llamada
        // (solo si el intento llegó a cambiar algo).
        if (readBack != preCallRaw) {
            writeAndReadBack(context, preCallRaw)
        }
        return Result(
            false,
            StatusBarIcons266.rejectedMessage(brand, verification),
            hiddenNow = StatusBarIcons266.hiddenIcons(
                readBlacklist(context), brand
            )
        )
    }

    /**
     * Restaura los iconos gestionados a como estaban antes de
     * Baterion, preservando el resto actual de la lista (battery
     * incluido). El original se olvida solo si la lectura confirma;
     * si no, queda guardado para reintentar.
     */
    suspend fun restoreOriginal(context: Context): Result {
        val brand = brand()
        val encoded = originalEncoded(context)
        if (!StatusBarIcons266.decodeOriginal(encoded).saved) {
            return Result(
                true,
                "No hay original de iconos guardado: Baterion aún " +
                    "no ha cambiado esta clave en este teléfono.",
                hiddenNow = StatusBarIcons266.hiddenIcons(
                    readBlacklist(context), brand
                )
            )
        }
        val shizukuReady = WakelockReader.state(context) ==
            WakelockState.LISTO
        if (!shizukuReady && !ChargeLimit.hasPermission(context)) {
            return Result(
                false,
                "Para restaurar los iconos hace falta Shizuku " +
                    "activo y autorizado (o el permiso ya " +
                    "concedido); el original sigue guardado.",
                hiddenNow = StatusBarIcons266.hiddenIcons(
                    readBlacklist(context), brand
                )
            )
        }
        if (shizukuReady && !ChargeLimit.hasPermission(context)) {
            ChargeLimit.grantViaShizuku(context)
        }
        val currentRaw = readBlacklist(context)
        val target = StatusBarIcons266.restoreValue(
            encoded, currentRaw, brand
        )
        val originallyHidden = StatusBarIcons266.hiddenIcons(
            StatusBarIcons266.decodeOriginal(encoded).raw, brand
        )
        val readBack = writeAndReadBack(context, target)
        val verification = StatusBarIcons266.verify(
            originallyHidden, readBack, brand
        )
        // Además de los iconos, lo no gestionado debe seguir igual.
        val unmanagedOk = StatusBarIcons266.unmanagedSlots(readBack) ==
            StatusBarIcons266.unmanagedSlots(currentRaw)
        return if (verification.confirmed && unmanagedOk) {
            persistOriginal(context, null)
            Result(
                true,
                StatusBarIcons266.restoredMessage(brand),
                hiddenNow = verification.hiddenConfirmed
            )
        } else {
            Result(
                false,
                "Los iconos se restauraron en parte o tu " +
                    "${brand.label} reescribió la clave; el original " +
                    "sigue guardado para reintentar con Shizuku " +
                    "activo. Mira tu barra de estado.",
                hiddenNow = StatusBarIcons266.hiddenIcons(readBack, brand)
            )
        }
    }

    /**
     * Escribe [value] (null = borrar la clave) y devuelve la lectura
     * de vuelta: primero directo con el permiso ya concedido, y si
     * no se confirma, por shell de Shizuku con la lista blanca
     * existente. La lectura espera un instante: hay marcas que
     * reescriben la clave justo después de escribirla.
     */
    private suspend fun writeAndReadBack(
        context: Context,
        value: String?
    ): String? {
        val write = StatusBarBattery.SettingWrite(
            SettingNamespace.SECURE,
            StatusBarIcons266.KEY_ICON_BLACKLIST, value
        )
        try {
            Settings.Secure.putString(
                context.contentResolver,
                StatusBarIcons266.KEY_ICON_BLACKLIST, value
            )
        } catch (e: Exception) { /* se intenta por shell abajo */ }
        delay(250)
        var readBack = readBlacklist(context)
        if (StatusBarBattery.matchesExpected(write, readBack)) {
            return readBack
        }
        val command = StatusBarBattery.shellCommand(write)
            ?: return readBack
        val out = WakelockReader.shell(context, command)
        if (out.startsWith("ERROR")) return readBack
        delay(250)
        readBack = readBlacklist(context)
        return readBack
    }

    private fun readBlacklist(context: Context): String? = try {
        Settings.Secure.getString(
            context.contentResolver,
            StatusBarIcons266.KEY_ICON_BLACKLIST
        )
    } catch (e: Exception) {
        null
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun persistOriginal(
        context: Context,
        encoded: String?
    ): Boolean {
        val editor = prefs(context).edit()
        if (encoded == null) {
            editor.remove(KEY_ORIGINAL)
        } else {
            editor.putString(KEY_ORIGINAL, encoded)
        }
        return editor.commit()
    }
}
