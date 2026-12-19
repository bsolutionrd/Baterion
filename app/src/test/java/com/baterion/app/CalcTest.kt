package com.baterion.app

import com.baterion.app.data.UpdateChecker
import com.baterion.app.domain.AppUsage
import com.baterion.app.domain.Calc
import com.baterion.app.domain.DrainVerdict
import com.baterion.app.domain.Tips
import com.baterion.app.domain.TipCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun healthPercentNeverExceeds100() {
        // Caso real de la 2.0.0: 5.022 mAh estimados sobre 4.900 originales.
        assertEquals(100.0, Calc.healthPercent(5022, 4900)!!, 0.001)
        assertTrue(Calc.healthPercentRaw(5022, 4900)!! > 100.0)
        val combined = Calc.combineHealth(listOf(5022), emptyList(), null, 4900)
        assertEquals(100.0, combined.percent!!, 0.001)
        assertTrue(combined.overCap)
    }

    @Test
    fun provisionalRejectedBelow80() {
        // Al 23% con contador 1.155 mAh la 2.0.0 extrapolaba a 102,5%.
        assertNull(Calc.provisionalCapacityMah(1155, 23))
        assertNull(Calc.provisionalCapacityMah(3000, 79))
        assertNull(Calc.provisionalCapacityMah(null, 90))
        val combined = Calc.combineHealth(
            emptyList(), emptyList(),
            Calc.provisionalCapacityMah(1155, 23), 4900
        )
        assertNull(combined.realMah)
        assertNull(combined.percent)
    }

    @Test
    fun provisionalAtHighLevel() {
        assertEquals(4800, Calc.provisionalCapacityMah(4320, 90))
        val combined = Calc.combineHealth(
            emptyList(), emptyList(),
            Calc.provisionalCapacityMah(4320, 90), 4900
        )
        assertEquals(98.0, combined.percent!!, 0.05)
        assertTrue(combined.provisional)
        assertTrue(combined.confidence.contains("provisional", ignoreCase = true))
        assertTrue(combined.confidence.contains("baja", ignoreCase = true))
    }

    @Test
    fun fullReadingsOutweighEstimates() {
        val combined = Calc.combineHealth(
            fullReadingsMah = listOf(4799, 4815, 4780),
            estimatesMah = listOf(4950),
            provisionalMah = null,
            capacityMah = 4900
        )
        assertEquals(4799, combined.realMah)
        assertEquals(97.9, combined.percent!!, 0.05)
        assertFalse(combined.provisional)
    }

    @Test
    fun confidenceLevels() {
        val provisionalOnly = Calc.combineHealth(emptyList(), emptyList(), 4800, 4900)
        assertTrue(provisionalOnly.confidence.contains("baja", ignoreCase = true))

        val oneFull = Calc.combineHealth(listOf(4815), emptyList(), null, 4900)
        assertTrue(oneFull.confidence.contains("media", ignoreCase = true))
        assertEquals(98.3, oneFull.percent!!, 0.05)

        val threeFull = Calc.combineHealth(listOf(4799, 4815, 4780), emptyList(), null, 4900)
        assertTrue(threeFull.confidence.contains("alta", ignoreCase = true))

        val none = Calc.combineHealth(emptyList(), emptyList(), null, 4900)
        assertNull(none.percent)
        assertTrue(none.confidence.contains("Sin datos", ignoreCase = true))
    }

    @Test
    fun chargeEstimateNeedsHighFinalLevel() {
        // Ganancia de 60 puntos pero termina al 65%: no vale.
        assertNull(Calc.chargeEstimateMah(250, 3100, 5, 65, 4900))
        // Misma ganancia terminando al 95%: válida.
        val est = Calc.chargeEstimateMah(1750, 4600, 35, 95, 4900)
        assertEquals(4750, est)
        // Ganancia pequeña aunque termine alto: no vale.
        assertNull(Calc.chargeEstimateMah(4000, 4700, 80, 96, 4900))
        // Resultado imposible (>105% de la capacidad): descartado.
        assertNull(Calc.chargeEstimateMah(100, 4900, 5, 95, 4900))
    }

    @Test
    fun updateManifestParsesAndCompares() {
        val json = """
            {
              "versionCode": 202,
              "versionName": "2.0.2",
              "url": "https://baterion.perezsystems.com/descargar.php",
              "notes": "Correcciones y mejoras."
            }
        """.trimIndent()
        val info = UpdateChecker.parse(json)!!
        assertEquals(202, info.versionCode)
        assertEquals("2.0.2", info.versionName)
        assertTrue(UpdateChecker.isNewer(info, 201))
        assertFalse(UpdateChecker.isNewer(info, 202))
        assertNull(UpdateChecker.parse("{}"))
        assertNull(UpdateChecker.parse(
            "{\"versionCode\": 202, \"versionName\": \"2.0.2\", " +
                "\"url\": \"http://ejemplo.com/app.apk\"}"
        ))
    }

    @Test
    fun manifestDeclaresUninstallPermissionAndQueries() {
        // Regresión 2.0.3: sin REQUEST_DELETE_PACKAGES el desinstalador del
        // sistema se cierra en silencio (Android 9+) y el botón Desinstalar
        // no hacía nada. El manifiesto debe declararlo, junto a los
        // <queries> de DELETE/UNINSTALL_PACKAGE.
        val manifest = listOf(
            java.io.File("src/main/AndroidManifest.xml"),
            java.io.File("app/src/main/AndroidManifest.xml")
        ).firstOrNull { it.exists() }?.readText()
            ?: error("No se encontró AndroidManifest.xml")
        assertTrue(manifest.contains(
            "android.permission.REQUEST_DELETE_PACKAGES"))
        assertTrue(manifest.contains("android.intent.action.DELETE"))
        assertTrue(manifest.contains("android.intent.action.UNINSTALL_PACKAGE"))
        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        // Alerta de límite con vibración en teléfono y reloj (2.0.5).
        assertTrue(manifest.contains("android.permission.VIBRATE"))
    }

    @Test
    fun chargeLimitFiresOncePerChargeSession() {
        // Al llegar al 80% elegido: dispara.
        assertTrue(Calc.shouldFireChargeLimit(
            enabled = true, charging = true, level = 80, limitPct = 80, firedAtPct = -1))
        // Ya avisado en esta carga: no repite aunque siga subiendo.
        assertFalse(Calc.shouldFireChargeLimit(
            enabled = true, charging = true, level = 85, limitPct = 80, firedAtPct = 80))
        // Antes del límite, sin cargar o desactivada: no dispara.
        assertFalse(Calc.shouldFireChargeLimit(
            enabled = true, charging = true, level = 79, limitPct = 80, firedAtPct = -1))
        assertFalse(Calc.shouldFireChargeLimit(
            enabled = true, charging = false, level = 90, limitPct = 80, firedAtPct = -1))
        assertFalse(Calc.shouldFireChargeLimit(
            enabled = false, charging = true, level = 90, limitPct = 80, firedAtPct = -1))
        // Subir el límite por encima del ya avisado rearma; bajarlo no repite.
        assertTrue(Calc.shouldFireChargeLimit(
            enabled = true, charging = true, level = 90, limitPct = 90, firedAtPct = 80))
        assertFalse(Calc.shouldFireChargeLimit(
            enabled = true, charging = true, level = 85, limitPct = 70, firedAtPct = 80))
    }

    @Test
    fun updateDownloadProgress() {
        assertEquals(0, UpdateChecker.progressPercent(0, 1000))
        assertEquals(50, UpdateChecker.progressPercent(500, 1000))
        assertEquals(100, UpdateChecker.progressPercent(1500, 1000))
        // Sin tamaño conocido: indeterminado.
        assertEquals(-1, UpdateChecker.progressPercent(500, -1))
    }
}
