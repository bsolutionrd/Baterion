package com.baterion.app

import com.baterion.app.domain.ChargeSessionInfo
import com.baterion.app.domain.DrainTestState
import com.baterion.app.domain.Features260Extra
import com.baterion.app.domain.MonthHealth
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests JVM de la pieza D de 2.6.0 (funciones 11-20, lógica pura). */
class Features260ExtraTest {

    private fun ms(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
        }.timeInMillis

    private fun month(year: Int, month: Int, firm: Double?, firmCount: Int = 2) =
        MonthHealth(
            year = year, month = month,
            firmPercent = firm, firmCount = if (firm == null) 0 else firmCount,
            estimatedPercent = null, estimatedCount = 0
        )

    // ---- 11. Tendencia de salud por mes ----

    @Test
    fun healthTrendWithoutEnoughMonthsIsHonestNull() {
        val trend = Features260Extra.healthTrend(
            listOf(month(2026, 1, 96.0), month(2026, 2, 95.0)),
            now = ms(2026, 3, 1)
        )
        assertEquals(
            Features260Extra.TrendConfidence.SIN_DATOS, trend.confidence
        )
        assertNull(trend.slopePerMonth)
        assertNull(trend.eta80At)
        assertEquals(2, trend.monthsUsed)
    }

    @Test
    fun healthTrendIgnoresEstimatedOnlyMonths() {
        val estimatedOnly = MonthHealth(
            year = 2026, month = 3, firmPercent = null, firmCount = 0,
            estimatedPercent = 90.0, estimatedCount = 5
        )
        val trend = Features260Extra.healthTrend(
            listOf(month(2026, 1, 96.0), month(2026, 2, 95.0), estimatedOnly),
            now = ms(2026, 4, 1)
        )
        assertEquals(
            Features260Extra.TrendConfidence.SIN_DATOS, trend.confidence
        )
        assertEquals(2, trend.monthsUsed)
    }

    @Test
    fun healthTrendRegressionAndEta80() {
        // Baja 0,5 puntos/mes desde 96% en ene 2025: el 80% cae a los
        // 32 meses, hacia sep 2027.
        val months = (0..5).map { i ->
            month(2025, 1 + i, 96.0 - 0.5 * i)
        }
        val trend = Features260Extra.healthTrend(months, now = ms(2025, 6, 15))
        assertEquals(6, trend.monthsUsed)
        assertEquals(12, trend.firmReadings)
        assertEquals(-0.5, trend.slopePerMonth!!, 0.001)
        assertEquals(1.0, trend.rSquared!!, 0.001)
        assertEquals(
            Features260Extra.TrendConfidence.ALTA, trend.confidence
        )
        assertFalse(trend.alreadyBelow80)
        val eta = trend.eta80At!!
        val cal = Calendar.getInstance().apply { timeInMillis = eta }
        assertEquals(2027, cal.get(Calendar.YEAR))
        assertTrue(cal.get(Calendar.MONTH) + 1 in 8..10)
        // Sin ruido, el intervalo se cierra sobre la misma fecha.
        assertEquals(eta, trend.eta80EarliestAt)
        assertEquals(eta, trend.eta80LatestAt)
        assertTrue(Features260Extra.healthTrendText(trend).contains("80%"))
    }

    @Test
    fun healthTrendNoisyDataWidensIntervalAndLowersConfidence() {
        val months = listOf(
            month(2025, 1, 96.0), month(2025, 2, 94.0),
            month(2025, 3, 95.5), month(2025, 4, 93.0)
        )
        val trend = Features260Extra.healthTrend(months, now = ms(2025, 5, 1))
        assertTrue(trend.slopePerMonth!! < 0.0)
        assertTrue(trend.residualStdDev!! > 0.0)
        assertTrue(
            trend.confidence != Features260Extra.TrendConfidence.ALTA
        )
        val eta = trend.eta80At
        if (eta != null) {
            assertTrue(trend.eta80EarliestAt!! <= eta)
            val latest = trend.eta80LatestAt
            assertTrue(latest == null || latest >= eta)
        }
    }

    @Test
    fun healthTrendFlatDoesNotInventDate() {
        val months = (0..5).map { month(2025, 1 + it, 96.0) }
        val trend = Features260Extra.healthTrend(months, now = ms(2025, 7, 1))
        assertEquals(0.0, trend.slopePerMonth!!, 0.001)
        assertNull(trend.eta80At)
        assertTrue(trend.reason.contains("no baja"))
    }

    @Test
    fun healthTrendAlreadyBelow80() {
        val months = listOf(
            month(2025, 1, 84.0), month(2025, 2, 82.0),
            month(2025, 3, 81.0), month(2025, 4, 79.5)
        )
        val now = ms(2025, 5, 1)
        val trend = Features260Extra.healthTrend(months, now = now)
        assertTrue(trend.alreadyBelow80)
        assertEquals(now, trend.eta80At)
    }

    @Test
    fun healthTrendFromPointsReusesMonthlyHealth() {
        val points = listOf(
            Triple(ms(2025, 1, 10), 96.0, true),
            Triple(ms(2025, 2, 10), 95.0, true),
            Triple(ms(2025, 3, 10), 94.0, true),
            // Estimada que no debe entrar en la regresión.
            Triple(ms(2025, 3, 20), 80.0, false)
        )
        val trend = Features260Extra.healthTrendFromPoints(
            points, now = ms(2025, 4, 1)
        )
        assertEquals(3, trend.monthsUsed)
        assertEquals(-1.0, trend.slopePerMonth!!, 0.001)
    }

    // ---- 12. Señales de batería dañada ----

    @Test
    fun batterySignalsGoodIsNoWarningButHonestAboutSwelling() {
        val a = Features260Extra.batterySignals(
            healthCode = Features260Extra.HEALTH_GOOD,
            tempC = 31.0, voltageV = 4.1, levelPct = 80
        )
        assertEquals(
            Features260Extra.BatteryWarningLevel.SIN_SENALES, a.level
        )
        assertTrue(a.signals.isEmpty())
        assertTrue(a.dataAvailable)
        // Nunca afirma que no está hinchada: no puede verlo.
        assertTrue(a.advice.contains("hinchada"))
    }

    @Test
    fun batterySignalsSystemFailuresGoToService() {
        for (code in listOf(
            Features260Extra.HEALTH_DEAD,
            Features260Extra.HEALTH_OVER_VOLTAGE,
            Features260Extra.HEALTH_UNSPECIFIED_FAILURE,
            Features260Extra.HEALTH_OVERHEAT
        )) {
            val a = Features260Extra.batterySignals(code, 35.0, 4.0)
            assertEquals(
                Features260Extra.BatteryWarningLevel.SERVICIO_TECNICO, a.level
            )
            assertTrue(a.advice.contains("servicio técnico"))
            assertTrue(a.advice.contains("no es un diagnóstico"))
        }
        val absent = Features260Extra.batterySignals(
            Features260Extra.HEALTH_GOOD, 30.0, 4.0, present = false
        )
        assertEquals(
            Features260Extra.BatteryWarningLevel.SERVICIO_TECNICO,
            absent.level
        )
    }

    @Test
    fun batterySignalsHeatVoltageAndWearWatch() {
        val hot = Features260Extra.batterySignals(
            Features260Extra.HEALTH_GOOD, 46.0, 4.2
        )
        assertEquals(
            Features260Extra.BatteryWarningLevel.VIGILAR, hot.level
        )
        val veryHot = Features260Extra.batterySignals(
            Features260Extra.HEALTH_GOOD, 52.0, 4.2
        )
        assertEquals(
            Features260Extra.BatteryWarningLevel.SERVICIO_TECNICO,
            veryHot.level
        )
        val overVoltage = Features260Extra.batterySignals(
            Features260Extra.HEALTH_GOOD, 30.0, 4.7
        )
        assertEquals(
            Features260Extra.BatteryWarningLevel.SERVICIO_TECNICO,
            overVoltage.level
        )
        val worn = Features260Extra.batterySignals(
            Features260Extra.HEALTH_GOOD, 30.0, 4.0, healthPercent = 70.0
        )
        assertEquals(
            Features260Extra.BatteryWarningLevel.VIGILAR, worn.level
        )
        assertTrue(worn.signals.any { it.contains("desgastada") })
    }

    @Test
    fun batterySignalsNoDataIsNotGoodNews() {
        val a = Features260Extra.batterySignals(
            Features260Extra.HEALTH_UNKNOWN, 0.0, 0.0
        )
        assertFalse(a.dataAvailable)
        assertEquals(
            Features260Extra.BatteryWarningLevel.VIGILAR, a.level
        )
        assertEquals(
            Features260Extra.HEALTH_OVERHEAT,
            Features260Extra.healthCodeFromLabel("Sobrecalentada")
        )
        assertEquals(
            Features260Extra.HEALTH_UNKNOWN,
            Features260Extra.healthCodeFromLabel("Desconocida")
        )
    }

    // ---- 13. Modo bolsillo mejorado ----

    @Test
    fun pocketDecisionThresholdsAndCooldown() {
        val t0 = 1_000_000L
        fun decide(
            now: Long, lastFired: Long = 0L, canTurnOff: Boolean = false,
            screenOn: Boolean = true, near: Boolean = true
        ) = Features260Extra.pocketDecision(
            enabled = true, screenOn = screenOn, proximityNear = near,
            nearSince = t0, now = now, lastFiredAt = lastFired,
            canTurnOff = canTurnOff
        )
        assertEquals(
            Features260Extra.PocketAction.NADA,
            decide(t0 + 30_000L).action
        )
        assertEquals(
            Features260Extra.PocketAction.AVISAR,
            decide(t0 + 61_000L).action
        )
        // Sin mecanismo real de apagado nunca pide apagar, ni a los 10 min.
        assertEquals(
            Features260Extra.PocketAction.AVISAR,
            decide(t0 + 600_000L).action
        )
        assertEquals(
            Features260Extra.PocketAction.APAGAR_PANTALLA,
            decide(t0 + 200_000L, canTurnOff = true).action
        )
        // Enfriamiento de 30 min tras avisar.
        assertEquals(
            Features260Extra.PocketAction.NADA,
            decide(t0 + 600_000L, lastFired = t0 + 61_000L).action
        )
        assertEquals(
            Features260Extra.PocketAction.NADA,
            decide(t0 + 600_000L, screenOn = false).action
        )
        assertEquals(
            Features260Extra.PocketAction.NADA,
            decide(t0 + 600_000L, near = false).action
        )
    }

    @Test
    fun pocketIsNearBinaryAndDistanceSensors() {
        assertTrue(Features260Extra.pocketIsNear(0f, 5f))
        assertFalse(Features260Extra.pocketIsNear(5f, 5f))
        assertTrue(Features260Extra.pocketIsNear(2f, 10f))
        assertFalse(Features260Extra.pocketIsNear(7f, 10f))
        assertFalse(Features260Extra.pocketIsNear(0f, 0f))
    }

    // ---- 14. Carga inalámbrica Qi ----

    @Test
    fun plugTypeFromPluggedCode() {
        assertEquals(
            Features260Extra.PlugType.SIN_ENCHUFE,
            Features260Extra.plugType(0)
        )
        assertEquals(
            Features260Extra.PlugType.PARED, Features260Extra.plugType(1)
        )
        assertEquals(
            Features260Extra.PlugType.USB, Features260Extra.plugType(2)
        )
        assertEquals(
            Features260Extra.PlugType.INALAMBRICO,
            Features260Extra.plugType(4)
        )
        assertTrue(Features260Extra.isWirelessCharging(4))
        assertFalse(Features260Extra.isWirelessCharging(1))
    }

    @Test
    fun wirelessDecisionLimitAndHeat() {
        val cable = Features260Extra.wirelessDecision(
            pluggedCode = 1, levelPct = 50, tempC = 44.0, enabled = true
        )
        assertFalse(cable.isWireless)
        assertNull(cable.suggestedLimitPct)
        assertFalse(cable.heatAlert)

        val qi = Features260Extra.wirelessDecision(
            pluggedCode = 4, levelPct = 50, tempC = 34.0, enabled = true
        )
        assertTrue(qi.isWireless)
        assertEquals(85, qi.suggestedLimitPct)
        assertFalse(qi.heatAlert)

        val qiConfigured = Features260Extra.wirelessDecision(
            pluggedCode = 4, levelPct = 50, tempC = 34.0, enabled = true,
            configuredLimitPct = 80
        )
        assertEquals(80, qiConfigured.suggestedLimitPct)

        // El aviso Qi salta a 40 °C, antes que el del cable.
        val qiHot = Features260Extra.wirelessDecision(
            pluggedCode = 4, levelPct = 50, tempC = 41.0, enabled = true
        )
        assertTrue(qiHot.heatAlert)
        assertFalse(qiHot.removeFromBaseSuggested)
        val qiHotAgain = Features260Extra.wirelessDecision(
            pluggedCode = 4, levelPct = 55, tempC = 41.0, enabled = true,
            alreadyFired = true
        )
        assertFalse(qiHotAgain.heatAlert)

        val qiVeryHot = Features260Extra.wirelessDecision(
            pluggedCode = 4, levelPct = 50, tempC = 46.0, enabled = false
        )
        assertTrue(qiVeryHot.removeFromBaseSuggested)
        assertNull(qiVeryHot.suggestedLimitPct)
        assertTrue(qiVeryHot.reason.contains("no puede apagar la base"))
    }

    // ---- 15. Estadísticas por cargador ----

    @Test
    fun chargerStatsGroupsByRoundedWattsAndType() {
        fun sample(
            start: Long, from: Int, to: Int, minutes: Long,
            watts: Double, temp: Double,
            type: Features260Extra.PlugType
        ) = Features260Extra.ChargerSessionSample(
            start = start, end = start + minutes * 60_000L,
            fromLevel = from, toLevel = to,
            maxWatts = watts, maxTempC = temp, plugType = type
        )
        val stats = Features260Extra.chargerStatsTyped(
            listOf(
                // Pared ~25 W: 24,6 y 26,1 caen en la misma firma.
                sample(1000, 20, 80, 60, 24.6, 38.0,
                    Features260Extra.PlugType.PARED),
                sample(2000, 30, 90, 60, 26.1, 40.0,
                    Features260Extra.PlugType.PARED),
                // Qi ~15 W.
                sample(3000, 40, 70, 60, 14.8, 41.0,
                    Features260Extra.PlugType.INALAMBRICO),
                // Inválida: demasiado corta, no cuenta.
                sample(4000, 50, 55, 5, 25.0, 35.0,
                    Features260Extra.PlugType.PARED)
            )
        )
        assertEquals(2, stats.size)
        val wall = stats.first()
        assertEquals("PARED-25W", wall.signature)
        assertEquals(2, wall.sessions)
        assertEquals(60.0, wall.avgRatePerHour!!, 0.001)
        assertEquals(39.0, wall.avgMaxTempC!!, 0.001)
        assertEquals(40.0, wall.maxTempC!!, 0.001)
        assertEquals(120, wall.totalPointsGained)
        val qi = stats[1]
        assertEquals("INALAMBRICO-15W", qi.signature)
        assertEquals(30.0, qi.avgRatePerHour!!, 0.001)
        assertTrue(qi.label.contains("Inalámbrico"))
    }

    @Test
    fun chargerStatsFromStoredSessionsSaysTypeUnknown() {
        val stats = Features260Extra.chargerStats(
            listOf(
                ChargeSessionInfo(
                    start = 0L, end = 60 * 60_000L,
                    fromLevel = 20, toLevel = 80,
                    maxWatts = 24.0, maxTempC = 37.0, estCapacityMah = null
                )
            )
        )
        assertEquals(1, stats.size)
        assertEquals(
            Features260Extra.PlugType.DESCONOCIDO, stats[0].plugType
        )
        assertTrue(stats[0].label.contains("tipo no registrado"))
        assertEquals(5, Features260Extra.wattsBucket(2.0))
        assertEquals(15, Features260Extra.wattsBucket(13.0))
    }

    // ---- 16. Ahorro por app ----

    @Test
    fun standbyBucketCommandsAndParsing() {
        assertEquals(
            "am set-standby-bucket com.ejemplo.app restricted",
            Features260Extra.standbyBucketCommand(
                "com.ejemplo.app",
                Features260Extra.StandbyBucket.RESTRICTED
            )
        )
        assertEquals(
            "am get-standby-bucket com.ejemplo.app",
            Features260Extra.standbyBucketQueryCommand("com.ejemplo.app")
        )
        // Nunca se interpola texto libre en la shell.
        assertNull(
            Features260Extra.standbyBucketCommand(
                "com.ejemplo.app; rm -rf /",
                Features260Extra.StandbyBucket.RESTRICTED
            )
        )
        assertNull(Features260Extra.standbyBucketQueryCommand("sinpuntos"))
        assertTrue(Features260Extra.isValidPackageName("com.ejemplo.app2"))
        assertFalse(Features260Extra.isValidPackageName("com.ejemplo-app"))

        assertEquals(
            Features260Extra.StandbyBucket.RESTRICTED,
            Features260Extra.parseStandbyBucket("restricted")
        )
        assertEquals(
            Features260Extra.StandbyBucket.RESTRICTED,
            Features260Extra.parseStandbyBucket("45")
        )
        assertEquals(
            Features260Extra.StandbyBucket.ACTIVE,
            Features260Extra.parseStandbyBucket("10\n")
        )
        assertNull(Features260Extra.parseStandbyBucket("ERROR:no permitido"))
        assertNull(Features260Extra.parseStandbyBucket(""))
        assertNull(Features260Extra.parseStandbyBucket("cualquier cosa"))
    }

    @Test
    fun appSavingPlanGuidesAndSoftensCriticalApps() {
        val plan = Features260Extra.appSavingPlan(
            "com.ejemplo.juego", "Juego"
        )
        assertEquals(
            Features260Extra.StandbyBucket.RESTRICTED, plan.effectiveBucket
        )
        assertEquals(4, plan.steps.size)
        assertEquals(
            "am set-standby-bucket com.ejemplo.juego restricted",
            plan.steps[1].command
        )
        assertEquals(
            "am set-standby-bucket com.ejemplo.juego active",
            plan.steps[3].command
        )
        assertTrue(plan.warning.contains("notificaciones"))

        val critical = Features260Extra.appSavingPlan(
            "com.ejemplo.chat", "Chat", isCriticalApp = true
        )
        assertEquals(
            Features260Extra.StandbyBucket.RARE, critical.effectiveBucket
        )
        val system = Features260Extra.appSavingPlan(
            "com.samsung.algo", "Algo", isSystemApp = true
        )
        assertEquals(
            Features260Extra.StandbyBucket.RARE, system.effectiveBucket
        )
        val invalid = Features260Extra.appSavingPlan("mal paquete", "Mal")
        assertNull(invalid.steps[1].command)
    }

    // ---- 17. Notificación persistente configurable ----

    @Test
    fun persistentNotificationTextByFlags() {
        val input = Features260Extra.PersistentNotifInput(
            levelPct = 82, charging = true, pluggedIn = true,
            limitPct = 85, currentHz = 119.6, tempC = 36.54
        )
        val full = Features260Extra.persistentNotificationText(
            Features260Extra.PersistentNotifConfig(
                showLevel = true, showLimit = true,
                showHz = true, showTemp = true
            ),
            input
        )
        assertEquals("Cargando · 82%", full.title)
        assertEquals("Límite 85% · 120 Hz · 36,5 °C", full.text)

        val minimal = Features260Extra.persistentNotificationText(
            Features260Extra.PersistentNotifConfig(
                showLevel = false, showLimit = false,
                showHz = false, showTemp = false
            ),
            input.copy(charging = false, pluggedIn = false)
        )
        assertEquals("Baterion", minimal.title)
        assertEquals("Monitor de batería activo", minimal.text)

        // Sin límite se dice; Hz/temperatura sin dato se omiten.
        val noLimit = Features260Extra.persistentNotificationText(
            Features260Extra.PersistentNotifConfig(
                showLevel = true, showLimit = true,
                showHz = true, showTemp = true
            ),
            Features260Extra.PersistentNotifInput(
                levelPct = 40, charging = false, pluggedIn = false
            )
        )
        assertEquals("Con batería · 40%", noLimit.title)
        assertEquals("Sin límite", noLimit.text)
    }

    // ---- 18. Historial de límites aplicados ----

    @Test
    fun limitHistoryEncodeDecodeRoundTrip() {
        val entries = listOf(
            Features260Extra.LimitHistoryEntry(
                ms(2026, 1, 10, 23), 80,
                Features260Extra.LimitSource.HORARIO
            ),
            Features260Extra.LimitHistoryEntry(
                ms(2026, 1, 11, 8), 90,
                Features260Extra.LimitSource.MANUAL
            )
        )
        val encoded = Features260Extra.encodeLimitHistory(entries)
        assertEquals(entries, Features260Extra.decodeLimitHistory(encoded))
        // Basura tolerada sin tumbar el historial.
        val dirty = "$encoded;basura;123:999:M;:80:H"
        assertEquals(entries, Features260Extra.decodeLimitHistory(dirty))
        assertTrue(Features260Extra.decodeLimitHistory("").isEmpty())
    }

    @Test
    fun limitHistoryAppendDedupesMonitorTicksAndCaps() {
        val t0 = ms(2026, 1, 10, 23)
        var encoded = Features260Extra.appendLimitHistory(
            "",
            Features260Extra.LimitHistoryEntry(
                t0, 80, Features260Extra.LimitSource.HORARIO
            )
        )
        // El tick del minuto siguiente con lo mismo no duplica.
        encoded = Features260Extra.appendLimitHistory(
            encoded,
            Features260Extra.LimitHistoryEntry(
                t0 + 30_000L, 80, Features260Extra.LimitSource.HORARIO
            )
        )
        assertEquals(1, Features260Extra.decodeLimitHistory(encoded).size)
        // Otro límite sí entra.
        encoded = Features260Extra.appendLimitHistory(
            encoded,
            Features260Extra.LimitHistoryEntry(
                t0 + 40_000L, 85, Features260Extra.LimitSource.CARGADOR
            )
        )
        assertEquals(2, Features260Extra.decodeLimitHistory(encoded).size)

        val many = (0 until 250).map {
            Features260Extra.LimitHistoryEntry(
                t0 + it * 3600_000L, 80,
                Features260Extra.LimitSource.MANUAL
            )
        }
        assertEquals(
            200,
            Features260Extra.decodeLimitHistory(
                Features260Extra.encodeLimitHistory(many)
            ).size
        )
    }

    @Test
    fun limitHistoryByNightGroupsAfterMidnight() {
        val entries = listOf(
            Features260Extra.LimitHistoryEntry(
                ms(2026, 1, 10, 23), 80,
                Features260Extra.LimitSource.HORARIO
            ),
            Features260Extra.LimitHistoryEntry(
                ms(2026, 1, 11, 2), 80,
                Features260Extra.LimitSource.HORARIO
            ),
            Features260Extra.LimitHistoryEntry(
                ms(2026, 1, 11, 23), 85,
                Features260Extra.LimitSource.INALAMBRICO
            )
        )
        val nights = Features260Extra.limitHistoryByNight(entries)
        assertEquals(2, nights.size)
        // Orden: noche más reciente primero.
        assertEquals(85, nights[0].lastLimitPct)
        assertEquals(2, nights[1].entries)
        assertEquals(80, nights[1].minLimitPct)
        assertEquals(
            setOf(Features260Extra.LimitSource.HORARIO), nights[1].sources
        )
        val text = Features260Extra.limitNightSummaryText(nights[1])
        assertTrue(text.contains("límite 80%"))
        assertTrue(text.contains("2 aplicaciones"))
    }

    // ---- 19. Autonomía antes/después ----

    @Test
    fun autonomyComparisonVerdicts() {
        fun measurement(label: String, rate: Double?) =
            Features260Extra.AutonomyMeasurement(
                label = label, measuredAt = ms(2026, 1, 10),
                drainPerHour = rate, durationMin = 480,
                fromLevel = 90, toLevel = 50
            )
        val mejora = Features260Extra.compareAutonomy(
            measurement("Antes", 2.0), measurement("Después", 1.5)
        )
        assertEquals(
            Features260Extra.AutonomyVerdict.MEJORA, mejora.verdict
        )
        assertEquals(-0.5, mejora.deltaPerHour!!, 0.001)
        assertEquals(-25.0, mejora.deltaPercent!!, 0.001)
        assertTrue(mejora.reportText.contains("mejora clara"))
        assertTrue(mejora.reportText.contains("no prueban la causa"))

        val empeora = Features260Extra.compareAutonomy(
            measurement("Antes", 1.5), measurement("Después", 2.0)
        )
        assertEquals(
            Features260Extra.AutonomyVerdict.EMPEORA, empeora.verdict
        )

        val ruido = Features260Extra.compareAutonomy(
            measurement("Antes", 2.0), measurement("Después", 1.95)
        )
        assertEquals(
            Features260Extra.AutonomyVerdict.SIN_CAMBIO_CLARO,
            ruido.verdict
        )

        val sinDatos = Features260Extra.compareAutonomy(
            measurement("Antes", null).copy(fromLevel = null, toLevel = null),
            measurement("Después", 1.5)
        )
        assertEquals(
            Features260Extra.AutonomyVerdict.SIN_DATOS, sinDatos.verdict
        )
        assertNull(sinDatos.deltaPerHour)
    }

    @Test
    fun autonomyDerivesRateAndWarnsAboutComparability() {
        val before = Features260Extra.AutonomyMeasurement(
            label = "Antes", measuredAt = ms(2026, 1, 10),
            durationMin = 60, fromLevel = 100, toLevel = 96
        )
        assertEquals(4.0, before.ratePerHour!!, 0.001)
        val after = Features260Extra.AutonomyMeasurement(
            label = "Después", measuredAt = ms(2026, 1, 12),
            drainPerHour = 1.0, durationMin = 600,
            fromLevel = 60, toLevel = 50
        )
        val comparison = Features260Extra.compareAutonomy(before, after)
        assertTrue(comparison.warnings.any { it.contains("2 horas") })
        assertTrue(comparison.warnings.any { it.contains("duraciones") })
        assertTrue(comparison.warnings.any { it.contains("niveles") })
        assertTrue(comparison.reportText.contains("Aviso:"))

        val fromTest = Features260Extra.autonomyFromDrainTest(
            "Prueba",
            DrainTestState(
                running = false, startLevel = 90,
                resultPerHour = 1.2, resultMinutes = 300
            ),
            measuredAt = ms(2026, 1, 10)
        )
        assertNotNull(fromTest)
        assertEquals(1.2, fromTest!!.ratePerHour!!, 0.001)
        assertNull(
            Features260Extra.autonomyFromDrainTest(
                "Prueba", DrainTestState(), measuredAt = 0L
            )
        )
    }

    // ---- 20. Accesos bloqueo/AOD ----

    @Test
    fun lockAodAccessIsHonestAboutPlatformLimits() {
        val access = Features260Extra.lockAodAccess(
            sdkInt = 35, aodSettingsAvailable = true
        )
        assertEquals(7, access.options.size)
        val byRoute = access.options.associateBy { it.route }
        assertTrue(
            byRoute.getValue(Features260Extra.AccessRoute.TILE_LIMITE)
                .available
        )
        assertEquals(
            "tile:limit",
            byRoute.getValue(Features260Extra.AccessRoute.TILE_LIMITE).action
        )
        assertEquals(
            "shortcut:pass_on",
            byRoute.getValue(Features260Extra.AccessRoute.ATAJO_MODO_PASO)
                .action
        )
        assertTrue(
            byRoute.getValue(Features260Extra.AccessRoute.AJUSTES_AOD)
                .available
        )
        assertTrue(access.honestNote.contains("no permite"))
        assertTrue(access.honestNote.contains("Always On Display"))

        val noAod = Features260Extra.lockAodAccess(
            sdkInt = 35, aodSettingsAvailable = false,
            tilesRegistered = false
        )
        val noAodByRoute = noAod.options.associateBy { it.route }
        assertFalse(
            noAodByRoute.getValue(Features260Extra.AccessRoute.AJUSTES_AOD)
                .available
        )
        assertFalse(
            noAodByRoute.getValue(Features260Extra.AccessRoute.TILE_LIMITE)
                .available
        )
        // Los ajustes genéricos siempre quedan como respaldo.
        assertTrue(
            noAodByRoute.getValue(
                Features260Extra.AccessRoute.AJUSTES_PANTALLA
            ).available
        )
    }
}
