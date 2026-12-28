package com.baterion.app

import com.baterion.app.domain.StatusBarBattery
import com.baterion.app.domain.TutorialGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tutorial solo primera instalación + Samsung moderno (2.6.3). */
class TutorialGate263Test {

    @Test
    fun `sin preferencias cargadas nunca se muestra`() {
        // La causa del fallo: estado inicial con flag 0 antes de cargar.
        assertFalse(TutorialGate.shouldAutoShow(false, 0, true))
        assertFalse(TutorialGate.shouldMigrateSeen(false, 0, false))
    }

    @Test
    fun `instalacion nueva sin ver lo muestra una vez`() {
        assertTrue(TutorialGate.shouldAutoShow(true, 0, true))
        assertFalse(
            TutorialGate.shouldAutoShow(
                true, TutorialGate.SEEN_VERSION, true
            )
        )
    }

    @Test
    fun `al actualizar nunca se muestra y se migra el flag`() {
        assertFalse(TutorialGate.shouldAutoShow(true, 0, false))
        assertFalse(TutorialGate.shouldAutoShow(true, 800, false))
        assertTrue(TutorialGate.shouldMigrateSeen(true, 0, false))
        assertTrue(TutorialGate.shouldMigrateSeen(true, 800, false))
        assertFalse(
            TutorialGate.shouldMigrateSeen(
                true, TutorialGate.SEEN_VERSION, false
            )
        )
    }

    @Test
    fun `instalacion nueva se detecta por horas iguales`() {
        assertTrue(TutorialGate.isFreshInstall(1_000L, 1_000L))
        assertTrue(TutorialGate.isFreshInstall(1_000L, 2_500L))
        assertFalse(TutorialGate.isFreshInstall(1_000L, 90_000L))
        assertFalse(TutorialGate.isFreshInstall(0L, 0L))
    }

    @Test
    fun `samsung moderno el numero siempre se ve`() {
        assertTrue(
            StatusBarBattery.samsungNumberAlways(
                StatusBarBattery.Brand.SAMSUNG, 37
            )
        )
        assertTrue(
            StatusBarBattery.samsungNumberAlways(
                StatusBarBattery.Brand.SAMSUNG, 36
            )
        )
        assertFalse(
            StatusBarBattery.samsungNumberAlways(
                StatusBarBattery.Brand.SAMSUNG, 35
            )
        )
        assertFalse(
            StatusBarBattery.samsungNumberAlways(
                StatusBarBattery.Brand.PIXEL, 37
            )
        )
    }

    @Test
    fun `samsung moderno las cuatro opciones se intentan 264`() {
        // 2.6.4: ya no se declara imposible; fondo de la píldora,
        // icon_blacklist e icono propio en «Solo icono».
        for (option in StatusBarBattery.Option.entries) {
            assertTrue(
                StatusBarBattery.optionSupported(
                    StatusBarBattery.Brand.SAMSUNG, 37, option
                )
            )
            assertTrue(
                StatusBarBattery.optionSupported(
                    StatusBarBattery.Brand.SAMSUNG, 35, option
                )
            )
            assertTrue(
                StatusBarBattery.optionSupported(
                    StatusBarBattery.Brand.PIXEL, 37, option
                )
            )
        }
        assertTrue(
            StatusBarBattery.overlayNeeded(
                StatusBarBattery.Brand.SAMSUNG, 37,
                StatusBarBattery.Option.SOLO_ICONO
            )
        )
        val msg = StatusBarBattery.overlayPermissionMessage()
        assertTrue(msg.contains("mostrar sobre otras apps"))
        // Texto exacto: «Todavía no se aplicó nada ni se guardó
        // tu elección» (la negación va con «ni»).
        assertTrue(msg.contains("no se aplicó nada"))
        assertTrue(msg.contains("ni se guardó tu elección"))
    }
}
