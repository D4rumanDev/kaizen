package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Limpieza de los «no» antiguos (AC20, AC24): solo con copia confirmada, solo ese tipo de fila, y la ficha queda «por decidir». */
class OldRejectionsTest {
    private val decisions = DecisionStore(FakeDecisionRowDao()) { it() }
    private val links = MemFuenteDao()
    private val tx: (() -> Unit) -> Unit = { it() }
    private val remove: (String, String) -> Unit = { f, s -> links.rows.remove(f to s) }

    private fun old(s: String) = AnimeFuente("a", s, null, AnimeFuente.SIN_RESULTADO, AnimeFuente.USUARIO, "manual", 0.0, 5L)

    private fun seed() {
        links.put(listOf(
            old("n1"), old("n2"),
            AnimeFuente("a", "si", 7, AnimeFuente.APLICADO, AnimeFuente.USUARIO, "manual", 1.0, 5L),
            AnimeFuente("a", "auto", 8, AnimeFuente.APLICADO, AnimeFuente.AUTO, "seguro", 0.9, 5L),
            AnimeFuente("a", "rech", null, AnimeFuente.SIN_RESULTADO, AnimeFuente.AUTO, "rechazado", 0.0, 5L)
        ))
        links.puts = 0
    }

    @Test
    fun `preview solo cuenta los no antiguos y no escribe nada`() {
        seed()
        assertEquals(2, OldRejections.preview(links))
        assertEquals(0, links.puts); assertEquals(5, links.rows.size)
        assertFalse(decisions.needsDecision("a", "n1"))
    }

    @Test
    fun `clean sin copia confirmada lanza y no hace nada`() {
        seed()
        assertThrows(IllegalArgumentException::class.java) { OldRejections.clean(links, decisions, remove, tx, backupConfirmed = false) }
        assertEquals(5, links.rows.size); assertFalse(decisions.needsDecision("a", "n1"))
    }

    @Test
    fun `clean con copia elimina solo los no antiguos y deja si y automaticos`() {
        seed()
        assertEquals(2, OldRejections.clean(links, decisions, remove, tx, backupConfirmed = true))
        assertEquals(setOf("si", "auto", "rech"), links.rows.keys.map { it.second }.toSet())
    }

    @Test
    fun `la ficha limpiada queda por decidir y ningun escritor automatico la aplica`() {
        seed()
        OldRejections.clean(links, decisions, remove, tx, backupConfirmed = true)
        assertTrue(decisions.needsDecision("a", "n1")); assertTrue(decisions.needsDecision("a", "n2"))
        val guarded = DecisionGuard(decisions).filterAll(listOf(AnimeFuente("a", "n1", 9, AnimeFuente.APLICADO, AnimeFuente.AUTO, "seguro", 0.95, 6L))).single()
        assertEquals(AnimeFuente.PENDIENTE, guarded.estado)
        assertFalse(decisions.needsDecision("a", "si"))
    }

    @Test
    fun `repetir la limpieza no duplica ni cambia nada`() {
        seed()
        OldRejections.clean(links, decisions, remove, tx, backupConfirmed = true)
        assertEquals(0, OldRejections.clean(links, decisions, remove, tx, backupConfirmed = true))
        assertEquals(3, links.rows.size)
    }

    @Test
    fun `un no antiguo recreado despues vuelve a contar pero no entra en el registro de decisiones`() {
        seed()
        OldRejections.clean(links, decisions, remove, tx, backupConfirmed = true)
        links.put(listOf(old("n1")))
        assertEquals(1, OldRejections.preview(links))
        assertTrue(decisions.all().isEmpty())
        assertNull(links.rows[("a" to "n2")])
    }
}
