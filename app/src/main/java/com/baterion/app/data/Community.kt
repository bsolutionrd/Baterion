package com.baterion.app.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Comparación anónima con la comunidad (2.4.0).
 *
 * Envía SOLO tres datos sin ningún identificador: el modelo del teléfono
 * (p. ej. "SM-S928B"), el drenaje nocturno medio en %/h y, si se conoce,
 * la salud estimada en %. No se envía IMEI, Android ID, número de serie,
 * cuenta, IP propia (la conexión la ve el servidor como cualquier visita
 * web, pero comunidad.php no la guarda), ni ningún otro dato personal.
 *
 * El servidor (comunidad.php) guarda únicamente agregados por modelo
 * (conteo y sumas) y devuelve el promedio de ese modelo. Con menos de
 * [MIN_COUNT] aportes, [CommunityStats.enoughData] es false y la UI no
 * debería mostrar el promedio como representativo.
 *
 * Sin librerías nuevas: HttpURLConnection + parseo manual, como
 * [UpdateChecker]. Sin Android UI.
 */
object Community {

    const val ENDPOINT_URL = "https://baterion.perezsystems.com/comunidad.php"

    /** Aportes mínimos por modelo para considerar el promedio útil. */
    const val MIN_COUNT = 5

    private const val TIMEOUT_MS = 6000
    private const val MAX_RESPONSE_BYTES = 64 * 1024

    /**
     * Promedio de la comunidad para un modelo.
     *
     * @param count aportes anónimos registrados para ese modelo
     *   (incluye el que se acaba de enviar).
     * @param avgDrainPerHour drenaje nocturno medio en %/h, o null si el
     *   servidor no lo devuelve.
     * @param avgHealthPercent salud media en %, o null si ningún aporte
     *   de ese modelo traía salud.
     * @param enoughData true si [count] >= [MIN_COUNT].
     */
    data class CommunityStats(
        val count: Int,
        val avgDrainPerHour: Double?,
        val avgHealthPercent: Double?,
        val enoughData: Boolean
    )

    /**
     * Envía el aporte anónimo y devuelve el promedio del modelo.
     *
     * Validación local previa (sin red si falla): [model] no vacío,
     * [nightDrainPerHour] finito entre 0 y 10 %/h y [healthPercent]
     * null o finito entre 50 y 100. El servidor valida lo mismo.
     *
     * Nunca lanza por errores de red/parseo: devuelve [Result.failure].
     * La cancelación de la corrutina sí se propaga como
     * [CancellationException], como debe ser.
     */
    suspend fun submitAndFetch(
        model: String,
        nightDrainPerHour: Double,
        healthPercent: Double?
    ): Result<CommunityStats> {
        val cleanModel = model.trim()
        if (cleanModel.isEmpty()) {
            return Result.failure(IllegalArgumentException("model vacío"))
        }
        if (!nightDrainPerHour.isFinite() ||
            nightDrainPerHour < 0.0 || nightDrainPerHour > 10.0
        ) {
            return Result.failure(
                IllegalArgumentException("drenaje fuera de rango 0..10 %/h")
            )
        }
        if (healthPercent != null &&
            (!healthPercent.isFinite() || healthPercent < 50.0 || healthPercent > 100.0)
        ) {
            return Result.failure(
                IllegalArgumentException("salud fuera de rango 50..100 %")
            )
        }
        return try {
            val body = withContext(Dispatchers.IO) {
                postJson(buildRequestJson(cleanModel, nightDrainPerHour, healthPercent))
            }
            val stats = parseStats(body)
                ?: return Result.failure(IOException("respuesta de comunidad ilegible"))
            Result.success(stats)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** POST JSON con timeouts de 6 s. Lanza IOException si no es 2xx. */
    private fun postJson(json: String): String {
        val bytes = json.toByteArray(Charsets.UTF_8)
        var conn: HttpURLConnection? = null
        try {
            conn = URL(ENDPOINT_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("comunidad.php respondió HTTP $code")
            }
            val out = StringBuilder()
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buf = CharArray(4096)
                var total = 0
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_RESPONSE_BYTES) {
                        throw IOException("respuesta de comunidad demasiado grande")
                    }
                    out.append(String(buf, 0, n))
                }
            }
            return out.toString()
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Cuerpo exacto que se envía: solo model/drain/health.
     * `internal` para poder testearlo en JVM.
     */
    internal fun buildRequestJson(
        model: String,
        nightDrainPerHour: Double,
        healthPercent: Double?
    ): String = buildString {
        append("{\"model\":")
        append(jsonString(model))
        append(",\"drain\":")
        append(jsonNumber(nightDrainPerHour))
        append(",\"health\":")
        append(if (healthPercent == null) "null" else jsonNumber(healthPercent))
        append('}')
    }

    /**
     * Parseo manual de la respuesta de comunidad.php:
     * `{"count":12,"avgDrain":0.42,"avgHealth":91.5,"enough":true}`.
     * avgDrain/avgHealth pueden venir null. Devuelve null si falta count
     * o algún valor presente es inválido. `internal` para tests JVM.
     */
    internal fun parseStats(json: String): CommunityStats? {
        val count = Regex(""""count"\s*:\s*(-?\d+)""").find(json)
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        if (count < 0) return null

        fun numberField(key: String): Pair<Boolean, Double?> {
            // (presente, valor); valor null = JSON null o ausente.
            val m = Regex(""""$key"\s*:\s*(null|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""")
                .find(json) ?: return false to null
            val raw = m.groupValues[1]
            if (raw == "null") return true to null
            val v = raw.toDoubleOrNull() ?: return true to null
            return true to if (v.isFinite()) v else null
        }

        val (drainPresent, avgDrain) = numberField("avgDrain")
        val (healthPresent, avgHealth) = numberField("avgHealth")
        // Si la clave viene pero con un valor no numérico ni null, la
        // respuesta no es la esperada: mejor fallar que inventar.
        if (!drainPresent && json.contains("\"avgDrain\"")) return null
        if (!healthPresent && json.contains("\"avgHealth\"")) return null
        if (avgDrain != null && (avgDrain < 0.0 || avgDrain > 10.0)) return null
        if (avgHealth != null && (avgHealth < 0.0 || avgHealth > 100.0)) return null

        val enough = Regex(""""enough"\s*:\s*(true|false)""").find(json)
            ?.groupValues?.get(1)?.toBooleanStrictOrNull()
            ?: (count >= MIN_COUNT)

        return CommunityStats(
            count = count,
            avgDrainPerHour = avgDrain,
            avgHealthPercent = avgHealth,
            enoughData = enough
        )
    }

    private fun jsonNumber(v: Double): String =
        if (v.isFinite()) v.toString() else "0"

    private fun jsonString(s: String): String = buildString(s.length + 2) {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (c.code < 0x20) {
                    append("\\u")
                    append(c.code.toString(16).padStart(4, '0'))
                } else {
                    append(c)
                }
            }
        }
        append('"')
    }
}

/** Alias para quien prefiera importar el tipo sin calificar con el objeto. */
typealias CommunityStats = Community.CommunityStats
