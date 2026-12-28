package com.baterion.app

import com.baterion.app.domain.ChargeSessionInfo
import com.baterion.app.domain.Features266B
import com.baterion.app.domain.LevelPoint
import com.baterion.app.domain.NightReport
import com.baterion.app.domain.Profiles250
import com.baterion.app.domain.UseSessionInfo
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Features266BTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    /** 2026-12-<day> <hour>:<minute> UTC. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun charge(
        start: Long, end: Long, from: Int, to: Int,
        watts: Double = 20.0, temp: Double = 35.0
    ) = ChargeSessionInfo(start, end, from, to, watts, temp, null)

    // ---- (4) Historial por día ----

    @Test
    fun historialAgrupaPorDiaDeInicioEIncluyeDiasVacios() {
        val days = Features266B.chargeHistoryByDay(
            charges = listOf(
                // 26 dic: 40→85 en 60 min.
                charge(at(26, 10), at(26, 11), 40, 85),
                // 27 dic 23:30 → 28 dic 00:30: entera al 27, cruza.
                charge(at(27, 23, 30), at(28, 0, 30), 50, 100)
            ),
            uses = listOf(
                UseSessionInfo(at(27, 8), at(27, 20), 90, 55, 300, 2.9, null)
            ),
            nights = listOf(
                NightReport(at(27, 0), at(27, 7), 80, 76, 0.57)
            ),
            samples = listOf(
                LevelPoint(at(27, 9), 88, screenOn = true, charging = false),
                LevelPoint(at(27, 9, 10), 87, screenOn = true, charging = false),
                LevelPoint(at(27, 23, 40), 60, screenOn = false, charging = true)
            ),
            daysBack = 3,
            nowMs = at(28, 12),
            zone = utc
        )
        assertEquals(3, days.size)
        val (d26, d27, d28) = days
        assertEquals(26, d26.day)
        assertEquals(1, d26.chargeSessions)
        assertEquals(45, d26.chargedPoints)
        assertEquals(60L, d26.chargedMinutes)
        assertEquals(0, d26.chargesToFull)

        assertEquals(50, d27.chargedPoints)
        assertEquals(1, d27.chargesToFull)
        assertEquals(1, d27.sessionsCrossingMidnight)
        assertEquals(35, d27.usedPoints)
        assertEquals(300L, d27.screenOnMinutes)
        assertEquals(4, d27.nightDropPoints)
        assertEquals(0.57, d27.nightAvgPerHour!!, 0.001)
        assertEquals(3, d27.samples)
        assertEquals(88, d27.firstLevel)
        assertEquals(60, d27.minLevel)
        assertEquals(88, d27.maxLevel)
        assertEquals(100, d27.maxChargeToLevel)
        // 09:00→09:10 pantalla; 09:10→23:40 hueco desconocido;
        // 23:40→24:00 enchufado.
        assertEquals(10L, d27.screenOnMinutesEstimate)
        assertEquals(20L, d27.pluggedMinutesEstimate)
        assertTrue(d27.sampleUnknownMinutes > 800L)

        // 28 sin datos propios: la sesión que cruzó no se reparte.
        assertFalse(d28.hasData)
        assertEquals(0, d28.chargeSessions)
    }

    @Test
    fun graficaDistingueSinDatosDeCeroReal() {
        val days = Features266B.chargeHistoryByDay(
            charges = listOf(charge(at(27, 10), at(27, 11), 40, 90)),
            uses = emptyList(), nights = emptyList(),
            samples = listOf(
                LevelPoint(at(26, 10), 70, screenOn = false, charging = false)
            ),
            daysBack = 3, nowMs = at(28, 12), zone = utc
        )
        val chart = Features266B.dayChart(
            days, Features266B.DayMetric.PUNTOS_CARGADOS
        )
        assertEquals("26 dic", chart[0].label)
        // 26 tiene muestra pero cero cargas: cero real.
        assertEquals(0.0, chart[0].value!!, 0.001)
        assertEquals(50.0, chart[1].value!!, 0.001)
        assertEquals(1.0, chart[1].fraction, 0.001)
        // 28 sin ningún dato: hueco, no cero.
        assertNull(chart[2].value)
        assertEquals(0.0, chart[2].fraction, 0.001)

        val summary = Features266B.chargeHistorySummary(days)
        assertEquals(2, summary.daysWithData)
        assertEquals(50, summary.totalChargedPoints)
        assertEquals(25.0, summary.avgChargedPointsPerActiveDay!!, 0.001)
    }

    @Test
    fun historialSinNadaNoInventaMedias() {
        val days = Features266B.chargeHistoryByDay(
            emptyList(), emptyList(), emptyList(), emptyList(),
            daysBack = 7, nowMs = at(28, 12), zone = utc
        )
        assertEquals(7, days.size)
        assertTrue(days.none { it.hasData })
        val summary = Features266B.chargeHistorySummary(days)
        assertNull(summary.avgChargedPointsPerActiveDay)
        assertTrue(
            Features266B.dayChart(days, Features266B.DayMetric.SESIONES_CARGA)
                .all { it.value == null }
        )
    }

    // ---- (8) Prueba guiada ----

    private val allRequired = Features266B.GuidedStep.entries
        .filter { it.required }.toSet()

    private fun startedState(
        slot: Features266B.DrainSlot = Features266B.DrainSlot.ANTES,
        level: Int = 80,
        atMs: Long = at(27, 23)
    ): Features266B.GuidedDrainState =
        Features266B.startGuided(atMs, level, false, slot, allRequired)
            .state!!

    private fun during(
        screen: Long = 0, plugged: Long = 0,
        covered: Long = 480, unknown: Long = 0, samples: Int = 40
    ) = Features266B.DuringStats(screen, plugged, covered, unknown, samples)

    @Test
    fun pruebaGuiadaNoEmpiezaEnchufadaNiSinPasos() {
        val plugged = Features266B.startGuided(
            at(27, 23), 80, pluggedIn = true,
            Features266B.DrainSlot.ANTES, allRequired
        )
        assertNull(plugged.state)
        assertNotNull(plugged.error)

        val missing = Features266B.startGuided(
            at(27, 23), 80, pluggedIn = false,
            Features266B.DrainSlot.ANTES, emptySet()
        )
        assertNull(missing.state)
        assertTrue(missing.error!!.contains("obligatorios"))
    }

    @Test
    fun pruebaGuiadaValidaCalculaPerHourConIncertidumbre() {
        // 23:00→07:00, 80→76: 4 puntos en 8 h = 0,5 %/h ±0,125.
        val result = Features266B.finishGuided(
            startedState(), at(28, 7), level = 76, during = during()
        )
        assertNull(result.error)
        val m = result.measurement!!
        assertEquals(480L, m.minutes)
        assertEquals(4, m.dropPoints)
        assertEquals(0.5, m.perHour, 0.001)
        assertEquals(0.375, m.perHourLow, 0.001)
        assertEquals(0.625, m.perHourHigh, 0.001)
        assertEquals(Features266B.MeasurementQuality.ALTA, m.quality)
        assertEquals(
            Features266B.GuidedPhase.COMPLETADA, result.state.phase
        )
        // Ida y vuelta de la codificación.
        assertEquals(m, Features266B.decodeMeasurement(
            Features266B.encodeMeasurement(m)
        ))
        val state = startedState()
        assertEquals(state, Features266B.decodeGuidedState(
            Features266B.encodeGuidedState(state)
        ))
        assertNull(Features266B.decodeGuidedState("basura"))
        assertNull(Features266B.decodeMeasurement("DM266v1|roto"))
    }

    @Test
    fun pruebaGuiadaInvalidaCortaEnchufadaConPantallaOSubiendo() {
        val state = startedState()
        // Corta: 20 min.
        assertNotNull(
            Features266B.finishGuided(state, at(27, 23, 20), 79, during())
                .error
        )
        // Enchufada 30 min según muestras.
        val plugged = Features266B.finishGuided(
            state, at(28, 7), 76, during(plugged = 30)
        )
        assertNull(plugged.measurement)
        assertEquals(Features266B.GuidedPhase.INVALIDADA, plugged.state.phase)
        assertTrue(plugged.error!!.contains("cargador"))
        // Pantalla encendida 120 de 480 min: uso, no reposo.
        assertTrue(
            Features266B.finishGuided(state, at(28, 7), 60, during(screen = 120))
                .error!!.contains("pantalla")
        )
        // Nivel que sube.
        assertTrue(
            Features266B.finishGuided(state, at(28, 7), 85, during())
                .error!!.contains("subió")
        )
    }

    @Test
    fun pruebaSinBajadaEsCotaSuperiorNoCeroExacto() {
        val m = Features266B.finishGuided(
            startedState(level = 80), at(28, 7), level = 80,
            during = during()
        ).measurement!!
        assertEquals(0.0, m.perHour, 0.001)
        assertEquals(0.125, m.perHourHigh, 0.001)
        assertEquals(Features266B.MeasurementQuality.BAJA, m.quality)
        assertTrue(m.warnings.any { it.contains("menor que") })
    }

    @Test
    fun duringStatsCuentaPantallaEnchufeYHuecos() {
        val stats = Features266B.duringStats(
            samples = listOf(
                LevelPoint(at(27, 23), 80, screenOn = false, charging = false),
                LevelPoint(at(27, 23, 10), 80, screenOn = true, charging = false),
                LevelPoint(at(27, 23, 20), 79, screenOn = false, charging = true),
                // Muestra al terminar: no cuenta.
                LevelPoint(at(28, 7), 90, screenOn = true, charging = true)
            ),
            startMs = at(27, 23), endMs = at(28, 7)
        )
        assertEquals(3, stats.sampleCount)
        assertEquals(10L, stats.screenOnMinutes)
        // 23:20→07:00 es hueco > 30 min: desconocido, no enchufado.
        assertEquals(0L, stats.pluggedMinutes)
        assertTrue(stats.unknownMinutes > 400L)
    }

    private fun measurement(
        slot: Features266B.DrainSlot, perHour: Double,
        minutes: Long = 480, drop: Int = 4, startLevel: Int = 80,
        startMs: Long = at(27, 23)
    ): Features266B.DrainMeasurement {
        val hours = minutes / 60.0
        return Features266B.DrainMeasurement(
            slot = slot, startMs = startMs, endMs = startMs + minutes * 60000,
            startLevel = startLevel, endLevel = startLevel - drop,
            minutes = minutes, dropPoints = drop,
            perHour = perHour,
            perHourLow = maxOf(0.0, perHour - 1.0 / hours),
            perHourHigh = perHour + 1.0 / hours,
            screenOnMinutes = 0,
            quality = Features266B.MeasurementQuality.ALTA
        )
    }

    @Test
    fun comparacionSoloDeclaraMejoraFueraDeLaIncertidumbre() {
        val before = measurement(Features266B.DrainSlot.ANTES, 2.0)
        // 2,0 → 0,5 en pruebas de 8 h: mejora clara.
        val improved = Features266B.compareGuided(
            before, measurement(Features266B.DrainSlot.DESPUES, 0.5)
        )
        assertEquals(
            Features266B.ComparisonVerdict.MEJORO, improved.verdict
        )
        assertEquals(75.0, improved.diffPercent!!, 0.001)
        // 2,0 → 1,9: dentro del margen ±0,25, sin cambio apreciable.
        val same = Features266B.compareGuided(
            before, measurement(Features266B.DrainSlot.DESPUES, 1.9)
        )
        assertEquals(
            Features266B.ComparisonVerdict.SIN_CAMBIO_APRECIABLE,
            same.verdict
        )
        // Empeora fuera del margen.
        val worse = Features266B.compareGuided(
            before, measurement(Features266B.DrainSlot.DESPUES, 3.0)
        )
        assertEquals(Features266B.ComparisonVerdict.EMPEORO, worse.verdict)
        // Heredada sin condiciones: no comparable en firme.
        val legacy = Features266B.legacyMeasurement(
            Features266B.DrainSlot.ANTES, 2.0
        )!!
        val notComparable = Features266B.compareGuided(
            legacy, measurement(Features266B.DrainSlot.DESPUES, 0.5)
        )
        assertEquals(
            Features266B.ComparisonVerdict.NO_COMPARABLE,
            notComparable.verdict
        )
        assertTrue(notComparable.notes.isNotEmpty())
    }

    // ---- (10) Viaje un toque ----

    @Test
    fun planViajeLimita5gApagaSyncYNoTocaLoDesconocido() {
        val current = Profiles250.RadioState(
            dataEnabled = true, wifiEnabled = true,
            bluetoothEnabled = true, nfcEnabled = null,
            fiveGAllowed = true, allowedNetworkMask = 12345
        )
        val plan = Features266B.planTravelOn(
            config = Features266B.TravelOneTouchConfig(),
            currentRadio = current, syncEnabled = true,
            limitTempDisabledNow = false, shizukuReady = true
        )
        val types = plan.actions.map { it.type }
        assertEquals(
            Features266B.TravelActionType.LIMITE_100, types.first()
        )
        // Solo 5G en radios: datos ya encendidos, Wi-Fi/BT no se tocan.
        assertEquals(1, plan.radioPlan.actions.size)
        assertEquals(
            Profiles250.RadioKind.CINCO_G, plan.radioPlan.actions[0].kind
        )
        assertFalse(plan.radioPlan.actions[0].turnOn)
        // La foto previa guarda el 5G y su máscara exactos.
        assertEquals(true, plan.radioPlan.previousToSave.fiveGAllowed)
        assertEquals(12345, plan.radioPlan.previousToSave.allowedNetworkMask)
        assertTrue(types.contains(Features266B.TravelActionType.SYNC))

        // 5G ilegible (sin Shizuku): se salta y se declara.
        val unknown = Features266B.planTravelOn(
            Features266B.TravelOneTouchConfig(),
            current.copy(fiveGAllowed = null, allowedNetworkMask = null),
            syncEnabled = null, limitTempDisabledNow = true,
            shizukuReady = false
        )
        assertTrue(unknown.radioPlan.actions.isEmpty())
        assertEquals(
            listOf(Profiles250.RadioKind.CINCO_G), unknown.skippedUnknown
        )
        assertTrue(unknown.warnings.isNotEmpty())
        // Límite ya desactivado: no se genera acción de límite.
        assertTrue(unknown.actions.none {
            it.type == Features266B.TravelActionType.LIMITE_100
        })
    }

    @Test
    fun planSalirRestauraExactamenteLoGuardado() {
        val previous = Features266B.TravelPreviousState(
            startedAtMs = at(27, 8),
            limitTempDisabledBefore = false,
            limitReactivateOnUnplugBefore = true,
            chargeLimitOnBefore = true, chargeLimitPctBefore = 85,
            radioPrevious = Profiles250.RadioState(
                dataEnabled = false, fiveGAllowed = true,
                allowedNetworkMask = 999
            ),
            syncBefore = true
        )
        // Ida y vuelta de la foto.
        assertEquals(
            previous,
            Features266B.TravelPreviousState.decode(previous.encode())
        )
        assertNull(Features266B.TravelPreviousState.decode("TV266v1|roto"))
        assertNull(Features266B.TravelPreviousState.decode(null))

        val now = Profiles250.RadioState(
            dataEnabled = true, fiveGAllowed = false
        )
        val plan = Features266B.planTravelOff(previous, now, syncEnabled = false)
        // Datos se apagan otra vez (estaban apagados) y 5G vuelve.
        val byKind = plan.radioPlan.actions.associateBy { it.kind }
        assertEquals(false, byKind[Profiles250.RadioKind.DATOS]!!.turnOn)
        assertEquals(true, byKind[Profiles250.RadioKind.CINCO_G]!!.turnOn)
        assertEquals(999, plan.radioPlan.previousToSave.allowedNetworkMask)
        assertTrue(plan.actions.any {
            it.type == Features266B.TravelActionType.SYNC && it.syncOn == true
        })
        assertTrue(plan.actions.any {
            it.type == Features266B.TravelActionType.LIMITE_RESTAURAR
        })

        // Si el límite ya estaba desactivado antes, no se reactiva.
        val wasDisabled = Features266B.planTravelOff(
            previous.copy(limitTempDisabledBefore = true), now,
            syncEnabled = false
        )
        assertTrue(wasDisabled.actions.none {
            it.type == Features266B.TravelActionType.LIMITE_RESTAURAR
        })
    }

    @Test
    fun fotoPreviaSoloGuardaLoConfirmadoEnAmbasDirecciones() {
        val before = Profiles250.RadioState(
            dataEnabled = false, fiveGAllowed = true,
            wifiEnabled = true, allowedNetworkMask = 777
        )
        val plan = Profiles250.RadioPlan(
            actions = listOf(
                Profiles250.RadioAction(
                    Profiles250.RadioKind.DATOS, true, "Encender datos"
                ),
                Profiles250.RadioAction(
                    Profiles250.RadioKind.CINCO_G, false, "Limitar a 4G"
                ),
                Profiles250.RadioAction(
                    Profiles250.RadioKind.WIFI, false, "Apagar Wi-Fi"
                )
            ),
            previousToSave = before
        )
        // Wi-Fi no se confirmó: no entra en la foto.
        val confirmed = Features266B.confirmedRadioPrevious(
            before, plan,
            setOf(Profiles250.RadioKind.DATOS, Profiles250.RadioKind.CINCO_G)
        )
        assertEquals(false, confirmed.dataEnabled)
        assertEquals(true, confirmed.fiveGAllowed)
        assertEquals(777, confirmed.allowedNetworkMask)
        assertNull(confirmed.wifiEnabled)
    }

    // ---- (7) Copia verificada ----

    @Test
    fun juicioVerificacionCopia() {
        val ok = Features266B.judgeBackupVerification(
            expectedCreatedAtMs = 1000, expectedBytes = 500,
            actualBytes = 500, parseOk = true, foundCreatedAtMs = 1000
        )
        assertTrue(ok.ok)
        assertEquals(
            Features266B.BackupVerifyStatus.NO_LEGIBLE,
            Features266B.judgeBackupVerification(1000, 500, null, false, null)
                .status
        )
        assertEquals(
            Features266B.BackupVerifyStatus.INCOMPLETO_O_INVALIDO,
            Features266B.judgeBackupVerification(1000, 500, 200, false, null)
                .status
        )
        // Copia vieja que no se reemplazó.
        assertEquals(
            Features266B.BackupVerifyStatus.NO_COINCIDE_FECHA,
            Features266B.judgeBackupVerification(1000, 500, 500, true, 900)
                .status
        )
        assertEquals(
            Features266B.BackupVerifyStatus.TAMANO_DISTINTO,
            Features266B.judgeBackupVerification(1000, 500, 501, true, 1000)
                .status
        )
    }

    @Test
    fun historialCopiasRecortaYDescartaLineasRotas() {
        var encoded: String? = null
        repeat(12) { i ->
            encoded = Features266B.appendBackupHistory(
                encoded,
                Features266B.BackupHistoryEntry(
                    atMs = i.toLong(), ok = i % 2 == 0,
                    bytes = 100, detail = "copia $i"
                )
            )
        }
        val history = Features266B.decodeBackupHistory(encoded)
        assertEquals(Features266B.BACKUP_HISTORY_CAP, history.size)
        assertEquals(2L, history.first().atMs)
        assertEquals(11L, history.last().atMs)
        assertTrue(Features266B.decodeBackupHistory("basura\n|roto").isEmpty())
        assertTrue(Features266B.decodeBackupHistory(null).isEmpty())
    }

    @Test
    fun avisoCopiaSinSpamYEscala() {
        fun entry(atMs: Long, ok: Boolean) =
            Features266B.BackupHistoryEntry(atMs, ok, 0, "falló el permiso")
        val now = at(28, 12)
        // Sin fallos: no avisa.
        assertFalse(
            Features266B.backupFailureAlert(
                listOf(entry(now, true)), now, lastAlertAtMs = 0
            ).notify
        )
        // Primer fallo: avisa.
        val first = Features266B.backupFailureAlert(
            listOf(entry(now, true), entry(now, false)),
            now, lastAlertAtMs = 0
        )
        assertTrue(first.notify)
        assertEquals(1, first.consecutiveFailures)
        // Avisado hace 1 h: enfriamiento de 24 h.
        assertFalse(
            Features266B.backupFailureAlert(
                listOf(entry(now, false)), now,
                lastAlertAtMs = now - 3600000L
            ).notify
        )
        // Tres seguidos y aviso hace 7 h: escala y vuelve a avisar.
        val escalated = Features266B.backupFailureAlert(
            listOf(
                entry(now, false), entry(now, false), entry(now, false)
            ),
            now, lastAlertAtMs = now - 7 * 3600000L
        )
        assertTrue(escalated.notify)
        assertEquals(3, escalated.consecutiveFailures)
        assertTrue(escalated.text.contains("3 copias"))
    }

    @Test
    fun frescuraCopia() {
        val now = at(28, 12)
        assertEquals(
            Features266B.BackupFreshness.DESACTIVADA,
            Features266B.backupFreshness(false, true, now, 24, now).status
        )
        assertEquals(
            Features266B.BackupFreshness.SIN_ARCHIVO,
            Features266B.backupFreshness(true, false, now, 24, now).status
        )
        assertEquals(
            Features266B.BackupFreshness.NUNCA,
            Features266B.backupFreshness(true, true, 0, 24, now).status
        )
        assertEquals(
            Features266B.BackupFreshness.AL_DIA,
            Features266B.backupFreshness(
                true, true, now - 12 * 3600000L, 24, now
            ).status
        )
        assertEquals(
            Features266B.BackupFreshness.ATRASADA,
            Features266B.backupFreshness(
                true, true, now - 72 * 3600000L, 24, now
            ).status
        )
    }
}
