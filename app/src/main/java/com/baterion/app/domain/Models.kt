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
    val healthGoalDate: Long = 0L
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
