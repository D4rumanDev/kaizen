package app.kaizen.source

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/** El orden único de las consultas a la ficha de una fuente: desactivada, memoria, fallo reciente, consulta. */
class FichaConsultsTest {
    private var clock = 0L
    private val memo = Memo<Int>()
    private var loads = 0

    private fun consults(active: Boolean = true, timeoutMs: Long = 500) =
        FichaConsults(active = { active }, now = { clock }, keep = 10.minutes, retry = 1.minutes, timeout = timeoutMs.milliseconds)

    private fun FichaConsults.ask(value: Int? = 7) = runBlocking { of("src", "slug", memo) { loads++; value } }

    @Test fun `una fuente desactivada no se consulta`() {
        assertNull(consults(active = false).ask())
        assertEquals(0, loads)
    }

    @Test fun `lo reciente sale de la memoria y lo viejo se vuelve a pedir`() {
        val c = consults()
        assertEquals(7, c.ask())
        clock += 9 * 60_000
        assertEquals(7, c.ask())
        assertEquals(1, loads)
        clock += 2 * 60_000
        c.ask()
        assertEquals(2, loads)
    }

    @Test fun `un fallo no se reintenta hasta pasado el plazo`() {
        val c = consults()
        assertNull(c.ask(value = null))
        clock += 30_000
        assertNull(c.ask(value = 7))
        assertEquals(1, loads)
        clock += 31_000
        assertEquals(7, c.ask(value = 7))
        assertEquals(2, loads)
    }

    @Test fun `una consulta que tarda más del tiempo máximo cuenta como fallo`() {
        val c = consults(timeoutMs = 50)
        assertNull(runBlocking { c.of("src", "slow", memo) { delay(2_000); 1 } })
        assertNull(runBlocking { c.of("src", "slow", memo) { 1 } })
    }

    @Test fun `una excepción de la consulta es un fallo y no se propaga`() {
        val c = consults()
        assertNull(runBlocking { c.of("src", "boom", memo) { error("x") } })
    }
}
