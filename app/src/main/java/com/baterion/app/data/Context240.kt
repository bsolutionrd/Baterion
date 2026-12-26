package com.baterion.app.data

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings

/** Lecturas de contexto 2.4.0: roaming, Wi-Fi, red, brillo, AOD y app en
 *  primer plano. Todo local; lo que Android no deja leer devuelve null y
 *  la UI lo declara, nunca se inventa. */
object Context240 {

    /** Roaming según las capacidades de la red activa (sin permisos). */
    fun isRoaming(context: Context): Boolean = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
    } catch (e: Exception) { false }

    /** SSID actual o null si Android no lo deja leer (en Android 10+ exige
     *  permiso de ubicación; sin él devuelve «<unknown ssid>»). */
    @Suppress("DEPRECATION")
    fun currentSsid(context: Context): String? = try {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val raw = wm.connectionInfo?.ssid?.trim()?.removeSurrounding("\"")
        raw?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    } catch (e: Exception) { null }

    /** "wifi", "datos" o null según la red activa. */
    fun transport(context: Context): String? = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "datos"
            else -> null
        }
    } catch (e: Exception) { null }

    /** Brillo 0-100 o null si no se puede leer. */
    fun brightnessPct(context: Context): Int? = try {
        val v = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        (v * 100 / 255).coerceIn(0, 100)
    } catch (e: Exception) { null }

    /** AOD encendido según el ajuste del sistema (Samsung: aod_mode). */
    fun aodOn(context: Context): Boolean? = try {
        val v = Settings.Secure.getInt(context.contentResolver, "aod_mode", -1)
        if (v < 0) null else v != 0
    } catch (e: Exception) { null }

    /** Categoría de la app en primer plano (juego/video) vía Acceso de uso.
     *  Devuelve ApplicationInfo.CATEGORY_* o -1 sin dato. */
    fun foregroundCategory(context: Context): Int {
        if (!UsageReader.hasAccess(context)) return -1
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, now - 10 * 60_000L, now
            ) ?: return -1
            val top = stats.filter { it.packageName != context.packageName }
                .maxByOrNull { it.lastTimeUsed } ?: return -1
            if (now - top.lastTimeUsed > 3 * 60_000L) return -1
            val info = context.packageManager.getApplicationInfo(top.packageName, 0)
            if (Build.VERSION.SDK_INT >= 26) info.category else -1
        } catch (e: Exception) { -1 }
    }

    fun isGameForeground(context: Context): Boolean =
        foregroundCategory(context) == ApplicationInfo.CATEGORY_GAME

    fun isVideoForeground(context: Context): Boolean =
        foregroundCategory(context) == ApplicationInfo.CATEGORY_VIDEO

    /** Eventos de pantalla encendida en un tramo (para «quién despertó el
     *  teléfono anoche»): horas exactas de SCREEN_INTERACTIVE. */
    fun screenWakeTimes(context: Context, from: Long, to: Long): List<Long> {
        if (Build.VERSION.SDK_INT < 28 || !UsageReader.hasAccess(context)) return emptyList()
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val events = usm.queryEvents(from, to) ?: return emptyList()
            val out = mutableListOf<Long>()
            val ev = android.app.usage.UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                if (ev.eventType == android.app.usage.UsageEvents.Event.SCREEN_INTERACTIVE)
                    out += ev.timeStamp
            }
            out
        } catch (e: Exception) { emptyList() }
    }
}
