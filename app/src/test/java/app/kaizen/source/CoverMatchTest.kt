package app.kaizen.source

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class CoverMatchTest {
    private fun print(hash: Long) = CoverHash.Print(hash, null, null, null, null)

    @Test
    fun `una coincidencia con cualquier referencia marca la caratula como igual`() {
        val result = CoverMatch.compare(
            wanted = listOf(print(0xAAAAAAAAAAAAAAAAUL.toLong()), print(0x5555555555555555UL.toLong())),
            found = listOf(print(0xAAAAAAAAAAAAAAAAUL.toLong()))
        )

        assertEquals(Match.SAME, result.match)
        assertEquals(0.0, result.penalty, 0.0)
    }

    @Test
    fun `usa la menor penalizacion entre todas las referencias`() {
        val result = CoverMatch.compare(
            wanted = listOf(print(0xAAAAAAAAAAAAAAAAUL.toLong()), print(0x555555555555AAAAUL.toLong())),
            found = listOf(print(0x5555555555555555UL.toLong()))
        )

        assertEquals(Match.UNKNOWN, result.match)
        assertTrue(result.penalty in 0.0..0.10)
        assertTrue(result.penalty < 0.10)
    }

    @Test
    fun `sin imagenes cargadas no resta`() {
        val result = CoverMatch.compare(emptyList(), emptyList())

        assertEquals(Match.UNKNOWN, result.match)
        assertEquals(0.0, result.penalty, 0.0)
    }

    @Test
    fun `limita la carga total por el timeout`() = runBlocking {
        val result = CoverMatch.compareUrls(listOf("web"), listOf("anchor"), 20.milliseconds) {
            delay(200)
            print(0xAAAAAAAAAAAAAAAAUL.toLong())
        }

        assertEquals(Match.UNKNOWN, result.match)
        assertEquals(0.0, result.penalty, 0.0)
    }

    @Test
    fun `la carga en paralelo nunca supera tres imagenes`() = runBlocking {
        val active = AtomicInteger()
        val maxActive = AtomicInteger()
        val result = CoverMatch.compareUrls(emptyList(), (1..9).map { "anchor-$it" }, 2.seconds) {
            val now = active.incrementAndGet()
            maxActive.updateAndGet { previous -> maxOf(previous, now) }
            try {
                delay(10)
                print(0xAAAAAAAAAAAAAAAAUL.toLong())
            } finally {
                active.decrementAndGet()
            }
        }

        assertEquals(Match.UNKNOWN, result.match)
        assertTrue(maxActive.get() <= 3)
        assertEquals(0, active.get())
    }
}
