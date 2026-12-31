package app.kaizen.tv.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewSessionTest {
    @Test
    fun `resolver sola cancelada a media escritura termina, avanza y suelta el candado`() = runTest {
        val session = ReviewSession(backgroundScope) { Result.success(emptyList()) }
        val gate = CompletableDeferred<Unit>()
        var written = false
        val job = launch { session.resolveAlone(0) { gate.await(); written = true } }
        runCurrent()
        job.cancel() // el veredicto cambió y el efecto que la resolvía se reinicia
        gate.complete(Unit)
        job.join()
        assertEquals(true, written)
        assertFalse(session.nav.value.busy)
        assertEquals(1, session.nav.value.index)
    }

    @Test
    fun `esperar las escrituras no termina hasta que la que esta en curso acaba`() = runTest {
        val session = ReviewSession(backgroundScope) { Result.success(emptyList()) }
        val gate = CompletableDeferred<Unit>()
        launch { session.resolveAlone(0) { gate.await() } }
        runCurrent()
        val waiting = launch { session.awaitWrites() }
        runCurrent()
        assertFalse(waiting.isCompleted)
        gate.complete(Unit)
        waiting.join()
    }

    @Test
    fun `resolver sola con otra escritura en curso no hace nada`() = runTest {
        val session = ReviewSession(backgroundScope) { Result.success(emptyList()) }
        session.claim()
        session.resolveAlone(0) { error("no debe escribir") }
        assertEquals(0, session.nav.value.index)
    }

    @Test
    fun `la serie que ya se resolvio no se vuelve a resolver ni salta la siguiente`() = runTest {
        val session = ReviewSession(backgroundScope) { Result.success(emptyList()) }
        session.resolveAlone(0) {}
        session.resolveAlone(0) { error("no debe escribir") }
        assertEquals(1, session.nav.value.index)
    }

    @Test
    fun `si la escritura falla el candado se suelta`() = runTest {
        val session = ReviewSession(backgroundScope) { Result.success(emptyList()) }
        assertEquals("fallo", runCatching { session.resolveAlone(0) { error("fallo") } }.exceptionOrNull()?.message)
        assertFalse(session.nav.value.busy)
    }
}
