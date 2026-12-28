package com.baterion.app

import com.baterion.app.domain.AppUsage
import com.baterion.app.domain.ChargeSessionInfo
import com.baterion.app.domain.Features240
import com.baterion.app.domain.Features266A
import com.baterion.app.domain.WakelockInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM de 2.6.6 parte A: (2) No molestar al cargar de noche,
 * (3) app que despierta mucho (real vs estimado etiquetado),
 * (5) cargador lento contra la mejor carga y (9) salud que baja
 * rápido con medianas y confirmación.
 */
class Features266ATest {

    private val day = 24L * 3600_000L
    private val now = 1_800_000_000_000L

    // ---------- (2) No molestar de noche ----------

    private fun dnd(
        enabled: Boolean = true,
        pluggedIn: Boolean = true,
        nowMinute: Int = 23 * 60,
        start: Int = 22 * 60,
        end: Int = 7 * 60,
        appliedByUs: Boolean = false,
        currentlyOn: Boolean? = false,
        otherOwner: Boolean = false
    ) = Features266A.dndNightDecision(
        enabled, pluggedIn, nowMinute, start, end,
        appliedByUs, currentlyOn, otherOwner
    )

    @Test
    fun dndVentanaCruzaMedianoche() {
        assertTrue(Features266A.inNightWindow(23 * 60, 22 * 60, 7 * 60))
        assertTrue(Features266A.inNightWindow(3 * 60, 22 * 60, 7 * 60))
        assertFalse(Features266A.inNightWindow(12 * 60, 22 * 60, 7 * 60))
        assertFalse(Features266A.inNightWindow(7 * 60, 22 * 60, 7 * 60))
        // Inicio == fin: ventana inválida, no «todo el día».
        assertFalse(Features266A.inNightWindow(0, 600, 600))
    }

    @Test
    fun dndActivaCargandoDeNoche() {
        val d = dnd()
        assertEquals(Features266A.DndNightAction.ACTIVAR, d.action)
        // Sin enchufar o fuera de horario no se pone.
        assertEquals(
            Features266A.DndNightAction.SIN_CAMBIO,
            dnd(pluggedIn = false).action
        )
        assertEquals(
            Features266A.DndNightReason.FUERA_DE_HORARIO,
            dnd(nowMinute = 12 * 60).reason
        )
        assertEquals(
            Features266A.DndNightAction.SIN_CAMBIO,
            dnd(enabled = false).action
        )
    }

    @Test
    fun dndRestauraAlDesconectarYAlTerminarHorario() {
        val unplug = dnd(appliedByUs = true, currentlyOn = true, pluggedIn = false)
        assertEquals(Features266A.DndNightAction.RESTAURAR, unplug.action)
        assertEquals(Features266A.DndNightReason.DESCONECTADO, unplug.reason)
        val morning = dnd(
            appliedByUs = true, currentlyOn = true, nowMinute = 8 * 60
        )
        assertEquals(Features266A.DndNightAction.RESTAURAR, morning.action)
        assertEquals(
            Features266A.DndNightReason.FUERA_DE_HORARIO, morning.reason
        )
        // Apagar la función también restaura: nunca queda puesto.
        assertEquals(
            Features266A.DndNightAction.RESTAURAR,
            dnd(appliedByUs = true, currentlyOn = true, enabled = false).action
        )
        // Dentro de horario y cargando: se mantiene.
        assertEquals(
            Features266A.DndNightAction.SIN_CAMBIO,
            dnd(appliedByUs = true, currentlyOn = true).action
        )
    }

    @Test
    fun dndNoReclamaLoDelUsuarioNiLoDeOtraFuncion() {
        val user = dnd(currentlyOn = true)
        assertEquals(Features266A.DndNightAction.SIN_CAMBIO, user.action)
        assertEquals(
            Features266A.DndNightReason.YA_PUESTO_POR_EL_USUARIO, user.reason
        )
        val other = dnd(currentlyOn = true, otherOwner = true)
        assertEquals(Features266A.DndNightAction.SIN_CAMBIO, other.action)
        assertEquals(
            Features266A.DndNightReason.PUESTO_POR_OTRA_FUNCION, other.reason
        )
        // El usuario quitó el nuestro: olvidar sin tocar.
        assertEquals(
            Features266A.DndNightAction.OLVIDAR,
            dnd(appliedByUs = true, currentlyOn = false).action
        )
        // Sin lectura (sin acceso) no se activa a ciegas.
        assertEquals(
            Features266A.DndNightReason.SIN_DATOS,
            dnd(currentlyOn = null).reason
        )
        // Pero si era nuestro y toca restaurar, se intenta igual.
        assertEquals(
            Features266A.DndNightAction.RESTAURAR,
            dnd(
                appliedByUs = true, currentlyOn = null, pluggedIn = false
            ).action
        )
    }

    @Test
    fun dndSesionIdaYVuelta() {
        val s = Features266A.DndNightSession(
            appliedByUs = true, previousFilter = 2
        )
        assertEquals(
            s,
            Features266A.decodeDndNightSession(
                Features266A.encodeDndNightSession(s)
            )
        )
        assertEquals(
            Features266A.DndNightSession(false, null),
            Features266A.decodeDndNightSession("basura")
        )
        assertEquals(
            Features266A.DndNightSession(false, null),
            Features266A.decodeDndNightSession(null)
        )
    }

    // ---------- (3) App que despierta mucho ----------

    @Test
    fun wakelocksRealesAgreganPorDueno() {
        val locks = listOf(
            WakelockInfo("*alarm*", "u0a123", 50 * 60000L, 10),
            WakelockInfo("sync", "u0a123", 30 * 60000L, 4),
            WakelockInfo("otro", "u0a999", 20 * 60000L, 1),
            WakelockInfo("sinDueno", "", 500 * 60000L, 1),
            WakelockInfo("sinDuracion", "u0a123", null, null)
        )
        val a = Features266A.analyzeWakelocks(locks) { owner ->
            if (owner == "u0a123") "com.ejemplo.app" to "Ejemplo"
            else null to null
        }
        assertEquals(1, a.suspects.size)
        val s = a.suspects.single()
        assertEquals("com.ejemplo.app", s.key)
        assertEquals("Ejemplo", s.label)
        assertEquals(80L, s.awakeMinutes)
        assertEquals(2, s.wakelockCount)
        assertEquals("*alarm*", s.topLockName)
        assertEquals(Features266A.WakeSource.REAL_SHIZUKU, s.source)
        assertTrue(s.text.contains("wakelocks reales"))
        assertEquals(1, a.unattributedLocks)
        assertEquals(1, a.locksWithoutDuration)
    }

    @Test
    fun wakelockSinResolverMuestraDuenoCrudo() {
        val a = Features266A.analyzeWakelocks(
            listOf(WakelockInfo("x", "u0a555", 90 * 60000L, 3))
        )
        val s = a.suspects.single()
        assertEquals("u0a555", s.label)
        assertNull(s.packageName)
    }

    @Test
    fun ownerUidFormatosReales() {
        assertEquals(1000, Features266A.ownerUid("1000"))
        assertEquals(1000, Features266A.ownerUid("uid 1000"))
        assertEquals(10123, Features266A.ownerUid("u0a123"))
        assertEquals(1010123, Features266A.ownerUid("u10a123"))
        assertNull(Features266A.ownerUid("com.ejemplo.app"))
        assertNull(Features266A.ownerUid(""))
    }

    @Test
    fun estimadoEtiquetadoYSinSistema() {
        val apps = listOf(
            AppUsage(
                "com.ejemplo.app", "Ejemplo", 10, 240, now,
                systemApp = false, estPercent = 0.0, estMah = 0
            ),
            AppUsage(
                "com.sistema", "Sistema", 10, 900, now,
                systemApp = true, estPercent = 0.0, estMah = 0
            ),
            AppUsage(
                "com.poca", "Poca", 10, 30, now,
                systemApp = false, estPercent = 0.0, estMah = 0
            )
        )
        val suspects = Features266A.analyzeEstimatedWake(apps)
        assertEquals(1, suspects.size)
        assertEquals(Features266A.WakeSource.ESTIMADO_USO, suspects[0].source)
        assertTrue(suspects[0].text.contains("estimación"))
        assertTrue(suspects[0].text.contains("sin Shizuku"))
    }

    @Test
    fun avisoDespertarUnaVezPorSemanaYApp() {
        val suspect = Features266A.WakeSuspect(
            key = "com.ejemplo.app", label = "Ejemplo",
            packageName = "com.ejemplo.app",
            source = Features266A.WakeSource.REAL_SHIZUKU,
            awakeMinutes = 90, wakelockCount = 2,
            topLockName = "x", topLockMinutes = 60, text = "t"
        )
        assertTrue(Features266A.shouldAlertWake(suspect, "", now))
        val history = Features266A.markWakeAlerted("", suspect, now)
        assertFalse(
            Features266A.shouldAlertWake(suspect, history, now + day)
        )
        assertTrue(
            Features266A.shouldAlertWake(suspect, history, now + 8 * day)
        )
        // Otra app no queda bloqueada por el historial de esta.
        val other = suspect.copy(key = "com.otra.app")
        assertTrue(Features266A.shouldAlertWake(other, history, now + day))
    }

    // ---------- (5) Cargador lento vs mejor carga ----------

    private fun charge(
        start: Long, minutes: Long, from: Int, to: Int, watts: Double
    ) = ChargeSessionInfo(
        start = start, end = start + minutes * 60000L,
        fromLevel = from, toLevel = to,
        maxWatts = watts, maxTempC = 35.0, estCapacityMah = null
    )

    private val history = listOf(
        charge(now - 5 * day, 60, 20, 80, 25.0), // 60 %/h, mejor
        charge(now - 4 * day, 60, 20, 70, 20.0),
        charge(now - 3 * day, 90, 10, 70, 18.0),
        charge(now - 2 * day, 10, 50, 55, 30.0) // no comparable
    )

    @Test
    fun cargadorLentoContraLaMejor() {
        val a = Features266A.slowChargeAssessment(
            pluggedIn = true, level = 40, targetPct = 100,
            currentWatts = 12.0, currentRatePerHour = 30.0,
            history = history
        )
        assertEquals(Features266A.SlowChargeVerdict.LENTO, a.verdict)
        assertEquals(3, a.comparableCharges)
        assertEquals(25.0, a.bestWatts!!, 0.001)
        assertEquals(0.48, a.ratioToBest!!, 0.001)
        // 60 puntos: a 30 %/h son 120 min; a 60 %/h, 60 min.
        assertEquals(60L, a.extraMinutesToTarget)
        assertTrue(a.text.contains("mejor carga"))
        assertTrue(a.text.contains("no identifica el cargador"))
    }

    @Test
    fun cargadorNormalYFueraDeZona() {
        val normal = Features266A.slowChargeAssessment(
            pluggedIn = true, level = 40,
            currentWatts = 22.0, currentRatePerHour = 55.0,
            history = history
        )
        assertEquals(Features266A.SlowChargeVerdict.NORMAL, normal.verdict)
        // Sobre el 85% ni vatios ni ritmo juzgan: fuera de zona.
        val late = Features266A.slowChargeAssessment(
            pluggedIn = true, level = 90,
            currentWatts = 5.0, currentRatePerHour = 10.0,
            history = history
        )
        assertEquals(
            Features266A.SlowChargeVerdict.FUERA_DE_ZONA, late.verdict
        )
        assertEquals(
            Features266A.SlowChargeVerdict.NO_CARGANDO,
            Features266A.slowChargeAssessment(
                pluggedIn = false, level = 40,
                currentWatts = 5.0, currentRatePerHour = null,
                history = history
            ).verdict
        )
        assertEquals(
            Features266A.SlowChargeVerdict.SIN_HISTORIAL,
            Features266A.slowChargeAssessment(
                pluggedIn = true, level = 40,
                currentWatts = 5.0, currentRatePerHour = null,
                history = history.take(1)
            ).verdict
        )
    }

    @Test
    fun cargadorJuzgaPorMedianaDeMuestras() {
        // Un valle instantáneo no acusa: la mediana manda.
        val a = Features266A.slowChargeAssessment(
            pluggedIn = true, level = 40,
            currentWatts = 3.0,
            wattsSamples = listOf(24.0, 23.0, 3.0, 22.0, 24.0),
            currentRatePerHour = 55.0,
            history = history
        )
        assertEquals(23.0, a.currentWatts!!, 0.001)
        assertEquals(Features266A.SlowChargeVerdict.NORMAL, a.verdict)
    }

    @Test
    fun avisoLentoUnaVezPorSesionYSemana() {
        val slow = Features266A.slowChargeAssessment(
            pluggedIn = true, level = 40,
            currentWatts = 8.0, currentRatePerHour = 15.0,
            history = history
        )
        assertTrue(
            Features266A.shouldAlertSlowCharge(
                slow, now, lastAlertedSessionStart = 0L,
                lastAlertedAt = 0L, now = now
            )
        )
        assertFalse(
            Features266A.shouldAlertSlowCharge(
                slow, now, lastAlertedSessionStart = now,
                lastAlertedAt = now, now = now + 3600_000L
            )
        )
        assertFalse(
            Features266A.shouldAlertSlowCharge(
                slow, now + day, lastAlertedSessionStart = now,
                lastAlertedAt = now, now = now + day
            )
        )
        assertTrue(
            Features266A.shouldAlertSlowCharge(
                slow, now + 8 * day, lastAlertedSessionStart = now,
                lastAlertedAt = now, now = now + 8 * day
            )
        )
    }

    // ---------- (9) Salud que baja rápido ----------

    private fun reading(daysAgo: Long, pct: Double) =
        Features240.HealthReading(now - daysAgo * day, pct)

    @Test
    fun saludCaidaRapidaConfirmada() {
        val a = Features266A.healthDrop266(
            listOf(
                reading(35, 96.0), reading(30, 95.0), reading(25, 96.0),
                reading(3, 92.0), reading(1, 91.0)
            ),
            now
        )
        assertEquals(
            Features266A.HealthDropVerdict.CAIDA_RAPIDA, a.verdict
        )
        assertEquals(96.0, a.baselinePercent!!, 0.001)
        assertEquals(91.5, a.recentPercent!!, 0.001)
        assertEquals(4.5, a.dropPoints!!, 0.001)
        assertTrue(a.confirmed)
        assertTrue(a.text.contains("No es un diagnóstico"))
        assertTrue(
            Features266A.shouldAlertHealthDrop(a, lastAlertedAt = 0L, now)
        )
        assertFalse(
            Features266A.shouldAlertHealthDrop(
                a, lastAlertedAt = now - 10 * day, now = now
            )
        )
    }

    @Test
    fun saludUnaLecturaRuidosaNoAlarma() {
        // Una sola lectura reciente baja: sin confirmar, no avisa.
        val single = Features266A.healthDrop266(
            listOf(
                reading(30, 96.0), reading(28, 96.0), reading(1, 90.0)
            ),
            now
        )
        assertEquals(
            Features266A.HealthDropVerdict.SIN_CONFIRMAR, single.verdict
        )
        assertFalse(
            Features266A.shouldAlertHealthDrop(
                single, lastAlertedAt = 0L, now = now
            )
        )
        // Y una lectura ruidosa entre varias recientes la absorbe la
        // mediana: no finge caída.
        val noisy = Features266A.healthDrop266(
            listOf(
                reading(30, 96.0), reading(28, 95.0),
                reading(5, 95.0), reading(3, 88.0), reading(1, 95.0)
            ),
            now
        )
        assertEquals(Features266A.HealthDropVerdict.ESTABLE, noisy.verdict)
    }

    @Test
    fun saludVigilarEstableYSinDatos() {
        val watch = Features266A.healthDrop266(
            listOf(
                reading(30, 96.0), reading(28, 96.0),
                reading(2, 94.0), reading(1, 93.5)
            ),
            now
        )
        assertEquals(Features266A.HealthDropVerdict.VIGILAR, watch.verdict)

        val stable = Features266A.healthDrop266(
            listOf(
                reading(30, 96.0), reading(2, 95.5), reading(1, 95.0)
            ),
            now
        )
        assertEquals(Features266A.HealthDropVerdict.ESTABLE, stable.verdict)

        val noData = Features266A.healthDrop266(
            listOf(reading(1, 95.0)), now
        )
        assertEquals(
            Features266A.HealthDropVerdict.SIN_DATOS, noData.verdict
        )
        assertNull(noData.dropPoints)
        assertTrue(noData.text.contains("Sin datos"))

        // Lecturas futuras o imposibles se descartan, no se inventan.
        val junk = Features266A.healthDrop266(
            listOf(
                Features240.HealthReading(now + day, 50.0),
                reading(30, 150.0), reading(1, 95.0)
            ),
            now
        )
        assertEquals(Features266A.HealthDropVerdict.SIN_DATOS, junk.verdict)
    }
}
