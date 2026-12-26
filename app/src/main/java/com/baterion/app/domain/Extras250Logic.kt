package com.baterion.app.domain

import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Lógica pura del bloque C de Baterion 2.5.0: información de batería del
 * sistema, extras (animaciones, actividades redimensionables, brillo
 * extra, velocidad de red, resolución) y soporte del interruptor
 * maestro (registro de valores originales para restaurar todo).
 *
 * Sin Android: solo texto y números, para probarla en tests JVM. La
 * parte que toca el teléfono vive en `data/Extras250.kt`.
 *
 * Regla de la casa: nada se inventa. Lo que el sistema no expone va en
 * null y la UI lo dice; ningún parseo rellena un campo con una
 * suposición (p. ej. una fecha de fabricación no se deduce de la fecha
 * de compra ni los ciclos reales de los ciclos contados por la app).
 */

// ---------------------------------------------------------------------
// Registro de valores originales (soporte del interruptor maestro)
// ---------------------------------------------------------------------

/** Dónde vive un valor original que Baterion puede haber cambiado. */
enum class OriginalTarget(val id: String) {
    GLOBAL("global"),
    SYSTEM("system"),
    SECURE("secure"),
    WM_SIZE("wm_size"),
    WM_DENSITY("wm_density");

    companion object {
        fun fromId(id: String): OriginalTarget? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Valor que tenía una clave ANTES de que Baterion la tocara por primera
 * vez. [value] en null significa «la clave no existía» (o no había
 * override de `wm`): restaurar es borrar la clave / `wm … reset`, no
 * escribir un valor inventado.
 */
data class OriginalValue(
    val target: OriginalTarget,
    val key: String,
    val value: String?
) {
    val id: String get() = "${target.id}:$key"
}

/** Acción de restauración derivada de un [OriginalValue]. */
data class RestoreAction(
    val target: OriginalTarget,
    val key: String,
    /** Valor a escribir; null = borrar la clave / reset del override. */
    val value: String?
) {
    val id: String get() = "${target.id}:$key"
}

/** Espacio de ajustes de Android (`settings put <espacio> …`). */
enum class SettingNamespace(val shellName: String, val target: OriginalTarget) {
    GLOBAL("global", OriginalTarget.GLOBAL),
    SYSTEM("system", OriginalTarget.SYSTEM),
    SECURE("secure", OriginalTarget.SECURE)
}

object Extras250Logic {

    // ---- Registro de originales: fusión, codificación y plan ----

    /**
     * Funde originales recién capturados con los ya guardados. Manda el
     * primero que se capturó: si Baterion ya cambió una clave antes, su
     * «original» sigue siendo el valor previo a Baterion, no el valor
     * intermedio que puso Baterion. Así el interruptor maestro restaura
     * el estado de fábrica/usuario, no un paso intermedio.
     */
    fun mergeOriginals(
        existing: List<OriginalValue>,
        captured: List<OriginalValue>
    ): List<OriginalValue> {
        val result = existing.toMutableList()
        val known = existing.map { it.id }.toMutableSet()
        for (item in captured) {
            if (item.key.isBlank()) continue
            if (known.add(item.id)) result += item
        }
        return result
    }

    /**
     * Codifica el registro para guardarlo en una sola preferencia.
     * Formato por línea: `target \t key \t existe(0/1) \t valor`.
     * El valor va escapado (\\, \t, \n, \r) para que ningún valor raro
     * rompa el formato.
     */
    fun encodeOriginals(originals: List<OriginalValue>): String =
        originals.joinToString("\n") { item ->
            listOf(
                item.target.id,
                item.key,
                if (item.value == null) "0" else "1",
                escape(item.value ?: "")
            ).joinToString("\t")
        }

    /** Decodifica [encodeOriginals]; las líneas dañadas se descartan. */
    fun decodeOriginals(encoded: String?): List<OriginalValue> {
        if (encoded.isNullOrBlank()) return emptyList()
        val result = mutableListOf<OriginalValue>()
        val seen = mutableSetOf<String>()
        for (line in encoded.lines()) {
            if (line.isBlank()) continue
            val parts = line.split("\t")
            if (parts.size != 4) continue
            val target = OriginalTarget.fromId(parts[0]) ?: continue
            val key = parts[1].trim()
            if (key.isEmpty()) continue
            val value = when (parts[2]) {
                "0" -> null
                "1" -> unescape(parts[3])
                else -> continue
            }
            val item = OriginalValue(target, key, value)
            if (seen.add(item.id)) result += item
        }
        return result
    }

    private fun escape(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("\t", "\\t")
        .replace("\n", "\\n")
        .replace("\r", "\\r")

    private fun unescape(raw: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    't' -> { out.append('\t'); i += 2 }
                    'n' -> { out.append('\n'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    '\\' -> { out.append('\\'); i += 2 }
                    else -> { out.append(c); i++ }
                }
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }

    /**
     * Plan de restauración de todo el registro, en orden seguro:
     * primero densidad y tamaño de pantalla (volver a la resolución de
     * serie antes de tocar ajustes), después los ajustes en orden
     * inverso al de captura. Determinista para poder probarlo.
     */
    fun restorePlan(originals: List<OriginalValue>): List<RestoreAction> {
        val priority = mapOf(
            OriginalTarget.WM_DENSITY to 0,
            OriginalTarget.WM_SIZE to 1,
            OriginalTarget.SECURE to 2,
            OriginalTarget.SYSTEM to 3,
            OriginalTarget.GLOBAL to 4
        )
        return originals
            .withIndex()
            .sortedWith(
                compareBy<IndexedValue<OriginalValue>> { priority[it.value.target] ?: 9 }
                    .thenByDescending { it.index }
            )
            .map { RestoreAction(it.value.target, it.value.key, it.value.value) }
    }

    /**
     * Valor por defecto conocido de una clave, solo para cuando el
     * original era «la clave no existía» y el sistema no deja borrarla:
     * escribir el defecto equivale a no haberla tocado, pero la capa de
     * datos debe decir que restauró con el defecto, no que borró.
     * Clave desconocida = null (no se inventa un defecto).
     */
    fun defaultSettingValue(namespace: SettingNamespace, key: String): String? =
        when {
            namespace == SettingNamespace.GLOBAL &&
                key in AnimationKind.entries.map { it.key } -> "1.0"
            namespace == SettingNamespace.GLOBAL &&
                key == FORCE_RESIZABLE_KEY -> "0"
            key == EXTRA_BRIGHTNESS_KEY -> "0"
            else -> null
        }

    /**
     * ¿El valor leído de vuelta confirma el escrito? Numérico con
     * tolerancia (las escalas vuelven como «0.5», «0.50» o «5.0E-1»
     * según el teléfono); si no es número, igualdad de texto.
     */
    fun settingValuesEqual(expected: String, readBack: String?): Boolean {
        if (readBack == null) return false
        val a = expected.trim()
        val b = readBack.trim()
        if (a == b) return true
        val da = a.toDoubleOrNull()
        val db = b.toDoubleOrNull()
        return da != null && db != null && abs(da - db) < 0.001
    }

    // ---- Comandos shell (lista blanca cerrada) ----

    private val KEY_REGEX = Regex("^[a-z0-9_]+$")
    private val VALUE_REGEX = Regex("^[A-Za-z0-9._-]+$")

    /**
     * Comando `settings` para una clave conocida. Devuelve null si la
     * clave o el valor no tienen forma segura: estos comandos acaban en
     * un shell con identidad privilegiada y nunca deben llevar texto
     * libre del usuario.
     */
    fun settingsPutCommand(
        namespace: SettingNamespace, key: String, value: String
    ): String? {
        if (!KEY_REGEX.matches(key) || !VALUE_REGEX.matches(value)) return null
        return "settings put ${namespace.shellName} $key $value"
    }

    fun settingsGetCommand(namespace: SettingNamespace, key: String): String? {
        if (!KEY_REGEX.matches(key)) return null
        return "settings get ${namespace.shellName} $key"
    }

    fun settingsDeleteCommand(namespace: SettingNamespace, key: String): String? {
        if (!KEY_REGEX.matches(key)) return null
        return "settings delete ${namespace.shellName} $key"
    }

    /**
     * Regex que el integrador debe AÑADIR a la lista blanca de
     * `WakelockUserService.runWhitelisted` (data/Wakelocks.kt) para que
     * dumpsys battery, los nodos sysfs, `wm` y los `settings` de este
     * bloque funcionen vía Shizuku. Sin eso, la capa de datos lo dice
     * tal cual («no permitido») y solo funcionan las vías directas
     * (Settings con WRITE_SECURE_SETTINGS, sysfs legible, BatteryManager).
     * También hay que subir la `version(...)` del UserService para que
     * Shizuku no reutilice el proceso viejo.
     */
    val REQUIRED_SHELL_WHITELIST: List<String> = listOf(
        "^dumpsys battery$",
        "^cat /sys/class/power_supply/battery/" +
            "(charge_full_design|charge_full|cycle_count|technology|health|" +
            "fg_asoc|batt_asoc|fg_fullcapnom|manufacture_date|production_date|" +
            "first_use_date)$",
        "^wm size( [0-9]{3,4}x[0-9]{3,4}| reset)?$",
        "^wm density( [0-9]{2,3}| reset)?$",
        "^settings (put|get|delete) (global|system|secure) " +
            "(animator_duration_scale|window_animation_scale|" +
            "transition_animation_scale|force_resizable_activities|" +
            "extra_brightness)( [0-9]+(\\.[0-9]+)?)?$"
    )

    // ---- 10. Información de batería del sistema ----

    /**
     * Parseo de `dumpsys battery` (salida de shell vía Shizuku). Solo
     * se aceptan campos etiquetados sin ambigüedad; el resto de la
     * salida se ignora. Lo no presente queda en null.
     */
    fun parseDumpsysBattery(text: String?): BatterySystemInfo {
        if (text.isNullOrBlank()) return BatterySystemInfo()
        val pairs = mutableListOf<Pair<String, String>>()
        for (line in text.lines()) {
            val trimmed = line.trim()
            val sep = trimmed.indexOfFirst { it == ':' || it == '=' }
            if (sep <= 0) continue
            val key = trimmed.substring(0, sep).trim()
            val value = trimmed.substring(sep + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) pairs += key to value
        }
        return parseBatteryKeyValues(pairs)
    }

    /**
     * Parseo de nodos sysfs de `/sys/class/power_supply/<batería>/`
     * (nombre de nodo → contenido). Mismo criterio que dumpsys: nodo
     * desconocido o valor imposible = campo en null.
     */
    fun parseSysfsBattery(nodes: Map<String, String>): BatterySystemInfo =
        parseBatteryKeyValues(nodes.entries.map { it.key to it.value })

    private fun normalizeKey(key: String): String =
        key.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun parseBatteryKeyValues(
        pairs: List<Pair<String, String>>
    ): BatterySystemInfo {
        var technology: String? = null
        var nominalMah: Int? = null
        var typicalMah: Int? = null
        var fullMah: Int? = null
        var healthPercent: Int? = null
        var healthLabel: String? = null
        var cycleCount: Int? = null
        var manufactureRaw: String? = null
        var calibrationRaw: String? = null
        var firstUseRaw: String? = null

        for ((rawKey, rawValue) in pairs) {
            val key = normalizeKey(rawKey)
            val value = rawValue.trim().trim('"', '\'')
            if (value.isEmpty() || value.equals("null", true) ||
                value.equals("unknown", true) || value.equals("n/a", true)
            ) continue
            when (key) {
                "technology", "batterytechnology" -> {
                    if (technology == null && value.length in 2..40 &&
                        value.any { it.isLetter() }
                    ) technology = value
                }
                "cyclecount", "batterycyclecount", "mcyclecount",
                "chargecycles", "batterycycles", "battcycle" -> {
                    val n = Regex("-?[0-9]+").find(value)?.value?.toIntOrNull()
                    if (cycleCount == null && n != null && n in 0..10000) {
                        cycleCount = n
                    }
                }
                "nominalcapacitymah", "nominalcapacity", "designcapacitymah",
                "designcapacity", "chargefulldesign", "ratedcapacitymah",
                "ratedcapacity" -> {
                    if (nominalMah == null) nominalMah = parseCapacityMah(value)
                }
                "typicalcapacitymah", "typicalcapacity" -> {
                    if (typicalMah == null) typicalMah = parseCapacityMah(value)
                }
                "fullcapacitymah", "chargefull", "fgfullcapnom",
                "fullcapnom", "batterycapacityfull" -> {
                    if (fullMah == null) fullMah = parseCapacityMah(value)
                }
                "asoc", "fgasoc", "battasoc", "stateofhealth", "soh",
                "healthpercent", "batteryhealthpercent", "healthasoc" -> {
                    val n = parsePercent(value)
                    if (healthPercent == null && n != null) healthPercent = n
                }
                "health", "batteryhealth" -> {
                    // dumpsys da el código de BatteryManager (1-7); sysfs
                    // da texto («Good»); algún fabricante da el % (>7).
                    val n = Regex("-?[0-9]+").find(value)?.value?.toIntOrNull()
                    when {
                        healthLabel == null && value.any { it.isLetter() } &&
                            value.length in 2..30 -> healthLabel = value
                        n != null && n in 1..7 && healthLabel == null ->
                            healthLabel = healthCodeLabel(n)
                        n != null && n in 8..100 && healthPercent == null ->
                            healthPercent = n
                    }
                }
                "manufacturedate", "manufacturingdate", "productiondate",
                "dateofmanufacture", "batterymanufacturedate" -> {
                    if (manufactureRaw == null) {
                        manufactureRaw = value.takeIf { looksLikeDate(it) }
                    }
                }
                "calibrationdate", "lastcalibrationdate", "calibratedate" -> {
                    if (calibrationRaw == null) {
                        calibrationRaw = value.takeIf { looksLikeDate(it) }
                    }
                }
                "firstusedate", "firstuse", "dateoffirstuse" -> {
                    if (firstUseRaw == null) {
                        firstUseRaw = value.takeIf { looksLikeDate(it) }
                    }
                }
                // Todo lo demás (level, voltage, capacity %, …) no es
                // ninguno de los campos de este bloque: se ignora.
            }
        }

        return BatterySystemInfo(
            technology = technology,
            nominalMah = nominalMah,
            typicalMah = typicalMah,
            fullMah = fullMah,
            healthSettingsPercent = healthPercent,
            healthLabel = healthLabel,
            cycleCount = cycleCount,
            manufactureDateRaw = manufactureRaw,
            manufactureEpochMs = manufactureRaw?.let { parseBatteryDate(it) },
            calibrationDateRaw = calibrationRaw,
            calibrationEpochMs = calibrationRaw?.let { parseBatteryDate(it) },
            firstUseDateRaw = firstUseRaw,
            firstUseEpochMs = firstUseRaw?.let { parseBatteryDate(it) }
        )
    }

    private fun healthCodeLabel(code: Int): String? = when (code) {
        2 -> "Buena"
        3 -> "Sobrecalentada"
        4 -> "Muerta"
        5 -> "Sobrevoltaje"
        6 -> "Fallo sin especificar"
        7 -> "Fría"
        else -> null // 1 = desconocida: no se afirma nada
    }

    /**
     * Capacidad en mAh desde texto del sistema: «4900», «4900 mAh»,
     * «4900000» (µAh de sysfs) o «4.9 Ah». Fuera de 500–20000 mAh se
     * descarta por imposible en un teléfono.
     */
    fun parseCapacityMah(raw: String): Int? {
        val number = Regex("-?[0-9]+(?:[.,][0-9]+)?").find(raw)?.value
            ?.replace(',', '.')?.toDoubleOrNull() ?: return null
        val lower = raw.lowercase(Locale.ROOT)
        val mah = when {
            lower.contains("uah") || lower.contains("µah") -> number / 1000.0
            lower.contains("ah") && number < 50.0 -> number * 1000.0
            number > 30000.0 -> number / 1000.0 // sysfs sin unidad: µAh
            else -> number
        }
        val rounded = mah.roundToInt()
        return rounded.takeIf { it in 500..20000 }
    }

    private fun parsePercent(raw: String): Int? {
        val n = Regex("-?[0-9]+(?:[.,][0-9]+)?").find(raw)?.value
            ?.replace(',', '.')?.toDoubleOrNull() ?: return null
        return n.roundToInt().takeIf { it in 1..100 }
    }

    private fun looksLikeDate(raw: String): Boolean {
        val v = raw.trim()
        if (v == "0" || v.length < 6) return false
        // Fecha con separadores, yyyyMMdd o epoch (s/ms).
        return v.any { it.isDigit() } &&
            (v.contains('-') || v.contains('/') || v.all { it.isDigit() })
    }

    /**
     * Fecha de batería a epoch ms (UTC, medianoche si solo hay día).
     * Acepta epoch en s/ms, `yyyy-MM-dd`, `yyyy/MM/dd`, `dd/MM/yyyy`,
     * `dd-MM-yyyy` y `yyyyMMdd`. Año fuera de 2010–2100 o fecha
     * imposible = null (el texto crudo se conserva aparte).
     */
    fun parseBatteryDate(raw: String): Long? {
        val v = raw.trim().trim('"', '\'')
        if (v.isEmpty() || v == "0") return null
        if (v.all { it.isDigit() }) {
            return when (v.length) {
                8 -> dateToEpochMs(
                    v.substring(0, 4).toIntOrNull(),
                    v.substring(4, 6).toIntOrNull(),
                    v.substring(6, 8).toIntOrNull()
                )
                10 -> v.toLongOrNull()?.times(1000L)?.takeIf { validEpoch(it) }
                13 -> v.toLongOrNull()?.takeIf { validEpoch(it) }
                else -> null
            }
        }
        val parts = v.split('-', '/').map { it.trim() }
        if (parts.size != 3) return null
        val nums = parts.map { it.toIntOrNull() ?: return null }
        return if (parts[0].length == 4) {
            dateToEpochMs(nums[0], nums[1], nums[2])
        } else {
            dateToEpochMs(nums[2], nums[1], nums[0])
        }
    }

    private fun validEpoch(epochMs: Long): Boolean {
        val year = LocalDate.ofEpochDay(epochMs / 86_400_000L).year
        return year in 2010..2100
    }

    private fun dateToEpochMs(year: Int?, month: Int?, day: Int?): Long? {
        if (year == null || month == null || day == null) return null
        if (year !in 2010..2100) return null
        return try {
            LocalDate.of(year, month, day)
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Funde fuentes por prioridad (la primera que expone cada campo
     * manda) y anota de dónde salió cada campo en
     * [BatterySystemInfo.sources], para que la UI pueda decir «ciclos:
     * dumpsys» frente a «ciclos: el sistema no los expone».
     */
    fun mergeBatteryInfo(
        entries: List<Pair<String, BatterySystemInfo>>
    ): BatterySystemInfo {
        fun <T> pick(
            field: String,
            selector: (BatterySystemInfo) -> T?
        ): Pair<T?, String?> {
            for ((label, info) in entries) {
                val value = selector(info)
                if (value != null) return value to (info.sources[field] ?: label)
            }
            return null to null
        }
        val technology = pick("technology") { it.technology }
        val nominal = pick("nominalMah") { it.nominalMah }
        val typical = pick("typicalMah") { it.typicalMah }
        val full = pick("fullMah") { it.fullMah }
        val healthPct = pick("healthSettingsPercent") { it.healthSettingsPercent }
        val healthLabel = pick("healthLabel") { it.healthLabel }
        val cycles = pick("cycleCount") { it.cycleCount }
        val manufactureRaw = pick("manufactureDate") { it.manufactureDateRaw }
        val manufactureMs = pick("manufactureDate") { it.manufactureEpochMs }
        val calibrationRaw = pick("calibrationDate") { it.calibrationDateRaw }
        val calibrationMs = pick("calibrationDate") { it.calibrationEpochMs }
        val firstUseRaw = pick("firstUseDate") { it.firstUseDateRaw }
        val firstUseMs = pick("firstUseDate") { it.firstUseEpochMs }

        val sources = mutableMapOf<String, String>()
        fun note(field: String, source: String?) {
            if (source != null && field !in sources) sources[field] = source
        }
        note("technology", technology.second)
        note("nominalMah", nominal.second)
        note("typicalMah", typical.second)
        note("fullMah", full.second)
        note("healthSettingsPercent", healthPct.second)
        note("healthLabel", healthLabel.second)
        note("cycleCount", cycles.second)
        note("manufactureDate", manufactureRaw.second ?: manufactureMs.second)
        note("calibrationDate", calibrationRaw.second ?: calibrationMs.second)
        note("firstUseDate", firstUseRaw.second ?: firstUseMs.second)

        return BatterySystemInfo(
            technology = technology.first,
            nominalMah = nominal.first,
            typicalMah = typical.first,
            fullMah = full.first,
            healthSettingsPercent = healthPct.first,
            healthLabel = healthLabel.first,
            cycleCount = cycles.first,
            manufactureDateRaw = manufactureRaw.first,
            manufactureEpochMs = manufactureMs.first,
            calibrationDateRaw = calibrationRaw.first,
            calibrationEpochMs = calibrationMs.first,
            firstUseDateRaw = firstUseRaw.first,
            firstUseEpochMs = firstUseMs.first,
            sources = sources
        )
    }

    // ---- 11a. Escalas de animación ----

    /** Rango que Baterion deja aplicar: 0% (sin animación) a 200%. */
    const val ANIMATION_PERCENT_MIN = 0
    const val ANIMATION_PERCENT_MAX = 200

    fun isValidAnimationPercent(percent: Int): Boolean =
        percent in ANIMATION_PERCENT_MIN..ANIMATION_PERCENT_MAX

    /** 50% → «0.5», 100% → «1.0», 0% → «0.0», 125% → «1.25». */
    fun animationPercentToScaleString(percent: Int): String? {
        if (!isValidAnimationPercent(percent)) return null
        val raw = String.format(Locale.US, "%.2f", percent / 100.0)
        return raw.trimEnd('0').let { if (it.endsWith('.')) it + "0" else it }
    }

    /**
     * Escala leída del sistema → %. Al leer se acepta hasta 1000%
     * (opciones de desarrollador llega a 10x); fuera de eso, null.
     */
    fun animationScaleToPercent(raw: String?): Int? {
        val scale = raw?.trim()?.toDoubleOrNull() ?: return null
        if (scale.isNaN() || scale < 0.0 || scale > 10.0) return null
        return (scale * 100.0).roundToInt()
    }

    // ---- 11b. Actividades redimensionables / brillo extra ----

    /** Clave AOSP de «forzar actividades redimensionables» (global). */
    const val FORCE_RESIZABLE_KEY = "force_resizable_activities"

    /** Clave de brillo extra; el espacio varía según fabricante/versión. */
    const val EXTRA_BRIGHTNESS_KEY = "extra_brightness"

    /**
     * Candidatos a probar para el brillo extra, en orden. Solo se
     * considera soportado si la clave YA existe en el teléfono: escribir
     * una clave inventada la crea en el proveedor de ajustes y la
     * lectura de vuelta «confirmaría» un ajuste que el sistema ignora.
     * Esa falsa confirmación es justo lo que hay que evitar.
     */
    val EXTRA_BRIGHTNESS_CANDIDATES: List<ExtraBrightnessCandidate> = listOf(
        ExtraBrightnessCandidate(SettingNamespace.SYSTEM, EXTRA_BRIGHTNESS_KEY),
        ExtraBrightnessCandidate(SettingNamespace.SECURE, EXTRA_BRIGHTNESS_KEY),
        ExtraBrightnessCandidate(SettingNamespace.GLOBAL, EXTRA_BRIGHTNESS_KEY)
    )

    // ---- 11c. Velocidad de red real (TrafficStats) ----

    /**
     * Velocidad entre dos muestras de contadores acumulados. Null si
     * el intervalo no sirve (<100 ms o >2 min: ya no es «actual»), si
     * el contador no está soportado (-1) o si bajó (reinicio del
     * contador: no se finge una velocidad negativa ni cero).
     */
    fun networkSpeed(previous: TrafficSample, current: TrafficSample): NetworkSpeed? {
        val dtMs = current.timeMs - previous.timeMs
        if (dtMs < 100L || dtMs > 120_000L) return null
        if (previous.rxBytes < 0L || previous.txBytes < 0L ||
            current.rxBytes < 0L || current.txBytes < 0L
        ) return null
        val rxDelta = current.rxBytes - previous.rxBytes
        val txDelta = current.txBytes - previous.txBytes
        if (rxDelta < 0L || txDelta < 0L) return null
        val seconds = dtMs / 1000.0
        return NetworkSpeed(
            rxBytesPerSec = rxDelta / seconds,
            txBytesPerSec = txDelta / seconds,
            intervalMs = dtMs
        )
    }

    /**
     * Suavizado exponencial para la notificación (que no salte cada
     * segundo). [alpha] es el peso de la muestra nueva, 0–1.
     */
    fun smoothNetworkSpeed(
        previous: NetworkSpeed?,
        current: NetworkSpeed,
        alpha: Double = 0.35
    ): NetworkSpeed {
        if (previous == null) return current
        val a = alpha.coerceIn(0.0, 1.0)
        return NetworkSpeed(
            rxBytesPerSec = previous.rxBytesPerSec * (1.0 - a) +
                current.rxBytesPerSec * a,
            txBytesPerSec = previous.txBytesPerSec * (1.0 - a) +
                current.txBytesPerSec * a,
            intervalMs = current.intervalMs
        )
    }

    /** «0 B/s», «12,3 KB/s», «1,2 MB/s» (decimal, como las redes). */
    fun formatBytesPerSec(bytesPerSec: Double): String {
        if (bytesPerSec.isNaN() || bytesPerSec < 0.0) return "—"
        val units = listOf("B/s", "KB/s", "MB/s", "GB/s")
        var value = bytesPerSec
        var unit = 0
        while (value >= 1000.0 && unit < units.lastIndex) {
            value /= 1000.0
            unit++
        }
        val text = if (unit == 0 || value >= 100.0) {
            value.roundToLong().toString()
        } else {
            String.format(Locale("es"), "%.1f", value).removeSuffix(",0")
        }
        return "$text ${units[unit]}"
    }

    /** Texto listo para la notificación: «↓ 1,2 MB/s · ↑ 34 KB/s». */
    fun networkNotificationText(speed: NetworkSpeed): String =
        "↓ ${formatBytesPerSec(speed.rxBytesPerSec)} · " +
            "↑ ${formatBytesPerSec(speed.txBytesPerSec)}"

    // ---- 11d. Resolución QHD+ / FHD+ / HD+ ----

    fun isValidDisplaySize(size: DisplaySize): Boolean =
        size.width in 480..4000 && size.height in 480..5000

    /**
     * Tamaño del preset para la pantalla nativa dada, conservando la
     * proporción (S25+: 1440×3120 → FHD+ 1080×2340 → HD+ 720×1560).
     * Null si el preset supera el ancho nativo: no se escala por
     * encima del panel.
     */
    fun resolutionPresetSize(
        native: DisplaySize,
        preset: ResolutionPreset
    ): DisplaySize? {
        if (!isValidDisplaySize(native)) return null
        if (preset.targetWidth > native.width) return null
        val rawHeight = (native.height.toDouble() * preset.targetWidth /
            native.width).roundToInt()
        val height = if (rawHeight % 2 == 0) rawHeight else rawHeight + 1
        val size = DisplaySize(preset.targetWidth, height)
        return size.takeIf { isValidDisplaySize(it) }
    }

    /** Densidad proporcional al preset; null si sale de rango seguro. */
    fun resolutionPresetDensity(
        native: DisplaySize,
        nativeDensityDpi: Int,
        target: DisplaySize
    ): Int? {
        if (!isValidDisplaySize(native) || !isValidDisplaySize(target)) return null
        if (nativeDensityDpi !in 120..800) return null
        val density = (nativeDensityDpi.toDouble() * target.width /
            native.width).roundToInt()
        return density.takeIf { it in 120..700 }
    }

    /** Preset al que corresponde el tamaño efectivo, o null si es otro. */
    fun classifyResolution(
        native: DisplaySize,
        effective: DisplaySize
    ): ResolutionPreset? = ResolutionPreset.entries.firstOrNull { preset ->
        resolutionPresetSize(native, preset) == effective
    }

    /** Parseo de la salida de `wm size`. */
    fun parseWmSize(output: String?): WmSizeState {
        if (output.isNullOrBlank()) return WmSizeState(null, null)
        var physical: DisplaySize? = null
        var overrideSize: DisplaySize? = null
        val regex = Regex("(Physical|Override) size:\\s*([0-9]+)x([0-9]+)")
        for (match in regex.findAll(output)) {
            val size = DisplaySize(
                match.groupValues[2].toIntOrNull() ?: continue,
                match.groupValues[3].toIntOrNull() ?: continue
            )
            if (!isValidDisplaySize(size)) continue
            if (match.groupValues[1] == "Physical") physical = size
            else overrideSize = size
        }
        return WmSizeState(physical, overrideSize)
    }

    /** Parseo de la salida de `wm density`. */
    fun parseWmDensity(output: String?): WmDensityState {
        if (output.isNullOrBlank()) return WmDensityState(null, null)
        var physical: Int? = null
        var overrideDensity: Int? = null
        val regex = Regex("(Physical|Override) density:\\s*([0-9]+)")
        for (match in regex.findAll(output)) {
            val density = match.groupValues[2].toIntOrNull() ?: continue
            if (density !in 120..800) continue
            if (match.groupValues[1] == "Physical") physical = density
            else overrideDensity = density
        }
        return WmDensityState(physical, overrideDensity)
    }

    fun wmSizeCommand(size: DisplaySize): String? =
        if (isValidDisplaySize(size)) "wm size ${size.width}x${size.height}"
        else null

    fun wmDensityCommand(densityDpi: Int): String? =
        if (densityDpi in 120..700) "wm density $densityDpi" else null

    const val WM_SIZE_RESET_COMMAND = "wm size reset"
    const val WM_DENSITY_RESET_COMMAND = "wm density reset"
    const val WM_SIZE_GET_COMMAND = "wm size"
    const val WM_DENSITY_GET_COMMAND = "wm density"
    const val DUMPSYS_BATTERY_COMMAND = "dumpsys battery"
}

/**
 * Información de batería que expone el sistema. Cada campo en null =
 * este teléfono no lo expone por ninguna vía probada; nunca es una
 * estimación. [sources] dice de dónde salió cada campo presente.
 */
data class BatterySystemInfo(
    /** Tecnología tal como la declara el sistema (p. ej. «Li-ion»). */
    val technology: String? = null,
    /** Capacidad nominal/de diseño etiquetada como tal (mAh). */
    val nominalMah: Int? = null,
    /** Capacidad típica etiquetada como tal (mAh). */
    val typicalMah: Int? = null,
    /** Capacidad plena actual que declara el sistema (mAh). */
    val fullMah: Int? = null,
    /**
     * Salud % tipo Ajustes (ASoC del sistema o valor que el usuario
     * copió de Ajustes; [sources] distingue ambos casos).
     */
    val healthSettingsPercent: Int? = null,
    /** Salud cualitativa («Buena», «Good»…) si el sistema la da. */
    val healthLabel: String? = null,
    /** Ciclos reales del contador del sistema, no los de la app. */
    val cycleCount: Int? = null,
    val manufactureDateRaw: String? = null,
    val manufactureEpochMs: Long? = null,
    val calibrationDateRaw: String? = null,
    val calibrationEpochMs: Long? = null,
    val firstUseDateRaw: String? = null,
    val firstUseEpochMs: Long? = null,
    val sources: Map<String, String> = emptyMap()
) {
    /** true si no se pudo leer ningún campo: la UI lo dice tal cual. */
    val isEmpty: Boolean get() =
        technology == null && nominalMah == null && typicalMah == null &&
            fullMah == null && healthSettingsPercent == null &&
            healthLabel == null && cycleCount == null &&
            manufactureDateRaw == null && calibrationDateRaw == null &&
            firstUseDateRaw == null
}

/** Las tres escalas de animación de Android (ajustes globales). */
enum class AnimationKind(val key: String, val label: String) {
    ANIMATOR("animator_duration_scale", "Animador"),
    WINDOW("window_animation_scale", "Ventana"),
    TRANSITION("transition_animation_scale", "Transición")
}

data class ExtraBrightnessCandidate(
    val namespace: SettingNamespace,
    val key: String
)

/** Muestra de contadores acumulados de red (TrafficStats). */
data class TrafficSample(
    val timeMs: Long,
    val rxBytes: Long,
    val txBytes: Long
)

/** Velocidad real entre dos muestras; no es una estimación. */
data class NetworkSpeed(
    val rxBytesPerSec: Double,
    val txBytesPerSec: Double,
    val intervalMs: Long
) {
    val totalBytesPerSec: Double get() = rxBytesPerSec + txBytesPerSec
}

data class DisplaySize(val width: Int, val height: Int) {
    override fun toString(): String = "${width}x$height"
    val label: String get() = "$width × $height"
}

/** Presets de resolución por ancho; el alto sale de la proporción. */
enum class ResolutionPreset(val label: String, val targetWidth: Int) {
    QHD_PLUS("QHD+", 1440),
    FHD_PLUS("FHD+", 1080),
    HD_PLUS("HD+", 720)
}

data class WmSizeState(
    val physical: DisplaySize?,
    val overrideSize: DisplaySize?
) {
    val effective: DisplaySize? get() = overrideSize ?: physical
}

data class WmDensityState(
    val physicalDensity: Int?,
    val overrideDensity: Int?
) {
    val effectiveDensity: Int? get() = overrideDensity ?: physicalDensity
}
