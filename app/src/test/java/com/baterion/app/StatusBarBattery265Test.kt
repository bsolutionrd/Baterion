package com.baterion.app

import com.baterion.app.domain.StatusBarBattery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM de «Batería en la barra» 2.6.5: fuera el icono propio
 * sobre la barra. En Samsung moderno (SDK >= 36) Baterion solo
 * cambia el fondo de la píldora; «Solo icono» se declara imposible
 * y «Ninguno» se guía a QuickStar, sin escribir la lista ni
 * guardarse como aplicado. El resto, como siempre.
 */
class StatusBarBattery265Test {

    private val samsung = StatusBarBattery.Brand.SAMSUNG

    @Test
    fun modernIconoYNumeroRestauraPildoraYFondo() {
        // Si 2.6.4 metió «battery» en la lista, se quita y se
        // preserva el resto de iconos ocultos.
        val values = StatusBarBattery.plan(
            samsung, StatusBarBattery.Option.ICONO_Y_NUMERO,
            "rotate,battery,vpn", 37
        ).associate { it.key to it.value }
        assertEquals("1", values["display_battery_percentage"])
        assertEquals("rotate,vpn", values["icon_blacklist"])
        // Sin otros iconos, mostrar la píldora borra la clave.
        val clean = StatusBarBattery.plan(
            samsung, StatusBarBattery.Option.ICONO_Y_NUMERO,
            "battery", 37
        ).associate { it.key to it.value }
        assertNull(clean["icon_blacklist"])
    }

    @Test
    fun modernSoloNumeroRestauraPildoraSinFondo() {
        val values = StatusBarBattery.plan(
            samsung, StatusBarBattery.Option.SOLO_NUMERO,
            "battery,rotate", 36
        ).associate { it.key to it.value }
        assertEquals("0", values["display_battery_percentage"])
        assertEquals("rotate", values["icon_blacklist"])
    }

    @Test
    fun modernSoloIconoYNingunoNoEscribenNada() {
        for (option in listOf(
            StatusBarBattery.Option.SOLO_ICONO,
            StatusBarBattery.Option.NINGUNO
        )) {
            assertTrue(
                StatusBarBattery.modernSamsungPlan(option, "rotate")
                    .isEmpty()
            )
            assertFalse(
                StatusBarBattery.optionSupported(samsung, 36, option)
            )
            assertFalse(
                StatusBarBattery.optionSupported(samsung, 37, option)
            )
        }
    }

    @Test
    fun guiaQuickStarExactaYPaquetesPublicos() {
        assertEquals(
            "Good Lock → QuickStar → Visibility of Indicator " +
                "Icons → Battery icon OFF",
            StatusBarBattery.QUICKSTAR_GUIDE
        )
        assertEquals(
            "com.samsung.android.qstuner",
            StatusBarBattery.QUICKSTAR_PACKAGE
        )
        assertEquals(
            "com.samsung.android.goodlock",
            StatusBarBattery.GOOD_LOCK_PACKAGE
        )
    }

    @Test
    fun textosModernosCortosYHonestos() {
        val icon = StatusBarBattery.modernUnavailableMessage(
            StatusBarBattery.Option.SOLO_ICONO
        )
        assertEquals(
            "En tu Samsung no se puede dejar solo el icono. " +
                "El número siempre se ve.",
            icon
        )
        // appliedMessage moderno nunca finge esas dos opciones.
        assertEquals(
            icon,
            StatusBarBattery.appliedMessage(
                samsung, StatusBarBattery.Option.SOLO_ICONO, 37
            )
        )
        assertEquals(
            StatusBarBattery.modernUnavailableMessage(
                StatusBarBattery.Option.NINGUNO
            ),
            StatusBarBattery.appliedMessage(
                samsung, StatusBarBattery.Option.NINGUNO, 37
            )
        )
    }

    @Test
    fun otrasMarcasYSamsungAnteriorIgualQueSiempre() {
        // Samsung SDK 35: «Solo icono» y «Ninguno» se intentan con
        // las claves de siempre.
        val oldIcon = StatusBarBattery.plan(
            samsung, StatusBarBattery.Option.SOLO_ICONO,
            "battery,rotate", 35
        ).associate { it.key to it.value }
        assertEquals("0", oldIcon["display_battery_percentage"])
        assertEquals("rotate", oldIcon["icon_blacklist"])
        val oldNone = StatusBarBattery.plan(
            samsung, StatusBarBattery.Option.NINGUNO, "rotate", 35
        ).associate { it.key to it.value }
        assertEquals("rotate,battery", oldNone["icon_blacklist"])
        // Pixel SDK 37: igual que siempre.
        val pixelNone = StatusBarBattery.plan(
            StatusBarBattery.Brand.PIXEL,
            StatusBarBattery.Option.NINGUNO, null, 37
        ).associate { it.key to it.value }
        assertEquals("0", pixelNone["status_bar_show_battery_percent"])
        assertEquals("battery", pixelNone["icon_blacklist"])
        for (option in StatusBarBattery.Option.entries) {
            assertTrue(
                StatusBarBattery.optionSupported(samsung, 35, option)
            )
            assertTrue(
                StatusBarBattery.optionSupported(
                    StatusBarBattery.Brand.XIAOMI, 37, option
                )
            )
        }
    }
}
