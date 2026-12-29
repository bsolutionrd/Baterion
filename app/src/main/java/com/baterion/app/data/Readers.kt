package com.baterion.app.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.app.usage.StorageStatsManager
import android.os.storage.StorageManager
import com.baterion.app.domain.AppUsage
import com.baterion.app.domain.BatterySnapshot
import com.baterion.app.domain.Calc
import com.baterion.app.domain.PhoneInfo
import java.io.File

object BatteryReader {

    fun read(context: Context): BatterySnapshot {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val levelRaw = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val level = if (levelRaw >= 0 && scale > 0) levelRaw * 100 / scale else 0
        val statusCode = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pluggedCode = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "Li-ion"
        val present = intent?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: true

        val chargeCounterUah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val chargeCounterMah = if (chargeCounterUah > 0) chargeCounterUah / 1000 else null

        // Contador de energía (nWh restantes), si existe: se convierte a mAh
        // con el voltaje actual. Sirve de respaldo si no hay contador de carga.
        val energyNwh = try {
            bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
        } catch (e: Exception) { Long.MIN_VALUE }
        val energyCounterMah = if (energyNwh > 0 && voltageMv > 0)
            (energyNwh / 1_000_000.0 / (voltageMv / 1000.0)).toInt()
                .takeIf { it > 0 } else null

        var currentMa: Int? = null
        val currentNow = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        if (currentNow != Int.MIN_VALUE && currentNow != 0) {
            // La mayoría reporta µA; algunos reportan mA. Heurística por magnitud.
            currentMa = if (kotlin.math.abs(currentNow) > 20000) currentNow / 1000 else currentNow
        }

        return BatterySnapshot(
            level = level,
            charging = statusCode == BatteryManager.BATTERY_STATUS_CHARGING ||
                statusCode == BatteryManager.BATTERY_STATUS_FULL,
            pluggedIn = pluggedCode != 0,
            plugged = when (pluggedCode) {
                BatteryManager.BATTERY_PLUGGED_AC -> "Cargador de pared"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Inalámbrico"
                else -> "Con batería"
            },
            status = when (statusCode) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Cargando"
                BatteryManager.BATTERY_STATUS_FULL -> "Llena"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Descargando"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Sin cargar"
                else -> "Desconocido"
            },
            health = when (healthCode) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "Buena"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Sobrecalentada"
                BatteryManager.BATTERY_HEALTH_DEAD -> "Muerta"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Sobrevoltaje"
                BatteryManager.BATTERY_HEALTH_COLD -> "Fría"
                else -> "Desconocida"
            },
            tempC = tempTenths / 10.0,
            voltageV = voltageMv / 1000.0,
            chargeCounterMah = chargeCounterMah,
            energyCounterMah = energyCounterMah,
            sysfsFullMah = readSysfsFullMah(),
            currentMa = currentMa,
            technology = technology,
            present = present
        )
    }

    /**
     * Capacidad plena desde sysfs (charge_full / fg_fullcapnom), si el
     * teléfono lo deja leer sin root. En la mayoría de Samsung recientes no
     * es accesible: cualquier fallo devuelve null en silencio y se usa el
     * contador de carga de BatteryManager.
     */
    fun readSysfsFullMah(): Int? {
        val bases = try {
            File("/sys/class/power_supply").listFiles()?.map { it.absolutePath }
                ?: listOf("/sys/class/power_supply/battery")
        } catch (e: Exception) {
            listOf("/sys/class/power_supply/battery")
        }
        for (base in bases) {
            for (name in listOf("charge_full", "fg_fullcapnom")) {
                try {
                    val raw = File("$base/$name").readText().trim().toLong()
                    // sysfs reporta µAh; algunos reportan mAh directamente.
                    val mah = if (raw > 50000) raw / 1000 else raw
                    if (mah in 500..20000) return mah.toInt()
                } catch (e: Exception) { /* no accesible en este teléfono */ }
            }
        }
        return null
    }

    fun isScreenOn(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isInteractive
    }

    /** Capacidad de diseño que reporta el teléfono (nominal), si se puede leer. */
    fun designCapacityMah(context: Context): Int? = try {
        val cls = Class.forName("com.android.internal.os.PowerProfile")
        val ctor = cls.getConstructor(Context::class.java)
        val profile = ctor.newInstance(context)
        val method = cls.getMethod("getBatteryCapacity")
        val value = (method.invoke(profile) as? Double)?.toInt()
        if (value != null && value in 500..20000) value else null
    } catch (e: Exception) {
        null
    }

    fun phoneInfo(context: Context): PhoneInfo {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        var thermal = "No disponible"
        var headroomPct: Int? = null
        if (Build.VERSION.SDK_INT >= 29) {
            thermal = when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Normal"
                PowerManager.THERMAL_STATUS_LIGHT -> "Ligero"
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderado"
                PowerManager.THERMAL_STATUS_SEVERE -> "Severo"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Crítico"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergencia"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Apagado por calor"
                else -> "Desconocido"
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val h = pm.getThermalHeadroom(0)
                if (!h.isNaN() && h in 0f..1.5f) {
                    headroomPct = ((1f - h) * 100).toInt().coerceIn(0, 100)
                }
            } catch (e: Exception) { /* no disponible en este teléfono */ }
        }
        return PhoneInfo(
            name = try {
                android.provider.Settings.Global.getString(
                    context.contentResolver, android.provider.Settings.Global.DEVICE_NAME
                ) ?: Build.MODEL
            } catch (e: Exception) { Build.MODEL },
            model = Build.MODEL ?: "Desconocido",
            androidVersion = Build.VERSION.RELEASE ?: "?",
            sdk = Build.VERSION.SDK_INT,
            build = Build.DISPLAY ?: Build.ID ?: "?",
            cpuTempC = readCpuTempC(),
            thermalStatus = thermal,
            thermalHeadroomPercent = headroomPct
        )
    }

    private fun readCpuTempC(): Double? {
        // Muchos teléfonos no dejan leer el sensor de la CPU; si falla, se dice tal cual.
        for (i in 0..12) {
            try {
                val type = File("/sys/class/thermal/thermal_zone$i/type").readText().trim().lowercase()
                if (type.contains("cpu") || type.contains("soc") || type.contains("ap")) {
                    val raw = File("/sys/class/thermal/thermal_zone$i/temp").readText().trim().toDouble()
                    val c = if (raw > 1000) raw / 1000.0 else raw
                    if (c in 0.0..120.0) return c
                }
            } catch (e: Exception) { /* seguir probando */ }
        }
        return null
    }
}

object UsageReader {

    fun hasAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isSystemApp(flags: Int, sourceDir: String?): Boolean {
        if (flags and ApplicationInfo.FLAG_SYSTEM != 0) return true
        if (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0) return true
        val dir = sourceDir ?: return false
        return dir.startsWith("/system/") || dir.startsWith("/system_ext/") ||
            dir.startsWith("/product/") || dir.startsWith("/vendor/") || dir.startsWith("/oem/")
    }

    /**
     * Segundos de pantalla encendida entre [from] y [to] desde los eventos
     * SCREEN_INTERACTIVE / SCREEN_NON_INTERACTIVE del sistema: la misma
     * fuente que usa Samsung para «tiempo de pantalla encendida». Requiere
     * Acceso de uso; sin él (o en Android < 9, donde no existen estos
     * eventos) devuelve null y se sigue con el muestreo del monitor.
     * Los eventos se conservan unos días: para sesiones más viejas no se
     * finge precisión y también devuelve null.
     */
    fun screenOnSeconds(context: Context, from: Long, to: Long, screenOnNow: Boolean): Long? {
        if (Build.VERSION.SDK_INT < 28) return null
        if (from <= 0L || to <= from) return null
        if (to - from > 7L * 24 * 3600_000L) return null
        if (!hasAccess(context)) return null
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val events = try {
            usm.queryEvents(from, to)
        } catch (e: Exception) {
            return null
        } ?: return null
        val screenEvents = mutableListOf<Pair<Long, Boolean>>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE ->
                    screenEvents += event.timeStamp to true
                UsageEvents.Event.SCREEN_NON_INTERACTIVE ->
                    screenEvents += event.timeStamp to false
            }
        }
        // Sin eventos en el tramo, la pantalla no cambió de estado en todo
        // ese tiempo: manda el estado actual. Con eventos, el estado
        // inicial se deduce del primero (ver Calc.screenOnSeconds).
        return if (screenEvents.isEmpty()) {
            Calc.screenOnSeconds(screenEvents, from, to, initialOn = screenOnNow)
        } else {
            Calc.screenOnSeconds(screenEvents, from, to, initialOn = null)
        }
    }

    /** Tiempos por app desde [since]. El consumo se estima después (Calc.estimateApps). */
    fun readApps(
        context: Context, since: Long,
        interval: Int = UsageStatsManager.INTERVAL_DAILY
    ): List<AppUsage> {
        if (!hasAccess(context)) return emptyList()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = try {
            usm.queryUsageStats(interval, since, now)
        } catch (e: Exception) {
            emptyList()
        } ?: emptyList()
        val pm = context.packageManager
        val byPackage = stats.groupBy { it.packageName }
        val result = mutableListOf<AppUsage>()
        for ((pkg, list) in byPackage) {
            if (pkg == context.packageName) continue
            val fgMs = list.sumOf { it.totalTimeInForeground }
            val visibleMs = if (Build.VERSION.SDK_INT >= 29) list.sumOf { it.totalTimeVisible } else fgMs
            val bgMs = (visibleMs - fgMs).coerceAtLeast(0)
            val lastUsed = list.maxOfOrNull { it.lastTimeUsed } ?: 0L
            if (fgMs < 30000 && bgMs < 60000) continue
            val info = try { pm.getApplicationInfo(pkg, 0) } catch (e: Exception) { null }
            val label = info?.let { pm.getApplicationLabel(it).toString() } ?: pkg
            result += AppUsage(
                packageName = pkg,
                label = label,
                fgMinutes = fgMs / 60000,
                bgMinutes = bgMs / 60000,
                lastUsed = lastUsed,
                systemApp = info?.let { isSystemApp(it.flags, it.sourceDir) } ?: true,
                estPercent = 0.0,
                estMah = 0
            )
        }
        return result.sortedByDescending { it.fgMinutes + it.bgMinutes }.take(40)
    }

    /**
     * Apps sin uso desde hace [days] días, con su tamaño total (app +
     * datos + caché) leído de StorageStatsManager: el «costo» de tenerlas
     * olvidadas. Requiere Acceso de uso; sin él devuelve vacío y la UI lo
     * dice. Una app instalada hace menos de [days] días no cuenta como
     * olvidada aunque nunca se haya abierto.
     */
    fun unusedApps(
        context: Context, days: Int, includeSystem: Boolean = false
    ): List<AppUsage> {
        if (!hasAccess(context)) return emptyList()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val since = now - days * 24L * 3600_000L
        val stats = try {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, since, now)
        } catch (e: Exception) { emptyList() } ?: emptyList()
        val usedRecently = stats.filter { it.lastTimeUsed >= since && it.totalTimeInForeground > 0 }
            .map { it.packageName }.toSet()
        val lastUsedByPkg = stats.groupBy { it.packageName }
            .mapValues { (_, list) -> list.maxOfOrNull { it.lastTimeUsed } ?: 0L }
        val pm = context.packageManager
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = try { pm.queryIntentActivities(launch, 0) } catch (e: Exception) { emptyList() }
        val seen = mutableSetOf<String>()
        val result = mutableListOf<AppUsage>()
        for (ri in apps) {
            val pkg = ri.activityInfo.packageName
            if (pkg == context.packageName || !seen.add(pkg)) continue
            if (pkg in usedRecently) continue
            val info = try { pm.getApplicationInfo(pkg, 0) } catch (e: Exception) { null } ?: continue
            val system = isSystemApp(info.flags, info.sourceDir)
            if (system && !includeSystem) continue
            val installedAt = try {
                pm.getPackageInfo(pkg, 0).firstInstallTime
            } catch (e: Exception) { 0L }
            if (installedAt > since) continue
            result += AppUsage(
                packageName = pkg,
                label = pm.getApplicationLabel(info).toString(),
                fgMinutes = 0, bgMinutes = 0,
                lastUsed = lastUsedByPkg[pkg] ?: 0L,
                systemApp = system, estPercent = 0.0, estMah = 0,
                sizeBytes = appSizeBytes(context, pkg)
            )
        }
        return result.sortedBy { it.label.lowercase() }
    }

    /** Tamaño total de una app; 0 si Android no lo deja leer. */
    fun appSizeBytes(context: Context, pkg: String): Long = try {
        val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE)
            as StorageStatsManager
        val stats = ssm.queryStatsForPackage(
            StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle()
        )
        stats.appBytes + stats.dataBytes + stats.cacheBytes
    } catch (e: Exception) {
        0L
    }

    /**
     * App sospechosa de un drenaje en reposo: la que más tiempo visible
     * en segundo plano acumuló desde [since]. Es una estimación basada
     * en tiempo de uso, no una lectura de consumo: la alerta lo etiqueta.
     */
    fun topBackgroundApp(context: Context, since: Long): AppUsage? {
        if (!hasAccess(context)) return null
        val apps = readApps(context, since)
        return apps.filter { it.bgMinutes > 0 }
            .maxByOrNull { it.bgMinutes }
            ?: apps.maxByOrNull { it.fgMinutes + it.bgMinutes }
    }

    fun shizukuInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        true
    } catch (e: Exception) {
        false
    }
}
