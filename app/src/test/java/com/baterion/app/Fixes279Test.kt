package com.baterion.app

import com.baterion.app.domain.Hz250
import com.baterion.app.domain.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.7.9: foto única Hz coherente al abrir Mods. Caso del video:
 * chip Estándar naranja, sistema Adaptable 0–120, Control de Hz
 * apagado y Normal mínimo 120 (prefs incoherentes heredadas).
 */
class Fixes279Test {
    private val panel = listOf(10, 24, 30, 48, 60, 80, 120)

    private fun allRanges(photo: Hz250.HzPhoto) = listOf(
        photo.ranges.normal, photo.ranges.ahorro, photo.ranges.bateriaBaja
    )

    @Test fun controlOffReflectsSystemModeAndPreset() {
        // Lo guardado dice Estándar con todo a 120; el sistema
        // está en Adaptable y el control apagado: manda el sistema.
        val stored = Prefs(
            hzControlOn = false, hzModeCode = 0,
            hzNormalMin = 120, hzNormalMax = 120,
            hzSaverMin = 120, hzSaverMax = 120,
            hzLowMin = 120, hzLowMax = 120
        )
        val photo = Hz250.normalizedPhoto(
            stored, Hz250.HzMode.ADAPTABLE, panel, 120
        )
        assertEquals(Hz250.HzMode.ADAPTABLE, photo.mode)
        assertFalse(photo.controlOn)
        allRanges(photo).forEach {
            assertEquals(60, it.minHz)
            assertEquals(120, it.maxHz)
        }
    }

    @Test fun controlOffEstandarSystemShows60() {
        val stored = Prefs(
            hzControlOn = false, hzModeCode = 2,
            hzNormalMin = 120, hzNormalMax = 120,
            hzSaverMin = 60, hzSaverMax = 120,
            hzLowMin = 10, hzLowMax = 120
        )
        val photo = Hz250.normalizedPhoto(
            stored, Hz250.HzMode.ESTANDAR, panel, 120
        )
        assertEquals(Hz250.HzMode.ESTANDAR, photo.mode)
        allRanges(photo).forEach {
            assertEquals(60, it.minHz)
            assertEquals(60, it.maxHz)
        }
    }

    @Test fun controlOffAltoSystemShowsPanelFixed() {
        val stored = Prefs(hzControlOn = false, hzModeCode = 0)
        val photo = Hz250.normalizedPhoto(
            stored, Hz250.HzMode.ALTO, listOf(60, 90), 90
        )
        assertEquals(Hz250.HzMode.ALTO, photo.mode)
        allRanges(photo).forEach {
            assertEquals(90, it.minHz)
            assertEquals(90, it.maxHz)
        }
    }

    @Test fun controlOnEstandarWith120CorrectedTo60() {
        val stored = Prefs(
            hzControlOn = true, hzModeCode = 0,
            hzNormalMin = 120, hzNormalMax = 120,
            hzSaverMin = 120, hzSaverMax = 120,
            hzLowMin = 120, hzLowMax = 120
        )
        val photo = Hz250.normalizedPhoto(
            stored, Hz250.HzMode.ADAPTABLE, panel, 120
        )
        assertEquals(Hz250.HzMode.ESTANDAR, photo.mode)
        assertTrue(photo.controlOn)
        allRanges(photo).forEach {
            assertEquals(60, it.minHz)
            assertEquals(60, it.maxHz)
        }
        // La corrección se puede guardar tal cual.
        assertTrue(
            Hz250.matchesPhoto(Hz250.withPhoto(stored, photo), photo)
        )
    }

    @Test fun controlOnCoherentCustomRangesKept() {
        // Ahorro/baja personalizados más bajos se respetan.
        val stored = Prefs(
            hzControlOn = true, hzModeCode = 1,
            hzNormalMin = 60, hzNormalMax = 120,
            hzSaverMin = 10, hzSaverMax = 60,
            hzLowMin = 10, hzLowMax = 60
        )
        val photo = Hz250.normalizedPhoto(
            stored, Hz250.HzMode.ADAPTABLE, panel, 120
        )
        assertEquals(Hz250.HzMode.ADAPTABLE, photo.mode)
        assertEquals(Hz250.HzRange(60, 120), photo.ranges.normal)
        assertEquals(Hz250.HzRange(10, 60), photo.ranges.ahorro)
        assertEquals(Hz250.HzRange(10, 60), photo.ranges.bateriaBaja)
        assertTrue(Hz250.matchesPhoto(stored, photo))
    }

    @Test fun controlOnEstandarCustomLowKept() {
        val stored = Prefs(
            hzControlOn = true, hzModeCode = 0,
            hzNormalMin = 60, hzNormalMax = 60,
            hzSaverMin = 10, hzSaverMax = 60,
            hzLowMin = 10, hzLowMax = 60
        )
        val photo = Hz250.normalizedPhoto(
            stored, Hz250.HzMode.ESTANDAR, panel, 120
        )
        assertEquals(Hz250.HzRange(60, 60), photo.ranges.normal)
        assertEquals(Hz250.HzRange(10, 60), photo.ranges.ahorro)
    }

    @Test fun sliderNeverMakesEstandarShow120() {
        val photo = Hz250.photoFor(
            Hz250.HzMode.ESTANDAR,
            Hz250.presetRanges(Hz250.HzMode.ESTANDAR, panel, 120)
        )
        val moved = Hz250.photoWithSlider(
            photo, Hz250.HzContext.NORMAL, isMin = false,
            valueHz = 120, panelMaxHz = 120
        )
        assertEquals(60, moved.ranges.normal.maxHz)
        val movedMin = Hz250.photoWithSlider(
            photo, Hz250.HzContext.AHORRO, isMin = true,
            valueHz = 120, panelMaxHz = 120
        )
        assertEquals(60, movedMin.ranges.ahorro.minHz)
    }

    @Test fun sliderChangesOnlyItsOwnRange() {
        val photo = Hz250.photoFor(
            Hz250.HzMode.ADAPTABLE,
            Hz250.presetRanges(Hz250.HzMode.ADAPTABLE, panel, 120)
        )
        val moved = Hz250.photoWithSlider(
            photo, Hz250.HzContext.BATERIA_BAJA, isMin = false,
            valueHz = 60, panelMaxHz = 120
        )
        assertEquals(Hz250.HzRange(60, 120), moved.ranges.normal)
        assertEquals(Hz250.HzRange(60, 120), moved.ranges.ahorro)
        assertEquals(Hz250.HzRange(60, 60), moved.ranges.bateriaBaja)
        // El mínimo no cruza el máximo del mismo rango.
        val crossed = Hz250.photoWithSlider(
            moved, Hz250.HzContext.BATERIA_BAJA, isMin = true,
            valueHz = 120, panelMaxHz = 120
        )
        assertEquals(60, crossed.ranges.bateriaBaja.minHz)
    }

    @Test fun invalidStoredModeFallsBackCoherent() {
        val stored = Prefs(
            hzControlOn = true, hzModeCode = 99,
            hzNormalMin = 120, hzNormalMax = 120,
            hzSaverMin = 120, hzSaverMax = 120,
            hzLowMin = 120, hzLowMax = 120
        )
        val photo = Hz250.normalizedPhoto(stored, null, panel, 120)
        assertEquals(Hz250.HzMode.ADAPTABLE, photo.mode)
        allRanges(photo).forEach { assertTrue(it.minHz <= it.maxHz) }
    }
}
