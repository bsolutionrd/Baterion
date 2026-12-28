package com.baterion.app

import com.baterion.app.domain.SettingNamespace
import com.baterion.app.domain.StatusBarBattery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM de «Batería en la barra» (2.6.4, actualizados en
 * 2.6.5): Samsung moderno (SDK >= 36) solo cambia el fondo de la
 * píldora; «Solo icono» no se puede y «Ninguno» va por QuickStar,
 * sin escrituras. Otras marcas y Samsung anterior, sin cambio.
 */
class StatusBarBattery264Test {

    private val samsung = StatusBarBattery.Brand.SAMSUNG

    private fun modernValues(
        option: StatusBarBattery.Option,
        blacklist: String?
    ): Map<String, String?> =
        StatusBarBattery.plan(samsung, option, blacklist, 37)
            .associate { it.key to it.value }

    @Test
    fun modernIconoYNumeroFondoEncendidoYPildoraVisible() {
        val values = modernValues(
            StatusBarBattery.Option.ICONO_Y_NUMERO, "battery,rotate"
        )
        assertEquals("1", values["display_battery_percentage"])
        assertEquals("rotate", values["icon_blacklist"])
        // En moderno no se escribe la clave AOSP de porcentaje.
        assertFalse(
            values.containsKey("status_bar_show_battery_percent")
        )
    }

    @Test
    fun modernSoloNumeroFondoApagadoYPildoraVisible() {
        val values = modernValues(
            StatusBarBattery.Option.SOLO_NUMERO, "battery,rotate"
        )
        assertEquals("0", values["display_battery_percentage"])
        assertEquals("rotate", values["icon_blacklist"])
        assertFalse(
            values.containsKey("status_bar_show_battery_percent")
        )
        // Sin otros iconos ocultos, mostrar la píldora borra la clave.
        val clean = modernValues(
            StatusBarBattery.Option.SOLO_NUMERO, "battery"
        )
        assertNull(clean["icon_blacklist"])
    }

    @Test
    fun modernNingunoYSoloIconoSinEscrituras() {
        // 2.6.5: no se fingen con la lista ni con nada montado
        // encima; el plan moderno de ambas es vacío.
        for (option in listOf(
            StatusBarBattery.Option.NINGUNO,
            StatusBarBattery.Option.SOLO_ICONO
        )) {
            assertTrue(
                StatusBarBattery.plan(samsung, option, "rotate", 36)
                    .isEmpty()
            )
            assertTrue(
                StatusBarBattery.plan(samsung, option, null, 37)
                    .isEmpty()
            )
            assertFalse(
                StatusBarBattery.optionSupported(samsung, 37, option)
            )
        }
    }

    @Test
    fun modernSoloFondoSoportado() {
        for (sdk in listOf(36, 37)) {
            assertTrue(
                StatusBarBattery.optionSupported(
                    samsung, sdk,
                    StatusBarBattery.Option.ICONO_Y_NUMERO
                )
            )
            assertTrue(
                StatusBarBattery.optionSupported(
                    samsung, sdk, StatusBarBattery.Option.SOLO_NUMERO
                )
            )
            assertFalse(
                StatusBarBattery.optionSupported(
                    samsung, sdk, StatusBarBattery.Option.SOLO_ICONO
                )
            )
            assertFalse(
                StatusBarBattery.optionSupported(
                    samsung, sdk, StatusBarBattery.Option.NINGUNO
                )
            )
        }
        // Samsung anterior y otras marcas: las cuatro, como siempre.
        for (option in StatusBarBattery.Option.entries) {
            assertTrue(
                StatusBarBattery.optionSupported(samsung, 35, option)
            )
            assertTrue(
                StatusBarBattery.optionSupported(
                    StatusBarBattery.Brand.PIXEL, 37, option
                )
            )
        }
        assertTrue(StatusBarBattery.samsungModern(samsung, 36))
        assertFalse(StatusBarBattery.samsungModern(samsung, 35))
    }

    @Test
    fun samsungAnteriorYOtrasMarcasSinCambio() {
        // Samsung SDK 35: plan de siempre (dos claves + lista).
        val old = StatusBarBattery.plan(
            samsung, StatusBarBattery.Option.SOLO_ICONO,
            "battery,rotate", 35
        ).associate { it.key to it.value }
        assertEquals("0", old["display_battery_percentage"])
        assertEquals("0", old["status_bar_show_battery_percent"])
        assertEquals("rotate", old["icon_blacklist"])
        // Pixel SDK 37: plan de siempre.
        val pixel = StatusBarBattery.plan(
            StatusBarBattery.Brand.PIXEL,
            StatusBarBattery.Option.SOLO_ICONO, "battery", 37
        ).associate { it.key to it.value }
        assertEquals("0", pixel["status_bar_show_battery_percent"])
        assertNull(pixel["icon_blacklist"])
    }

    @Test
    fun modernTrackedKeysSoloLoQueTocaElPlan() {
        assertEquals(
            listOf(
                SettingNamespace.SYSTEM to
                    "display_battery_percentage",
                SettingNamespace.SECURE to "icon_blacklist"
            ),
            StatusBarBattery.trackedKeys(samsung, 37)
        )
        // Anterior: también la clave AOSP, como hasta 2.6.3.
        assertEquals(
            3, StatusBarBattery.trackedKeys(samsung, 35).size
        )
    }

    @Test
    fun modernComandosDentroDeWhitelist() {
        val regexes = StatusBarBattery.REQUIRED_SHELL_WHITELIST
            .map { Regex(it) }
        for (option in StatusBarBattery.Option.entries) {
            for (write in StatusBarBattery.plan(
                samsung, option, "rotate,managed_profile", 37
            )) {
                val command = StatusBarBattery.shellCommand(write)
                assertTrue("sin comando para $write", command != null)
                assertTrue(
                    "fuera de whitelist: $command",
                    regexes.any { it.matches(command!!) }
                )
            }
        }
    }

    @Test
    fun modernMensajesCortosSinClavesTecnicas() {
        val both = StatusBarBattery.appliedMessage(
            samsung, StatusBarBattery.Option.ICONO_Y_NUMERO, 37
        )
        assertEquals("Listo. Píldora con fondo. Mira tu barra.", both)

        val number = StatusBarBattery.appliedMessage(
            samsung, StatusBarBattery.Option.SOLO_NUMERO, 37
        )
        assertEquals(
            "Listo. Solo el número, sin fondo. Mira tu barra.", number
        )

        val icon = StatusBarBattery.modernUnavailableMessage(
            StatusBarBattery.Option.SOLO_ICONO
        )
        assertTrue(icon.contains("no se puede"))
        assertTrue(icon.contains("siempre se ve"))

        val none = StatusBarBattery.modernUnavailableMessage(
            StatusBarBattery.Option.NINGUNO
        )
        assertEquals(
            "Para quitar la píldora: Good Lock → QuickStar → " +
                "Visibility of Indicator Icons → Battery icon OFF.",
            none
        )

        // Sin claves técnicas en los textos modernos.
        for (msg in listOf(both, number, icon, none)) {
            assertFalse(msg.contains("icon_blacklist"))
            assertFalse(msg.contains("display_battery_percentage"))
            assertTrue(msg.length < 130)
        }
    }

    @Test
    fun guiaModernaSinShizukuCorta() {
        val msg = StatusBarBattery.modernGuideText(
            StatusBarBattery.Option.SOLO_NUMERO
        )
        assertTrue(msg.contains("Shizuku"))
        assertTrue(msg.contains("Mostrar fondo de batería"))
        assertFalse(msg.contains("icon_blacklist"))
        // Sin Shizuku, «Ninguno» sigue siendo la guía QuickStar.
        assertEquals(
            StatusBarBattery.modernUnavailableMessage(
                StatusBarBattery.Option.NINGUNO
            ),
            StatusBarBattery.modernGuideText(
                StatusBarBattery.Option.NINGUNO
            )
        )
    }
}
