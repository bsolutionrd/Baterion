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
 * Honestidad: que la clave quede escrita y se lea de vuelta NO
 * garantiza que la barra cambie. En Samsung One UI 8.5/9 (Android
 * 16/17) Samsung quitó el interruptor de porcentaje: el número va
 * siempre dentro de la píldora y el único ajuste nativo es mostrar
 * u ocultar el fondo (soporte oficial de Samsung). Ahí «Solo
 * icono» y «Ninguno» no existen de forma nativa y Baterion lo dice
 * claro en vez de fingir que aplicó; «Solo número» es quitar el
 * fondo en el ajuste del sistema. En el resto, la confirmación
 * visual es del usuario mirando su barra.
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
            honestNote = "En Samsung con One UI 8.5 o 9 el número " +
                "siempre se ve dentro de la píldora: Samsung quitó " +
                "el interruptor de porcentaje y solo deja mostrar " +
                "u ocultar el fondo. «Solo icono» y «Ninguno» no " +
                "se pueden de forma nativa en esos modelos."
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

    // ---- Samsung moderno: el número no se puede quitar ----

    /**
     * Samsung con Android 16+ (One UI 8.5/9): el porcentaje va
     * siempre dentro de la píldora. Comprobado en S25+ Android 17:
     * las claves de porcentaje quedan a 0 y el número sigue visible.
     */
    fun samsungNumberAlways(brand: Brand, sdkInt: Int): Boolean =
        brand == Brand.SAMSUNG && sdkInt >= 36

    /**
     * ¿La opción existe de verdad en este teléfono? En Samsung
     * moderno solo «Icono+número» se puede dejar desde Baterion;
     * «Solo número» es quitar el fondo en el ajuste del sistema y
     * «Solo icono»/«Ninguno» no existen de forma nativa.
     */
    fun optionSupported(brand: Brand, sdkInt: Int, option: Option): Boolean =
        !samsungNumberAlways(brand, sdkInt) ||
            option == Option.ICONO_Y_NUMERO

    /** Explicación clara cuando Samsung no permite la opción. */
    fun unsupportedMessage(option: Option): String = when (option) {
        Option.SOLO_NUMERO ->
            "«Solo número» en tu Samsung es quitar el fondo de la " +
                "píldora, y eso solo lo hace el ajuste del sistema: " +
                "Ajustes → Notificaciones → Barra de estado → " +
                "Mostrar fondo de batería (apágalo). No se aplicó " +
                "nada desde Baterion para no fingir el cambio."
        else ->
            "«${option.label}» no se puede en tu Samsung: desde " +
                "One UI 8.5 Samsung no permite quitar el número de " +
                "la píldora, ni con Shizuku. Lo que sí puedes: " +
                "dejar «Icono+número», o quitar solo el fondo en " +
                "Ajustes → Notificaciones → Barra de estado → " +
                "Mostrar fondo de batería. No se aplicó nada y tu " +
                "elección no se guardó como aplicada."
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
    ): List<SettingWrite> {
        val percentValue = if (option.percentOn) "1" else "0"
        return brand.percentKeys.map { key ->
            SettingWrite(SettingNamespace.SYSTEM, key, percentValue)
        } + SettingWrite(
            SettingNamespace.SECURE, KEY_ICON_BLACKLIST,
            blacklistFor(currentBlacklist, option.iconVisible)
        )
    }

    /** Claves cuyo original hay que guardar antes del primer cambio. */
    fun trackedKeys(brand: Brand): List<Pair<SettingNamespace, String>> =
        brand.percentKeys.map { SettingNamespace.SYSTEM to it } +
            (SettingNamespace.SECURE to KEY_ICON_BLACKLIST)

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
    fun appliedMessage(brand: Brand, option: Option): String {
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

    /** Mensaje cuando alguna clave no se confirmó por lectura. */
    fun rejectedMessage(brand: Brand, option: Option): String =
        "«${option.label}» no quedó confirmado: tu ${brand.label} " +
            "no aceptó o reescribió alguna clave, así que se volvió " +
            "a como estaba antes de este intento y no se da por " +
            "aplicado. Prueba el ajuste del sistema: " +
            "${brand.systemGuide}."
}
