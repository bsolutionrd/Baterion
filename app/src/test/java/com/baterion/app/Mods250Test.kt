package com.baterion.app

import com.baterion.app.data.Backup250
import com.baterion.app.data.Stats250
import com.baterion.app.db.LevelSample
import com.baterion.app.db.NightReportEnt
import com.baterion.app.domain.Doze250
import com.baterion.app.domain.Extras250Logic
import com.baterion.app.domain.Hz250
import com.baterion.app.domain.Mods250Logic
import com.baterion.app.domain.Profiles250
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests JVM de la integración 2.5.0 (bloques A–E + integrador). */
class Mods250Test {

    // ---- Horarios múltiples: ventana, días, encode/decode ----

    @Test
    fun limitScheduleWindowCrossesMidnight() {
        val s = Mods250Logic.LimitSchedule(
            id = 1, name = "Noche", startMinute = 22 * 60,
            endMinute = 7 * 60, limitPct = 80
        )
        assertTrue(s.isActiveAt(23 * 60))
        assertTrue(s.isActiveAt(3 * 60))
        assertFalse(s.isActiveAt(12 * 60))
        assertFalse(s.copy(enabled = false).isActiveAt(23 * 60))
        // Ventana vacía nunca activa.
        assertFalse(s.copy(startMinute = 600, endMinute = 600).isActiveAt(600))
    }

    @Test
    fun limitScheduleDaysMask() {
        // Solo lunes (bit 0), ventana que cruza medianoche: la
        // madrugada del martes pertenece al lunes.
        val s = Mods250Logic.LimitSchedule(
            id = 2, name = "Lunes", startMinute = 22 * 60,
            endMinute = 7 * 60, daysMask = 1, limitPct = 80
        )
        assertTrue(s.isActiveAt(23 * 60, dayOfWeek = 1))
        assertTrue(s.isActiveAt(3 * 60, dayOfWeek = 2))
        assertFalse(s.isActiveAt(23 * 60, dayOfWeek = 2))
        assertFalse(s.isActiveAt(3 * 60, dayOfWeek = 3))
    }

    @Test
    fun limitSchedulesEncodeDecodeRoundTrip() {
        val list = listOf(
            Mods250Logic.LimitSchedule(
                10, "Noche | casa", 1320, 420, 0, 80, 75, true
            ),
            Mods250Logic.LimitSchedule(
                11, "Trabajo", 540, 1020, 0x1F, 90, null, false
            )
        )
        val decoded = Mods250Logic.decodeSchedules(
            Mods250Logic.encodeSchedules(list)
        )
        assertEquals(list.map { it.sanitized() }, decoded)
        assertTrue(Mods250Logic.decodeSchedules("basura").isEmpty())
        assertTrue(Mods250Logic.decodeSchedules(null).isEmpty())
    }

    @Test
    fun activeScheduleFirstWins() {
        val a = Mods250Logic.LimitSchedule(1, "A", 0, 1439, 0, 80)
        val b = Mods250Logic.LimitSchedule(2, "B", 0, 1439, 0, 90)
        assertEquals(80, Mods250Logic.activeSchedule(listOf(a, b), 600)?.limitPct)
        assertEquals(90, Mods250Logic.activeSchedule(listOf(b, a), 600)?.limitPct)
    }

    // ---- Precedencia completa del límite ----

    @Test
    fun limitPrecedenceOrder() {
        val multi = Mods250Logic.LimitSchedule(1, "Multi", 0, 1439, 0, 75)
        fun resolve(
            travel: Int? = null, wifi: Int? = null, cinema: Int? = null,
            slow: Int? = null, m: Mods250Logic.LimitSchedule? = multi,
            base: Int? = 85
        ) = Mods250Logic.resolveLimit(travel, wifi, cinema, slow, m, base)

        assertEquals(
            Mods250Logic.LimitSource.VIAJE,
            resolve(travel = 100, wifi = 85, cinema = 80, slow = 80).source
        )
        // 2.7.5: viaje = sin límite, no «Máxima 100».
        assertNull(resolve(travel = 100, wifi = 85).limitPct)
        assertEquals(
            Mods250Logic.LimitSource.WIFI,
            resolve(wifi = 85, cinema = 80, slow = 80).source
        )
        assertEquals(
            Mods250Logic.LimitSource.CINE,
            resolve(cinema = 80, slow = 80).source
        )
        assertEquals(
            Mods250Logic.LimitSource.LENTA_NOCHE,
            resolve(slow = 80).source
        )
        // Horario múltiple manda sobre noche/día/cargador/manual (base).
        val multiDecision = resolve()
        assertEquals(Mods250Logic.LimitSource.HORARIO_MULTIPLE, multiDecision.source)
        assertEquals(75, multiDecision.limitPct)
        assertEquals(multi.sanitized(), multiDecision.schedule)
        assertEquals(
            Mods250Logic.LimitSource.BASE,
            resolve(m = null).source
        )
        assertEquals(85, resolve(m = null).limitPct)
        val none = resolve(m = null, base = null)
        assertNull(none.limitPct)
        assertEquals(Mods250Logic.LimitSource.NINGUNO, none.source)
    }

    // ---- Térmica Hz + resolución efectiva ----

    @Test
    fun thermalHzHysteresis() {
        val base = Hz250.HzTarget(
            Hz250.HzMode.ADAPTABLE, Hz250.HzRange(10, 120)
        )
        val cfg = Hz250.ThermalHzConfig(
            enabled = true, thresholdC = 42.0, limitHz = 60,
            hysteresisC = 3.0
        )
        val hot = Hz250.evaluateThermal(43.0, false, cfg, base)
        assertTrue(hot.limited)
        assertTrue(hot.changed)
        assertEquals(60, hot.target.range.maxHz)
        // Enfriando pero dentro de la histéresis: sigue limitado.
        val cooling = Hz250.evaluateThermal(40.0, true, cfg, base)
        assertTrue(cooling.limited)
        assertFalse(cooling.changed)
        // Por debajo de umbral-histéresis: restaura.
        val cold = Hz250.evaluateThermal(38.0, true, cfg, base)
        assertFalse(cold.limited)
        assertTrue(cold.changed)
        assertEquals(120, cold.target.range.maxHz)
        // Apagar la función estando limitado restaura.
        val off = Hz250.evaluateThermal(
            50.0, true, cfg.copy(enabled = false), base
        )
        assertFalse(off.limited)
        assertTrue(off.changed)
    }

    @Test
    fun effectiveHzPriorityAodThermalAppContext() {
        val ranges = Hz250.HzRanges(
            normal = Hz250.HzRange(10, 120),
            ahorro = Hz250.HzRange(10, 60),
            bateriaBaja = Hz250.HzRange(10, 60)
        )
        val appProfile = Hz250.AppHzProfile(
            "com.juego", Hz250.HzMode.ALTO, Hz250.HzRange(60, 120)
        )
        // AOD manda sobre todo.
        val aod = Hz250.resolveEffective(
            baseMode = Hz250.HzMode.ADAPTABLE, ranges = ranges,
            context = Hz250.HzContext.NORMAL,
            foregroundPackage = "com.juego", profiles = listOf(appProfile),
            aod = Hz250.AodHzConfig(enabled = true, hz = 10),
            aodActive = true, charging = false,
            thermal = Hz250.ThermalHzConfig(enabled = true, limitHz = 60),
            thermalLimited = true,
            supportedHz = listOf(10, 60, 120)
        )
        assertEquals(Hz250.HzSource.AOD, aod.source)
        assertEquals(10, aod.range.maxHz)
        // Sin AOD: térmica acota el perfil de app.
        val thermal = Hz250.resolveEffective(
            baseMode = Hz250.HzMode.ADAPTABLE, ranges = ranges,
            context = Hz250.HzContext.NORMAL,
            foregroundPackage = "com.juego", profiles = listOf(appProfile),
            thermal = Hz250.ThermalHzConfig(enabled = true, limitHz = 60),
            thermalLimited = true,
            supportedHz = listOf(10, 60, 120)
        )
        assertEquals(60, thermal.range.maxHz)
        // Sin térmica: manda la app sobre el contexto.
        val app = Hz250.resolveEffective(
            baseMode = Hz250.HzMode.ADAPTABLE, ranges = ranges,
            context = Hz250.HzContext.AHORRO,
            foregroundPackage = "com.juego", profiles = listOf(appProfile),
            supportedHz = listOf(10, 60, 120)
        )
        assertEquals(Hz250.HzSource.APP, app.source)
        assertEquals(120, app.range.maxHz)
        // Sin app: contexto ahorro.
        val context = Hz250.resolveEffective(
            baseMode = Hz250.HzMode.ADAPTABLE, ranges = ranges,
            context = Hz250.HzContext.AHORRO,
            supportedHz = listOf(10, 60, 120)
        )
        assertEquals(60, context.range.maxHz)
    }

    // ---- Doze: aplicar/restaurar ----

    @Test
    fun dozeDecideApplyAndRestore() {
        val cfg = Doze250.Config(
            powerSaverOnScreenOff = true,
            syncOffOnScreenOff = true,
            quickDozeOn = true
        )
        val off = Doze250.Snapshot(
            screenOn = false, keyguardLocked = true,
            charging = false, pluggedIn = false,
            lowPowerSetting = 0, masterSyncAutomatically = true
        )
        val apply = Doze250.decide(
            cfg, null, off, Doze250.Trigger.PANTALLA_APAGADA, 1000L
        )
        assertTrue(apply.applyPowerSaver)
        assertTrue(apply.applySyncOff)
        assertTrue(apply.applyQuickDoze)

        val applied = Doze250.planAppliedState(cfg, off, 1000L, true, null)
        // Pantalla encendida pero bloqueada: se mantiene.
        val locked = off.copy(screenOn = true, keyguardLocked = true)
        val keep = Doze250.decide(
            cfg, applied, locked, Doze250.Trigger.PANTALLA_ENCENDIDA, 2000L
        )
        assertFalse(keep.anyRestore)
        // Desbloqueo: restaura todo y limpia el estado.
        val unlocked = off.copy(screenOn = true, keyguardLocked = false)
        val restore = Doze250.decide(
            cfg, applied, unlocked, Doze250.Trigger.DESBLOQUEO, 3000L
        )
        assertTrue(restore.restorePowerSaver)
        assertTrue(restore.restoreSync)
        assertTrue(restore.restoreQuickDoze)
        assertTrue(restore.clearAppliedState)
        // Arranque tras reinicio: restaura lo que sobrevivió.
        val boot = Doze250.decide(
            cfg, applied, unlocked, Doze250.Trigger.ARRANQUE, 4000L
        )
        assertTrue(boot.anyRestore)
        // Cargando se ignora y restaura.
        val charging = off.copy(charging = true, pluggedIn = true)
        val chargeDecision = Doze250.decide(
            cfg, applied, charging, Doze250.Trigger.EMPEZO_A_CARGAR, 5000L
        )
        assertTrue(chargeDecision.anyRestore)
        // Sin aplicar y cargando: no se aplica.
        val noApply = Doze250.decide(
            cfg, null, charging, Doze250.Trigger.PANTALLA_APAGADA, 6000L
        )
        assertFalse(noApply.anyApply)
        // Estado aplicado sobrevive a encode/decode (restauración
        // tras morir el proceso).
        val decoded = Doze250.AppliedState.decode(applied.encode())
        assertEquals(applied, decoded)
    }

    @Test
    fun dozeWhitelistRegexRejectsInjection() {
        val regexes = Doze250.REQUIRED_SHELL_WHITELIST.map { Regex(it) }
        fun allowed(cmd: String) = regexes.any { it.matches(cmd) }
        assertTrue(allowed("dumpsys deviceidle force-idle"))
        assertTrue(allowed("dumpsys deviceidle whitelist +com.ejemplo.app"))
        assertTrue(allowed("settings put global low_power 1"))
        assertFalse(allowed("dumpsys deviceidle force-idle; rm -rf /"))
        assertFalse(allowed("settings put global low_power 1 && reboot"))
        assertFalse(allowed("dumpsys deviceidle whitelist +com.ejemplo;id"))
    }

    @Test
    fun extrasWhitelistRegexRejectsInjection() {
        val regexes = Extras250Logic.REQUIRED_SHELL_WHITELIST.map { Regex(it) }
        fun allowed(cmd: String) = regexes.any { it.matches(cmd) }
        assertTrue(allowed("dumpsys battery"))
        assertTrue(allowed("wm size 1080x2340"))
        assertTrue(allowed("settings put global animator_duration_scale 0.5"))
        assertFalse(allowed("wm size 1080x2340; reboot"))
        assertFalse(allowed("cat /sys/class/power_supply/battery/../uevent"))
        assertFalse(allowed("settings put global animator_duration_scale 0.5;id"))
    }

    // ---- Interruptor maestro ----

    @Test
    fun masterPlanOffRestoresOnlyApplied() {
        val nothing = Mods250Logic.masterPlan(
            masterOn = false, applied = Mods250Logic.AppliedMods()
        )
        assertTrue(nothing.isEmpty())
        val all = Mods250Logic.masterPlan(
            masterOn = false,
            applied = Mods250Logic.AppliedMods(
                hzOriginalSaved = true, dozeApplied = true,
                extrasOriginals = 3, radiosOffSaved = true,
                limitAppliedByMods = true, ultraActive = true
            )
        )
        assertEquals(
            listOf(
                Mods250Logic.MasterAction.SALIR_ULTRA,
                Mods250Logic.MasterAction.RESTAURAR_HZ,
                Mods250Logic.MasterAction.RESTAURAR_DOZE,
                Mods250Logic.MasterAction.RESTAURAR_EXTRAS,
                Mods250Logic.MasterAction.RESTAURAR_RADIOS,
                Mods250Logic.MasterAction.RESTAURAR_LIMITE
            ),
            all
        )
        assertEquals(
            listOf(Mods250Logic.MasterAction.REAPLICAR_GUARDADO),
            Mods250Logic.masterPlan(true, Mods250Logic.AppliedMods())
        )
    }

    @Test
    fun reactivateAndChargeNotifyDecisions() {
        assertTrue(Mods250Logic.shouldReactivateLimitOnUnplug(true, true, true))
        assertFalse(Mods250Logic.shouldReactivateLimitOnUnplug(false, true, true))
        assertFalse(Mods250Logic.shouldReactivateLimitOnUnplug(true, false, true))
        assertFalse(Mods250Logic.shouldReactivateLimitOnUnplug(true, true, false))
        assertTrue(Mods250Logic.shouldNotifyChargeStart(true, true))
        assertFalse(Mods250Logic.shouldNotifyChargeStart(false, true))
        assertFalse(Mods250Logic.shouldNotifyChargeStart(true, false))
    }

    // ---- Perfiles app > hora > manual ----

    @Test
    fun profilePrecedenceAppTimeManual() {
        val windows = listOf(
            Profiles250.ProfileWindow(
                Profiles250.ProfileId.CASA, 22 * 60, 7 * 60
            )
        )
        val rules = listOf(
            Profiles250.AppProfileRule(
                "com.juego", Profiles250.ProfileId.JUEGO
            )
        )
        // App manda sobre hora y manual.
        val byApp = Profiles250.resolveProfile(
            manualProfileId = Profiles250.ProfileId.TRABAJO,
            minuteOfDay = 23 * 60, windows = windows,
            foregroundPackage = "com.juego", appRules = rules
        )
        assertEquals(Profiles250.ProfileId.JUEGO, byApp.profileId)
        assertEquals(Profiles250.ProfileSource.APP, byApp.source)
        // Hora manda sobre manual.
        val byTime = Profiles250.resolveProfile(
            manualProfileId = Profiles250.ProfileId.TRABAJO,
            minuteOfDay = 23 * 60, windows = windows,
            foregroundPackage = "com.otra", appRules = rules
        )
        assertEquals(Profiles250.ProfileId.CASA, byTime.profileId)
        assertEquals(Profiles250.ProfileSource.HORA, byTime.source)
        // Fuera de ventana: manual.
        val manual = Profiles250.resolveProfile(
            manualProfileId = Profiles250.ProfileId.TRABAJO,
            minuteOfDay = 12 * 60, windows = windows,
            foregroundPackage = null, appRules = rules
        )
        assertEquals(Profiles250.ProfileId.TRABAJO, manual.profileId)
        assertEquals(Profiles250.ProfileSource.MANUAL, manual.source)
        // Sin nada: ninguno, no se toca nada.
        val none = Profiles250.resolveProfile(
            manualProfileId = null, minuteOfDay = 12 * 60,
            windows = windows
        )
        assertNull(none.profileId)
        assertEquals(Profiles250.ProfileSource.NINGUNO, none.source)
    }

    // ---- Brillo por calor ----

    @Test
    fun brightnessTempHysteresisAndRestore() {
        val cfg = Profiles250.BrightnessTempConfig(
            enabled = true, thresholdC = 42.0, criticalThresholdC = 46.0,
            hysteresisC = 3.0, reducedPct = 30, criticalPct = 20
        )
        val hot = Profiles250.evaluateBrightnessTemp(
            43.0, Profiles250.BrightnessLevel.NORMAL, 80, null, cfg
        )
        assertEquals(Profiles250.BrightnessLevel.REDUCIDO, hot.level)
        assertEquals(30, hot.targetPct)
        assertEquals(80, hot.storedBeforePct)
        // Crítico conserva el brillo de antes.
        val critical = Profiles250.evaluateBrightnessTemp(
            47.0, Profiles250.BrightnessLevel.REDUCIDO, 30, 80, cfg
        )
        assertEquals(Profiles250.BrightnessLevel.CRITICO, critical.level)
        assertEquals(20, critical.targetPct)
        assertEquals(80, critical.storedBeforePct)
        // Enfriando dentro de histéresis: se mantiene reducido.
        val cooling = Profiles250.evaluateBrightnessTemp(
            40.0, Profiles250.BrightnessLevel.REDUCIDO, 30, 80, cfg
        )
        assertEquals(Profiles250.BrightnessLevel.REDUCIDO, cooling.level)
        assertFalse(cooling.changed)
        // Frío: restaura el de antes.
        val cold = Profiles250.evaluateBrightnessTemp(
            38.0, Profiles250.BrightnessLevel.REDUCIDO, 30, 80, cfg
        )
        assertEquals(Profiles250.BrightnessLevel.NORMAL, cold.level)
        assertEquals(80, cold.targetPct)
        assertNull(cold.storedBeforePct)
        // Nunca sube el brillo por calor si ya estaba más bajo.
        val alreadyLow = Profiles250.evaluateBrightnessTemp(
            43.0, Profiles250.BrightnessLevel.NORMAL, 20, null, cfg
        )
        assertEquals(20, alreadyLow.targetPct)
        assertFalse(alreadyLow.changed)
    }

    // ---- Historial de Hz ----

    @Test
    fun hzHistoryBandsAndEstimate() {
        var history = Profiles250.HzHistory()
        history = history.add(120, 3600_000L, 1000L)
        history = history.add(60, 3600_000L, 2000L)
        history = history.add(10, 3600_000L, 3000L)
        history = history.add(0, 3600_000L, 4000L) // imposible: se ignora
        history = history.add(90, -5L, 5000L) // duración imposible
        assertEquals(3 * 3600_000L, history.totalMs)
        assertEquals(
            100.0 / 3,
            history.pctFor(Profiles250.HzBand.BANDA_120), 0.01
        )
        val decoded = Profiles250.HzHistory.decode(history.encode())
        assertEquals(history, decoded)
        val estimate = Profiles250.estimateHzSaving(history)
        assertTrue(estimate.isEstimate)
        assertNotNull(estimate.estimatedMwhSaved)
        assertTrue(estimate.estimatedMwhSaved!! > 0)
        // Sin datos no hay estimación disfrazada de cero.
        val empty = Profiles250.estimateHzSaving(Profiles250.HzHistory())
        assertNull(empty.estimatedMwhSaved)
    }

    // ---- Backup / estadísticas: parseo ----

    @Test
    fun backupBuildAndParseRoundTrip() {
        val json = Backup250.buildBackupJson(
            createdAtMs = 1735689600000L,
            appVersion = "2.5.0",
            profiles = listOf(
                Hz250.AppHzProfile(
                    "com.juego", Hz250.HzMode.ALTO, Hz250.HzRange(60, 120)
                )
            ),
            settings = mapOf("hzControlOn" to "true", "nombre" to "a\"b"),
            samples = listOf(LevelSample(1000L, 90, true, false)),
            readings = emptyList(),
            charges = emptyList(),
            uses = emptyList(),
            nights = listOf(
                NightReportEnt(0, 1000L, 2000L, 100, 97, 0.4)
            )
        )
        val parsed = Backup250.parseBackup(json)
        assertNotNull(parsed)
        assertEquals(1735689600000L, parsed!!.createdAt)
        assertEquals("2.5.0", parsed.appVersion)
        assertEquals(1, parsed.profiles.size)
        assertEquals("com.juego", parsed.profiles[0].packageName)
        assertEquals(120, parsed.profiles[0].range?.maxHz)
        assertEquals("true", parsed.settings["hzControlOn"])
        assertEquals("a\"b", parsed.settings["nombre"])
        assertNotNull(parsed.history)
        assertEquals(1, parsed.history!!.nights.size)
        assertNull(Backup250.parseBackup("{\"otra\":1}"))
        assertNull(Backup250.parseBackup(""))
    }

    @Test
    fun backupShouldRunLogic() {
        val now = 10L * 24 * 3600_000L
        assertFalse(
            Backup250.shouldBackup(Backup250.BackupConfig(enabled = false), now)
        )
        assertFalse(
            Backup250.shouldBackup(
                Backup250.BackupConfig(enabled = true, uriString = null), now
            )
        )
        assertTrue(
            Backup250.shouldBackup(
                Backup250.BackupConfig(
                    enabled = true, lastBackupAt = 0L, uriString = "content://x"
                ), now
            )
        )
        assertFalse(
            Backup250.shouldBackup(
                Backup250.BackupConfig(
                    enabled = true, intervalHours = 24,
                    lastBackupAt = now - 3600_000L, uriString = "content://x"
                ), now
            )
        )
        assertTrue(
            Backup250.shouldBackup(
                Backup250.BackupConfig(
                    enabled = true, intervalHours = 24,
                    lastBackupAt = now - 25 * 3600_000L,
                    uriString = "content://x"
                ), now
            )
        )
    }

    @Test
    fun statsParseAndValidation() {
        val stats = Stats250.parseStats(
            """{"count":12,"avgDrain":0.42,"avgHealth":91.5,"avgLimit":85.0,""" +
                """"hzBands":{"hz60":3,"hz120":9},"enough":true}"""
        )
        assertNotNull(stats)
        assertEquals(12, stats!!.count)
        assertEquals(0.42, stats.avgDrainPerHour!!, 0.001)
        assertEquals(85.0, stats.avgLimitPct!!, 0.001)
        assertEquals(9, stats.hzBandCounts["hz120"])
        assertTrue(stats.enoughData)
        // Servidor viejo sin campos nuevos: no falla.
        val old = Stats250.parseStats(
            """{"count":3,"avgDrain":0.5,"avgHealth":null}"""
        )
        assertNotNull(old)
        assertFalse(old!!.enoughData)
        assertNull(old.avgLimitPct)
        assertTrue(old.hzBandCounts.isEmpty())
        assertNull(Stats250.parseStats("basura"))
        // Bandas y validación.
        assertEquals("hz60", Stats250.hzBandFor(60))
        assertEquals("hz90", Stats250.hzBandFor(90))
        assertEquals("hz120", Stats250.hzBandFor(120))
        assertEquals("hz121p", Stats250.hzBandFor(144))
        assertNull(Stats250.hzBandFor(null))
        assertNull(
            Stats250.validationError(
                Stats250.StatsPayload("SM-S928B", 0.4, 95.0, "hz120", 85)
            )
        )
        assertNotNull(
            Stats250.validationError(
                Stats250.StatsPayload("SM-S928B", 0.4, 95.0, "hz999", 85)
            )
        )
        // Opt-in apagado: nunca toca.
        assertFalse(
            Stats250.shouldSend(
                Stats250.StatsConfig(optIn = false, lastSentAt = 0L),
                System.currentTimeMillis()
            )
        )
        assertTrue(
            Stats250.shouldSend(
                Stats250.StatsConfig(optIn = true, lastSentAt = 0L),
                System.currentTimeMillis()
            )
        )
        // El cuerpo solo lleva los campos declarados.
        val body = Stats250.buildPayloadJson(
            Stats250.StatsPayload("SM-S928B", 0.4, null, "hz120", 85)
        )
        assertTrue(body.contains("\"hzBand\":\"hz120\""))
        assertTrue(body.contains("\"limit\":85"))
        assertFalse(body.contains("imei", ignoreCase = true))
    }
}
