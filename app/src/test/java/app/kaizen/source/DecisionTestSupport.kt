package app.kaizen.source

import app.kaizen.commons.sync.RemoteStore

/** Un [DecisionRowDao] en memoria para las pruebas; cuenta las escrituras ([puts]) para comprobar que repetir una sincronización no escribe nada. */
internal class FakeDecisionRowDao : DecisionRowDao {
    val rows = LinkedHashMap<List<Any>, DecisionRow>()
    var puts = 0
    private fun key(r: DecisionRow) = listOf(r.fuente, r.slug, r.anilistId, r.veredicto)
    override fun all() = rows.values.filter { it.veredicto != DecisionStore.REVISAR }
    override fun forFicha(fuente: String, slug: String) = all().filter { it.fuente == fuente && it.slug == slug }
    override fun get(fuente: String, slug: String, anilistId: Long, veredicto: String) = rows[listOf(fuente, slug, anilistId, veredicto)]
    override fun put(row: DecisionRow) { puts++; rows[key(row)] = row }
    override fun needsDecision(fuente: String, slug: String) = rows.values.any { it.fuente == fuente && it.slug == slug && it.veredicto == DecisionStore.REVISAR }
    override fun clearNeedsDecision(fuente: String, slug: String) { rows.values.removeAll { it.fuente == fuente && it.slug == slug && it.veredicto == DecisionStore.REVISAR } }
}

/** Una carpeta compartida en memoria. [writes] cuenta las escrituras; [failReads] simula un fallo de lectura; [staleRead] devuelve una lectura anterior (otro equipo escribió después). */
internal class MemRemoteStore : RemoteStore {
    val files = LinkedHashMap<String, ByteArray>()
    var writes = 0
    var failReads = false
    var staleRead: Map<String, ByteArray>? = null
    override suspend fun list() = (staleRead ?: files).keys.toList()
    override suspend fun read(name: String): ByteArray? {
        if (failReads) throw java.io.IOException("sin red")
        return (staleRead ?: files)[name]
    }
    override suspend fun write(name: String, bytes: ByteArray) { writes++; files[name] = bytes }
}
