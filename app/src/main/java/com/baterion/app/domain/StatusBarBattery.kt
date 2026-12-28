package com.baterion.app.domain

/**
 * Lógica pura de «Batería en la barra» (2.6.1): qué se ve de la
 * batería en la barra de estado — icono+número, solo número, solo
 * icono o ninguno — según la marca del teléfono. Sin Android,
 * testeable en JVM como [Mods250Logic] y [Extras250Logic].
 *
 * Mecanismos públicos que se intentan (vía shell de Shizuku, lista
 * blanca cerrada en `data/Wakelocks.kt`):
 *  - Número: `settings put system status_bar_show_battery_percent`
 *    (AOSP/Pixel/Motorola/OnePlus-Oppo/Xiaomi/genérico) o
 *    `settings put system display_battery_percentage` (Samsung).
 *  - Icono: `settings put secure icon_blacklist` añadiendo o
 *    quitando «battery» y preservando el resto de la lista.
 *
 * Xiaomi/Redmi/POCO: NO se escribe `battery_indicator_style`. Sus
 * valores cambian entre MIUI e HyperOS y no hay un valor seguro que
 * documentar para todos los modelos; inventarlo podría dejar la
 * barra en un estilo no pedido. Se intentan las claves de
 * porcentaje + `icon_blacklist` y se guía al menú de HyperOS, que es
 * quien manda de verdad en esa marca.
 *
 * Samsung moderno (One UI 8.5/9, Android 16/17, SDK >= 36): el
 * número siempre se ve dentro de la píldora y el ajuste nativo
 * solo muestra u oculta el fondo. Desde 2.6.5, sin nada montado
 * encima de la barra:
 *  - «Icono+número»: píldora visible (fuera de `icon_blacklist`)
 *    y fondo encendido (`display_battery_percentage=1`).
 *  - «Solo número»: píldora visible y fondo apagado (clave a 0).
 *  - «Solo icono»: no se puede en Samsung moderno; se dice claro
 *    y no se guarda como aplicado.
 *  - «Ninguno»: Baterion no lo aplica (Samsung ignora la lista
 *    para la píldora); se guía a QuickStar, que sí la oculta.
 *
 * Honestidad: que la clave quede escrita y se lea de vuelta NO
 * garantiza que la barra cambie. La confirmación visual es del
 * usuario mirando su barra.
 */
object StatusBarBattery {

    const val KEY_PERCENT_AOSP = "status_bar_show_battery_percent"
    const val KEY_PERCENT_SAMSUNG = "display_battery_percentage"
    const val KEY_ICON_BLACKLIST = "icon_blacklist"
    const val BATTERY_SLOT = "battery"

    /** Lo que el usuario quiere ver en la barra. */
    enum class Option(
        val label: String,
        val percentOn: Boolean,
        val iconVisible: Boolean
    ) {
        ICONO_Y_NUMERO("Icono+número", percentOn = true, iconVisible = true),
        SOLO_NUMERO("Solo número", percentOn = true, iconVisible = false),
        SOLO_ICONO("Solo icono", percentOn = false, iconVisible = true),
        NINGUNO("Ninguno", percentOn = false, iconVisible = false);

        companion object {
            fun fromName(name: String?): Option? =
                entries.firstOrNull { it.name == name }
        }
    }

    /**
     * Vía por marca: claves de porcentaje que se intentan, ruta del
     * ajuste del sistema para guiar sin Shizuku y nota honesta de la
     * marca (null si no hay una específica).
     */
    enum class Brand(
        val label: String,
        val percentKeys: List<String>,
        val systemGuide: String,
        val honestNote: String?
    ) {
        SAMSUNG(
            label = "Samsung",
            percentKeys = listOf(KEY_PERCENT_SAMSUNG, KEY_PERCENT_AOSP),
            systemGuide = "Ajustes → Notificaciones → Barra de estado → " +
                "Mostrar fondo de batería",
            honestNote = "En Samsung moderno (One UI 8.5/9) el " +
                "número siempre se ve. Baterion solo cambia el " +
                "fondo de la píldora."
        ),
        PIXEL(
            label = "Pixel (Google)",
            percentKeys = listOf(KEY_PERCENT_AOSP),
            systemGuide = "Ajustes → Batería → Porcentaje de batería",
            honestNote = null
        ),
        XIAOMI(
            label = "Xiaomi / Redmi / POCO",
            percentKeys = listOf(KEY_PERCENT_AOSP),
            systemGuide = "Ajustes → Notificaciones y barra de estado " +
                "→ Indicador de batería",
            honestNote = "En HyperOS manda su menú «Indicador de " +
                "batería»: Baterion intenta las claves públicas de " +
                "porcentaje e icono, pero si la barra no cambia, el " +
                "estilo se fija en ese menú. No se escribe la clave " +
                "interna de estilo de Xiaomi porque sus valores " +
                "cambian entre versiones y no se inventan."
        ),
        ONEPLUS_OPPO(
            label = "OnePlus / Oppo",
            percentKeys = listOf(KEY_PERCENT_AOSP),
            systemGuide = "Ajustes → Notificaciones y barra de estado " +
                "→ Estilo de batería",
            honestNote = null
        ),
        MOTOROLA(
            label = "Motorola",
            percentKeys = listOf(KEY_PERCENT_AOSP),
            systemGuide = "Ajustes → Batería",
            honestNote = null
        ),
        GENERICO(
            label = "Genérico (Android)",
            percentKeys = listOf(KEY_PERCENT_AOSP),
            systemGuide = "Ajustes → Batería",
            honestNote = "Marca sin vía específica conocida: se " +
                "intentan las claves públicas de Android y tu " +
                "fabricante puede ignorarlas."
        )
    }

    /**
     * Detecta la vía desde Build.MANUFACTURER / Build.BRAND /
     * Build.MODEL. El orden importa: Redmi/POCO llegan como marca
     * con fabricante Xiaomi, y «moto» puede venir solo en el modelo.
     */
    fun detectBrand(
        manufacturer: String?,
        brand: String?,
        model: String?
    ): Brand {
        val maker = manufacturer.orEmpty().lowercase()
        val marca = brand.orEmpty().lowercase()
        val modelo = model.orEmpty().lowercase()
        val all = "$maker $marca $modelo"
        return when {
            "samsung" in all -> Brand.SAMSUNG
            "xiaomi" in all || "redmi" in all || "poco" in all ->
                Brand.XIAOMI
            "oneplus" in all || "oppo" in all || "realme" in all ->
                Brand.ONEPLUS_OPPO
            "motorola" in all || modelo.startsWith("moto") ->
                Brand.MOTOROLA
            "google" in all || modelo.startsWith("pixel") -> Brand.PIXEL
            else -> Brand.GENERICO
        }
    }

    // ---- Samsung moderno (SDK >= 36): solo el fondo ----

    /** SDK desde el que Samsung es «moderno» (Android 16). */
    const val SAMSUNG_MODERN_SDK = 36

    /**
     * Samsung con Android 16+ (One UI 8.5/9): el porcentaje nativo
     * va siempre dentro de la píldora. Comprobado en S25+ Android
     * 17: las claves de porcentaje quedan a 0 y el número sigue
     * visible. Baterion solo cambia el fondo de la píldora.
     */
    fun samsungNumberAlways(brand: Brand, sdkInt: Int): Boolean =
        brand == Brand.SAMSUNG && sdkInt >= SAMSUNG_MODERN_SDK

    /** Alias claro de [samsungNumberAlways] para el plan moderno. */
    fun samsungModern(brand: Brand, sdkInt: Int): Boolean =
        samsungNumberAlways(brand, sdkInt)

    /**
     * ¿Baterion puede aplicar la opción en este teléfono? En
     * Samsung moderno solo «Icono+número» y «Solo número» (el
     * fondo). «Solo icono» no se puede y «Ninguno» lo hace
     * QuickStar, no Baterion: ninguna de las dos se guarda como
     * aplicada. En el resto de marcas y Samsung anterior, las
     * cuatro como siempre.
     */
    fun optionSupported(brand: Brand, sdkInt: Int, option: Option): Boolean =
        !samsungModern(brand, sdkInt) ||
            option == Option.ICONO_Y_NUMERO ||
            option == Option.SOLO_NUMERO

    /** Guía exacta para quitar la píldora en Samsung moderno. */
    const val QUICKSTAR_GUIDE =
        "Good Lock → QuickStar → Visibility of Indicator Icons → " +
            "Battery icon OFF"

    /** Paquetes públicos de QuickStar y Good Lock (solo abrirlos). */
    const val QUICKSTAR_PACKAGE = "com.samsung.android.qstuner"
    const val GOOD_LOCK_PACKAGE = "com.samsung.android.goodlock"

    /**
     * Mensaje corto cuando la opción no la puede aplicar Baterion
     * en Samsung moderno. No se guarda como aplicada.
     */
    fun modernUnavailableMessage(option: Option): String =
        when (option) {
            Option.SOLO_ICONO ->
                "En tu Samsung no se puede dejar solo el icono. " +
                    "El número siempre se ve."
            Option.NINGUNO ->
                "Para quitar la píldora: $QUICKSTAR_GUIDE."
            else -> ""
        }

    // ---- icon_blacklist: preservar el resto de la lista ----

    /** Iconos de la lista, en orden, sin vacíos ni duplicados. */
    fun parseBlacklist(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<String>()
        return raw.split(',').map { it.trim() }
            .filter { it.isNotEmpty() && seen.add(it) }
    }

    fun iconHidden(rawBlacklist: String?): Boolean =
        parseBlacklist(rawBlacklist).any { it.equals(BATTERY_SLOT, true) }

    /**
     * Nueva lista con «battery» añadido (ocultar icono) o quitado
     * (mostrarlo), preservando los demás iconos tal como estaban.
     * Lista vacía = borrar la clave (equivale a no ocultar nada).
     */
    fun blacklistFor(rawBlacklist: String?, iconVisible: Boolean): String? {
        val rest = parseBlacklist(rawBlacklist)
            .filterNot { it.equals(BATTERY_SLOT, true) }
        val result = if (iconVisible) rest else rest + BATTERY_SLOT
        return result.joinToString(",").ifEmpty { null }
    }

    // ---- Plan de escritura ----

    /** Una escritura de ajuste; [value] null = borrar la clave. */
    data class SettingWrite(
        val namespace: SettingNamespace,
        val key: String,
        val value: String?
    ) {
        val id: String get() = "${namespace.target.id}:$key"
    }

    /**
     * Escrituras para dejar la barra como pide [option] en [brand],
     * partiendo de la [currentBlacklist] leída del teléfono (para
     * preservar los demás iconos ocultos).
     */
    fun plan(
        brand: Brand,
        option: Option,
        currentBlacklist: String?
    ): List<SettingWrite> = plan(brand, option, currentBlacklist, 0)

    /**
     * Plan según marca y SDK. En Samsung moderno el plan es el de
     * [modernSamsungPlan]; en el resto (incluido Samsung anterior)
     * el de siempre, sin cambio funcional.
     */
    fun plan(
        brand: Brand,
        option: Option,
        currentBlacklist: String?,
        sdkInt: Int
    ): List<SettingWrite> {
        if (samsungModern(brand, sdkInt)) {
            return modernSamsungPlan(option, currentBlacklist)
        }
        val percentValue = if (option.percentOn) "1" else "0"
        return brand.percentKeys.map { key ->
            SettingWrite(SettingNamespace.SYSTEM, key, percentValue)
        } + SettingWrite(
            SettingNamespace.SECURE, KEY_ICON_BLACKLIST,
            blacklistFor(currentBlacklist, option.iconVisible)
        )
    }

    /**
     * Plan Samsung moderno (2.6.5), solo el fondo de la píldora:
     *  - Icono+número: fondo encendido y píldora visible (fuera
     *    de la lista, por si una versión anterior la metió).
     *  - Solo número: fondo apagado y píldora visible.
     *  - Solo icono / Ninguno: sin escrituras. No se fingen:
     *    «Solo icono» no se puede y «Ninguno» va por QuickStar.
     * No se escribe la clave AOSP de porcentaje: en moderno no
     * gobierna nada y tocarla solo ensucia el original a restaurar.
     */
    fun modernSamsungPlan(
        option: Option,
        currentBlacklist: String?
    ): List<SettingWrite> = when (option) {
        Option.ICONO_Y_NUMERO -> listOf(
            SettingWrite(
                SettingNamespace.SYSTEM, KEY_PERCENT_SAMSUNG, "1"
            ),
            SettingWrite(
                SettingNamespace.SECURE, KEY_ICON_BLACKLIST,
                blacklistFor(currentBlacklist, iconVisible = true)
            )
        )
        Option.SOLO_NUMERO -> listOf(
            SettingWrite(
                SettingNamespace.SYSTEM, KEY_PERCENT_SAMSUNG, "0"
            ),
            SettingWrite(
                SettingNamespace.SECURE, KEY_ICON_BLACKLIST,
                blacklistFor(currentBlacklist, iconVisible = true)
            )
        )
        Option.SOLO_ICONO, Option.NINGUNO -> emptyList()
    }

    /** Claves cuyo original hay que guardar antes del primer cambio. */
    fun trackedKeys(brand: Brand): List<Pair<SettingNamespace, String>> =
        trackedKeys(brand, 0)

    /**
     * Originales a guardar según SDK. En Samsung moderno solo la
     * clave Samsung (fondo) y la lista: son las únicas que el plan
     * moderno toca. Si un original viejo guardó también la clave
     * AOSP (2.6.1-2.6.3), restaurar la devuelve igual: el plan de
     * restauración sale de lo guardado, no de esta lista.
     */
    fun trackedKeys(
        brand: Brand,
        sdkInt: Int
    ): List<Pair<SettingNamespace, String>> =
        if (samsungModern(brand, sdkInt)) {
            listOf(
                SettingNamespace.SYSTEM to KEY_PERCENT_SAMSUNG,
                SettingNamespace.SECURE to KEY_ICON_BLACKLIST
            )
        } else {
            brand.percentKeys.map { SettingNamespace.SYSTEM to it } +
                (SettingNamespace.SECURE to KEY_ICON_BLACKLIST)
        }

    /**
     * Plan de restauración desde los originales guardados: cada clave
     * vuelve a su valor previo a Baterion, y la que no existía (o
     * estaba vacía, en el caso de la lista) se borra.
     */
    fun restorePlan(originals: List<OriginalValue>): List<SettingWrite> =
        originals.filter {
            SettingNamespace.entries.any { ns -> ns.target == it.target }
        }.map { original ->
            val namespace = SettingNamespace.entries
                .first { it.target == original.target }
            val value = original.value?.takeIf {
                !(original.key == KEY_ICON_BLACKLIST && it.isBlank())
            }
            SettingWrite(namespace, original.key, value)
        }

    /**
     * ¿La lectura de vuelta confirma la escritura? La lista se
     * compara por iconos (el sistema puede reordenar o espaciar) y
     * el porcentaje como número; borrar se confirma con clave
     * ausente o vacía.
     */
    fun matchesExpected(write: SettingWrite, readBack: String?): Boolean {
        val expected = write.value
        if (expected == null) return readBack.isNullOrBlank()
        if (readBack == null) return false
        return if (write.key == KEY_ICON_BLACKLIST) {
            parseBlacklist(expected) == parseBlacklist(readBack)
        } else {
            Extras250Logic.settingValuesEqual(expected, readBack)
        }
    }

    // ---- Comandos shell (lista blanca cerrada) ----

    private val KEY_REGEX = Regex("^[a-z0-9_]+$")
    private val VALUE_REGEX = Regex("^[A-Za-z0-9_,.-]+$")

    /**
     * Comando exacto para una escritura, o null si la clave/valor no
     * encaja en la familia acotada de la lista blanca (sin texto
     * libre: sin inyección posible).
     */
    fun shellCommand(write: SettingWrite): String? {
        if (!KEY_REGEX.matches(write.key)) return null
        // Solo las claves exactas de esta función, en su espacio.
        val allowed = when (write.namespace) {
            SettingNamespace.SYSTEM ->
                write.key == KEY_PERCENT_AOSP ||
                    write.key == KEY_PERCENT_SAMSUNG
            SettingNamespace.SECURE -> write.key == KEY_ICON_BLACKLIST
            SettingNamespace.GLOBAL -> false
        }
        if (!allowed) return null
        val value = write.value
            ?: return "settings delete ${write.namespace.shellName} ${write.key}"
        if (!VALUE_REGEX.matches(value)) return null
        return "settings put ${write.namespace.shellName} ${write.key} $value"
    }

    /**
     * Regex que deben estar en la lista blanca de
     * `WakelockUserService.runWhitelisted` (data/Wakelocks.kt), con
     * la versión del UserService subida al cambiarlas. Claves
     * exactas; el porcentaje admite dígitos para poder restaurar un
     * original que no fuera 0/1, y la lista solo iconos separados
     * por comas.
     */
    val REQUIRED_SHELL_WHITELIST: List<String> = listOf(
        "^settings (put|get|delete) system " +
            "(status_bar_show_battery_percent|" +
            "display_battery_percentage)( [0-9]{1,3})?$",
        "^settings (put|get|delete) secure icon_blacklist" +
            "( [A-Za-z0-9_,.-]+)?$"
    )

    // ---- Textos honestos ----

    /** Guía corta sin Shizuku en Samsung moderno. */
    fun modernGuideText(option: Option): String =
        if (optionSupported(Brand.SAMSUNG, SAMSUNG_MODERN_SDK, option)) {
            "Activa Shizuku y autoriza a Baterion. O cambia el " +
                "fondo en Ajustes → Notificaciones → Barra de " +
                "estado → Mostrar fondo de batería."
        } else {
            modernUnavailableMessage(option)
        }

    /** Guía sin Shizuku (o si la marca ignora las claves). */
    fun guideText(brand: Brand): String =
        "Sin Shizuku activo y autorizado Baterion no puede escribir " +
            "estos ajustes del sistema, y no finge que lo hizo. " +
            "Activa Shizuku y autoriza a Baterion, o hazlo a mano en " +
            "tu ${brand.label}: ${brand.systemGuide}."

    /**
     * Mensaje tras escribir y confirmar por lectura. Nunca dice
     * «aplicado» a secas: la clave quedó confirmada, la barra la
     * confirma el usuario mirándola.
     */
    fun appliedMessage(brand: Brand, option: Option): String =
        appliedMessage(brand, option, 0)

    /**
     * Mensaje tras confirmar por lectura, según marca y SDK. En
     * Samsung moderno cada opción explica su mecanismo real y su
     * límite; nunca «aplicado» a secas.
     */
    fun appliedMessage(
        brand: Brand,
        option: Option,
        sdkInt: Int
    ): String {
        if (samsungModern(brand, sdkInt)) {
            return modernAppliedMessage(option)
        }
        val base = "«${option.label}» escrito y confirmado por " +
            "lectura en las claves de tu ${brand.label}. Mira tu " +
            "barra de estado: la confirmación visual es tuya, " +
            "porque la marca puede ignorar la clave aunque quede " +
            "guardada."
        val extra = when {
            brand == Brand.SAMSUNG && !option.percentOn ->
                " " + brand.honestNote
            brand == Brand.XIAOMI ->
                " Si no cambió, fija el estilo en ${brand.systemGuide}."
            brand == Brand.GENERICO ->
                " " + brand.honestNote
            else -> ""
        }
        return base + extra
    }

    /** Mensaje corto Samsung moderno, confirmado por lectura. */
    fun modernAppliedMessage(option: Option): String = when (option) {
        Option.ICONO_Y_NUMERO ->
            "Listo. Píldora con fondo. Mira tu barra."
        Option.SOLO_NUMERO ->
            "Listo. Solo el número, sin fondo. Mira tu barra."
        Option.SOLO_ICONO, Option.NINGUNO ->
            modernUnavailableMessage(option)
    }

    /** Mensaje cuando alguna clave no se confirmó por lectura. */
    fun rejectedMessage(brand: Brand, option: Option): String =
        "«${option.label}» no quedó confirmado: tu ${brand.label} " +
            "no aceptó o reescribió alguna clave, así que se volvió " +
            "a como estaba antes de este intento y no se da por " +
            "aplicado. Prueba el ajuste del sistema: " +
            "${brand.systemGuide}."
}
