package app.kaizen.domain

import app.kaizen.domain.ConnectionStats.Kind
import app.kaizen.domain.ConnectionStats.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Qué servidores y fuentes fallan ahora y cómo se ordenan por salud (el orden con el que se ofrecen al reproducir). */
class ConnectionStatsHealthTest {
    private val today = 100L
    private fun row(name: String, day: Long, ok: Int, fail: Int, kind: Kind = Kind.SERVER) = Row(kind, day, name, ok, fail)

    @Test
    fun `tres fallos seguidos en los ultimos dias lo dan por caido, dos de tres o uno suelto no`() {
        assertTrue(ConnectionStats.isFailing(listOf(row("Filemoon", today, 0, 3)), Kind.SERVER, "Filemoon", today))
        assertTrue(ConnectionStats.isFailing(listOf(row("Filemoon", today - 2, 0, 1), row("Filemoon", today - 1, 0, 1), row("Filemoon", today, 0, 1)), Kind.SERVER, "Filemoon", today))
        assertFalse(ConnectionStats.isFailing(listOf(row("Filemoon", today, 1, 2)), Kind.SERVER, "Filemoon", today))
        assertFalse(ConnectionStats.isFailing(listOf(row("Filemoon", today, 0, 1)), Kind.SERVER, "Filemoon", today))
        assertFalse(ConnectionStats.isFailing(emptyList(), Kind.SERVER, "Filemoon", today))
    }

    @Test
    fun `lo que falla de hace mas de tres dias, de otro nombre o de otro tipo no cuenta`() {
        assertFalse(ConnectionStats.isFailing(listOf(row("Filemoon", today - 3, 0, 9)), Kind.SERVER, "Filemoon", today))
        assertFalse(ConnectionStats.isFailing(listOf(row("VOE", today, 0, 9)), Kind.SERVER, "Filemoon", today))
        assertFalse(ConnectionStats.isFailing(listOf(row("Filemoon", today, 0, 9, Kind.SOURCE)), Kind.SERVER, "Filemoon", today))
        // Un servidor que fallaba pero ya funciona mucho hoy deja de estar caído.
        assertFalse(ConnectionStats.isFailing(listOf(row("Filemoon", today - 2, 0, 3), row("Filemoon", today, 20, 0)), Kind.SERVER, "Filemoon", today))
    }

    @Test
    fun `los que fallan ahora van al final y los sanos por lo que menos fallan`() {
        val rows = listOf(row("Filemoon", today, 0, 4), row("VOE", today, 8, 2), row("Streamwish", today, 20, 0))
        val ordered = ConnectionStats.healthOrder(rows, Kind.SERVER, today, listOf("Filemoon", "VOE", "Streamwish", "Nuevo"), { it })
        // Streamwish no falla nunca, «Nuevo» no tiene historia (se queda entre los sanos) y VOE falla algo; Filemoon, al final.
        assertEquals(listOf("Streamwish", "Nuevo", "VOE", "Filemoon"), ordered)
    }

    @Test
    fun `el marcado como primero no se baja aunque falle`() {
        val rows = listOf(row("Filemoon", today, 0, 4), row("VOE", today, 8, 2))
        assertEquals(listOf("Filemoon", "VOE"), ConnectionStats.healthOrder(rows, Kind.SERVER, today, listOf("VOE", "Filemoon"), { it }, { it == "Filemoon" }))
    }

    @Test
    fun `sin historia el orden no cambia`() {
        assertEquals(listOf("C", "A", "B"), ConnectionStats.healthOrder(emptyList(), Kind.SOURCE, today, listOf("C", "A", "B"), { it }))
    }
}
