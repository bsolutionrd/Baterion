package com.baterion.app

import com.baterion.app.domain.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Buscador de Ajustes (2.6.4): lógica pura sin acentos ni Android. */
class SettingsSearch264Test {

    private fun ids(query: String) =
        SettingsSearch.search(query).map { it.id }

    @Test
    fun `normaliza acentos mayusculas y signos`() {
        assertEquals("limite de carga", SettingsSearch.normalize("  ¡LÍMITE de Carga! "))
        assertEquals("hz por app", SettingsSearch.normalize("Hz   por-app"))
        assertEquals("", SettingsSearch.normalize("  ¿?¡!  "))
    }

    @Test
    fun `consulta vacia no muestra resultados`() {
        assertTrue(SettingsSearch.search("").isEmpty())
        assertTrue(SettingsSearch.search("   ").isEmpty())
    }

    @Test
    fun `sin acentos encuentra el limite y lleva a Cargando`() {
        val results = SettingsSearch.search("limite")
        assertTrue(results.isNotEmpty())
        assertEquals("limitar_carga", results.first().id)
        assertEquals(
            SettingsSearch.Destination.CARGANDO,
            results.first().destination
        )
        // Con acento y mayúsculas, lo mismo.
        assertEquals(ids("limite"), ids("LÍMITE"))
    }

    @Test
    fun `palabras clave encuentran funciones sin salir en el titulo`() {
        // «tope» y «85» no están en el título del límite.
        assertTrue("limitar_carga" in ids("tope"))
        assertTrue("limitar_carga" in ids("85"))
        // Sinónimos de uso diario.
        assertTrue("hz_pantalla" in ids("hercios"))
        assertTrue("iconos_barra_266" in ids("iconos barra"))
        assertTrue("historial" in ids("backup"))
        assertTrue("respaldo_automatico" in ids("respaldo"))
        assertTrue("widget" in ids("tiles"))
        assertTrue("comunidad" in ids("comunidad"))
        assertTrue("tutorial" in ids("tutorial"))
    }

    @Test
    fun `varias palabras deben coincidir todas`() {
        assertEquals("hz_por_app", ids("hz app").first())
        assertTrue(ids("hz inexistente").isEmpty())
        assertTrue("modo_viaje_266" in ids("viaje"))
    }

    @Test
    fun `sin resultados devuelve lista vacia`() {
        assertTrue(SettingsSearch.search("xilofono cuantico").isEmpty())
    }

    @Test
    fun `el titulo manda sobre detalle y palabras clave`() {
        // «tema» es título de Tema y palabra clave del tutorial.
        assertEquals("tema", ids("tema").first())
        // «widget» es título en Ajustes.
        assertEquals("widget", ids("widget").first())
    }

    @Test
    fun `respeta el limite de resultados`() {
        assertTrue(SettingsSearch.search("bateria", limit = 3).size <= 3)
        assertTrue(SettingsSearch.search("bateria").size <= 12)
    }

    @Test
    fun `catalogo amplio con destinos reales y ids unicos`() {
        val catalog = SettingsSearch.CATALOG
        assertTrue("catálogo amplio", catalog.size >= 50)
        assertEquals(catalog.size, catalog.map { it.id }.toSet().size)
        // Toda entrada de Ajustes lleva sección para el scroll; las
        // demás navegan (Mods/Tutorial/pestaña) y no la necesitan.
        for (entry in catalog) {
            if (entry.destination == SettingsSearch.Destination.AJUSTES) {
                assertTrue(entry.id, !entry.section.isNullOrBlank())
            }
            assertTrue(entry.id, entry.title.isNotBlank())
            assertTrue(entry.id, entry.detail.isNotBlank())
        }
        // Hay funciones de cada destino.
        for (destination in SettingsSearch.Destination.entries) {
            assertTrue(
                destination.name,
                catalog.any { it.destination == destination }
            )
        }
    }
}
