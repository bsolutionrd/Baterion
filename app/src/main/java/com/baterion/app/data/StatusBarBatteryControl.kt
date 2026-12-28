package com.baterion.app.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.baterion.app.domain.Extras250Logic
import com.baterion.app.domain.OriginalValue
import com.baterion.app.domain.SettingNamespace
import com.baterion.app.domain.StatusBarBattery
import kotlinx.coroutines.delay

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
 *
 * Samsung moderno (2.6.5): solo el fondo de la píldora
 * («Icono+número» / «Solo número»). «Solo icono» no se puede y
 * «Ninguno» va por QuickStar: no se escribe nada ni se guardan
 * como aplicadas. Nada montado encima de la barra; la preferencia
 * del icono propio de 2.6.4 se limpia al actualizar. */
object StatusBarBatteryControl {

    private const val PREFS_NAME = "baterion_statusbar_battery"
    private const val KEY_ORIGINALS = "originals_encoded"
    private const val KEY_OVERLAY_WANTED = "overlay_wanted"

    /** Resultado listo para la UI; [confirmed] solo con lectura OK. */
    data class Result(
        val confirmed: Boolean,
        val message: String
    )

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
        val shizukuReady: Boolean,
        /** Samsung One UI 8.5/9: el número nativo siempre se ve. */
        val samsungNumberAlways: Boolean = false,
        val sdkInt: Int = Build.VERSION.SDK_INT,
        /** QuickStar o Good Lock se pueden abrir desde Baterion. */
        val quickStarAvailable: Boolean = false
    )

    fun brand(): StatusBarBattery.Brand = StatusBarBattery.detectBrand(
        Build.MANUFACTURER, Build.BRAND, Build.MODEL
    )

    fun readState(context: Context): State {
        clearLegacyOverlayPref(context)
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
                WakelockState.LISTO,
            samsungNumberAlways = StatusBarBattery.samsungNumberAlways(
                brand, Build.VERSION.SDK_INT
            ),
            quickStarAvailable = quickStarAvailable(context)
        )
    }

    /**
     * Limpia la elección del icono propio de 2.6.4. El servicio ya
     * no existe en 2.6.5, así que al actualizar desaparece solo;
     * esto borra su preferencia para que nada lo rearranque.
     */
    fun clearLegacyOverlayPref(context: Context) {
        val prefs = prefs(context)
        if (prefs.contains(KEY_OVERLAY_WANTED)) {
            prefs.edit().remove(KEY_OVERLAY_WANTED).commit()
        }
    }

    /** ¿Se puede abrir QuickStar (o Good Lock) con su intent público? */
    fun quickStarAvailable(context: Context): Boolean =
        launchIntent(context, StatusBarBattery.QUICKSTAR_PACKAGE) != null ||
            launchIntent(context, StatusBarBattery.GOOD_LOCK_PACKAGE) != null

    private fun launchIntent(context: Context, pkg: String) =
        runCatching {
            context.packageManager.getLaunchIntentForPackage(pkg)
        }.getOrNull()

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
        clearLegacyOverlayPref(context)
        val brand = brand()
        val sdk = Build.VERSION.SDK_INT
        val modern = StatusBarBattery.samsungModern(brand, sdk)
        // Samsung moderno: «Solo icono» no se puede y «Ninguno» va
        // por QuickStar. No se escribe nada ni se guarda la elección.
        if (modern &&
            !StatusBarBattery.optionSupported(brand, sdk, option)
        ) {
            return Result(
                false,
                StatusBarBattery.modernUnavailableMessage(option)
            )
        }
        if (WakelockReader.state(context) != WakelockState.LISTO) {
            return Result(
                false,
                if (modern) {
                    StatusBarBattery.modernGuideText(option)
                } else {
                    StatusBarBattery.guideText(brand)
                }
            )
        }
        // Captura previa: originales (primer cambio manda) y foto de
        // antes de esta llamada para la vuelta atrás si algo falla.
        val tracked = StatusBarBattery.trackedKeys(brand, sdk)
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
        // Concesión única del permiso de ajustes seguros (como el
        // límite de carga); si no se concede, queda la vía shell.
        if (!ChargeLimit.hasPermission(context)) {
            ChargeLimit.grantViaShizuku(context)
        }
        val writes = StatusBarBattery.plan(
            brand, option, currentBlacklist, sdk
        )
        val failed = executeAndVerify(context, writes)
        val percentFailed = failed.any {
            it.key != StatusBarBattery.KEY_ICON_BLACKLIST
        }
        val iconFailed = failed.any {
            it.key == StatusBarBattery.KEY_ICON_BLACKLIST
        }
        // 2.6.2: lo confirmado NO se deshace porque otra parte falle.
        // En 2.6.1 el todo-o-nada dejaba la barra como estaba y la
        // elección sin guardar: parecía que el botón no hacía nada.
        return when {
            failed.isEmpty() -> Result(
                true,
                StatusBarBattery.appliedMessage(brand, option, sdk)
            )
            modern && failed.size < writes.size -> Result(
                true,
                "Quedó a medias. Mira tu barra. Si el fondo no " +
                    "cambió, cámbialo en Ajustes → Notificaciones " +
                    "→ Barra de estado → Mostrar fondo de batería."
            )
            failed.size < writes.size -> Result(
                true,
                "«${option.label}» quedó aplicado en parte y se " +
                    "guardó tu elección. " +
                    (if (percentFailed) {
                        "El número no se confirmó en tu " +
                            "${brand.label}. "
                    } else {
                        "El número sí quedó confirmado. "
                    }) +
                    (if (iconFailed) {
                        "El icono no se confirmó: tu marca puede " +
                            "ignorar ese ajuste. "
                    } else {
                        "El icono sí quedó confirmado. "
                    }) +
                    "Mira tu barra de estado. Si no se ve como " +
                    "quieres, hazlo en ${brand.systemGuide}."
            )
            modern -> Result(
                false,
                "No se pudo cambiar el fondo. Activa Shizuku, " +
                    "autoriza a Baterion y vuelve a tocar la opción."
            )
            else -> Result(
                false,
                "«${option.label}» no se pudo aplicar: tu " +
                    "${brand.label} no aceptó el cambio o Shizuku " +
                    "no respondió, y no se da por aplicado. Paso " +
                    "exacto: abre Shizuku, actívalo y autoriza a " +
                    "Baterion, y vuelve a tocar la opción. O hazlo " +
                    "a mano en ${brand.systemGuide}."
            )
        }
    }

    /**
     * Restaura los originales guardados y los olvida solo si el
     * sistema confirma cada clave por lectura; lo que falle queda
     * registrado para reintentar.
     */
    suspend fun restoreOriginal(context: Context): Result {
        clearLegacyOverlayPref(context)
        val brand = brand()
        val saved = originals(context)
        if (saved.isEmpty()) {
            return Result(
                true,
                "No hay original de la barra guardado: Baterion " +
                    "aún no ha cambiado estas claves en este " +
                    "teléfono."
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
                "Barra restaurada a como estaba antes de Baterion " +
                    "y confirmada por lectura. Mira tu barra de " +
                    "estado para la confirmación visual."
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
            if (!writeOne(context, write)) failed += write
        }
        return failed
    }

    /**
     * Una escritura con confirmación por lectura: primero directo
     * con el permiso ya concedido vía Shizuku (la vía que usan el
     * límite y los Hz), y si no se confirma, por shell de Shizuku
     * con la lista blanca. La lectura espera un instante: hay
     * marcas que reescriben la clave justo después de escribirla.
     */
    private suspend fun writeOne(
        context: Context,
        write: StatusBarBattery.SettingWrite
    ): Boolean {
        try {
            val cr = context.contentResolver
            val value = write.value
            when (write.namespace) {
                SettingNamespace.GLOBAL ->
                    if (value == null) {
                        Settings.Global.putString(cr, write.key, null)
                    } else {
                        Settings.Global.putString(cr, write.key, value)
                    }
                SettingNamespace.SECURE ->
                    Settings.Secure.putString(cr, write.key, value)
                SettingNamespace.SYSTEM ->
                    Settings.System.putString(cr, write.key, value)
            }
        } catch (e: Exception) { /* se intenta por shell abajo */ }
        delay(250)
        if (StatusBarBattery.matchesExpected(
                write, readSetting(context, write.namespace, write.key)
            )
        ) return true
        val command = StatusBarBattery.shellCommand(write) ?: return false
        val out = WakelockReader.shell(context, command)
        if (out.startsWith("ERROR")) return false
        delay(250)
        return StatusBarBattery.matchesExpected(
            write, readSetting(context, write.namespace, write.key)
        )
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
