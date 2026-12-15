package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionRulesTest {
    private fun rec(anime: Long, v: Veredicto, fecha: Long, fiable: Boolean = true, vista: Long = fecha) =
        DecisionRecord("animeav1", "x", anime, v, fecha, fiable, vista)

    private fun effective(vararg r: DecisionRecord) = DecisionRules.effective(r.toList())

    @Test
    fun `sin decisiones no hay enlace ni rechazos`() {
        val e = effective()
        assertNull(e.link)
        assertTrue(e.rejected.isEmpty())
        assertTrue(e.undecided.isEmpty())
    }

    @Test
    fun `un si vigente es el enlace y un no vigente es un rechazo`() {
        val e = effective(rec(1, Veredicto.SI, 10), rec(2, Veredicto.NO, 10))
        assertEquals(1L, e.link)
        assertEquals(setOf(2L), e.rejected)
    }

    @Test
    fun `entre un si y un no al mismo anime gana la fecha mas reciente`() {
        assertEquals(1L, effective(rec(1, Veredicto.NO, 10), rec(1, Veredicto.SI, 20)).link)
        assertEquals(setOf(1L), effective(rec(1, Veredicto.SI, 10), rec(1, Veredicto.NO, 20)).rejected)
        assertNull(effective(rec(1, Veredicto.SI, 10), rec(1, Veredicto.NO, 20)).link)
    }

    @Test
    fun `en un empate exacto entre si y no gana el no`() {
        val e = effective(rec(1, Veredicto.SI, 10), rec(1, Veredicto.NO, 10))
        assertNull(e.link)
        assertEquals(setOf(1L), e.rejected)
    }

    @Test
    fun `en un empate entre deshecho y una decision gana deshecho`() {
        val e = effective(rec(1, Veredicto.SI, 10), rec(1, Veredicto.DESHECHO, 10))
        assertNull(e.link)
        assertTrue(e.rejected.isEmpty())
        val f = effective(rec(1, Veredicto.NO, 10), rec(1, Veredicto.DESHECHO, 10))
        assertTrue(f.rejected.isEmpty())
    }

    @Test
    fun `un deshecho mas nuevo retira la decision y uno mas viejo no`() {
        assertNull(effective(rec(1, Veredicto.SI, 10), rec(1, Veredicto.DESHECHO, 20)).link)
        assertEquals(1L, effective(rec(1, Veredicto.DESHECHO, 10), rec(1, Veredicto.SI, 20)).link)
    }

    @Test
    fun `un deshecho no caduca con el paso del tiempo`() {
        val noventaYUnDias = 91L * 24 * 3600 * 1000
        val e = effective(rec(1, Veredicto.NO, 1_000), rec(1, Veredicto.DESHECHO, 2_000), rec(2, Veredicto.SI, 1_000 + noventaYUnDias))
        assertTrue("el no deshecho sigue deshecho", e.rejected.isEmpty())
        assertEquals(2L, e.link)
    }

    @Test
    fun `una fecha fiable gana siempre a una que no lo es aunque sea mas antigua`() {
        val e = effective(rec(1, Veredicto.SI, 500, fiable = false), rec(1, Veredicto.NO, 100, fiable = true))
        assertNull(e.link)
        assertEquals(setOf(1L), e.rejected)
    }

    @Test
    fun `una fecha futura cuenta como mucho como la hora en que se vio`() {
        val futuro = 9_000L
        // El no lleva fecha del futuro pero se vio en 100: vale 100 y pierde contra el si de 200.
        val e = effective(rec(1, Veredicto.NO, futuro, vista = 100), rec(1, Veredicto.SI, 200))
        assertEquals(1L, e.link)
        assertTrue(e.rejected.isEmpty())
    }

    @Test
    fun `una fecha pasada no se adelanta aunque se haya visto despues`() {
        val e = effective(rec(1, Veredicto.NO, 100, vista = 5_000), rec(1, Veredicto.SI, 200))
        assertEquals(1L, e.link)
    }

    @Test
    fun `con dos si a animes distintos el vigente es el mas reciente`() {
        assertEquals(2L, effective(rec(1, Veredicto.SI, 10), rec(2, Veredicto.SI, 20)).link)
        assertEquals(1L, effective(rec(1, Veredicto.SI, 30), rec(2, Veredicto.SI, 20)).link)
    }

    @Test
    fun `un no a un anime no choca con un si a otro`() {
        val e = effective(rec(1, Veredicto.NO, 50), rec(2, Veredicto.SI, 10))
        assertEquals(2L, e.link)
        assertEquals(setOf(1L), e.rejected)
    }

    @Test
    fun `varios no sobre una misma ficha se recuerdan todos`() {
        val e = effective(rec(1, Veredicto.NO, 10), rec(2, Veredicto.NO, 20))
        assertEquals(setOf(1L, 2L), e.rejected)
        assertNull(e.link)
    }

    @Test
    fun `deshacer el no a un anime deja el no a otro`() {
        val e = effective(rec(1, Veredicto.NO, 10), rec(2, Veredicto.NO, 10), rec(1, Veredicto.DESHECHO, 20))
        assertEquals(setOf(2L), e.rejected)
    }

    @Test
    fun `un si y un no contrarios sin fecha fiable ninguno gana y la ficha vuelve a ser duda`() {
        val e = effective(rec(1, Veredicto.SI, 10, fiable = false), rec(1, Veredicto.NO, 20, fiable = false))
        assertNull(e.link)
        assertTrue(e.rejected.isEmpty())
        assertEquals(listOf(Contested(1)), e.undecided)
    }

    @Test
    fun `un si sin fecha fiable contra un no fiable no es un par sin decidir`() {
        val e = effective(rec(1, Veredicto.SI, 10, fiable = false), rec(1, Veredicto.NO, 5, fiable = true))
        assertTrue(e.undecided.isEmpty())
        assertEquals(setOf(1L), e.rejected)
    }

    @Test
    fun `el resultado no depende del orden en que llegan las decisiones`() {
        val todas = listOf(
            rec(1, Veredicto.SI, 10), rec(1, Veredicto.NO, 30), rec(2, Veredicto.SI, 20),
            rec(3, Veredicto.NO, 5), rec(3, Veredicto.DESHECHO, 5), rec(1, Veredicto.DESHECHO, 30)
        )
        val base = DecisionRules.effective(todas)
        repeat(20) { assertEquals(base, DecisionRules.effective(todas.shuffled(java.util.Random(it.toLong())))) }
    }
}
