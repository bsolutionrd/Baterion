package com.baterion.app.data

import android.content.Context
import android.net.Uri
import com.baterion.app.db.ChargeSessionEnt
import com.baterion.app.db.FullReadingEnt
import com.baterion.app.db.LevelSample
import com.baterion.app.db.NightReportEnt
import com.baterion.app.db.UseSessionEnt
import com.baterion.app.domain.Hz250
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Respaldo automático local programado (2.5.0, bloque E).
 *
 * Sin cuenta y sin servidor: el respaldo es un archivo JSON que el
 * usuario elige una vez con el selector del sistema (SAF,
 * `ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT_TREE` según decida
 * la UI) y cuyo URI persistente guarda el integrador en preferencias
 * junto con el permiso persistente
 * (`takePersistableUriPermission`). Aquí solo vive la lógica:
 *
 *  - [shouldBackup] / [nextDueAt]: decidir si toca según intervalo.
 *  - [buildBackupJson]: armar el JSON (perfiles Hz por app + ajustes
 *    como mapa texto→texto + historial completo).
 *  - [writeBackup] / [writeBackupToUri] / [maybeRunBackup]: escribir
 *    a un [OutputStream] o al URI SAF, truncando el archivo anterior
 *    (modo "wt": cada respaldo reemplaza al anterior, no acumula).
 *  - [parseBackup]: leer perfiles/ajustes/fecha de un respaldo; el
 *    historial se restaura con [ExportImport.parseImport] tal cual.
 *
 * Formato (compatible a propósito con [ExportImport] 2.4.0): es el
 * mismo objeto raíz `{"app":"baterion","version":1, ...historial...}`
 * con tres claves extra que el importador viejo ignora:
 * ```json
 * {"app":"baterion","version":1,
 *  "samples":[...],"readings":[...],"charges":[...],
 *  "uses":[...],"nights":[...],
 *  "backupVersion":1,"createdAt":1735689600000,"appVersion":"2.5.0",
 *  "profiles":[{"package":"com.ejemplo","mode":1,"minHz":10,"maxHz":60}],
 *  "settings":{"clave":"valor", ...}}
 * ```
 * Así, un respaldo se puede importar como historial incluso en una
 * versión sin respaldo automático, y [ExportImport.parseImport]
 * sirve sin cambios para restaurar el historial.
 *
 * Privacidad: el archivo queda donde el usuario lo puso (su teléfono,
 * su nube si eligió una carpeta sincronizada: eso lo decide él, no la
 * app). No metas secretos en [settings]: nada de contraseñas ni
 * tokens; solo ajustes de la app.
 */
object Backup250 {

    /** Versión del bloque de respaldo dentro del JSON. */
    const val BACKUP_VERSION = 1

    /** Intervalos ofrecidos en la UI, en horas. */
    const val INTERVAL_DAILY_HOURS = 24
    const val INTERVAL_WEEKLY_HOURS = 24 * 7

    /** Intervalo por defecto si el usuario activa sin elegir: diario. */
    const val DEFAULT_INTERVAL_HOURS = INTERVAL_DAILY_HOURS

    private const val HOUR_MS = 3_600_000L

    /**
     * Configuración del respaldo automático. El integrador la persiste
     * (DataStore) junto con el URI SAF en texto; apagado por defecto.
     *
     * @param enabled interruptor del usuario.
     * @param intervalHours cada cuántas horas toca (24 o 168 en la UI;
     *   cualquier valor >= 1 funciona).
     * @param lastBackupAt epoch ms del último respaldo escrito con
     *   éxito; 0 = nunca.
     * @param uriString URI SAF persistente elegido por el usuario, o
     *   null/blank si aún no eligió archivo.
     */
    data class BackupConfig(
        val enabled: Boolean = false,
        val intervalHours: Int = DEFAULT_INTERVAL_HOURS,
        val lastBackupAt: Long = 0L,
        val uriString: String? = null
    ) {
        val hasTarget: Boolean get() = !uriString.isNullOrBlank()
    }

    /** Resultado de [maybeRunBackup]. */
    sealed interface BackupOutcome {
        /** No tocaba (apagado, sin archivo o aún no vence). */
        data class Skipped(val reason: String) : BackupOutcome

        /** Escrito: [bytes] bytes en [at] (epoch ms). Guardar [at]
         *  como nuevo `lastBackupAt`. */
        data class Done(val bytes: Long, val at: Long) : BackupOutcome

        /** Tocaba pero falló (permiso revocado, archivo borrado...).
         *  No actualizar `lastBackupAt`: se reintenta en la próxima
         *  pasada del worker. La UI debería avisar y ofrecer elegir
         *  el archivo otra vez. */
        data class Failed(val error: Throwable) : BackupOutcome
    }

    /** Contenido leído de un respaldo con [parseBackup]. */
    data class BackupData(
        val createdAt: Long,
        val appVersion: String?,
        val profiles: List<Hz250.AppHzProfile>,
        val settings: Map<String, String>,
        /** Historial listo para Room, o null si el JSON no traía un
         *  historial válido de Baterion. */
        val history: ExportImport.ImportData?
    )

    // ---- ¿Toca respaldar? ---------------------------------------------------

    /**
     * true si toca escribir el respaldo ahora: activado, con archivo
     * elegido y (nunca se ha hecho o ya pasó el intervalo desde el
     * último). Un `lastBackupAt` en el futuro (reloj cambiado) no
     * dispara respaldo hasta que el reloj lo alcance; si el desfase
     * supera un intervalo entero se considera vencido, para no quedar
     * bloqueado meses por un reloj mal puesto una vez.
     */
    fun shouldBackup(config: BackupConfig, nowMs: Long): Boolean {
        if (!config.enabled || !config.hasTarget) return false
        if (config.lastBackupAt <= 0L) return true
        val intervalMs = intervalMs(config)
        val elapsed = nowMs - config.lastBackupAt
        return elapsed >= intervalMs || elapsed < -intervalMs
    }

    /** Epoch ms del próximo vencimiento, o null si está apagado o sin
     *  archivo. Si nunca se ha hecho, vence ya ([nowMs]). */
    fun nextDueAt(config: BackupConfig, nowMs: Long): Long? {
        if (!config.enabled || !config.hasTarget) return null
        if (config.lastBackupAt <= 0L) return nowMs
        return config.lastBackupAt + intervalMs(config)
    }

    private fun intervalMs(config: BackupConfig): Long =
        config.intervalHours.coerceAtLeast(1).toLong() * HOUR_MS

    // ---- Construcción del JSON ----------------------------------------------

    /**
     * Arma el JSON completo del respaldo. [settings] es un mapa
     * texto→texto que arma el integrador desde las preferencias
     * (convertir números/booleanos a texto; al restaurar, parsear con
     * rangos como hace PrefsStore). [profiles] son los perfiles Hz
     * por app; los inválidos se descartan. Determinista salvo
     * [createdAtMs].
     */
    fun buildBackupJson(
        createdAtMs: Long,
        appVersion: String?,
        profiles: List<Hz250.AppHzProfile>,
        settings: Map<String, String>,
        samples: List<LevelSample>,
        readings: List<FullReadingEnt>,
        charges: List<ChargeSessionEnt>,
        uses: List<UseSessionEnt>,
        nights: List<NightReportEnt>
    ): String {
        val history = ExportImport.exportJson(samples, readings, charges, uses, nights)
        // history termina en '}': se insertan las claves extra antes.
        return buildString(history.length + 256) {
            append(history, 0, history.length - 1)
            append(",\"backupVersion\":").append(BACKUP_VERSION)
            append(",\"createdAt\":").append(createdAtMs)
            append(",\"appVersion\":")
            append(if (appVersion.isNullOrBlank()) "null" else jsonString(appVersion))
            append(",\"profiles\":[")
            profiles.filter { it.isValid }.distinctBy { it.packageName }
                .forEachIndexed { i, p ->
                    if (i > 0) append(',')
                    val r = p.range?.sanitized()
                    append("{\"package\":").append(jsonString(p.packageName))
                    append(",\"mode\":").append(p.mode?.code?.toString() ?: "null")
                    append(",\"minHz\":").append(r?.minHz?.toString() ?: "null")
                    append(",\"maxHz\":").append(r?.maxHz?.toString() ?: "null")
                    append('}')
                }
            append("],\"settings\":{")
            settings.entries.sortedBy { it.key }.forEachIndexed { i, (k, v) ->
                if (i > 0) append(',')
                append(jsonString(k)).append(':').append(jsonString(v))
            }
            append("}}")
        }
    }

    // ---- Escritura ------------------------------------------------------------

    /**
     * Escribe [json] en [output] (UTF-8) y devuelve los bytes
     * escritos. No cierra el stream: eso es de quien lo abrió.
     * Lanza [IOException] si la escritura falla.
     */
    fun writeBackup(output: OutputStream, json: String): Long {
        val bytes = json.toByteArray(Charsets.UTF_8)
        output.write(bytes)
        output.flush()
        return bytes.size.toLong()
    }

    /**
     * Escribe [json] en el archivo SAF [uri] truncándolo ("wt": el
     * respaldo nuevo reemplaza al anterior en el mismo archivo que
     * eligió el usuario). Devuelve los bytes escritos.
     *
     * Lanza [SecurityException] si el permiso persistente se perdió
     * (archivo movido/borrado, permiso revocado) e [IOException] si
     * el proveedor no abre el stream. Pensado para llamarse en IO;
     * ver [maybeRunBackup] para la versión suspendida completa.
     */
    fun writeBackupToUri(context: Context, uri: Uri, json: String): Long {
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("no se pudo abrir el archivo de respaldo")
        return stream.use { writeBackup(it, json) }
    }

    /**
     * Pasada completa para el worker/monitor: si no toca, [BackupOutcome.Skipped]
     * sin tocar disco; si toca, pide el JSON a [jsonProvider] (solo
     * entonces se lee la base), escribe en el URI guardado y devuelve
     * [BackupOutcome.Done] o [BackupOutcome.Failed]. Nunca lanza por
     * errores de escritura; la cancelación sí se propaga.
     *
     * El integrador, tras [BackupOutcome.Done], persiste
     * `config.copy(lastBackupAt = outcome.at)`.
     */
    suspend fun maybeRunBackup(
        context: Context,
        config: BackupConfig,
        nowMs: Long = System.currentTimeMillis(),
        jsonProvider: suspend () -> String
    ): BackupOutcome {
        if (!config.enabled) return BackupOutcome.Skipped("desactivado")
        val uriString = config.uriString?.takeIf { it.isNotBlank() }
            ?: return BackupOutcome.Skipped("sin archivo elegido")
        if (!shouldBackup(config, nowMs)) {
            return BackupOutcome.Skipped("aún no vence")
        }
        return try {
            val json = jsonProvider()
            val bytes = withContext(Dispatchers.IO) {
                writeBackupToUri(context, Uri.parse(uriString), json)
            }
            BackupOutcome.Done(bytes = bytes, at = nowMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BackupOutcome.Failed(e)
        }
    }

    // ---- Lectura / restauración ------------------------------------------------

    /**
     * Lee un respaldo armado por [buildBackupJson]. Devuelve null si
     * no parece un respaldo de Baterion (sin `backupVersion` conocida
     * ni historial válido). Perfiles rotos se descartan uno a uno;
     * [BackupData.settings] solo trae pares texto→texto.
     *
     * Parseo manual acotado a lo que genera [buildBackupJson] (sin
     * librerías nuevas, igual que [ExportImport]); el historial lo
     * valida [ExportImport.parseImport] sobre el mismo texto.
     */
    fun parseBackup(json: String): BackupData? {
        if (json.isEmpty() || json.length > 32 * 1024 * 1024) return null
        val history = ExportImport.parseImport(json)
        val version = Regex(""""backupVersion"\s*:\s*(\d+)""").find(json)
            ?.groupValues?.get(1)?.toIntOrNull()
        if (history == null && version == null) return null
        if (version != null && version != BACKUP_VERSION) return null

        val createdAt = Regex(""""createdAt"\s*:\s*(\d+)""").find(json)
            ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val appVersion = Regex(""""appVersion"\s*:\s*("(?:[^"\\]|\\.)*"|null)""")
            .find(json)?.groupValues?.get(1)
            ?.takeIf { it != "null" }
            ?.let { unescapeJsonString(it.substring(1, it.length - 1)) }

        return BackupData(
            createdAt = createdAt,
            appVersion = appVersion,
            profiles = parseProfiles(json),
            settings = parseSettings(json),
            history = history
        )
    }

    private fun parseProfiles(json: String): List<Hz250.AppHzProfile> {
        val array = extractArray(json, "profiles") ?: return emptyList()
        val objectRegex = Regex(
            """\{\s*"package"\s*:\s*"((?:[^"\\]|\\.)*)"\s*,\s*"mode"\s*:\s*(null|-?\d+)\s*,\s*"minHz"\s*:\s*(null|-?\d+)\s*,\s*"maxHz"\s*:\s*(null|-?\d+)\s*\}"""
        )
        return objectRegex.findAll(array).mapNotNull { m ->
            val min = m.groupValues[3].toIntOrNull()
            val max = m.groupValues[4].toIntOrNull()
            val profile = Hz250.AppHzProfile(
                packageName = unescapeJsonString(m.groupValues[1]),
                mode = Hz250.HzMode.fromCode(m.groupValues[2].toIntOrNull()),
                range = if (min != null && max != null) Hz250.HzRange(min, max) else null
            )
            profile.takeIf { it.isValid }
        }.distinctBy { it.packageName }.toList()
    }

    private fun parseSettings(json: String): Map<String, String> {
        val obj = extractObject(json, "settings") ?: return emptyMap()
        val pairRegex = Regex(""""((?:[^"\\]|\\.)*)"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        return pairRegex.findAll(obj).associate { m ->
            unescapeJsonString(m.groupValues[1]) to unescapeJsonString(m.groupValues[2])
        }
    }

    /** Texto entre corchetes de `"key":[...]` respetando cadenas, o null. */
    private fun extractArray(json: String, key: String): String? =
        extractBalanced(json, key, '[', ']')

    /** Texto entre llaves de `"key":{...}` respetando cadenas, o null. */
    private fun extractObject(json: String, key: String): String? =
        extractBalanced(json, key, '{', '}')

    private fun extractBalanced(
        json: String,
        key: String,
        open: Char,
        close: Char
    ): String? {
        val keyAt = json.indexOf("\"$key\"")
        if (keyAt < 0) return null
        var i = json.indexOf(open, keyAt)
        if (i < 0) return null
        val start = i
        var depth = 0
        var inString = false
        var escaped = false
        while (i < json.length) {
            val c = json[i]
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                !inString && c == open -> depth++
                !inString && c == close -> {
                    depth--
                    if (depth == 0) return json.substring(start + 1, i)
                }
            }
            i++
        }
        return null
    }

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

    private fun unescapeJsonString(s: String): String {
        if ('\\' !in s) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            if (c != '\\' || i >= s.length) {
                sb.append(c)
                continue
            }
            when (val esc = s[i++]) {
                '"' -> sb.append('"')
                '\\' -> sb.append('\\')
                '/' -> sb.append('/')
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                'b' -> sb.append('\b')
                'f' -> sb.append('\u000C')
                'u' -> {
                    val hex = s.substring(i, minOf(i + 4, s.length))
                    val code = hex.toIntOrNull(16)
                    if (code != null && hex.length == 4) {
                        sb.append(code.toChar())
                        i += 4
                    } else {
                        sb.append("\\u").append(hex)
                    }
                }
                else -> sb.append(esc)
            }
        }
        return sb.toString()
    }
}
