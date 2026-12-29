package com.baterion.app

import com.baterion.app.domain.Hz250
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.7.6: en Estándar `supportedModes` viene recortado a 60 Hz y
 * Alto/Adaptable caían a 60, los sliders quedaban incoherentes, la
 * lectura de vuelta no confirmaba y la cadena de shells colgaba la
 * app. El máximo real del panel se recuerda y nunca baja.
 */
class Fixes276Test {

    // Lista real del frame del usuario en Estándar (panel de 120).
    private val estandarCapped = listOf(10, 24, 30, 48, 60)

    @Test
    fun panelMaxNeverLowers() {
        assertEquals(120, Hz250.mergedPanelMaxHz(120, estandarCapped))
        assertEquals(120, Hz250.mergedPanelMaxHz(null, listOf(60, 120)))
        assertEquals(60, Hz250.mergedPanelMaxHz(60, estandarCapped))
        assertNull(Hz250.mergedPanelMaxHz(null, emptyList()))
        // Valores imposibles no inventan un panel.
        assertEquals(120, Hz250.mergedPanelMaxHz(120, listOf(0, 999)))
    }

    @Test
    fun presetUsesRememberedPanelMaxInEstandar() {
        // El caso del video: en Estándar, tocar Alto/Adaptable.
        assertEquals(
            Hz250.HzRange(120, 120),
            Hz250.presetRange(Hz250.HzMode.ALTO, estandarCapped, 120)
        )
        assertEquals(
            Hz250.HzRange(60, 120),
            Hz250.presetRange(Hz250.HzMode.ADAPTABLE, estandarCapped, 120)
        )
        assertEquals(
            Hz250.HzRange(60, 60),
            Hz250.presetRange(Hz250.HzMode.ESTANDAR, estandarCapped, 120)
        )
        // Sliders coherentes en los tres contextos.
        val alto = Hz250.presetRanges(Hz250.HzMode.ALTO, estandarCapped, 120)
        assertEquals(Hz250.HzRange(120, 120), alto.normal)
        assertEquals(Hz250.HzRange(120, 120), alto.ahorro)
        assertEquals(Hz250.HzRange(120, 120), alto.bateriaBaja)
        val adaptable =
            Hz250.presetRanges(Hz250.HzMode.ADAPTABLE, estandarCapped, 120)
        assertEquals(Hz250.HzRange(60, 120), adaptable.normal)
        assertEquals(Hz250.HzRange(60, 120), adaptable.ahorro)
        assertEquals(Hz250.HzRange(60, 120), adaptable.bateriaBaja)
    }

    @Test
    fun presetWithoutRememberedMaxKeepsOldSnap() {
        // Sin recuerdo y panel de 90: Alto 90, Adaptable 60–90.
        assertEquals(
            Hz250.HzRange(90, 90),
            Hz250.presetRange(Hz250.HzMode.ALTO, listOf(60, 90))
        )
        // Panel de 90 recordado, lista recortada a 60 en Estándar.
        assertEquals(
            Hz250.HzRange(90, 90),
            Hz250.presetRange(Hz250.HzMode.ALTO, estandarCapped, 90)
        )
        assertEquals(
            Hz250.HzRange(60, 90),
            Hz250.presetRange(Hz250.HzMode.ADAPTABLE, estandarCapped, 90)
        )
    }

    @Test
    fun effectiveSupportedAddsRememberedMax() {
        assertEquals(
            listOf(10, 24, 30, 48, 60, 120),
            Hz250.effectiveSupportedHz(estandarCapped, 120)
        )
        assertEquals(
            estandarCapped,
            Hz250.effectiveSupportedHz(estandarCapped, null)
        )
        // El objetivo del monitor tampoco se recorta a 60.
        val target = Hz250.resolveEffective(
            baseMode = Hz250.HzMode.ADAPTABLE,
            ranges = Hz250.HzRanges(
                Hz250.HzRange(60, 120),
                Hz250.HzRange(60, 120),
                Hz250.HzRange(60, 120)
            ),
            context = Hz250.HzContext.NORMAL,
            supportedHz = Hz250.effectiveSupportedHz(estandarCapped, 120)
        )
        assertEquals(Hz250.HzRange(60, 120), target.range)
    }

    @Test
    fun sliderMaxIsPanelMaxNot240() {
        assertEquals(120, Hz250.sliderMaxHz(120))
        assertEquals(90, Hz250.sliderMaxHz(90))
        assertEquals(120, Hz250.sliderMaxHz(null))
        assertEquals(60, Hz250.sliderMaxHz(60))
    }

    @Test
    fun monitorSkipsDuringManualCooldownAndRejectedLoop() {
        val now = 1_000_000L
        // Toque manual reciente: el monitor se aparta.
        assertTrue(
            Hz250.monitorShouldSkipHz(
                nowMs = now,
                manualCooldownUntilMs = now + Hz250.MANUAL_COOLDOWN_MS,
                rejectedTargetKey = null,
                rejectedAtMs = 0L,
                targetKey = "Alto · 120 Hz"
            )
        )
        // Pasada la pausa, el monitor vuelve.
        assertFalse(
            Hz250.monitorShouldSkipHz(
                nowMs = now + Hz250.MANUAL_COOLDOWN_MS + 1,
                manualCooldownUntilMs = now + Hz250.MANUAL_COOLDOWN_MS,
                rejectedTargetKey = null,
                rejectedAtMs = 0L,
                targetKey = "Alto · 120 Hz"
            )
        )
        // Objetivo rechazado hace poco: no reintentar en bucle.
        assertTrue(
            Hz250.monitorShouldSkipHz(
                nowMs = now,
                manualCooldownUntilMs = 0L,
                rejectedTargetKey = "Alto · 120 Hz",
                rejectedAtMs = now - 60_000L,
                targetKey = "Alto · 120 Hz"
            )
        )
        // Otro objetivo distinto sí se puede aplicar.
        assertFalse(
            Hz250.monitorShouldSkipHz(
                nowMs = now,
                manualCooldownUntilMs = 0L,
                rejectedTargetKey = "Alto · 120 Hz",
                rejectedAtMs = now - 60_000L,
                targetKey = "Estándar · 60 Hz"
            )
        )
        // Pasado el freno se puede reintentar.
        assertFalse(
            Hz250.monitorShouldSkipHz(
                nowMs = now + Hz250.REJECTED_RETRY_MS + 1,
                manualCooldownUntilMs = 0L,
                rejectedTargetKey = "Alto · 120 Hz",
                rejectedAtMs = now,
                targetKey = "Alto · 120 Hz"
            )
        )
    }

    @Test
    fun applyTimeoutIsShort() {
        // Tope total corto: nada de cadenas de 15 s por escritura.
        assertTrue(Hz250.APPLY_TIMEOUT_MS in 1_000L..10_000L)
    }

    @Test
    fun writesFromEstandarToAltoAsk120() {
        // Desde Estándar 60/60, Alto con panel recordado escribe
        // mínimo, máximo y modo pidiendo 120 de verdad.
        val writes = Hz250.planWrites(
            Hz250.HzSnapshot(0, 60f, 60f),
            Hz250.presetTarget(Hz250.HzMode.ALTO, estandarCapped, 120)
        )
        assertEquals(
            setOf("peak_refresh_rate", "min_refresh_rate", "refresh_rate_mode"),
            writes.map { it.key }.toSet()
        )
        assertEquals(
            "120.0",
            writes.first { it.key == "peak_refresh_rate" }.value
        )
        assertEquals(
            "120.0",
            writes.first { it.key == "min_refresh_rate" }.value
        )
    }
}
