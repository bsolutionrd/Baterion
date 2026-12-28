package com.baterion.app.domain

/**
 * «Iconos de la barra» (2.6.6, parte A): lógica pura para ocultar o
 * mostrar iconos de la barra de estado escribiendo la clave pública
 * `settings put secure icon_blacklist` (lista de slots separados por
 * comas), la misma que usa [StatusBarBattery] para el slot
 * «battery». Sin Android, testeable en JVM.
 *
 * Nombres de slot: los de AOSP (`config_statusBarIcons` de
 * frameworks/base y la lista clásica del System UI Tuner):
 * alarm_clock, nfc, bluetooth, wifi, volume, mute, airplane,
 * location, mobile, zen, hotspot, cast, vpn, rotate, headset,
 * managed_profile, data_saver, sync_active/sync_failing, ime,
 * ethernet y clock. Samsung usa además alias propios en algunos
 * modelos (p. ej. `nfc_on` para NFC y `do_not_disturb` junto a
 * `zen`); se añaden solo en Samsung y un slot que el teléfono no
 * conoce simplemente no hace nada.
 *
 * El slot «battery» NO se gestiona aquí a propósito: ya lo manda
 * [StatusBarBattery] («Batería en la barra») y dos dueños de la
 * misma clave se pisarían. Todo lo que esta lógica no gestiona
 * (battery incluido, y cualquier slot desconocido de la marca) se
 * preserva tal cual, en su orden, al escribir.
 *
 * Honestidad: que la clave quede escrita y se lea de vuelta NO
 * garantiza que el icono desaparezca. Samsung moderno en
 * particular puede ignorar `icon_blacklist` para muchos iconos
 * (su vía real es QuickStar); otras marcas también pueden
 * ignorarla o reescribirla. La confirmación visual es del usuario
 * mirando su barra, y los mensajes lo dicen así.
 */
object StatusBarIcons266 {

    const val KEY_ICON_BLACKLIST = StatusBarBattery.KEY_ICON_BLACKLIST

    /**
     * Un icono ocultable. [slots] son los nombres AOSP; [samsungSlots]
     * los alias extra que se añaden solo en Samsung. [caution] es el
     * aviso corto para la UI cuando ocultar ese icono puede dejar al
     * usuario sin una señal importante (null si no aplica).
     */
    enum class Icon(
        val label: String,
        val slots: List<String>,
        val samsungSlots: List<String> = emptyList(),
        val caution: String? = null
    ) {
        ALARMA("Alarma", listOf("alarm_clock")),
        NO_MOLESTAR(
            "No molestar", listOf("zen"), listOf("do_not_disturb"),
            "Sin este icono puedes no darte cuenta de que No " +
                "molestar sigue puesto."
        ),
        NFC("NFC", listOf("nfc"), listOf("nfc_on")),
        BLUETOOTH("Bluetooth", listOf("bluetooth")),
        WIFI("Wi-Fi", listOf("wifi")),
        DATOS_MOVILES(
            "Datos móviles / señal", listOf("mobile"),
            caution = "Sin este icono no ves la señal ni si estás " +
                "sin cobertura."
        ),
        MODO_AVION(
            "Modo avión", listOf("airplane"),
            caution = "Sin este icono puedes olvidar que el modo " +
                "avión sigue puesto."
        ),
        VOLUMEN("Volumen", listOf("volume")),
        SILENCIO("Silencio", listOf("mute")),
        UBICACION("Ubicación", listOf("location")),
        HOTSPOT("Punto de acceso", listOf("hotspot")),
        CAST("Enviar a pantalla (Cast)", listOf("cast")),
        VPN("VPN", listOf("vpn")),
        ROTACION("Rotación automática", listOf("rotate")),
        AURICULARES("Auriculares", listOf("headset")),
        PERFIL_TRABAJO("Perfil de trabajo", listOf("managed_profile")),
        AHORRO_DATOS("Ahorro de datos", listOf("data_saver")),
        SINCRONIZACION(
            "Sincronización", listOf("sync_active", "sync_failing")
        ),
        TECLADO("Teclado (IME)", listOf("ime")),
        ETHERNET("Ethernet", listOf("ethernet")),
        RELOJ("Reloj", listOf("clock"));

        /** Slots que se escriben para este icono en [brand]. */
        fun slotsFor(brand: StatusBarBattery.Brand): List<String> =
            if (brand == StatusBarBattery.Brand.SAMSUNG) {
                slots + samsungSlots
            } else {
                slots
            }

        /** Todos los slots conocidos de este icono, de cualquier marca. */
        val allSlots: List<String> get() = slots + samsungSlots

        companion object {
            fun fromName(name: String?): Icon? =
                entries.firstOrNull { it.name == name }
        }
    }

    /** Slots que gestiona esta función (todas las marcas). */
    val MANAGED_SLOTS: Set<String> =
        Icon.entries.flatMap { it.allSlots }.toSet()

    // ---- Lectura del estado actual ----

    /** Iconos de [Icon] que la lista actual ya oculta. */
    fun hiddenIcons(
        rawBlacklist: String?,
        brand: StatusBarBattery.Brand
    ): Set<Icon> {
        val present = StatusBarBattery.parseBlacklist(rawBlacklist)
            .map { it.lowercase() }.toSet()
        return Icon.entries.filter { icon ->
            // Basta con que esté cualquiera de sus slots conocidos:
            // en Samsung puede estar solo el alias (nfc_on).
            icon.allSlots.any { it in present }
        }.toSet()
    }

    /**
     * Slots presentes que esta función NO gestiona (battery, slots de
     * la marca, lo que sea): se preservan siempre al escribir.
     */
    fun unmanagedSlots(rawBlacklist: String?): List<String> =
        StatusBarBattery.parseBlacklist(rawBlacklist)
            .filterNot { it.lowercase() in MANAGED_SLOTS }

    // ---- Escritura: nueva lista preservando el resto ----

    /**
     * Nueva `icon_blacklist` ocultando exactamente [hide] de los
     * iconos gestionados y preservando todo lo demás (battery
     * incluido) en su orden original. Los slots gestionados van al
     * final, en orden del enum, con los alias de [brand]. Lista
     * vacía = null (borrar la clave: no se oculta nada).
     */
    fun blacklistFor(
        rawBlacklist: String?,
        hide: Set<Icon>,
        brand: StatusBarBattery.Brand
    ): String? {
        val preserved = unmanagedSlots(rawBlacklist)
        val managed = Icon.entries.filter { it in hide }
            .flatMap { it.slotsFor(brand) }
        return (preserved + managed).joinToString(",").ifEmpty { null }
    }

    /** Alterna un icono sobre la lista actual. Ver [blacklistFor]. */
    fun toggledBlacklist(
        rawBlacklist: String?,
        icon: Icon,
        hide: Boolean,
        brand: StatusBarBattery.Brand
    ): String? {
        val current = hiddenIcons(rawBlacklist, brand).toMutableSet()
        if (hide) current += icon else current -= icon
        return blacklistFor(rawBlacklist, current, brand)
    }

    /**
     * Escritura lista para ejecutar: una sola clave secure. Se reusa
     * [StatusBarBattery.SettingWrite] y su `shellCommand`, así que el
     * comando ya encaja en la lista blanca existente de
     * `WakelockUserService` (ver [REQUIRED_SHELL_WHITELIST]).
     */
    fun planWrite(
        rawBlacklist: String?,
        hide: Set<Icon>,
        brand: StatusBarBattery.Brand
    ): StatusBarBattery.SettingWrite = StatusBarBattery.SettingWrite(
        SettingNamespace.SECURE, KEY_ICON_BLACKLIST,
        blacklistFor(rawBlacklist, hide, brand)
    )

    /** Comando shell exacto de [planWrite], o null si no encaja. */
    fun shellCommand(
        rawBlacklist: String?,
        hide: Set<Icon>,
        brand: StatusBarBattery.Brand
    ): String? = StatusBarBattery.shellCommand(
        planWrite(rawBlacklist, hide, brand)
    )

    /**
     * Regex que debe estar en la lista blanca de
     * `WakelockUserService.runWhitelisted`. YA ESTÁ (2.6.1, para
     * «battery»): esta función no necesita ningún comando nuevo,
     * porque escribe la misma clave con el mismo formato acotado.
     */
    val REQUIRED_SHELL_WHITELIST: List<String> = listOf(
        "^settings (put|get|delete) secure icon_blacklist" +
            "( [A-Za-z0-9_,.-]+)?$"
    )

    // ---- Original: guardar antes del primer cambio y restaurar ----

    /**
     * Original guardado de la clave. [saved] false = Baterion aún no
     * ha tocado la lista en este teléfono. [raw] null con [saved]
     * true = la clave no existía (restaurar = dejar de ocultar los
     * iconos gestionados, preservando lo demás que haya ahora).
     */
    data class Original(val saved: Boolean, val raw: String?)

    /**
     * Codifica el original para guardarlo en una preferencia.
     * Formato: `v1:absent` o `v1:value:<lista cruda>`. La lista solo
     * lleva [A-Za-z0-9_,.-], así que no necesita escape; si llegara
     * algo raro se descarta al decodificar.
     */
    fun encodeOriginal(rawBlacklist: String?): String =
        if (rawBlacklist.isNullOrBlank()) {
            "v1:absent"
        } else {
            "v1:value:" + StatusBarBattery.parseBlacklist(rawBlacklist)
                .joinToString(",")
        }

    /** Decodifica [encodeOriginal]; texto raro = nada guardado. */
    fun decodeOriginal(encoded: String?): Original {
        val text = encoded?.trim().orEmpty()
        return when {
            text == "v1:absent" -> Original(saved = true, raw = null)
            text.startsWith("v1:value:") -> {
                val raw = text.removePrefix("v1:value:")
                if (raw.isBlank() ||
                    !raw.all { it.isLetterOrDigit() || it in "_,.-" }
                ) {
                    Original(saved = false, raw = null)
                } else {
                    Original(saved = true, raw = raw)
                }
            }
            else -> Original(saved = false, raw = null)
        }
    }

    /**
     * Funde el original recién capturado con el ya guardado: manda el
     * primero (el estado previo a Baterion, no un paso intermedio),
     * igual que `Extras250Logic.mergeOriginals`.
     */
    fun mergeOriginal(existingEncoded: String?, currentRaw: String?): String =
        if (decodeOriginal(existingEncoded).saved) {
            existingEncoded!!.trim()
        } else {
            encodeOriginal(currentRaw)
        }

    /**
     * Valor a escribir para restaurar el original SIN pisar lo que no
     * gestiona esta función: se reponen los iconos gestionados que
     * ocultaba el original y se preserva el resto de la lista actual
     * (p. ej. si «Batería en la barra» cambió «battery» después, ese
     * cambio se respeta). Null = borrar la clave.
     */
    fun restoreValue(
        originalEncoded: String?,
        currentRaw: String?,
        brand: StatusBarBattery.Brand
    ): String? {
        val original = decodeOriginal(originalEncoded)
        if (!original.saved) return currentRaw
        val originallyHidden = hiddenIcons(original.raw, brand)
        return blacklistFor(currentRaw, originallyHidden, brand)
    }

    // ---- Verificación por lectura de vuelta ----

    data class Verification(
        /** La lista leída oculta exactamente lo pedido (gestionado). */
        val confirmed: Boolean,
        /** Pedidos que la lectura sí oculta. */
        val hiddenConfirmed: Set<Icon>,
        /** Pedidos que la lectura NO oculta (marca lo reescribió). */
        val missing: Set<Icon>,
        /** Gestionados ocultos sin haberlos pedido. */
        val extraHidden: Set<Icon>
    )

    /**
     * Compara lo pedido ([hide]) con la lista leída de vuelta. Solo
     * juzga los iconos gestionados: lo demás (battery, slots de la
     * marca) no es asunto de esta función. Que [confirmed] sea true
     * confirma la CLAVE, no que la barra haya cambiado: la marca
     * puede ignorarla al dibujar.
     */
    fun verify(
        hide: Set<Icon>,
        readBackRaw: String?,
        brand: StatusBarBattery.Brand
    ): Verification {
        val actual = hiddenIcons(readBackRaw, brand)
        return Verification(
            confirmed = actual == hide,
            hiddenConfirmed = hide intersect actual,
            missing = hide - actual,
            extraHidden = actual - hide
        )
    }

    // ---- Selección del usuario (para Prefs) ----

    /** Codifica la selección para Prefs: nombres del enum por comas. */
    fun encodeSelection(hide: Set<Icon>): String =
        Icon.entries.filter { it in hide }.joinToString(",") { it.name }

    /** Decodifica [encodeSelection]; nombres desconocidos se ignoran. */
    fun decodeSelection(encoded: String?): Set<Icon> =
        encoded.orEmpty().split(',')
            .mapNotNull { Icon.fromName(it.trim()) }
            .toSet()

    // ---- Textos honestos ----

    /** Nota de marca para la tarjeta; null si no hay una específica. */
    fun brandNote(brand: StatusBarBattery.Brand): String? = when (brand) {
        StatusBarBattery.Brand.SAMSUNG ->
            "En Samsung esta lista puede ser ignorada para muchos " +
                "iconos: One UI manda sobre su barra. Si un icono no " +
                "desaparece, la vía que sí funciona es " +
                StatusBarBattery.QUICKSTAR_GUIDE +
                " (en QuickStar se eligen los iconos a mostrar). " +
                "Baterion escribe la clave y la confirma por " +
                "lectura, pero no puede obligar a One UI a obedecerla."
        StatusBarBattery.Brand.XIAOMI ->
            "En HyperOS manda su propio menú de barra de estado: " +
                "Baterion intenta la clave pública de Android, pero " +
                "si un icono no desaparece, es HyperOS ignorándola."
        StatusBarBattery.Brand.GENERICO ->
            "Marca sin vía específica conocida: se intenta la " +
                "clave pública de Android y tu fabricante puede " +
                "ignorarla."
        else -> null
    }

    /** Guía sin Shizuku ni permiso de ajustes seguros. */
    fun guideText(brand: StatusBarBattery.Brand): String =
        "Sin Shizuku activo y autorizado (o el permiso de ajustes " +
            "seguros ya concedido) Baterion no puede escribir esta " +
            "clave del sistema, y no finge que lo hizo. Activa " +
            "Shizuku y autoriza a Baterion." +
            (brandNote(brand)?.let { " $it" } ?: "")

    /**
     * Mensaje tras escribir y confirmar la clave por lectura. Nunca
     * «aplicado» a secas: la confirmación visual es del usuario.
     */
    fun appliedMessage(
        brand: StatusBarBattery.Brand,
        hide: Set<Icon>
    ): String {
        val what = if (hide.isEmpty()) {
            "Todos los iconos gestionados vuelven a mostrarse"
        } else {
            "Ocultos en la clave: " +
                Icon.entries.filter { it in hide }
                    .joinToString(", ") { it.label }
        }
        val base = "$what, confirmado por lectura. Mira tu barra " +
            "de estado: la confirmación visual es tuya, porque tu " +
            "${brand.label} puede ignorar la clave aunque quede " +
            "guardada."
        val note = brandNote(brand)
        return if (note == null) base else "$base $note"
    }

    /** Mensaje cuando la lectura de vuelta no confirma lo pedido. */
    fun rejectedMessage(
        brand: StatusBarBattery.Brand,
        verification: Verification
    ): String {
        val missing = Icon.entries.filter { it in verification.missing }
            .joinToString(", ") { it.label }
        val detail = if (missing.isNotEmpty()) {
            "Tu ${brand.label} no aceptó o reescribió la clave " +
                "(siguen visibles en la lista: $missing)"
        } else {
            "Tu ${brand.label} reescribió la clave con iconos que " +
                "no pediste ocultar"
        }
        return "$detail, así que se dejó la lista como estaba antes " +
            "de este intento y no se da por aplicado." +
            (brandNote(brand)?.let { " $it" } ?: "")
    }

    /** Mensaje tras restaurar el original y confirmarlo por lectura. */
    fun restoredMessage(brand: StatusBarBattery.Brand): String =
        "Iconos restaurados a como estaban antes de Baterion y " +
            "confirmados por lectura. Mira tu barra de estado para " +
            "la confirmación visual: tu ${brand.label} puede tardar " +
            "un momento en redibujarla o ignorar la clave."
}
