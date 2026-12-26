package com.baterion.app

import com.baterion.app.domain.Features240
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class Features240Test {

    private val dayMs = 24L * 3600_000L
    private val base = 1_700_000_000_000L

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // ---- 1. Ahorro del límite: ciclos → meses ----

    @Test
    fun limitSavingsCyclesToMonths() {
        // 15 ciclos ahorrados a 1 ciclo/día = 15 días ≈ 0,49 meses.
        val s = Features240.limitSavings(15.0, 1.0)!!
        assertEquals(15.0, s.daysExtra, 0.001)
        assertEquals(15.0 / 30.4375, s.monthsExtra, 0.001)
        // Ritmo doble: mitad de meses.
        assertEquals(s.monthsExtra / 2, Features240.limitSavings(15.0, 2.0)!!.monthsExtra, 0.001)
        // Cero ciclos ahorrados: cero meses, eso sí es un dato.
        assertEquals(0.0, Features240.limitSavings(0.0, 1.0)!!.monthsExtra, 0.001)
        // Sin ritmo de uso no se inventan meses.
        assertNull(Features240.limitSavings(15.0, null))
        assertNull(Features240.limitSavings(15.0, 0.0))
        assertNull(Features240.limitSavings(-1.0, 1.0))
    }

    // ---- 2. Cargador degradado ----

    @Test
    fun chargerDegradationAgainstOwnHistory() {
        // Antes ~25 W, últimas tres ~18 W: caída del 28%, degradado.
        val d = Features240.chargerDegradation(
            listOf(25.0, 26.0, 24.0, 25.0, 18.0, 17.0, 18.0)
        )!!
        assertEquals(25.0, d.baselineWatts, 0.001)
        assertEquals(18.0, d.recentWatts, 0.001)
        assertEquals(28.0, d.dropPercent, 0.001)
        assertTrue(d.degraded)
        assertEquals(4, d.baselineCount)
        assertEquals(3, d.recentCount)
        // Estable: sin degradación.
        val ok = Features240.chargerDegradation(
            listOf(25.0, 24.0, 26.0, 25.0, 24.0, 25.0)
        )!!
        assertFalse(ok.degraded)
        assertTrue(ok.dropPercent < 20.0)
        // Mejoró (cargador nuevo más rápido): caída negativa, no acusa.
        val better = Features240.chargerDegradation(
            listOf(15.0, 15.0, 14.0, 25.0, 26.0, 25.0)
        )!!
        assertTrue(better.dropPercent < 0.0)
        assertFalse(better.degraded)
        // Sin historial suficiente no se acusa a nadie.
        assertNull(Features240.chargerDegradation(listOf(25.0, 18.0, 17.0)))
        assertNull(Features240.chargerDegradation(emptyList()))
        // Vatios imposibles se descartan antes de contar.
        assertNull(Features240.chargerDegradation(
            listOf(25.0, 0.0, -3.0, 18.0, 17.0)
        ))
    }

    // ---- 3. Temperatura por día ----

    @Test
    fun temperatureByDayGroupsAndLabelsCause() {
        val samples = listOf(
            // Día 1: calor cargando.
            Features240.TempSample(at(2026, 12, 20, 22), 41.0, true),
            Features240.TempSample(at(2026, 12, 20, 23), 42.0, true),
            Features240.TempSample(at(2026, 12, 20, 12), 33.0, false),
            // Día 2: calor sin cargar (uso/ambiente).
            Features240.TempSample(at(2026, 12, 21, 14), 40.5, false),
            Features240.TempSample(at(2026, 12, 21, 15), 41.0, false),
            Features240.TempSample(at(2026, 12, 21, 9), 30.0, false),
            // Día 3: sin calor notable.
            Features240.TempSample(at(2026, 12, 22, 10), 34.0, true),
            Features240.TempSample(at(2026, 12, 22, 11), 35.0, false),
            // Muestra imposible: se descarta.
            Features240.TempSample(at(2026, 12, 22, 12), 200.0, false)
        )
        val days = Features240.temperatureByDay(samples)
        assertEquals(3, days.size)
        assertEquals(20, days[0].day)
        assertEquals(42.0, days[0].maxTempC, 0.001)
        assertEquals((41.0 + 42.0 + 33.0) / 3, days[0].avgTempC, 0.001)
        assertEquals(2, days[0].hotSamples)
        assertEquals(2, days[0].hotWhileCharging)
        assertEquals(Features240.TempCause.CARGA, days[0].cause)
        assertTrue(days[0].cause.label.contains("Probable"))
        assertEquals(Features240.TempCause.USO_O_AMBIENTE, days[1].cause)
        assertEquals(Features240.TempCause.SIN_CALOR, days[2].cause)
        assertEquals(2, days[2].samples)
        assertTrue(Features240.temperatureByDay(emptyList()).isEmpty())
    }

    // ---- 4. ¿Me alcanza para el día? ----

    @Test
    fun reachesUntilVerdicts() {
        // 80% a 5 %/h, 10 h: queda 30%, alcanza.
        val ok = Features240.reachesUntil(80, 5.0, 10.0)!!
        assertEquals(Features240.DayReach.ALCANZA, ok.verdict)
        assertEquals(30.0, ok.projectedLevel, 0.001)
        assertEquals(16.0, ok.hoursLeft, 0.001)
        assertEquals(6.0, ok.marginHours, 0.001)
        // 50% a 5 %/h, 10 h: llega en 0%, justo.
        val tight = Features240.reachesUntil(50, 5.0, 10.0)!!
        assertEquals(Features240.DayReach.JUSTO, tight.verdict)
        assertEquals(0.0, tight.projectedLevel, 0.001)
        // 40%: se acaba antes, proyección negativa tal cual.
        val no = Features240.reachesUntil(40, 5.0, 10.0)!!
        assertEquals(Features240.DayReach.NO_ALCANZA, no.verdict)
        assertEquals(-10.0, no.projectedLevel, 0.001)
        assertTrue(no.marginHours < 0.0)
        // Sin ritmo no hay veredicto inventado.
        assertNull(Features240.reachesUntil(80, null, 10.0))
        assertNull(Features240.reachesUntil(80, 0.0, 10.0))
        assertNull(Features240.reachesUntil(80, 5.0, 0.0))
    }

    // ---- 5. Batería baja inteligente ----

    @Test
    fun smartLowBatteryWarnsByTime() {
        // 30% a 10 %/h: 3 h, todavía no avisa.
        val calm = Features240.smartLowBattery(30, 10.0)!!
        assertEquals(3.0, calm.hoursLeft, 0.001)
        assertFalse(calm.shouldWarn)
        // 30% a 20 %/h: hora y media aunque el % parezca cómodo.
        val fast = Features240.smartLowBattery(30, 20.0)!!
        assertEquals(1.5, fast.hoursLeft, 0.001)
        assertTrue(fast.shouldWarn)
        assertTrue(fast.reasonLabel.contains("ritmo"))
        // Nivel bajo aunque el ritmo sea lento.
        val low = Features240.smartLowBattery(15, 2.0)!!
        assertEquals(7.5, low.hoursLeft, 0.001)
        assertTrue(low.shouldWarn)
        // Sin ritmo: null, manda el aviso clásico.
        assertNull(Features240.smartLowBattery(15, null))
    }

    // ---- 6. Consumo por hora del día ----

    @Test
    fun consumptionByHourOfDayFromSamples() {
        val samples = listOf(
            Features240.LevelSample(at(2026, 12, 20, 10), 90),
            Features240.LevelSample(at(2026, 12, 20, 11), 85),
            Features240.LevelSample(at(2026, 12, 20, 12), 82)
        )
        val hours = Features240.consumptionByHourOfDay(samples)
        assertEquals(24, hours.size)
        assertEquals(5.0, hours[10].ratePerHour!!, 0.001)
        assertEquals(3.0, hours[11].ratePerHour!!, 0.001)
        // Hora sin intervalos: null, no un 0 inventado.
        assertNull(hours[12].ratePerHour)
        assertNull(hours[3].ratePerHour)
    }

    @Test
    fun consumptionSplitsIntervalAcrossHoursAndSkipsCharging() {
        // 10:30→11:30 bajó 6 puntos: 6 %/h en ambas horas.
        val split = Features240.consumptionByHourOfDay(listOf(
            Features240.LevelSample(at(2026, 12, 20, 10, 30), 90),
            Features240.LevelSample(at(2026, 12, 20, 11, 30), 84)
        ))
        assertEquals(6.0, split[10].ratePerHour!!, 0.001)
        assertEquals(6.0, split[11].ratePerHour!!, 0.001)
        // Cargando, subida de nivel y hueco largo: no cuentan.
        val skipped = Features240.consumptionByHourOfDay(listOf(
            Features240.LevelSample(at(2026, 12, 20, 10), 50, charging = true),
            Features240.LevelSample(at(2026, 12, 20, 11), 70, charging = true),
            Features240.LevelSample(at(2026, 12, 20, 12), 90),
            Features240.LevelSample(at(2026, 12, 20, 18), 60)
        ))
        assertTrue(skipped.all { it.ratePerHour == null })
        assertTrue(Features240.consumptionByHourOfDay(emptyList())
            .all { it.ratePerHour == null })
    }

    // ---- 7. Ranking semanal ----

    @Test
    fun weeklyRankingDeltasOrdered() {
        val ranking = Features240.weeklyRanking(
            current = mapOf("A" to 10.0, "B" to 5.0),
            previous = mapOf("A" to 7.0, "C" to 3.0)
        )
        assertEquals(listOf("B", "A", "C"), ranking.map { it.label })
        assertEquals(5.0, ranking[0].deltaPoints, 0.001)
        assertTrue(ranking[0].isNew)
        assertEquals(3.0, ranking[1].deltaPoints, 0.001)
        assertFalse(ranking[1].isNew)
        assertEquals(-3.0, ranking[2].deltaPoints, 0.001)
        assertTrue(ranking[2].disappeared)
        assertTrue(Features240.weeklyRanking(emptyMap(), emptyMap()).isEmpty())
        // Porcentajes inválidos fuera.
        val clean = Features240.weeklyRanking(
            mapOf("A" to -2.0, " " to 5.0), mapOf("A" to 4.0)
        )
        assertEquals(1, clean.size)
        assertTrue(clean[0].disappeared)
    }

    // ---- 8. AOD ----

    @Test
    fun aodDailyCostAssumedAndMeasured() {
        // 8 h con rango típico 0,5–1,0 %/h: 4–8% al día, centro 6%.
        val assumed = Features240.aodDailyCost(8.0)!!
        assertEquals(4.0, assumed.percentPerDayLow, 0.001)
        assertEquals(8.0, assumed.percentPerDayHigh, 0.001)
        assertEquals(6.0, assumed.percentPerDay, 0.001)
        assertTrue(assumed.assumedRate)
        assertEquals(6.0 * 30.4375 / 100.0, assumed.equivalentCyclesPerMonth, 0.001)
        // Con ritmo medido manda ese, sin rango.
        val measured = Features240.aodDailyCost(8.0, 0.7)!!
        assertEquals(5.6, measured.percentPerDay, 0.001)
        assertEquals(measured.percentPerDayLow, measured.percentPerDayHigh, 0.001)
        assertFalse(measured.assumedRate)
        assertNull(Features240.aodDailyCost(0.0))
        assertNull(Features240.aodDailyCost(25.0))
        assertNull(Features240.aodDailyCost(8.0, 0.0))
    }

    // ---- 9. Datos móviles vs Wi-Fi ----

    @Test
    fun mobileVsWifiCostAssumedAndMeasured() {
        // Sin ritmos: extra típico 1,5 %/h, totales en null.
        val assumed = Features240.mobileVsWifiCost(4.0)!!
        assertEquals(6.0, assumed.extraPercentPerDay, 0.001)
        assertNull(assumed.mobilePercentPerDay)
        assertNull(assumed.wifiPercentPerDay)
        assertTrue(assumed.assumedDelta)
        // Con ritmos medidos: totales y extra de este teléfono.
        val measured = Features240.mobileVsWifiCost(4.0, 8.0, 6.0)!!
        assertEquals(32.0, measured.mobilePercentPerDay!!, 0.001)
        assertEquals(24.0, measured.wifiPercentPerDay!!, 0.001)
        assertEquals(8.0, measured.extraPercentPerDay, 0.001)
        assertFalse(measured.assumedDelta)
        // Media medición no da comparación.
        assertNull(Features240.mobileVsWifiCost(4.0, 8.0, null))
        assertNull(Features240.mobileVsWifiCost(4.0, null, 6.0))
        assertNull(Features240.mobileVsWifiCost(0.0))
    }

    // ---- 10. Brillo −20% ----

    @Test
    fun brightnessSavingEstimate() {
        // 5 h de pantalla a 10 %/h medido: 5×10×0,6×0,2 = 6 puntos/día.
        val measured = Features240.brightnessSaving(5.0, 10.0)!!
        assertEquals(6.0, measured.percentSavedPerDay, 0.001)
        assertFalse(measured.assumedRate)
        assertEquals(20.0, measured.brightnessReductionPercent, 0.001)
        // Sin ritmo: rango típico 6–10 %/h → 3,6–6,0, centro 4,8.
        val assumed = Features240.brightnessSaving(5.0)!!
        assertEquals(3.6, assumed.percentSavedPerDayLow, 0.001)
        assertEquals(6.0, assumed.percentSavedPerDayHigh, 0.001)
        assertEquals(4.8, assumed.percentSavedPerDay, 0.001)
        assertTrue(assumed.assumedRate)
        // Otra reducción escala en proporción.
        assertEquals(3.0, Features240.brightnessSaving(5.0, 10.0, 10.0)!!
            .percentSavedPerDay, 0.001)
        assertNull(Features240.brightnessSaving(0.0))
        assertNull(Features240.brightnessSaving(5.0, 10.0, 0.0))
    }

    // ---- 11. Caída rápida de salud ----

    @Test
    fun rapidHealthDropAlert() {
        // 98 → 94,9 en 20 días: caída de 3,1, alerta.
        val alert = Features240.rapidHealthDrop(listOf(
            Features240.HealthReading(base, 98.0),
            Features240.HealthReading(base + 20 * dayMs, 94.9)
        ))!!
        assertTrue(alert.alert)
        assertEquals(3.1, alert.maxDropPoints, 0.001)
        assertEquals(20.0, alert.daysBetween!!, 0.001)
        // Caída menor: sin alerta, pero con el dato.
        val calm = Features240.rapidHealthDrop(listOf(
            Features240.HealthReading(base, 98.0),
            Features240.HealthReading(base + 20 * dayMs, 96.0)
        ))!!
        assertFalse(calm.alert)
        assertEquals(2.0, calm.maxDropPoints, 0.001)
        // La misma caída repartida en 40 días no es «rápida».
        val slow = Features240.rapidHealthDrop(listOf(
            Features240.HealthReading(base, 98.0),
            Features240.HealthReading(base + 40 * dayMs, 94.0)
        ))!!
        assertFalse(slow.alert)
        assertEquals(0.0, slow.maxDropPoints, 0.001)
        assertNull(slow.fromPercent)
        // Exactamente 3 puntos en 30 días: alerta (umbral inclusivo).
        assertTrue(Features240.rapidHealthDrop(listOf(
            Features240.HealthReading(base, 98.0),
            Features240.HealthReading(base + 30 * dayMs, 95.0)
        ))!!.alert)
        // Sin lecturas suficientes: null, ni siquiera «todo bien».
        assertNull(Features240.rapidHealthDrop(emptyList()))
        assertNull(Features240.rapidHealthDrop(
            listOf(Features240.HealthReading(base, 98.0))
        ))
    }

    // ---- 12. Meta de salud ----

    @Test
    fun healthGoalOnTrackOrNot() {
        // Meta: seguir sobre 85% en ~6 meses, hoy 92%.
        val target = base + (6 * 30.4375 * dayMs).toLong()
        // Desgaste 1 punto/mes: proyecta 86%, en camino.
        val ok = Features240.healthGoal(92.0, 85.0, base, target, 1.0)!!
        assertEquals(6.0, ok.monthsAhead, 0.01)
        assertEquals(86.0, ok.projectedPercent, 0.05)
        assertTrue(ok.onTrack)
        assertEquals(1.0, ok.marginPoints, 0.05)
        assertEquals(7.0 / 6.0, ok.maxDeclinePerMonth, 0.01)
        // Desgaste 1,5/mes: proyecta 83%, no llega.
        val no = Features240.healthGoal(92.0, 85.0, base, target, 1.5)!!
        assertEquals(83.0, no.projectedPercent, 0.05)
        assertFalse(no.onTrack)
        assertTrue(no.marginPoints < 0.0)
        // Ya bajo la meta: ni con desgaste 0 se cumple.
        val below = Features240.healthGoal(84.0, 85.0, base, target, 0.0)!!
        assertFalse(below.onTrack)
        assertTrue(below.maxDeclinePerMonth < 0.0)
        // Sin ritmo no hay proyección honesta.
        assertNull(Features240.healthGoal(92.0, 85.0, base, target, null))
        assertNull(Features240.healthGoal(92.0, 85.0, base, base, 1.0))
        assertNull(Features240.healthGoal(92.0, 85.0, base, target, -1.0))
    }

    // ---- 13. Puerto sucio ----

    private fun plug(startMin: Long, durationMin: Long) = Features240.PlugEvent(
        pluggedAtMs = base + startMin * 60_000L,
        unpluggedAtMs = base + (startMin + durationMin) * 60_000L
    )

    @Test
    fun dirtyPortSuspectFromShortPlugCluster() {
        // 4 conexiones de 1 min seguidas, huecos de 2 min: sospecha.
        val suspect = Features240.dirtyPortSuspect(listOf(
            plug(0, 1), plug(3, 1), plug(6, 1), plug(9, 1)
        ))!!
        assertTrue(suspect.suspected)
        assertEquals(4, suspect.shortEvents)
        assertEquals(4, suspect.longestCluster)
        assertTrue(suspect.reasonLabel.contains("puerto"))
        // Solo 3: todavía no.
        assertFalse(Features240.dirtyPortSuspect(listOf(
            plug(0, 1), plug(3, 1), plug(6, 1)
        ))!!.suspected)
        // Desconexión larga entre medias rompe la racha: uso normal.
        val broken = Features240.dirtyPortSuspect(listOf(
            plug(0, 1), plug(3, 1), plug(90, 1), plug(93, 1)
        ))!!
        assertFalse(broken.suspected)
        assertEquals(2, broken.longestCluster)
        // Cargas normales largas: sin patrón.
        val normal = Features240.dirtyPortSuspect(listOf(
            plug(0, 120), plug(600, 90)
        ))!!
        assertFalse(normal.suspected)
        assertEquals(0, normal.shortEvents)
        // Sin eventos: null.
        assertNull(Features240.dirtyPortSuspect(emptyList()))
    }

    // ---- 14. Calibración debida ----

    @Test
    fun calibrationDueAfterThirtyDays() {
        // 31 días: toca.
        val due = Features240.calibrationDue(base, base + 31 * dayMs)!!
        assertTrue(due.due)
        assertEquals(31L, due.daysSince)
        assertEquals(base + 30 * dayMs, due.nextDueAtMs)
        // Exactamente 30: toca (>=).
        assertTrue(Features240.calibrationDue(base, base + 30 * dayMs)!!.due)
        // 10 días: todavía no.
        val fresh = Features240.calibrationDue(base, base + 10 * dayMs)!!
        assertFalse(fresh.due)
        assertEquals(10L, fresh.daysSince)
        // Nunca calibró: toca ya, sin fecha inventada.
        val never = Features240.calibrationDue(null, base)!!
        assertTrue(never.due)
        assertNull(never.daysSince)
        assertNull(never.nextDueAtMs)
        // Fecha futura imposible: null.
        assertNull(Features240.calibrationDue(base + dayMs, base))
    }
}
