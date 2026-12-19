package com.baterion.app.data

import java.net.HttpURLConnection
import java.net.URL

/** Versión nueva anunciada en el manifiesto de la web oficial. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val url: String,
    val notes: String
)

/**
 * Comprobador de actualizaciones: la única conexión de red de Baterion.
 * Lee un manifiesto simple en la web oficial
 * (https://baterion.perezsystems.com/update.json) al abrir la app y cuando
 * el usuario pulsa «Buscar actualización». No envía ningún dato del
 * teléfono: solo descarga ese archivo. Sin cuentas ni rastreo.
 */
object UpdateChecker {
    const val MANIFEST_URL = "https://baterion.perezsystems.com/update.json"

    /** Devuelve la info del manifiesto o null si no se pudo leer/parsear. */
    fun fetch(): UpdateInfo? = try {
        val conn = URL(MANIFEST_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 6000
        conn.readTimeout = 6000
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "application/json")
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
        fun str(key: String): String? =
            Regex(""""$key"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(json)
                ?.groupValues?.get(1)
                ?.replace("\\\"", "\"")?.replace("\\n", "\n")?.replace("\\\\", "\\")
        val name = str("versionName") ?: return null
        val url = str("url") ?: return null
        if (!url.startsWith("https://")) return null
        return UpdateInfo(code, name, url, str("notes") ?: "")
    }

    fun isNewer(info: UpdateInfo, installedVersionCode: Int): Boolean =
        info.versionCode > installedVersionCode
}
