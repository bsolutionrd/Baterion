package com.baterion.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.baterion.app.domain.Prefs
import com.baterion.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "baterion_prefs")

/** Estado de sesión que el monitor va acumulando (desconexión, carga, noche, prueba). */
data class SessionState(
    val unplugTime: Long = 0L,
    val unplugLevel: Int = 100,
    val screenOnSec: Long = 0L,
    val screenOffSec: Long = 0L,
    val lastTickTime: Long = 0L,
    val lastLevel: Int = -1,
    val charging: Boolean = false,
    val chargeStartTime: Long = 0L,
    val chargeStartLevel: Int = 0,
    val chargeMaxWatts: Double = 0.0,
    val chargeMaxTempC: Double = 0.0,
    val chargeCounterStartMah: Int = -1,
    val fullRecorded: Boolean = false,
    val fullCounterPeakMah: Int = 0,
    val timeAt100Start: Long = 0L,
    val timeAt100ByDay: String = "",
    val nightStartTime: Long = 0L,
    val nightStartLevel: Int = 0,
    val drainTestStart: Long = 0L,
    val drainTestLevel: Int = 0,
    val drainTestResult: Double = -1.0,
    val drainTestMinutes: Long = 0L,
    val chargeAlertFiredAt: Int = -1,
    val tempAlertFired: Boolean = false,
    val morningSummaryPending: String = "",
    /** Cuándo terminó la noche del resumen pendiente (para la hora elegida). */
    val morningNightEnd: Long = 0L,
    /** Episodio de pantalla apagada ya avisado por drenaje anormal. */
    val drainAlertEpisodeStart: Long = 0L,
    val drainAlertFiredAt: Long = 0L,
    /** Última versión ya avisada (banner o notificación): no repetir. */
    val lastNotifiedUpdateCode: Int = 0,
    /** Diagnóstico (2.1.4): cuándo fue la última comprobación real de
     *  update.json y qué salió, visible en Ajustes → Actualizaciones. */
    val lastUpdateCheckAt: Long = 0L,
    val lastUpdateCheckResult: String = "",
    /** Aviso de calor al cargar ya disparado en esta carga. */
    val heatAlertFired: Boolean = false,
    /** Apps nuevas ya avisadas por drenaje (paquetes separados por coma). */
    val newAppAlertedPkgs: String = "",
    val lastNewAppCheckAt: Long = 0L,
    // ---- 2.3.0 ----
    /** Carga pausada por calor (hay que reanudar al enfriar/reconciliar). */
    val heatPaused: Boolean = false,
    val heatPauseAlerted: Boolean = false,
    /** Transiciones de enchufe recientes (epoch ms separados por coma). */
    val plugEvents: String = "",
    val cableAlertFiredAt: Long = 0L,
    /** Último resumen semanal enviado (epoch ms). */
    val weeklySummaryLastAt: Long = 0L,
    /** Tiempo enchufado en cada límite: "85=segundos;90=segundos". */
    val limitHistory: String = "",
    /** Ciclos no cargados por parar en el límite (estimación). */
    val limitSavedCyclesEst: Double = 0.0,
    /** Ya se contó el ahorro de esta sesión de carga. */
    val limitSavedCounted: Boolean = false,
    // ---- 2.4.0 ----
    val tempByDay: String = "",
    val netStats: String = "",
    val lastCalibrationAt: Long = 0L,
    val calibrationAlertedAt: Long = 0L,
    val smartLowFiredAt: Long = 0L,
    val healthDropAlertedAt: Long = 0L,
    val chargerDegradedAlertedAt: Long = 0L,
    val dirtyPortAlertedAt: Long = 0L,
    val communityLastAt: Long = 0L,
    val versionHistory: String = ""
)

class PrefsStore(private val context: Context) {

    val prefs: Flow<Prefs> = context.dataStore.data.map { p ->
        Prefs(
            themeMode = runCatching { ThemeMode.valueOf(p[K_THEME] ?: ThemeMode.GRIS_FRIO.name) }
                .getOrDefault(ThemeMode.GRIS_FRIO),
            capacityMah = p[K_CAPACITY] ?: 4900,
            settingsPercent = p[K_SETTINGS_PCT]?.takeIf { it in 1..100 },
            monitorOn = p[K_MONITOR] ?: true,
            hideNotification = p[K_HIDE_NOTIF] ?: false,
            chargeAlertOn = p[K_CHARGE_ALERT] ?: true,
            chargeAlertPct = p[K_CHARGE_PCT] ?: 80,
            tempAlertOn = p[K_TEMP_ALERT] ?: true,
            tempAlertC = p[K_TEMP_C] ?: 42,
            nightDetectOn = p[K_NIGHT] ?: true,
            morningSummaryOn = p[K_MORNING] ?: true,
            morningSummaryHour = (p[K_MORNING_HOUR] ?: 7).coerceIn(0, 23),
            abnormalDrainAlertOn = p[K_ABNORMAL_DRAIN] ?: true,
            advancedOn = p[K_ADVANCED] ?: false,
            updateNotifyOn = p[K_UPDATE_NOTIFY] ?: true,
            appliedTips = (p[K_TIPS] ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet(),
            checklistDone = p[K_CHECKLIST] ?: emptySet(),
            drainBeforePerHour = p[K_DRAIN_BEFORE]?.takeIf { it >= 0 },
            drainAfterPerHour = p[K_DRAIN_AFTER]?.takeIf { it >= 0 },
            cyclesCounted = p[K_CYCLES] ?: 0.0,
            cyclesSince = p[K_CYCLES_SINCE] ?: 0L,
            language = p[K_LANGUAGE] ?: "Idioma del teléfono",
            setupDone = p[K_SETUP] ?: false,
            pocketModeOn = p[K_POCKET] ?: false,
            heatChargeAlertOn = p[K_HEAT_CHARGE] ?: true,
            chargeLimitOn = p[K_LIMIT_ON] ?: false,
            chargeLimitPct = (p[K_LIMIT_PCT] ?: 85).coerceIn(40, 100),
            rechargeLevelPct = (p[K_RECHARGE_PCT] ?: 85).coerceIn(40, 100),
            rechargeApplyAfterMax = p[K_RECHARGE_APPLY] ?: true,
            passThroughOn = p[K_PASS_ON] ?: false,
            passThroughPct = (p[K_PASS_PCT] ?: 85).coerceIn(20, 100),
            limitScheduleOn = p[K_SCHED_ON] ?: false,
            nightLimitPct = (p[K_NIGHT_LIMIT] ?: 80).coerceIn(40, 100),
            dayLimitPct = (p[K_DAY_LIMIT] ?: 90).coerceIn(40, 100),
            nightStartHour = (p[K_NIGHT_START] ?: 22).coerceIn(0, 23),
            nightEndHour = (p[K_NIGHT_END] ?: 7).coerceIn(0, 23),
            chargerLimitOn = p[K_CHARGER_LIMIT_ON] ?: false,
            fastLimitPct = (p[K_FAST_LIMIT] ?: 85).coerceIn(40, 100),
            slowLimitPct = (p[K_SLOW_LIMIT] ?: 100).coerceIn(40, 100),
            fastThresholdW = (p[K_FAST_W] ?: 15).coerceIn(5, 60),
            heatPauseOn = p[K_HEAT_PAUSE_ON] ?: false,
            heatPauseTempC = (p[K_HEAT_PAUSE_C] ?: 42).coerceIn(38, 50),
            loudLimitAlertOn = p[K_LOUD_ALERT] ?: false,
            fullByOn = p[K_FULLBY_ON] ?: false,
            fullByHour = (p[K_FULLBY_HOUR] ?: 7).coerceIn(0, 23),
            fullByMinute = (p[K_FULLBY_MIN] ?: 0).coerceIn(0, 59),
            fullByTargetPct = (p[K_FULLBY_TARGET] ?: 100).coerceIn(40, 100),
            cableAlertOn = p[K_CABLE_ALERT] ?: true,
            weeklySummaryOn = p[K_WEEKLY_ON] ?: true,
            weeklySummaryDay = (p[K_WEEKLY_DAY] ?: 1).coerceIn(1, 7),
            weeklySummaryHour = (p[K_WEEKLY_HOUR] ?: 20).coerceIn(0, 23),
            travelProfileOn = p[K_TRAVEL] ?: false,
            wifiLimitOn = p[K_WIFI_LIMIT] ?: false,
            homeSsid = p[K_HOME_SSID] ?: "",
            workSsid = p[K_WORK_SSID] ?: "",
            homeLimitPct = (p[K_HOME_LIMIT] ?: 85).coerceIn(40, 100),
            workLimitPct = (p[K_WORK_LIMIT] ?: 90).coerceIn(40, 100),
            gameModeOn = p[K_GAME] ?: false,
            cinemaModeOn = p[K_CINEMA] ?: false,
            cinemaLimitPct = (p[K_CINEMA_LIMIT] ?: 80).coerceIn(40, 100),
            slowNightOn = p[K_SLOW_NIGHT] ?: false,
            calibrationReminderOn = p[K_CALIB] ?: true,
            smartLowAlertOn = p[K_SMART_LOW] ?: true,
            communityOn = p[K_COMMUNITY] ?: false,
            healthGoalPct = (p[K_GOAL_PCT] ?: 90).coerceIn(50, 100),
            healthGoalDate = p[K_GOAL_DATE] ?: 0L
        )
    }

    suspend fun update(transform: (Prefs) -> Prefs) {
        context.dataStore.edit { p ->
            val current = Prefs(
                themeMode = runCatching { ThemeMode.valueOf(p[K_THEME] ?: ThemeMode.GRIS_FRIO.name) }
                    .getOrDefault(ThemeMode.GRIS_FRIO),
                capacityMah = p[K_CAPACITY] ?: 4900,
                settingsPercent = p[K_SETTINGS_PCT]?.takeIf { it in 1..100 },
                monitorOn = p[K_MONITOR] ?: true,
                hideNotification = p[K_HIDE_NOTIF] ?: false,
                chargeAlertOn = p[K_CHARGE_ALERT] ?: true,
                chargeAlertPct = p[K_CHARGE_PCT] ?: 80,
                tempAlertOn = p[K_TEMP_ALERT] ?: true,
                tempAlertC = p[K_TEMP_C] ?: 42,
                nightDetectOn = p[K_NIGHT] ?: true,
                morningSummaryOn = p[K_MORNING] ?: true,
                morningSummaryHour = (p[K_MORNING_HOUR] ?: 7).coerceIn(0, 23),
                abnormalDrainAlertOn = p[K_ABNORMAL_DRAIN] ?: true,
                advancedOn = p[K_ADVANCED] ?: false,
                updateNotifyOn = p[K_UPDATE_NOTIFY] ?: true,
                appliedTips = (p[K_TIPS] ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet(),
                checklistDone = p[K_CHECKLIST] ?: emptySet(),
                drainBeforePerHour = p[K_DRAIN_BEFORE]?.takeIf { it >= 0 },
                drainAfterPerHour = p[K_DRAIN_AFTER]?.takeIf { it >= 0 },
                cyclesCounted = p[K_CYCLES] ?: 0.0,
                cyclesSince = p[K_CYCLES_SINCE] ?: 0L,
                language = p[K_LANGUAGE] ?: "Idioma del teléfono",
                setupDone = p[K_SETUP] ?: false,
                pocketModeOn = p[K_POCKET] ?: false,
                heatChargeAlertOn = p[K_HEAT_CHARGE] ?: true,
                chargeLimitOn = p[K_LIMIT_ON] ?: false,
                chargeLimitPct = (p[K_LIMIT_PCT] ?: 85).coerceIn(40, 100),
                rechargeLevelPct = (p[K_RECHARGE_PCT] ?: 85).coerceIn(40, 100),
                rechargeApplyAfterMax = p[K_RECHARGE_APPLY] ?: true,
                passThroughOn = p[K_PASS_ON] ?: false,
                passThroughPct = (p[K_PASS_PCT] ?: 85).coerceIn(20, 100),
                limitScheduleOn = p[K_SCHED_ON] ?: false,
                nightLimitPct = (p[K_NIGHT_LIMIT] ?: 80).coerceIn(40, 100),
                dayLimitPct = (p[K_DAY_LIMIT] ?: 90).coerceIn(40, 100),
                nightStartHour = (p[K_NIGHT_START] ?: 22).coerceIn(0, 23),
                nightEndHour = (p[K_NIGHT_END] ?: 7).coerceIn(0, 23),
                chargerLimitOn = p[K_CHARGER_LIMIT_ON] ?: false,
                fastLimitPct = (p[K_FAST_LIMIT] ?: 85).coerceIn(40, 100),
                slowLimitPct = (p[K_SLOW_LIMIT] ?: 100).coerceIn(40, 100),
                fastThresholdW = (p[K_FAST_W] ?: 15).coerceIn(5, 60),
                heatPauseOn = p[K_HEAT_PAUSE_ON] ?: false,
                heatPauseTempC = (p[K_HEAT_PAUSE_C] ?: 42).coerceIn(38, 50),
                loudLimitAlertOn = p[K_LOUD_ALERT] ?: false,
                fullByOn = p[K_FULLBY_ON] ?: false,
                fullByHour = (p[K_FULLBY_HOUR] ?: 7).coerceIn(0, 23),
                fullByMinute = (p[K_FULLBY_MIN] ?: 0).coerceIn(0, 59),
                fullByTargetPct = (p[K_FULLBY_TARGET] ?: 100).coerceIn(40, 100),
                cableAlertOn = p[K_CABLE_ALERT] ?: true,
                weeklySummaryOn = p[K_WEEKLY_ON] ?: true,
                weeklySummaryDay = (p[K_WEEKLY_DAY] ?: 1).coerceIn(1, 7),
                weeklySummaryHour = (p[K_WEEKLY_HOUR] ?: 20).coerceIn(0, 23),
            travelProfileOn = p[K_TRAVEL] ?: false,
            wifiLimitOn = p[K_WIFI_LIMIT] ?: false,
            homeSsid = p[K_HOME_SSID] ?: "",
            workSsid = p[K_WORK_SSID] ?: "",
            homeLimitPct = (p[K_HOME_LIMIT] ?: 85).coerceIn(40, 100),
            workLimitPct = (p[K_WORK_LIMIT] ?: 90).coerceIn(40, 100),
            gameModeOn = p[K_GAME] ?: false,
            cinemaModeOn = p[K_CINEMA] ?: false,
            cinemaLimitPct = (p[K_CINEMA_LIMIT] ?: 80).coerceIn(40, 100),
            slowNightOn = p[K_SLOW_NIGHT] ?: false,
            calibrationReminderOn = p[K_CALIB] ?: true,
            smartLowAlertOn = p[K_SMART_LOW] ?: true,
            communityOn = p[K_COMMUNITY] ?: false,
            healthGoalPct = (p[K_GOAL_PCT] ?: 90).coerceIn(50, 100),
            healthGoalDate = p[K_GOAL_DATE] ?: 0L
            )
            val n = transform(current)
            p[K_THEME] = n.themeMode.name
            p[K_CAPACITY] = n.capacityMah
            p[K_SETTINGS_PCT] = n.settingsPercent ?: -1
            p[K_MONITOR] = n.monitorOn
            p[K_HIDE_NOTIF] = n.hideNotification
            p[K_CHARGE_ALERT] = n.chargeAlertOn
            p[K_CHARGE_PCT] = n.chargeAlertPct
            p[K_TEMP_ALERT] = n.tempAlertOn
            p[K_TEMP_C] = n.tempAlertC
            p[K_NIGHT] = n.nightDetectOn
            p[K_MORNING] = n.morningSummaryOn
            p[K_MORNING_HOUR] = n.morningSummaryHour.coerceIn(0, 23)
            p[K_ABNORMAL_DRAIN] = n.abnormalDrainAlertOn
            p[K_ADVANCED] = n.advancedOn
            p[K_UPDATE_NOTIFY] = n.updateNotifyOn
            p[K_TIPS] = n.appliedTips.map { it.toString() }.toSet()
            p[K_CHECKLIST] = n.checklistDone
            p[K_DRAIN_BEFORE] = n.drainBeforePerHour ?: -1.0
            p[K_DRAIN_AFTER] = n.drainAfterPerHour ?: -1.0
            p[K_CYCLES] = n.cyclesCounted
            p[K_CYCLES_SINCE] = n.cyclesSince
            p[K_LANGUAGE] = n.language
            p[K_SETUP] = n.setupDone
            p[K_POCKET] = n.pocketModeOn
            p[K_HEAT_CHARGE] = n.heatChargeAlertOn
            p[K_LIMIT_ON] = n.chargeLimitOn
            p[K_LIMIT_PCT] = n.chargeLimitPct.coerceIn(40, 100)
            p[K_RECHARGE_PCT] = n.rechargeLevelPct.coerceIn(40, 100)
            p[K_RECHARGE_APPLY] = n.rechargeApplyAfterMax
            p[K_PASS_ON] = n.passThroughOn
            p[K_PASS_PCT] = n.passThroughPct.coerceIn(20, 100)
            p[K_SCHED_ON] = n.limitScheduleOn
            p[K_NIGHT_LIMIT] = n.nightLimitPct.coerceIn(40, 100)
            p[K_DAY_LIMIT] = n.dayLimitPct.coerceIn(40, 100)
            p[K_NIGHT_START] = n.nightStartHour.coerceIn(0, 23)
            p[K_NIGHT_END] = n.nightEndHour.coerceIn(0, 23)
            p[K_CHARGER_LIMIT_ON] = n.chargerLimitOn
            p[K_FAST_LIMIT] = n.fastLimitPct.coerceIn(40, 100)
            p[K_SLOW_LIMIT] = n.slowLimitPct.coerceIn(40, 100)
            p[K_FAST_W] = n.fastThresholdW.coerceIn(5, 60)
            p[K_HEAT_PAUSE_ON] = n.heatPauseOn
            p[K_HEAT_PAUSE_C] = n.heatPauseTempC.coerceIn(38, 50)
            p[K_LOUD_ALERT] = n.loudLimitAlertOn
            p[K_FULLBY_ON] = n.fullByOn
            p[K_FULLBY_HOUR] = n.fullByHour.coerceIn(0, 23)
            p[K_FULLBY_MIN] = n.fullByMinute.coerceIn(0, 59)
            p[K_FULLBY_TARGET] = n.fullByTargetPct.coerceIn(40, 100)
            p[K_CABLE_ALERT] = n.cableAlertOn
            p[K_WEEKLY_ON] = n.weeklySummaryOn
            p[K_WEEKLY_DAY] = n.weeklySummaryDay.coerceIn(1, 7)
            p[K_WEEKLY_HOUR] = n.weeklySummaryHour.coerceIn(0, 23)
            p[K_TRAVEL] = n.travelProfileOn
            p[K_WIFI_LIMIT] = n.wifiLimitOn
            p[K_HOME_SSID] = n.homeSsid
            p[K_WORK_SSID] = n.workSsid
            p[K_HOME_LIMIT] = n.homeLimitPct.coerceIn(40, 100)
            p[K_WORK_LIMIT] = n.workLimitPct.coerceIn(40, 100)
            p[K_GAME] = n.gameModeOn
            p[K_CINEMA] = n.cinemaModeOn
            p[K_CINEMA_LIMIT] = n.cinemaLimitPct.coerceIn(40, 100)
            p[K_SLOW_NIGHT] = n.slowNightOn
            p[K_CALIB] = n.calibrationReminderOn
            p[K_SMART_LOW] = n.smartLowAlertOn
            p[K_COMMUNITY] = n.communityOn
            p[K_GOAL_PCT] = n.healthGoalPct.coerceIn(50, 100)
            p[K_GOAL_DATE] = n.healthGoalDate
        }
    }

    val session: Flow<SessionState> = context.dataStore.data.map { p -> readSession(p) }

    suspend fun updateSession(transform: (SessionState) -> SessionState) {
        context.dataStore.edit { p ->
            val n = transform(readSession(p))
            p[S_UNPLUG_TIME] = n.unplugTime
            p[S_UNPLUG_LEVEL] = n.unplugLevel
            p[S_SCREEN_ON] = n.screenOnSec
            p[S_SCREEN_OFF] = n.screenOffSec
            p[S_LAST_TICK] = n.lastTickTime
            p[S_LAST_LEVEL] = n.lastLevel
            p[S_CHARGING] = n.charging
            p[S_CHARGE_START] = n.chargeStartTime
            p[S_CHARGE_LEVEL] = n.chargeStartLevel
            p[S_CHARGE_W] = n.chargeMaxWatts
            p[S_CHARGE_TEMP] = n.chargeMaxTempC
            p[S_CHARGE_COUNTER] = n.chargeCounterStartMah
            p[S_FULL_REC] = n.fullRecorded
            p[S_FULL_PEAK] = n.fullCounterPeakMah
            p[S_AT100_START] = n.timeAt100Start
            p[S_AT100_DAYS] = n.timeAt100ByDay
            p[S_NIGHT_START] = n.nightStartTime
            p[S_NIGHT_LEVEL] = n.nightStartLevel
            p[S_DRAIN_START] = n.drainTestStart
            p[S_DRAIN_LEVEL] = n.drainTestLevel
            p[S_DRAIN_RESULT] = n.drainTestResult
            p[S_DRAIN_MIN] = n.drainTestMinutes
            p[S_ALERT_LEVEL] = n.chargeAlertFiredAt
            p[S_ALERT_TEMP] = n.tempAlertFired
            p[S_MORNING] = n.morningSummaryPending
            p[S_MORNING_END] = n.morningNightEnd
            p[S_DRAIN_ALERT_EPISODE] = n.drainAlertEpisodeStart
            p[S_DRAIN_ALERT_AT] = n.drainAlertFiredAt
            p[S_LAST_NOTIFIED_UPDATE] = n.lastNotifiedUpdateCode
            p[S_LAST_UPDATE_CHECK_AT] = n.lastUpdateCheckAt
            p[S_LAST_UPDATE_CHECK_RESULT] = n.lastUpdateCheckResult
            p[S_HEAT_FIRED] = n.heatAlertFired
            p[S_NEW_APP_ALERTED] = n.newAppAlertedPkgs
            p[S_NEW_APP_CHECK] = n.lastNewAppCheckAt
            p[S_HEAT_PAUSED] = n.heatPaused
            p[S_HEAT_PAUSE_ALERTED] = n.heatPauseAlerted
            p[S_PLUG_EVENTS] = n.plugEvents
            p[S_CABLE_ALERT_AT] = n.cableAlertFiredAt
            p[S_WEEKLY_LAST] = n.weeklySummaryLastAt
            p[S_LIMIT_HISTORY] = n.limitHistory
            p[S_LIMIT_SAVED] = n.limitSavedCyclesEst
            p[S_LIMIT_SAVED_COUNTED] = n.limitSavedCounted
            p[S_TEMP_BY_DAY] = n.tempByDay
            p[S_NET_STATS] = n.netStats
            p[S_LAST_CALIB] = n.lastCalibrationAt
            p[S_CALIB_ALERTED] = n.calibrationAlertedAt
            p[S_SMART_LOW_AT] = n.smartLowFiredAt
            p[S_HEALTH_DROP_AT] = n.healthDropAlertedAt
            p[S_CHARGER_DEG_AT] = n.chargerDegradedAlertedAt
            p[S_DIRTY_PORT_AT] = n.dirtyPortAlertedAt
            p[S_COMMUNITY_AT] = n.communityLastAt
            p[S_VERSION_HISTORY] = n.versionHistory
        }
    }

    private fun readSession(p: androidx.datastore.preferences.core.Preferences) = SessionState(
        unplugTime = p[S_UNPLUG_TIME] ?: 0L,
        unplugLevel = p[S_UNPLUG_LEVEL] ?: 100,
        screenOnSec = p[S_SCREEN_ON] ?: 0L,
        screenOffSec = p[S_SCREEN_OFF] ?: 0L,
        lastTickTime = p[S_LAST_TICK] ?: 0L,
        lastLevel = p[S_LAST_LEVEL] ?: -1,
        charging = p[S_CHARGING] ?: false,
        chargeStartTime = p[S_CHARGE_START] ?: 0L,
        chargeStartLevel = p[S_CHARGE_LEVEL] ?: 0,
        chargeMaxWatts = p[S_CHARGE_W] ?: 0.0,
        chargeMaxTempC = p[S_CHARGE_TEMP] ?: 0.0,
        chargeCounterStartMah = p[S_CHARGE_COUNTER] ?: -1,
        fullRecorded = p[S_FULL_REC] ?: false,
        fullCounterPeakMah = p[S_FULL_PEAK] ?: 0,
        timeAt100Start = p[S_AT100_START] ?: 0L,
        timeAt100ByDay = p[S_AT100_DAYS] ?: "",
        nightStartTime = p[S_NIGHT_START] ?: 0L,
        nightStartLevel = p[S_NIGHT_LEVEL] ?: 0,
        drainTestStart = p[S_DRAIN_START] ?: 0L,
        drainTestLevel = p[S_DRAIN_LEVEL] ?: 0,
        drainTestResult = p[S_DRAIN_RESULT] ?: -1.0,
        drainTestMinutes = p[S_DRAIN_MIN] ?: 0L,
        chargeAlertFiredAt = p[S_ALERT_LEVEL] ?: -1,
        tempAlertFired = p[S_ALERT_TEMP] ?: false,
        morningSummaryPending = p[S_MORNING] ?: "",
        morningNightEnd = p[S_MORNING_END] ?: 0L,
        drainAlertEpisodeStart = p[S_DRAIN_ALERT_EPISODE] ?: 0L,
        drainAlertFiredAt = p[S_DRAIN_ALERT_AT] ?: 0L,
        lastNotifiedUpdateCode = p[S_LAST_NOTIFIED_UPDATE] ?: 0,
        lastUpdateCheckAt = p[S_LAST_UPDATE_CHECK_AT] ?: 0L,
        lastUpdateCheckResult = p[S_LAST_UPDATE_CHECK_RESULT] ?: "",
        heatAlertFired = p[S_HEAT_FIRED] ?: false,
        newAppAlertedPkgs = p[S_NEW_APP_ALERTED] ?: "",
        lastNewAppCheckAt = p[S_NEW_APP_CHECK] ?: 0L,
        heatPaused = p[S_HEAT_PAUSED] ?: false,
        heatPauseAlerted = p[S_HEAT_PAUSE_ALERTED] ?: false,
        plugEvents = p[S_PLUG_EVENTS] ?: "",
        cableAlertFiredAt = p[S_CABLE_ALERT_AT] ?: 0L,
        weeklySummaryLastAt = p[S_WEEKLY_LAST] ?: 0L,
        limitHistory = p[S_LIMIT_HISTORY] ?: "",
        limitSavedCyclesEst = p[S_LIMIT_SAVED] ?: 0.0,
        limitSavedCounted = p[S_LIMIT_SAVED_COUNTED] ?: false,
        tempByDay = p[S_TEMP_BY_DAY] ?: "",
        netStats = p[S_NET_STATS] ?: "",
        lastCalibrationAt = p[S_LAST_CALIB] ?: 0L,
        calibrationAlertedAt = p[S_CALIB_ALERTED] ?: 0L,
        smartLowFiredAt = p[S_SMART_LOW_AT] ?: 0L,
        healthDropAlertedAt = p[S_HEALTH_DROP_AT] ?: 0L,
        chargerDegradedAlertedAt = p[S_CHARGER_DEG_AT] ?: 0L,
        dirtyPortAlertedAt = p[S_DIRTY_PORT_AT] ?: 0L,
        communityLastAt = p[S_COMMUNITY_AT] ?: 0L,
        versionHistory = p[S_VERSION_HISTORY] ?: ""
    )

    private companion object {
        val K_THEME = stringPreferencesKey("theme")
        val K_CAPACITY = intPreferencesKey("capacity_mah")
        val K_SETTINGS_PCT = intPreferencesKey("settings_pct")
        val K_MONITOR = booleanPreferencesKey("monitor_on")
        val K_HIDE_NOTIF = booleanPreferencesKey("hide_notif")
        val K_CHARGE_ALERT = booleanPreferencesKey("charge_alert_on")
        val K_CHARGE_PCT = intPreferencesKey("charge_alert_pct")
        val K_TEMP_ALERT = booleanPreferencesKey("temp_alert_on")
        val K_TEMP_C = intPreferencesKey("temp_alert_c")
        val K_NIGHT = booleanPreferencesKey("night_detect")
        val K_MORNING = booleanPreferencesKey("morning_summary")
        val K_MORNING_HOUR = intPreferencesKey("morning_summary_hour")
        val K_ABNORMAL_DRAIN = booleanPreferencesKey("abnormal_drain_alert")
        val K_ADVANCED = booleanPreferencesKey("advanced_on")
        val K_UPDATE_NOTIFY = booleanPreferencesKey("update_notify_on")
        val K_TIPS = stringSetPreferencesKey("applied_tips")
        val K_CHECKLIST = stringSetPreferencesKey("checklist_done")
        val K_DRAIN_BEFORE = doublePreferencesKey("drain_before")
        val K_DRAIN_AFTER = doublePreferencesKey("drain_after")
        val K_CYCLES = doublePreferencesKey("cycles_counted")
        val K_CYCLES_SINCE = longPreferencesKey("cycles_since")
        val K_LANGUAGE = stringPreferencesKey("language")
        val K_SETUP = booleanPreferencesKey("setup_done")
        val K_POCKET = booleanPreferencesKey("pocket_mode_on")
        val K_HEAT_CHARGE = booleanPreferencesKey("heat_charge_alert_on")
        val K_LIMIT_ON = booleanPreferencesKey("charge_limit_on")
        val K_LIMIT_PCT = intPreferencesKey("charge_limit_pct")
        val K_RECHARGE_PCT = intPreferencesKey("recharge_level_pct")
        val K_RECHARGE_APPLY = booleanPreferencesKey("recharge_apply_after_max")
        val K_PASS_ON = booleanPreferencesKey("pass_through_on")
        val K_PASS_PCT = intPreferencesKey("pass_through_pct")
        val K_SCHED_ON = booleanPreferencesKey("limit_schedule_on")
        val K_NIGHT_LIMIT = intPreferencesKey("night_limit_pct")
        val K_DAY_LIMIT = intPreferencesKey("day_limit_pct")
        val K_NIGHT_START = intPreferencesKey("night_start_hour")
        val K_NIGHT_END = intPreferencesKey("night_end_hour")
        val K_CHARGER_LIMIT_ON = booleanPreferencesKey("charger_limit_on")
        val K_FAST_LIMIT = intPreferencesKey("fast_limit_pct")
        val K_SLOW_LIMIT = intPreferencesKey("slow_limit_pct")
        val K_FAST_W = intPreferencesKey("fast_threshold_w")
        val K_HEAT_PAUSE_ON = booleanPreferencesKey("heat_pause_on")
        val K_HEAT_PAUSE_C = intPreferencesKey("heat_pause_temp_c")
        val K_LOUD_ALERT = booleanPreferencesKey("loud_limit_alert_on")
        val K_FULLBY_ON = booleanPreferencesKey("full_by_on")
        val K_FULLBY_HOUR = intPreferencesKey("full_by_hour")
        val K_FULLBY_MIN = intPreferencesKey("full_by_minute")
        val K_FULLBY_TARGET = intPreferencesKey("full_by_target_pct")
        val K_CABLE_ALERT = booleanPreferencesKey("cable_alert_on")
        val K_WEEKLY_ON = booleanPreferencesKey("weekly_summary_on")
        val K_WEEKLY_DAY = intPreferencesKey("weekly_summary_day")
        val K_WEEKLY_HOUR = intPreferencesKey("weekly_summary_hour")
        val K_TRAVEL = booleanPreferencesKey("travel_profile_on")
        val K_WIFI_LIMIT = booleanPreferencesKey("wifi_limit_on")
        val K_HOME_SSID = stringPreferencesKey("home_ssid")
        val K_WORK_SSID = stringPreferencesKey("work_ssid")
        val K_HOME_LIMIT = intPreferencesKey("home_limit_pct")
        val K_WORK_LIMIT = intPreferencesKey("work_limit_pct")
        val K_GAME = booleanPreferencesKey("game_mode_on")
        val K_CINEMA = booleanPreferencesKey("cinema_mode_on")
        val K_CINEMA_LIMIT = intPreferencesKey("cinema_limit_pct")
        val K_SLOW_NIGHT = booleanPreferencesKey("slow_night_on")
        val K_CALIB = booleanPreferencesKey("calibration_reminder_on")
        val K_SMART_LOW = booleanPreferencesKey("smart_low_alert_on")
        val K_COMMUNITY = booleanPreferencesKey("community_on")
        val K_GOAL_PCT = intPreferencesKey("health_goal_pct")
        val K_GOAL_DATE = longPreferencesKey("health_goal_date")

        val S_UNPLUG_TIME = longPreferencesKey("s_unplug_time")
        val S_UNPLUG_LEVEL = intPreferencesKey("s_unplug_level")
        val S_SCREEN_ON = longPreferencesKey("s_screen_on_sec")
        val S_SCREEN_OFF = longPreferencesKey("s_screen_off_sec")
        val S_LAST_TICK = longPreferencesKey("s_last_tick")
        val S_LAST_LEVEL = intPreferencesKey("s_last_level")
        val S_CHARGING = booleanPreferencesKey("s_charging")
        val S_CHARGE_START = longPreferencesKey("s_charge_start")
        val S_CHARGE_LEVEL = intPreferencesKey("s_charge_level")
        val S_CHARGE_W = doublePreferencesKey("s_charge_max_w")
        val S_CHARGE_TEMP = doublePreferencesKey("s_charge_max_temp")
        val S_CHARGE_COUNTER = intPreferencesKey("s_charge_counter_start")
        val S_FULL_REC = booleanPreferencesKey("s_full_recorded")
        val S_FULL_PEAK = intPreferencesKey("s_full_counter_peak")
        val S_AT100_START = longPreferencesKey("s_at100_start")
        val S_AT100_DAYS = stringPreferencesKey("s_at100_days")
        val S_NIGHT_START = longPreferencesKey("s_night_start")
        val S_NIGHT_LEVEL = intPreferencesKey("s_night_level")
        val S_DRAIN_START = longPreferencesKey("s_drain_start")
        val S_DRAIN_LEVEL = intPreferencesKey("s_drain_level")
        val S_DRAIN_RESULT = doublePreferencesKey("s_drain_result")
        val S_DRAIN_MIN = longPreferencesKey("s_drain_minutes")
        val S_ALERT_LEVEL = intPreferencesKey("s_alert_level")
        val S_ALERT_TEMP = booleanPreferencesKey("s_alert_temp")
        val S_MORNING = stringPreferencesKey("s_morning_pending")
        val S_MORNING_END = longPreferencesKey("s_morning_night_end")
        val S_DRAIN_ALERT_EPISODE = longPreferencesKey("s_drain_alert_episode")
        val S_DRAIN_ALERT_AT = longPreferencesKey("s_drain_alert_at")
        val S_LAST_NOTIFIED_UPDATE = intPreferencesKey("s_last_notified_update")
        val S_LAST_UPDATE_CHECK_AT = longPreferencesKey("s_last_update_check_at")
        val S_LAST_UPDATE_CHECK_RESULT = stringPreferencesKey("s_last_update_check_result")
        val S_HEAT_FIRED = booleanPreferencesKey("s_heat_alert_fired")
        val S_NEW_APP_ALERTED = stringPreferencesKey("s_new_app_alerted")
        val S_NEW_APP_CHECK = longPreferencesKey("s_new_app_check_at")
        val S_HEAT_PAUSED = booleanPreferencesKey("s_heat_paused")
        val S_HEAT_PAUSE_ALERTED = booleanPreferencesKey("s_heat_pause_alerted")
        val S_PLUG_EVENTS = stringPreferencesKey("s_plug_events")
        val S_CABLE_ALERT_AT = longPreferencesKey("s_cable_alert_at")
        val S_WEEKLY_LAST = longPreferencesKey("s_weekly_summary_last")
        val S_LIMIT_HISTORY = stringPreferencesKey("s_limit_history")
        val S_LIMIT_SAVED = doublePreferencesKey("s_limit_saved_cycles")
        val S_LIMIT_SAVED_COUNTED = booleanPreferencesKey("s_limit_saved_counted")
        val S_TEMP_BY_DAY = stringPreferencesKey("s_temp_by_day")
        val S_NET_STATS = stringPreferencesKey("s_net_stats")
        val S_LAST_CALIB = longPreferencesKey("s_last_calibration_at")
        val S_CALIB_ALERTED = longPreferencesKey("s_calibration_alerted_at")
        val S_SMART_LOW_AT = longPreferencesKey("s_smart_low_fired_at")
        val S_HEALTH_DROP_AT = longPreferencesKey("s_health_drop_alerted_at")
        val S_CHARGER_DEG_AT = longPreferencesKey("s_charger_degraded_alerted_at")
        val S_DIRTY_PORT_AT = longPreferencesKey("s_dirty_port_alerted_at")
        val S_COMMUNITY_AT = longPreferencesKey("s_community_last_at")
        val S_VERSION_HISTORY = stringPreferencesKey("s_version_history")
    }
}
