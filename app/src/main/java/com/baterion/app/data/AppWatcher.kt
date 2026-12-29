package com.baterion.app.data

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.baterion.app.domain.AppWatcher275
import com.baterion.app.domain.Calc
import com.baterion.app.domain.Features260Extra
import com.baterion.app.domain.Prefs
import kotlinx.coroutines.flow.first

/**
 * Vigilante de apps gastonas (2.7.5): revisión periódica desde el
 * tick del monitor. Detecta por tiempo de uso (estimación, no mAh
 * exactos) y, con Shizuku listo, restringe el fondo de verdad
 * (cubo restringido + appops RUN_IN_BACKGROUND ignore) verificando
 * por lectura de vuelta. Sin Shizuku solo avisa y guía a los
 * ajustes de Samsung. Todo queda en el registro para reactivar.
 */
object AppWatcher {

    private const val PREFS = "baterion_app_watcher"
    private const val KEY_LAST_CHECK = "last_check_at"
    private const val CHECK_EVERY_MS = 30L * 60_000L
    const val ALERT_ID = 2021

    /** Paquetes críticos del teléfono: inicio, teclado, SMS, teléfono. */
    fun criticalPackages(context: Context): Set<String> {
        val out = AppWatcher275.KNOWN_CRITICAL.toMutableSet()
        out += context.packageName
        runCatching {
            val home = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
            context.packageManager.resolveActivity(home, 0)
                ?.activityInfo?.packageName?.let { out += it }
        }
        runCatching {
            Settings.Secure.getString(
                context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
            )?.substringBefore("/")?.let { out += it }
        }
        runCatching {
            android.provider.Telephony.Sms.getDefaultSmsPackage(context)
                ?.let { out += it }
        }
        runCatching {
            val tm = context.getSystemService(Context.TELECOM_SERVICE)
                as android.telecom.TelecomManager
            tm.defaultDialerPackage?.let { out += it }
        }
        return out
    }

    /**
     * Una revisión. Devuelve alertas a mostrar. Con el vigilante
     * apagado, sin Acceso de uso o antes de tiempo, no hace nada.
     * Enchufado no restringe (solo avisa): no hay prisa por ahorrar
     * mientras carga y así no rompe nada a mitad de carga.
     */
    suspend fun check(
        context: Context,
        prefs: Prefs,
        pluggedIn: Boolean,
        now: Long = System.currentTimeMillis()
    ): List<AlertEvent> {
        if (!prefs.appWatcherOn) return emptyList()
        val rp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (now - rp.getLong(KEY_LAST_CHECK, 0L) < CHECK_EVERY_MS) {
            return emptyList()
        }
        rp.edit().putLong(KEY_LAST_CHECK, now).commit()
        if (!UsageReader.hasAccess(context)) return emptyList()

        val log = AppWatcher275.decodeLog(prefs.appWatcherLog)
        val apps = UsageReader.readApps(context, now - 24L * 3600_000L)
        val candidates = AppWatcher275.candidates(
            apps = apps,
            bgThresholdMinutes = prefs.appWatcherBgMinutes,
            screenThresholdMinutes = prefs.appWatcherScreenMinutes,
            whitelist = AppWatcher275.decodeWhitelist(
                prefs.appWatcherWhitelist
            ),
            critical = criticalPackages(context),
            foregroundPackage = HzControl.foregroundPackage(context),
            now = now
        ).filter { !AppWatcher275.recentlyHandled(log, it.packageName, now) }
        if (candidates.isEmpty()) return emptyList()

        val shizukuReady = WakelockReader.state(context) == WakelockState.LISTO
        val newEntries = mutableListOf<AppWatcher275.Entry>()
        val alerts = mutableListOf<AlertEvent>()
        for (candidate in candidates) {
            val entry = if (shizukuReady && !pluggedIn) {
                restrict(context, candidate, now)
            } else {
                AppWatcher275.Entry(
                    packageName = candidate.packageName,
                    label = candidate.label,
                    atMs = now,
                    reason = candidate.reason,
                    fgMinutes = candidate.fgMinutes,
                    bgMinutes = candidate.bgMinutes,
                    bucketBefore = null,
                    state = AppWatcher275.EntryState.AVISADA,
                    detail = if (pluggedIn) {
                        "Enchufado: solo aviso, no se restringió."
                    } else {
                        "Sin Shizuku: solo aviso y guía."
                    }
                )
            }
            newEntries += entry
            alerts += AlertEvent(
                ALERT_ID,
                when (entry.state) {
                    AppWatcher275.EntryState.RESTRINGIDA ->
                        "App gastona restringida: ${candidate.label}"
                    AppWatcher275.EntryState.FALLO ->
                        "App gastona sin restringir: ${candidate.label}"
                    else -> "App gastona detectada: ${candidate.label}"
                },
                candidate.describe() + " " + when (entry.state) {
                    AppWatcher275.EntryState.RESTRINGIDA ->
                        "Baterion restringió su segundo plano " +
                            "(reposo profundo) y lo verificó. " +
                            "Reactívala en Drenaje → Vigilante si " +
                            "necesitas sus avisos."
                    AppWatcher275.EntryState.FALLO ->
                        "Se intentó restringir su fondo pero el " +
                            "sistema no lo confirmó; no se da por hecho."
                    else ->
                        if (pluggedIn) {
                            "Estás enchufado: no se restringió. Al " +
                                "desenchufar, el vigilante la revisa."
                        } else {
                            "Sin Shizuku no se puede desactivar sola: " +
                                "actívalo o hazlo en Ajustes → " +
                                "Cuidado del dispositivo → Batería → " +
                                "Límites de uso en segundo plano."
                        }
                },
                urgent = false
            )
        }
        val store = PrefsStore(context)
        store.update {
            it.copy(
                appWatcherLog = AppWatcher275.encodeLog(newEntries + log)
            )
        }
        return alerts
    }

    /** Restringe el fondo y verifica por lectura de vuelta. */
    private suspend fun restrict(
        context: Context,
        candidate: AppWatcher275.Candidate,
        now: Long
    ): AppWatcher275.Entry {
        val bucketBefore = AppSaving260.readBucket(
            context, candidate.packageName
        )
        val bucketResult = AppSaving260.apply(
            context, candidate.packageName,
            Features260Extra.StandbyBucket.RESTRICTED
        )
        val appopsOk = setRunInBackground(
            context, candidate.packageName, ignore = true
        )
        val ok = bucketResult.state == AppSaving260.State.APLICADO
        return AppWatcher275.Entry(
            packageName = candidate.packageName,
            label = candidate.label,
            atMs = now,
            reason = candidate.reason,
            fgMinutes = candidate.fgMinutes,
            bgMinutes = candidate.bgMinutes,
            bucketBefore = bucketBefore?.shellName,
            state = if (ok) {
                AppWatcher275.EntryState.RESTRINGIDA
            } else {
                AppWatcher275.EntryState.FALLO
            },
            detail = bucketResult.message +
                if (appopsOk) {
                    " Fondo por appops: ignorado y verificado."
                } else {
                    " Appops de fondo no confirmado."
                }
        )
    }

    /**
     * Reactiva una app restringida: cubo anterior (o activo) +
     * appops allow, verificado. Marca el registro y devuelve el
     * texto honesto para la UI.
     */
    suspend fun reactivate(context: Context, packageName: String): String {
        val store = PrefsStore(context)
        val prefs = store.prefs.first()
        val log = AppWatcher275.decodeLog(prefs.appWatcherLog)
        val entry = log.firstOrNull {
            it.packageName == packageName &&
                it.state == AppWatcher275.EntryState.RESTRINGIDA
        }
        if (WakelockReader.state(context) != WakelockState.LISTO) {
            return "Hace falta Shizuku activo y autorizado para " +
                "reactivarla desde aquí. También puedes hacerlo en " +
                "Ajustes → Cuidado del dispositivo → Batería → " +
                "Límites de uso en segundo plano."
        }
        val targetBucket = entry?.bucketBefore
            ?.let { Features260Extra.StandbyBucket.fromShellName(it) }
            ?: Features260Extra.StandbyBucket.ACTIVE
        val bucketResult = AppSaving260.apply(
            context, packageName, targetBucket
        )
        val appopsOk = setRunInBackground(context, packageName, ignore = false)
        val ok = bucketResult.state == AppSaving260.State.APLICADO
        if (ok && entry != null) {
            val updated = log.map {
                if (it == entry) {
                    it.copy(
                        state = AppWatcher275.EntryState.REACTIVADA,
                        detail = "Reactivada por ti."
                    )
                } else it
            }
            store.update {
                it.copy(appWatcherLog = AppWatcher275.encodeLog(updated))
            }
        }
        return if (ok) {
            "${entry?.label ?: packageName} reactivada: reposo " +
                "«${targetBucket.label}» verificado" +
                if (appopsOk) " y fondo permitido." else
                    ", pero el fondo por appops no se confirmó."
        } else {
            "No se pudo confirmar la reactivación: " +
                bucketResult.message
        }
    }

    /** appops RUN_IN_BACKGROUND con lectura de vuelta. */
    private suspend fun setRunInBackground(
        context: Context,
        packageName: String,
        ignore: Boolean
    ): Boolean {
        if (!Features260Extra.isValidPackageName(packageName)) return false
        val mode = if (ignore) "ignore" else "allow"
        val out = WakelockReader.shell(
            context, "appops set $packageName RUN_IN_BACKGROUND $mode"
        )
        if (out.startsWith("ERROR")) return false
        val back = WakelockReader.shell(
            context, "appops get $packageName RUN_IN_BACKGROUND"
        )
        // Salida típica: "RUN_IN_BACKGROUND: ignore" o "No operations".
        return if (ignore) {
            back.contains("ignore", ignoreCase = true)
        } else {
            !back.contains("ignore", ignoreCase = true) &&
                !back.startsWith("ERROR")
        }
    }

    /** Resumen simple para la UI, con estimación etiquetada. */
    fun summaryText(prefs: Prefs): String {
        if (!prefs.appWatcherOn) {
            return "Apagado. Al activarlo, Baterion vigila apps con " +
                "mucho tiempo en segundo plano o en pantalla " +
                "(estimación por tiempo de uso, no mAh exactos)."
        }
        val restricted = AppWatcher275.decodeLog(prefs.appWatcherLog)
            .count { it.state == AppWatcher275.EntryState.RESTRINGIDA }
        return "Activo: fondo ≥ ${Calc.fmtDuration(
            prefs.appWatcherBgMinutes.toLong()
        )} o pantalla ≥ ${Calc.fmtDuration(
            prefs.appWatcherScreenMinutes.toLong()
        )} en 24 h. Restringidas ahora: $restricted."
    }
}
