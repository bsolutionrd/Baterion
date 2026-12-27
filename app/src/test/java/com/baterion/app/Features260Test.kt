package com.baterion.app

import com.baterion.app.domain.Features240
import com.baterion.app.domain.Features260
import com.baterion.app.domain.NightReport
import com.baterion.app.domain.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class Features260Test {

    private fun at(hour: Int, minute: Int = 0, dayOffset: Int = 0): Long =
        Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 27 + dayOffset, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // ---- 1. Presets de un toque ----

    /** Prefs con todas las capas que pisan un preset encendidas. */
    private fun messyPrefs() = Prefs(
        chargeLimitOn = false,
        chargeLimitPct = 95,
        rechargeLevelPct = 95,
        passThroughOn = true,
        limitScheduleOn = true,
        nightLimitPct = 70,
        dayLimitPct = 95,
        chargerLimitOn = true,
        fastLimitPct = 95,
        slowLimitPct = 95,
        fastThresholdW = 25,
        fullByOn = true,
        fullByHour = 9,
        travelProfileOn = true,
        wifiLimitOn = true,
        homeSsid = "Casa",
        workSsid = "Oficina",
        homeLimitPct = 70,
        workLimitPct = 70,
        cinemaModeOn = true,
        slowNightOn = true,
        limitSchedules = "LS250v1;algo",
        manualProfileId = "JUEGO",
        profileByTimeOn = true,
        profileByAppOn = true
    )

    private fun assertNoOverridingLayers(p: Prefs) {
        assertFalse(p.travelProfileOn)
        assertFalse(p.wifiLimitOn)
        assertFalse(p.cinemaModeOn)
        assertFalse(p.slowNightOn)
        assertFalse(p.passThroughOn)
        assertEquals("", p.limitSchedules)
        assertEquals("", p.manualProfileId)
        assertFalse(p.profileByTimeOn)
        assertFalse(p.profileByAppOn)
        // La configuración guardada de Wi-Fi se conserva.
        assertEquals("Casa", p.homeSsid)
        assertEquals("Oficina", p.workSsid)
    }

    @Test
    fun presetNoche85a100alas5() {
        val p = Features260.applyPreset(
            messyPrefs(), Features260.ChargePreset.NOCHE_85_5AM_100
        )
        assertTrue(p.chargeLimitOn)
        assertEquals(85, p.chargeLimitPct)
        assertEquals(85, p.rechargeLevelPct)
        assertTrue(p.limitScheduleOn)
        assertEquals(85, p.nightLimitPct)
        assertEquals(85, p.dayLimitPct)
        assertEquals(22, p.nightStartHour)
        assertEquals(5, p.nightEndHour)
        assertFalse(p.chargerLimitOn)
        assertTrue(p.fullByOn)
        assertEquals(5, p.fullByHour)
        assertEquals(0, p.fullByMinute)
        assertEquals(100, p.fullByTargetPct)
        assertNoOverridingLayers(p)
    }

    @Test
    fun presetSiempre85() {
        val p = Features260.applyPreset(
            messyPrefs(), Features260.ChargePreset.SIEMPRE_85
        )
        assertTrue(p.chargeLimitOn)
        assertEquals(85, p.chargeLimitPct)
        assertEquals(85, p.rechargeLevelPct)
        assertFalse(p.limitScheduleOn)
        assertFalse(p.chargerLimitOn)
        assertFalse(p.fullByOn)
        assertNoOverridingLayers(p)
    }

    @Test
    fun presetViaje100() {
        val p = Features260.applyPreset(
            messyPrefs(), Features260.ChargePreset.VIAJE_100
        )
        assertTrue(p.chargeLimitOn)
        assertEquals(100, p.chargeLimitPct)
        assertEquals(100, p.rechargeLevelPct)
        assertFalse(p.limitScheduleOn)
        assertFalse(p.chargerLimitOn)
        assertFalse(p.fullByOn)
        assertNoOverridingLayers(p)
    }

    @Test
    fun presetCuidado80() {
        val p = Features260.applyPreset(
            messyPrefs().copy(heatPauseOn = false, heatPauseTempC = 99),
            Features260.ChargePreset.CUIDADO_80
        )
        assertTrue(p.chargeLimitOn)
        assertEquals(80, p.chargeLimitPct)
        assertEquals(80, p.rechargeLevelPct)
        assertFalse(p.limitScheduleOn)
        assertTrue(p.chargerLimitOn)
        assertEquals(80, p.fastLimitPct)
        assertEquals(90, p.slowLimitPct)
        // El umbral de cargador rápido del usuario se conserva.
        assertEquals(25, p.fastThresholdW)
        assertFalse(p.fullByOn)
        assertTrue(p.heatPauseOn)
        assertEquals(50, p.heatPauseTempC)
        assertNoOverridingLayers(p)
    }

    @Test
    fun presetNoTocaLoAjeno() {
        val before = messyPrefs().copy(
            capacityMah = 5000, chargeAlertPct = 75, communityOn = true,
            hzControlOn = true, backupOn = true
        )
        for (preset in Features260.ChargePreset.entries) {
            val p = Features260.applyPreset(before, preset)
            assertEquals(5000, p.capacityMah)
            assertEquals(75, p.chargeAlertPct)
            assertTrue(p.communityOn)
            assertTrue(p.hzControlOn)
            assertTrue(p.backupOn)
        }
    }

    // ---- 2. Despertador inteligente ----

    @Test
    fun smartAlarmFromNextAlarm() {
        val now = at(22, 0)
        val alarm = at(6, 30, dayOffset = 1)
        val d = Features260.smartAlarmDecision(true, alarm, now)
        assertEquals(Features260.SmartAlarmReason.LISTO, d.reason)
        assertEquals(6, d.target!!.hour)
        assertEquals(30, d.target.minute)
        assertEquals(alarm, d.target.alarmAtMillis)
        assertEquals(alarm, d.target.targetAtMillis)
        // Con adelanto de 15 min, listo a las 6:15.
        val early = Features260.smartAlarmTarget(true, alarm, now, leadMinutes = 15)!!
        assertEquals(6, early.hour)
        assertEquals(15, early.minute)
    }

    @Test
    fun smartAlarmHonestNulls() {
        val now = at(22, 0)
        assertEquals(
            Features260.SmartAlarmReason.DESACTIVADO,
            Features260.smartAlarmDecision(false, at(6, 0, 1), now).reason
        )
        assertEquals(
            Features260.SmartAlarmReason.SIN_ALARMA,
            Features260.smartAlarmDecision(true, null, now).reason
        )
        assertNull(Features260.smartAlarmTarget(true, null, now))
        assertEquals(
            Features260.SmartAlarmReason.EN_PASADO,
            Features260.smartAlarmDecision(true, at(21, 0), now).reason
        )
        // A más de 18 h no es el despertador de mañana.
        assertEquals(
            Features260.SmartAlarmReason.MUY_LEJANA,
            Features260.smartAlarmDecision(true, now + 19L * 3600_000L, now).reason
        )
        // Justo dentro de las 18 h sí vale.
        assertEquals(
            Features260.SmartAlarmReason.LISTO,
            Features260.smartAlarmDecision(true, now + 18L * 3600_000L, now).reason
        )
    }

    @Test
    fun smartAlarmLeadPastNowFallsBackToAlarm() {
        val now = at(6, 20)
        val alarm = at(6, 30)
        // Adelanto de 30 min dejaría el objetivo en el pasado: se usa
        // la hora de la alarma tal cual.
        val t = Features260.smartAlarmTarget(true, alarm, now, leadMinutes = 30)!!
        assertEquals(6, t.hour)
        assertEquals(30, t.minute)
    }

    @Test
    fun applySmartAlarmKeepsTargetPct() {
        val prefs = Prefs(fullByOn = false, fullByTargetPct = 95)
        val target = Features260.SmartAlarmTarget(6, 30, at(6, 30, 1), at(6, 30, 1))
        val p = Features260.applySmartAlarmToPrefs(prefs, target)
        assertTrue(p.fullByOn)
        assertEquals(6, p.fullByHour)
        assertEquals(30, p.fullByMinute)
        assertEquals(95, p.fullByTargetPct)
    }

    // ---- 3. Aviso olvido enchufar ----

    private fun plug(
        enabled: Boolean = true,
        nowHour: Int = 22, nowMinute: Int = 15,
        configHour: Int = 22, configMinute: Int = 0,
        level: Int = 35, maxLevelPct: Int = 50,
        pluggedIn: Boolean = false, already: Boolean = false
    ) = Features260.plugReminderDecision(
        enabled, nowHour, nowMinute, configHour, configMinute,
        level, maxLevelPct, pluggedIn, already
    )

    @Test
    fun plugReminderFiresInWindow() {
        assertEquals(Features260.PlugReminderReason.AVISAR, plug())
        assertTrue(
            Features260.shouldRemindPlugIn(
                true, 22, 15, 22, 0, 35, 50,
                pluggedIn = false, alreadyRemindedToday = false
            )
        )
        // En el límite exacto de nivel también avisa.
        assertEquals(Features260.PlugReminderReason.AVISAR, plug(level = 50))
        // La ventana cruza medianoche: 23:30 + 60 min llega a 00:30.
        assertEquals(
            Features260.PlugReminderReason.AVISAR,
            plug(nowHour = 0, nowMinute = 15, configHour = 23, configMinute = 30)
        )
    }

    @Test
    fun plugReminderHonestNo() {
        assertEquals(
            Features260.PlugReminderReason.DESACTIVADO, plug(enabled = false)
        )
        assertEquals(
            Features260.PlugReminderReason.YA_ENCHUFADO, plug(pluggedIn = true)
        )
        assertEquals(
            Features260.PlugReminderReason.NIVEL_SUFICIENTE, plug(level = 80)
        )
        assertEquals(
            Features260.PlugReminderReason.YA_AVISADO_HOY, plug(already = true)
        )
        assertEquals(
            Features260.PlugReminderReason.FUERA_DE_HORA, plug(nowHour = 21)
        )
        // Pasada la ventana de 60 min ya no avisa.
        assertEquals(
            Features260.PlugReminderReason.FUERA_DE_HORA,
            plug(nowHour = 23, nowMinute = 30)
        )
        assertEquals(
            Features260.PlugReminderReason.CONFIG_INVALIDA, plug(configHour = 24)
        )
        assertTrue(Features260.plugReminderText(35).contains("35%"))
    }

    // ---- 4. Modo avión noche ----

    @Test
    fun minuteWindowCrossesMidnight() {
        val start = 23 * 60
        val end = 7 * 60
        assertTrue(Features260.isInMinuteWindow(23 * 60, start, end))
        assertTrue(Features260.isInMinuteWindow(0, start, end))
        assertTrue(Features260.isInMinuteWindow(6 * 60 + 59, start, end))
        assertFalse(Features260.isInMinuteWindow(7 * 60, start, end))
        assertFalse(Features260.isInMinuteWindow(22 * 60, start, end))
        // Ventana vacía y valores inválidos: nunca.
        assertFalse(Features260.isInMinuteWindow(60, 60, 60))
        assertFalse(Features260.isInMinuteWindow(1440, start, end))
        // Ventana normal sin cruzar.
        assertTrue(Features260.isInMinuteWindow(90, 60, 120))
        assertFalse(Features260.isInMinuteWindow(120, 60, 120))
    }

    @Test
    fun airplaneNightActions() {
        val start = 23 * 60
        val end = 7 * 60
        // Dentro y sin poner: activar.
        assertEquals(
            Features260.AirplaneNightAction.ACTIVAR,
            Features260.airplaneNightAction(true, 30, start, end, appliedByUs = false)
        )
        // Dentro y ya puesto por nosotros: nada.
        assertEquals(
            Features260.AirplaneNightAction.SIN_CAMBIO,
            Features260.airplaneNightAction(true, 30, start, end, appliedByUs = true)
        )
        // Fuera y puesto por nosotros: restaurar.
        assertEquals(
            Features260.AirplaneNightAction.RESTAURAR,
            Features260.airplaneNightAction(true, 8 * 60, start, end, appliedByUs = true)
        )
        // Desactivado con algo puesto: restaurar igual, nunca se queda.
        assertEquals(
            Features260.AirplaneNightAction.RESTAURAR,
            Features260.airplaneNightAction(false, 30, start, end, appliedByUs = true)
        )
        // Fuera y nada puesto (o puesto a mano por el usuario): no tocar.
        assertEquals(
            Features260.AirplaneNightAction.SIN_CAMBIO,
            Features260.airplaneNightAction(true, 8 * 60, start, end, appliedByUs = false)
        )
        // Ventana inválida con algo puesto: restaurar.
        assertEquals(
            Features260.AirplaneNightAction.RESTAURAR,
            Features260.airplaneNightAction(true, 30, 60, 60, appliedByUs = true)
        )
    }

    @Test
    fun airplaneSessionEncodeDecode() {
        val state = Features260.AirplaneSessionState(true, false)
        assertEquals(state, Features260.decodeAirplaneSession(
            Features260.encodeAirplaneSession(state)
        ))
        val unknown = Features260.AirplaneSessionState(true, null)
        assertEquals(unknown, Features260.decodeAirplaneSession(
            Features260.encodeAirplaneSession(unknown)
        ))
        // Texto raro o vacío: nada puesto por nosotros.
        assertFalse(Features260.decodeAirplaneSession("").appliedByUs)
        assertFalse(Features260.decodeAirplaneSession("basura").appliedByUs)
    }

    // ---- 5. No molestar por batería ----

    @Test
    fun dndActions() {
        // Nivel bajo, apagado: activar.
        assertEquals(
            Features260.DndAction.ACTIVAR,
            Features260.dndAction(true, 15, 20, appliedByUs = false, currentlyOn = false)
        )
        // Nivel bien: nada.
        assertEquals(
            Features260.DndAction.SIN_CAMBIO,
            Features260.dndAction(true, 60, 20, appliedByUs = false, currentlyOn = false)
        )
        // Ya puesto por el usuario: no tocar ni reclamar.
        assertEquals(
            Features260.DndAction.SIN_CAMBIO,
            Features260.dndAction(true, 15, 20, appliedByUs = false, currentlyOn = true)
        )
        // Puesto por nosotros y aún bajo: se queda.
        assertEquals(
            Features260.DndAction.SIN_CAMBIO,
            Features260.dndAction(true, 18, 20, appliedByUs = true, currentlyOn = true)
        )
        // Recuperado hasta umbral + histéresis (25): restaurar.
        assertEquals(
            Features260.DndAction.RESTAURAR,
            Features260.dndAction(true, 25, 20, appliedByUs = true, currentlyOn = true)
        )
        // Entre umbral e histéresis no baila.
        assertEquals(
            Features260.DndAction.SIN_CAMBIO,
            Features260.dndAction(true, 23, 20, appliedByUs = true, currentlyOn = true)
        )
        // Desactivado con algo puesto: restaurar.
        assertEquals(
            Features260.DndAction.RESTAURAR,
            Features260.dndAction(false, 15, 20, appliedByUs = true, currentlyOn = true)
        )
        // Umbral inválido con algo puesto: restaurar; sin poner, nada.
        assertEquals(
            Features260.DndAction.RESTAURAR,
            Features260.dndAction(true, 15, 0, appliedByUs = true, currentlyOn = true)
        )
        assertEquals(
            Features260.DndAction.SIN_CAMBIO,
            Features260.dndAction(true, 15, 0, appliedByUs = false, currentlyOn = false)
        )
    }

    // ---- 6. Límite por Wi-Fi ----

    private fun wifiPrefs() = Prefs(
        wifiLimitOn = true,
        homeSsid = "Casa", workSsid = "Oficina",
        homeLimitPct = 85, workLimitPct = 90
    )

    @Test
    fun wifiLimitHomeWorkUnknown() {
        val home = Features260.wifiLimitForSsid(wifiPrefs(), "Casa")
        assertEquals(Features260.WifiPlace.CASA, home.place)
        assertEquals(85, home.limitPct)
        // Sin importar mayúsculas ni comillas del sistema.
        assertEquals(85, Features260.wifiLimitPct(wifiPrefs(), "\"casa\""))
        val work = Features260.wifiLimitForSsid(wifiPrefs(), "Oficina")
        assertEquals(Features260.WifiPlace.TRABAJO, work.place)
        assertEquals(90, work.limitPct)
        // Red desconocida, sin SSID o SSID oculto: sin límite.
        assertNull(Features260.wifiLimitPct(wifiPrefs(), "Cafeteria"))
        assertNull(Features260.wifiLimitPct(wifiPrefs(), null))
        assertNull(Features260.wifiLimitPct(wifiPrefs(), "<unknown ssid>"))
        assertNull(Features260.wifiLimitPct(wifiPrefs(), "  "))
    }

    @Test
    fun wifiLimitOffAndHomeWins() {
        // Apagado: no aplica aunque el SSID sea el de casa.
        assertNull(
            Features260.wifiLimitPct(wifiPrefs().copy(wifiLimitOn = false), "Casa")
        )
        // Mismo SSID en casa y trabajo: manda casa (como en 2.4.0).
        val both = wifiPrefs().copy(workSsid = "Casa")
        assertEquals(Features260.WifiPlace.CASA,
            Features260.wifiLimitForSsid(both, "Casa").place)
        // SSID de casa sin configurar no casa con nada.
        assertNull(
            Features260.wifiLimitPct(wifiPrefs().copy(homeSsid = ""), "")
        )
        // Porcentaje fuera de rango se acota como el resto (40–100).
        assertEquals(
            100,
            Features260.wifiLimitPct(wifiPrefs().copy(homeLimitPct = 120), "Casa")
        )
    }

    // ---- 7. Comparar drenaje con ayer ----

    @Test
    fun compareNightDrainBetterWorseSimilar() {
        val better = Features260.compareNightDrain(0.4, 0.6)!!
        assertEquals(-0.2, better.deltaPerHour, 0.001)
        assertFalse(better.similar)
        assertTrue(better.text.contains("mejor"))
        assertEquals(-33.3, better.deltaPercent!!, 0.1)

        val worse = Features260.compareNightDrain(0.9, 0.5)!!
        assertEquals(0.4, worse.deltaPerHour, 0.001)
        assertTrue(worse.text.contains("peor"))

        val similar = Features260.compareNightDrain(0.42, 0.40)!!
        assertTrue(similar.similar)
        assertTrue(similar.text.contains("casi igual"))
    }

    @Test
    fun compareNightDrainHonestNulls() {
        assertNull(Features260.compareNightDrain(null, 0.5))
        assertNull(Features260.compareNightDrain(0.5, null))
        assertNull(Features260.compareNightDrain(null, null))
        assertNull(Features260.compareNightDrain(-1.0, 0.5))
        assertNull(Features260.compareNightDrain(Double.NaN, 0.5))
        // Anterior casi cero: sin porcentaje relativo inventado.
        val c = Features260.compareNightDrain(0.3, 0.0)!!
        assertNull(c.deltaPercent)
    }

    @Test
    fun compareNightReportsUsesPerHour() {
        val current = NightReport(at(23), at(7, 0, 1), 90, 86, 0.5)
        val previous = NightReport(at(23, 0, -1), at(7), 90, 84, 0.75)
        val c = Features260.compareNightReports(current, previous)!!
        assertEquals(-0.25, c.deltaPerHour, 0.001)
        assertNull(Features260.compareNightReports(current, null))
        assertNull(Features260.compareNightReports(null, previous))
    }

    // ---- 8. Cargador inestable ----

    private fun powerSamples(watts: List<Double>, level: Int = 50) =
        watts.mapIndexed { i, w ->
            Features260.PowerSample(
                timeMs = at(22) + i * 60_000L,
                voltageV = 9.0, watts = w, levelPct = level
            )
        }

    @Test
    fun chargerStable() {
        val a = Features260.chargerStability(
            powerSamples(listOf(24.0, 25.0, 24.5, 25.0, 24.0, 25.5, 24.5, 25.0, 24.0))
        )
        assertEquals(Features260.ChargerStability.ESTABLE, a.verdict)
        assertTrue(a.isEstimate)
        assertEquals(9, a.sampleCount)
        assertTrue(a.text.contains("Estimación"))
    }

    @Test
    fun chargerUnstableDropouts() {
        // Cortes repetidos a menos de la mitad de la mediana.
        val a = Features260.chargerStability(
            powerSamples(listOf(25.0, 5.0, 25.0, 4.0, 25.0, 5.0, 25.0, 25.0, 25.0))
        )
        assertEquals(Features260.ChargerStability.INESTABLE, a.verdict)
        assertTrue(a.dropoutPercent!! >= 25.0)
        // No acusa a nadie: dice las causas posibles.
        assertTrue(a.text.contains("Puede ser el cable"))
    }

    @Test
    fun chargerStabilitySinDatos() {
        // Pocas muestras.
        assertEquals(
            Features260.ChargerStability.SIN_DATOS,
            Features260.chargerStability(powerSamples(listOf(25.0, 5.0, 25.0))).verdict
        )
        // Muestras fuera de la zona juzgable (nivel alto: la potencia
        // baja a propósito) no cuentan.
        assertEquals(
            Features260.ChargerStability.SIN_DATOS,
            Features260.chargerStability(
                powerSamples(List(10) { 5.0 }, level = 90)
            ).verdict
        )
        // Sin tramo de tiempo bastante (todas en el mismo minuto).
        val burst = List(10) { i ->
            Features260.PowerSample(at(22) + i * 1000L, 9.0, 25.0, 50)
        }
        assertEquals(
            Features260.ChargerStability.SIN_DATOS,
            Features260.chargerStability(burst).verdict
        )
        assertEquals(
            Features260.ChargerStability.SIN_DATOS,
            Features260.chargerStability(emptyList()).verdict
        )
    }

    // ---- 9. Temperatura por sesión ----

    private fun temp(minute: Int, tempC: Double, charging: Boolean) =
        Features240.TempSample(at(22) + minute * 60_000L, tempC, charging)

    @Test
    fun tempSessionsSplitByChargingAndGap() {
        val sessions = Features260.tempSessions(
            listOf(
                temp(0, 30.0, charging = true),
                temp(10, 34.0, charging = true),
                temp(20, 38.0, charging = true),
                // Cambio de estado: sesión nueva.
                temp(30, 36.0, charging = false),
                temp(40, 33.0, charging = false),
                // Hueco de 3 h sin muestras: sesión nueva aunque
                // siga sin cargar.
                temp(220, 29.0, charging = false)
            )
        )
        assertEquals(3, sessions.size)
        assertTrue(sessions[0].charging)
        assertEquals(3, sessions[0].sampleCount)
        assertEquals(38.0, sessions[0].maxTempC, 0.001)
        assertEquals(30.0, sessions[0].minTempC, 0.001)
        assertEquals(34.0, sessions[0].avgTempC, 0.001)
        assertEquals(3, sessions[0].points.size)
        assertFalse(sessions[1].charging)
        assertEquals(2, sessions[1].sampleCount)
        assertEquals(1, sessions[2].sampleCount)
    }

    @Test
    fun tempSessionsHonestEmptyAndInvalid() {
        assertTrue(Features260.tempSessions(emptyList()).isEmpty())
        // Temperaturas imposibles se descartan.
        assertTrue(
            Features260.tempSessions(
                listOf(temp(0, 200.0, true), temp(10, Double.NaN, true))
            ).isEmpty()
        )
    }

    @Test
    fun tempSessionDownsamplesChartButKeepsRealMax() {
        val samples = (0 until 120).map { i ->
            temp(i, if (i == 77) 45.0 else 30.0, charging = true)
        }
        val session = Features260.tempSessions(samples, maxPointsPerSession = 60)
            .single()
        assertEquals(120, session.sampleCount)
        assertTrue(session.points.size <= 60)
        // El máximo sale de las muestras reales, no de la serie reducida.
        assertEquals(45.0, session.maxTempC, 0.001)
    }
}
