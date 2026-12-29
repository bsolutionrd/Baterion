package com.baterion.app

import com.baterion.app.domain.Hz250
import com.baterion.app.domain.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.8.0: UI Hz simple. Segmented con un solo activo, resumen de
 * 3 líneas y un RangeSlider doble por contexto en tarjeta
 * separada. Caso del video en 2.7.9: 6 sliders sueltos que se
 * reescalaban (pista a 60 en Estándar, a 120 en Adaptable/Alto)
 * y se veían mezclados con parpadeo y etiquetas duplicadas.
 */
class Hz280Test {
    private val panel = listOf(10, 24, 30, 48, 60, 80, 120)

    private fun photo(mode: Hz250.HzMode) = Hz250.photoFor(
        mode, Hz250.presetRanges(mode, panel, 120)
    )

    @Test fun summaryIsThreeLinesWithoutDuplicates() {
        val lines = Hz250.summaryLines(photo(Hz250.HzMode.ADAPTABLE))
        assertEquals(
            listOf("Normal", "Ahorro", "Batería baja"),
            lines.map { it.first }
        )
        lines.forEach { assertEquals("60–120 Hz", it.second) }
        assertEquals(3, lines.map { it.first }.distinct().size)
    }

    @Test fun presetsSummaryEstandarAdaptableAlto() {
        Hz250.summaryLines(photo(Hz250.HzMode.ESTANDAR))
            .forEach { assertEquals("60 Hz", it.second) }
        Hz250.summaryLines(photo(Hz250.HzMode.ALTO))
            .forEach { assertEquals("120 Hz", it.second) }
        // Panel de 90: Alto fijo 90, Adaptable 60-90.
        val alto90 = Hz250.photoFor(
            Hz250.HzMode.ALTO,
            Hz250.presetRanges(Hz250.HzMode.ALTO, listOf(60, 90), 90)
        )
        Hz250.summaryLines(alto90)
            .forEach { assertEquals("90 Hz", it.second) }
    }

    @Test fun trackMaxNeverShrinksInEstandar() {
        // La pista es siempre el máximo del panel, en todo modo:
        // sin reescalado no hay parpadeo al cambiar de modo.
        assertEquals(120, Hz250.rangeTrackMaxHz(120))
        assertEquals(90, Hz250.rangeTrackMaxHz(90))
        assertEquals(120, Hz250.rangeTrackMaxHz(null))
        // El tope del modo va al valor, no a la pista.
        assertEquals(60, Hz250.modeValueCapHz(Hz250.HzMode.ESTANDAR, 120))
        assertEquals(120, Hz250.modeValueCapHz(Hz250.HzMode.ALTO, 120))
    }

    @Test fun rangeSliderChangesOnlyItsContextBothEnds() {
        val moved = Hz250.photoWithRange(
            photo(Hz250.HzMode.ADAPTABLE),
            Hz250.HzContext.AHORRO, minHz = 10, maxHz = 60,
            panelMaxHz = 120
        )
        assertEquals(Hz250.HzRange(60, 120), moved.ranges.normal)
        assertEquals(Hz250.HzRange(10, 60), moved.ranges.ahorro)
        assertEquals(Hz250.HzRange(60, 120), moved.ranges.bateriaBaja)
    }

    @Test fun rangeSliderNeverCrossesNorExceedsModeCap() {
        val estandar = Hz250.photoWithRange(
            photo(Hz250.HzMode.ESTANDAR),
            Hz250.HzContext.NORMAL, minHz = 120, maxHz = 120,
            panelMaxHz = 120
        )
        assertEquals(Hz250.HzRange(60, 60), estandar.ranges.normal)
        val crossed = Hz250.photoWithRange(
            photo(Hz250.HzMode.ADAPTABLE),
            Hz250.HzContext.NORMAL, minHz = 120, maxHz = 60,
            panelMaxHz = 120
        )
        assertTrue(crossed.ranges.normal.minHz <= crossed.ranges.normal.maxHz)
        assertEquals(60, crossed.ranges.normal.maxHz)
    }

    @Test fun controlOffRangeEditChangesNothing() {
        val off = photo(Hz250.HzMode.ADAPTABLE).copy(controlOn = false)
        val moved = Hz250.photoWithRange(
            off, Hz250.HzContext.NORMAL, 10, 60, panelMaxHz = 120
        )
        assertEquals(off, moved)
    }

    @Test fun controlOffReflectsSystemWithoutApplying() {
        val stored = Prefs(
            hzControlOn = false, hzModeCode = 2,
            hzNormalMin = 120, hzNormalMax = 120,
            hzSaverMin = 10, hzSaverMax = 60,
            hzLowMin = 10, hzLowMax = 60
        )
        val shown = Hz250.normalizedPhoto(
            stored, Hz250.HzMode.ESTANDAR, panel, 120
        )
        assertFalse(shown.controlOn)
        assertEquals(Hz250.HzMode.ESTANDAR, shown.mode)
        Hz250.summaryLines(shown)
            .forEach { assertEquals("60 Hz", it.second) }
    }

    @Test fun tappingActiveModeDoesNothing() {
        val on = photo(Hz250.HzMode.ADAPTABLE)
        assertFalse(
            Hz250.shouldApplyModeTap(
                on, Hz250.HzMode.ADAPTABLE, Hz250.HzMode.ADAPTABLE
            )
        )
        // Otro modo, control apagado o sistema en otro modo: aplica.
        assertTrue(
            Hz250.shouldApplyModeTap(
                on, Hz250.HzMode.ADAPTABLE, Hz250.HzMode.ALTO
            )
        )
        assertTrue(
            Hz250.shouldApplyModeTap(
                on.copy(controlOn = false),
                Hz250.HzMode.ADAPTABLE, Hz250.HzMode.ADAPTABLE
            )
        )
        assertTrue(
            Hz250.shouldApplyModeTap(
                on, Hz250.HzMode.ESTANDAR, Hz250.HzMode.ADAPTABLE
            )
        )
        // Sin lectura del sistema, el modo activo no se reescribe.
        assertFalse(
            Hz250.shouldApplyModeTap(on, null, Hz250.HzMode.ADAPTABLE)
        )
    }

    @Test fun lastTapSequenceEndsCoherent() {
        // Adaptable -> Estándar -> Alto -> Adaptable, como el
        // video: cada foto es el preset exacto de su modo.
        var current = photo(Hz250.HzMode.ADAPTABLE)
        for (mode in listOf(
            Hz250.HzMode.ESTANDAR, Hz250.HzMode.ALTO,
            Hz250.HzMode.ADAPTABLE, Hz250.HzMode.ESTANDAR
        )) {
            assertTrue(
                Hz250.shouldApplyModeTap(current, current.mode, mode)
            )
            current = photo(mode)
            val expected = when (mode) {
                Hz250.HzMode.ESTANDAR -> "60 Hz"
                Hz250.HzMode.ADAPTABLE -> "60–120 Hz"
                Hz250.HzMode.ALTO -> "120 Hz"
            }
            Hz250.summaryLines(current)
                .forEach { assertEquals(expected, it.second) }
        }
    }
}
