package app.kaizen.tv.ui

import app.kaizen.commons.AppScope
import app.kaizen.pojos.av1.Record
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Regresión del indicador de «visto» que fallaba tras salir de la app y volver a abrirla sin que el proceso muriera: `AppExit.exit` cancela los hijos de [AppScope]
 * y deja el proceso vivo, y un conjunto de vistos colgado de ese ámbito dejaba de seguir a Room para siempre (con `Eagerly` nadie lo vuelve a arrancar).
 */
class SeenChaptersTest {
    private fun record(number: Double, series: Long = 7L) =
        Record(eid = number.toInt(), name = "Serie", number = number, aid = 1, slug = "serie", date = 0L, source = "animeav1", seriesId = series)

    private suspend fun seenAfter(state: kotlinx.coroutines.flow.StateFlow<Set<Pair<Long, Double>>?>, wanted: Pair<Long, Double>): Boolean =
        withTimeoutOrNull(1_500) { state.first { it?.contains(wanted) == true } } != null

    @Test
    fun `el conjunto de vistos sigue a la base despues de que AppExit cancele los hijos de AppScope`() = runBlocking {
        val source = MutableSharedFlow<List<Record>>(replay = 1)
        val state = SeenChapters.follow(source, SeenChapters.scope)
        source.emit(listOf(record(1.0)))
        assertEquals(setOf(7L to 1.0), withTimeoutOrNull(1_500) { state.first { it != null } })

        AppScope.coroutineContext.cancelChildren() // lo que hace AppExit.exit: el proceso sigue vivo
        source.emit(listOf(record(1.0), record(12.0)))

        assertEquals("el capítulo visto después de salir y volver debe entrar en el conjunto", true, seenAfter(state, 7L to 12.0))
    }

    @Test
    fun `un conjunto colgado de AppScope se queda congelado al cancelar sus hijos (la causa)`() = runBlocking {
        val source = MutableSharedFlow<List<Record>>(replay = 1)
        val state = SeenChapters.follow(source, CoroutineScope(AppScope.coroutineContext))
        source.emit(listOf(record(1.0)))
        assertNotNull(withTimeoutOrNull(1_500) { state.first { it != null } })

        AppScope.coroutineContext.cancelChildren()
        source.emit(listOf(record(1.0), record(12.0)))

        assertEquals(false, seenAfter(state, 7L to 12.0))
    }

    @Test
    fun `sin datos el conjunto es null y los registros sin serie no cuentan`() = runBlocking {
        val source = MutableSharedFlow<List<Record>>(replay = 1)
        val state = SeenChapters.follow(source, SeenChapters.scope)
        assertNull(state.value)
        source.emit(listOf(record(3.0, series = 0L), record(4.0)))
        assertEquals(setOf(7L to 4.0), withTimeoutOrNull(1_500) { state.first { it != null } })
    }
}
