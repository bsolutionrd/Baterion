package com.baterion.app

import com.baterion.app.domain.AppUsage
import com.baterion.app.domain.ChargeSessionInfo
import com.baterion.app.domain.Redesign270
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Redesign270Test {
    @Test fun csvHasHeaderAndRow() {
        val csv = Redesign270.chargeHistoryCsv(listOf(
            ChargeSessionInfo(0L, 3600000L, 20, 85, 25.0, 36.5, 4900)
        ))
        assertTrue(csv.startsWith("inicio,fin,desde_pct"))
        assertTrue(csv.contains(",20,85,60,25.0,36.5,4900"))
    }
    @Test fun csvEmptyOnlyHeader() {
        assertEquals(1, Redesign270.chargeHistoryCsv(emptyList()).trim().lines().size)
    }
    @Test fun appsCsvHasHeaderAndRow() {
        val csv = Redesign270.appsCsv(listOf(
            AppUsage("com.ejemplo", "Ejemplo", 60, 10, 0L, false, 5.5, 270)
        ))
        assertTrue(csv.startsWith("app,porcentaje_estimado"))
        assertTrue(csv.contains("\"Ejemplo\",5.5,270,60,10"))
    }
    @Test fun notificationExtraOnlyEnabledWithData() {
        assertEquals("", Redesign270.notificationExtra(false, 1.0, false, 500, false, 4.1, false, 60))
        val t = Redesign270.notificationExtra(true, 1.2, true, 500, true, 4.13, true, 90)
        assertTrue(t.contains("%/h")); assertTrue(t.contains("500 mA"))
        assertTrue(t.contains("V")); assertTrue(t.contains("Quedan"))
        assertEquals("", Redesign270.notificationExtra(true, null, true, null, true, null, true, null))
    }
}
