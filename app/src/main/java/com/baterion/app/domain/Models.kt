package com.baterion.app.domain

import com.baterion.app.ui.theme.ThemeMode

/** Lectura instantánea de la batería (BatteryManager). */
data class BatterySnapshot(
    val level: Int = 0,
    val charging: Boolean = false,
    /** Enchufado a una fuente (EXTRA_PLUGGED != 0), aunque Samsung haya
     *  parado de cargar al llegar al límite o al 100%: para las sesiones
     *  manda el enchufe, no el estado de carga (2.1.6). */
    val pluggedIn: Boolean = false,
    val plugged: String = "Con batería",
    val status: String = "Descargando",
    val health: String = "Buena",
    val tempC: Double = 0.0,
    val voltageV: Double = 0.0,
    val chargeCounterMah: Int? = null,
    /** Contador de energía convertido a mAh, si el teléfono lo expone. */
    val energyCounterMah: Int? = null,
    /** Capacidad plena leída de sysfs (charge_full), si es accesible sin root. */
    val sysfsFullMah: Int? = null,
    val currentMa: Int? = null,
    val technology: String = "Li-ion",
    val present: Boolean = true
) {
    val watts: Double?
        get() = currentMa?.let { kotlin.math.abs(it) / 1000.0 * voltageV }
}

/** Ajustes y estado persistente del usuario (DataStore). */
data class Prefs(
    val themeMode: ThemeMode = ThemeMode.GRIS_FRIO,
    val capacityMah: Int = 4900,
    val settingsPercent: Int? = null,
    val monitorOn: Boolean = true,
    val hideNotification: Boolean = false,
    val chargeAlertOn: Boolean = true,
    val chargeAlertPct: Int = 80,
    val tempAlertOn: Boolean = true,
    val tempAlertC: Int = 42,
    val nightDetectOn: Boolean = true,
    val morningSummaryOn: Boolean = true,
    /** Hora (0-23) a la que llega el resumen si aún no desbloqueaste. */
    val morningSummaryHour: Int = 7,
    /** Aviso si el drenaje con pantalla apagada supera 1,5 %/h sostenido. */
    val abnormalDrainAlertOn: Boolean = true,
    val advancedOn: Boolean = false,
    /** Notificación de «actualización disponible» fuera de la app. */
    val updateNotifyOn: Boolean = true,
    val appliedTips: Set<Int> = emptySet(),
    val checklistDone: Set<String> = emptySet(),
    val drainBeforePerHour: Double? = null,
    val drainAfterPerHour: Double? = null,
    val cyclesCounted: Double = 0.0,
    val cyclesSince: Long = 0L,
    val language: String = "Idioma del teléfono",
    val setupDone: Boolean = false,
    /** Modo bolsillo: aviso si la pantalla sigue encendida tapada. */
    val pocketModeOn: Boolean = false,
    /** Aviso de calor al cargar por encima de 40 °C, una vez por carga. */
    val heatChargeAlertOn: Boolean = true,
    /** Limitar carga a tu gusto (limitador de Samsung vía Shizuku). */
    val chargeLimitOn: Boolean = false,
    val chargeLimitPct: Int = 85,
    val rechargeLevelPct: Int = 85,
    val rechargeApplyAfterMax: Boolean = true,
    /** Modo de paso (omitir batería) y su umbral. */
    val passThroughOn: Boolean = false,
    val passThroughPct: Int = 85,
    // ---- 2.3.0 ----
    /** Horario del límite: noche/día con horas configurables. */
    val limitScheduleOn: Boolean = false,
    val nightLimitPct: Int = 80,
    val dayLimitPct: Int = 90,
    val nightStartHour: Int = 22,
    val nightEndHour: Int = 7,
    /** Límite según cargador: rápida vs lenta por vatios máximos de la carga. */
    val chargerLimitOn: Boolean = false,
    val fastLimitPct: Int = 85,
    val slowLimitPct: Int = 100,
    val fastThresholdW: Int = 15,
    /** Suspender la carga si pasa del umbral de calor; reanuda al enfriar. */
    val heatPauseOn: Boolean = false,
    val heatPauseTempC: Int = 42,
    /** Aviso «desconecta ya» con sonido de alarma al llegar al límite. */
    val loudLimitAlertOn: Boolean = false,
    /** Carga completa a una hora: protege y sube al objetivo justo antes. */
    val fullByOn: Boolean = false,
    val fullByHour: Int = 7,
    val fullByMinute: Int = 0,
    val fullByTargetPct: Int = 100,
    /** Detector de cable malo: cortes/reconexiones repetidos. */
    val cableAlertOn: Boolean = true,
    /** Resumen semanal (día Calendar 1=domingo..7=sábado). */
    val weeklySummaryOn: Boolean = true,
    val weeklySummaryDay: Int = 1,
    val weeklySummaryHour: Int = 20,
    // ---- 2.4.0 ----
    val travelProfileOn: Boolean = false,
    val wifiLimitOn: Boolean = false,
    val homeSsid: String = "",
    val workSsid: String = "",
    val homeLimitPct: Int = 85,
    val workLimitPct: Int = 90,
    val gameModeOn: Boolean = false,
    val cinemaModeOn: Boolean = false,
    val cinemaLimitPct: Int = 80,
    val slowNightOn: Boolean = false,
    val calibrationReminderOn: Boolean = true,
    val smartLowAlertOn: Boolean = true,
    val communityOn: Boolean = false,
    val healthGoalPct: Int = 90,
    val healthGoalDate: Long = 0L,
    // ---- 2.5.0 Mods (todo apagado salvo el interruptor maestro) ----
    /** Interruptor maestro de Mods: apagado restaura todo a original. */
    val modsMasterOn: Boolean = true,
    // Hz
    val hzControlOn: Boolean = false,
    val hzModeCode: Int = 1,
    val hzNormalMin: Int = 10,
    val hzNormalMax: Int = 120,
    val hzSaverMin: Int = 10,
    val hzSaverMax: Int = 60,
    val hzLowMin: Int = 10,
    val hzLowMax: Int = 60,
    val hzLowBatteryPct: Int = 20,
    val hzPerAppOn: Boolean = false,
    /** Perfiles Hz por app codificados (Hz250.encodeProfiles). */
    val hzAppProfiles: String = "",
    val hzAodOn: Boolean = false,
    val hzAodHz: Int = 10,
    val hzAodIgnoreCharging: Boolean = true,
    val hzThermalOn: Boolean = false,
    val hzThermalThresholdC: Int = 42,
    val hzThermalLimitHz: Int = 60,
    val hzThermalHysteresisC: Int = 3,
    /** Monitor de Hz reales en la notificación del monitor. */
    val hzMonitorOn: Boolean = false,
    val hzHistoryOn: Boolean = false,
    // Pantalla apagada / doze
    val screenOffSaverOn: Boolean = false,
    val screenOffSyncOffOn: Boolean = false,
    val quickDozeOn: Boolean = false,
    /** Doze250.MaintenanceMode.name */
    val dozeMaintenanceMode: String = "INTERVALO",
    val dozeMaintenanceMinutes: Int = 60,
    val dozeIgnoreCharging: Boolean = true,
    // Horarios múltiples de límite + reactivar + aviso al cargar
    /** Mods250Logic.encodeSchedules */
    val limitSchedules: String = "",
    val limitReactivateOnUnplug: Boolean = false,
    val chargeStartNotifyOn: Boolean = false,
    // Extras
    val animOn: Boolean = false,
    val animAnimatorPct: Int = 100,
    val animWindowPct: Int = 100,
    val animTransitionPct: Int = 100,
    val forceResizableOn: Boolean = false,
    val extraBrightnessOn: Boolean = false,
    val netSpeedNotifOn: Boolean = false,
    /** ResolutionPreset.name guardado para reaplicar; "" = ninguno. */
    val resolutionPreset: String = "",
    // Perfiles completos + hora/app
    /** Profiles250.encodeProfiles; "" = defaults. */
    val profiles250: String = "",
    /** Profiles250.ProfileId.name manual; "" = ninguno. */
    val manualProfileId: String = "",
    val profileByTimeOn: Boolean = false,
    val profileByAppOn: Boolean = false,
    val profileWindows: String = "",
    val profileAppRules: String = "",
    // Radios (configs codificadas de Profiles250)
    val screenOffDataConfig: String = "",
    val radioSleepConfig: String = "",
    val radioSlot: Int = 0,
    // Ultra ahorro
    val ultraOn: Boolean = false,
    val ultraConfig: String = "",
    // Brillo por temperatura / aviso datos noche (codificadas)
    val brightnessTempConfig: String = "",
    val nightDataConfig: String = "",
    // Respaldo automático SAF (apagado por defecto)
    val backupOn: Boolean = false,
    val backupIntervalHours: Int = 24,
    val backupUri: String = "",
    // Estadísticas anónimas: reutiliza communityOn como opt-in.
    val statsIntervalDays: Int = 7,
    // ---- 2.6.0 ----
    /** Tutorial visto (803): solo sale solo en la primera instalación. */
    val tutorialSeenVersion: Int = 0,
    val smartAlarmOn: Boolean = false,
    val forgetPlugOn: Boolean = false,
    val forgetPlugHour: Int = 22,
    val forgetPlugPct: Int = 40,
    val airplaneNightOn: Boolean = false,
    val airplaneStartHour: Int = 23,
    val airplaneEndHour: Int = 6,
    val dndLowOn: Boolean = false,
    val dndLowPct: Int = 20,
    val unstableChargerOn: Boolean = true,
    // 2.6.0 extra (11-20)
    val swollenAlertOn: Boolean = true,
    val pocketProOn: Boolean = false,
    val wirelessLimitOn: Boolean = false,
    val wirelessLimitPct: Int = 80,
    val wirelessHeatAlertC: Int = 40,
    val notifShowLevel: Boolean = true,
    val notifShowLimit: Boolean = true,
    val notifShowHz: Boolean = false,
    val notifShowTemp: Boolean = false,
    val notifShowDrain: Boolean = false,
    val notifShowCurrent: Boolean = false,
    val notifShowVoltage: Boolean = false,
    val notifShowEta: Boolean = false,
    // ---- 2.6.1 (retirado en 2.6.6; solo para restaurar original) ----
    val statusBarBatteryOption: String = "",
    // ---- 2.6.6 ----
    val statusBarIconsHidden: String = "",
    val dndNightOn: Boolean = false,
    val dndNightStartMinute: Int = 1320,
    val dndNightEndMinute: Int = 420,
    val wakeAlertOn: Boolean = true,
    val slowChargeAlertOn: Boolean = true,
    val slowChargeThresholdW: Int = 10,
    val healthDropAlertOn: Boolean = true,
    val guidedDrainState: String = "",
    val drainBeforeMeasurement: String = "",
    val drainAfterMeasurement: String = "",
    val travel266State: String = "",
    val travel266LimitPct: Int = 100,
    // ---- 2.7.5 vigilante de apps gastonas (apagado por defecto) ----
    /** Detecta apps con mucho fondo/pantalla y las restringe con
     *  Shizuku (o avisa sin él). Estimación por tiempo de uso. */
    val appWatcherOn: Boolean = false,
    val appWatcherBgMinutes: Int = 120,
    val appWatcherScreenMinutes: Int = 240,
    /** Horas de calma tras restringir antes de reactivar sola si
     *  ya no consume (o antes si el usuario abre la app). */
    val appWatcherCalmHours: Int = 12,
    /** Paquetes que nunca se tocan, separados por comas. */
    val appWatcherWhitelist: String = "",
    /** Registro codificado (AppWatcher275.encodeLog). */
    val appWatcherLog: String = "",
    /** Última revisión del vigilante (2.8.1), 0 = nunca. */
    val appWatcherLastCheckAt: Long = 0L
)

/** Uso estimado por app. Android no expone el consumo exacto por app:
 *  todo valor aquí es una estimación basada en tiempo de uso. */
data class AppUsage(
    val packageName: String,
    val label: String,
    val fgMinutes: Long,
    val bgMinutes: Long,
    val lastUsed: Long,
    val systemApp: Boolean,
    val estPercent: Double,
    val estMah: Int,
    /** Tamaño total (app + datos + caché) si Android lo deja leer; 0 = sin dato. */
    val sizeBytes: Long = 0L
)

data class FullReading(val time: Long, val mah: Int, val percent: Double)

data class ChargeSessionInfo(
    val start: Long,
    val end: Long,
    val fromLevel: Int,
    val toLevel: Int,
    val maxWatts: Double,
    val maxTempC: Double,
    val estCapacityMah: Int?
) {
    val durationMin: Long get() = ((end - start) / 60000L).coerceAtLeast(0)
}

data class UseSessionInfo(
    val start: Long,
    val end: Long,
    val fromLevel: Int,
    val toLevel: Int,
    val screenOnMin: Long,
    val perHour: Double,
    val screenPerFullChargeMin: Long?
)

data class LevelPoint(val time: Long, val level: Int, val screenOn: Boolean, val charging: Boolean)

data class NightReport(
    val start: Long,
    val end: Long,
    val fromLevel: Int,
    val toLevel: Int,
    val perHour: Double
)

/** Sesión actual desde la última desconexión. */
data class SessionInfo(
    val unplugTime: Long,
    val unplugLevel: Int,
    val screenOnMin: Long,
    val screenOffMin: Long,
    val usedPercent: Int,
    val deepSleepPercent: Int?,
    val drainOnPerHour: Double?,
    val drainOffPerHour: Double?,
    val screenPerFullChargeMin: Long?
) {
    val totalMin: Long get() = screenOnMin + screenOffMin
}

data class HealthMethod(val name: String, val detail: String, val mah: Int?, val percent: Double?)

data class HealthInfo(
    val realPercent: Double?,
    val realMah: Int?,
    val confidence: String,
    val methods: List<HealthMethod>,
    val lastFull: FullReading?,
    val averageLast5: Double?,
    /** El cálculo crudo superó el 100% y se muestra con tope: batería como nueva
     *  o capacidad original configurada menor que la real. */
    val overCap: Boolean = false,
    /** El valor viene solo de la estimación provisional (confianza baja). */
    val provisional: Boolean = false
)

/** Resultado de combinar los métodos de salud (Calc.combineHealth). */
data class HealthCombination(
    val realMah: Int?,
    val percent: Double?,
    val rawPercent: Double?,
    val overCap: Boolean,
    val provisional: Boolean,
    val confidence: String
)

data class CarePenalty(val title: String, val detail: String, val points: Int)

data class CareScore(val score: Int, val label: String, val charges: Int, val penalties: List<CarePenalty>)

enum class DrainVerdict(val label: String) {
    EXCELENTE("Reposo excelente"),
    NORMAL("Reposo normal"),
    ALTO("Drenaje alto en reposo"),
    SEVERO("Drenaje severo en reposo"),
    SIN_DATOS("Sin medición todavía")
}

data class DrainTestState(
    val running: Boolean = false,
    val startTime: Long = 0L,
    val startLevel: Int = 0,
    val resultPerHour: Double? = null,
    val resultMinutes: Long = 0L
)

data class PhoneInfo(
    val name: String,
    val model: String,
    val androidVersion: String,
    val sdk: Int,
    val build: String,
    val cpuTempC: Double?,
    val thermalStatus: String,
    val thermalHeadroomPercent: Int?
)

/** Predicción «¿a qué hora se me acaba?» desde el ritmo real de la sesión. */
data class Prediction(
    val ratePerHour: Double,
    val hoursLeft: Double,
    val emptyAt: Long,
    val usedPercent: Int,
    val elapsedMin: Long
)

/** Estimación del modo viaje para llegar a una hora objetivo. */
data class TravelEstimate(
    val hoursAhead: Double,
    val typicalRatePerHour: Double,
    val projectedLevel: Double,
    /** Ritmo máximo (%/h) que puedes gastar para llegar justo. */
    val maxRatePerHour: Double,
    val reaches: Boolean,
    val tight: Boolean
)

/** Salud agrupada por mes: firmes (carga completa) vs estimadas/inmediatas. */
data class MonthHealth(
    val year: Int,
    val month: Int, // 1-12
    val firmPercent: Double?,
    val firmCount: Int,
    val estimatedPercent: Double?,
    val estimatedCount: Int
)

enum class ChargerVerdict {
    SIN_HISTORIAL, NO_CARGANDO, NORMAL, LENTO, CALIENTE, LENTO_Y_CALIENTE, FUERA_DE_ZONA
}

/** Detector de cargador malo comparado con las cargas anteriores del teléfono. */
data class ChargerAssessment(
    val verdict: ChargerVerdict,
    val comparableCharges: Int,
    val medianWatts: Double?,
    val medianRatePerHour: Double?,
    val medianMaxTempC: Double?,
    val currentRatePerHour: Double?
)

/** Wakelock real leído vía Shizuku (dumpsys). Nunca estimado. */
data class WakelockInfo(
    val name: String,
    val owner: String,
    val durationMs: Long?,
    val count: Int?
)
