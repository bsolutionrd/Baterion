package com.baterion.app

import com.baterion.app.domain.StatusBarBattery
import com.baterion.app.domain.StatusBarIcons266
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM de «Iconos de la barra» 2.6.6: slots AOSP reales,
 * alias Samsung, preservar lo no gestionado (battery incluido),
 * original/restaurar sin pisar cambios ajenos, verificación por
 * lectura y mensajes honestos. La escritura real y si la marca
 * obedece la clave solo se comprueban en el teléfono.
 */
class StatusBarIcons266Test {

    private val pixel = StatusBarBattery.Brand.PIXEL
    private val samsung = StatusBarBattery.Brand.SAMSUNG
    private val icon = StatusBarIcons266.Icon::class

    @Test
    fun slotsAospReales() {
        val byIcon = StatusBarIcons266.Icon.entries
            .associate { it.name to it.slots }
        assertEquals(listOf("alarm_clock"), byIcon["ALARMA"])
        assertEquals(listOf("nfc"), byIcon["NFC"])
        assertEquals(listOf("bluetooth"), byIcon["BLUETOOTH"])
        assertEquals(listOf("wifi"), byIcon["WIFI"])
        assertEquals(listOf("volume"), byIcon["VOLUMEN"])
        assertEquals(listOf("airplane"), byIcon["MODO_AVION"])
        assertEquals(listOf("location"), byIcon["UBICACION"])
        assertEquals(listOf("mobile"), byIcon["DATOS_MOVILES"])
        assertEquals(listOf("zen"), byIcon["NO_MOLESTAR"])
        // battery NO se gestiona aquí: es de StatusBarBattery.
        assertFalse(
            "battery" in StatusBarIcons266.MANAGED_SLOTS
        )
        assertTrue(icon.java.enumConstants.isNotEmpty())
    }

    @Test
    fun ocultarPreservaElRestoYBaterria() {
        val result = StatusBarIcons266.blacklistFor(
            "battery,rotate,slot_raro_de_marca",
            setOf(
                StatusBarIcons266.Icon.ALARMA,
                StatusBarIcons266.Icon.NFC
            ),
            pixel
        )
        // rotate es gestionado y no está en hide: vuelve a mostrarse.
        assertEquals(
            "battery,slot_raro_de_marca,alarm_clock,nfc",
            result
        )
    }

    @Test
    fun mostrarQuitaSoloLoGestionado() {
        val result = StatusBarIcons266.blacklistFor(
            "battery,alarm_clock,nfc,bluetooth",
            setOf(StatusBarIcons266.Icon.BLUETOOTH),
            pixel
        )
        assertEquals("battery,bluetooth", result)
        // Sin nada que ocultar y sin resto: borrar la clave.
        assertNull(
            StatusBarIcons266.blacklistFor(
                "alarm_clock,nfc", emptySet(), pixel
            )
        )
        // Con battery presente, mostrar todo lo gestionado lo respeta.
        assertEquals(
            "battery",
            StatusBarIcons266.blacklistFor(
                "battery,alarm_clock", emptySet(), pixel
            )
        )
    }

    @Test
    fun samsungAnadeAliasYLosReconoce() {
        val written = StatusBarIcons266.blacklistFor(
            null,
            setOf(
                StatusBarIcons266.Icon.NFC,
                StatusBarIcons266.Icon.NO_MOLESTAR
            ),
            samsung
        )
        assertEquals("zen,do_not_disturb,nfc,nfc_on", written)
        // Solo el alias en la lista ya cuenta como oculto.
        assertEquals(
            setOf(StatusBarIcons266.Icon.NFC),
            StatusBarIcons266.hiddenIcons("nfc_on", samsung)
        )
        // En Pixel no se escriben alias Samsung.
        assertEquals(
            "nfc",
            StatusBarIcons266.blacklistFor(
                null, setOf(StatusBarIcons266.Icon.NFC), pixel
            )
        )
        // Y al mostrar en Pixel se limpia también un alias heredado.
        assertNull(
            StatusBarIcons266.blacklistFor(
                "nfc_on", emptySet(), pixel
            )
        )
    }

    @Test
    fun sincronizacionOcultaSusDosSlots() {
        assertEquals(
            "sync_active,sync_failing",
            StatusBarIcons266.blacklistFor(
                null,
                setOf(StatusBarIcons266.Icon.SINCRONIZACION),
                pixel
            )
        )
        assertEquals(
            setOf(StatusBarIcons266.Icon.SINCRONIZACION),
            StatusBarIcons266.hiddenIcons("sync_failing", pixel)
        )
    }

    @Test
    fun toggleSobreListaActual() {
        assertEquals(
            "battery,alarm_clock",
            StatusBarIcons266.toggledBlacklist(
                "battery", StatusBarIcons266.Icon.ALARMA,
                hide = true, brand = pixel
            )
        )
        assertEquals(
            "battery",
            StatusBarIcons266.toggledBlacklist(
                "battery,alarm_clock", StatusBarIcons266.Icon.ALARMA,
                hide = false, brand = pixel
            )
        )
    }

    @Test
    fun comandoShellEncajaEnListaBlancaExistente() {
        val cmd = StatusBarIcons266.shellCommand(
            "battery",
            setOf(
                StatusBarIcons266.Icon.ALARMA,
                StatusBarIcons266.Icon.BLUETOOTH
            ),
            pixel
        )
        assertEquals(
            "settings put secure icon_blacklist " +
                "battery,alarm_clock,bluetooth",
            cmd
        )
        val regex = Regex(
            StatusBarIcons266.REQUIRED_SHELL_WHITELIST.single()
        )
        assertTrue(regex.matches(cmd!!))
        assertTrue(regex.matches("settings delete secure icon_blacklist"))
        assertTrue(regex.matches("settings get secure icon_blacklist"))
        // Sin inyección posible: texto libre no encaja.
        assertFalse(
            regex.matches(
                "settings put secure icon_blacklist a;rm -rf /"
            )
        )
        // Borrar la clave cuando no queda nada.
        assertEquals(
            "settings delete secure icon_blacklist",
            StatusBarIcons266.shellCommand(
                "alarm_clock", emptySet(), pixel
            )
        )
    }

    @Test
    fun originalPrimeroMandaYRestauraSinPisar() {
        // Primer cambio: original con alarma oculta y battery visible.
        var encoded = StatusBarIcons266.mergeOriginal(
            null, "alarm_clock"
        )
        // Segundo cambio: el original no se sobrescribe.
        encoded = StatusBarIcons266.mergeOriginal(
            encoded, "alarm_clock,nfc,battery"
        )
        assertEquals("v1:value:alarm_clock", encoded)
        // Restaurar con battery cambiado después: se repone la
        // alarma y se respeta battery (cambio de la otra función).
        assertEquals(
            "battery,alarm_clock",
            StatusBarIcons266.restoreValue(
                encoded, "battery,nfc", pixel
            )
        )
    }

    @Test
    fun originalAusenteRestauraMostrandoLoGestionado() {
        val encoded = StatusBarIcons266.encodeOriginal(null)
        assertEquals("v1:absent", encoded)
        assertTrue(StatusBarIcons266.decodeOriginal(encoded).saved)
        assertNull(StatusBarIcons266.decodeOriginal(encoded).raw)
        assertEquals(
            "battery",
            StatusBarIcons266.restoreValue(
                encoded, "battery,alarm_clock,nfc", pixel
            )
        )
        // Texto raro = nada guardado; restaurar no toca la lista.
        assertFalse(
            StatusBarIcons266.decodeOriginal("basura;;").saved
        )
        assertEquals(
            "alarm_clock",
            StatusBarIcons266.restoreValue(
                "basura;;", "alarm_clock", pixel
            )
        )
        assertFalse(StatusBarIcons266.decodeOriginal(null).saved)
    }

    @Test
    fun verificacionPorLectura() {
        val hide = setOf(
            StatusBarIcons266.Icon.ALARMA,
            StatusBarIcons266.Icon.NFC
        )
        val ok = StatusBarIcons266.verify(
            hide, "battery,nfc,alarm_clock", pixel
        )
        assertTrue(ok.confirmed)
        assertEquals(hide, ok.hiddenConfirmed)

        val missing = StatusBarIcons266.verify(hide, "alarm_clock", pixel)
        assertFalse(missing.confirmed)
        assertEquals(
            setOf(StatusBarIcons266.Icon.NFC), missing.missing
        )

        val extra = StatusBarIcons266.verify(
            hide, "alarm_clock,nfc,bluetooth", pixel
        )
        assertFalse(extra.confirmed)
        assertEquals(
            setOf(StatusBarIcons266.Icon.BLUETOOTH), extra.extraHidden
        )
        // Lo no gestionado no rompe la confirmación.
        assertTrue(
            StatusBarIcons266.verify(
                hide, "battery,slot_de_marca,alarm_clock,nfc", pixel
            ).confirmed
        )
    }

    @Test
    fun seleccionParaPrefsIdaYVuelta() {
        val hide = setOf(
            StatusBarIcons266.Icon.WIFI,
            StatusBarIcons266.Icon.ALARMA
        )
        val encoded = StatusBarIcons266.encodeSelection(hide)
        assertEquals("ALARMA,WIFI", encoded)
        assertEquals(hide, StatusBarIcons266.decodeSelection(encoded))
        assertEquals(
            setOf(StatusBarIcons266.Icon.ALARMA),
            StatusBarIcons266.decodeSelection("ALARMA,NO_EXISTE,")
        )
        assertTrue(StatusBarIcons266.decodeSelection(null).isEmpty())
        assertTrue(StatusBarIcons266.decodeSelection("").isEmpty())
    }

    @Test
    fun mensajesHonestosSamsung() {
        val note = StatusBarIcons266.brandNote(samsung)!!
        assertTrue(note.contains("puede ser ignorada"))
        assertTrue(note.contains("QuickStar"))
        val applied = StatusBarIcons266.appliedMessage(
            samsung, setOf(StatusBarIcons266.Icon.ALARMA)
        )
        assertTrue(applied.contains("confirmado por lectura"))
        assertTrue(applied.contains("Mira tu barra"))
        assertTrue(applied.contains("puede ignorar la clave"))
        val guide = StatusBarIcons266.guideText(samsung)
        assertTrue(guide.contains("no finge"))
        val rejected = StatusBarIcons266.rejectedMessage(
            samsung,
            StatusBarIcons266.verify(
                setOf(StatusBarIcons266.Icon.NFC), "", samsung
            )
        )
        assertTrue(rejected.contains("no se da por aplicado"))
    }
}
