package com.baterion.app.data

import android.content.Context
import com.baterion.app.db.BaterionDb
import com.baterion.app.db.ChargeSessionEnt
import com.baterion.app.db.FullReadingEnt
import com.baterion.app.db.LevelSample
import com.baterion.app.db.NightReportEnt
import com.baterion.app.db.UseSessionEnt
import com.baterion.app.domain.BatterySnapshot
import com.baterion.app.domain.Calc
import com.baterion.app.domain.Mods250Logic
import com.baterion.app.domain.Protection275
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class AlertEvent(
    val id: Int,
    val title: String,
    val text: String,
    /** Urgente = canal de importancia alta: suena/vibra y llega al reloj. */
    val urgent: Boolean = true,
    /** «Desconecta ya»: canal de alarma con sonido fuerte (2.3.0). */
    val loud: Boolean = false
)

/**
 * Lógica de registro: sesiones de uso/carga, lecturas al 100%, ciclos,
 * tiempo al 100%, consumo nocturno y alertas. Lo llaman el monitor,
 * el worker horario y la app al abrirse. Todo local.
 */
class Repository(context: Context) {
    private val appContext = context.applicationContext
    val prefsStore = PrefsStore(appContext)
    private val dao = BaterionDb.get(appContext).dao()

    fun readings() = dao.readings()
    fun chargeSessions() = dao.chargeSessions()
    fun useSessions() = dao.useSessions()
    fun nightReports() = dao.nightReports()
    fun samplesSince(since: Long) = dao.samplesSince(since)
    suspend fun clearReadings() = dao.clearReadings()

    suspend fun recordSample(now: Long = System.currentTimeMillis()) {
        val snap = BatteryReader.read(appContext)
        dao.insertSample(
            LevelSample(now, snap.level, BatteryReader.isScreenOn(appContext), snap.pluggedIn)
        )
        dao.pruneSamples(now - 30L * 24 * 3600_000L)
    }

    /**
     * Un paso del monitor. Devuelve alertas a notificar (carga/temperatura/resumen).
     * [screenOn] se pasa para poder probarlo; por defecto se lee del sistema.
     */
    /**
     * Reaplica el límite guardado si Samsung lo reinició (2.2.1).
     * Lo llaman el tick del monitor/app y BootReceiver tras reiniciar.
     * Si falla (sin Shizuku/permiso o clave rechazada) no se reintenta
     * en cada tick: como mucho cada 15 min, sin molestar.
     */
    /**
     * Límite vigente ahora (2.3.0): horario, cargador y «carga completa
     * a las HH:MM» pueden cambiarlo; la reaplicación 2.2.1 aplica este,
     * no el manual fijo. El ritmo para la hora objetivo sale de tus
     * cargas registradas o de los vatios actuales.
     */
    suspend fun effectiveLimit(
        prefs: com.baterion.app.domain.Prefs,
        snap: BatterySnapshot, session: SessionState,
        now: Long = System.currentTimeMillis()
    ): Int? = effectiveLimitDecision(prefs, snap, session, now).limitPct

    /**
     * Límite vigente con su fuente (2.5.0). Precedencia declarada en
     * la UI: viaje > Wi-Fi conocido > cine > carga lenta nocturna >
     * horario múltiple > resto (carga completa a tu hora, cargador,
     * horario noche/día, manual). Con el límite desactivado
     * temporalmente no hay límite vigente hasta reactivarlo.
     */
    suspend fun effectiveLimitDecision(
        prefs: com.baterion.app.domain.Prefs,
        snap: BatterySnapshot, session: SessionState,
        now: Long = System.currentTimeMillis()
    ): Mods250Logic.LimitDecision {
        if (Mods250.limitTempDisabled(appContext)) {
            return Mods250Logic.LimitDecision(
                null, Mods250Logic.LimitSource.NINGUNO
            )
        }
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = hour * 60 + cal.get(Calendar.MINUTE)
        val day = when (val d = cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SUNDAY -> 7
            else -> d - 1
        }
        val fullByState = if (prefs.fullByOn) {
            val rates = dao.chargeSessionsOnce()
                .filter { it.end > it.start && it.toLevel > it.fromLevel }
                .map { (it.toLevel - it.fromLevel) / ((it.end - it.start) / 3600000.0) }
            val rate = Calc.medianDouble(rates)
                ?: snap.watts?.takeIf { it > 0.5 && snap.voltageV > 0 }
                    ?.let { it / snap.voltageV * 1000.0 * 0.85 / prefs.capacityMah * 100.0 }
            Calc.fullByDecision(
                now, prefs.fullByHour, prefs.fullByMinute,
                snap.level, prefs.fullByTargetPct, rate
            ).state
        } else null
        val base = Calc.effectiveLimitPct(
            limitOn = prefs.chargeLimitOn, baseLimitPct = prefs.chargeLimitPct,
            scheduleOn = prefs.limitScheduleOn, hour = hour,
            nightLimitPct = prefs.nightLimitPct, dayLimitPct = prefs.dayLimitPct,
            nightStartHour = prefs.nightStartHour, nightEndHour = prefs.nightEndHour,
            chargerLimitOn = prefs.chargerLimitOn, pluggedIn = snap.pluggedIn,
            maxWattsThisCharge = session.chargeMaxWatts.takeIf { it > 0 },
            fastThresholdW = prefs.fastThresholdW,
            fastLimitPct = prefs.fastLimitPct, slowLimitPct = prefs.slowLimitPct,
            fullByOn = prefs.fullByOn, fullByState = fullByState,
            fullByTargetPct = prefs.fullByTargetPct
        )
        val travel = if (prefs.travelProfileOn &&
            Context240.isRoaming(appContext)
        ) 100 else null
        var wifi: Int? = null
        if (prefs.wifiLimitOn) {
            val ssid = Context240.currentSsid(appContext)
            // Casa manda si ambos SSID coinciden (como en 2.4.0).
            if (ssid != null && prefs.homeSsid.isNotBlank() &&
                ssid.equals(prefs.homeSsid.trim(), ignoreCase = true)
            ) {
                wifi = prefs.homeLimitPct
            } else if (ssid != null && prefs.workSsid.isNotBlank() &&
                ssid.equals(prefs.workSsid.trim(), ignoreCase = true)
            ) {
                wifi = prefs.workLimitPct
            }
        }
        val cinema = if (prefs.cinemaModeOn && snap.pluggedIn &&
            Context240.isVideoForeground(appContext)
        ) prefs.cinemaLimitPct else null
        val slowNight = if (prefs.slowNightOn && base != null &&
            Calc.isNightHour(hour, prefs.nightStartHour, prefs.nightEndHour)
        ) minOf(base, 80) else null
        val multi = if (prefs.modsMasterOn) {
            Mods250Logic.activeSchedule(
                Mods250Logic.decodeSchedules(prefs.limitSchedules), minute, day
            )
        } else null
        // 2.6.0 Qi: límite propio cuando carga inalámbrico.
        val wirelessCap = if (prefs.wirelessLimitOn && snap.pluggedIn &&
            com.baterion.app.domain.Features260Extra.isWirelessCharging(
                BatterySignals260.pluggedCode(appContext)
            )
        ) prefs.wirelessLimitPct else null
        val baseQi = when {
            wirelessCap == null -> base
            base == null -> wirelessCap
            else -> minOf(base, wirelessCap)
        }
        return Mods250Logic.resolveLimit(
            travelLimitPct = travel,
            wifiLimitPct = wifi,
            cinemaLimitPct = cinema,
            slowNightLimitPct = slowNight,
            multiSchedule = multi,
            baseLimitPct = baseQi
        )
    }

    /** Salud real para la notificación del monitor (2.4.0): lecturas
     *  firmes si existen; si no, estimación instantánea corregida. */
    suspend fun healthPercentForNotification(): Double? {
        val prefs = prefsStore.prefs.first()
        val snap = BatteryReader.read(appContext)
        return Calc.median(dao.readingsOnce().take(7).map { it.mah })
            ?.let { Calc.healthPercent(it, prefs.capacityMah) }
            ?: Calc.instantCapacityMah(
                snap.chargeCounterMah ?: snap.energyCounterMah,
                snap.level, prefs.capacityMah
            )?.let { Calc.healthPercent(it, prefs.capacityMah) }
    }

    /** Devuelve el límite efectivo vigente (o null) para que el
     *  monitor recorte el umbral del modo de paso a ese límite. */
    suspend fun ensureChargeLimit(
        now: Long = System.currentTimeMillis()
    ): Int? {
        val prefs = prefsStore.prefs.first()
        val session = prefsStore.session.first()
        val snap = BatteryReader.read(appContext)
        val decision = effectiveLimitDecision(prefs, snap, session, now)
        val limit = decision.limitPct
        // Pausada por calor y sigue caliente: no deshacer la pausa.
        if (session.heatPaused && prefs.heatPauseOn && snap.pluggedIn &&
            snap.tempC > prefs.heatPauseTempC - 3
        ) return limit
        // 2.7.5: guardia antes de escribir. Básica de Samsung se
        // respeta, con «Limitar carga» apagado el monitor no pone
        // Máxima y un límite de 100 no se escribe como Máxima 100.
        // Funciones explícitas activas (horario múltiple, Wi-Fi,
        // cine, inalámbrico, carga completa a tu hora) sí pueden
        // aplicar su límite, pero tampoco pisan Básica.
        val explicitFeature = decision.source != Mods250Logic.LimitSource.BASE &&
            decision.source != Mods250Logic.LimitSource.NINGUNO ||
            prefs.fullByOn
        val recharge = decision.schedule?.rechargePct ?: prefs.rechargeLevelPct
        val sys = ChargeLimit.read(appContext)
        val action = Protection275.guard(
            chargeLimitOn = prefs.chargeLimitOn,
            explicitFeatureActive = explicitFeature,
            limitPct = limit,
            sysProtect = sys.protectBattery,
            sysThreshold = sys.threshold,
            sysRecharge = sys.rechargeLevel,
            rechargePct = recharge,
            applyRecharge = prefs.rechargeApplyAfterMax,
            appliedByBaterionThreshold =
                ChargeLimit.appliedByBaterionThreshold(appContext),
            scheduleFlag = Mods250.scheduleLimitApplied(appContext)
        )
        val fromSchedule =
            decision.source == Mods250Logic.LimitSource.HORARIO_MULTIPLE
        when (action) {
            Protection275.GuardAction.RESPETAR_BASICA -> {
                // El usuario puso Básica en Samsung: limpiar marcas
                // sin escribir nada, para no volver a pisarla.
                Mods250.setScheduleLimitApplied(appContext, false)
                ChargeLimit.markAppliedByBaterion(appContext, null)
            }
            Protection275.GuardAction.NO_TOCAR -> Unit
            Protection275.GuardAction.LIMPIAR_MARCAS_SIN_TOCAR -> {
                // Marca vieja de horario/propia sin Máxima propia
                // confirmada: se limpia sin desactivar Básica ni
                // tocar una Máxima puesta a mano en Samsung.
                Mods250.setScheduleLimitApplied(appContext, false)
                ChargeLimit.markAppliedByBaterion(appContext, null)
            }
            Protection275.GuardAction.RETIRAR_MAXIMA_PROPIA -> {
                // Ya no toca límite y la Máxima puesta la puso
                // Baterion: retirarla (disable respeta Básica).
                if (!Mods250.limitTempDisabled(appContext)) {
                    ChargeLimit.disable(appContext)
                    if (ChargeLimit.read(appContext).protectBattery != 1) {
                        Mods250.setScheduleLimitApplied(appContext, false)
                    }
                }
            }
            Protection275.GuardAction.YA_ESTA -> {
                Mods250.setScheduleLimitApplied(appContext, fromSchedule)
            }
            Protection275.GuardAction.APLICAR_MAXIMA -> {
                if (now - lastLimitReapplyAt < LIMIT_REAPPLY_RETRY_MS) {
                    return limit
                }
                lastLimitReapplyAt = now
                val applied = ChargeLimit.ensureApplied(
                    appContext, true, limit!!,
                    recharge, prefs.rechargeApplyAfterMax
                )
                if (applied) {
                    Mods250.setScheduleLimitApplied(appContext, fromSchedule)
                }
            }
        }
        return limit
    }

    /**
     * Reconcilia el modo de paso ya (2.7.4), sin esperar al tick:
     * al abrir/actualizar la app, al cambiar el nivel de batería o
     * al enchufar/desenchufar. El umbral es manual y no se toca:
     * por debajo de él el bypass queda apagado (pass_through=0) y
     * carga normal; solo se activa al llegar al umbral enchufado.
     * La pausa por calor vigente no se deshace aquí.
     */
    suspend fun reconcilePassThrough() {
        val prefs = prefsStore.prefs.first()
        val session = prefsStore.session.first()
        val snap = BatteryReader.read(appContext)
        val savedThr = Calc.effectivePassThroughPct(
            prefs.passThroughPct, prefs.chargeLimitOn, prefs.chargeLimitPct
        )
        if (savedThr != prefs.passThroughPct) {
            prefsStore.update { it.copy(passThroughPct = savedThr) }
        }
        val heatPaused = session.heatPaused && prefs.heatPauseOn &&
            snap.pluggedIn
        val gameCinema = snap.pluggedIn && !heatPaused && (
            (prefs.gameModeOn && Context240.isGameForeground(appContext)) ||
                (prefs.cinemaModeOn &&
                    Context240.isVideoForeground(appContext))
            )
        val current = ChargeLimit.read(appContext).passThrough
        if (!prefs.passThroughOn && !heatPaused && !gameCinema &&
            current != 1
        ) return
        val effLimit = effectiveLimit(prefs, snap, session)
        val want = Calc.passThroughDecision(
            enabled = prefs.passThroughOn, pluggedIn = snap.pluggedIn,
            level = snap.level, passPct = prefs.passThroughPct,
            limitOn = prefs.chargeLimitOn, limitPct = prefs.chargeLimitPct,
            effectiveLimitPct = effLimit,
            gameCinema = gameCinema, heatPaused = heatPaused
        )
        if (ChargeLimit.hasPermission(appContext) &&
            ((want && current != 1) || (!want && current == 1))
        ) {
            ChargeLimit.putPassThrough(appContext, want)
        }
    }

    suspend fun tick(
        now: Long = System.currentTimeMillis(),
        snap: BatterySnapshot = BatteryReader.read(appContext),
        screenOn: Boolean = BatteryReader.isScreenOn(appContext)
    ): List<AlertEvent> = tickMutex.withLock { tickLocked(now, snap, screenOn) }

    private suspend fun tickLocked(
        now: Long,
        snap: BatterySnapshot,
        screenOn: Boolean
    ): List<AlertEvent> {
        val alerts = mutableListOf<AlertEvent>()
        val prefs = prefsStore.prefs.first()
        var s = prefsStore.session.first()

        // Primera vez: arrancar sesión desde ahora.
        if (s.lastTickTime == 0L) {
            s = s.copy(
                unplugTime = now, unplugLevel = snap.level,
                lastTickTime = now, lastLevel = snap.level, charging = snap.pluggedIn,
                chargeStartTime = if (snap.pluggedIn) now else 0L,
                chargeStartLevel = snap.level
            )
            prefsStore.updateSession { s }
            recordSample(now)
            return alerts
        }

        val elapsedSec = ((now - s.lastTickTime) / 1000L).coerceIn(0, 6 * 3600L)
        var screenOnSec = s.screenOnSec
        var screenOffSec = s.screenOffSec
        if (!snap.pluggedIn) {
            if (screenOn) screenOnSec += elapsedSec else screenOffSec += elapsedSec
        }
        // Pantalla encendida desde los eventos reales del sistema, si hay
        // Acceso de uso: corrige los huecos del muestreo (monitor dormido,
        // Android retrasando el tick, reinicios) y da la misma cifra en la
        // notificación, Salud y Uso, porque todas leen esta sesión. Sin
        // acceso se queda el muestreo de arriba, como hasta ahora.
        val closingUseSession = snap.pluggedIn && !s.charging
        if ((!snap.pluggedIn || closingUseSession) && s.unplugTime > 0L) {
            UsageReader.screenOnSeconds(appContext, s.unplugTime, now, screenOn)?.let { exact ->
                screenOnSec = exact
                screenOffSec = ((now - s.unplugTime) / 1000L - exact).coerceAtLeast(0L)
            }
        }

        // Ciclos contados por la app: 100% cargado en total = 1 ciclo.
        if (snap.pluggedIn && snap.level > s.lastLevel && s.lastLevel >= 0) {
            val gained = (snap.level - s.lastLevel) / 100.0
            prefsStore.update { p ->
                p.copy(
                    cyclesCounted = p.cyclesCounted + gained,
                    cyclesSince = if (p.cyclesSince == 0L) now else p.cyclesSince
                )
            }
        }

        // Tiempo al 100% conectado, por día (formato "yyyy-MM-dd=segundos;...").
        var at100Start = s.timeAt100Start
        var at100Days = s.timeAt100ByDay
        if (snap.pluggedIn && snap.level >= 100) {
            if (at100Start == 0L) at100Start = now
        } else if (at100Start != 0L) {
            val secs = (now - at100Start) / 1000L
            at100Days = addAt100(at100Days, at100Start, secs)
            at100Start = 0L
        }

        // Lectura de carga completa: se guarda el PICO del contador mientras
        // carga al 100% (Samsung muestra 100% antes de saturar y el contador
        // sigue subiendo) y se inserta al desconectar.
        var fullPeak = s.fullCounterPeakMah
        if (snap.pluggedIn && snap.level >= 100) {
            snap.chargeCounterMah?.let { mah -> if (mah > fullPeak) fullPeak = mah }
        }

        // Transiciones carga <-> batería.
        var unplugTime = s.unplugTime
        var unplugLevel = s.unplugLevel
        var chargeStart = s.chargeStartTime
        var chargeStartLevel = s.chargeStartLevel
        var chargeMaxW = s.chargeMaxWatts
        var chargeMaxTemp = s.chargeMaxTempC
        var chargeCounterStart = s.chargeCounterStartMah
        var alertLevel = s.chargeAlertFiredAt

        val transition = Calc.sessionTransition(
            savedPluggedIn = s.charging, nowPluggedIn = snap.pluggedIn,
            lastLevel = s.lastLevel, level = snap.level
        )
        if (transition == Calc.SessionTransition.PLUGGED_IN) {
            // Empieza a cargar: cerrar sesión de uso si hubo una real.
            if (unplugTime > 0 && now - unplugTime > 10 * 60000L && snap.level <= unplugLevel) {
                val used = unplugLevel - snap.level
                val totalMin = (now - unplugTime) / 60000L
                val screenMin = screenOnSec / 60
                dao.insertUse(
                    UseSessionEnt(
                        start = unplugTime, end = now,
                        fromLevel = unplugLevel, toLevel = snap.level,
                        screenOnMin = screenMin,
                        perHour = Calc.perHour(unplugLevel, snap.level, totalMin) ?: 0.0,
                        screenPerFullChargeMin = if (used > 5)
                            (screenMin * 100 / used) else null
                    )
                )
            }
            chargeStart = now
            chargeStartLevel = snap.level
            // Nueva sesión de carga: la alerta de límite se rearma.
            alertLevel = -1
            chargeMaxW = snap.watts ?: 0.0
            chargeMaxTemp = snap.tempC
            chargeCounterStart = snap.chargeCounterMah ?: -1
            fullPeak = if (snap.level >= 100) (snap.chargeCounterMah ?: 0) else 0
            screenOnSec = 0; screenOffSec = 0
        }
        if (transition == Calc.SessionTransition.UNPLUGGED) {
            // Al desconectar se inserta la lectura firme del pico al 100%.
            if (fullPeak > 500) {
                dao.insertReading(FullReadingEnt(time = now, mah = fullPeak))
            }
            fullPeak = 0
            // Termina la carga: guardar historial si cargó algo.
            if (chargeStart > 0 && snap.level > chargeStartLevel) {
                val estCapacity = Calc.chargeEstimateMah(
                    counterStartMah = chargeCounterStart,
                    counterNowMah = snap.chargeCounterMah,
                    fromLevel = chargeStartLevel,
                    toLevel = snap.level,
                    capacityMah = prefs.capacityMah
                )
                dao.insertCharge(
                    ChargeSessionEnt(
                        start = chargeStart, end = now,
                        fromLevel = chargeStartLevel, toLevel = snap.level,
                        maxWatts = chargeMaxW, maxTempC = chargeMaxTemp,
                        estCapacityMah = estCapacity
                    )
                )
            }
            unplugTime = now
            unplugLevel = snap.level
            screenOnSec = 0; screenOffSec = 0
            chargeStart = 0L
        }
        if (transition == Calc.SessionTransition.MISSED_CHARGE_CYCLE) {
            // Carga completa con el monitor muerto: el nivel subió sin que
            // viéramos el enchufe. La sesión de uso arranca en la detección
            // con el nivel real; no se inventa historial de esa carga ni
            // una hora de desconexión que no conocemos.
            unplugTime = now
            unplugLevel = snap.level
            screenOnSec = 0; screenOffSec = 0
            chargeStart = 0L
            fullPeak = 0
        }
        if (transition == Calc.SessionTransition.NONE && !snap.pluggedIn &&
            unplugTime > 0L
        ) {
            // Reparar una sesión ya dañada por el conteo viejo (enchufado
            // manteniendo el tope contado como desconectado, o carga no
            // vista) desde las muestras reales guardadas.
            val samples = dao.samplesSinceOnce(unplugTime)
                .map { it.time to it.level }
            Calc.sessionRepairStart(samples, unplugTime, unplugLevel, snap.level)
                ?.let { (start, level) ->
                    unplugTime = start
                    unplugLevel = level
                    val exact = UsageReader.screenOnSeconds(
                        appContext, start, now, screenOn
                    )
                    screenOnSec = exact ?: 0L
                    screenOffSec = ((now - start) / 1000L - screenOnSec)
                        .coerceAtLeast(0L)
                }
        }
        if (snap.pluggedIn) {
            snap.watts?.let { if (it > chargeMaxW) chargeMaxW = it }
            if (snap.tempC > chargeMaxTemp) chargeMaxTemp = snap.tempC
        }

        // Consumo nocturno y episodio de pantalla apagada: se sigue si
        // alguna de las tres funciones lo necesita (detección nocturna,
        // resumen de la mañana o alerta de drenaje anormal).
        var nightStart = s.nightStartTime
        var nightLevel = s.nightStartLevel
        var morningPending = s.morningSummaryPending
        var morningNightEnd = s.morningNightEnd
        var drainAlertEpisode = s.drainAlertEpisodeStart
        var drainAlertAt = s.drainAlertFiredAt
        if (transition == Calc.SessionTransition.MISSED_CHARGE_CYCLE) {
            nightStart = 0L
        }
        val trackEpisode = prefs.nightDetectOn || prefs.morningSummaryOn ||
            prefs.abnormalDrainAlertOn
        if (trackEpisode && !snap.pluggedIn && !screenOn) {
            if (nightStart == 0L) { nightStart = now; nightLevel = snap.level }
        } else if (nightStart != 0L) {
            val nightMin = (now - nightStart) / 60000L
            val hour = Calendar.getInstance().apply { timeInMillis = nightStart }
                .get(Calendar.HOUR_OF_DAY)
            val isNight = hour >= 21 || hour < 6
            if (nightMin >= 180 && isNight && !snap.pluggedIn) {
                val rate = Calc.perHour(nightLevel, snap.level, nightMin) ?: 0.0
                if (prefs.nightDetectOn) {
                    dao.insertNight(
                        NightReportEnt(
                            start = nightStart, end = now,
                            fromLevel = nightLevel, toLevel = snap.level, perHour = rate
                        )
                    )
                }
                if (prefs.morningSummaryOn) {
                    morningPending = Calc.morningSummaryText(
                        nightLevel, snap.level, nightMin, rate
                    )
                    // 2.6.0: comparar con la noche anterior medida.
                    val prevNight = dao.nightReportsOnce()
                        .firstOrNull { it.start < nightStart }
                    com.baterion.app.domain.Features260.compareNightDrain(
                        rate, prevNight?.perHour
                    )?.let { morningPending += " " + it.text }
                    morningNightEnd = now
                }
            }
            nightStart = 0L
        }
        // Resumen de la mañana: una vez por noche, al primer desbloqueo o
        // a la hora configurada (lo que pase primero).
        if (Calc.shouldFireMorningSummary(
                pending = morningPending.isNotEmpty(), screenOn = screenOn,
                nightEnd = morningNightEnd, now = now,
                configuredHour = prefs.morningSummaryHour
            )
        ) {
            alerts += AlertEvent(ID_MORNING, "Resumen de anoche", morningPending, urgent = false)
            morningPending = ""
            morningNightEnd = 0L
        }
        // Alerta de drenaje anormal en reposo: sostenido >1,5 %/h con la
        // pantalla apagada. Una vez por episodio y como mucho cada 6 h.
        // No es urgente (no despierta de noche); espera en la notificación
        // y en el reloj, con la app sospechosa etiquetada como estimación.
        if (Calc.shouldFireAbnormalDrain(
                enabled = prefs.abnormalDrainAlertOn, charging = snap.pluggedIn,
                screenOn = screenOn, episodeStart = nightStart,
                episodeStartLevel = nightLevel, level = snap.level, now = now,
                lastFiredEpisodeStart = drainAlertEpisode, lastFiredAt = drainAlertAt
            )
        ) {
            val minutes = (now - nightStart) / 60000L
            val rate = Calc.perHour(nightLevel, snap.level, minutes) ?: 0.0
            val suspect = UsageReader.topBackgroundApp(appContext, nightStart)
            val suspectText = if (suspect != null) {
                " Sospechosa según su tiempo en segundo plano: ${suspect.label} " +
                    "(estimación basada en tiempo de uso, no consumo exacto)."
            } else {
                " Sin Acceso de uso no se puede señalar una app sospechosa."
            }
            alerts += AlertEvent(
                ID_ABNORMAL_DRAIN,
                "Drenaje anormal en reposo: ${Calc.fmt1(rate)} %/h",
                "Con la pantalla apagada bajó de $nightLevel% a ${snap.level}% " +
                    "en ${Calc.fmtDuration(minutes)}. Lo normal es 0,3–0,5 %/h." +
                    suspectText,
                urgent = false
            )
            drainAlertEpisode = nightStart
            drainAlertAt = now
        }

        // Alertas de carga y temperatura (una vez por carga / por episodio).
        var alertTemp = s.tempAlertFired
        // Límite vigente (2.3.0): horario/cargador/hora objetivo pueden
        // cambiarlo; la alerta suena al llegar a ese, no al manual fijo.
        val effLimit = effectiveLimit(
            prefs, snap, s.copy(chargeMaxWatts = chargeMaxW), now
        )
        val effectiveLimitPct = effLimit ?: prefs.chargeAlertPct
        if (Calc.shouldFireChargeLimit(
                enabled = prefs.chargeAlertOn || effLimit != null,
                charging = snap.pluggedIn,
                level = snap.level, limitPct = effectiveLimitPct,
                firedAtPct = alertLevel
            )
        ) {
            alerts += AlertEvent(
                ID_CHARGE_LIMIT,
                if (prefs.loudLimitAlertOn) "¡Desconecta ya! Batería al $effectiveLimitPct%"
                else "Batería al $effectiveLimitPct%",
                "Ya puedes desconectarlo. Parar en el $effectiveLimitPct% " +
                    "es mejor para la batería.",
                loud = prefs.loudLimitAlertOn
            )
            alertLevel = effectiveLimitPct
        }
        if (!snap.pluggedIn) alertLevel = -1
        if (prefs.tempAlertOn && snap.tempC >= prefs.tempAlertC && !alertTemp) {
            alerts += AlertEvent(
                ID_TEMP,
                "Batería caliente: ${Calc.fmt1(snap.tempC)} °C",
                "Pasó de ${prefs.tempAlertC} °C. El calor envejece la batería: busca un lugar fresco."
            )
            alertTemp = true
        }
        if (snap.tempC < prefs.tempAlertC - 2) alertTemp = false

        // Aviso de calor al cargar (>40 °C), una vez por carga (2.2.0).
        var heatFired = s.heatAlertFired
        if (Calc.shouldFireHeatCharge(
                prefs.heatChargeAlertOn, snap.pluggedIn, snap.tempC, heatFired
            )
        ) {
            alerts += AlertEvent(
                ID_HEAT_CHARGE,
                "Cargando caliente: ${Calc.fmt1(snap.tempC)} °C",
                "Pasó de 40 °C cargando. Quita el cover, aléjalo del sol " +
                    "o prueba otro cargador/cable: el calor envejece la batería."
            )
            heatFired = true
        }
        if (!snap.pluggedIn) heatFired = false

        // Suspender carga por calor (2.3.0): pausa con modo de paso o
        // bajando el límite al nivel actual; reanuda al enfriar, al
        // desenchufar o al apagar la función. Cada tick reconcilia, así
        // que si el monitor murió pausada, al despertar se reanuda.
        var heatPaused = s.heatPaused
        var heatPauseAlerted = s.heatPauseAlerted
        when (Calc.heatPauseAction(
            prefs.heatPauseOn, snap.pluggedIn, snap.tempC,
            prefs.heatPauseTempC, heatPaused
        )) {
            Calc.HeatPauseAction.PAUSE -> {
                val pause = ChargeLimit.pauseByHeatCapturing(
                    appContext, snap.level
                )
                val mode = pause?.mode
                if (pause != null) {
                    // Guardar lo que había (p. ej. Básica) para
                    // restaurarlo tal cual al enfriar (2.7.5).
                    Mods250.setHeatPausePrior(
                        appContext, pause.priorProtect,
                        pause.priorThreshold, pause.mode
                    )
                    heatPaused = true
                    if (!heatPauseAlerted) {
                        alerts += AlertEvent(
                            ID_HEAT_PAUSE,
                            "Carga pausada por calor: ${Calc.fmt1(snap.tempC)} °C",
                            "Pasó de ${prefs.heatPauseTempC} °C cargando y " +
                                "Baterion pausó la carga" +
                                if (mode == "paso") " omitiendo la batería."
                                else " parando en el ${snap.level}%." +
                                " Se reanuda sola al enfriar."
                        )
                        heatPauseAlerted = true
                    }
                }
            }
            Calc.HeatPauseAction.RESUME -> {
                heatPaused = false
                heatPauseAlerted = false
                // Restaurar la protección que había antes de la
                // pausa (Básica incluida); si no hay registro de
                // una versión anterior, ensureChargeLimit decide
                // con la guardia y no pisa Básica.
                Mods250.heatPausePrior(appContext)?.let { (protect, thr, mode) ->
                    if (protect != null && mode == "limite") {
                        ChargeLimit.restoreProtection(appContext, protect, thr)
                    }
                    Mods250.setHeatPausePrior(appContext, null, null)
                }
            }
            Calc.HeatPauseAction.NONE -> {}
        }
        if (!snap.pluggedIn) heatPauseAlerted = false

        // 2.5.0: aviso al empezar a cargar (configurable) y reactivar
        // el límite desactivado temporalmente al desconectar.
        if (Mods250Logic.shouldNotifyChargeStart(
                prefs.modsMasterOn && prefs.chargeStartNotifyOn,
                transition == Calc.SessionTransition.PLUGGED_IN
            )
        ) {
            alerts += AlertEvent(
                ID_CHARGE_START,
                "Empezó a cargar · ${snap.level}%",
                "Cargador conectado. Baterion vigila el límite vigente " +
                    "y la temperatura mientras carga.",
                urgent = false
            )
        }
        if (Mods250Logic.shouldReactivateLimitOnUnplug(
                prefs.limitReactivateOnUnplug,
                Mods250.limitTempDisabled(appContext),
                transition == Calc.SessionTransition.UNPLUGGED
            )
        ) {
            Mods250.clearLimitTempDisabled(appContext)
        }

        // Detector de cable malo (2.3.0): transiciones de enchufe que
        // el monitor alcanza a ver; 4+ en 10 min = cable o puerto.
        var plugEvents = s.plugEvents
        var cableAlertAt = s.cableAlertFiredAt
        if (transition == Calc.SessionTransition.PLUGGED_IN ||
            transition == Calc.SessionTransition.UNPLUGGED
        ) {
            val times = (plugEvents.split(",").mapNotNull { it.toLongOrNull() } + now)
                .filter { it >= now - 3600_000L }
            plugEvents = times.joinToString(",")
            if (prefs.cableAlertOn &&
                Calc.cableFaultDetected(times, now, cableAlertAt)
            ) {
                alerts += AlertEvent(
                    ID_CABLE,
                    "Posible cable o puerto fallando",
                    "La carga se cortó y volvió varias veces en pocos " +
                        "minutos. Prueba otro cable y revisa que el " +
                        "conector no tenga pelusa ni juego."
                )
                cableAlertAt = now
            }
        }

        // Historial de límites (2.3.0): tiempo enchufado en cada límite
        // vigente y ciclos no cargados al parar en él (estimación).
        var limitHistory = s.limitHistory
        var limitSaved = s.limitSavedCyclesEst
        var limitSavedCounted = s.limitSavedCounted
        if (snap.pluggedIn && effLimit != null && elapsedSec > 0) {
            limitHistory = Calc.addLimitHistory(limitHistory, effLimit, elapsedSec)
            if (snap.level >= effLimit && !limitSavedCounted) {
                limitSaved += Calc.limitSavedCyclesForCharge(effLimit)
                limitSavedCounted = true
            }
        }
        if (!snap.pluggedIn) limitSavedCounted = false

        // Resumen semanal (2.3.0): día/hora elegidos, una vez por semana.
        var weeklyLast = s.weeklySummaryLastAt
        val calNow = Calendar.getInstance().apply { timeInMillis = now }
        if (Calc.weeklySummaryDue(
                prefs.weeklySummaryOn, calNow.get(Calendar.DAY_OF_WEEK),
                calNow.get(Calendar.HOUR_OF_DAY), prefs.weeklySummaryDay,
                prefs.weeklySummaryHour, weeklyLast, now
            )
        ) {
            val weekAgo = now - 7L * 24 * 3600_000L
            val weekNights = dao.nightReportsOnce().filter { it.start >= weekAgo }
            val avgDrain = weekNights.map { it.perHour }
                .takeIf { it.isNotEmpty() }?.average()
            val healthPct = Calc.median(dao.readingsOnce().take(7).map { it.mah })
                ?.let { Calc.healthPercent(it, prefs.capacityMah) }
                ?: Calc.instantCapacityMah(
                    snap.chargeCounterMah ?: snap.energyCounterMah,
                    snap.level, prefs.capacityMah
                )?.let { Calc.healthPercent(it, prefs.capacityMah) }
            alerts += AlertEvent(
                ID_WEEKLY, "Tu semana en Baterion",
                "Drenaje nocturno promedio: " +
                    (avgDrain?.let { Calc.fmt1(it) + " %/h en ${weekNights.size} noches" }
                        ?: "sin noches medidas esta semana") +
                    ". Salud real: " +
                    (healthPct?.let { Calc.fmt1(it) + "%" } ?: "sin medición") +
                    ". Ciclos contados: ${Calc.fmt1(prefs.cyclesCounted)}.",
                urgent = false
            )
            weeklyLast = now
        }

        // Mods 2.5.0: reconcile (Hz/doze/perfil/radios/brillo/respaldo/
        // estadísticas/noche). Si el monitor murió con algo aplicado,
        // aquí se restaura o reaplica según lo guardado.
        runCatching {
            alerts += Mods250.reconcile(appContext, Mods250.Trigger.MONITOR, now)
        }

        // Límite guardado: si Samsung lo reinició, se reaplica solo
        // (2.2.1), antes de gestionar el modo de paso y sin tocarlo.
        // Con la carga pausada por calor, ensureChargeLimit no la deshace.
        val effLimit273 = ensureChargeLimit(now)

        // Modo de paso (omitir batería, 2.7.4): carga normal hasta el
        // umbral MANUAL y SOLO ahí, enchufado, pass_through=1. Por
        // debajo siempre 0: si quedó activo de antes se apaga en
        // este tick para que siga cargando hasta el umbral. El
        // umbral no se iguala al límite ni se migra. Desenchufado,
        // 0. Solo si
        // el permiso ya está concedido; sin él no se promete nada.
        // 2.4.0 modo juego/cine: enchufado con app de juego o video en
        // primer plano cuenta como activación, pero también espera a
        // llegar al umbral (antes activaba a cualquier nivel y
        // detenía la carga). La pausa por calor sí pausa a propósito.
        val gameCinemaPass = snap.pluggedIn && !heatPaused && (
            (prefs.gameModeOn && Context240.isGameForeground(appContext)) ||
                (prefs.cinemaModeOn && Context240.isVideoForeground(appContext))
            )
        // Umbral manual tal cual (2.7.4): 70% con límite 85% se
        // queda en 70% si así lo puso el usuario. Nada se migra.
        val savedThr273 = Calc.effectivePassThroughPct(
            prefs.passThroughPct, prefs.chargeLimitOn, prefs.chargeLimitPct
        )
        if (savedThr273 != prefs.passThroughPct) {
            prefsStore.update { it.copy(passThroughPct = savedThr273) }
        }
        if (prefs.passThroughOn || heatPaused || gameCinemaPass ||
            ChargeLimit.read(appContext).passThrough == 1
        ) {
            val want = Calc.passThroughDecision(
                enabled = prefs.passThroughOn, pluggedIn = snap.pluggedIn,
                level = snap.level, passPct = prefs.passThroughPct,
                limitOn = prefs.chargeLimitOn,
                limitPct = prefs.chargeLimitPct,
                effectiveLimitPct = effLimit273,
                gameCinema = gameCinemaPass, heatPaused = heatPaused
            )
            val current = ChargeLimit.read(appContext).passThrough
            if (ChargeLimit.hasPermission(appContext) &&
                ((want && current != 1) || (!want && current == 1))
            ) {
                ChargeLimit.putPassThrough(appContext, want)
            }
        }

        // Alerta de app nueva drenando: instalada hace ≤3 días con mucho
        // tiempo en segundo plano. Revisión como mucho cada 6 h y aviso
        // una sola vez por app.
        var newAppAlerted = s.newAppAlertedPkgs
        var lastNewAppCheck = s.lastNewAppCheckAt
        if (now - lastNewAppCheck >= 6L * 3600_000L &&
            UsageReader.hasAccess(appContext)
        ) {
            lastNewAppCheck = now
            val alerted = newAppAlerted.split(",").filter { it.isNotEmpty() }.toMutableSet()
            val pm = appContext.packageManager
            val recent = UsageReader.readApps(appContext, now - 3L * 24 * 3600_000L)
            for (app in recent) {
                if (app.packageName in alerted || app.systemApp) continue
                val installedAt = try {
                    pm.getPackageInfo(app.packageName, 0).firstInstallTime
                } catch (e: Exception) { 0L }
                if (Calc.newAppDraining(installedAt, now, app.bgMinutes)) {
                    alerts += AlertEvent(
                        ID_NEW_APP,
                        "App nueva gastando en segundo plano: ${app.label}",
                        "La instalaste hace poco y ya acumula " +
                            "${Calc.fmtDuration(app.bgMinutes)} en segundo plano " +
                            "(estimación basada en tiempo de uso). Si no la " +
                            "necesitas activa, suspéndela o desinstálala desde Uso.",
                        urgent = false
                    )
                    alerted += app.packageName
                }
            }
            newAppAlerted = alerted.joinToString(",")
        }

        // Vigilante de apps gastonas (2.7.5): revisión cada 30 min
        // si el usuario lo activó; restringe con Shizuku o avisa.
        runCatching {
            alerts += AppWatcher.check(appContext, prefs, snap.pluggedIn, now)
        }


        // ---- 2.4.0 ----
        // Historial de temperatura por día: "yyyy-MM-dd=maxTemp;..." (14 días).
        var tempByDay = s.tempByDay
        run {
            val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
            val map = tempByDay.split(";").mapNotNull { part ->
                val kv = part.split("=")
                if (kv.size == 2) kv[0] to (kv[1].toDoubleOrNull() ?: 0.0) else null
            }.toMap().toMutableMap()
            map[day] = maxOf(map[day] ?: 0.0, snap.tempC)
            val keys = map.keys.sorted().takeLast(14)
            tempByDay = keys.joinToString(";") { "$it=${map[it]}" }
        }
        // Datos móviles vs Wi-Fi: minutos y puntos bajados por transporte
        // sin enchufar. "wifiMin,wifiDrop,datosMin,datosDrop".
        var netStats = s.netStats
        if (!snap.pluggedIn && elapsedSec > 0) {
            val parts = netStats.split(",").mapNotNull { it.toDoubleOrNull() }
            var wifiMin = parts.getOrNull(0) ?: 0.0
            var wifiDrop = parts.getOrNull(1) ?: 0.0
            var datosMin = parts.getOrNull(2) ?: 0.0
            var datosDrop = parts.getOrNull(3) ?: 0.0
            val drop = (s.lastLevel - snap.level).coerceAtLeast(0).toDouble()
            when (Context240.transport(appContext)) {
                "wifi" -> { wifiMin += elapsedSec / 60.0; wifiDrop += drop }
                "datos" -> { datosMin += elapsedSec / 60.0; datosDrop += drop }
            }
            netStats = "$wifiMin,$wifiDrop,$datosMin,$datosDrop"
        }
        // Aviso batería baja inteligente por ritmo de la sesión.
        var smartLowAt = s.smartLowFiredAt
        if (prefs.smartLowAlertOn && !snap.pluggedIn && unplugTime > 0) {
            val elapsedH = (now - unplugTime) / 3600000.0
            val used = (unplugLevel - snap.level).coerceAtLeast(0)
            val rate = if (elapsedH >= 0.5 && used >= 2) used / elapsedH else null
            if (rate != null && rate > 0) {
                val hoursLeft = snap.level / rate
                if (hoursLeft <= 2.0 && now - smartLowAt > 6L * 3600_000L) {
                    alerts += AlertEvent(
                        ID_SMART_LOW,
                        "Te quedan ~${Calc.fmt1(hoursLeft)} horas de batería",
                        "Al ritmo de hoy (${Calc.fmt1(rate)} %/h) el ${snap.level}% " +
                            "no llega lejos. Carga o baja el consumo.",
                        urgent = false
                    )
                    smartLowAt = now
                }
            }
        }
        // Recordatorio mensual de calibración guiada.
        var calibrationAlertedAt = s.calibrationAlertedAt
        val lastCalib = maxOf(s.lastCalibrationAt, dao.readingsOnce().firstOrNull()?.time ?: 0L)
        if (prefs.calibrationReminderOn && lastCalib > 0 &&
            now - lastCalib >= 30L * 24 * 3600_000L &&
            now - calibrationAlertedAt >= 7L * 24 * 3600_000L
        ) {
            alerts += AlertEvent(
                ID_CALIBRATION, "Calibración mensual de salud",
                "Hace un mes de tu última carga completa medida. Carga hoy " +
                    "al 100% y déjalo un rato enchufado: Baterion medirá tu " +
                    "salud real firme.",
                urgent = false
            )
            calibrationAlertedAt = now
        }
        // Caída rápida de salud (2.6.6): medianas, sin diagnosticar.
        var healthDropAt = s.healthDropAlertedAt
        if (prefs.healthDropAlertOn) {
            val hd = Features266AData.assessHealthDrop(
                dao.readingsOnce().map { it.time to it.mah },
                prefs.capacityMah, now
            )
            if (com.baterion.app.domain.Features266A
                    .shouldAlertHealthDrop(hd, healthDropAt, now)
            ) {
                alerts += AlertEvent(
                    ID_HEALTH_DROP, "Tu salud bajó rápido", hd.text,
                    urgent = false
                )
                healthDropAt = now
            }
        }
        // Cargador degradado: vatios máximos recientes vs históricos.
        var chargerDegAt = s.chargerDegradedAlertedAt
        run {
            val charges = dao.chargeSessionsOnce().filter { it.maxWatts > 1 }
            if (charges.size >= 6 && now - chargerDegAt >= 14L * 24 * 3600_000L) {
                val recentW = Calc.medianDouble(charges.take(3).map { it.maxWatts })
                val oldW = Calc.medianDouble(charges.drop(3).take(6).map { it.maxWatts })
                if (recentW != null && oldW != null && oldW > 5 && recentW < oldW * 0.75) {
                    alerts += AlertEvent(
                        ID_CHARGER_DEGRADED, "Tu cargador da menos que antes",
                        "Antes llegaba a ~${Calc.fmt1(oldW)} W y en las últimas " +
                            "cargas a ~${Calc.fmt1(recentW)} W. Puede ser el " +
                            "cargador, el cable o el puerto.",
                        urgent = false
                    )
                    chargerDegAt = now
                }
            }
        }
        // Puerto sucio: cortes muy cortos repetidos (distinto de cable malo).
        var dirtyPortAt = s.dirtyPortAlertedAt
        run {
            val times = plugEvents.split(",").mapNotNull { it.toLongOrNull() }
                .filter { it >= now - 30L * 60_000L }.sorted()
            val shortGaps = times.zipWithNext().count { (a, b) -> b - a in 1..120_000L }
            if (shortGaps >= 3 && now - dirtyPortAt >= 7L * 24 * 3600_000L) {
                alerts += AlertEvent(
                    ID_DIRTY_PORT, "Posible puerto sucio",
                    "La carga se cortó y volvió en segundos varias veces. " +
                        "Revisa pelusa o suciedad en el puerto con cuidado, " +
                        "sin objetos metálicos.",
                    urgent = false
                )
                dirtyPortAt = now
            }
        }
        // Comunidad/estadísticas anónimas opt-in (2.5.0): las envía
        // Mods250.reconcile con banda de Hz y límite, reutilizando el
        // mismo interruptor communityOn y su intervalo configurable.
        var communityAt = s.communityLastAt
        // Historial de versiones instalado (para Ajustes).
        var versionHistory = s.versionHistory
        run {
            val vn = try {
                appContext.packageManager.getPackageInfo(appContext.packageName, 0)
                    .versionName ?: ""
            } catch (e: Exception) { "" }
            if (vn.isNotBlank() && !versionHistory.split(";").contains(vn)) {
                versionHistory = (versionHistory.split(";").filter { it.isNotBlank() } + vn)
                    .takeLast(30).joinToString(";")
            }
        }


        // ---- 2.6.0: alarma inteligente, olvido, avión, DND, Qi,
        // inestable, señales e historial de límites aplicados ----
        var forgetFiredDay = s.forgetPlugFiredDay
        var airplaneApplied = s.airplaneAppliedByUs
        var airplanePrev = s.airplanePrevOn
        var dndApplied = s.dndAppliedByUs
        var unstableSamples = s.unstableSamples
        var unstableAlertedAt = s.unstableAlertedAt
        var limitAppliedHistory = s.limitAppliedHistory
        var swollenAlertedAt = s.swollenAlertedAt
        var dndNightSession = s.dndNightSession
        var wakeAlertHistory = s.wakeAlertHistory
        var wakeLastCheckAt = s.wakeLastCheckAt
        var slowAlertedSession = s.slowChargeAlertedSessionStart
        var slowAlertedAt = s.slowChargeAlertedAt
        run {
            val cal260 = Calendar.getInstance().apply { timeInMillis = now }
            val hour260 = cal260.get(Calendar.HOUR_OF_DAY)
            val min260 = cal260.get(Calendar.MINUTE)
            val day260 = now / 86400000L
            // Despertador inteligente: carga completa a la próxima alarma.
            if (prefs.smartAlarmOn) {
                val decision = Features260Data.smartAlarmDecision(
                    appContext, true, now
                )
                decision.target?.let { target ->
                    if (prefs.fullByHour != target.hour ||
                        prefs.fullByMinute != target.minute || !prefs.fullByOn
                    ) {
                        prefsStore.update {
                            com.baterion.app.domain.Features260
                                .applySmartAlarmToPrefs(it, target)
                        }
                    }
                }
            }
            // Aviso si olvidas enchufarlo.
            if (com.baterion.app.domain.Features260.shouldRemindPlugIn(
                    enabled = prefs.forgetPlugOn,
                    nowHour = hour260, nowMinute = min260,
                    configHour = prefs.forgetPlugHour, configMinute = 0,
                    level = snap.level, maxLevelPct = prefs.forgetPlugPct,
                    pluggedIn = snap.pluggedIn,
                    alreadyRemindedToday = forgetFiredDay == day260
                )
            ) {
                alerts += AlertEvent(
                    Features260Data.ID_PLUG_REMINDER,
                    "¿Olvidaste enchufar el teléfono?",
                    com.baterion.app.domain.Features260.plugReminderText(
                        snap.level
                    ),
                    urgent = false
                )
                forgetFiredDay = day260
            }
            // Modo avión de noche (restaurar siempre si lo pusimos).
            when (com.baterion.app.domain.Features260.airplaneNightAction(
                enabled = prefs.airplaneNightOn,
                nowMinute = hour260 * 60 + min260,
                startMinute = prefs.airplaneStartHour * 60,
                endMinute = prefs.airplaneEndHour * 60,
                appliedByUs = airplaneApplied
            )) {
                com.baterion.app.domain.Features260.AirplaneNightAction.ACTIVAR -> {
                    val r = Features260Data.setAirplaneMode(appContext, true)
                    if (r.appliedByUs) {
                        airplaneApplied = true
                        airplanePrev = r.previousOn ?: false
                    }
                }
                com.baterion.app.domain.Features260.AirplaneNightAction.RESTAURAR -> {
                    Features260Data.restoreAirplaneMode(appContext, airplanePrev)
                    airplaneApplied = false
                }
                else -> {}
            }
            // No molestar por batería baja.
            when (com.baterion.app.domain.Features260.dndAction(
                enabled = prefs.dndLowOn, level = snap.level,
                thresholdPct = prefs.dndLowPct, appliedByUs = dndApplied,
                currentlyOn = Features260Data.isDndOn(appContext) ?: false
            )) {
                com.baterion.app.domain.Features260.DndAction.ACTIVAR -> {
                    val r = Features260Data.setDnd(appContext, true)
                    if (r.appliedByUs) dndApplied = true
                }
                com.baterion.app.domain.Features260.DndAction.RESTAURAR -> {
                    Features260Data.setDnd(appContext, false)
                    dndApplied = false
                }
                else -> {}
            }
            // Qi: aviso de calor propio, una vez por carga (heatFired).
            if (prefs.wirelessLimitOn && snap.pluggedIn) {
                val wd = com.baterion.app.domain.Features260Extra.wirelessDecision(
                    pluggedCode = BatterySignals260.pluggedCode(appContext),
                    levelPct = snap.level, tempC = snap.tempC,
                    enabled = true,
                    configuredLimitPct = prefs.wirelessLimitPct,
                    heatThresholdC = prefs.wirelessHeatAlertC,
                    alreadyFired = heatFired
                )
                if (wd.heatAlert) {
                    alerts += AlertEvent(
                        ID_WIRELESS_HEAT, "Calor en carga inalámbrica",
                        "Va a ${Calc.fmt1(snap.tempC)} °C en la base Qi. " +
                            "Baterion no puede apagar la base: sepáralo un " +
                            "rato si sigue subiendo.",
                        urgent = false
                    )
                    heatFired = true
                }
            }
            // Cargador inestable: muestras de esta sesión de carga.
            if (snap.pluggedIn && prefs.unstableChargerOn) {
                val sample = "$now:${snap.voltageV}:${snap.watts ?: 0.0}:${snap.level}"
                unstableSamples = (unstableSamples.split(";")
                    .filter { it.isNotBlank() } + sample)
                    .takeLast(120).joinToString(";")
                val parsed = unstableSamples.split(";").mapNotNull { part ->
                    val f = part.split(":")
                    if (f.size == 4) com.baterion.app.domain.Features260.PowerSample(
                        f[0].toLongOrNull() ?: 0L, f[1].toDoubleOrNull(),
                        f[2].toDoubleOrNull(), f[3].toIntOrNull()
                    ) else null
                }
                val assess = com.baterion.app.domain.Features260
                    .chargerStability(parsed)
                if (assess.verdict ==
                    com.baterion.app.domain.Features260.ChargerStability.INESTABLE &&
                    now - unstableAlertedAt >= 7L * 24 * 3600_000L
                ) {
                    alerts += AlertEvent(
                        ID_UNSTABLE, "Carga inestable (estimación)",
                        assess.text, urgent = false
                    )
                    unstableAlertedAt = now
                }
            } else if (!snap.pluggedIn) {
                unstableSamples = ""
            }
            // Señales de batería dañada: aviso honesto, semanal como mucho.
            if (prefs.swollenAlertOn &&
                now - swollenAlertedAt >= 7L * 24 * 3600_000L
            ) {
                val sig = com.baterion.app.domain.Features260Extra.batterySignals(
                    healthCode = com.baterion.app.domain.Features260Extra
                        .healthCodeFromLabel(snap.health),
                    tempC = snap.tempC, voltageV = snap.voltageV,
                    present = snap.present, levelPct = snap.level
                )
                if (sig.level ==
                    com.baterion.app.domain.Features260Extra
                        .BatteryWarningLevel.SERVICIO_TECNICO
                ) {
                    alerts += AlertEvent(
                        ID_SWOLLEN, "Revisa tu batería en servicio técnico",
                        sig.advice, urgent = false
                    )
                    swollenAlertedAt = now
                }
            }
            // Historial de límites aplicados con su fuente.
            runCatching {
                val decision = effectiveLimitDecision(
                    prefs, snap, s.copy(chargeMaxWatts = chargeMaxW), now
                )
                LimitHistory260.entryFromDecision(decision, now)?.let { e ->
                    limitAppliedHistory = LimitHistory260.record(
                        limitAppliedHistory, e.limitPct, e.source, now
                    )
                }
            }

            // ---- 2.6.6: DND noche, despertares, cargador lento ----
            runCatching {
                val r = Features266AData.evaluateDndNight(
                    appContext, prefs.dndNightOn, snap.pluggedIn,
                    prefs.dndNightStartMinute, prefs.dndNightEndMinute,
                    dndNightSession, otherOwnerApplied = dndApplied,
                    nowMinute = hour260 * 60 + min260
                )
                dndNightSession = r.sessionEncoded
            }
            if (prefs.wakeAlertOn && now - wakeLastCheckAt >= 6L * 3600_000L) {
                wakeLastCheckAt = now
                runCatching {
                    val check = Features266AData.checkWakeSuspects(appContext)
                    val suspect = check.suspects.firstOrNull()
                    if (suspect != null && com.baterion.app.domain.Features266A
                            .shouldAlertWake(suspect, wakeAlertHistory, now)
                    ) {
                        Features266AData.showWakeAlert(appContext, suspect)
                        wakeAlertHistory = com.baterion.app.domain.Features266A
                            .markWakeAlerted(wakeAlertHistory, suspect, now)
                    }
                }
            }
            if (prefs.slowChargeAlertOn && snap.pluggedIn) {
                runCatching {
                    val samples = unstableSamples.split(";").mapNotNull {
                        it.split(":").getOrNull(2)?.toDoubleOrNull()
                    }
                    val assess = Features266AData.assessSlowCharge(
                        appContext,
                        dao.chargeSessionsOnce().map {
                            com.baterion.app.domain.ChargeSessionInfo(
                                it.start, it.end, it.fromLevel, it.toLevel,
                                it.maxWatts, it.maxTempC, it.estCapacityMah
                            )
                        },
                        chargeStart, chargeStartLevel,
                        if (prefs.chargeLimitOn) prefs.chargeLimitPct else 100, samples
                    )
                    if (com.baterion.app.domain.Features266A
                            .shouldAlertSlowCharge(
                                assess, chargeStart, slowAlertedSession,
                                slowAlertedAt, now
                            )
                    ) {
                        alerts += AlertEvent(
                            ID_SLOW_CHARGE266, "Carga más lenta que tu mejor",
                            assess.text, urgent = false
                        )
                        slowAlertedSession = chargeStart
                        slowAlertedAt = now
                    }
                }
            }
        }

        prefsStore.updateSession {
            s.copy(
                unplugTime = unplugTime, unplugLevel = unplugLevel,
                screenOnSec = screenOnSec, screenOffSec = screenOffSec,
                lastTickTime = now, lastLevel = snap.level, charging = snap.pluggedIn,
                chargeStartTime = chargeStart, chargeStartLevel = chargeStartLevel,
                chargeMaxWatts = chargeMaxW, chargeMaxTempC = chargeMaxTemp,
                chargeCounterStartMah = chargeCounterStart,
                fullRecorded = false,
                fullCounterPeakMah = fullPeak,
                timeAt100Start = at100Start, timeAt100ByDay = at100Days,
                nightStartTime = nightStart, nightStartLevel = nightLevel,
                chargeAlertFiredAt = alertLevel, tempAlertFired = alertTemp,
                morningSummaryPending = morningPending,
                morningNightEnd = morningNightEnd,
                drainAlertEpisodeStart = drainAlertEpisode,
                drainAlertFiredAt = drainAlertAt,
                heatAlertFired = heatFired,
                newAppAlertedPkgs = newAppAlerted,
                lastNewAppCheckAt = lastNewAppCheck,
                heatPaused = heatPaused,
                heatPauseAlerted = heatPauseAlerted,
                plugEvents = plugEvents,
                cableAlertFiredAt = cableAlertAt,
                weeklySummaryLastAt = weeklyLast,
                limitHistory = limitHistory,
                limitSavedCyclesEst = limitSaved,
                limitSavedCounted = limitSavedCounted,
                tempByDay = tempByDay,
                netStats = netStats,
                calibrationAlertedAt = calibrationAlertedAt,
                smartLowFiredAt = smartLowAt,
                healthDropAlertedAt = healthDropAt,
                chargerDegradedAlertedAt = chargerDegAt,
                dirtyPortAlertedAt = dirtyPortAt,
                communityLastAt = communityAt,
                versionHistory = versionHistory,
                forgetPlugFiredDay = forgetFiredDay,
                airplaneAppliedByUs = airplaneApplied,
                airplanePrevOn = airplanePrev,
                dndAppliedByUs = dndApplied,
                unstableSamples = unstableSamples,
                unstableAlertedAt = unstableAlertedAt,
                limitAppliedHistory = limitAppliedHistory,
                swollenAlertedAt = swollenAlertedAt,
                dndNightSession = dndNightSession,
                wakeAlertHistory = wakeAlertHistory,
                wakeLastCheckAt = wakeLastCheckAt,
                slowChargeAlertedSessionStart = slowAlertedSession,
                slowChargeAlertedAt = slowAlertedAt
            )
        }
        return alerts
    }

    private fun addAt100(encoded: String, start: Long, secs: Long): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(start)
        val map = parseAt100(encoded).toMutableMap()
        map[day] = (map[day] ?: 0L) + secs
        // Solo últimos 14 días.
        val keys = map.keys.sorted().takeLast(14)
        return keys.joinToString(";") { "$it=${map[it]}" }
    }

    companion object {
        const val ID_CHARGE_LIMIT = 2001
        const val ID_TEMP = 2002
        const val ID_MORNING = 2003
        const val ID_ABNORMAL_DRAIN = 2004
        const val ID_HEAT_CHARGE = 2005
        const val ID_NEW_APP = 2006
        const val ID_POCKET = 2007
        const val ID_HEAT_PAUSE = 2008
        const val ID_CABLE = 2009
        const val ID_WEEKLY = 2010
        const val ID_SMART_LOW = 2011
        const val ID_CALIBRATION = 2012
        const val ID_HEALTH_DROP = 2013
        const val ID_CHARGER_DEGRADED = 2014
        const val ID_DIRTY_PORT = 2015
        const val ID_NIGHT_DATA = 2016
        const val ID_CHARGE_START = 2017
        const val ID_WIRELESS_HEAT = 2018
        const val ID_UNSTABLE = 2019
        const val ID_SWOLLEN = 2020
        const val ID_SLOW_CHARGE266 = 2663
        // Monitor, worker y UI pueden llamar a tick() a la vez: sin esto, dos
        // pasos simultáneos podrían disparar la misma alerta dos veces o
        // pisarse el estado de sesión.
        private val tickMutex = Mutex()
        // Último intento de reaplicar el límite (2.2.1): si falla, no
        // reintentar en cada tick del monitor/UI.
        @Volatile private var lastLimitReapplyAt = 0L
        private const val LIMIT_REAPPLY_RETRY_MS = 15L * 60_000L

        fun parseAt100(encoded: String): Map<String, Long> =
            encoded.split(";").mapNotNull { part ->
                val kv = part.split("=")
                if (kv.size == 2) kv[0] to (kv[1].toLongOrNull() ?: 0L) else null
            }.toMap()
    }
}
