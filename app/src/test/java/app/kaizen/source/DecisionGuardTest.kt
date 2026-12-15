package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La guardia de las escrituras automáticas de enlaces (AC19, AC20, AC21): ningún trabajo automático aplica un anime rechazado ni resucita una ficha «por decidir». */
class DecisionGuardTest {
    private val dao = FichaStoreTest.FakeFichaDao()
    private val decisions = DecisionStore(FakeDecisionRowDao()) { it() }
    private val store = AnimeFuenteStore(dao, { it() }, DecisionGuard(decisions))

    private fun auto(id: Long?, estado: String, f: String = "a", s: String = "uno") = AnimeFuente(f, s, id, estado, AnimeFuente.AUTO, "seguro", 0.95, 5L)
    private fun decision(v: Veredicto, id: Long, fecha: Long = 10L, f: String = "a", s: String = "uno") = DecisionRecord(f, s, id, v, fecha, fiable = true, vista = fecha)

    @Test
    fun `una escritura automatica del anime rechazado queda como rechazado sin anime`() {
        decisions.put(listOf(decision(Veredicto.NO, 7)))
        store.put(listOf(auto(7, AnimeFuente.APLICADO)))
        assertRejectedRow()
    }

    private fun assertRejectedRow(s: String = "uno") {
        val row = store.get("a", s)!!
        assertEquals(AnimeFuente.SIN_RESULTADO, row.estado)
        assertEquals(AnimeFuente.AUTO, row.origen)
        assertEquals("rechazado", row.nivel)
        assertNull(row.anilistId)
    }

    @Test
    fun `borrar el automatico y volver a insertar el rechazado no deja la ficha sin fila`() {
        decisions.put(listOf(decision(Veredicto.NO, 7)))
        store.put(listOf(auto(null, AnimeFuente.SIN_RESULTADO)))
        store.deleteAuto("a", "uno")
        store.insertIfAbsent(listOf(auto(7, AnimeFuente.PENDIENTE)))
        assertRejectedRow()
    }

    @Test
    fun `tambien una fila pendiente del anime rechazado queda como rechazado`() {
        decisions.put(listOf(decision(Veredicto.NO, 7)))
        store.put(listOf(auto(7, AnimeFuente.PENDIENTE)))
        assertRejectedRow()
    }

    @Test
    fun `insertIfAbsent tambien pasa por la guardia (semilla y restauracion)`() {
        decisions.put(listOf(decision(Veredicto.NO, 7)))
        store.insertIfAbsent(listOf(auto(7, AnimeFuente.APLICADO), auto(8, AnimeFuente.APLICADO, s = "dos")))
        assertRejectedRow()
        assertEquals(AnimeFuente.APLICADO, store.get("a", "dos")?.estado)
    }

    @Test
    fun `quitar la marca por decidir deja las decisiones y libera la ficha`() {
        decisions.put(listOf(decision(Veredicto.SI, 5, s = "otra")))
        decisions.setNeedsDecision(listOf("a" to "uno", "a" to "otra"))
        assertTrue(DecisionGuard(decisions).degrades("a", "uno", 8))
        assertEquals(1, decisions.clearNeedsDecision(listOf("a" to "uno", "a" to "sin-marca")))
        assertTrue(!decisions.needsDecision("a", "uno"))
        assertTrue(!DecisionGuard(decisions).degrades("a", "uno", 8))
        assertTrue(decisions.needsDecision("a", "otra"))                       // las demás marcas siguen
        assertEquals(1, decisions.forFicha("a", "otra").size)                  // y las decisiones no se tocan
    }

    @Test
    fun `degrades dice si aplicar solo un anime volveria a salir como duda`() {
        val guard = DecisionGuard(decisions)
        assertTrue(!guard.degrades("a", "uno", 8))            // sin decisiones: se puede aplicar
        decisions.put(listOf(decision(Veredicto.NO, 7)))
        assertTrue(guard.degrades("a", "uno", 7))             // el rechazado
        assertTrue(guard.degrades("a", "uno", 8))             // otro anime en una ficha con un «no»
        assertTrue(!guard.degrades("a", "dos", 8))            // otra ficha sin decisiones
    }

    @Test
    fun `otro anime en una ficha con un no sale como duda y no se aplica solo`() {
        decisions.put(listOf(decision(Veredicto.NO, 7)))
        store.put(listOf(auto(8, AnimeFuente.APLICADO)))
        val row = store.get("a", "uno")!!
        assertEquals(8L, row.anilistId)
        assertEquals(AnimeFuente.PENDIENTE, row.estado)
    }

    @Test
    fun `una ficha por decidir no recibe enlaces aplicados`() {
        decisions.setNeedsDecision(listOf("a" to "uno"))
        store.put(listOf(auto(8, AnimeFuente.APLICADO)))
        assertEquals(AnimeFuente.PENDIENTE, store.get("a", "uno")?.estado)
    }

    @Test
    fun `una ficha por decidir con un si vigente deja pasar ese anime`() {
        decisions.setNeedsDecision(listOf("a" to "uno"))
        decisions.put(listOf(decision(Veredicto.SI, 8)))
        store.put(listOf(auto(8, AnimeFuente.APLICADO)))
        assertEquals(AnimeFuente.APLICADO, store.get("a", "uno")?.estado)
    }

    @Test
    fun `un par si y no sin fecha fiable no se aplica solo`() {
        decisions.put(listOf(DecisionRecord("a", "uno", 7, Veredicto.SI, 10L, false, 10L), DecisionRecord("a", "uno", 7, Veredicto.NO, 12L, false, 12L)))
        store.put(listOf(auto(7, AnimeFuente.APLICADO)))
        assertEquals(AnimeFuente.PENDIENTE, store.get("a", "uno")?.estado)
    }

    @Test
    fun `con un si vigente y un no a otro anime el enlace confirmado se conserva`() {
        decisions.put(listOf(decision(Veredicto.SI, 8, 20L), decision(Veredicto.NO, 7, 10L)))
        store.put(listOf(auto(8, AnimeFuente.APLICADO)))
        assertEquals(AnimeFuente.APLICADO, store.get("a", "uno")?.estado)
    }

    @Test
    fun `tras deshacer el no el anime vuelve a poder proponerse`() {
        decisions.put(listOf(decision(Veredicto.NO, 7, 10L), decision(Veredicto.DESHECHO, 7, 20L)))
        store.put(listOf(auto(7, AnimeFuente.APLICADO)))
        assertEquals(AnimeFuente.APLICADO, store.get("a", "uno")?.estado)
    }

    @Test
    fun `una ficha sin decisiones y las filas del usuario pasan sin cambio`() {
        store.put(listOf(auto(7, AnimeFuente.APLICADO)))
        assertEquals(AnimeFuente.APLICADO, store.get("a", "uno")?.estado)
        decisions.put(listOf(decision(Veredicto.NO, 9, f = "a", s = "dos")))
        val user = AnimeFuente("a", "dos", 9, AnimeFuente.APLICADO, AnimeFuente.USUARIO, "manual", 1.0, 5L)
        store.put(listOf(user))
        assertEquals(user, store.get("a", "dos"))
    }

    @Test
    fun `una fila automatica sin resultado y sin anime pasa`() {
        decisions.put(listOf(decision(Veredicto.NO, 7)))
        store.put(listOf(auto(null, AnimeFuente.SIN_RESULTADO)))
        assertEquals(AnimeFuente.SIN_RESULTADO, store.get("a", "uno")?.estado)
    }

    @Test
    fun `pending no propone un candidato rechazado ni vuelve a preguntarlo`() {
        val rows = mapOf(("a" to "uno") to AnimeFuente("a", "uno", 7, AnimeFuente.PENDIENTE, AnimeFuente.AUTO, "dudoso", 0.8, 0L))
        val work = listOf(SeriesWork(1, listOf("a" to "uno"), 0))
        assertEquals(1, AnilistReview.pending(work) { f, s -> rows[f to s] }.size)
        assertTrue(AnilistReview.pending(work, rejected = { _, _ -> setOf(7L) }) { f, s -> rows[f to s] }.isEmpty())
    }

    @Test
    fun `pending pregunta por otro anime distinto del rechazado`() {
        val rows = mapOf(("a" to "uno") to AnimeFuente("a", "uno", 8, AnimeFuente.PENDIENTE, AnimeFuente.AUTO, "dudoso", 0.8, 0L))
        val work = listOf(SeriesWork(1, listOf("a" to "uno"), 0))
        assertEquals(listOf(8L), AnilistReview.pending(work, rejected = { _, _ -> setOf(7L) }) { f, s -> rows[f to s] }.map { it.anilistId })
    }

    @Test
    fun `decidir que no y deshacer con la guardia real deja la duda restaurada`() {
        val series = PendingSeries(listOf("a" to "uno"), 7L, "dudoso", 0.8, 0)
        store.put(listOf(AnimeFuente("a", "uno", 7, AnimeFuente.PENDIENTE, AnimeFuente.AUTO, "dudoso", 0.8, 1L)))
        val before = AnilistReview.decide(series, false, store, FakeFichasDao(), null, 50L, decisions)
        assertEquals(AnimeFuente.SIN_RESULTADO, store.get("a", "uno")?.estado)
        AnilistReview.undo(series, before, store, 60L, decisions)
        assertEquals(AnimeFuente.PENDIENTE, store.get("a", "uno")?.estado)
        assertEquals(7L, store.get("a", "uno")?.anilistId)
    }

    @Test
    fun `tras decidir que no la duda del mismo anime no vuelve a escribirse`() {
        val series = PendingSeries(listOf("a" to "uno"), 7L, "dudoso", 0.8, 0)
        AnilistReview.decide(series, false, store, FakeFichasDao(), null, 50L, decisions)
        store.put(listOf(auto(7, AnimeFuente.PENDIENTE)))
        assertEquals(AnimeFuente.SIN_RESULTADO, store.get("a", "uno")?.estado)
    }

    private class FakeFichasDao : AnimeFichaDao {
        override fun put(fichas: List<AnimeFicha>) {}
        override fun get(id: Long): AnimeFicha? = null
        override fun notes() = emptyList<AnimeFichaDao.Note>()
        override fun freshIds(version: Int, since: Long) = emptyList<Long>()
        override fun downloaded(version: Int) = emptyList<AnimeFichaDao.Downloaded>()
        override fun count() = 0
        override fun titles() = emptyList<AnimeFichaDao.Titles>()
        override fun idsWithoutEs() = emptyList<Long>()
        override fun setEs(id: Long, es: ByteArray) {}
        override fun countWithEs() = 0
        override fun esMarks() = emptyList<AnimeFichaDao.EsMark>()
    }
}
