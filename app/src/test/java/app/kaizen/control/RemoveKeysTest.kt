package app.kaizen.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** La acción `REMOVE` solo acepta favoritos y capítulos vistos bien formados, pocos y sin repetir; ante cualquier duda no quita nada. */
class RemoveKeysTest {
    private fun ok(raw: String?) = (RemoveKeys.parse(raw) as RemoveKeys.Parsed.Ok).keys
    private fun error(raw: String?) = (RemoveKeys.parse(raw) as RemoveKeys.Parsed.Error).reason

    @Test
    fun `acepta favoritos y capitulos vistos, quita espacios y repetidas`() {
        assertEquals(listOf("f/animeav1:x", "r/animeav1:x#1.0"), ok(" f/animeav1:x , r/animeav1:x#1.0,f/animeav1:x,, "))
    }

    @Test
    fun `sin claves o con demasiadas se rechaza`() {
        assertTrue("Faltan" in error(null))
        assertTrue("Faltan" in error(" , "))
        val many = (1..RemoveKeys.MAX + 1).joinToString(",") { "f/animeav1:s$it" }
        assertTrue("Demasiadas" in error(many))
        assertEquals(RemoveKeys.MAX, ok((1..RemoveKeys.MAX).joinToString(",") { "f/animeav1:s$it" }).size)
    }

    @Test
    fun `progreso, estados, enlaces y claves mal formadas se rechazan, y una mala invalida todas`() {
        for (bad in listOf("c/animeav1:x#1.0", "e/animeav1:x", "l/animeav1:x", "x/animeav1:x", "f/sinslug", "f/:slug", "r/animeav1:x", "r/animeav1:x#NaN", "animeav1:x")) {
            assertTrue(bad, "no válidas" in error(bad))
        }
        assertTrue("1 clave(s) no válidas" in error("f/animeav1:bueno,l/animeav1:malo"))
    }

    @Test
    fun `el numero de capitulo vale con o sin decimales y una clave demasiado larga se rechaza`() {
        assertEquals(listOf("r/animeav1:x#1", "r/animeav1:x#1.0"), ok("r/animeav1:x#1,r/animeav1:x#1.0"))
        assertTrue("no válidas" in error("f/animeav1:" + "a".repeat(500)))
    }
}
