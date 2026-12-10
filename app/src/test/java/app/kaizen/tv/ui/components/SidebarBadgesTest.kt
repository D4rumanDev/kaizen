package app.kaizen.tv.ui.components

import app.kaizen.commons.inheritFirstSeen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SidebarBadgesTest {
    private fun line(s: SourcesSignals) = sourcesBadge(s)?.line

    @Test
    fun `sin problemas no hay badge`() = assertNull(sourcesBadge(SourcesSignals(selected = 3)))

    @Test
    fun `sale solo la causa mas grave`() {
        val all = SourcesSignals(offline = true, clockWrong = true, cloudflareFails = true, warpUp = true, selected = 3, failing = 1)
        assertEquals("Sin Internet", line(all))
        assertEquals("Hora incorrecta", line(all.copy(offline = false)))
        assertEquals("Cloudflare falla", line(all.copy(offline = false, clockWrong = false)))
        assertEquals("1 fuente falla", line(all.copy(offline = false, clockWrong = false, cloudflareFails = false)))
        assertEquals("WARP activo", line(SourcesSignals(warpUp = true)))
    }

    @Test
    fun `cuenta las que fallan y distingue todas en pausa`() {
        assertEquals("2", sourcesBadge(SourcesSignals(selected = 3, down = 1, failing = 1))?.symbol)
        assertEquals("Todas en pausa", line(SourcesSignals(selected = 2, down = 2)))
    }

    private data class Copy(val episode: String, val source: String, val addedAt: Long)

    @Test
    fun `la copia de otra fuente de un episodio ya visto no pasa por nueva`() {
        val inherit = { fresh: Copy, stored: Copy ->
            inheritFirstSeen(listOf(fresh), listOf(stored), { listOf(it.episode) }, { it.addedAt }, { c, at -> c.copy(addedAt = at) }).single()
        }
        val first = inherit(Copy("serie|1", "b", 2000), Copy("serie|1", "a", 1000))
        assertEquals(1000L, first.addedAt)
        // La siguiente recarga, con la otra copia guardada: sigue sin moverse.
        assertEquals(1000L, inherit(Copy("serie|1", "a", 3000), first).addedAt)
        assertEquals(2000L, inherit(Copy("serie|2", "b", 2000), first).addedAt)
    }
}
