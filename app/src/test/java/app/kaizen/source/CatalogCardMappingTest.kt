package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogCardMappingTest {
    private val entry = CatalogEntry("1", name = "Alpha", score = 8.0, votes = 12, year = 2020, updatedAt = 1)

    @Test
    fun `la tarjeta elige primero la fuente activa segun prioridad aunque los enlaces vengan desordenados`() {
        val links = listOf(
            CatalogLink("1", "animeflv", "alpha", aid = 11),
            CatalogLink("1", "verani", "alpha-tv", aid = 22)
        )

        val card = Catalog.cardOf(entry, links, listOf("verani", "animeflv"))!!

        assertEquals("verani", card.source)
        assertEquals("alpha-tv", card.slug)
        assertEquals(22, card.aid)
    }

    @Test
    fun `dentro de la fuente elegida gana slug base y luego el menor slug`() {
        val links = listOf(
            CatalogLink("1", "animeflv", "alpha-z-latino", aid = 33),
            CatalogLink("1", "animeflv", "alpha-z", aid = 22),
            CatalogLink("1", "animeflv", "alpha-a", aid = 11)
        )

        val card = Catalog.cardOf(entry, links, listOf("animeflv"))!!

        assertEquals("alpha-a", card.slug)
        assertEquals(11, card.aid)
    }

    @Test
    fun `nota y ano por lote se devuelven por ficha exacta y omiten datos vacios`() {
        val links = listOf(
            CatalogLink("1", "verani", "alpha", aid = 22),
            CatalogLink("1", "animeflv", "alpha-latino", aid = 33),
            CatalogLink("2", "verani", "beta", aid = 44)
        )
        val entries = listOf(
            entry,
            CatalogEntry("2", name = "Beta", score = 0.0, votes = 0, year = null, updatedAt = 1)
        )

        val result = Catalog.scoreYearsFrom(
            listOf("verani" to "alpha", "verani" to "beta", "animeflv" to "missing"), links, entries
        )

        assertEquals(mapOf(("verani" to "alpha") to (8.0 to 2020)), result)
    }
}
