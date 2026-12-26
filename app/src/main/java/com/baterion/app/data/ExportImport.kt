package com.baterion.app.data

import com.baterion.app.db.ChargeSessionEnt
import com.baterion.app.db.FullReadingEnt
import com.baterion.app.db.LevelSample
import com.baterion.app.db.NightReportEnt
import com.baterion.app.db.UseSessionEnt

/**
 * Exportar/importar el historial de Baterion como JSON en texto (2.4.0),
 * para copia de seguridad o cambio de teléfono.
 *
 * Formato versionado:
 * ```json
 * {"app":"baterion","version":1,
 *  "samples":[{"time":1735689600000,"level":87,"screenOn":true,"charging":false}],
 *  "readings":[{"time":1735689600000,"mah":4850}],
 *  "charges":[{"start":...,"end":...,"fromLevel":20,"toLevel":100,
 *              "maxWatts":24.5,"maxTempC":38.2,"estCapacityMah":4850}],
 *  "uses":[{"start":...,"end":...,"fromLevel":100,"toLevel":40,
 *           "screenOnMin":320,"perHour":9.4,"screenPerFullChargeMin":533}],
 *  "nights":[{"start":...,"end":...,"fromLevel":92,"toLevel":89,"perHour":0.38}]}
 * ```
 *
 * Los `id` de Room no se exportan: al importar todas las entidades
 * vuelven con id 0 (autogenerado al insertar). [LevelSample] no tiene
 * id; su clave es `time`.
 *
 * Parseo 100 % manual, sin org.json ni librerías nuevas: funciona igual
 * en Android y en tests JVM. Sin Android UI; quien llama decide de dónde
 * sale / a dónde va el texto (archivo, compartir, etc.).
 */
object ExportImport {

    /** Historial importado, listo para insertar en Room (ids en 0). */
    data class ImportData(
        val samples: List<LevelSample>,
        val readings: List<FullReadingEnt>,
        val charges: List<ChargeSessionEnt>,
        val uses: List<UseSessionEnt>,
        val nights: List<NightReportEnt>
    )

    private const val FORMAT_VERSION = 1
    private const val MAX_JSON_CHARS = 32 * 1024 * 1024
    private const val MAX_DEPTH = 64

    /**
     * Serializa el historial a JSON texto. Determinista: mismas listas,
     * mismo texto (sin marcas de tiempo de exportación). Los Double no
     * finitos (no deberían existir en la base) se escriben como 0.0
     * para no generar JSON inválido.
     */
    fun exportJson(
        samples: List<LevelSample>,
        readings: List<FullReadingEnt>,
        charges: List<ChargeSessionEnt>,
        uses: List<UseSessionEnt>,
        nights: List<NightReportEnt>
    ): String = buildString {
        append("{\"app\":\"baterion\",\"version\":")
        append(FORMAT_VERSION)

        append(",\"samples\":[")
        samples.forEachIndexed { i, s ->
            if (i > 0) append(',')
            append("{\"time\":").append(s.time)
            append(",\"level\":").append(s.level)
            append(",\"screenOn\":").append(s.screenOn)
            append(",\"charging\":").append(s.charging)
            append('}')
        }
        append(']')

        append(",\"readings\":[")
        readings.forEachIndexed { i, r ->
            if (i > 0) append(',')
            append("{\"time\":").append(r.time)
            append(",\"mah\":").append(r.mah)
            append('}')
        }
        append(']')

        append(",\"charges\":[")
        charges.forEachIndexed { i, c ->
            if (i > 0) append(',')
            append("{\"start\":").append(c.start)
            append(",\"end\":").append(c.end)
            append(",\"fromLevel\":").append(c.fromLevel)
            append(",\"toLevel\":").append(c.toLevel)
            append(",\"maxWatts\":").append(jsonDouble(c.maxWatts))
            append(",\"maxTempC\":").append(jsonDouble(c.maxTempC))
            append(",\"estCapacityMah\":")
            append(c.estCapacityMah?.toString() ?: "null")
            append('}')
        }
        append(']')

        append(",\"uses\":[")
        uses.forEachIndexed { i, u ->
            if (i > 0) append(',')
            append("{\"start\":").append(u.start)
            append(",\"end\":").append(u.end)
            append(",\"fromLevel\":").append(u.fromLevel)
            append(",\"toLevel\":").append(u.toLevel)
            append(",\"screenOnMin\":").append(u.screenOnMin)
            append(",\"perHour\":").append(jsonDouble(u.perHour))
            append(",\"screenPerFullChargeMin\":")
            append(u.screenPerFullChargeMin?.toString() ?: "null")
            append('}')
        }
        append(']')

        append(",\"nights\":[")
        nights.forEachIndexed { i, n ->
            if (i > 0) append(',')
            append("{\"start\":").append(n.start)
            append(",\"end\":").append(n.end)
            append(",\"fromLevel\":").append(n.fromLevel)
            append(",\"toLevel\":").append(n.toLevel)
            append(",\"perHour\":").append(jsonDouble(n.perHour))
            append('}')
        }
        append(']')

        append('}')
    }

    /**
     * Parsea un JSON exportado por [exportJson]. Devuelve null si el
     * texto no es JSON válido, no es de Baterion (`app`/`version` no
     * coinciden) o alguna de las listas viene con un tipo incorrecto.
     *
     * Robusto ante datos parciales o tocados a mano:
     * - una lista ausente se importa como vacía;
     * - campos desconocidos se ignoran;
     * - una fila con campos faltantes o fuera de rango se salta y el
     *   resto se importa igual (mejor perder una fila que toda la copia);
     * - muestras con el mismo `time` repetido: queda la última;
     * - todo vuelve ordenado por tiempo/inicio y con ids en 0.
     */
    @Suppress("UNCHECKED_CAST")
    fun parseImport(json: String): ImportData? {
        if (json.isEmpty() || json.length > MAX_JSON_CHARS) return null
        val root = try {
            val parser = JsonParser(json)
            val value = parser.parseValue(0)
            parser.skipWhitespace()
            if (!parser.atEnd()) return null
            value as? Map<String, Any?> ?: return null
        } catch (e: JsonParseException) {
            return null
        }

        if (root["app"] != "baterion") return null
        val version = (root["version"] as? Number)?.toDouble() ?: return null
        if (version != FORMAT_VERSION.toDouble()) return null

        // Lista ausente = vacía; presente pero no-lista = formato inválido.
        fun rows(key: String): List<Map<String, Any?>>? {
            val raw = root[key] ?: return emptyList()
            val list = raw as? List<*> ?: return null
            return list.mapNotNull { it as? Map<String, Any?> }
        }

        val sampleRows = rows("samples") ?: return null
        val readingRows = rows("readings") ?: return null
        val chargeRows = rows("charges") ?: return null
        val useRows = rows("uses") ?: return null
        val nightRows = rows("nights") ?: return null

        val samplesByTime = LinkedHashMap<Long, LevelSample>()
        for (row in sampleRows) {
            val time = row.longField("time")?.takeIf { it > 0 } ?: continue
            val level = row.intField("level", 0, 100) ?: continue
            val screenOn = row.boolField("screenOn") ?: continue
            val charging = row.boolField("charging") ?: continue
            samplesByTime[time] = LevelSample(time, level, screenOn, charging)
        }

        val readings = readingRows.mapNotNull { row ->
            val time = row.longField("time")?.takeIf { it > 0 }
                ?: return@mapNotNull null
            val mah = row.intField("mah", 1, 100_000) ?: return@mapNotNull null
            FullReadingEnt(id = 0, time = time, mah = mah)
        }.sortedBy { it.time }

        val charges = chargeRows.mapNotNull { row ->
            val start = row.longField("start")?.takeIf { it > 0 }
                ?: return@mapNotNull null
            val end = row.longField("end")?.takeIf { it >= start }
                ?: return@mapNotNull null
            val from = row.intField("fromLevel", 0, 100) ?: return@mapNotNull null
            val to = row.intField("toLevel", 0, 100) ?: return@mapNotNull null
            val watts = row.doubleField("maxWatts", 0.0, 1000.0)
                ?: return@mapNotNull null
            val temp = row.doubleField("maxTempC", -50.0, 100.0)
                ?: return@mapNotNull null
            val (capOk, cap) = row.nullableIntField("estCapacityMah", 1, 100_000)
            if (!capOk) return@mapNotNull null
            ChargeSessionEnt(
                id = 0, start = start, end = end, fromLevel = from, toLevel = to,
                maxWatts = watts, maxTempC = temp, estCapacityMah = cap
            )
        }.sortedWith(compareBy({ it.start }, { it.end }))

        val uses = useRows.mapNotNull { row ->
            val start = row.longField("start")?.takeIf { it > 0 }
                ?: return@mapNotNull null
            val end = row.longField("end")?.takeIf { it >= start }
                ?: return@mapNotNull null
            val from = row.intField("fromLevel", 0, 100) ?: return@mapNotNull null
            val to = row.intField("toLevel", 0, 100) ?: return@mapNotNull null
            val screenMin = row.longField("screenOnMin")
                ?.takeIf { it in 0..100_000_000L } ?: return@mapNotNull null
            val perHour = row.doubleField("perHour", 0.0, 100.0)
                ?: return@mapNotNull null
            val (fullOk, fullMin) =
                row.nullableLongField("screenPerFullChargeMin", 0, 1_000_000)
            if (!fullOk) return@mapNotNull null
            UseSessionEnt(
                id = 0, start = start, end = end, fromLevel = from, toLevel = to,
                screenOnMin = screenMin, perHour = perHour,
                screenPerFullChargeMin = fullMin
            )
        }.sortedWith(compareBy({ it.start }, { it.end }))

        val nights = nightRows.mapNotNull { row ->
            val start = row.longField("start")?.takeIf { it > 0 }
                ?: return@mapNotNull null
            val end = row.longField("end")?.takeIf { it >= start }
                ?: return@mapNotNull null
            val from = row.intField("fromLevel", 0, 100) ?: return@mapNotNull null
            val to = row.intField("toLevel", 0, 100) ?: return@mapNotNull null
            val perHour = row.doubleField("perHour", 0.0, 100.0)
                ?: return@mapNotNull null
            NightReportEnt(
                id = 0, start = start, end = end, fromLevel = from, toLevel = to,
                perHour = perHour
            )
        }.sortedWith(compareBy({ it.start }, { it.end }))

        return ImportData(
            samples = samplesByTime.values.sortedBy { it.time },
            readings = readings,
            charges = charges,
            uses = uses,
            nights = nights
        )
    }

    private fun jsonDouble(v: Double): String =
        if (v.isFinite()) v.toString() else "0.0"

    // ---- Lectura de campos con validación de rango -------------------------
    // Todos devuelven null si el campo falta, no es del tipo esperado o
    // está fuera de rango; la fila entera se salta en ese caso.

    private fun Map<String, Any?>.longField(key: String): Long? {
        val n = this[key] as? Number ?: return null
        return when (n) {
            is Long -> n
            is Int -> n.toLong()
            else -> {
                val d = n.toDouble()
                if (!d.isFinite() || d % 1.0 != 0.0 ||
                    d < -9.223372036854776E18 || d >= 9.223372036854776E18
                ) null else d.toLong()
            }
        }
    }

    private fun Map<String, Any?>.intField(key: String, min: Int, max: Int): Int? =
        longField(key)?.takeIf { it in min.toLong()..max.toLong() }?.toInt()

    private fun Map<String, Any?>.doubleField(key: String, min: Double, max: Double): Double? {
        val d = (this[key] as? Number)?.toDouble() ?: return null
        return if (d.isFinite() && d in min..max) d else null
    }

    /** Boolean ausente = false; presente pero no-boolean = fila inválida. */
    private fun Map<String, Any?>.boolField(key: String): Boolean? =
        if (!containsKey(key)) false else this[key] as? Boolean

    /** (válido, valor): ausente o JSON null = (true, null). */
    private fun Map<String, Any?>.nullableIntField(
        key: String, min: Int, max: Int
    ): Pair<Boolean, Int?> {
        if (!containsKey(key) || this[key] == null) return true to null
        val v = intField(key, min, max) ?: return false to null
        return true to v
    }

    /** (válido, valor): ausente o JSON null = (true, null). */
    private fun Map<String, Any?>.nullableLongField(
        key: String, min: Long, max: Long
    ): Pair<Boolean, Long?> {
        if (!containsKey(key) || this[key] == null) return true to null
        val v = longField(key)?.takeIf { it in min..max } ?: return false to null
        return true to v
    }

    // ---- Parser JSON mínimo (objetos, listas, texto, números, bool, null) --

    private class JsonParseException : Exception()

    private class JsonParser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length &&
                (text[pos] == ' ' || text[pos] == '\t' ||
                    text[pos] == '\n' || text[pos] == '\r')
            ) pos++
        }

        fun parseValue(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw JsonParseException()
            skipWhitespace()
            if (atEnd()) throw JsonParseException()
            return when (text[pos]) {
                '{' -> parseObject(depth)
                '[' -> parseArray(depth)
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> parseNumber()
            }
        }

        private fun parseObject(depth: Int): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (!atEnd() && text[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (atEnd() || text[pos] != '"') throw JsonParseException()
                val key = parseString()
                skipWhitespace()
                if (atEnd() || text[pos] != ':') throw JsonParseException()
                pos++
                map[key] = parseValue(depth + 1)
                skipWhitespace()
                if (atEnd()) throw JsonParseException()
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw JsonParseException()
                }
            }
        }

        private fun parseArray(depth: Int): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (!atEnd() && text[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue(depth + 1))
                skipWhitespace()
                if (atEnd()) throw JsonParseException()
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw JsonParseException()
                }
            }
        }

        private fun parseString(): String {
            pos++ // comilla inicial
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw JsonParseException()
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) throw JsonParseException()
                        when (val esc = text[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw JsonParseException()
                                val hex = text.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw JsonParseException()
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw JsonParseException()
                        }
                    }
                    else -> {
                        if (c.code < 0x20) throw JsonParseException()
                        sb.append(c)
                    }
                }
            }
        }

        private fun parseLiteral(word: String, value: Any?): Any? {
            if (!text.regionMatches(pos, word, 0, word.length)) {
                throw JsonParseException()
            }
            pos += word.length
            return value
        }

        private fun parseNumber(): Number {
            val start = pos
            if (!atEnd() && text[pos] == '-') pos++
            if (atEnd()) throw JsonParseException()
            when {
                text[pos] == '0' -> pos++
                text[pos] in '1'..'9' -> {
                    while (!atEnd() && text[pos].isDigit()) pos++
                }
                else -> throw JsonParseException()
            }
            var isDouble = false
            if (!atEnd() && text[pos] == '.') {
                isDouble = true
                pos++
                if (atEnd() || !text[pos].isDigit()) throw JsonParseException()
                while (!atEnd() && text[pos].isDigit()) pos++
            }
            if (!atEnd() && (text[pos] == 'e' || text[pos] == 'E')) {
                isDouble = true
                pos++
                if (!atEnd() && (text[pos] == '+' || text[pos] == '-')) pos++
                if (atEnd() || !text[pos].isDigit()) throw JsonParseException()
                while (!atEnd() && text[pos].isDigit()) pos++
            }
            val raw = text.substring(start, pos)
            return if (isDouble) {
                raw.toDoubleOrNull()?.takeIf { it.isFinite() }
                    ?: throw JsonParseException()
            } else {
                raw.toLongOrNull()
                    ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() }
                    ?: throw JsonParseException()
            }
        }
    }
}

/** Alias para quien prefiera importar el tipo sin calificar con el objeto. */
typealias ImportData = ExportImport.ImportData
