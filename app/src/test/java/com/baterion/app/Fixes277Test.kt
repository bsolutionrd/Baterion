package com.baterion.app

import com.baterion.app.domain.Hz250
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.7.7: Samsung reescribe peak/min al cambiar el modo. */
class Fixes277Test {
    @Test fun modeWrittenBeforeRange() {
        val current = Hz250.HzSnapshot(2, 120f, 120f) // Alto
        val target = Hz250.presetTarget(Hz250.HzMode.ADAPTABLE, listOf(10,24,30,48,60,80,120), 120)
        assertEquals(Hz250.HzRange(60,120), target.range)
        val writes = Hz250.planWrites(current, target)
        assertEquals(Hz250.KEY_MODE, writes.first().key)
        assertTrue(writes.drop(1).all { it.key != Hz250.KEY_MODE })
    }
    @Test fun estandarPresetAll60() {
        val r = Hz250.presetRanges(Hz250.HzMode.ESTANDAR, listOf(10,24,30,48,60), 120)
        assertEquals(Hz250.HzRange(60,60), r.normal)
        assertEquals(Hz250.HzRange(60,60), r.ahorro)
        assertEquals(Hz250.HzRange(60,60), r.bateriaBaja)
    }
    @Test fun adaptableConfirmedDespiteSamsungMinNormalization() {
        val target = Hz250.presetTarget(Hz250.HzMode.ADAPTABLE, emptyList(), 120)
        // Samsung normaliza el mínimo a 10 en Adaptable: aplicado.
        assertTrue(Hz250.targetConfirmed(target, Hz250.HzSnapshot(1, 120f, 10f)))
        assertEquals("10–120 Hz", Hz250.actualRangeText(Hz250.HzSnapshot(1, 120f, 10f)))
        // Modo o tope distintos: no confirmado.
        assertFalse(Hz250.targetConfirmed(target, Hz250.HzSnapshot(2, 120f, 120f)))
        assertFalse(Hz250.targetConfirmed(target, Hz250.HzSnapshot(1, 60f, 60f)))
    }
    @Test fun restoreAlsoModeFirst() {
        val writes = Hz250.planRestore(
            Hz250.HzSnapshot(0, 60f, 60f), Hz250.HzSnapshot(1, 120f, 60f))
        assertEquals(Hz250.KEY_MODE, writes.first().key)
    }
}
