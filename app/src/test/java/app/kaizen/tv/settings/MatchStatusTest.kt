package app.kaizen.tv.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo que enseña la pantalla de dudas de AniList sobre el emparejado en segundo plano y cuándo deja lanzarlo a mano. */
class MatchStatusTest {
    @Test
    fun `apagado dice donde encenderlo y no deja lanzar`() {
        val s = MatchStatus.of(enabled = false, activity = "", launched = false)
        assertTrue(s.text.contains("apagado")); assertFalse(s.canStart)
    }

    @Test
    fun `en marcha enseña lo que hace y no deja lanzar otra vez`() {
        val s = MatchStatus.of(enabled = true, activity = "Emparejando… 120 de 800 fichas en esta pasada", launched = false)
        assertEquals("Emparejando… 120 de 800 fichas en esta pasada", s.text); assertFalse(s.canStart)
    }

    @Test
    fun `en pausa enseña el motivo y no deja lanzar porque sigue reintentando`() {
        val s = MatchStatus.of(enabled = true, activity = "En pausa: reproduciendo", launched = false)
        assertEquals("En pausa: reproduciendo", s.text); assertFalse(s.canStart)
    }

    @Test
    fun `sin actividad espera su turno y deja lanzar ahora`() {
        val s = MatchStatus.of(enabled = true, activity = "", launched = false)
        assertTrue(s.text.contains("Al día")); assertTrue(s.canStart)
    }

    @Test
    fun `recien lanzado dice que arranca y no deja pulsar de nuevo`() {
        val s = MatchStatus.of(enabled = true, activity = "", launched = true)
        assertTrue(s.text.contains("Arrancando")); assertFalse(s.canStart)
    }
}
