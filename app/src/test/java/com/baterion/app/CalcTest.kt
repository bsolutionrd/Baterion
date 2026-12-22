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
    fun instantHealthFromFirstOpen() {
        // Calibración real S25+: capacidad real 4.799 mAh (97,9% de 4.900).
        // Al 23% el contador era ~1.155 mAh: lineal daba 102,5%; corregido
        // debe caer cerca de 97-99%, nunca sobre 100.
        val at23 = Calc.instantCapacityMah(1155, 23, 4900)
        assertTrue(at23 != null)
        val pct23 = Calc.healthPercent(at23!!, 4900)!!
        assertTrue(pct23 in 97.0..99.0)
        // Al 60% el contador era 2.928 mAh: corregido cerca de 97,9%.
        val at60 = Calc.instantCapacityMah(2928, 60, 4900)
        assertEquals(97.9, Calc.healthPercent(at60!!, 4900)!!, 0.5)
        // Nivel alto: casi sin corrección.
        val at90 = Calc.instantCapacityMah(4320, 90, 4900)
        assertEquals(97.6, Calc.healthPercent(at90!!, 4900)!!, 0.5)
        // Al 100% el contador es la capacidad misma.
        assertEquals(4815, Calc.instantCapacityMah(4815, 100, 4900))
        // Sin contador no hay número inventado.
        assertNull(Calc.instantCapacityMah(null, 50, 4900))
        assertNull(Calc.instantCapacityMah(0, 50, 4900))
        val combined = Calc.combineHealth(emptyList(), emptyList(), at23, 4900, "baja")
        assertTrue(combined.provisional)
        assertTrue(combined.percent!! in 97.0..99.0)
        assertTrue(combined.confidence.contains("inmediata", ignoreCase = true))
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
        assertTrue(provisionalOnly.confidence.contains("inmediata", ignoreCase = true))

        val oneFull = Calc.combineHealth(listOf(4815), emptyList(), null, 4900)
        assertTrue(oneFull.confidence.contains("media", ignoreCase = true))
        assertEquals(98.3, oneFull.percent!!, 0.05)

        val threeFull = Calc.combineHealth(listOf(4799, 4815, 4780), emptyList(), null, 4900)
        assertTrue(threeFull.confidence.contains("alta", ignoreCase = true))

        val none = Calc.combineHealth(emptyList(), emptyList(), null, 4900)
        assertNull(none.percent)
        assertTrue(none.confidence.contains("no expone el contador", ignoreCase = true))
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
        // Manifiesto viejo sin novedades: lista vacía, notes manda.
        assertTrue(info.changes.isEmpty())
    }

    @Test
    fun updateManifestParsesFullChanges() {
        val json = """
            {
              "versionCode": 208,
              "versionName": "2.0.8",
              "url": "https://baterion.perezsystems.com/descargar.php",
              "notes": "Resumen corto.",
              "changes": [
                "Primera novedad completa.",
                "Segunda, con «comillas» y acentos: batería.",
                ""
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parse(json)!!
        assertEquals("Resumen corto.", info.notes)
        assertEquals(2, info.changes.size)
        assertEquals("Primera novedad completa.", info.changes[0])
        assertEquals(
            "Segunda, con «comillas» y acentos: batería.", info.changes[1]
        )
    }

    @Test
    fun updateNotificationOncePerVersion() {
        val info = UpdateChecker.parse(
            "{\"versionCode\": 207, \"versionName\": \"2.0.7\", " +
                "\"url\": \"https://baterion.perezsystems.com/descargar.php\"}"
        )!!
        // Nueva y nunca avisada: notifica.
        assertTrue(UpdateChecker.shouldNotify(info, 206, 0, true))
        // Ya avisada esa misma versión: no repetir.
        assertFalse(UpdateChecker.shouldNotify(info, 206, 207, true))
        // Avisada una posterior: tampoco.
        assertFalse(UpdateChecker.shouldNotify(info, 206, 208, true))
        // Desactivado en Ajustes: no notifica.
        assertFalse(UpdateChecker.shouldNotify(info, 206, 0, false))
        // Ya instalada esa versión: no notifica.
        assertFalse(UpdateChecker.shouldNotify(info, 207, 0, true))
    }

    @Test
    fun updateBackgroundCheckDecision() {
        // Regresión 2.0.10: la notificación no llegaba. La decisión de la
        // comprobación en segundo plano no debe consumir el ciclo sin
        // avisar ni repetir la misma versión.
        fun info(code: Int) = UpdateChecker.parse(
            "{\"versionCode\": $code, \"versionName\": \"x\", " +
                "\"url\": \"https://baterion.perezsystems.com/descargar.php\"}"
        )!!
        val d = UpdateChecker::decideBackgroundCheck
        // Nueva y nunca avisada, fuera de la app: notifica.
        assertEquals(
            com.baterion.app.data.UpdateCheckDecision.NOTIFY,
            d(info(210), 209, 0, true, false)
        )
        // Misma versión ya notificada o descartada con «Ahora no»: no repetir.
        assertEquals(
            com.baterion.app.data.UpdateCheckDecision.DONE,
            d(info(210), 209, 210, true, false)
        )
        // Versión distinta posterior a una descartada: sí avisa.
        assertEquals(
            com.baterion.app.data.UpdateCheckDecision.NOTIFY,
            d(info(211), 209, 210, true, false)
        )
        // Dentro de la app: reintentar al salir, no consumir el ciclo.
        assertEquals(
            com.baterion.app.data.UpdateCheckDecision.RETRY,
            d(info(210), 209, 0, true, true)
        )
        // Sin red / manifiesto ilegible: reintentar, no esperar al ciclo.
        assertEquals(
            com.baterion.app.data.UpdateCheckDecision.RETRY,
            d(null, 209, 0, true, false)
        )
        // Desactivado en Ajustes: nada.
        assertEquals(
            com.baterion.app.data.UpdateCheckDecision.DONE,
            d(info(210), 209, 0, false, false)
        )
        // Ya instalada: nada.
        assertEquals(
            com.baterion.app.data.UpdateCheckDecision.DONE,
            d(info(210), 210, 0, true, false)
        )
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
    fun screenOnSecondsFromSystemEvents() {
        val min = 60_000L
        // Encendida 0-30, apagada 30-50, encendida 50-90: 70 min.
        // El primer evento es un apagado: venía encendida al desconectar.
        assertEquals(70 * 60L, Calc.screenOnSeconds(
            listOf(30 * min to false, 50 * min to true), 0L, 90 * min))
        // Hueco sin lecturas del monitor: los eventos cubren todo el tramo.
        // Encendida 10-170 dentro de 0-180 (caso S25+: 3 h reales).
        assertEquals(160 * 60L, Calc.screenOnSeconds(
            listOf(10 * min to true, 170 * min to false), 0L, 180 * min))
        // Sesión que cruza la desconexión con pantalla encendida todo el
        // tiempo y sin eventos: manda el estado actual.
        assertEquals(45 * 60L, Calc.screenOnSeconds(
            emptyList(), 0L, 45 * min, initialOn = true))
        assertEquals(0L, Calc.screenOnSeconds(
            emptyList(), 0L, 45 * min, initialOn = false))
        // Sin eventos ni estado conocido: no se inventa.
        assertEquals(null, Calc.screenOnSeconds(emptyList(), 0L, 45 * min))
        // Eventos repetidos del mismo estado no duplican.
        assertEquals(60 * 60L, Calc.screenOnSeconds(
            listOf(0L to true, 10 * min to true, 60 * min to false, 70 * min to false),
            0L, 90 * min))
        // Eventos fuera de la ventana se ignoran; desordenados se ordenan.
        assertEquals(30 * 60L, Calc.screenOnSeconds(
            listOf(80 * min to false, -10 * min to true, 50 * min to true, 200 * min to true),
            0L, 80 * min))
        // Sigue encendida al final: cuenta hasta ahora.
        assertEquals(25 * 60L, Calc.screenOnSeconds(
            listOf(5 * min to true), 0L, 30 * min))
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
