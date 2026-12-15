package app.kaizen.commons

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AppExitTest {
    @Test
    fun `vaciar espera a que terminen las escrituras ya encoladas`() {
        val executor = Executors.newSingleThreadExecutor()
        val written = AtomicBoolean(false)
        executor.execute { Thread.sleep(150); written.set(true) }

        assertTrue(drained(executor, 2.seconds))
        assertTrue("al volver, la escritura encolada ya terminó", written.get())
        executor.shutdownNow()
    }

    @Test
    fun `vaciar no espera para siempre si el disco no contesta`() {
        val executor = Executors.newSingleThreadExecutor()
        executor.execute { runCatching { Thread.sleep(5_000) } }

        val started = System.nanoTime()
        assertFalse(drained(executor, 100.milliseconds))
        assertTrue("debe rendirse cerca del plazo", (System.nanoTime() - started) / 1_000_000 < 2_000)
        executor.shutdownNow()
    }

    @Test
    fun `vaciar un ejecutor ya parado no lanza`() {
        val executor = Executors.newSingleThreadExecutor().also { it.shutdownNow() }
        assertFalse(drained(executor, 100.milliseconds))
    }
}
