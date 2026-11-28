package app.kaizen.source

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** `SeriesLedger.apply`: escribe en la tabla de fichas el id derivado de cada grupo (el menor id de ficha) y hace que lo del usuario siga a su ficha. */
class SeriesLedgerApplyTest {
    private class FakeDao : SeriesIdDao {
        val map = mutableMapOf<Pair<String, String>, Long>()
        var putMapCalls = 0
        val registry = mutableSetOf<Long>()

        override fun newSeries(registry: SeriesRegistry) = error("apply no reparte ids con contador")
        override fun putRegistry(rows: List<SeriesRegistry>) { rows.forEach { registry += it.seriesId } }
        override fun hasRegistry() = registry.isNotEmpty()
        override fun allMap() = map.map { (key, id) -> SeriesMap(key.first, key.second, id) }
        override fun idOf(sourceId: String, slug: String) = map[sourceId to slug]
        override fun putMap(rows: List<SeriesMap>) { putMapCalls++; rows.forEach { map[it.sourceId to it.slug] = it.seriesId } }
        override fun putMapIfAbsent(rows: List<SeriesMap>) { rows.forEach { map.putIfAbsent(it.sourceId to it.slug, it.seriesId) } }
        override fun moveSeries(moves: Map<Long, Long>) { map.replaceAll { _, id -> moves[id] ?: id } }
    }

    private class FakeRows(val events: MutableList<String>) : UserRows {
        override fun followLedger() { events += "followLedger" }
    }

    private class FakePending : PendingProgress {
        var stored: Map<Long, Long> = emptyMap()
        override fun read() = stored
        override fun write(moves: Map<Long, Long>) { stored = moves }
        override fun clear() { stored = emptyMap() }
    }

    private class NoBackups : LedgerBackups {
        override fun read(): LedgerBackup? = null
        override fun write(backup: LedgerBackup) {}
    }

    private lateinit var dao: FakeDao
    private lateinit var events: MutableList<String>
    private var resolver: ((Long) -> Long)? = null
    private lateinit var pending: FakePending

    private fun f(fuente: String, slug: String) = FichaInput(fuente, slug, null)

    private fun id(x: FichaInput) = FichaId.of(x.fuente, x.slug)

    private fun key(x: FichaInput) = x.fuente to x.slug

    @Before
    fun setUp() {
        dao = FakeDao()
        events = mutableListOf()
        resolver = null
        pending = FakePending()
        SeriesLedger.pendingProgress = pending
        SeriesLedger.dao = { dao }
        SeriesLedger.userRows = { FakeRows(events) }
        SeriesLedger.transaction = { events += "begin"; it(); events += "end" }
        SeriesLedger.backups = NoBackups()
        SeriesLedger.snapshotUsable = { false }
        SeriesLedger.progressFollow = { resolve -> resolver = resolve; events += "progress" }
    }

    @After
    fun tearDown() {
        SeriesLedger.dao = { app.kaizen.database.CacheDB.INSTANCE.seriesIdDao() }
        SeriesLedger.userRows = { app.kaizen.database.UserDB.INSTANCE.userRowsDao() }
        SeriesLedger.transaction = { app.kaizen.database.UserDB.INSTANCE.runInTransaction(it) }
        SeriesLedger.backups = LedgerBackupFile
        SeriesLedger.snapshotUsable = { CatalogSnapshotFile.read()?.usable(CatalogStateStore.RULES_VERSION) == true }
        SeriesLedger.progressFollow = { resolve -> app.kaizen.commons.KaizenProgress.rekey(resolve) }
        SeriesLedger.pendingProgress = PendingProgressFile
    }

    @Test
    fun `unir deja a todas las fichas con el menor id de ficha y las filas del usuario siguen`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        dao.map[key(a)] = 100L
        dao.map[key(b)] = 200L
        val moved = SeriesLedger.apply(listOf(listOf(a, b)))
        val expected = minOf(id(a), id(b))
        assertEquals(expected, dao.map[key(a)])
        assertEquals(expected, dao.map[key(b)])
        assertEquals(mapOf(key(a) to (100L to expected), key(b) to (200L to expected)), moved)
        // La tabla y las filas del usuario cambian dentro de la misma transaccion; el progreso, despues.
        assertEquals(listOf("begin", "followLedger", "end", "progress"), events)
        assertEquals(expected, resolver!!(100L))
        assertEquals(expected, resolver!!(200L))
        assertEquals(555L, resolver!!(555L))
    }

    @Test
    fun `separar da a cada parte el menor id de su grupo y el progreso va a la parte con mas fichas`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        val c = f("c", "tres")
        for (x in listOf(a, b, c)) dao.map[key(x)] = 7L
        SeriesLedger.apply(listOf(listOf(a), listOf(b, c)))
        assertEquals(id(a), dao.map[key(a)])
        assertEquals(minOf(id(b), id(c)), dao.map[key(b)])
        assertEquals(minOf(id(b), id(c)), dao.map[key(c)])
        // El 7 se parte en dos: su progreso va a la serie que se queda con mas de sus fichas.
        assertEquals(minOf(id(b), id(c)), resolver!!(7L))
    }

    @Test
    fun `un empate al partir se resuelve por el id menor y no por el orden`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        for (x in listOf(a, b)) dao.map[key(x)] = 7L
        SeriesLedger.apply(listOf(listOf(a), listOf(b)))
        assertEquals(minOf(id(a), id(b)), resolver!!(7L))
    }

    @Test
    fun `una ficha que la tabla no conoce se da de alta con el id del grupo`() {
        val a = f("a", "nueva")
        val moved = SeriesLedger.apply(listOf(listOf(a)))
        assertEquals(id(a), dao.map[key(a)])
        assertEquals(mapOf(key(a) to (0L to id(a))), moved)
    }

    @Test
    fun `repetir no escribe nada ni toca las filas del usuario`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        SeriesLedger.apply(listOf(listOf(a, b)))
        val writes = dao.putMapCalls
        events.clear()
        val again = SeriesLedger.apply(listOf(listOf(a, b)))
        assertTrue(again.isEmpty())
        assertEquals(writes, dao.putMapCalls)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `las fichas fuera de los grupos no se tocan y todos los ids son positivos`() {
        val a = f("a", "uno")
        val ajena = f("z", "ajena")
        dao.map[key(ajena)] = 42L
        SeriesLedger.apply(listOf(listOf(a)))
        assertEquals(42L, dao.map[key(ajena)])
        assertTrue(dao.map.values.all { it > 0 })
    }

    @Test
    fun `si fallan las filas del usuario no se sigue el progreso`() {
        val a = f("a", "uno")
        SeriesLedger.userRows = { object : UserRows { override fun followLedger() = error("fallo") } }
        val failed = runCatching { SeriesLedger.apply(listOf(listOf(a))) }.isFailure
        assertTrue(failed)
        assertTrue("progress" !in events)
    }

    @Test
    fun `tras apply la memoria ve los ids nuevos`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        SeriesLedger.apply(listOf(listOf(a, b)))
        assertEquals(minOf(id(a), id(b)), SeriesLedger.peek("a", "uno"))
        assertEquals(minOf(id(a), id(b)), SeriesLedger.peek("b", "dos"))
    }
    @Test
    fun `si el progreso falla o el proceso cae tras la base, el mapa queda pendiente y el siguiente apply lo termina`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        dao.map[key(a)] = 100L
        dao.map[key(b)] = 200L
        SeriesLedger.progressFollow = { error("el progreso fallo") }
        SeriesLedger.apply(listOf(listOf(a, b)))
        val expected = minOf(id(a), id(b))
        assertEquals(mapOf(100L to expected, 200L to expected), pending.stored)
        // Siguiente arranque: no hay nada que mover en la tabla, pero el progreso pendiente se aplica y se borra.
        SeriesLedger.progressFollow = { resolve -> resolver = resolve; events += "progress" }
        events.clear()
        val again = SeriesLedger.apply(listOf(listOf(a, b)))
        assertTrue(again.isEmpty())
        assertEquals(expected, resolver!!(100L))
        assertEquals(expected, resolver!!(200L))
        assertTrue(pending.stored.isEmpty())
    }

    @Test
    fun `si la transaccion falla no queda pendiente un mapa que no se aplico a la tabla`() {
        val a = f("a", "uno")
        dao.map[key(a)] = 100L
        dao.map[key(f("z", "otra"))] = 6L
        pending.stored = mapOf(5L to 6L) // de un intento anterior que la tabla ya refleja, y que aun no se puede aplicar
        SeriesLedger.progressFollow = { error("sin acceso al progreso") }
        SeriesLedger.userRows = { object : UserRows { override fun followLedger() = error("fallo") } }
        assertTrue(runCatching { SeriesLedger.apply(listOf(listOf(a))) }.isFailure)
        assertEquals(mapOf(5L to 6L), pending.stored)
    }

    @Test
    fun `un mapa pendiente cuyo destino no esta en la tabla (el proceso murio antes del commit) se descarta sin tocar el progreso`() {
        val a = f("a", "uno")
        dao.map[key(a)] = 100L
        pending.stored = mapOf(100L to 999L)
        assertEquals(0, SeriesLedger.resumePendingProgress())
        assertTrue("progress" !in events)
        assertTrue(pending.stored.isEmpty())
    }

    @Test
    fun `de un mapa pendiente solo se aplican las entradas cuyo destino ya esta en la tabla`() {
        val a = f("a", "uno")
        dao.map[key(a)] = 555L
        pending.stored = mapOf(100L to 555L, 200L to 999L)
        SeriesLedger.resumePendingProgress()
        assertEquals(555L, resolver!!(100L))
        assertEquals(200L, resolver!!(200L))
        assertTrue(pending.stored.isEmpty())
    }

    @Test
    fun `dos apply seguidos con el progreso sin aplicar se componen en cadena`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        val c = f("c", "tres")
        dao.map[key(a)] = 100L
        SeriesLedger.progressFollow = { error("sigue sin poder") }
        SeriesLedger.apply(listOf(listOf(a)))
        val first = pending.stored.getValue(100L)
        assertEquals(id(a), first)
        // Luego la ficha a se une a b y c y el id vuelve a cambiar (el del grupo es el menor id de ficha).
        dao.map[key(b)] = 300L
        dao.map[key(c)] = 400L
        SeriesLedger.apply(listOf(listOf(a, b, c)))
        val group = minOf(id(a), id(b), id(c))
        // 100 -> id(a) -> group: la clave antigua llega al id final de una sola vez.
        assertEquals(group, pending.stored.getValue(100L))
    }
}
