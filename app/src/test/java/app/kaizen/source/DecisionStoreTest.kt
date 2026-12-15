package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionStoreTest {
    private class FakeDao : DecisionRowDao {
        val rows = LinkedHashMap<List<Any>, DecisionRow>()
        private fun key(r: DecisionRow) = listOf(r.fuente, r.slug, r.anilistId, r.veredicto)
        override fun all() = rows.values.filter { it.veredicto != DecisionStore.REVISAR }
        override fun forFicha(fuente: String, slug: String) = all().filter { it.fuente == fuente && it.slug == slug }
        override fun get(fuente: String, slug: String, anilistId: Long, veredicto: String) = rows[listOf(fuente, slug, anilistId, veredicto)]
        override fun put(row: DecisionRow) { rows[key(row)] = row }
        override fun needsDecision(fuente: String, slug: String) = rows.values.any { it.fuente == fuente && it.slug == slug && it.veredicto == DecisionStore.REVISAR }
        override fun clearNeedsDecision(fuente: String, slug: String) { rows.values.removeAll { it.fuente == fuente && it.slug == slug && it.veredicto == DecisionStore.REVISAR } }
    }

    private val dao = FakeDao()
    private val store = DecisionStore(dao) { it() }

    private fun rec(v: Veredicto = Veredicto.NO, anime: Long = 1, fecha: Long = 100, fiable: Boolean = true, vista: Long = fecha) =
        DecisionRecord("animeav1", "x", anime, v, fecha, fiable, vista)

    @Test
    fun `una decision nueva se guarda tal cual con su hora de vista`() {
        store.put(listOf(rec(fecha = 100, vista = 150)))
        assertEquals(listOf(rec(fecha = 100, vista = 150)), store.all())
    }

    @Test
    fun `volver a guardar la misma decision no cambia la hora de vista`() {
        store.put(listOf(rec(fecha = 100, vista = 150)))
        store.put(listOf(rec(fecha = 100, vista = 900)))
        assertEquals(150L, store.all().single().vista)
    }

    @Test
    fun `con la misma fecha la fiabilidad no se rebaja pero si se sube`() {
        store.put(listOf(rec(fecha = 100, fiable = true)))
        store.put(listOf(rec(fecha = 100, fiable = false)))
        assertTrue(store.all().single().fiable)
        val otro = DecisionStore(FakeDao()) { it() }
        otro.put(listOf(rec(fecha = 100, fiable = false)))
        otro.put(listOf(rec(fecha = 100, fiable = true)))
        assertTrue(otro.all().single().fiable)
    }

    @Test
    fun `una fecha mas reciente sustituye a la anterior con su vista y su fiabilidad`() {
        store.put(listOf(rec(fecha = 100, fiable = true, vista = 100)))
        store.put(listOf(rec(fecha = 300, fiable = false, vista = 400)))
        val r = store.all().single()
        assertEquals(300L, r.fecha)
        assertEquals(400L, r.vista)
        assertFalse(r.fiable)
    }

    @Test
    fun `una fecha mas antigua no cambia nada`() {
        store.put(listOf(rec(fecha = 300, vista = 350)))
        store.put(listOf(rec(fecha = 100, vista = 999)))
        assertEquals(rec(fecha = 300, vista = 350), store.all().single())
    }

    @Test
    fun `una fecha 0 nunca es fiable`() {
        store.put(listOf(rec(fecha = 0, fiable = true)))
        assertFalse(store.all().single().fiable)
    }

    @Test
    fun `un si y un no sobre el mismo anime conviven`() {
        store.put(listOf(rec(Veredicto.SI, fecha = 10), rec(Veredicto.NO, fecha = 20)))
        assertEquals(2, store.forFicha("animeav1", "x").size)
    }

    @Test
    fun `la marca por decidir no es una decision y se puede quitar`() {
        store.setNeedsDecision(listOf("animeav1" to "x"))
        assertTrue(store.needsDecision("animeav1", "x"))
        assertTrue(store.all().isEmpty())
        assertTrue(store.forFicha("animeav1", "x").isEmpty())
        store.clearNeedsDecision("animeav1", "x")
        assertFalse(store.needsDecision("animeav1", "x"))
    }

    @Test
    fun `la migracion de la version 8 a la 9 crea la tabla y rellena los si con fecha no fiable`() {
        val sql = app.kaizen.database.UserDB.MIGRATION_8_9_SQL.joinToString("\n")
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS `DecisionRow`"))
        assertTrue(sql.contains("'SI'"))
        assertFalse("los «no» antiguos no se copian", sql.contains("'NO'"))
    }
}
