package com.baterion.app.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.baterion.app.db.BaterionDb
import com.baterion.app.db.ChargeSessionEnt
import com.baterion.app.db.LevelSample
import com.baterion.app.db.NightReportEnt
import com.baterion.app.db.UseSessionEnt
import com.baterion.app.domain.ChargeSessionInfo
import com.baterion.app.domain.Features266B
import com.baterion.app.domain.LevelPoint
import com.baterion.app.domain.NightReport
import com.baterion.app.domain.Profiles250
import com.baterion.app.domain.UseSessionInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Parte Android de la parte B de la 2.6.6. La lógica y los planes
 * viven en [Features266B] (puros y probados); aquí solo se lee el
 * estado real, se ejecuta con lo que ya existe y se confirma por
 * lectura de vuelta. Lo que no se confirma se dice: ningún
 * resultado afirma un cambio que el sistema no confirmó.
 *
 * Reutilización, sin duplicar:
 *  - Historial por día: lee las tablas existentes vía DAO
 *    (muestras podadas a 30 días; 60 sesiones de carga/uso y 30
 *    noches como mucho, que es lo que el DAO expone).
 *  - Prueba guiada: nivel/enchufe de [BatteryReader] y muestras
 *    del DAO para juzgar pantalla/enchufe durante la prueba.
 *  - Viaje un toque: límite al 100 % con el mecanismo temporal
 *    existente ([Mods250.setLimitTempDisabled], el que
 *    Repository.ensureChargeLimit respeta; reescribir el umbral a
 *    mano pelearía con la reaplicación), radios con
 *    [RadioControl.applyPlan] (Shizuku, confirmación por lectura)
 *    y sincronización con ContentResolver directo — a propósito
 *    NO Mods250.applyMasterSync, porque ese guarda su propio
 *    original «sync_before» para perfiles/ultra y mezclar
 *    originales dejaría restauraciones cruzadas.
 *  - Copia SAF verificada: escribe con
 *    [Backup250.writeBackupToUri] y lee de vuelta el mismo URI
 *    parseando con [Backup250.parseBackup]; el juicio, el
 *    historial y cuándo avisar son de [Features266B].
 *
 * Persistencia: este archivo NO crea claves ni campos. Quien
 * integra guarda donde decida (campos nuevos de Prefs/SessionState
 * o el almacén de Mods) las cadenas codificadas que devuelven
 * estas funciones: estado de la prueba guiada, mediciones
 * antes/después, estado previo del viaje, historial de copias y
 * último aviso de copia. En el viaje, el estado previo se entrega
 * a `persistState` ANTES de tocar nada y otra vez recortado a lo
 * confirmado: si la app muere a mitad, queda foto para restaurar.
 */
object Features266BData {

    // ================================================================
    // (4) Historial de carga por día
    // ================================================================

    /**
     * Historial de los últimos [daysBack] días desde la base
     * existente. Las sesiones vienen acotadas por el DAO (60/60/30)
     * y las muestras se podan a 30 días: días viejos sin datos
     * pueden ser «ya no consta», y [Features266B.DayChargeHistory.hasData]
     * lo distingue de un cero real.
     */
    suspend fun dayHistory(
        context: Context,
        daysBack: Int = 14,
        nowMs: Long = System.currentTimeMillis()
    ): List<Features266B.DayChargeHistory> {
        val dao = BaterionDb.get(context).dao()
        val since = nowMs - daysBack.coerceIn(1, 366).toLong() * 86400000L -
            86400000L
        return Features266B.chargeHistoryByDay(
            charges = dao.chargeSessionsOnce().map { it.toInfo() },
            uses = dao.useSessions().first().map { it.toInfo() },
            nights = dao.nightReportsOnce().map { it.toInfo() },
            samples = dao.samplesSinceOnce(since).map { it.toPoint() },
            daysBack = daysBack,
            nowMs = nowMs
        )
    }

    fun ChargeSessionEnt.toInfo(): ChargeSessionInfo = ChargeSessionInfo(
        start = start, end = end, fromLevel = fromLevel,
        toLevel = toLevel, maxWatts = maxWatts, maxTempC = maxTempC,
        estCapacityMah = estCapacityMah
    )

    fun UseSessionEnt.toInfo(): UseSessionInfo = UseSessionInfo(
        start = start, end = end, fromLevel = fromLevel,
        toLevel = toLevel, screenOnMin = screenOnMin,
        perHour = perHour, screenPerFullChargeMin = screenPerFullChargeMin
    )

    fun NightReportEnt.toInfo(): NightReport = NightReport(
        start = start, end = end, fromLevel = fromLevel,
        toLevel = toLevel, perHour = perHour
    )

    /** Ojo: LevelSample.charging guarda «enchufado» (pluggedIn). */
    fun LevelSample.toPoint(): LevelPoint = LevelPoint(
        time = time, level = level, screenOn = screenOn,
        charging = charging
    )

    // ================================================================
    // (8) Prueba guiada de drenaje
    // ================================================================

    /** Muestras del periodo de la prueba, ya juzgadas en crudo. */
    suspend fun duringStats(
        context: Context,
        startMs: Long,
        endMs: Long
    ): Features266B.DuringStats {
        val dao = BaterionDb.get(context).dao()
        val samples = dao.samplesSinceOnce(startMs)
            .map { it.toPoint() }
        return Features266B.duringStats(samples, startMs, endMs)
    }

    /**
     * Empieza la prueba con el nivel/enchufe reales de ahora. El
     * estado devuelto lo guarda quien integra
     * ([Features266B.encodeGuidedState]).
     */
    fun startGuidedNow(
        context: Context,
        slot: Features266B.DrainSlot,
        stepsDone: Set<Features266B.GuidedStep>,
        nowMs: Long = System.currentTimeMillis()
    ): Features266B.GuidedStartResult {
        val snap = BatteryReader.read(context)
        return Features266B.startGuided(
            nowMs = nowMs, level = snap.level,
            pluggedIn = snap.pluggedIn, slot = slot, stepsDone = stepsDone
        )
    }

    /** Progreso en vivo para la UI (nivel real + muestras). */
    suspend fun guidedProgressNow(
        context: Context,
        state: Features266B.GuidedDrainState,
        config: Features266B.GuidedDrainConfig =
            Features266B.GuidedDrainConfig(),
        nowMs: Long = System.currentTimeMillis()
    ): Features266B.GuidedProgress {
        val snap = BatteryReader.read(context)
        val during = if (state.running) {
            duringStats(context, state.startedAtMs, nowMs)
        } else null
        return Features266B.guidedProgress(
            state, nowMs, snap.level, during, config
        )
    }

    /**
     * Termina la prueba: nivel real de ahora y juicio con las
     * muestras del periodo. La medición (si válida) la guarda
     * quien integra con [Features266B.encodeMeasurement] en el
     * hueco de su [Features266B.DrainSlot].
     */
    suspend fun finishGuidedNow(
        context: Context,
        state: Features266B.GuidedDrainState,
        config: Features266B.GuidedDrainConfig =
            Features266B.GuidedDrainConfig(),
        nowMs: Long = System.currentTimeMillis()
    ): Features266B.GuidedFinishResult {
        val snap = BatteryReader.read(context)
        val during = if (state.running) {
            duringStats(context, state.startedAtMs, nowMs)
        } else null
        return Features266B.finishGuided(
            state, nowMs, snap.level, during, config
        )
    }

    // ================================================================
    // (10) Modo viaje de un toque reversible
    // ================================================================

    /**
     * Resultado de entrar/salir. [stateEncoded] es lo que debe
     * quedar guardado tras la operación (null = viaje apagado y
     * restaurado); [fullyConfirmed] false significa que algo no se
     * confirmó y el mensaje lo detalla paso a paso.
     */
    data class TravelApplyResult(
        val ok: Boolean,
        val fullyConfirmed: Boolean,
        val stateEncoded: String?,
        val messages: List<String>,
        val radioResults: List<RadioControl.RadioResult> = emptyList(),
        /** Límite confirmado por lectura; null = el teléfono no
         *  expone el limitador (carga al 100 % de por sí). */
        val limitConfirmed: Boolean? = null,
        val syncConfirmed: Boolean? = null
    ) {
        val message: String get() = messages.joinToString(" ")
    }

    /** true si hay un viaje activo guardado (estado decodificable). */
    fun isTravelOneTouchOn(encodedState: String?): Boolean =
        Features266B.TravelPreviousState.decode(encodedState) != null

    /**
     * Entra en modo viaje de un toque.
     *
     * [existingEncodedState] es el estado guardado actual: si ya
     * hay viaje activo no se entra otra vez (se pisaría la foto del
     * estado previo original). [persistState] guarda la cadena que
     * se le pase; se llama ANTES de tocar nada con la foto previa
     * completa y después con la foto recortada a lo confirmado.
     *
     * Orden: foto → pausar «reactivar al desconectar» → límite al
     * 100 % (mecanismo temporal) → radios/datos (Shizuku) →
     * sincronización. Cada paso se confirma por lectura; lo que
     * falle se dice y NO entra en la foto a restaurar.
     */
    suspend fun enableTravelOneTouch(
        context: Context,
        config: Features266B.TravelOneTouchConfig =
            Features266B.TravelOneTouchConfig(),
        existingEncodedState: String? = null,
        nowMs: Long = System.currentTimeMillis(),
        persistState: suspend (String?) -> Unit
    ): TravelApplyResult {
        if (isTravelOneTouchOn(existingEncodedState)) {
            return TravelApplyResult(
                ok = false, fullyConfirmed = false,
                stateEncoded = existingEncodedState,
                messages = listOf(
                    "El modo viaje ya está activo; sal de él antes de " +
                        "volver a entrar para no perder el estado previo."
                )
            )
        }
        val store = PrefsStore(context)
        val prefs = store.prefs.first()
        val currentRadio = RadioControl.readStateWithShell(
            context, prefs.radioSlot
        )
        val syncNow = masterSync()
        val sys = ChargeLimit.read(context)
        val limitTempNow = Mods250.limitTempDisabled(context)
        val plan = Features266B.planTravelOn(
            config = config,
            currentRadio = currentRadio,
            syncEnabled = syncNow,
            limitTempDisabledNow = limitTempNow,
            shizukuReady = WakelockReader.state(context) ==
                WakelockState.LISTO
        )
        var previous = Features266B.TravelPreviousState(
            startedAtMs = nowMs,
            config = config,
            limitTempDisabledBefore = limitTempNow,
            limitReactivateOnUnplugBefore = prefs.limitReactivateOnUnplug,
            chargeLimitOnBefore = prefs.chargeLimitOn,
            chargeLimitPctBefore = prefs.chargeLimitPct,
            rechargePctBefore = prefs.rechargeLevelPct,
            sysProtectBefore = sys.protectBattery,
            sysThresholdBefore = sys.threshold,
            sysRechargeBefore = sys.rechargeLevel,
            manualProfileIdBefore = prefs.manualProfileId,
            radioPrevious = plan.radioPlan.previousToSave,
            syncBefore = syncNow
        )
        // Foto guardada ANTES de tocar nada.
        persistState(previous.encode())

        val messages = mutableListOf<String>()
        messages += Features266B.travelContextWarnings(
            manualProfileId = prefs.manualProfileId,
            ultraOn = prefs.ultraOn,
            modsMasterOn = prefs.modsMasterOn,
            limitReactivateOnUnplug = prefs.limitReactivateOnUnplug
        )
        messages += plan.warnings

        if (prefs.limitReactivateOnUnplug) {
            store.update { it.copy(limitReactivateOnUnplug = false) }
        }

        // Límite al 100 % con el mecanismo temporal existente.
        var limitConfirmed: Boolean?
        if (limitTempNow) {
            limitConfirmed = ChargeLimit.read(context).protectBattery
                ?.let { it != 1 }
            messages += "El límite ya estaba desactivado " +
                "temporalmente: se deja así durante el viaje y al " +
                "salir seguirá desactivado, como estaba."
        } else {
            messages += Mods250.setLimitTempDisabled(context, true)
            val after = ChargeLimit.read(context)
            limitConfirmed = after.protectBattery?.let { it != 1 }
            if (after.protectBattery == null) {
                messages += "Este teléfono no expone el limitador de " +
                    "Samsung: carga hasta el 100 % sin límite que quitar."
            }
        }

        // Radios/datos vía Shizuku, confirmadas por lectura.
        val session = RadioControl.applyPlan(
            context, plan.radioPlan, prefs.radioSlot
        )
        messages += session.results.map { it.detail }
        val confirmedKinds = session.results
            .filter { it.confirmed }.map { it.kind }.toSet()
        previous = previous.copy(
            radioPrevious = Features266B.confirmedRadioPrevious(
                before = currentRadio,
                plan = plan.radioPlan,
                confirmedKinds = confirmedKinds
            )
        )
        persistState(previous.encode())

        // Sincronización automática.
        var syncConfirmed: Boolean? = null
        if (config.syncOff && syncNow == true) {
            syncConfirmed = setMasterSync(false)
            messages += if (syncConfirmed == true) {
                "Sincronización automática desactivada y confirmada; " +
                    "correo y copias pueden llegar tarde."
            } else {
                "No se pudo confirmar la desactivación de la " +
                    "sincronización automática."
            }
            if (syncConfirmed != true) {
                // No se cambió (o no consta): al salir no hay nada
                // que restaurar de sincronización.
                previous = previous.copy(syncBefore = null)
                persistState(previous.encode())
            }
        }

        val fully = limitConfirmed != false &&
            session.results.all { it.confirmed } &&
            plan.skippedUnknown.isEmpty() &&
            syncConfirmed != false
        return TravelApplyResult(
            ok = true,
            fullyConfirmed = fully,
            stateEncoded = previous.encode(),
            messages = messages.filter { it.isNotBlank() },
            radioResults = session.results,
            limitConfirmed = limitConfirmed,
            syncConfirmed = syncConfirmed
        )
    }

    /**
     * Sale del modo viaje restaurando la foto guardada. Si algo no
     * se confirma, el estado guardado se conserva entero (reintentar
     * es idempotente: lo ya restaurado no genera acción) y
     * [TravelApplyResult.stateEncoded] lo devuelve para seguir
     * guardado; solo con todo confirmado se entrega null a
     * [persistState] y se restaura «reactivar al desconectar».
     */
    suspend fun disableTravelOneTouch(
        context: Context,
        encodedState: String?,
        persistState: suspend (String?) -> Unit
    ): TravelApplyResult {
        val previous = Features266B.TravelPreviousState.decode(encodedState)
            ?: return TravelApplyResult(
                ok = false, fullyConfirmed = false,
                stateEncoded = encodedState,
                messages = listOf(
                    "No hay un modo viaje activo guardado que restaurar."
                )
            )
        val store = PrefsStore(context)
        val prefs = store.prefs.first()
        val currentRadio = RadioControl.readStateWithShell(
            context, prefs.radioSlot
        )
        val syncNow = masterSync()
        val plan = Features266B.planTravelOff(previous, currentRadio, syncNow)
        val messages = mutableListOf<String>()

        val session = RadioControl.applyPlan(
            context, plan.radioPlan, prefs.radioSlot
        )
        messages += session.results.map { it.detail }
        val radiosOk = session.results.all { it.confirmed }

        var syncConfirmed: Boolean? = null
        val syncAction = plan.actions.firstOrNull {
            it.type == Features266B.TravelActionType.SYNC
        }
        val syncTarget = syncAction?.syncOn
        if (syncTarget != null) {
            syncConfirmed = setMasterSync(syncTarget)
            messages += if (syncConfirmed == true) {
                if (syncTarget) {
                    "Sincronización automática activada como antes " +
                        "del viaje, confirmada."
                } else {
                    "Sincronización automática desactivada como " +
                        "antes del viaje, confirmada."
                }
            } else {
                "No se pudo confirmar la restauración de la " +
                    "sincronización automática."
            }
        }

        var limitConfirmed: Boolean?
        if (previous.limitTempDisabledBefore) {
            // Antes del viaje ya estaba desactivado: se deja así
            // (y si alguien lo reactivó durante el viaje, se vuelve
            // a desactivar para dejarlo como estaba).
            if (!Mods250.limitTempDisabled(context)) {
                messages += Mods250.setLimitTempDisabled(context, true)
            }
            limitConfirmed = ChargeLimit.read(context).protectBattery
                ?.let { it != 1 }
            messages += "El límite queda desactivado temporalmente, " +
                "como estaba antes del viaje."
        } else {
            messages += Mods250.setLimitTempDisabled(context, false)
            // setLimitTempDisabled(false) ya llama a ensureChargeLimit:
            // confirmado si el limitador quedó como manda el vigente
            // o si no hay límite vigente que poner (protect != 1 es
            // correcto cuando el usuario no tiene límite activo).
            val decisionLimit = runCatching {
                Repository(context).effectiveLimit(
                    prefs, BatteryReader.read(context),
                    store.session.first()
                )
            }.getOrNull()
            val sys = ChargeLimit.read(context)
            limitConfirmed = when {
                Mods250.limitTempDisabled(context) -> false
                decisionLimit == null || decisionLimit >= 100 -> true
                sys.protectBattery == null -> null
                // 2.7.5: Básica puesta en Samsung se respeta; no
                // es un fallo ni hay que reintentar reaplicar.
                sys.protectBattery != 0 && sys.protectBattery != 1 -> true
                else -> sys.protectBattery == 1 &&
                    sys.threshold == decisionLimit
            }
            if (limitConfirmed == false) {
                messages += "El límite vigente ($decisionLimit %) aún " +
                    "no consta aplicado en el sistema; Baterion lo " +
                    "reaplicará en su siguiente pasada si el permiso " +
                    "sigue concedido."
            }
        }

        val fully = radiosOk && syncConfirmed != false &&
            limitConfirmed != false
        if (fully) {
            if (previous.limitReactivateOnUnplugBefore &&
                !prefs.limitReactivateOnUnplug
            ) {
                store.update { it.copy(limitReactivateOnUnplug = true) }
            }
            persistState(null)
            messages += "Modo viaje desactivado: todo volvió a como " +
                "estaba antes."
        } else {
            messages += "Parte de la restauración no se confirmó: el " +
                "estado previo se conserva guardado para reintentar " +
                "salir del modo viaje."
        }
        return TravelApplyResult(
            ok = fully,
            fullyConfirmed = fully,
            stateEncoded = if (fully) null else encodedState,
            messages = messages.filter { it.isNotBlank() },
            radioResults = session.results,
            limitConfirmed = limitConfirmed,
            syncConfirmed = syncConfirmed
        )
    }

    private fun masterSync(): Boolean? = try {
        ContentResolver.getMasterSyncAutomatically()
    } catch (e: Exception) {
        null
    }

    /** Pide el cambio y confirma por lectura; null si no se puede leer. */
    private fun setMasterSync(on: Boolean): Boolean? = try {
        ContentResolver.setMasterSyncAutomatically(on)
        masterSync()?.let { it == on }
    } catch (e: Exception) {
        false
    }

    // ================================================================
    // (7) Copia automática SAF verificada + aviso de fallo
    // ================================================================

    /** Id de notificación del aviso de copia (libre: 2001–2020
     *  Repository, 2601 recordatorio de enchufe, 4001 actualización). */
    const val ID_BACKUP_FAILURE = 2661

    data class VerifiedWriteResult(
        val bytes: Long,
        val verification: Features266B.BackupVerification,
        /** Entrada lista para [Features266B.appendBackupHistory]. */
        val historyEntry: Features266B.BackupHistoryEntry
    )

    /**
     * Escribe la copia en el URI SAF y la verifica leyéndola de
     * vuelta: mismo tamaño, parsea como respaldo y su createdAt es
     * el de esta escritura. Un fallo de ESCRITURA lanza como
     * [Backup250.writeBackupToUri] (SecurityException/IOException);
     * un fallo de VERIFICACIÓN no lanza: viene en el resultado y
     * la copia no debe darse por buena (no actualizar lastBackupAt
     * ni backup_last_at si [Features266B.BackupVerification.ok] es
     * false, para que el siguiente intento no se salte por intervalo).
     *
     * La lectura de vuelta se acota a los bytes escritos + 1: si el
     * proveedor devuelve más, ya no es lo escrito y el tamaño no
     * coincidirá; no se carga un archivo gigante en memoria.
     */
    suspend fun writeBackupVerified(
        context: Context,
        uri: Uri,
        json: String,
        expectedCreatedAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): VerifiedWriteResult = withContext(Dispatchers.IO) {
        val bytes = Backup250.writeBackupToUri(context, uri, json)
        val verification = readBackAndJudge(
            context, uri, expectedCreatedAtMs, bytes
        )
        VerifiedWriteResult(
            bytes = bytes,
            verification = verification,
            historyEntry = Features266B.BackupHistoryEntry(
                atMs = nowMs,
                ok = verification.ok,
                bytes = bytes,
                detail = verification.message
            )
        )
    }

    /**
     * Verifica la copia que ya hay en el URI sin escribir nada
     * (p. ej. al abrir la tarjeta de respaldo: ¿sigue ahí y es la
     * última que creíamos?). [expectedCreatedAtMs]/[expectedBytes]
     * a 0 = no exigir fecha/tamaño, solo que sea un respaldo válido.
     */
    suspend fun verifyBackupAt(
        context: Context,
        uri: Uri,
        expectedCreatedAtMs: Long = 0L,
        expectedBytes: Long = 0L
    ): Features266B.BackupVerification = withContext(Dispatchers.IO) {
        readBackAndJudge(context, uri, expectedCreatedAtMs, expectedBytes)
    }

    private fun readBackAndJudge(
        context: Context,
        uri: Uri,
        expectedCreatedAtMs: Long,
        expectedBytes: Long
    ): Features266B.BackupVerification {
        val text: String? = try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return Features266B.judgeBackupVerification(
                    expectedCreatedAtMs, expectedBytes,
                    actualBytes = null, parseOk = false,
                    foundCreatedAtMs = null
                )
            stream.use { input ->
                val cap = if (expectedBytes > 0L) {
                    (expectedBytes + 1L).coerceAtMost(33L * 1024 * 1024)
                } else {
                    33L * 1024 * 1024
                }
                val buffer = ByteArray(64 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0L
                while (total <= cap) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > cap) break
                    out.write(buffer, 0, read)
                }
                if (total > cap) {
                    // Más grande de lo escrito/esperado: no hace falta
                    // el contenido para juzgarlo distinto.
                    return Features266B.judgeBackupVerification(
                        expectedCreatedAtMs, expectedBytes,
                        actualBytes = total, parseOk = false,
                        foundCreatedAtMs = null
                    )
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (text == null) {
            return Features266B.judgeBackupVerification(
                expectedCreatedAtMs, expectedBytes,
                actualBytes = null, parseOk = false, foundCreatedAtMs = null
            )
        }
        val parsed = Backup250.parseBackup(text)
        return Features266B.judgeBackupVerification(
            expectedCreatedAtMs = expectedCreatedAtMs,
            expectedBytes = expectedBytes,
            actualBytes = text.toByteArray(Charsets.UTF_8).size.toLong(),
            parseOk = parsed != null,
            foundCreatedAtMs = parsed?.createdAt?.takeIf { it > 0L }
        )
    }

    /**
     * Avisa por notificación si toca según el historial (ver
     * [Features266B.backupFailureAlert]: primer fallo y luego con
     * enfriamiento, sin spamear en cada pasada del worker). Quien
     * integra persiste el historial y, si la decisión notifica, el
     * instante del aviso como nuevo lastAlertAt.
     */
    fun notifyBackupFailureIfDue(
        context: Context,
        historyEncoded: String?,
        lastAlertAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Features266B.BackupAlertDecision {
        val decision = Features266B.backupFailureAlert(
            history = Features266B.decodeBackupHistory(historyEncoded),
            nowMs = nowMs,
            lastAlertAtMs = lastAlertAtMs
        )
        if (decision.notify) {
            AlertNotifier.show(
                context,
                AlertEvent(
                    id = ID_BACKUP_FAILURE,
                    title = decision.title,
                    text = decision.text,
                    urgent = false
                )
            )
        }
        return decision
    }
}
