package com.baterion.app.data

import android.content.Context
import android.content.Intent
import com.baterion.app.domain.ChargeSessionInfo
import com.baterion.app.domain.Features240
import com.baterion.app.domain.Features266A
import java.util.Calendar

/**
 * Parte Android de las funciones 2.6.6 parte A (2, 3, 5 y 9). La
 * decisión vive en [Features266A] (pura y probada); aquí solo se lee
 * el estado real, se pide el cambio por los mecanismos que ya
 * existen y se devuelve lo que el sistema confirmó. Nada fingido:
 *
 *  (2) No molestar de noche reusa [Features260Data.setDnd] /
 *      [Features260Data.isDndOn] / el acceso a No molestar que el
 *      usuario concede a mano. Sin acceso se devuelve SIN_ACCESO.
 *  (3) Wakelocks reales vía [WakelockReader.read] (Shizuku); sin
 *      Shizuku listo o sin datos, estimación etiquetada desde
 *      [UsageReader.readApps] si hay Acceso de uso; si no hay
 *      ninguna de las dos, lista vacía y se dice por qué.
 *  (5) y (9) no leen la base de datos: quien integra pasa el
 *      historial que ya tiene (`dao.chargeSessionsOnce()` /
 *      `dao.readingsOnce()` convertidos), igual que hace la UI.
 *
 * LISTA BLANCA: ninguna función de esta parte necesita comandos
 * nuevos en `WakelockUserService.runWhitelisted`. Los wakelocks ya
 * se leen por `wakelockDump()` y No molestar no usa shell.
 */
object Features266AData {

    // ===============================================================
    // (2) No molestar al cargar de noche
    // ===============================================================

    /** ¿El usuario concedió a Baterion el acceso a No molestar? */
    fun dndAccessGranted(context: Context): Boolean =
        Features260Data.dndAccessGranted(context)

    /** Intent a la pantalla del sistema de acceso a No molestar. */
    fun dndAccessSettingsIntent(): Intent =
        Features260Data.dndAccessSettingsIntent()

    data class DndNightResult(
        val decision: Features266A.DndNightDecision,
        /** Estado de sesión a guardar (codificado) tras aplicar. */
        val sessionEncoded: String,
        /** Resultado real del cambio; null si no hubo que tocar nada. */
        val dndResult: Features260Data.DndResult?,
        val detail: String
    )

    /**
     * Evalúa y aplica en un paso, como hace Repository con el modo
     * avión y el DND por batería baja. [sessionEncoded] es el estado
     * guardado de ESTA función (separado del `dndAppliedByUs` de
     * batería baja) y [otherOwnerApplied] ese otro estado, para que
     * las dos funciones no se pisen. Devuelve el nuevo estado a
     * guardar en [DndNightResult.sessionEncoded]: solo se marca
     * aplicado si el sistema confirmó, y al restaurar/olvidar se
     * limpia solo si el cambio quedó confirmado (o ya no era
     * nuestro).
     */
    fun evaluateDndNight(
        context: Context,
        enabled: Boolean,
        pluggedIn: Boolean,
        startMinute: Int,
        endMinute: Int,
        sessionEncoded: String?,
        otherOwnerApplied: Boolean = false,
        nowMinute: Int = currentMinute()
    ): DndNightResult {
        val session = Features266A.decodeDndNightSession(sessionEncoded)
        val decision = Features266A.dndNightDecision(
            enabled = enabled,
            pluggedIn = pluggedIn,
            nowMinute = nowMinute,
            startMinute = startMinute,
            endMinute = endMinute,
            appliedByUs = session.appliedByUs,
            currentlyOn = Features260Data.isDndOn(context),
            otherOwnerApplied = otherOwnerApplied
        )
        return when (decision.action) {
            Features266A.DndNightAction.ACTIVAR -> {
                val r = Features260Data.setDnd(context, on = true)
                val newSession = if (r.appliedByUs) {
                    Features266A.DndNightSession(
                        appliedByUs = true,
                        previousFilter = r.previousFilter
                    )
                } else {
                    Features266A.DndNightSession(false, null)
                }
                DndNightResult(
                    decision = decision,
                    sessionEncoded = Features266A
                        .encodeDndNightSession(newSession),
                    dndResult = r,
                    detail = when (r.status) {
                        Features260Data.DndStatus.CONFIRMADO ->
                            "No molestar puesto al cargar de noche; " +
                                "se quitará al desconectar o al " +
                                "terminar el horario."
                        Features260Data.DndStatus.SIN_ACCESO ->
                            "Falta el acceso a No molestar: " +
                                "concédelo a Baterion en los ajustes " +
                                "del sistema para usar esta función."
                        Features260Data.DndStatus.YA_ESTABA ->
                            "No molestar ya estaba puesto; no se tocó."
                        else ->
                            "El teléfono no confirmó No molestar; " +
                                "no se da por puesto."
                    }
                )
            }
            Features266A.DndNightAction.RESTAURAR -> {
                val r = Features260Data.setDnd(
                    context, on = false,
                    previousFilter = session.previousFilter
                )
                val cleared = r.status ==
                    Features260Data.DndStatus.CONFIRMADO ||
                    r.status == Features260Data.DndStatus.YA_ESTABA
                DndNightResult(
                    decision = decision,
                    // Si no se confirmó, se conserva la sesión para
                    // reintentar en la siguiente pasada del monitor:
                    // nunca se olvida un No molestar puesto por
                    // nosotros sin haberlo quitado.
                    sessionEncoded = if (cleared) {
                        Features266A.encodeDndNightSession(
                            Features266A.DndNightSession(false, null)
                        )
                    } else {
                        Features266A.encodeDndNightSession(session)
                    },
                    dndResult = r,
                    detail = if (cleared) {
                        decision.text
                    } else {
                        "No se pudo quitar el No molestar que puso " +
                            "Baterion (${r.detail}); se reintentará."
                    }
                )
            }
            Features266A.DndNightAction.OLVIDAR -> DndNightResult(
                decision = decision,
                sessionEncoded = Features266A.encodeDndNightSession(
                    Features266A.DndNightSession(false, null)
                ),
                dndResult = null,
                detail = decision.text
            )
            Features266A.DndNightAction.SIN_CAMBIO -> DndNightResult(
                decision = decision,
                sessionEncoded = Features266A
                    .encodeDndNightSession(session),
                dndResult = null,
                detail = decision.text
            )
        }
    }

    private fun currentMinute(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 +
            cal.get(Calendar.MINUTE)
    }

    // ===============================================================
    // (3) Una app despierta mucho el teléfono
    // ===============================================================

    /**
     * ID propio, fuera del 2001–2020 de Repository y del 2601/4001.
     * 2662 porque 2661 lo usa la parte B (ID_BACKUP_FAILURE).
     */
    const val ID_WAKE_ALERT = 2662

    data class WakeCheck(
        /** REAL_SHIZUKU o ESTIMADO_USO; null si no se pudo mirar. */
        val source: Features266A.WakeSource?,
        val suspects: List<Features266A.WakeSuspect>,
        /** Estado de Shizuku cuando se intentó la vía real. */
        val wakelockState: WakelockState,
        val unattributedLocks: Int = 0,
        val detail: String
    )

    /**
     * Busca apps que despiertan mucho: primero wakelocks reales con
     * Shizuku (dueño resuelto a paquete/nombre vía PackageManager
     * cuando el UID lo permite); si Shizuku no está listo o no dio
     * datos, estimación etiquetada por tiempo en segundo plano de
     * las últimas 24 h si hay Acceso de uso. Sin ninguna vía,
     * [WakeCheck.source] null y lista vacía: no se acusa a nadie
     * sin datos.
     */
    suspend fun checkWakeSuspects(
        context: Context,
        thresholdMinutes: Long = Features266A.WAKE_THRESHOLD_MINUTES,
        estimatedThresholdBgMinutes: Long =
            Features266A.WAKE_ESTIMATED_BG_MINUTES,
        now: Long = System.currentTimeMillis()
    ): WakeCheck {
        val result = WakelockReader.read(context)
        if (result.state == WakelockState.LISTO &&
            result.wakelocks.isNotEmpty()
        ) {
            val analysis = Features266A.analyzeWakelocks(
                wakelocks = result.wakelocks,
                thresholdMinutes = thresholdMinutes,
                labelForOwner = { owner -> resolveOwner(context, owner) }
            )
            return WakeCheck(
                source = Features266A.WakeSource.REAL_SHIZUKU,
                suspects = analysis.suspects,
                wakelockState = result.state,
                unattributedLocks = analysis.unattributedLocks,
                detail = if (analysis.suspects.isEmpty()) {
                    "Ninguna app supera " +
                        "${analysis.thresholdMinutes} min de wakelock " +
                        "desde la última carga (lectura real con " +
                        "Shizuku)."
                } else {
                    "Wakelocks reales leídos con Shizuku desde la " +
                        "última carga."
                }
            )
        }
        if (UsageReader.hasAccess(context)) {
            val apps = UsageReader.readApps(context, now - 24L * 3600_000L)
            val suspects = Features266A.analyzeEstimatedWake(
                apps, estimatedThresholdBgMinutes
            )
            return WakeCheck(
                source = Features266A.WakeSource.ESTIMADO_USO,
                suspects = suspects,
                wakelockState = result.state,
                detail = "Sin wakelocks reales (Shizuku: " +
                    "${result.state}): estimación por tiempo en " +
                    "segundo plano de las últimas 24 h, etiquetada " +
                    "como estimación."
            )
        }
        return WakeCheck(
            source = null,
            suspects = emptyList(),
            wakelockState = result.state,
            detail = "No se puede mirar quién despierta el teléfono: " +
                "activa Shizuku y autoriza a Baterion para los " +
                "wakelocks reales, o concede el Acceso de uso para " +
                "una estimación por tiempo en segundo plano."
        )
    }

    /**
     * Dueño de dumpsys → (paquete, nombre visible). Solo si el UID
     * resuelve a un paquete real; si no, (null, null) y la lógica
     * muestra el dueño crudo sin inventar un nombre.
     */
    private fun resolveOwner(
        context: Context,
        owner: String
    ): Pair<String?, String?> {
        val uid = Features266A.ownerUid(owner) ?: return null to null
        val pm = context.packageManager
        val pkg = try {
            pm.getPackagesForUid(uid)?.firstOrNull()
        } catch (e: Exception) {
            null
        } ?: return null to null
        if (pkg == context.packageName) return pkg to "Baterion"
        val label = try {
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        } catch (e: Exception) {
            null
        }
        return pkg to label
    }

    /**
     * Publica el aviso de una sospechosa reusando [AlertNotifier]
     * (canal de alertas, sin badge, llega al reloj). Quien integra
     * decide antes con [Features266A.shouldAlertWake] y marca el
     * historial solo tras publicar.
     */
    fun showWakeAlert(context: Context, suspect: Features266A.WakeSuspect) {
        AlertNotifier.show(
            context,
            AlertEvent(
                id = ID_WAKE_ALERT,
                title = "Una app despierta mucho tu teléfono: " +
                    suspect.label,
                text = suspect.text,
                urgent = false
            )
        )
    }

    // ===============================================================
    // (5) Cargador lento contra tu mejor carga
    // ===============================================================

    /**
     * Evaluación con la lectura actual del teléfono. [history] es el
     * historial de sesiones de carga que ya tiene quien integra
     * (`dao.chargeSessionsOnce()` convertido a [ChargeSessionInfo],
     * como hace MainViewModel); [chargeStartTime]/[chargeStartLevel]
     * salen del estado del monitor para el ritmo real de esta carga
     * (≥15 min y ≥1 punto, igual que la UI); [wattsSamples] pueden
     * ser las muestras de la sesión (p. ej. las de cargador
     * inestable) para juzgar por mediana y no por un instante.
     */
    fun assessSlowCharge(
        context: Context,
        history: List<ChargeSessionInfo>,
        chargeStartTime: Long = 0L,
        chargeStartLevel: Int = 0,
        targetPct: Int = 100,
        wattsSamples: List<Double> = emptyList(),
        now: Long = System.currentTimeMillis()
    ): Features266A.SlowChargeAssessment {
        val snap = BatteryReader.read(context)
        val rate = if (snap.pluggedIn && chargeStartTime > 0L) {
            val mins = (now - chargeStartTime) / 60000L
            val gained = snap.level - chargeStartLevel
            if (mins >= 15 && gained >= 1) gained / (mins / 60.0) else null
        } else {
            null
        }
        return Features266A.slowChargeAssessment(
            pluggedIn = snap.pluggedIn,
            level = snap.level,
            targetPct = targetPct,
            currentWatts = snap.watts,
            wattsSamples = wattsSamples,
            currentRatePerHour = rate,
            currentTempC = snap.tempC,
            history = history
        )
    }

    // ===============================================================
    // (9) Salud que baja rápido en un mes
    // ===============================================================

    /**
     * Evaluación desde las lecturas firmes guardadas: [readingsMah]
     * es (instante, mAh al 100%) de `dao.readingsOnce()` y
     * [capacityMah] la capacidad original configurada. Sin capacidad
     * válida no hay porcentaje que inventar: SIN_DATOS.
     */
    fun assessHealthDrop(
        readingsMah: List<Pair<Long, Int>>,
        capacityMah: Int,
        now: Long = System.currentTimeMillis()
    ): Features266A.HealthDrop266 {
        if (capacityMah <= 0) {
            return Features266A.healthDrop266(emptyList(), now)
        }
        val readings = readingsMah.mapNotNull { (time, mah) ->
            val pct = mah * 100.0 / capacityMah
            if (mah > 0 && pct in 1.0..100.0) {
                Features240.HealthReading(time, pct)
            } else {
                null
            }
        }
        return Features266A.healthDrop266(readings, now)
    }
}
