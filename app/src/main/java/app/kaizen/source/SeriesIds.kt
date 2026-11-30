package app.kaizen.source

import app.kaizen.commons.DebugLog
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/** Qué serie es cada ficha de cada fuente: la vista `(fuente, slug) → seriesId` de la tabla [FichaRow]. */
data class SeriesMap(
    val sourceId: String,
    val slug: String,
    val seriesId: Long
)

/**
 * El libro de ids que usa la app. En producción lo implementa [SeriesIdStore] sobre la tabla [FichaRow]; las pruebas lo sustituyen por uno en
 * memoria. No es de Room: [restoreLedgerIfEmpty] la envuelve en una transacción quien lo implementa.
 */
interface SeriesIdDao {
    /** Si ya hay alguna ficha con id. */
    fun hasRegistry(): Boolean

    fun allMap(): List<SeriesMap>

    fun idOf(sourceId: String, slug: String): Long?

    /** Da (o cambia) el id de la serie de cada ficha, sin tocar su enlace con AniList. */
    fun putMap(rows: List<SeriesMap>)

    /** Como [putMap] pero sin pisar: si otro hilo ya dio id a la ficha, se queda el suyo. */
    fun putMapIfAbsent(rows: List<SeriesMap>)

    /**
     * Vuelve a dar de alta las fichas de una fotografía del catálogo en una sola transacción: no queda a medias. Se vuelve a comprobar que el libro
     * está vacío dentro de ella (otro hilo pudo dar un id entre la primera comprobación y ahora). Devuelve si restauró.
     */
    fun restoreLedgerIfEmpty(map: List<SeriesMap>): Boolean {
        if (hasRegistry() || allMap().isNotEmpty()) return false
        putMap(map)
        // Si no quedó todo lo pedido se lanza: la transacción se deshace y el libro sigue vacío (no queda un libro a medias que ya no se pueda copiar).
        check(allMap().size == map.distinctBy { it.sourceId to it.slug }.size) { "libro de series: restauración incompleta" }
        return true
    }
}

/**
 * Los ids de serie en memoria: de cada ficha (fuente, slug original) el id de su serie. Se carga de la base de datos una vez
 * (en segundo plano, al arrancar) y después se lee sin tocarla, porque las pantallas lo piden desde el hilo principal.
 * Recargar construye el estado nuevo aparte y lo cambia de golpe: nadie ve un estado
 * a medias. No toma ningún cerrojo propio: las altas se resuelven en la base de datos (`putMapIfAbsent`), que decide quién gana,
 * así que no puede bloquearse contra una transacción de Room.
 */
object SeriesLedger {
    private class State(
        val ids: ConcurrentHashMap<Pair<String, String>, Long> = ConcurrentHashMap(),
        // Una ficha cualquiera de cada slug, para cuando se pide por slug sin saber de qué fuente viene (solo lectura).
        val bySlug: ConcurrentHashMap<String, Long> = ConcurrentHashMap(),
        // Las fichas de cada serie (por id ya resuelto), para pedir las de una serie sin recorrer todas.
        val bySeries: ConcurrentHashMap<Long, MutableSet<Pair<String, String>>> = ConcurrentHashMap()
    ) {
        /** Anota que la ficha pertenece a la serie [id] en los tres índices. */
        fun put(ficha: Pair<String, String>, id: Long) {
            ids[ficha] = id
            bySlug.putIfAbsent(ficha.second, id)
            bySeries.computeIfAbsent(id) { ConcurrentHashMap.newKeySet() }.add(ficha)
        }
    }

    @Volatile
    private var state = State()

    @Volatile
    private var loaded = false

    private val _version = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Sube cada vez que se leen los ids: las listas que deduplican con ellos se rehacen (al arrancar salen antes de que carguen). */
    val version: kotlinx.coroutines.flow.StateFlow<Int> = _version

    /** La base de datos de ids; las pruebas la sustituyen. */
    internal var dao: () -> SeriesIdDao = { app.kaizen.database.CacheDB.INSTANCE.seriesIdDao() }

    /** Las filas del usuario que siguen al libro, y la transacción de `user-db` que las cambia junto a él; las pruebas las sustituyen. */
    internal var userRows: () -> UserRows = { app.kaizen.database.UserDB.INSTANCE.userRowsDao() }
    internal var transaction: (() -> Unit) -> Unit = { app.kaizen.database.UserDB.INSTANCE.runInTransaction(it) }

    /** Dónde espera el mapa de progreso que aún no se aplicó; las pruebas lo sustituyen. */
    internal var pendingProgress: PendingProgress = PendingProgressFile

    /** Cómo sigue el progreso por serie a un cambio de ids ([app.kaizen.commons.KaizenProgress.rekey]); las pruebas lo sustituyen. */
    internal var progressFollow: ((Long) -> Long) -> Unit = { resolve -> app.kaizen.commons.KaizenProgress.rekey(resolve) }

    /**
     * Lee las tablas de ids (también para recargarlas tras reconstruir el catálogo). Llamar desde un hilo de fondo. No está sincronizado:
     * dos cargas a la vez son seguras porque la copia y la restauración (`restoreLedgerIfEmpty`) vuelven a comprobar el vacío dentro de su transacción.
     */
    fun load() {
        val store = dao()
        // La copia del libro en disco ya no restaura nada: sus ids eran de contador y no valen para los ids por ficha (el catálogo reagrupado los rehace).
        val next = State()
        val readStart = System.nanoTime()
        val rows = store.allMap()
        val buildStart = System.nanoTime()
        for (row in rows) next.put(row.sourceId to row.slug, row.seriesId)
        DebugLog.detail("Medición") { "Libro de series: ${rows.size} fichas, lectura de la base de datos ${(buildStart - readStart) / 1_000_000} ms, mapas ${(System.nanoTime() - buildStart) / 1_000_000} ms" }
        state = next
        loaded = true
        _version.update { it + 1 }
    }

    /** Carga el libro si aún no se ha cargado (y falla si no puede): lo que reparte ids sin pasar por [idOf] lo llama antes. */
    internal fun ensureLoaded() {
        if (!loaded) load()
    }

    /** El id de la serie de la ficha, si ya lo tiene. Solo mira la memoria: null si aún no se cargó o la ficha no tiene id. */
    fun peek(source: String, slug: String): Long? = state.ids[source to slug]

    /** El id de la serie de alguna ficha con ese slug, de la fuente que sea. */
    fun peekBySlug(slug: String): Long? = state.bySlug[slug]

    /** [peek] como texto: la clave de la serie en el catálogo. */
    fun peekKey(source: String, slug: String): String? = peek(source, slug)?.toString()

    /** Las series (por id vigente) con las fichas (fuente, slug) de cada una. */
    fun seriesFichas(): Map<Long, List<Pair<String, String>>> = state.bySeries.mapValues { it.value.toList() }

    /** Las fichas (fuente, slug) que ya tienen id. */
    fun fichas(): Set<Pair<String, String>> = state.ids.keys.toSet()

    /** Las fichas de las series con esas claves (ids en texto), sin recorrer todas las fichas. */
    fun fichasOfKeys(keys: Collection<String>): Set<Pair<String, String>> = state.let { s ->
        keys.mapNotNull { it.toLongOrNull() }.toSet().flatMapTo(HashSet()) { s.bySeries[it].orEmpty() }
    }

    /** Las fichas (fuente, slug) de la serie [seriesId]; vacío si no se conoce. */
    fun fichasOf(seriesId: Long): Set<Pair<String, String>> = state.bySeries[seriesId]?.toSet().orEmpty()

    /**
     * Las fichas «fuente:slug» que hoy forman la serie [seriesId] (la propia ficha incluida), resolviendo uniones; vacío con 0 o un id
     * desconocido. Es como se resuelve al leer qué guardado del usuario es de una serie: las filas llevan solo su ficha, no el grupo.
     */
    fun fichaKeysOf(seriesId: Long): List<String> =
        if (seriesId == 0L) emptyList() else fichasOf(seriesId).map { "${it.first}:${it.second}" }

    /** El id de la serie de la ficha; se lo da si no lo tiene. Llamar desde un hilo de fondo. */
    fun idOf(source: String, slug: String): Long {
        if (!loaded) load()
        peek(source, slug)?.let { return it }
        val store = dao()
        // Una ficha nueva es una serie con su propio id de ficha (hasta que el agrupado la una a otras). Si otro hilo se adelantó, `putMapIfAbsent` no pisa su id.
        store.putMapIfAbsent(listOf(SeriesMap(source, slug, FichaId.of(source, slug))))
        val s = state
        val id = checkNotNull(store.idOf(source, slug)) { "sin id para $source/$slug" }
        s.put(source to slug, id)
        return id
    }

    /**
     * Escribe en la tabla de fichas el id de serie de cada grupo de [groups] (lo que decide [Partition]): el menor id de ficha de sus
     * miembros ([FichaId]). Solo toca las fichas cuyo id cambia (las que la tabla no conoce se dan de alta). Dentro de la misma
     * transacción de `user-db` las filas del usuario (favoritos y vistos) siguen a su ficha ([UserRows.followLedger]); después el progreso por
     * serie pasa del id antiguo al nuevo: si un id se parte en varios, va a la parte con más de sus fichas (a igualdad, la de id menor).
     * Devuelve, por ficha que cambió, su id de antes (0 si no estaba) y el de ahora. Llamar desde un hilo de fondo.
     */
    @Synchronized
    fun apply(groups: List<List<FichaInput>>): Map<Pair<String, String>, Pair<Long, Long>> {
        // Lo que un arranque anterior dejó sin terminar (el progreso de unos ids que ya cambiaron en la tabla) se termina antes de nada.
        resumePendingProgress()
        val store = dao()
        val before = store.allMap().associate { (it.sourceId to it.slug) to it.seriesId }
        val moved = LinkedHashMap<Pair<String, String>, Pair<Long, Long>>()
        for (group in groups) {
            val id = group.minOf(FichaId::of)
            for (ficha in group) {
                val key = ficha.fuente to ficha.slug
                val old = before[key] ?: 0L
                if (old != id) moved[key] = old to id
            }
        }
        if (moved.isEmpty()) return moved
        // El progreso: por cada id antiguo que se deja, adonde van sus fichas (las que no cambian de id cuentan como que se quedan).
        val destination = progressDestination(before, moved)
        // El mapa se guarda ANTES de tocar la tabla y se borra al terminar: si el proceso muere entre la base y el progreso, el siguiente arranque lo termina
        // (sin esto el reintento ve la tabla ya migrada y el progreso por serie se quedaba en ids que ya no existen).
        val previous = pendingProgress.read()
        val pending = composePending(previous, destination)
        pendingProgress.write(pending)
        try {
            transaction {
                store.putMap(moved.map { (key, change) -> SeriesMap(key.first, key.second, change.second) })
                userRows().followLedger()
            }
        } catch (e: Throwable) {
            // La tabla no cambió: el mapa de este intento no vale.
            if (previous.isEmpty()) pendingProgress.clear() else pendingProgress.write(previous)
            throw e
        }
        load()
        resumePendingProgress()
        return moved
    }

    /** Adónde va el progreso de cada id de serie que se deja ([moved]: ficha → id de antes y de ahora; [before]: el libro de antes): a la parte que se queda con más de sus fichas, y a igualdad a la de id menor. */
    private fun progressDestination(before: Map<Pair<String, String>, Long>, moved: Map<Pair<String, String>, Pair<Long, Long>>): Map<Long, Long> {
        val leaving = moved.values.mapTo(HashSet()) { it.first }.apply { remove(0L) }
        return before.entries.filter { it.value in leaving }.groupBy({ it.value }, { moved[it.key]?.second ?: it.value })
            .mapValues { (_, targets) ->
                val counts = targets.groupingBy { it }.eachCount()
                counts.entries.sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenBy { it.key }).first().key
            }
    }

    /** Anota un fallo sin que anotarlo pueda fallar a su vez (este código corre al arrancar y en las pruebas, sin el registro de la app). */
    private fun logQuietly(error: Throwable) { runCatching { app.kaizen.commons.logError(error) } }

    /** Aplica y borra el mapa de progreso que quedó pendiente (id antiguo → id vigente); sigue pendiente si falla. Devuelve cuántos ids tenía. */
    internal fun resumePendingProgress(): Int {
        val stored = runCatching { pendingProgress.read() }.getOrDefault(emptyMap())
        if (stored.isEmpty()) return 0
        // Solo vale lo que la tabla ya refleja: si el proceso murió entre guardar el mapa y confirmar la transacción, su destino no existe en la tabla
        // y el progreso no debe moverse a un id que nadie tiene (el siguiente apply volverá a calcular y guardar lo que toque).
        val known = runCatching { dao().allMap().mapTo(HashSet()) { it.seriesId } }.onFailure(::logQuietly).getOrNull() ?: return 0
        val pending = stored.filterValues { it in known }
        if (pending.isEmpty()) { runCatching { pendingProgress.clear() }; return 0 }
        val done = runCatching { progressFollow { id -> pending[id] ?: id } }.onFailure(::logQuietly).isSuccess
        if (done) runCatching { pendingProgress.clear() }.onFailure(::logQuietly)
        return pending.size
    }

    /** Lo pendiente de antes seguido por lo nuevo: un id antiguo llega de una sola vez al final de la cadena (100 → 5 y luego 5 → 9 queda 100 → 9). */
    private fun composePending(previous: Map<Long, Long>, next: Map<Long, Long>): Map<Long, Long> {
        val out = LinkedHashMap<Long, Long>()
        for ((from, to) in previous) out[from] = next[to] ?: to
        for ((from, to) in next) out.putIfAbsent(from, to)
        return out.filter { it.key != it.value }
    }
}

/** El mapa «id de serie antiguo → id vigente» del progreso por serie que aún no se aplicó tras cambiar los ids ([SeriesLedger.apply]). */
internal interface PendingProgress {
    fun read(): Map<Long, Long>
    fun write(moves: Map<Long, Long>)
    fun clear()
}

/** [PendingProgress] en `series-progress-pending.json` dentro del almacenamiento de la app (escrito a un temporal y renombrado). */
internal object PendingProgressFile : PendingProgress {
    private val file get() = java.io.File(app.kaizen.App.context.filesDir, "series-progress-pending.json")

    override fun read(): Map<Long, Long> {
        val f = file
        if (!f.isFile) return emptyMap()
        val array = org.json.JSONObject(f.readText()).optJSONArray("moves") ?: return emptyMap()
        return buildMap { for (i in 0 until array.length()) array.optJSONArray(i)?.let { put(it.getLong(0), it.getLong(1)) } }
    }

    override fun write(moves: Map<Long, Long>) {
        if (moves.isEmpty()) return clear()
        val target = file
        val temp = java.io.File(target.parentFile, "${target.name}.tmp")
        temp.writeText(org.json.JSONObject().put("moves", org.json.JSONArray(moves.map { org.json.JSONArray(listOf(it.key, it.value)) })).toString())
        if (!temp.renameTo(target)) { target.delete(); check(temp.renameTo(target)) { "no se pudo guardar ${target.name}" } }
    }

    override fun clear() { file.delete() }
}

/** El id de la serie de la ficha, o 0 si aún no lo tiene. Solo mira la memoria: sirve desde cualquier hilo. */
fun seriesIdOf(source: String, slug: String): Long = SeriesLedger.peek(source, slug) ?: 0L

