package com.baterion.app

import com.baterion.app.domain.SettingNamespace
import com.baterion.app.domain.StatusBarBattery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM de «Batería en la barra» 2.6.4: Samsung moderno
 * (SDK >= 36) intenta las cuatro opciones — fondo de la píldora,
 * `icon_blacklist` e icono propio en «Solo icono» — sin tocar el
 * comportamiento de otras marcas ni de Samsung anterior.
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
    fun modernNingunoOcultaPildoraEnteraSinTocarFondo() {
        val writes = StatusBarBattery.plan(
            samsung, StatusBarBattery.Option.NINGUNO, "rotate", 36
        )
        assertEquals(1, writes.size)
        assertEquals(SettingNamespace.SECURE, writes[0].namespace)
        assertEquals("icon_blacklist", writes[0].key)
        assertEquals("rotate,battery", writes[0].value)
    }

    @Test
    fun modernSoloIconoOcultaPildoraYPideOverlay() {
        val writes = StatusBarBattery.plan(
            samsung, StatusBarBattery.Option.SOLO_ICONO, null, 37
        )
        assertEquals(1, writes.size)
        assertEquals("icon_blacklist", writes[0].key)
        assertEquals("battery", writes[0].value)
        assertTrue(
            StatusBarBattery.overlayNeeded(
                samsung, 37, StatusBarBattery.Option.SOLO_ICONO
            )
        )
        // El overlay es solo de esa opción y solo en Samsung moderno.
        for (option in StatusBarBattery.Option.entries) {
            if (option == StatusBarBattery.Option.SOLO_ICONO) continue
            assertFalse(
                StatusBarBattery.overlayNeeded(samsung, 37, option)
            )
        }
        assertFalse(
            StatusBarBattery.overlayNeeded(
                samsung, 35, StatusBarBattery.Option.SOLO_ICONO
            )
        )
        assertFalse(
            StatusBarBattery.overlayNeeded(
                StatusBarBattery.Brand.PIXEL, 37,
                StatusBarBattery.Option.SOLO_ICONO
            )
        )
    }

    @Test
    fun modernTodasLasOpcionesIntentables() {
        for (option in StatusBarBattery.Option.entries) {
            assertTrue(
                StatusBarBattery.optionSupported(samsung, 36, option)
            )
            assertTrue(
                StatusBarBattery.optionSupported(samsung, 37, option)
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
        // Pixel SDK 37: plan de siempre, sin overlay.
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
    fun modernMensajesHonestosPorOpcion() {
        val both = StatusBarBattery.appliedMessage(
            samsung, StatusBarBattery.Option.ICONO_Y_NUMERO, 37
        )
        assertTrue(both.contains("confirmado por lectura"))
        assertTrue(both.contains("fondo encendido"))
        // Incertidumbre documentada, no garantía.
        assertTrue(both.contains("interpretamos como el fondo"))
        assertTrue(both.contains("Mira tu barra"))

        val number = StatusBarBattery.appliedMessage(
            samsung, StatusBarBattery.Option.SOLO_NUMERO, 37
        )
        assertTrue(number.contains("sin fondo"))
        assertTrue(number.contains("solo el número"))
        assertTrue(number.contains("Mostrar fondo de batería"))

        val none = StatusBarBattery.appliedMessage(
            samsung, StatusBarBattery.Option.NINGUNO, 37
        )
        assertTrue(none.contains("confirmado por lectura"))
        assertTrue(none.contains("icon_blacklist"))
        assertTrue(none.contains("Mira tu barra"))
        assertTrue(none.contains("QuickStar"))
        assertTrue(none.contains("Visibility of Indicator Icons"))
        assertTrue(none.contains("Battery Icon"))

        val icon = StatusBarBattery.appliedMessage(
            samsung, StatusBarBattery.Option.SOLO_ICONO, 37
        )
        assertTrue(icon.contains("icono que se ve"))
        assertTrue(icon.contains("Baterion"))
        assertTrue(icon.contains("sin número"))
        assertTrue(icon.contains("no es el icono nativo"))
        // Si la lista se ignora, duplicado dicho claro + QuickStar.
        assertTrue(icon.contains("se ven los"))
        assertTrue(icon.contains("QuickStar"))
    }

    @Test
    fun mensajePermisoOverlayNoGuardaEleccion() {
        val msg = StatusBarBattery.overlayPermissionMessage()
        assertTrue(msg.contains("mostrar sobre otras apps"))
        assertTrue(msg.contains("vuelve aquí"))
        assertTrue(msg.contains("toca «Solo icono» otra vez"))
        // Texto exacto del mensaje: «Todavía no se aplicó nada ni
        // se guardó tu elección» (la negación va con «ni»).
        assertTrue(msg.contains("no se aplicó nada"))
        assertTrue(msg.contains("ni se guardó tu elección"))
    }

    @Test
    fun guiaModernaSinShizukuNombraQuickStar() {
        val msg = StatusBarBattery.modernGuideText(
            StatusBarBattery.Option.SOLO_ICONO
        )
        assertTrue(msg.contains("Sin Shizuku"))
        assertTrue(msg.contains("no"))
        assertTrue(msg.contains("QuickStar"))
        assertTrue(msg.contains("Mostrar fondo de batería"))
    }

    @Test
    fun rellenoOverlayDesdeNivelReal() {
        assertEquals(
            0.5f, StatusBarBattery.overlayFillFraction(50, 100), 0f
        )
        assertEquals(
            1f, StatusBarBattery.overlayFillFraction(100, 100), 0f
        )
        assertEquals(
            0f, StatusBarBattery.overlayFillFraction(0, 100), 0f
        )
        // Sin dato válido no se inventa nivel.
        assertEquals(
            0f, StatusBarBattery.overlayFillFraction(-1, -1), 0f
        )
        assertEquals(
            0f, StatusBarBattery.overlayFillFraction(50, 0), 0f
        )
        assertEquals(
            1f, StatusBarBattery.overlayFillFraction(120, 100), 0f
        )
    }
}
