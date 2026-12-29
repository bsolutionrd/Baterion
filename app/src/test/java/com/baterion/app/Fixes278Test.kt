package com.baterion.app

import com.baterion.app.domain.Hz250
import com.baterion.app.domain.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.7.8: chip y sliders Hz cambian en el mismo frame al tocar. */
class Fixes278Test {
    private val alto = Prefs(
        hzControlOn = true, hzModeCode = 2,
        hzNormalMin = 120, hzNormalMax = 120,
        hzSaverMin = 120, hzSaverMax = 120,
        hzLowMin = 120, hzLowMax = 120
    )

    @Test fun optimisticEstandarAll60OverOldPrefs() {
        val ranges = Hz250.presetRanges(
            Hz250.HzMode.ESTANDAR, listOf(10, 24, 30, 48, 60, 80, 120), 120
        )
        val opt = Hz250.optimisticFor(Hz250.HzMode.ESTANDAR, ranges)
        val shown = Hz250.withOptimistic(alto, opt)
        // Chip + normal/ahorro/baja mín/máx: todo 60 al instante.
        assertEquals(0, shown.hzModeCode)
        assertEquals(60, shown.hzNormalMin); assertEquals(60, shown.hzNormalMax)
        assertEquals(60, shown.hzSaverMin); assertEquals(60, shown.hzSaverMax)
        assertEquals(60, shown.hzLowMin); assertEquals(60, shown.hzLowMax)
        assertTrue(shown.hzControlOn)
        // La emisión vieja no confirma el optimista: sigue mandando.
        assertFalse(Hz250.matchesOptimistic(alto, opt))
        assertTrue(Hz250.matchesOptimistic(shown, opt))
    }

    @Test fun optimisticAdaptableAndAlto() {
        val ad = Hz250.optimisticFor(
            Hz250.HzMode.ADAPTABLE,
            Hz250.presetRanges(Hz250.HzMode.ADAPTABLE, listOf(10, 24, 30, 48, 60, 80, 120), 120)
        )
        val shownAd = Hz250.withOptimistic(alto, ad)
        assertEquals(60, shownAd.hzNormalMin)
        assertEquals(120, shownAd.hzNormalMax)
        assertEquals(60, shownAd.hzSaverMin)
        assertEquals(60, shownAd.hzLowMin)
        val al = Hz250.optimisticFor(
            Hz250.HzMode.ALTO,
            Hz250.presetRanges(Hz250.HzMode.ALTO, emptyList(), 120)
        )
        assertEquals(120, Hz250.withOptimistic(shownAd, al).hzNormalMin)
    }

    @Test fun rollbackOptimisticRestoresPrevious() {
        val back = Hz250.optimisticFrom(alto)
        val estandar = Hz250.withOptimistic(
            alto,
            Hz250.optimisticFor(
                Hz250.HzMode.ESTANDAR,
                Hz250.presetRanges(Hz250.HzMode.ESTANDAR, listOf(10, 24, 30, 48, 60, 80, 120), 120)
            )
        )
        val restored = Hz250.withOptimistic(estandar, back)
        assertEquals(2, restored.hzModeCode)
        assertEquals(120, restored.hzNormalMin)
        assertTrue(Hz250.matchesOptimistic(restored, back))
    }

    @Test fun optimisticKeepsOtherPrefs() {
        val base = alto.copy(capacityMah = 4900, hzLowBatteryPct = 25)
        val shown = Hz250.withOptimistic(
            base,
            Hz250.optimisticFor(
                Hz250.HzMode.ESTANDAR,
                Hz250.presetRanges(Hz250.HzMode.ESTANDAR, listOf(10, 24, 30, 48, 60, 80, 120), 120)
            )
        )
        assertEquals(4900, shown.capacityMah)
        assertEquals(25, shown.hzLowBatteryPct)
    }
}
