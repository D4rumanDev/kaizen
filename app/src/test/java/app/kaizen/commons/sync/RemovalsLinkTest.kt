package app.kaizen.commons.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Las lápidas de los enlaces con AniList («l/fuente:slug»): se leen, se anotan, viajan y no se confunden con favoritos ni capítulos. */
class RemovalsLinkTest {
    private val day = 86_400_000L

    @Test
    fun `la clave de un enlace es l barra ficha y se lee como enlace`() {
        assertEquals("l/animeflv:air", Removals.linkKey("animeflv:air"))
        val parsed = Removals.parse("l/animeflv:air")!!
        assertTrue(parsed.link)
        assertFalse(parsed.favorite || parsed.progress || parsed.status)
        assertEquals("animeflv", parsed.source)
        assertEquals("air", parsed.slug)
        assertNull(parsed.number)
    }

    @Test
    fun `una clave de enlace mal formada se rechaza`() {
        for (bad in listOf("l/", "l/animeflv", "l/:slug", "l/animeflv:", "l/" + "a:".padEnd(460, 'x'))) assertNull("«$bad»", Removals.parse(bad))
    }

    @Test
    fun `las claves de antes se leen igual`() {
        assertTrue(Removals.parse("f/a:b")!!.favorite)
        assertEquals(3.0, Removals.parse("r/a:b#3.0")!!.number!!, 0.0)
        assertTrue(Removals.parse("e/a:b")!!.status)
        assertFalse(Removals.parse("f/a:b")!!.link)
    }

    @Test
    fun `anotar un enlace quitado lo deja en las lapidas propias con su fecha`() {
        val state = Removals.State(listOf("f/a:b"), mapOf("f/x:y" to 1L), listOf("seen"))
        val next = Removals.withLinkRemoved(state, "animeflv:air", 77L)
        assertEquals(77L, next.removed["l/animeflv:air"])
        assertEquals(1L, next.removed["f/x:y"])
        assertEquals(state.base, next.base)
        assertEquals(state.seen, next.seen)
        // Quitarlo otra vez mas tarde sube la fecha; una anotacion mas antigua no la baja.
        assertEquals(90L, Removals.withLinkRemoved(next, "animeflv:air", 90L).removed["l/animeflv:air"])
        assertEquals(77L, Removals.withLinkRemoved(next, "animeflv:air", 10L).removed["l/animeflv:air"])
    }

    @Test
    fun `la lapida de un enlace se conserva entre sincronizaciones hasta que caduca`() {
        val now = 100 * day
        val old = mapOf("l/animeflv:air" to now - 10 * day, "l/animeflv:viejo" to now - 91 * day)
        val kept = Removals.nextRemoved(old, emptyList(), { null }, now)
        assertEquals(setOf("l/animeflv:air"), kept.keys)
    }

    @Test
    fun `las lapidas de enlaces pasan la limpieza de una copia ajena`() {
        val now = 100 * day
        val clean = Removals.sanitize(mapOf("l/animeflv:air" to now - day, "l/malo" to now, "l/animeflv:futuro" to now + 2 * day), now)
        assertEquals(setOf("l/animeflv:air"), clean.keys)
    }

    @Test
    fun `las funciones de claves no confunden un enlace con un capitulo ni lanzan`() {
        val presence = SyncKeys.Presence(emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), emptySet()) { _, _ -> 5L }
        assertNull(presence.isPresent("l/animeflv:air"))
        assertEquals("l/animeflv:air", SyncKeys.canon("l/animeflv:air") { _, _ -> 5L })
        assertFalse(SyncKeys.changedAfter("l/animeflv:air", 1L, { _, _ -> 99L }, { _, _, _ -> 99L }))
        var calls = 0
        val target = object : SyncKeys.Target {
            override fun removeFavorite(source: String, slug: String) = true.also { calls++ }
            override fun removeRecord(source: String, slug: String, number: Double) = true.also { calls++ }
            override fun removeProgress(source: String, slug: String, number: Double) = true.also { calls++ }
            override fun removeStatus(source: String, slug: String) = true.also { calls++ }
        }
        assertEquals(0, SyncKeys.remove(listOf("l/animeflv:air"), target))
        assertEquals(0, calls)
        assertNotNull(Removals.parse("l/animeflv:air"))
    }
}
