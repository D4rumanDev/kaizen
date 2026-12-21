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
}
