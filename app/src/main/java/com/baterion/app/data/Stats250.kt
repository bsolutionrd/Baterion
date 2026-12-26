package com.baterion.app.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Estadísticas anónimas opt-in (2.5.0, bloque E): el resumen que
 * alimenta el panel web `estadisticas.php`.
 *
 * Apagado por defecto ([StatsConfig.optIn] = false) y sin red si el
 * usuario no lo enciende: [submitIfOptedIn] ni construye la conexión
 * con el opt-in apagado. Reutiliza el endpoint de la comunidad
 * ([Community.ENDPOINT_URL], comunidad.php ampliado de forma
 * compatible): los campos nuevos (`hzBand`, `limit`) son opcionales
 * en el servidor, así que las versiones viejas siguen funcionando y
 * esta no necesita un endpoint aparte.
 *
 * Qué se sube, y solo esto, sin ningún identificador (sin IMEI,
 * Android ID, serie, cuenta ni nombre):
 *  - modelo del teléfono (p. ej. "SM-S928B"),
 *  - drenaje nocturno medio en %/h,
 *  - salud estimada en % (o null si no se conoce),
 *  - banda de Hz máximos configurados ([hzBandFor]: banda, no el
 *    número exacto ni perfiles por app),
 *  - límite de carga en % (o null si el límite está apagado).
 *
 * El servidor guarda solo agregados por modelo (conteos y sumas);
 * no guarda IP, user-agent ni aportes individuales, así que un
 * aporte no se puede borrar después: ya solo existe como parte de
 * una suma. Eso hay que decirlo tal cual en la UI antes de encender.
 * El panel público solo muestra modelos con [MIN_COUNT] o más
 * aportes; por debajo dice "datos insuficientes".
 *
 * Sin librerías nuevas: HttpURLConnection + parseo manual, como
 * [Community]. Sin Android UI.
 */
object Stats250 {

    /** Mismo endpoint que la comunidad: comunidad.php ampliado. */
    const val ENDPOINT_URL = Community.ENDPOINT_URL

    /** Panel público con los agregados (para enlazar desde la UI). */
    const val PANEL_URL = "https://baterion.perezsystems.com/estadisticas.php"

    /** Aportes mínimos por modelo para mostrar promedios. */
    const val MIN_COUNT = Community.MIN_COUNT

    /** Cada cuántos días se vuelve a subir el resumen si sigue activo. */
    const val DEFAULT_INTERVAL_DAYS = 7

    private const val DAY_MS = 86_400_000L
    private const val TIMEOUT_MS = 6000
    private const val MAX_RESPONSE_BYTES = 64 * 1024

    /** Bandas de Hz que acepta el servidor (lista blanca compartida
     *  con comunidad.php: si cambian aquí, cambiar allí). */
    val HZ_BANDS = listOf("hz60", "hz90", "hz120", "hz121p")

    /**
     * Configuración del opt-in. El integrador la persiste; el valor
     * por defecto es apagado y así debe nacer en preferencias nuevas.
     *
     * @param optIn el usuario encendió "compartir estadísticas
     *   anónimas". Sin esto no sale nada del teléfono.
     * @param lastSentAt epoch ms de la última subida con éxito; 0 =
     *   nunca.
     * @param intervalDays días entre subidas (7 por defecto).
     */
    data class StatsConfig(
        val optIn: Boolean = false,
        val lastSentAt: Long = 0L,
        val intervalDays: Int = DEFAULT_INTERVAL_DAYS
    )

    /**
     * Resumen anónimo listo para subir. [hzBand] debe salir de
     * [hzBandFor] (o null si no se conocen los Hz) y [limitPct] es
     * null cuando el límite de carga está apagado.
     */
    data class StatsPayload(
        val model: String,
        val nightDrainPerHour: Double,
        val healthPercent: Double?,
        val hzBand: String?,
        val limitPct: Int?
    )

    /** Resultado de [submitIfOptedIn]. */
    sealed interface StatsOutcome {
        /** No se subió nada: opt-in apagado o aún no toca. Sin red. */
        data class Skipped(val reason: String) : StatsOutcome

        /** Subido en [at]; [stats] es el promedio del modelo que
         *  devuelve el servidor. Persistir [at] como `lastSentAt`. */
        data class Sent(val stats: ModelStats, val at: Long) : StatsOutcome

        /** Tocaba pero falló (red, validación, servidor). No
         *  actualizar `lastSentAt`: se reintenta en la próxima pasada. */
        data class Failed(val error: Throwable) : StatsOutcome
    }

    /**
     * Promedio del modelo según el servidor, incluidos los campos
     * nuevos. [enoughData] false = menos de [MIN_COUNT] aportes: la
     * UI debe decir "datos insuficientes", no enseñar el promedio
     * como representativo.
     */
    data class ModelStats(
        val count: Int,
        val avgDrainPerHour: Double?,
        val avgHealthPercent: Double?,
        val avgLimitPct: Double?,
        val hzBandCounts: Map<String, Int>,
        val enoughData: Boolean
    )

    // ---- Banda de Hz ----------------------------------------------------------

    /**
     * Banda anónima según los Hz máximos configurados: se sube la
     * banda, no el valor exacto. Null si no se conocen los Hz o el
     * valor no tiene sentido (<= 0).
     */
    fun hzBandFor(maxHz: Int?): String? = when {
        maxHz == null || maxHz <= 0 -> null
        maxHz <= 60 -> "hz60"
        maxHz <= 90 -> "hz90"
        maxHz <= 120 -> "hz120"
        else -> "hz121p"
    }

    /** Etiqueta legible de una banda, para la UI y el panel. */
    fun hzBandLabel(band: String): String = when (band) {
        "hz60" -> "Hasta 60 Hz"
        "hz90" -> "61–90 Hz"
        "hz120" -> "91–120 Hz"
        "hz121p" -> "Más de 120 Hz"
        else -> band
    }

    // ---- ¿Toca subir? -----------------------------------------------------------

    /**
     * true si toca subir ahora: opt-in encendido y (nunca se ha
     * subido o ya pasó el intervalo). Un `lastSentAt` en el futuro
     * por reloj cambiado no bloquea para siempre: si el desfase
     * supera un intervalo, se considera vencido.
     */
    fun shouldSend(config: StatsConfig, nowMs: Long): Boolean {
        if (!config.optIn) return false
        if (config.lastSentAt <= 0L) return true
        val intervalMs = config.intervalDays.coerceAtLeast(1).toLong() * DAY_MS
        val elapsed = nowMs - config.lastSentAt
        return elapsed >= intervalMs || elapsed < -intervalMs
    }

    // ---- Validación y cuerpo ------------------------------------------------------

    /**
     * Motivo de rechazo local, o null si el payload es válido. Misma
     * validación que comunidad.php: sin red si algo no cuadra.
     */
    fun validationError(payload: StatsPayload): String? = when {
        payload.model.isBlank() -> "model vacío"
        !payload.nightDrainPerHour.isFinite() ||
            payload.nightDrainPerHour < 0.0 || payload.nightDrainPerHour > 10.0 ->
            "drenaje fuera de rango 0..10 %/h"
        payload.healthPercent != null &&
            (!payload.healthPercent.isFinite() ||
                payload.healthPercent < 50.0 || payload.healthPercent > 100.0) ->
            "salud fuera de rango 50..100 %"
        payload.hzBand?.let { it !in HZ_BANDS } == true ->
            "banda de Hz no válida"
        payload.limitPct?.let { it !in 40..100 } == true ->
            "límite fuera de rango 40..100 %"
        else -> null
    }

    /**
     * Cuerpo exacto que se sube: solo model/drain/health/hzBand/limit.
     * `internal` para poder testearlo en JVM.
     */
    internal fun buildPayloadJson(payload: StatsPayload): String = buildString {
        append("{\"model\":")
        append(jsonString(payload.model.trim()))
        append(",\"drain\":")
        append(jsonNumber(payload.nightDrainPerHour))
        append(",\"health\":")
        append(payload.healthPercent?.let { jsonNumber(it) } ?: "null")
        append(",\"hzBand\":")
        append(payload.hzBand?.let { jsonString(it) } ?: "null")
        append(",\"limit\":")
        append(payload.limitPct?.toString() ?: "null")
        append('}')
    }

    // ---- Subida ---------------------------------------------------------------------

    /**
     * Pasada completa: si el opt-in está apagado o aún no toca,
     * [StatsOutcome.Skipped] sin tocar la red; si toca, valida y sube
     * el resumen que arme [payloadProvider] (solo entonces hace falta
     * calcularlo). Nunca lanza por errores de red/parseo; la
     * cancelación sí se propaga.
     */
    suspend fun submitIfOptedIn(
        config: StatsConfig,
        nowMs: Long = System.currentTimeMillis(),
        payloadProvider: suspend () -> StatsPayload
    ): StatsOutcome {
        if (!config.optIn) return StatsOutcome.Skipped("opt-in apagado")
        if (!shouldSend(config, nowMs)) return StatsOutcome.Skipped("aún no toca")
        return try {
            val payload = payloadProvider()
            validationError(payload)?.let {
                return StatsOutcome.Failed(IllegalArgumentException(it))
            }
            val body = withContext(Dispatchers.IO) {
                postJson(buildPayloadJson(payload))
            }
            val stats = parseStats(body)
                ?: return StatsOutcome.Failed(
                    IOException("respuesta de estadísticas ilegible")
                )
            StatsOutcome.Sent(stats = stats, at = nowMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            StatsOutcome.Failed(e)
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
                        throw IOException("respuesta de estadísticas demasiado grande")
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
     * Parseo manual de la respuesta de comunidad.php ampliado:
     * `{"count":12,"avgDrain":0.42,"avgHealth":91.5,"avgLimit":85.0,
     *   "hzBands":{"hz60":3,"hz120":9},"enough":true}`.
     * Los campos nuevos pueden faltar (servidor viejo): quedan en
     * null/vacío sin fallar. Devuelve null si falta count o un valor
     * presente es inválido. `internal` para tests JVM.
     */
    internal fun parseStats(json: String): ModelStats? {
        val count = Regex(""""count"\s*:\s*(-?\d+)""").find(json)
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        if (count < 0) return null

        fun numberField(key: String): Double? {
            val m = Regex(""""$key"\s*:\s*(null|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""")
                .find(json) ?: return null
            val raw = m.groupValues[1]
            if (raw == "null") return null
            return raw.toDoubleOrNull()?.takeIf { it.isFinite() }
        }

        val avgDrain = numberField("avgDrain")
        val avgHealth = numberField("avgHealth")
        val avgLimit = numberField("avgLimit")
        if (avgDrain != null && avgDrain !in 0.0..10.0) return null
        if (avgHealth != null && avgHealth !in 0.0..100.0) return null
        if (avgLimit != null && avgLimit !in 0.0..100.0) return null

        val hzBandCounts = HZ_BANDS.mapNotNull { band ->
            Regex(""""$band"\s*:\s*(\d+)""").find(json)
                ?.groupValues?.get(1)?.toIntOrNull()
                ?.let { band to it }
        }.toMap()

        val enough = Regex(""""enough"\s*:\s*(true|false)""").find(json)
            ?.groupValues?.get(1)?.toBooleanStrictOrNull()
            ?: (count >= MIN_COUNT)

        return ModelStats(
            count = count,
            avgDrainPerHour = avgDrain,
            avgHealthPercent = avgHealth,
            avgLimitPct = avgLimit,
            hzBandCounts = hzBandCounts,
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
