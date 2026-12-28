package com.baterion.app.data

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Versión nueva anunciada en el manifiesto de la web oficial. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val url: String,
    /** Resumen corto: lo que leen las versiones anteriores a la 2.0.8. */
    val notes: String,
    /** Novedades completas de la versión, una por elemento. */
    val changes: List<String> = emptyList()
)

/** Qué hacer tras una comprobación en segundo plano. */
enum class UpdateCheckDecision { NOTIFY, RETRY, DONE }

/**
 * Comprobador de actualizaciones: la única conexión de red de Baterion.
 * Lee un manifiesto simple en la web oficial
 * (https://baterion.perezsystems.com/update.json) al abrir la app,
 * periódicamente mientras está en uso, desde el monitor en cada tick, cada ~1 minuto
 * (2.1.5: lo más inmediato posible sin servidor push, para avisar con
 * una notificación fuera de la app en cuanto se detecta, sin depender de que Android ejecute WorkManager a tiempo;
 * este queda como respaldo cada ~15 minutos) y cuando el usuario pulsa «Buscar
 * actualización». No envía ningún dato del
 * teléfono: solo descarga ese archivo. Sin cuentas ni rastreo.
 */
object UpdateChecker {
    const val MANIFEST_URL = "https://baterion.perezsystems.com/update.json"

    /** Intervalo de comprobación del monitor (2.1.5): cada tick, ~1 minuto.
     *  Sin servidor push es el máximo real de inmediatez. */
    const val MONITOR_CHECK_INTERVAL_MS = 60_000L
    /** Reintento tras fallo/sin conexión/primer plano: 1 minuto. */
    const val MONITOR_RETRY_MS = 60_000L

    /**
     * URL del manifiesto sin caché (2.1.4): parámetro de tiempo para que
     * ningún intermediario (Cloudflare, proxy del operador) sirva un
     * update.json viejo. Verificado 21 dic: Cloudflare responde
     * cf-cache-status DYNAMIC sin Cache-Control, pero la app tampoco
     * pedía sin caché; ahora ambas cosas quedan cerradas.
     */
    fun manifestUrl(nowMs: Long): String = "$MANIFEST_URL?t=$nowMs"

    /** Texto de diagnóstico de la última comprobación (Ajustes). */
    fun checkResultText(info: UpdateInfo?, installedVersionCode: Int): String =
        when {
            info == null -> "sin conexión o manifiesto ilegible"
            isNewer(info, installedVersionCode) ->
                "versión ${info.versionName} disponible"
            else -> "sin actualización (última: ${info.versionName})"
        }

    /** Devuelve la info del manifiesto o null si no se pudo leer/parsear. */
    fun fetch(): UpdateInfo? = try {
        val conn = URL(manifestUrl(System.currentTimeMillis()))
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 6000
        conn.readTimeout = 6000
        conn.requestMethod = "GET"
        conn.useCaches = false
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Cache-Control", "no-cache")
        conn.setRequestProperty("Pragma", "no-cache")
        if (conn.responseCode != HttpURLConnection.HTTP_OK) {
            conn.disconnect(); null
        } else {
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            parse(body)
        }
    } catch (e: Exception) {
        null
    }

    /** Parseo simple y testeable del manifiesto (sin librerías). */
    fun parse(json: String): UpdateInfo? {
        val code = Regex(""""versionCode"\s*:\s*(\d+)""").find(json)
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        fun unescape(s: String): String = s
            .replace("\\\"", "\"").replace("\\n", "\n")
            .replace("\\/", "/").replace("\\\\", "\\")
        fun str(key: String): String? =
            Regex(""""$key"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(json)
                ?.groupValues?.get(1)?.let(::unescape)
        val name = str("versionName") ?: return null
        val url = str("url") ?: return null
        if (!url.startsWith("https://")) return null
        // Novedades completas: "changes": ["...", "..."]. Si el servidor
        // no las trae (manifiesto viejo), lista vacía y se usa notes.
        val changes = Regex(""""changes"\s*:\s*\[((?:[^\[\]\\]|\\.)*)\]""")
            .find(json)?.groupValues?.get(1)
            ?.let { body ->
                Regex(""""((?:[^"\\]|\\.)*)"""").findAll(body)
                    .map { unescape(it.groupValues[1]).trim() }
                    .filter { it.isNotBlank() }
                    .toList()
            } ?: emptyList()
        return UpdateInfo(code, name, url, str("notes") ?: "", changes)
    }

    fun isNewer(info: UpdateInfo, installedVersionCode: Int): Boolean =
        info.versionCode > installedVersionCode

    /**
     * ¿Toca notificar esta versión fuera de la app? Solo si el aviso está
     * activado, la versión es nueva y no se avisó ya de esa misma versión
     * (ni con notificación ni con el banner dentro de la app).
     */
    fun shouldNotify(
        info: UpdateInfo,
        installedVersionCode: Int,
        lastNotifiedVersionCode: Int,
        notifyEnabled: Boolean
    ): Boolean = notifyEnabled &&
        isNewer(info, installedVersionCode) &&
        info.versionCode > lastNotifiedVersionCode

    /**
     * ¿Programar el aviso al salir de la app? (2.1.1) Solo si dentro de la
     * app se detectó una versión nueva pendiente y el usuario sale sin
     * actualizar ni pulsar «Ahora no» (eso marca lastNotifiedVersionCode y
     * limpia el pendiente). Si ya se notificó esa misma versión, no se
     * repite; una distinta posterior sí vuelve a avisar.
     */
    fun shouldScheduleExitNotification(
        pendingVersionCode: Int,
        lastNotifiedVersionCode: Int,
        notifyEnabled: Boolean
    ): Boolean = notifyEnabled &&
        pendingVersionCode > 0 &&
        pendingVersionCode > lastNotifiedVersionCode

    /**
     * Decisión de la comprobación en segundo plano (2.0.10). RETRY cuando
     * no se pudo comprobar (sin red/manifiesto ilegible) o el usuario está
     * dentro de la app: antes esos casos consumían el ciclo de 12 h sin
     * avisar. NOTIFY solo una vez por versión; una versión distinta
     * posterior siempre vuelve a avisar.
     */
    fun decideBackgroundCheck(
        info: UpdateInfo?,
        installedVersionCode: Int,
        lastNotifiedVersionCode: Int,
        notifyEnabled: Boolean,
        isForeground: Boolean
    ): UpdateCheckDecision = when {
        !notifyEnabled -> UpdateCheckDecision.DONE
        isForeground -> UpdateCheckDecision.RETRY
        info == null -> UpdateCheckDecision.RETRY
        shouldNotify(
            info, installedVersionCode, lastNotifiedVersionCode, true
        ) -> UpdateCheckDecision.NOTIFY
        else -> UpdateCheckDecision.DONE
    }

    /**
     * Decisión de la comprobación del monitor (2.1.2). El monitor ya corre
     * cada minuto con su notificación permanente; en cada tick lee
     * update.json y, si hay versión nueva y la app no está en primer plano,
     * notifica una vez por versión. Dentro de la app manda el banner
     * (DONE: no notificar ni consumir; el monitor reprograma a los pocos
     * minutos para avisar al salir). Sin conexión o sin manifiesto,
     * RETRY en pocos minutos en vez de esperar al siguiente ciclo.
     * Respeta el interruptor de Ajustes y lastNotifiedVersionCode, que
     * también marca el «Ahora no» explícito.
     */
    fun decideMonitorCheck(
        info: UpdateInfo?,
        installedVersionCode: Int,
        lastNotifiedVersionCode: Int,
        notifyEnabled: Boolean,
        isForeground: Boolean,
        hasConnection: Boolean
    ): UpdateCheckDecision = when {
        !notifyEnabled -> UpdateCheckDecision.DONE
        isForeground -> UpdateCheckDecision.DONE
        !hasConnection -> UpdateCheckDecision.RETRY
        info == null -> UpdateCheckDecision.RETRY
        shouldNotify(
            info, installedVersionCode, lastNotifiedVersionCode, true
        ) -> UpdateCheckDecision.NOTIFY
        else -> UpdateCheckDecision.DONE
    }

    /** Porcentaje descargado 0..100, o -1 si el servidor no da el tamaño. */
    fun progressPercent(downloaded: Long, total: Long): Int =
        if (total <= 0L) -1
        else ((downloaded * 100) / total).toInt().coerceIn(0, 100)

    /**
     * Descarga el APK de la actualización dentro de la app (sin navegador),
     * con progreso y cancelación. Solo https de la web oficial. Devuelve
     * null si falla o se cancela; el archivo parcial se borra.
     */
    fun downloadApk(
        url: String,
        dest: File,
        isCancelled: () -> Boolean,
        onProgress: (Int) -> Unit
    ): File? {
        if (!url.startsWith("https://baterion.perezsystems.com/")) return null
        // Actualización dentro de la app: se marca para que el contador
        // de la web solo cuente descargas del botón «Descargar app»,
        // nunca actualizaciones (aunque update.json venga de caché).
        val downloadUrl = if (url.contains("descargar.php") && !url.contains("actualizacion=")) {
            url + (if (url.contains("?")) "&" else "?") + "actualizacion=1"
        } else url
        var conn: HttpURLConnection? = null
        return try {
            dest.parentFile?.mkdirs()
            conn = URL(downloadUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 30000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "application/vnd.android.package-archive")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val total = conn.contentLengthLong
            var downloaded = 0L
            onProgress(progressPercent(0, total))
            conn.inputStream.use { input ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            out.close(); dest.delete(); return null
                        }
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        onProgress(progressPercent(downloaded, total))
                    }
                }
            }
            if (downloaded == 0L) { dest.delete(); null } else dest
        } catch (e: Exception) {
            dest.delete(); null
        } finally {
            conn?.disconnect()
        }
    }
}
