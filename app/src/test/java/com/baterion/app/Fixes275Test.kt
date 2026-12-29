package com.baterion.app

import com.baterion.app.domain.Calc
import com.baterion.app.domain.Hz250
import com.baterion.app.domain.Protection275
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 2.7.5: modo Hz que aplica de verdad y Básica respetada. */
class Fixes275Test {

    // ---- Hz: preset al tocar el modo ----

    @Test
    fun hzPresetMatchesSamsungModes() {
        val panel = listOf(1, 10, 24, 30, 48, 60, 90, 120)
        assertEquals(
            Hz250.HzRange(60, 60),
            Hz250.presetRange(Hz250.HzMode.ESTANDAR, panel)
        )
        assertEquals(
            Hz250.HzRange(60, 120),
            Hz250.presetRange(Hz250.HzMode.ADAPTABLE, panel)
        )
        assertEquals(
            Hz250.HzRange(120, 120),
            Hz250.presetRange(Hz250.HzMode.ALTO, panel)
        )
        // Sin lista del panel: el preset tal cual.
        assertEquals(
            Hz250.HzRange(60, 120),
            Hz250.presetRange(Hz250.HzMode.ADAPTABLE)
        )
    }

    @Test
    fun hzPresetSnapsToRealPanel() {
        val panel90 = listOf(60, 90)
        assertEquals(
            Hz250.HzRange(90, 90),
            Hz250.presetRange(Hz250.HzMode.ALTO, panel90)
        )
        assertEquals(
            Hz250.HzRange(60, 90),
            Hz250.presetRange(Hz250.HzMode.ADAPTABLE, panel90)
        )
        assertEquals(
            Hz250.HzRange(60, 60),
            Hz250.presetRange(Hz250.HzMode.ESTANDAR, panel90)
        )
    }

    @Test
    fun hzPresetRangesCoverEveryContext() {
        // Ahorro/baja también 60 en Estándar: el monitor no
        // revierte el modo por el contexto al instante.
        val estandar = Hz250.presetRanges(Hz250.HzMode.ESTANDAR)
        assertEquals(Hz250.HzRange(60, 60), estandar.normal)
        assertEquals(Hz250.HzRange(60, 60), estandar.ahorro)
        assertEquals(Hz250.HzRange(60, 60), estandar.bateriaBaja)
        val alto = Hz250.presetRanges(Hz250.HzMode.ALTO)
        assertEquals(Hz250.HzRange(120, 120), alto.normal)
        assertEquals(Hz250.HzRange(120, 120), alto.ahorro)
        assertEquals(Hz250.HzRange(120, 120), alto.bateriaBaja)
        // Y el objetivo resuelto en cualquier contexto es el preset.
        for (context in Hz250.HzContext.entries) {
            val target = Hz250.resolveEffective(
                baseMode = Hz250.HzMode.ESTANDAR,
                ranges = estandar,
                context = context
            )
            assertEquals(Hz250.HzMode.ESTANDAR, target.mode)
            assertEquals(Hz250.HzRange(60, 60), target.range)
        }
    }

    @Test
    fun hzPresetWritesModeAndRange() {
        // Desde Adaptable 60–120 (la captura del usuario), tocar
        // Estándar escribe mínimo, máximo y modo; Alto igual.
        val adaptable = Hz250.HzSnapshot(1, 120f, 60f)
        val toEstandar = Hz250.planWrites(
            adaptable, Hz250.presetTarget(Hz250.HzMode.ESTANDAR)
        )
        assertEquals(
            setOf("peak_refresh_rate", "min_refresh_rate", "refresh_rate_mode"),
            toEstandar.map { it.key }.toSet()
        )
        val toAlto = Hz250.planWrites(
            adaptable, Hz250.presetTarget(Hz250.HzMode.ALTO)
        )
        assertEquals(
            setOf("min_refresh_rate", "refresh_rate_mode"),
            toAlto.map { it.key }.toSet()
        )
        // Ya en el preset: nada que escribir.
        assertEquals(
            emptyList<Hz250.HzWrite>(),
            Hz250.planWrites(
                Hz250.HzSnapshot(0, 60f, 60f),
                Hz250.presetTarget(Hz250.HzMode.ESTANDAR)
            )
        )
    }

    // ---- Protección: Básica se respeta ----

    private fun guard(
        chargeLimitOn: Boolean = false,
        explicit: Boolean = false,
        limit: Int? = null,
        sysProtect: Int? = 4,
        sysThreshold: Int? = 85,
        applied: Int? = null,
        scheduleFlag: Boolean = false
    ) = Protection275.guard(
        chargeLimitOn = chargeLimitOn,
        explicitFeatureActive = explicit,
        limitPct = limit,
        sysProtect = sysProtect,
        sysThreshold = sysThreshold,
        sysRecharge = 85,
        rechargePct = 85,
        applyRecharge = true,
        appliedByBaterionThreshold = applied,
        scheduleFlag = scheduleFlag
    )

    @Test
    fun basicaIsNeverStompedByMonitor() {
        // El caso del usuario: «Limitar carga» apagado, Básica en
        // Samsung (4 en One UI 9, 3 en One UI 8) y una función con
        // límite activa: no se reaplica Máxima.
        for (basica in listOf(3, 4, 2)) {
            assertEquals(
                Protection275.GuardAction.RESPETAR_BASICA,
                guard(explicit = true, limit = 85, sysProtect = basica)
            )
            assertEquals(
                Protection275.GuardAction.RESPETAR_BASICA,
                guard(chargeLimitOn = true, limit = 85, sysProtect = basica)
            )
            assertEquals(
                Protection275.GuardAction.RESPETAR_BASICA,
                guard(limit = null, sysProtect = basica, scheduleFlag = true)
            )
        }
    }

    @Test
    fun limitOffWithoutExplicitFeatureNeverApplies() {
        assertEquals(
            Protection275.GuardAction.NO_TOCAR,
            guard(limit = 85, sysProtect = 0)
        )
        assertEquals(
            Protection275.GuardAction.NO_TOCAR,
            guard(limit = null, sysProtect = 1, sysThreshold = 85)
        )
    }

    @Test
    fun staleScheduleFlagClearsWithoutWriting() {
        // Marca vieja de horario con Básica: limpiar sin tocar.
        assertEquals(
            Protection275.GuardAction.RESPETAR_BASICA,
            guard(limit = null, sysProtect = 4, scheduleFlag = true)
        )
        // Marca vieja con una Máxima sin marca propia: tampoco se
        // desactiva lo que pudo poner el usuario en Samsung.
        assertEquals(
            Protection275.GuardAction.LIMPIAR_MARCAS_SIN_TOCAR,
            guard(limit = null, sysProtect = 1, scheduleFlag = true)
        )
        assertEquals(
            Protection275.GuardAction.LIMPIAR_MARCAS_SIN_TOCAR,
            guard(limit = null, sysProtect = 0, scheduleFlag = true)
        )
    }

    @Test
    fun ownMaximumIsRetiredWhenLimitEnds() {
        assertEquals(
            Protection275.GuardAction.RETIRAR_MAXIMA_PROPIA,
            guard(limit = null, sysProtect = 1, sysThreshold = 80, applied = 80)
        )
        // 100% no es «Máxima 100»: se retira la propia y carga completo.
        assertEquals(
            Protection275.GuardAction.RETIRAR_MAXIMA_PROPIA,
            guard(
                chargeLimitOn = true, limit = 100,
                sysProtect = 1, sysThreshold = 85, applied = 85
            )
        )
        // Máxima ajena (sin marca o con otro umbral): no se toca.
        assertEquals(
            Protection275.GuardAction.NO_TOCAR,
            guard(limit = 100, sysProtect = 1, sysThreshold = 85)
        )
        assertEquals(
            Protection275.GuardAction.LIMPIAR_MARCAS_SIN_TOCAR,
            guard(
                limit = null, sysProtect = 1,
                sysThreshold = 90, applied = 80
            )
        )
    }

    @Test
    fun explicitFeatureAndManualLimitStillApply() {
        // Función explícita activa sin Básica: aplica su límite.
        assertEquals(
            Protection275.GuardAction.APLICAR_MAXIMA,
            guard(explicit = true, limit = 80, sysProtect = 0)
        )
        // Límite manual activado y Samsung lo reinició (0): reaplica.
        assertEquals(
            Protection275.GuardAction.APLICAR_MAXIMA,
            guard(chargeLimitOn = true, limit = 85, sysProtect = 0)
        )
        // Ya está puesto: nada que escribir.
        assertEquals(
            Protection275.GuardAction.YA_ESTA,
            guard(
                chargeLimitOn = true, limit = 85,
                sysProtect = 1, sysThreshold = 85
            )
        )
    }

    @Test
    fun fullByWithoutStateDoesNotInventLimit() {
        // «Carga completa» activa pero sin estado, «Limitar carga»
        // apagado: antes caía al límite guardado y ponía Máxima.
        assertNull(
            Calc.effectiveLimitPct(
                false, 85, false, 12, 80, 90, 22, 7,
                false, true, 25.0, 15, 85, 100, true, null, 100
            )
        )
        // Protegiendo sí es función explícita: manda el guardado.
        assertEquals(
            85,
            Calc.effectiveLimitPct(
                false, 85, false, 12, 80, 90, 22, 7,
                false, true, 25.0, 15, 85, 100,
                true, Calc.FullByState.PROTECT, 100
            )
        )
    }

    @Test
    fun protectionLabelsAreHonest() {
        assertEquals("Máxima · 85%", Protection275.label(1, 85))
        assertEquals("Apagada", Protection275.label(0, 85))
        assertEquals(
            "Básica (la pusiste en Samsung)", Protection275.label(4, 85)
        )
        assertEquals(
            "Básica (la pusiste en Samsung)", Protection275.label(3, 85)
        )
    }
}
