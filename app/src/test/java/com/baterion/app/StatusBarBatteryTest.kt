package com.baterion.app

import com.baterion.app.domain.Extras250Logic
import com.baterion.app.domain.Mods250Logic
import com.baterion.app.domain.OriginalTarget
import com.baterion.app.domain.OriginalValue
import com.baterion.app.domain.SettingNamespace
import com.baterion.app.domain.StatusBarBattery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests JVM de «Batería en la barra» 2.6.1 (lógica pura). */
class StatusBarBatteryTest {

    // ---- Marca -> vía (claves + guía) ----

    @Test
    fun detectBrandByManufacturerBrandModel() {
        assertEquals(
            StatusBarBattery.Brand.SAMSUNG,
            StatusBarBattery.detectBrand("samsung", "samsung", "SM-S926B")
        )
        assertEquals(
            StatusBarBattery.Brand.PIXEL,
            StatusBarBattery.detectBrand("Google", "google", "Pixel 8")
        )
        assertEquals(
            StatusBarBattery.Brand.XIAOMI,
            StatusBarBattery.detectBrand("Xiaomi", "Redmi", "2312DRA50G")
        )
        assertEquals(
            StatusBarBattery.Brand.XIAOMI,
            StatusBarBattery.detectBrand("Xiaomi", "POCO", "2311DRK48G")
        )
        assertEquals(
            StatusBarBattery.Brand.ONEPLUS_OPPO,
            StatusBarBattery.detectBrand("OnePlus", "OnePlus", "CPH2609")
        )
        assertEquals(
            StatusBarBattery.Brand.ONEPLUS_OPPO,
            StatusBarBattery.detectBrand("OPPO", "OPPO", "CPH2557")
        )
        assertEquals(
            StatusBarBattery.Brand.MOTOROLA,
            StatusBarBattery.detectBrand("motorola", "motorola", "moto g84")
        )
        assertEquals(
            StatusBarBattery.Brand.GENERICO,
            StatusBarBattery.detectBrand("HMD Global", "HMD", "TA-1585")
        )
        assertEquals(
            StatusBarBattery.Brand.GENERICO,
            StatusBarBattery.detectBrand(null, null, null)
        )
    }

    @Test
    fun brandKeysAndGuides() {
        assertEquals(
            listOf(
                "display_battery_percentage",
                "status_bar_show_battery_percent"
            ),
            StatusBarBattery.Brand.SAMSUNG.percentKeys
        )
        for (brand in StatusBarBattery.Brand.entries) {
            if (brand == StatusBarBattery.Brand.SAMSUNG) continue
            assertEquals(
                listOf("status_bar_show_battery_percent"),
                brand.percentKeys
            )
        }
        assertTrue(
            StatusBarBattery.Brand.SAMSUNG.systemGuide
                .contains("Notificaciones → Barra de estado")
        )
        assertTrue(
            StatusBarBattery.Brand.PIXEL.systemGuide
                .contains("Batería → Porcentaje")
        )
        assertTrue(
            StatusBarBattery.Brand.XIAOMI.systemGuide
                .contains("Indicador de batería")
        )
        assertTrue(
            StatusBarBattery.Brand.ONEPLUS_OPPO.systemGuide
                .contains("Estilo de batería")
        )
        assertEquals(
            "Ajustes → Batería",
            StatusBarBattery.Brand.MOTOROLA.systemGuide
        )
        assertEquals(
            "Ajustes → Batería",
            StatusBarBattery.Brand.GENERICO.systemGuide
        )
        // Xiaomi: sin clave de estilo inventada en ninguna vía.
        for (brand in StatusBarBattery.Brand.entries) {
            assertFalse(
                brand.percentKeys.any { "battery_indicator_style" in it }
            )
        }
        assertTrue(
            StatusBarBattery.guideText(StatusBarBattery.Brand.SAMSUNG)
                .contains("no finge")
        )
    }

    // ---- Opción -> (porcentaje, icon_blacklist) ----

    private fun planValues(
        brand: StatusBarBattery.Brand,
        option: StatusBarBattery.Option,
        blacklist: String?
    ): Map<String, String?> =
        StatusBarBattery.plan(brand, option, blacklist)
            .associate { it.key to it.value }

    @Test
    fun optionMappingPreservesOtherIcons() {
        val current = "rotate,managed_profile"
        val both = planValues(
            StatusBarBattery.Brand.PIXEL,
            StatusBarBattery.Option.ICONO_Y_NUMERO, current
        )
        assertEquals("1", both["status_bar_show_battery_percent"])
        assertEquals("rotate,managed_profile", both["icon_blacklist"])

        val numberOnly = planValues(
            StatusBarBattery.Brand.PIXEL,
            StatusBarBattery.Option.SOLO_NUMERO, current
        )
        assertEquals("1", numberOnly["status_bar_show_battery_percent"])
        assertEquals(
            "rotate,managed_profile,battery", numberOnly["icon_blacklist"]
        )

        val iconOnly = planValues(
            StatusBarBattery.Brand.SAMSUNG,
            StatusBarBattery.Option.SOLO_ICONO, "battery,rotate"
        )
        assertEquals("0", iconOnly["display_battery_percentage"])
        assertEquals("0", iconOnly["status_bar_show_battery_percent"])
        assertEquals("rotate", iconOnly["icon_blacklist"])

        val none = planValues(
            StatusBarBattery.Brand.XIAOMI,
            StatusBarBattery.Option.NINGUNO, null
        )
        assertEquals("0", none["status_bar_show_battery_percent"])
        assertEquals("battery", none["icon_blacklist"])

        // Mostrar el icono sin otros ocultos: borrar la clave.
        val showIcon = planValues(
            StatusBarBattery.Brand.MOTOROLA,
            StatusBarBattery.Option.ICONO_Y_NUMERO, "battery"
        )
        assertNull(showIcon["icon_blacklist"])
    }

    @Test
    fun blacklistParsingAndIdempotence() {
        assertEquals(
            listOf("rotate", "battery"),
            StatusBarBattery.parseBlacklist(" rotate, battery,rotate, ")
        )
        assertTrue(StatusBarBattery.iconHidden("rotate,battery"))
        assertFalse(StatusBarBattery.iconHidden("rotate"))
        assertFalse(StatusBarBattery.iconHidden(null))
        // Ocultar dos veces no duplica «battery».
        assertEquals(
            "rotate,battery",
            StatusBarBattery.blacklistFor("rotate,battery", false)
        )
        assertEquals(
            "rotate",
            StatusBarBattery.blacklistFor("battery,rotate,battery", true)
        )
        assertNull(StatusBarBattery.blacklistFor(null, true))
        assertEquals(
            "battery", StatusBarBattery.blacklistFor("", false)
        )
    }

    // ---- Restaurar original ----

    @Test
    fun restorePlanReturnsToOriginals() {
        val originals = listOf(
            OriginalValue(
                OriginalTarget.SYSTEM, "display_battery_percentage", "1"
            ),
            OriginalValue(
                OriginalTarget.SECURE, "icon_blacklist", "rotate,vpn"
            )
        )
        val writes = StatusBarBattery.restorePlan(originals)
        assertEquals(2, writes.size)
        assertEquals(SettingNamespace.SYSTEM, writes[0].namespace)
        assertEquals("1", writes[0].value)
        assertEquals(SettingNamespace.SECURE, writes[1].namespace)
        assertEquals("rotate,vpn", writes[1].value)

        // Clave que no existía (o lista vacía): restaurar es borrarla.
        val absent = StatusBarBattery.restorePlan(
            listOf(
                OriginalValue(
                    OriginalTarget.SYSTEM,
                    "status_bar_show_battery_percent", null
                ),
                OriginalValue(OriginalTarget.SECURE, "icon_blacklist", "")
            )
        )
        assertNull(absent[0].value)
        assertNull(absent[1].value)
        assertEquals(
            "settings delete system status_bar_show_battery_percent",
            StatusBarBattery.shellCommand(absent[0])
        )
        assertEquals(
            "settings delete secure icon_blacklist",
            StatusBarBattery.shellCommand(absent[1])
        )
    }

    @Test
    fun originalsRoundTripAndFirstCaptureWins() {
        val first = listOf(
            OriginalValue(
                OriginalTarget.SYSTEM, "display_battery_percentage", null
            ),
            OriginalValue(
                OriginalTarget.SECURE, "icon_blacklist", "rotate"
            )
        )
        val decoded = Extras250Logic.decodeOriginals(
            Extras250Logic.encodeOriginals(first)
        )
        assertEquals(first, decoded)
        // Un segundo cambio no pisa el original previo a Baterion.
        val merged = Extras250Logic.mergeOriginals(
            first,
            listOf(
                OriginalValue(
                    OriginalTarget.SYSTEM,
                    "display_battery_percentage", "0"
                ),
                OriginalValue(
                    OriginalTarget.SECURE, "icon_blacklist", "battery"
                )
            )
        )
        assertEquals(first, merged)
    }

    // ---- Verificación por lectura y comandos whitelist ----

    @Test
    fun matchesExpectedByReadBack() {
        val percent = StatusBarBattery.SettingWrite(
            SettingNamespace.SYSTEM, "status_bar_show_battery_percent", "1"
        )
        assertTrue(StatusBarBattery.matchesExpected(percent, "1"))
        assertFalse(StatusBarBattery.matchesExpected(percent, "0"))
        assertFalse(StatusBarBattery.matchesExpected(percent, null))

        val blacklist = StatusBarBattery.SettingWrite(
            SettingNamespace.SECURE, "icon_blacklist", "rotate,battery"
        )
        assertTrue(
            StatusBarBattery.matchesExpected(blacklist, "rotate, battery")
        )
        assertFalse(
            StatusBarBattery.matchesExpected(blacklist, "rotate")
        )

        val delete = StatusBarBattery.SettingWrite(
            SettingNamespace.SECURE, "icon_blacklist", null
        )
        assertTrue(StatusBarBattery.matchesExpected(delete, null))
        assertTrue(StatusBarBattery.matchesExpected(delete, ""))
        assertFalse(StatusBarBattery.matchesExpected(delete, "battery"))
    }

    @Test
    fun shellCommandsFitWhitelistAndRejectFreeText() {
        val regexes = StatusBarBattery.REQUIRED_SHELL_WHITELIST
            .map { Regex(it) }
        for (brand in StatusBarBattery.Brand.entries) {
            for (option in StatusBarBattery.Option.entries) {
                for (write in StatusBarBattery.plan(
                    brand, option, "rotate,managed_profile"
                )) {
                    val command = StatusBarBattery.shellCommand(write)
                    assertTrue(
                        "sin comando para $write", command != null
                    )
                    assertTrue(
                        "fuera de whitelist: $command",
                        regexes.any { it.matches(command!!) }
                    )
                }
            }
        }
        // Restaurar un original que no era 0/1 también encaja.
        val restore = StatusBarBattery.SettingWrite(
            SettingNamespace.SYSTEM, "display_battery_percentage", "2"
        )
        assertTrue(
            regexes.any {
                it.matches(StatusBarBattery.shellCommand(restore)!!)
            }
        )
        // Texto libre / inyección: sin comando.
        assertNull(
            StatusBarBattery.shellCommand(
                StatusBarBattery.SettingWrite(
                    SettingNamespace.SECURE, "icon_blacklist",
                    "battery; rm -rf /"
                )
            )
        )
        assertNull(
            StatusBarBattery.shellCommand(
                StatusBarBattery.SettingWrite(
                    SettingNamespace.SYSTEM, "otra_clave", "1"
                )
            )
        )
    }

    @Test
    fun honestMessagesNeverClaimVisualApplied() {
        val samsung = StatusBarBattery.appliedMessage(
            StatusBarBattery.Brand.SAMSUNG,
            StatusBarBattery.Option.SOLO_ICONO
        )
        assertTrue(samsung.contains("confirmación visual es tuya"))
        assertTrue(samsung.contains("One UI"))
        val xiaomi = StatusBarBattery.appliedMessage(
            StatusBarBattery.Brand.XIAOMI,
            StatusBarBattery.Option.SOLO_NUMERO
        )
        assertTrue(xiaomi.contains("Indicador de batería"))
        assertTrue(
            StatusBarBattery.rejectedMessage(
                StatusBarBattery.Brand.PIXEL,
                StatusBarBattery.Option.NINGUNO
            ).contains("no se da por")
        )
    }

    @Test
    fun masterPlanRestoresStatusBarWhenOriginalSaved() {
        assertEquals(
            listOf(Mods250Logic.MasterAction.RESTAURAR_BARRA_BATERIA),
            Mods250Logic.masterPlan(
                masterOn = false,
                applied = Mods250Logic.AppliedMods(
                    statusBarOriginalSaved = true
                )
            )
        )
        assertTrue(
            Mods250Logic.masterPlan(
                masterOn = false,
                applied = Mods250Logic.AppliedMods()
            ).isEmpty()
        )
    }
}
