package com.baterion.app

import com.baterion.app.data.UpdateChecker
import com.baterion.app.domain.AppUsage
import com.baterion.app.domain.Calc
import com.baterion.app.domain.ChargeSessionInfo
import com.baterion.app.domain.ChargerVerdict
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
    fun updateExitNotificationAndBannerLimit() {
        // Regresión 2.1.1: vio el aviso dentro de la app sin notificación
        // previa; al salir sin actualizar ni «Ahora no» debe avisar fuera,
        // sin repetir la misma versión ya notificada/descartada.
        val f = UpdateChecker::shouldScheduleExitNotification
        assertTrue(f(300, 0, true))
        assertFalse(f(300, 300, true))
        assertFalse(f(300, 301, true))
        assertTrue(f(301, 300, true))
        assertFalse(f(300, 0, false))
        assertFalse(f(0, 0, true))
        // El banner limita la lista de novedades para que los botones
        // queden siempre visibles (con 10 novedades tapaba la pantalla).
        assertEquals(
            240,
            com.baterion.app.ui.components.UPDATE_CHANGES_MAX_HEIGHT_DP
        )
    }

    @Test
    fun updateMonitorCheckDecision() {
        // Regresión 2.1.2: fuera de la app no llegaba la notificación
        // porque solo se dependía de WorkManager, diferible por Android.
        // El monitor comprueba cada ~30 min y notifica una vez por versión.
        fun info(code: Int) = UpdateChecker.parse(
            "{\"versionCode\": $code, \"versionName\": \"x\", " +
                "\"url\": \"https://baterion.perezsystems.com/descargar.php\"}"
        )!!
        val d = UpdateChecker::decideMonitorCheck
        val notify = com.baterion.app.data.UpdateCheckDecision.NOTIFY
        val retry = com.baterion.app.data.UpdateCheckDecision.RETRY
        val done = com.baterion.app.data.UpdateCheckDecision.DONE
        // Monitor detecta fuera de la app, con conexión: notifica.
        assertEquals(notify, d(info(302), 301, 0, true, false, true))
        // Dentro de la app manda el banner: no notifica.
        assertEquals(done, d(info(302), 301, 0, true, true, true))
        // Misma versión ya notificada o descartada con «Ahora no»: no repite.
        assertEquals(done, d(info(302), 301, 302, true, false, true))
        // Versión distinta posterior a una descartada: sí avisa.
        assertEquals(notify, d(info(303), 301, 302, true, false, true))
        // Desactivado en Ajustes: no notifica.
        assertEquals(done, d(info(302), 301, 0, false, false, true))
        // Sin conexión o manifiesto ilegible: reintentar en pocos minutos.
        assertEquals(retry, d(info(302), 301, 0, true, false, false))
        assertEquals(retry, d(null, 301, 0, true, false, true))
        // Ya instalada: nada.
        assertEquals(done, d(info(302), 302, 0, true, false, true))
    }

    @Test
    fun updateImmediacyAndDiagnostic() {
        // Regresión 2.1.5: inmediatez máxima sin push. El monitor
        // comprueba en cada tick (~1 minuto) y reintenta al minuto; el manifiesto
        // se pide sin caché y el diagnóstico dice hora/resultado.
        assertEquals(60_000L, UpdateChecker.MONITOR_CHECK_INTERVAL_MS)
        assertEquals(60_000L, UpdateChecker.MONITOR_RETRY_MS)
        assertEquals(
            "https://baterion.perezsystems.com/update.json?t=12345",
            UpdateChecker.manifestUrl(12345L)
        )
        fun info(code: Int, name: String) = UpdateChecker.parse(
            "{\"versionCode\": $code, \"versionName\": \"$name\", " +
                "\"url\": \"https://baterion.perezsystems.com/descargar.php\"}"
        )!!
        assertEquals(
            "versión 2.1.4 disponible",
            UpdateChecker.checkResultText(info(304, "2.1.4"), 303)
        )
        assertEquals(
            "sin actualización (última: 2.1.4)",
            UpdateChecker.checkResultText(info(304, "2.1.4"), 304)
        )
        assertEquals(
            "sin conexión o manifiesto ilegible",
            UpdateChecker.checkResultText(null, 303)
        )
        // Fuera de la app con la nueva versión: notifica; la misma ya
        // avisada no se repite y una posterior sí.
        val d = UpdateChecker::decideMonitorCheck
        val notify = com.baterion.app.data.UpdateCheckDecision.NOTIFY
        val done = com.baterion.app.data.UpdateCheckDecision.DONE
        assertEquals(notify, d(info(304, "2.1.4"), 303, 303, true, false, true))
        assertEquals(done, d(info(304, "2.1.4"), 303, 304, true, false, true))
        assertEquals(notify, d(info(305, "2.1.5"), 304, 304, true, false, true))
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
        assertTrue(manifest.contains("android.permission.WRITE_SECURE_SETTINGS"))
        // Comprobación del monitor solo con conexión (2.1.2).
        assertTrue(manifest.contains(
            "android.permission.ACCESS_NETWORK_STATE"))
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
    @Test
    fun predictionFromRealSessionRate() {
        val hour = 3600_000L
        val base = 1_700_000_000_000L
        // Desconectó al 100% hace 2 h y va al 80%: 10 %/h, quedan 8 h.
        val pred = Calc.prediction(
            level = 80, unplugLevel = 100, unplugTime = base,
            now = base + 2 * hour, charging = false
        )!!
        assertEquals(10.0, pred.ratePerHour, 0.001)
        assertEquals(8.0, pred.hoursLeft, 0.001)
        assertEquals(base + 10 * hour, pred.emptyAt)
        // Sin datos suficientes no hay hora inventada.
        assertNull(Calc.prediction(99, 100, base, base + 10 * 60_000L, false))
        assertNull(Calc.prediction(98, 100, base, base + 2 * hour, true))
        assertNull(Calc.prediction(100, 100, base, base + 2 * hour, false))
        // Sin desconexión registrada (0) tampoco.
        assertNull(Calc.prediction(80, 100, 0L, base, false))
    }

    @Test
    fun travelEstimateReachesOrNot() {
        // 80% a 10 %/h durante 4 h: queda 40%, llega sobrado.
        val ok = Calc.travelEstimate(80, 4.0, 10.0)!!
        assertTrue(ok.reaches)
        assertFalse(ok.tight)
        assertEquals(40.0, ok.projectedLevel, 0.001)
        assertEquals(20.0, ok.maxRatePerHour, 0.001)
        // 30% a 10 %/h durante 4 h: no llega; máximo 7,5 %/h.
        val no = Calc.travelEstimate(30, 4.0, 10.0)!!
        assertFalse(no.reaches)
        assertEquals(7.5, no.maxRatePerHour, 0.001)
        // Justo: queda 10%.
        assertTrue(Calc.travelEstimate(50, 4.0, 10.0)!!.tight)
        // Sin ritmo típico no se inventa.
        assertNull(Calc.travelEstimate(80, 4.0, null))
        assertEquals(9.0, Calc.typicalRatePerHour(listOf(8.0, 10.0, 9.0))!!, 0.001)
        assertNull(Calc.typicalRatePerHour(emptyList()))
    }

    @Test
    fun monthlyHealthSeparatesFirmFromEstimated() {
        fun at(year: Int, month: Int, day: Int): Long =
            java.util.Calendar.getInstance().apply {
                set(year, month - 1, day, 12, 0, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
        val months = Calc.monthlyHealth(
            listOf(
                Triple(at(2026, 11, 5), 98.0, true),
                Triple(at(2026, 11, 20), 97.0, true),
                Triple(at(2026, 11, 21), 99.0, false),
                Triple(at(2026, 12, 2), 96.5, false)
            )
        )
        assertEquals(2, months.size)
        assertEquals(97.5, months[0].firmPercent!!, 0.001)
        assertEquals(2, months[0].firmCount)
        assertEquals(99.0, months[0].estimatedPercent!!, 0.001)
        assertNull(months[1].firmPercent)
        assertEquals(96.5, months[1].estimatedPercent!!, 0.001)
    }

    private fun charge(
        from: Int, to: Int, minutes: Long, watts: Double, temp: Double
    ) = ChargeSessionInfo(
        start = 0L, end = minutes * 60_000L, fromLevel = from, toLevel = to,
        maxWatts = watts, maxTempC = temp, estCapacityMah = null
    )

    @Test
    fun chargerVerdictAgainstOwnHistory() {
        val history = listOf(
            charge(20, 90, 60, 25.0, 36.0),
            charge(30, 95, 65, 24.0, 37.0),
            charge(10, 85, 70, 26.0, 36.5)
        )
        // Como siempre.
        assertEquals(
            ChargerVerdict.NORMAL,
            Calc.chargerAssessment(true, 50, 22.0, 36.0, 60.0, history).verdict
        )
        // Mucho más lento en la zona buena (20-70%).
        assertEquals(
            ChargerVerdict.LENTO,
            Calc.chargerAssessment(true, 50, 8.0, 36.0, 20.0, history).verdict
        )
        // Caliente de verdad.
        assertEquals(
            ChargerVerdict.CALIENTE,
            Calc.chargerAssessment(true, 50, 22.0, 43.0, 60.0, history).verdict
        )
        // Lento y caliente.
        assertEquals(
            ChargerVerdict.LENTO_Y_CALIENTE,
            Calc.chargerAssessment(true, 50, 8.0, 43.0, 20.0, history).verdict
        )
        // Sobre el 70% la potencia baja por protección: no acusa.
        assertEquals(
            ChargerVerdict.FUERA_DE_ZONA,
            Calc.chargerAssessment(true, 85, 8.0, 36.0, null, history).verdict
        )
        // Sin historial no se acusa a ningún cargador.
        assertEquals(
            ChargerVerdict.SIN_HISTORIAL,
            Calc.chargerAssessment(true, 50, 8.0, 43.0, 20.0, history.take(1)).verdict
        )
        assertEquals(
            ChargerVerdict.NO_CARGANDO,
            Calc.chargerAssessment(false, 50, null, 36.0, null, history).verdict
        )
    }

    @Test
    fun morningSummaryOncePerNight() {
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, 11, 22, 5, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val nightEnd = cal.timeInMillis
        val at7 = nightEnd + 90 * 60_000L
        // Pantalla apagada antes de la hora elegida: espera.
        assertFalse(Calc.shouldFireMorningSummary(true, false, nightEnd, nightEnd, 7))
        // A la hora elegida llega aunque siga apagada.
        assertTrue(Calc.shouldFireMorningSummary(true, false, nightEnd, at7, 7))
        // Primer desbloqueo: llega ya.
        assertTrue(Calc.shouldFireMorningSummary(true, true, nightEnd, nightEnd, 7))
        // Sin pendiente no repite.
        assertFalse(Calc.shouldFireMorningSummary(false, true, nightEnd, at7, 7))
        val text = Calc.morningSummaryText(90, 82, 480, 1.0)
        assertTrue(text.contains("8 puntos"))
        assertTrue(text.contains("1,0 %/h"))
        assertTrue(text.contains("alto", ignoreCase = true))
    }

    @Test
    fun abnormalDrainAlertWithoutLoop() {
        val hour = 3600_000L
        val base = 1_700_000_000_000L
        // 2 h apagado, bajó 5 puntos: 2,5 %/h sostenido, avisa.
        assertTrue(Calc.shouldFireAbnormalDrain(
            enabled = true, charging = false, screenOn = false,
            episodeStart = base, episodeStartLevel = 90, level = 85,
            now = base + 2 * hour, lastFiredEpisodeStart = -1L, lastFiredAt = 0L
        ))
        // Mismo episodio ya avisado: no repite.
        assertFalse(Calc.shouldFireAbnormalDrain(
            enabled = true, charging = false, screenOn = false,
            episodeStart = base, episodeStartLevel = 90, level = 80,
            now = base + 3 * hour, lastFiredEpisodeStart = base,
            lastFiredAt = base + 2 * hour
        ))
        // Episodio nuevo pero hace menos de 6 h del último aviso: espera.
        assertFalse(Calc.shouldFireAbnormalDrain(
            enabled = true, charging = false, screenOn = false,
            episodeStart = base + 3 * hour, episodeStartLevel = 80, level = 75,
            now = base + 5 * hour, lastFiredEpisodeStart = base,
            lastFiredAt = base + 2 * hour
        ))
        // Drenaje normal, cargando, pantalla encendida o desactivada: no.
        assertFalse(Calc.shouldFireAbnormalDrain(
            true, false, false, base, 90, 89, base + 2 * hour, -1L, 0L))
        assertFalse(Calc.shouldFireAbnormalDrain(
            true, true, false, base, 90, 85, base + 2 * hour, -1L, 0L))
        assertFalse(Calc.shouldFireAbnormalDrain(
            true, false, true, base, 90, 85, base + 2 * hour, -1L, 0L))
        assertFalse(Calc.shouldFireAbnormalDrain(
            false, false, false, base, 90, 85, base + 2 * hour, -1L, 0L))
        // Poco tiempo o pocos puntos: ruido, no avisa.
        assertFalse(Calc.shouldFireAbnormalDrain(
            true, false, false, base, 90, 88, base + 30 * 60_000L, -1L, 0L))
    }

    @Test
    fun wakelockDumpParsingIsRealOnly() {
        val dump = """
            UID u0a123:
              Wake lock *alarm*: 1m 2s 345ms realtime (12 times) wakeups=3
              Wake lock WifiSuspend realtime=2h 3m 4s (5 times)
            UID 1000:
              Wake lock *job*/com.example realtime=30s (2 times)
              PARTIAL_WAKE_LOCK 'AudioMix' ACQ=-1s (uid=1041 pid=123)
            sin wakelocks aqui
        """.trimIndent()
        val locks = Calc.parseWakelocks(dump)
        assertEquals(4, locks.size)
        // Ordenados por duración: WifiSuspend primero.
        assertEquals("WifiSuspend", locks[0].name)
        assertEquals((2 * 3600 + 3 * 60 + 4) * 1000L, locks[0].durationMs)
        assertEquals(5, locks[0].count)
        assertEquals("u0a123", locks[0].owner)
        assertEquals(62345L, locks[1].durationMs)
        assertTrue(locks.any { it.name == "AudioMix" && it.durationMs == null })
        // Sin líneas reales, lista vacía: nada inventado.
        assertTrue(Calc.parseWakelocks("").isEmpty())
        assertTrue(Calc.parseWakelocks("Statistics since last charge").isEmpty())
    }

    @Test
    fun forgottenAppSizeFormatting() {
        assertEquals("tamaño no disponible", Calc.fmtSize(0))
        assertEquals("512 KB", Calc.fmtSize(512L * 1024))
        assertEquals("1,5 MB", Calc.fmtSize(1536L * 1024))
        assertEquals("2,0 GB", Calc.fmtSize(2L * 1024 * 1024 * 1024))
    }


    @Test
    fun sessionReconciliationAfterNightCharge() {
        // Enchufado aunque Samsung pare de cargar en el límite: manda el
        // enchufe, la sesión de uso no arranca hasta desconectar de verdad.
        assertEquals(Calc.SessionTransition.PLUGGED_IN,
            Calc.sessionTransition(false, true, 40, 41))
        assertEquals(Calc.SessionTransition.NONE,
            Calc.sessionTransition(true, true, 99, 100))
        assertEquals(Calc.SessionTransition.UNPLUGGED,
            Calc.sessionTransition(true, false, 100, 100))
        // Carga nocturna completa con el monitor muerto: guardado con
        // batería al 35% y al despertar con batería al 96%: ciclo perdido.
        assertEquals(Calc.SessionTransition.MISSED_CHARGE_CYCLE,
            Calc.sessionTransition(false, false, 35, 96))
        // Desconexión con el monitor muerto: guardado enchufado, ahora no.
        assertEquals(Calc.SessionTransition.UNPLUGGED,
            Calc.sessionTransition(true, false, 80, 78))
        // Sesión normal: bajando o ruido del medidor de 1-2 puntos, sin cambios.
        assertEquals(Calc.SessionTransition.NONE,
            Calc.sessionTransition(false, false, 60, 58))
        assertEquals(Calc.SessionTransition.NONE,
            Calc.sessionTransition(false, false, 60, 62))
        assertEquals(Calc.SessionTransition.NONE,
            Calc.sessionTransition(false, false, -1, 60))
    }

    @Test
    fun damagedSessionRepairFromSamples() {
        val hour = 3600_000L
        val t0 = 1_700_000_000_000L
        // Caso del usuario: «desconectado» a las 22:32 al 100%, meseta al
        // 100% toda la noche enchufado y caída a 60% por la mañana.
        val plateau = (1..10).map { t0 + it * hour to 100 } +
            listOf(t0 + 11 * hour to 92, t0 + 12 * hour to 75)
        assertEquals((t0 + 10 * hour) to 100,
            Calc.sessionRepairStart(plateau, t0, 100, 60))
        // Subida dentro de la sesión: carga no vista, inicio en el pico.
        val rise = listOf(
            t0 + hour to 50, t0 + 2 * hour to 45,
            t0 + 5 * hour to 90, t0 + 6 * hour to 95,
            t0 + 8 * hour to 80
        )
        assertEquals((t0 + 6 * hour) to 95,
            Calc.sessionRepairStart(rise, t0, 55, 70))
        // Sesión sana bajando: no se toca.
        val healthy = (1..6).map { t0 + it * hour to (100 - it * 3) }
        assertEquals(null, Calc.sessionRepairStart(healthy, t0, 100, 82))
        // Meseta corta (uso normal al 100% un rato): no se toca.
        val shortPlateau = listOf(t0 + hour to 100, t0 + 2 * hour to 99,
            t0 + 3 * hour to 90)
        assertEquals(null, Calc.sessionRepairStart(shortPlateau, t0, 100, 85))
        // Sin muestras: nada inventado.
        assertEquals(null, Calc.sessionRepairStart(emptyList(), t0, 100, 60))
    }

    @Test
    fun uninstallRefreshAndHonestMessage() {
        // Solo se afirma si el paquete ya no existe; cancelada = silencio.
        assertEquals("OKX desinstalada.", Calc.uninstallOutcomeMessage("OKX", false))
        assertEquals(null, Calc.uninstallOutcomeMessage("OKX", true))
        // La app desinstalada sale de la lista al instante, las demás quedan.
        val list = listOf("com.okx" to 1, "com.binance" to 2)
        assertEquals(listOf("com.binance" to 2),
            Calc.withoutPackage(list, "com.okx") { it.first })
        assertEquals(list, Calc.withoutPackage(list, "com.otra") { it.first })
    }

    @Test
    fun chargeLimitThresholdsAndPassThrough() {
        assertEquals(Triple(85, 80, 85), Calc.validChargeThresholds(85, 80, 85))
        // Recarga nunca por encima del máximo; rangos 40-100 y 20-100.
        assertEquals(Triple(70, 70, 20), Calc.validChargeThresholds(70, 90, 5))
        assertEquals(Triple(40, 40, 100), Calc.validChargeThresholds(10, 10, 200))
        assertTrue(Calc.passThroughShouldEnable(true, true, 85, 85))
        assertTrue(!Calc.passThroughShouldEnable(true, true, 84, 85))
        assertTrue(!Calc.passThroughShouldEnable(true, false, 90, 85))
        assertTrue(!Calc.passThroughShouldEnable(false, true, 90, 85))
    }

    @Test
    fun passThroughManualThreshold274() {
        // Umbral MANUAL (2.7.4): Baterion no lo iguala al límite ni
        // lo migra. 70% con límite 85% se queda en 70%; 50% en 50%;
        // 100% con límite 85% también se respeta (solo se avisa).
        assertEquals(70, Calc.clampPassThroughPct(70, true, 85))
        assertEquals(50, Calc.clampPassThroughPct(50, true, 85))
        assertEquals(100, Calc.clampPassThroughPct(100, true, 85))
        assertEquals(85, Calc.clampPassThroughPct(85, true, 85))
        assertEquals(20, Calc.clampPassThroughPct(10, true, 85))
        assertEquals(70, Calc.effectivePassThroughPct(70, true, 85, 80))
        assertEquals(
            Triple(85, 80, 70),
            Calc.validChargeThresholds(85, 80, 70, limitOn = true)
        )
        // Decisión: bajo el umbral manual, apagado y carga normal;
        // al llegar, activo. Con umbral 70% y nivel 81% está activo
        // porque ya pasó su umbral: se queda ahí, no carga más.
        assertTrue(!Calc.passThroughDecision(
            true, true, 69, 70, true, 85))
        assertTrue(Calc.passThroughDecision(
            true, true, 70, 70, true, 85))
        assertTrue(Calc.passThroughDecision(
            true, true, 81, 70, true, 85))
        assertTrue(!Calc.passThroughDecision(
            true, true, 49, 50, false, 85))
        assertTrue(Calc.passThroughDecision(
            true, true, 50, 50, false, 85))
        // Si el usuario pone umbral 85% = límite 85%: carga normal
        // hasta 85% y ahí omite.
        assertTrue(!Calc.passThroughDecision(
            true, true, 84, 85, true, 85))
        assertTrue(Calc.passThroughDecision(
            true, true, 85, 85, true, 85))
        // Desenchufado o desactivado: apagado. Juego/cine también
        // esperan al umbral manual. Calor pausa a propósito.
        assertTrue(!Calc.passThroughDecision(
            true, false, 90, 85, true, 85))
        assertTrue(!Calc.passThroughDecision(
            false, true, 90, 85, true, 85))
        assertTrue(!Calc.passThroughDecision(
            false, true, 60, 85, true, 85, gameCinema = true))
        assertTrue(Calc.passThroughDecision(
            false, true, 85, 85, true, 85, gameCinema = true))
        assertTrue(Calc.passThroughDecision(
            false, true, 60, 85, true, 85, heatPaused = true))
        assertTrue(!Calc.passThroughDecision(
            false, false, 60, 85, true, 85, heatPaused = true))
        // Aviso sin cambiar nada: bajo el límite se queda en el
        // umbral; sobre el límite nunca llegaría; igual, sin aviso.
        val bajo = Calc.passThroughThresholdWarning(70, true, 85)!!
        assertTrue(bajo.contains("70%") && bajo.contains("85%"))
        assertTrue(bajo.contains("pon el umbral en 85% tú mismo"))
        val sobre = Calc.passThroughThresholdWarning(100, true, 85)!!
        assertTrue(sobre.contains("nunca llegaría"))
        assertEquals(null, Calc.passThroughThresholdWarning(85, true, 85))
        assertEquals(null, Calc.passThroughThresholdWarning(50, false, 85))
        // Texto de espera con el umbral manual.
        assertTrue(
            Calc.passThroughWaitingText(81, 85)
                .startsWith("Cargando normal hasta 85%")
        )
    }

    @Test
    fun passThroughActiveOnlyWithReadback273() {
        // «Activo» solo con lectura de vuelta pass_through == 1 y
        // enchufado; sin eso nunca se afirma que omite la batería.
        assertEquals(
            Calc.PassThroughStatus.ACTIVE,
            Calc.passThroughStatus(true, true, 85, 85, 1, true)
        )
        // Un 1 por debajo del umbral manual no es «activo»: carga
        // normal hasta el umbral y el monitor lo apaga (2.7.4).
        assertEquals(
            Calc.PassThroughStatus.WAITING_LEVEL,
            Calc.passThroughStatus(true, true, 80, 85, 1, true)
        )
        assertEquals(
            Calc.PassThroughStatus.BLOCKED,
            Calc.passThroughStatus(true, true, 90, 85, 0, true)
        )
        assertEquals(
            Calc.PassThroughStatus.BLOCKED,
            Calc.passThroughStatus(true, true, 90, 85, null, true)
        )
        assertEquals(
            Calc.PassThroughStatus.NO_PERMISSION,
            Calc.passThroughStatus(true, true, 90, 85, 0, false)
        )
        // Desenchufado no se afirma activo aunque quede un 1 viejo.
        assertEquals(
            Calc.PassThroughStatus.WAITING_PLUG,
            Calc.passThroughStatus(true, false, 90, 85, 1, true)
        )
        // Corriente: se muestra si existe; si no, no se inventa.
        assertEquals(
            "Corriente a la batería ahora: 0 mA; cerca de 0 es lo " +
                "esperado en este modo.",
            Calc.passThroughCurrentText(0)
        )
        assertEquals(null, Calc.passThroughCurrentText(null))
    }

    @Test
    fun chargeLimitReapplyAndPassThroughStatus() {
        // Sistema sin el límite (Samsung lo reinició): reaplicar.
        assertTrue(Calc.chargeLimitNeedsReapply(true, 0, 85, 85, 85, 85, true))
        assertTrue(Calc.chargeLimitNeedsReapply(true, 1, 95, 85, 85, 85, true))
        assertTrue(Calc.chargeLimitNeedsReapply(true, null, null, null, 85, 85, true))
        assertTrue(Calc.chargeLimitNeedsReapply(true, 1, 85, 80, 85, 85, true))
        // Sistema ya con los valores guardados: no tocar nada.
        assertTrue(!Calc.chargeLimitNeedsReapply(true, 1, 85, 85, 85, 85, true))
        // Sin aplicar recarga, su valor no obliga a reaplicar.
        assertTrue(!Calc.chargeLimitNeedsReapply(true, 1, 85, 80, 85, 85, false))
        // Desactivado por el usuario: nunca reaplicar.
        assertTrue(!Calc.chargeLimitNeedsReapply(false, 0, 100, 100, 85, 85, true))
        assertTrue(!Calc.chargeLimitNeedsReapply(false, null, null, null, 85, 85, true))

        // Modo de paso: el caso de la captura, 43% con umbral 85%.
        assertEquals(
            Calc.PassThroughStatus.WAITING_LEVEL,
            Calc.passThroughStatus(true, true, 43, 85, 0, true)
        )
        assertEquals(
            Calc.PassThroughStatus.ACTIVE,
            Calc.passThroughStatus(true, true, 85, 85, 1, true)
        )
        assertEquals(
            Calc.PassThroughStatus.DISABLED,
            Calc.passThroughStatus(false, true, 90, 85, 0, true)
        )
        assertEquals(
            Calc.PassThroughStatus.WAITING_PLUG,
            Calc.passThroughStatus(true, false, 90, 85, 0, true)
        )
        // Enchufado sobre el umbral y el sistema no lo activó.
        assertEquals(
            Calc.PassThroughStatus.BLOCKED,
            Calc.passThroughStatus(true, true, 90, 85, 0, true)
        )
        assertEquals(
            Calc.PassThroughStatus.NO_PERMISSION,
            Calc.passThroughStatus(true, true, 90, 85, 0, false)
        )
    }

    @Test
    fun heatPocketNewAppAndEta() {
        assertTrue(Calc.shouldFireHeatCharge(true, true, 40.1, false))
        assertTrue(!Calc.shouldFireHeatCharge(true, true, 40.0, false))
        assertTrue(!Calc.shouldFireHeatCharge(true, true, 42.0, true))
        assertTrue(!Calc.shouldFireHeatCharge(true, false, 42.0, false))
        val now = 1_000_000_000L
        assertTrue(Calc.pocketShouldAlert(true, true, true, now - 61_000, now, 0))
        assertTrue(!Calc.pocketShouldAlert(true, true, true, now - 30_000, now, 0))
        assertTrue(!Calc.pocketShouldAlert(true, false, true, now - 61_000, now, 0))
        assertTrue(!Calc.pocketShouldAlert(true, true, true, now - 61_000, now, now - 60_000))
        assertTrue(Calc.newAppDraining(now - 24L * 3600_000, now, 180))
        assertTrue(!Calc.newAppDraining(now - 24L * 3600_000, now, 60))
        assertTrue(!Calc.newAppDraining(now - 10L * 24 * 3600_000, now, 600))
        // ETA: 40 puntos a 80 %/h = 30 min; ya en objetivo = 0; sin datos = null.
        assertEquals(30L, Calc.chargeEtaMinutes(45, 85, 80.0, null, 0.0, 4900, null))
        assertEquals(0L, Calc.chargeEtaMinutes(85, 85, 80.0, null, 0.0, 4900, null))
        assertEquals(null, Calc.chargeEtaMinutes(45, 85, null, null, 0.0, 4900, null))
        assertTrue((Calc.chargeEtaMinutes(45, 85, null, 25.0, 9.0, 4900, null) ?: 0) > 0)
    }

    @Test
    fun cyclesOutlookAndNightSuspect() {
        val now = 1_800_000_000_000L
        val since = now - 100L * 24 * 3600_000
        val o = Calc.cyclesOutlook(95.0, 100.0, since, now)!!
        // 1 ciclo/día, desgaste 0,05/ciclo: 15 puntos = 300 ciclos = 300 días.
        assertEquals(now + 300L * 24 * 3600_000, o.below80At)
        assertEquals(null, Calc.cyclesOutlook(null, 100.0, since, now))
        assertEquals(null, Calc.cyclesOutlook(95.0, 0.0, since, now))
        assertEquals(null, Calc.cyclesOutlook(100.0, 10.0, since, now)?.below80At)
        val apps = listOf(
            com.baterion.app.domain.AppUsage("a", "A", 10, 30, 0, false, 0.0, 0),
            com.baterion.app.domain.AppUsage("b", "B", 5, 90, 0, false, 0.0, 0)
        )
        assertEquals("B", Calc.nightSuspect(apps)?.label)
        assertEquals(null, Calc.nightSuspect(emptyList()))
    }
    @Test
    fun scheduleChargerAndEffectiveLimit() {
        // Horario que cruza medianoche: noche 22→7.
        assertTrue(Calc.isNightHour(23, 22, 7))
        assertTrue(Calc.isNightHour(3, 22, 7))
        assertTrue(!Calc.isNightHour(12, 22, 7))
        assertTrue(!Calc.isNightHour(7, 22, 7))
        assertEquals(80, Calc.scheduledLimitPct(23, 80, 90, 22, 7))
        assertEquals(90, Calc.scheduledLimitPct(12, 80, 90, 22, 7))
        // Cargador por potencia máxima de la carga.
        assertEquals(85, Calc.chargerLimitPct(25.0, 15, 85, 100))
        assertEquals(100, Calc.chargerLimitPct(10.0, 15, 85, 100))
        assertEquals(null, Calc.chargerLimitPct(null, 15, 85, 100))
        // Precedencia: cargador manda sobre horario; hora objetivo manda
        // sobre todo en su ventana; sin límite ni hora objetivo, null.
        fun eff(
            hour: Int = 23, plugged: Boolean = true, watts: Double? = 25.0,
            fullBy: Calc.FullByState? = null, limitOn: Boolean = true
        ) = Calc.effectiveLimitPct(
            limitOn, 85, true, hour, 80, 90, 22, 7,
            true, plugged, watts, 15, 85, 100,
            fullBy != null, fullBy, 100
        )
        assertEquals(85, eff()) // noche pero carga rápida
        assertEquals(80, eff(plugged = false)) // horario
        assertEquals(80, eff(watts = null)) // sin vatios: horario
        assertEquals(100, eff(fullBy = Calc.FullByState.BOOST))
        assertEquals(85, eff(fullBy = Calc.FullByState.PROTECT))
        assertEquals(null, Calc.effectiveLimitPct(
            false, 85, false, 12, 80, 90, 22, 7,
            false, true, 25.0, 15, 85, 100, false, null, 100
        ))
    }

    @Test
    fun heatPauseResume() {
        assertEquals(
            Calc.HeatPauseAction.PAUSE,
            Calc.heatPauseAction(true, true, 42.0, 42, false)
        )
        assertEquals(
            Calc.HeatPauseAction.NONE,
            Calc.heatPauseAction(true, true, 41.0, 42, false)
        )
        // Pausada: sigue caliente no reanuda; enfriada, desenchufada o
        // función apagada, reanuda (nunca pausada para siempre).
        assertEquals(
            Calc.HeatPauseAction.NONE,
            Calc.heatPauseAction(true, true, 40.0, 42, true)
        )
        assertEquals(
            Calc.HeatPauseAction.RESUME,
            Calc.heatPauseAction(true, true, 39.0, 42, true)
        )
        assertEquals(
            Calc.HeatPauseAction.RESUME,
            Calc.heatPauseAction(true, false, 45.0, 42, true)
        )
        assertEquals(
            Calc.HeatPauseAction.RESUME,
            Calc.heatPauseAction(false, true, 45.0, 42, true)
        )
    }

    @Test
    fun fullByTargetHour() {
        // Objetivo 7:00, nivel 80→100 a 40 %/h = 30 min + 5 de margen:
        // sube a las 6:25. A las 6:00 protege; a las 6:35 sube; si a
        // las 6:50 sigue en 80, no da tiempo.
        fun at(hour: Int, minute: Int): Long {
            val cal = java.util.Calendar.getInstance()
            cal.set(2026, 11, 26, hour, minute, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
        val protect = Calc.fullByDecision(at(6, 0), 7, 0, 80, 100, 40.0)
        assertEquals(Calc.FullByState.PROTECT, protect.state)
        assertEquals(30L, protect.neededMinutes)
        assertEquals(at(6, 25), protect.boostAt)
        assertEquals(
            Calc.FullByState.BOOST,
            Calc.fullByDecision(at(6, 35), 7, 0, 85, 100, 40.0).state
        )
        assertEquals(
            Calc.FullByState.TOO_LATE,
            Calc.fullByDecision(at(6, 50), 7, 0, 80, 100, 40.0).state
        )
        // Ya en el objetivo: no necesita nada.
        assertEquals(
            0L, Calc.fullByDecision(at(6, 0), 7, 0, 100, 100, 40.0).neededMinutes
        )
        // Sin ritmo conocido: estimación prudente 2 min/punto.
        assertEquals(
            40L, Calc.fullByDecision(at(6, 0), 7, 0, 80, 100, null).neededMinutes
        )
    }

    @Test
    fun cableFaultWeeklyAndLimitHistory() {
        val now = 1_800_000_000_000L
        val cuts = listOf(now - 8 * 60_000L, now - 6 * 60_000L,
            now - 3 * 60_000L, now - 60_000L)
        assertTrue(Calc.cableFaultDetected(cuts, now, 0L))
        assertTrue(!Calc.cableFaultDetected(cuts.take(3), now, 0L))
        assertTrue(!Calc.cableFaultDetected(
            cuts.map { it - 3600_000L }, now, 0L
        ))
        // Una vez por episodio: no repite en 6 h.
        assertTrue(!Calc.cableFaultDetected(cuts, now, now - 3600_000L))
        // Semanal: domingo (1) desde las 20:00, no repetido en la semana.
        assertTrue(Calc.weeklySummaryDue(true, 1, 20, 1, 20, 0L, now))
        assertTrue(!Calc.weeklySummaryDue(true, 1, 19, 1, 20, 0L, now))
        assertTrue(!Calc.weeklySummaryDue(true, 2, 20, 1, 20, 0L, now))
        assertTrue(!Calc.weeklySummaryDue(
            true, 1, 21, 1, 20, now - 24L * 3600_000, now
        ))
        assertTrue(!Calc.weeklySummaryDue(false, 1, 20, 1, 20, 0L, now))
        // Historial de límites y ciclos no cargados.
        var hist = Calc.addLimitHistory("", 85, 3600)
        hist = Calc.addLimitHistory(hist, 85, 1800)
        hist = Calc.addLimitHistory(hist, 90, 600)
        assertEquals(mapOf(85 to 5400L, 90 to 600L), Calc.parseLimitHistory(hist))
        assertEquals(0.15, Calc.limitSavedCyclesForCharge(85), 0.001)
        assertEquals(0.0, Calc.limitSavedCyclesForCharge(100), 0.001)
    }

}
