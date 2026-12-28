package com.baterion.app

import com.baterion.app.ui.screens.Features266CardLogic
import com.baterion.app.ui.screens.Features266ChargePoint
import com.baterion.app.ui.screens.Features266StatusIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lógica pura de presentación de las tarjetas 2.6.6, sin Android. */
class Features266CardsTest {

    @Test
    fun `hora y ventana dnd se formatean y se acotan`() {
        assertEquals("07:05", Features266CardLogic.hourLabel(7, 5))
        assertEquals("23:59", Features266CardLogic.hourLabel(99, 99))
        assertEquals(
            "22:00 → 07:00",
            Features266CardLogic.dndWindowLabel(22, 0, 7, 0)
        )
    }

    @Test
    fun `sin dato se muestra guion y la salud se acota a 0-1`() {
        assertEquals("—", Features266CardLogic.percentLabel(null))
        assertEquals("—", Features266CardLogic.wattsLabel(null))
        assertEquals(0f, Features266CardLogic.healthFraction(null), 0.001f)
        assertEquals(0.874f, Features266CardLogic.healthFraction(87.4), 0.001f)
        assertEquals(1f, Features266CardLogic.healthFraction(130.0), 0.001f)
    }

    @Test
    fun `resumen de iconos cuenta solo soportados`() {
        assertEquals(
            "Sin iconos leídos todavía",
            Features266CardLogic.statusIconSummary(emptyList())
        )
        val icons = listOf(
            Features266StatusIcon("wifi", "Wi-Fi", visible = true),
            Features266StatusIcon("bt", "Bluetooth", visible = false),
            Features266StatusIcon(
                "x", "No soportado", visible = false, supported = false
            )
        )
        assertEquals(
            "1 visibles · 1 ocultos",
            Features266CardLogic.statusIconSummary(icons)
        )
    }

    @Test
    fun `grafica de carga ordena por tiempo y toma las ultimas`() {
        val points = listOf(
            Features266ChargePoint(300L, 20, 90),
            Features266ChargePoint(100L, 10, 80),
            Features266ChargePoint(200L, 30, 130)
        )
        assertEquals(
            listOf(80f, 100f, 90f),
            Features266CardLogic.chargeChartValues(points)
        )
        assertEquals(
            listOf(100f, 90f),
            Features266CardLogic.chargeChartValues(points, maxPoints = 2)
        )
        assertTrue(Features266CardLogic.chargeChartValues(emptyList()).isEmpty())
    }

    @Test
    fun `resumen de carga ignora datos ausentes o imposibles`() {
        val summary = Features266CardLogic.chargeHistorySummary(
            listOf(
                Features266ChargePoint(1L, 20, 80, maxTempC = 36.0, maxWatts = 20.0),
                Features266ChargePoint(2L, 50, 40, maxTempC = null, maxWatts = 0.0),
                Features266ChargePoint(3L, 10, 90, maxTempC = 40.0, maxWatts = 10.0)
            )
        )
        assertEquals(3, summary.sessions)
        // Ganancia solo de cargas que subieron: (60 + 80) / 2.
        assertEquals(70.0, summary.averageGainPoints!!, 0.001)
        assertEquals(38.0, summary.averageMaxTempC!!, 0.001)
        assertEquals(15.0, summary.averageMaxWatts!!, 0.001)

        val empty = Features266CardLogic.chargeHistorySummary(emptyList())
        assertEquals(0, empty.sessions)
        assertNull(empty.averageGainPoints)
        assertNull(empty.averageMaxTempC)
        assertNull(empty.averageMaxWatts)
    }

    @Test
    fun `cargador lento no acusa sin enchufar sin dato ni al final`() {
        assertTrue(
            Features266CardLogic.slowChargerVerdict(5.0, 10, false, 50)
                .startsWith("Sin cargar")
        )
        assertTrue(
            Features266CardLogic.slowChargerVerdict(null, 10, true, 50)
                .startsWith("Sin dato")
        )
        assertTrue(
            Features266CardLogic.slowChargerVerdict(5.0, 10, true, 95)
                .startsWith("Potencia baja al final")
        )
        assertTrue(
            Features266CardLogic.slowChargerVerdict(5.0, 10, true, 50)
                .startsWith("Cargador lento")
        )
        assertTrue(
            Features266CardLogic.slowChargerVerdict(25.0, 10, true, 50)
                .startsWith("Cargador normal")
        )
    }

    @Test
    fun `progreso de drenaje e intervalo de copia`() {
        assertEquals(0f, Features266CardLogic.drainProgress(10, 0), 0.001f)
        assertEquals(0.5f, Features266CardLogic.drainProgress(30, 60), 0.001f)
        assertEquals(1f, Features266CardLogic.drainProgress(90, 60), 0.001f)
        assertEquals("24 h", Features266CardLogic.backupIntervalLabel(24))
        assertEquals(72, Features266CardLogic.backupIntervalHours("72 h"))
        assertNull(Features266CardLogic.backupIntervalHours("5 h"))
        assertNull(Features266CardLogic.backupIntervalHours("basura"))
    }

    @Test
    fun `hay diez tarjetas con ids unicos`() {
        assertEquals(10, Features266CardLogic.CARD_IDS.size)
        assertEquals(
            Features266CardLogic.CARD_IDS.size,
            Features266CardLogic.CARD_IDS.toSet().size
        )
    }
}
