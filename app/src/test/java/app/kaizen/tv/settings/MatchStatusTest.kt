package app.kaizen.tv.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo que enseña la pantalla de dudas de AniList sobre el emparejado en segundo plano. */
class MatchStatusTest {
    @Test
    fun `apagado dice donde encenderlo`() {
        assertTrue(MatchStatus.text(enabled = false, activity = "").contains("apagado"))
    }

    @Test
    fun `en marcha enseña lo que hace`() {
        assertEquals("Emparejando… 120 de 800 fichas en esta pasada", MatchStatus.text(enabled = true, activity = "Emparejando… 120 de 800 fichas en esta pasada"))
    }

    @Test
    fun `en pausa enseña el motivo`() {
        assertEquals("En pausa: reproduciendo", MatchStatus.text(enabled = true, activity = "En pausa: reproduciendo"))
    }

    @Test
    fun `sin actividad espera su turno`() {
        assertTrue(MatchStatus.text(enabled = true, activity = "").contains("Al día"))
    }
}
