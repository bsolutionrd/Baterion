package com.baterion.app

import com.baterion.app.domain.AppUsage
import com.baterion.app.domain.Calc
import com.baterion.app.domain.DrainVerdict
import com.baterion.app.domain.Tips
import com.baterion.app.domain.TipCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalcTest {

    @Test
    fun healthPercentFromCounter() {
        assertEquals(98.3, Calc.healthPercent(4815, 4900)!!, 0.05)
        assertNull(Calc.healthPercent(0, 4900))
        assertNull(Calc.healthPercent(4815, 0))
    }

    @Test
    fun drainVerdictThresholds() {
        assertEquals(DrainVerdict.SIN_DATOS, Calc.drainVerdict(null))
        assertEquals(DrainVerdict.EXCELENTE, Calc.drainVerdict(0.2))
        assertEquals(DrainVerdict.NORMAL, Calc.drainVerdict(0.4))
        assertEquals(DrainVerdict.ALTO, Calc.drainVerdict(1.2))
        assertEquals(DrainVerdict.SEVERO, Calc.drainVerdict(4.7))
    }

    @Test
    fun perHourNeedsEnoughTime() {
        assertNull(Calc.perHour(100, 99, 3))
        assertEquals(2.0, Calc.perHour(100, 98, 60)!!, 0.001)
    }

    @Test
    fun careScorePenalties() {
        val score = Calc.careScore(
            charges = 33, chargesOver95 = 24, hoursAt100PerDay = 2.2,
            hotCharges = 15, maxTempC = 44.9, lowStartCharges = 4, longNightCharges = 12
        )
        assertTrue(score.score in 40..70)
        assertEquals("Podría mejorar", score.label)
        assertEquals(5, score.penalties.size)
    }

    @Test
    fun careScoreWithoutChargesIsHonest() {
        val score = Calc.careScore(0, 0, 0.0, 0, 0.0, 0, 0)
        assertEquals(0, score.charges)
        assertTrue(score.penalties.isEmpty())
    }

    @Test
    fun estimateAppsSharesUsedPercent() {
        val apps = listOf(
            AppUsage("a", "A", 60, 0, 0, false, 0.0, 0),
            AppUsage("b", "B", 60, 0, 0, false, 0.0, 0)
        )
        val est = Calc.estimateApps(apps, usedPercent = 40.0, capacityMah = 4900)
        assertEquals(20.0, est[0].estPercent, 0.001)
        assertEquals(980, est[0].estMah)
    }

    @Test
    fun fiftyTipsWithApprovedCounts() {
        assertEquals(50, Tips.all.size)
        assertEquals(19, Tips.all.count { it.category == TipCategory.AHORRAR })
        assertEquals(14, Tips.all.count { it.category == TipCategory.CUIDAR })
        assertEquals(9, Tips.all.count { it.category == TipCategory.PANTALLA })
        assertEquals(8, Tips.all.count { it.category == TipCategory.CARGA })
        assertEquals(50, Tips.all.map { it.id }.toSet().size)
    }
}
