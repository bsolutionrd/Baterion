package com.baterion.app

import com.baterion.app.domain.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8.1: apps gastonas encontrables por su nombre claro. */
class Fixes281Test {

    @Test
    fun `buscador encuentra apps gastonas por nombre claro`() {
        val results = SettingsSearch.search("apps gastonas segundo plano")
        assertTrue(results.isNotEmpty())
        assertEquals("vigilante_apps", results.first().id)
        assertEquals(
            "Apps gastonas en segundo plano", results.first().title
        )
        assertEquals(
            SettingsSearch.Destination.DRENAJE,
            results.first().destination
        )
    }

    @Test
    fun `buscador entiende calma y reactivar sola`() {
        val ids = SettingsSearch.search("calma reactivar sola")
            .map { it.id }
        assertTrue("vigilante_apps" in ids)
        assertTrue(
            "vigilante_apps" in
                SettingsSearch.search("vigilante").map { it.id }
        )
    }
}
