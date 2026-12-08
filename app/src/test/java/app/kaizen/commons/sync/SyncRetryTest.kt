package app.kaizen.commons.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Un fallo de conexión se reintenta enseguida y, si sigue, queda uno diferido; lo que no es de conexión o una cancelación no se reintentan nunca. */
class SyncRetryTest {
    private val waits = mutableListOf<Duration>()
    private val scheduled = mutableListOf<Int>()
    private val notes = mutableListOf<String>()
    private var attempts = 0

    private fun run(attempt: suspend (Int) -> String): String = runBlocking {
        SyncRetry.run({ attempt(++attempts) }, { waits += it }, { scheduled += it }, { notes += it })
    }

    @Test
    fun `a la primera no espera ni programa nada`() {
        assertEquals("ok", run { "ok" })
        assertEquals(1, attempts)
        assertTrue(waits.isEmpty() && scheduled.isEmpty() && notes.isEmpty())
    }

    @Test
    fun `un fallo de conexion se reintenta a los 15 s y, si sale bien, no queda nada pendiente`() {
        assertEquals("ok", run { n -> if (n == 1) throw IOException("Failed to connect") else "ok" })
        assertEquals(2, attempts)
        assertEquals(listOf(15.seconds), waits)
        assertTrue(scheduled.isEmpty())
    }

    @Test
    fun `si sigue sin conexion se programa el primer reintento diferido y se relanza el ultimo fallo`() {
        val last = IOException("segundo")
        try {
            run { n -> throw if (n == 1) IOException("primero") else last }
            fail("debía relanzar")
        } catch (e: IOException) {
            assertSame(last, e)
        }
        assertEquals(2, attempts)
        assertEquals(listOf(15.seconds), waits)
        assertEquals(listOf(0), scheduled)
        assertEquals(2, notes.size)
    }

    @Test
    fun `un fallo que no es de conexion no se reintenta`() {
        try {
            run { throw IllegalStateException("lógica") }
            fail("debía relanzar")
        } catch (e: IllegalStateException) {
            assertEquals("lógica", e.message)
        }
        assertEquals(1, attempts)
        assertTrue(waits.isEmpty() && scheduled.isEmpty())
    }

    @Test
    fun `un fallo de logica en el segundo intento tampoco programa un diferido`() {
        try {
            run { n -> if (n == 1) throw IOException("red") else throw IllegalStateException("lógica") }
            fail("debía relanzar")
        } catch (e: IllegalStateException) {
        }
        assertEquals(2, attempts)
        assertTrue(scheduled.isEmpty())
    }

    @Test
    fun `una cancelacion se relanza sin reintentar`() {
        try {
            run { throw CancellationException("cancelado") }
            fail("debía relanzar")
        } catch (e: CancellationException) {
        }
        assertEquals(1, attempts)
        assertTrue(waits.isEmpty() && scheduled.isEmpty())
    }

    @Test
    fun `los reintentos diferidos son 30 min y 2 h y despues ninguno`() {
        assertEquals(30.minutes, SyncRetry.laterDelay(0))
        assertEquals(2.hours, SyncRetry.laterDelay(1))
        assertNull(SyncRetry.laterDelay(2))
        assertTrue(SyncRetry.isTransient(IOException()))
        assertFalse(SyncRetry.isTransient(IllegalStateException()))
    }
}
