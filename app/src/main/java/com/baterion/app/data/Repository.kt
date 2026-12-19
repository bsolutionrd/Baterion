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
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class AlertEvent(val title: String, val text: String)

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
            LevelSample(now, snap.level, BatteryReader.isScreenOn(appContext), snap.charging)
        )
        dao.pruneSamples(now - 30L * 24 * 3600_000L)
    }

    /**
     * Un paso del monitor. Devuelve alertas a notificar (carga/temperatura/resumen).
     * [screenOn] se pasa para poder probarlo; por defecto se lee del sistema.
     */
    suspend fun tick(
        now: Long = System.currentTimeMillis(),
        snap: BatterySnapshot = BatteryReader.read(appContext),
        screenOn: Boolean = BatteryReader.isScreenOn(appContext)
    ): List<AlertEvent> {
        val alerts = mutableListOf<AlertEvent>()
        val prefs = prefsStore.prefs.first()
        var s = prefsStore.session.first()

        // Primera vez: arrancar sesión desde ahora.
        if (s.lastTickTime == 0L) {
            s = s.copy(
                unplugTime = now, unplugLevel = snap.level,
                lastTickTime = now, lastLevel = snap.level, charging = snap.charging,
                chargeStartTime = if (snap.charging) now else 0L,
                chargeStartLevel = snap.level
            )
            prefsStore.updateSession { s }
            recordSample(now)
            return alerts
        }

        val elapsedSec = ((now - s.lastTickTime) / 1000L).coerceIn(0, 6 * 3600L)
        var screenOnSec = s.screenOnSec
        var screenOffSec = s.screenOffSec
        if (!snap.charging) {
            if (screenOn) screenOnSec += elapsedSec else screenOffSec += elapsedSec
        }

        // Ciclos contados por la app: 100% cargado en total = 1 ciclo.
        if (snap.charging && snap.level > s.lastLevel && s.lastLevel >= 0) {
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
        if (snap.charging && snap.level >= 100) {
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
        if (snap.charging && snap.level >= 100) {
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

        if (snap.charging && !s.charging) {
            // Empieza a cargar: cerrar sesión de uso si hubo una real.
            if (unplugTime > 0 && now - unplugTime > 10 * 60000L) {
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
            chargeMaxW = snap.watts ?: 0.0
            chargeMaxTemp = snap.tempC
            chargeCounterStart = snap.chargeCounterMah ?: -1
            fullPeak = if (snap.level >= 100) (snap.chargeCounterMah ?: 0) else 0
            screenOnSec = 0; screenOffSec = 0
        }
        if (!snap.charging && s.charging) {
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
        if (snap.charging) {
            snap.watts?.let { if (it > chargeMaxW) chargeMaxW = it }
            if (snap.tempC > chargeMaxTemp) chargeMaxTemp = snap.tempC
        }

        // Consumo nocturno: pantalla apagada con batería 3 h o más de noche.
        var nightStart = s.nightStartTime
        var nightLevel = s.nightStartLevel
        var morningPending = s.morningSummaryPending
        if (prefs.nightDetectOn && !snap.charging && !screenOn) {
            if (nightStart == 0L) { nightStart = now; nightLevel = snap.level }
        } else if (nightStart != 0L) {
            val nightMin = (now - nightStart) / 60000L
            val hour = Calendar.getInstance().apply { timeInMillis = nightStart }
                .get(Calendar.HOUR_OF_DAY)
            val isNight = hour >= 21 || hour < 6
            if (nightMin >= 180 && isNight && !snap.charging) {
                val rate = Calc.perHour(nightLevel, snap.level, nightMin) ?: 0.0
                dao.insertNight(
                    NightReportEnt(
                        start = nightStart, end = now,
                        fromLevel = nightLevel, toLevel = snap.level, perHour = rate
                    )
                )
                if (prefs.morningSummaryOn) {
                    morningPending = "Anoche tu batería bajó de $nightLevel% a ${snap.level}% " +
                        "en ${Calc.fmtDuration(nightMin)} (${Calc.fmt1(rate)} %/h en reposo)."
                }
            }
            nightStart = 0L
        }
        if (morningPending.isNotEmpty() && screenOn) {
            alerts += AlertEvent("Resumen de anoche", morningPending)
            morningPending = ""
        }

        // Alertas de carga y temperatura (una vez por carga / por episodio).
        var alertLevel = s.chargeAlertFiredAt
        var alertTemp = s.tempAlertFired
        if (prefs.chargeAlertOn && snap.charging &&
            snap.level >= prefs.chargeAlertPct && alertLevel != prefs.chargeAlertPct
        ) {
            alerts += AlertEvent(
                "Batería al ${snap.level}%",
                "Llegó a tu límite de ${prefs.chargeAlertPct}%. Puedes desconectar para cuidar la batería."
            )
            alertLevel = prefs.chargeAlertPct
        }
        if (!snap.charging) alertLevel = -1
        if (prefs.tempAlertOn && snap.tempC >= prefs.tempAlertC && !alertTemp) {
            alerts += AlertEvent(
                "Batería caliente: ${Calc.fmt1(snap.tempC)} °C",
                "Pasó de ${prefs.tempAlertC} °C. El calor envejece la batería: busca un lugar fresco."
            )
            alertTemp = true
        }
        if (snap.tempC < prefs.tempAlertC - 2) alertTemp = false

        prefsStore.updateSession {
            s.copy(
                unplugTime = unplugTime, unplugLevel = unplugLevel,
                screenOnSec = screenOnSec, screenOffSec = screenOffSec,
                lastTickTime = now, lastLevel = snap.level, charging = snap.charging,
                chargeStartTime = chargeStart, chargeStartLevel = chargeStartLevel,
                chargeMaxWatts = chargeMaxW, chargeMaxTempC = chargeMaxTemp,
                chargeCounterStartMah = chargeCounterStart,
                fullRecorded = false,
                fullCounterPeakMah = fullPeak,
                timeAt100Start = at100Start, timeAt100ByDay = at100Days,
                nightStartTime = nightStart, nightStartLevel = nightLevel,
                chargeAlertFiredAt = alertLevel, tempAlertFired = alertTemp,
                morningSummaryPending = morningPending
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
        fun parseAt100(encoded: String): Map<String, Long> =
            encoded.split(";").mapNotNull { part ->
                val kv = part.split("=")
                if (kv.size == 2) kv[0] to (kv[1].toLongOrNull() ?: 0L) else null
            }.toMap()
    }
}
