package app.kaizen.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** El candidato de una duda sale del catálogo si ya está descargado y solo se pide a AniList si falta; lo pedido se guarda. */
class AnilistCandidateTest {
    private fun raw(id: Long) = AnilistFichaRaw(id, null, """{"id":$id,"title":{"romaji":"R$id"},"seasonYear":2020,"format":"TV"}""", "R$id", null, null, 2020, "TV", 70, "FINISHED")

    private class Spy(val stored: Map<Long, AnimeFicha> = emptyMap(), val remote: Map<Long, AnilistFichaRaw> = emptyMap()) {
        val fetched = mutableListOf<Long>()
        val saved = mutableListOf<Pair<Long, Long>>()
        fun candidate(id: Long, now: Long = 5L) = runBlocking {
            AnilistReview.candidate(id, stored = { stored[it] }, fetch = { fetched += it; remote[it] }, save = { raw, at -> saved += raw.id to at }, now = { now })
        }
    }

    @Test fun `una ficha ya descargada no se pide a AniList`() {
        val spy = Spy(stored = mapOf(9001L to raw(9001).toFicha(1L, null)))
        val found = spy.candidate(9001)
        assertEquals(9001L, found?.id)
        assertEquals("R9001", found?.romaji)
        assertEquals(emptyList<Long>(), spy.fetched)
        assertEquals(emptyList<Pair<Long, Long>>(), spy.saved)
    }

    @Test fun `una ficha que falta se pide y se guarda con la hora`() {
        val spy = Spy(remote = mapOf(9002L to raw(9002)))
        assertEquals(9002L, spy.candidate(9002, now = 77L)?.id)
        assertEquals(listOf(9002L), spy.fetched)
        assertEquals(listOf(9002L to 77L), spy.saved)
    }

    @Test fun `una ficha de una consulta antigua se vuelve a pedir`() {
        val old = raw(9003).toFicha(1L, null).copy(consulta = AnilistClient.FICHA_VERSION - 1)
        val spy = Spy(stored = mapOf(9003L to old), remote = mapOf(9003L to raw(9003)))
        assertNotNull(spy.candidate(9003))
        assertEquals(listOf(9003L), spy.fetched)
    }

    @Test fun `una ficha guardada ilegible se vuelve a pedir`() {
        val broken = raw(9004).toFicha(1L, null).copy(json = AnimeFicha.gzip("no es json"))
        val spy = Spy(stored = mapOf(9004L to broken), remote = mapOf(9004L to raw(9004)))
        assertEquals(9004L, spy.candidate(9004)?.id)
        assertEquals(listOf(9004L), spy.fetched)
    }

    @Test fun `una ficha guardada hace más de 14 días se vuelve a pedir`() {
        val old = raw(9007).toFicha(1L, null)
        val spy = Spy(stored = mapOf(9007L to old), remote = mapOf(9007L to raw(9007)))
        spy.candidate(9007, now = 15L * 24 * 3600 * 1000)
        assertEquals(listOf(9007L), spy.fetched)
    }

    @Test fun `una ficha guardada que no es ni gzip se vuelve a pedir`() {
        val corrupt = raw(9008).toFicha(1L, null).copy(json = byteArrayOf(1, 2, 3))
        val spy = Spy(stored = mapOf(9008L to corrupt), remote = mapOf(9008L to raw(9008)))
        assertEquals(9008L, spy.candidate(9008)?.id)
        assertEquals(listOf(9008L), spy.fetched)
    }

    @Test fun `sin ficha en el catálogo ni en AniList no hay candidato y no se guarda nada`() {
        val spy = Spy()
        assertNull(spy.candidate(9005))
        assertEquals(emptyList<Pair<Long, Long>>(), spy.saved)
    }

    @Test fun `la segunda vez sale de la memoria`() {
        val spy = Spy(remote = mapOf(9006L to raw(9006)))
        spy.candidate(9006)
        spy.candidate(9006)
        assertEquals(listOf(9006L), spy.fetched)
    }
}
