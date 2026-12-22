package app.kaizen.source

import androidx.paging.Pager
import androidx.paging.PagingSource
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingState
import androidx.paging.filter
import androidx.sqlite.db.SimpleSQLiteQuery
import app.kaizen.pojos.av1.SeriesSummary
import app.kaizen.commons.logError
import app.kaizen.commons.runCatchingCoop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds

/**
 * Catálogo interno, lado de lectura: lista de todas las series de las fuentes activas (solo nombres y datos básicos)
 * y en qué fuente está cada una. Con él, el directorio y la búsqueda salen de la base de datos: ordenados, unidos
 * entre fuentes y sin pedir una página a cada servidor por cada pantalla. Lo genera [CatalogBuilder].
 */
object Catalog {
    private val dao get() = catalogDao

    /** Si el catálogo puede responder: alguna fuente activa está recorrida y la consulta no pide género ni «en emisión». */
    suspend fun canServe(query: SearchQuery): Boolean = withContext(Dispatchers.IO) {
        query.genre == null && !query.airing && isUsable()
    }

    /** Si el catálogo se ha recorrido y tiene series: sin él no se puede buscar series ni proponer uniones (se recorre en Configuración › Catálogo). */
    suspend fun isReady(): Boolean = withContext(Dispatchers.IO) { isUsable() }

    /** Resultados de la consulta desde la base de datos, paginados. */
    fun paged(query: SearchQuery): Flow<PagingData<SeriesSummary>> {
        val sources = AnimeSources.enabled.map { it.id }
        // Con texto, la misma búsqueda tolerante que el buscador de «Unir» (sin acentos, símbolos ni vocales largas): «Hyoken» = «Hyouken».
        if (query.text.isNotBlank()) return kotlinx.coroutines.flow.flow { emit(PagingData.from(runCatchingCoop { tolerantCards(query, sources) }.onFailure(::logError).getOrDefault(emptyList()))) }
        return Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false)) {
            CatalogCardPagingSource(
                dao.entries(
                    sources, query.text.trim(), query.minScore,
                    query.years?.first, query.years?.last,
                    if (query.sort == SortBy.RATING) 1 else 0
                ), dao, sources
            )
        }.flow.map { data ->
            // Un filtro nuevo por lista: lo ya mostrado en una página no vuelve a salir en la siguiente.
            val isNewSeries = newSeriesFilter()
            data.filter(isNewSeries)
        }
    }

    /**
     * Filtro con memoria para un listado: deja pasar una serie la primera vez y rechaza las siguientes, aunque el catálogo las tenga en dos entradas
     * (misma regla de «misma serie» que el resto de listados, [SeriesDedupe]).
     */
    internal fun newSeriesFilter(dedupe: SeriesDedupe = SeriesDedupe()): (SeriesSummary) -> Boolean = { card ->
        synchronized(dedupe) { dedupe.isNew(card.slug, card.name, card.source, year = card.year) }
    }

    /** Series que casan con el texto de [query] (por nombre plegado o por fragmento de slug), con sus filtros de nota y año, como tarjetas. */
    private suspend fun tolerantCards(query: SearchQuery, sources: List<String>): List<SeriesSummary> = withContext(Dispatchers.IO) {
        // Sin tope antes de filtrar (las de fuentes desactivadas o fuera de nota/año no deben quitar sitio a las demás): el tope va al final.
        val byName = EntrySearch.byFoldedName(foldedEntries(), query.text, limit = Int.MAX_VALUE)
        val bySlug = EntrySearch.slugFragment(query.text).takeIf { it.length >= 3 }?.let(dao::searchBySlug).orEmpty()
        val matches = EntrySearch.merge(byName, bySlug, limit = Int.MAX_VALUE).asSequence().filter { entry ->
            (query.minScore == null || (entry.score ?: 0.0) >= query.minScore) &&
                (query.years == null || entry.year?.let { it in query.years } == true) &&
                dao.links(entry.key).any { it.sourceId in sources }
        }
        val selected = (if (query.sort == SortBy.RATING) matches.sortedByDescending { it.score ?: 0.0 } else matches)
            .take(SEARCH_LIMIT).toList()
        cardsOf(selected, sources)
    }

    /**
     * Una serie para elegirla en un buscador: clave (el id de la serie como texto), nombre y portadas posibles (la propia del usuario primero). Si es una ficha
     * concreta de una serie, [sourceId] y [slug] dicen cuál.
     */
    class Pick(
        val key: String, val name: String, val covers: List<String>,
        val sourceId: String? = null, val slug: String? = null,
        /** Año de estreno de la serie (el más antiguo de sus fichas) si alguna fuente lo da. */
        val year: Int? = null,
        /** Nombres de las fuentes donde está la serie. */
        val sources: List<String> = emptyList()
    )

    /**
     * Hasta 20 series del catálogo que casan con [text] por nombre (todas las palabras escritas, sin distinguir mayúsculas) o por slug (vacío si el
     * texto está en blanco).
     */
    suspend fun searchEntries(text: String): List<Pick> = withContext(Dispatchers.IO) {
        val byName = EntrySearch.byFoldedName(foldedEntries(), text)
        val bySlug = EntrySearch.slugFragment(text).takeIf { it.length >= 3 }?.let(dao::searchBySlug).orEmpty()
        EntrySearch.merge(byName, bySlug).map { pickOf(it, dao.links(it.key)) }
    }

    // Los nombres del catálogo ya plegados para buscar; se rehacen si cambia el número de series.
    private var foldedCache: Pair<Int, List<Pair<CatalogEntry, String>>>? = null

    private fun foldedEntries(): List<Pair<CatalogEntry, String>> {
        val count = dao.count()
        foldedCache?.takeIf { it.first == count }?.let { return it.second }
        return dao.allEntries().map { it to foldTitleUncached(it.name) }.also { foldedCache = count to it }
    }

    private val episodeCache = Memo<Int>()
    private val factsCache = Memo<SourceFacts>()
    private val consults = FichaConsults(active = ::isActive)

    /** Si [sourceId] está marcada en Configuración: una web desactivada no se consulta para nada que no sea abrir a mano una ficha suya. */
    fun isActive(sourceId: String): Boolean = AnimeSources.selected.any { it.id == sourceId }

    /** Cuántos episodios tiene publicados la ficha [slug] de [sourceId] (lo que lista su fuente); null si no responde a tiempo o si la fuente está desactivada (no se le pide nada). */
    suspend fun episodeCount(sourceId: String, slug: String): Int? = consults.of(sourceId, slug, episodeCache) { SourceCache.episodes(AnimeSources.of(sourceId), slug) }

    /** Lo que la ficha de una fuente dice de la serie, para compararlo con AniList: episodios, si sigue en emisión, géneros (slugs) y estudio. */
    class SourceFacts(val episodes: Int?, val airing: Boolean, val genres: List<String>, val studio: String?, val year: Int?, val formato: String? = null, val idMal: Long? = null, val names: List<String> = emptyList(), val duration: Int? = null)

    /** Los datos de la ficha [slug] de [sourceId] (de la copia guardada si la serie ya no cambia; si no, una petición con el mismo ritmo y límite que [episodeCount], ver [FichaConsults]); null si no responde a tiempo. */
    suspend fun facts(sourceId: String, slug: String): SourceFacts? = consults.of(sourceId, slug, factsCache) {
        // Por el mismo camino que abrir la ficha: una serie finalizada y completa sale de la copia guardada sin pedir nada (ver FichaPolicy); la demás, de la web, y se guarda.
        val series = AnimeSources.openAnime(AnimeSources.of(sourceId).animeUrl(slug), alternatives = false) ?: return@of null
        // Lo que dice la web de la ficha (formato, idMal…): del mismo registro que se guardó al abrirla.
        val web = runCatching { FichaData.get(app.kaizen.database.CatalogDB.INSTANCE.webFichaDao(), sourceId, slug) }.getOrNull()
        SourceFacts(series.chapters.size.takeIf { it > 0 }, series.state == 1, series.genres.map { it.slug }, series.studio, series.year, web?.formato, web?.idMal, web?.let { w -> w.nombres.filter { it != w.romaji } }.orEmpty(), web?.duracion)
    }

    /**
     * Las fichas de [pick]: (id de fuente, nombre de fuente, slug). Una sola si el resultado ya es una ficha concreta; si no, la de cada
     * fuente activa donde está la serie (con «x» y «x-latino» gana la base).
     */
    suspend fun fichasOf(pick: Pick): List<Triple<String, String, String>> {
        if (pick.sourceId != null && pick.slug != null) return listOf(Triple(pick.sourceId, AnimeSources.of(pick.sourceId).name, pick.slug))
        val enabled = AnimeSources.enabled.map { it.id }
        val links = withContext(Dispatchers.IO) { dao.links(pick.key) }
        return links.filter { it.sourceId in enabled }.groupBy { it.sourceId }
            .map { (_, sameSource) -> sameSource.minWith(compareBy<CatalogLink>({ it.slug.endsWith("-latino") }, { it.slug })) }
            .sortedBy { enabled.indexOf(it.sourceId) }
            .map { Triple(it.sourceId, AnimeSources.of(it.sourceId).name, it.slug) }
    }

    /** La serie del catálogo a la que pertenece la ficha ([sourceId], [slug]), con su año y sus fuentes; null si el catálogo no la tiene. */
    /** Las carátulas de las fichas [fichas] (fuente, slug) sin pasar por el catálogo: para una serie que aún no está en él. Consulta (y puede escribir) la base de ids: solo en segundo plano, nunca al dibujar. */
    suspend fun coversOfFichas(fichas: List<Pair<String, String>>): List<String> = withContext(Dispatchers.IO) {
        fichas.take(3).map { (source, slug) -> AnimeSources.of(source).coverUrl(AnimeIds.forSlug(slug, source), slug) }
    }

    suspend fun pickOfFicha(sourceId: String, slug: String): Pick? = withContext(Dispatchers.IO) {
        if (!isUsable()) return@withContext null
        val key = dao.keyOf(sourceId, slug) ?: return@withContext null
        dao.entriesOf(listOf(key)).firstOrNull()?.let { pickOf(it, dao.links(key)) }
    }

    /** Resuelve varias fichas de una vez para pantallas que muestran enlaces ya confirmados. */
    internal suspend fun picksOfFichas(fichas: List<Pair<String, String>>): Map<Pair<String, String>, Pick> = withContext(Dispatchers.IO) {
        if (fichas.isEmpty() || !isUsable()) return@withContext emptyMap()
        buildMap {
            // Mantener cada consulta por debajo del límite de parámetros de SQLite (dos por ficha).
            for (batch in fichas.distinct().chunked(300)) {
                val matched = linksForFichasBatch(batch)
                val keys = matched.map { it.key }.distinct()
                if (keys.isEmpty()) continue
                val entries = dao.entriesOf(keys).associateBy { it.key }
                val linksByKey = dao.linksForKeys(keys).groupBy { it.key }
                val keyByFicha = matched.associate { (it.sourceId to it.slug) to it.key }
                for (ficha in batch) {
                    val key = keyByFicha[ficha] ?: continue
                    val entry = entries[key] ?: continue
                    val links = linksByKey[key] ?: continue
                    put(ficha, pickOf(entry, links))
                }
            }
        }
    }

    /** Nota (solo si es positiva) y año del catálogo para las fichas exactas indicadas. Una consulta acotada por lote, no por tarjeta. */
    internal suspend fun scoreAndYears(fichas: List<Pair<String, String>>): Map<Pair<String, String>, Pair<Double?, Int?>> = withContext(Dispatchers.IO) {
        if (fichas.isEmpty() || !isUsable()) return@withContext emptyMap()
        buildMap {
            for (batch in fichas.distinct().chunked(300)) {
                val matched = linksForFichasBatch(batch)
                if (matched.isEmpty()) continue
                val entries = dao.entriesOf(matched.map { it.key }.distinct())
                putAll(scoreYearsFrom(batch, matched, entries))
            }
        }
    }

    /** Mapea lecturas ya cargadas al dato que usa el orden de listas; una nota 0 sigue contando como ausente. */
    internal fun scoreYearsFrom(
        fichas: List<Pair<String, String>>, links: List<CatalogLink>, entries: List<CatalogEntry>
    ): Map<Pair<String, String>, Pair<Double?, Int?>> {
        val wanted = fichas.toSet()
        val entriesByKey = entries.associateBy { it.key }
        return buildMap {
            links.forEach { link ->
                val ficha = link.sourceId to link.slug
                if (ficha !in wanted) return@forEach
                val entry = entriesByKey[link.key] ?: return@forEach
                val score = entry.score?.takeIf { it > 0 }
                val year = entry.year
                if (score != null || year != null) put(ficha, score to year)
            }
        }
    }

    /** Resuelve fichas exactas con parámetros, en lotes de hasta 300 pares para no superar el límite de SQLite. */
    private fun linksForFichasBatch(batch: List<Pair<String, String>>): List<CatalogLink> {
        if (batch.isEmpty()) return emptyList()
        val where = batch.joinToString(" OR ") { "(sourceId = ? AND slug = ?)" }
        val args = batch.flatMap { listOf(it.first, it.second) }.toTypedArray()
        return dao.linksOfFichas(SimpleSQLiteQuery("SELECT * FROM CatalogLink WHERE $where", args))
    }


    /** Una ficha de una serie unida, para mostrarla en la ficha de otra: de qué fuente es, su slug y la serie a la que pertenece. */
    class JoinedFicha(
        val sourceId: String, val sourceName: String, val slug: String, val aid: Int, val name: String, val covers: List<String>,
        val year: Int? = null
    )

    /** Las otras fichas (de otras fuentes, o de la misma con otro slug) de la serie de la ficha [slug] de [sourceId]. Vacío sin catálogo. */
    suspend fun joinedFichas(sourceId: String, slug: String): List<JoinedFicha> = withContext(Dispatchers.IO) {
        val key = if (isUsable()) dao.keyOf(sourceId, slug) else null
        val entry = key?.let { dao.entriesOf(listOf(it)).firstOrNull() }
        val name = entry?.name ?: titleFromSlug(slug)
        val fromCatalog = key?.let { k ->
            dao.links(k).filterNot { it.sourceId == sourceId && it.slug == slug }.map { link ->
                val source = AnimeSources.of(link.sourceId)
                val aid = link.aid.takeIf { it > 0 } ?: AnimeIds.forSlug(link.slug, link.sourceId)
                JoinedFicha(link.sourceId, source.name, link.slug, aid, name, listOf(source.coverUrl(aid, link.slug)), link.year ?: entry?.year)
            }
        }.orEmpty()
        // Las uniones del usuario valen aunque el catálogo aún no tenga alguna de las fichas (un estreno, una fuente que no respondió).
        val known = fromCatalog.map { it.sourceId to it.slug }.toSet()
        val fromRules = ruleSiblings(sourceId, slug).filterNot { it in known }.map { (siblingSource, siblingSlug) ->
            val source = AnimeSources.of(siblingSource)
            val aid = AnimeIds.forSlug(siblingSlug, siblingSource)
            JoinedFicha(siblingSource, source.name, siblingSlug, aid, name, listOf(source.coverUrl(aid, siblingSlug)))
        }
        (fromCatalog + fromRules).sortedWith(compareBy({ it.sourceName }, { it.slug }))
    }

    /** Las otras fichas que, por las reglas del usuario y los ids de serie, son la misma serie que ([sourceId], [slug]); no necesita el catálogo. */
    private fun ruleSiblings(sourceId: String, slug: String): List<Pair<String, String>> =
        SeriesLedger.peekKey(sourceId, slug)?.let { SeriesLedger.fichasOfKeys(listOf(it)) }.orEmpty().filterNot { it == sourceId to slug }.sortedWith(compareBy({ it.first }, { it.second }))

    /**
     * Fichas que las fuentes activas devuelven al buscar [text] directamente, sin pasar por el catálogo: sirve para unir una serie
     * que el catálogo aún no tiene (un estreno) o cuyo nombre no contiene el texto. Si el catálogo conoce la ficha, la [Pick] lleva
     * su clave; si no, la clave va vacía y se identifica por [Pick.sourceId] y [Pick.slug]. Una fuente que tarda más de
     * [LIVE_TIMEOUT] o falla no aporta.
     */
    suspend fun searchLive(text: String): List<Pick> = coroutineScope {
        val query = SearchQuery(text = text.trim())
        if (query.text.length < 2) return@coroutineScope emptyList()
        // Las webs buscan mal con varias palabras o con símbolos («Magical Explorer» no encuentra «Magical★Explorer»): con varias
        // se les pide la más larga y aquí se queda lo que contiene todas.
        val several = searchWords(query.text).size > 1
        val fetch = if (several) SearchQuery(text = longestWord(query.text).ifEmpty { query.text }) else query
        AnimeSources.enabled.map { source ->
            async {
                withTimeoutOrNull(LIVE_TIMEOUT) {
                    runCatchingCoop { SearchEngine.applyLocal(fetch, source, source.search(fetch, null).items) }.getOrNull()
                }.orEmpty().filter { !several || nameMatches(it.name, query.text) }.map { item -> source to item }
            }
        }.awaitAll().flatten().distinctBy { (source, item) -> source.id to item.slug }.take(LIVE_MAX).map { (source, item) ->
            val key = withContext(Dispatchers.IO) { dao.keyOf(source.id, item.slug) }.orEmpty()
            val cover = source.coverUrl(item.aid, item.slug)
            Pick(key, item.name, listOf(cover), source.id, item.slug, item.year, listOf(source.name))
        }
    }

    private val LIVE_TIMEOUT = 8.seconds
    private const val LIVE_MAX = 30
    private const val SEARCH_LIMIT = 100

    /** Una propuesta de unión lista para mostrar: las dos series y las fichas (fuente · slug) de cada una. */
    class Proposal(val cleanSlug: String, val first: Pick, val second: Pick, val firstFichas: List<Pair<String, String>>, val secondFichas: List<Pair<String, String>>, val inferred: Boolean = false,
        /** Las fichas (de las dos series) cuyo slug limpio es [cleanSlug]: las que motivan la propuesta. */
        val matching: Set<Pair<String, String>> = emptySet())

    /** Series que el catálogo mantiene separadas aunque comparten el slug sin sufijos ([MergeProposals]). Vacío sin catálogo. */
    suspend fun mergeProposals(): List<Proposal> = withContext(Dispatchers.IO) {
        if (!isUsable()) return@withContext emptyList()
        val links = dao.allLinks()
        val byKey = links.groupBy { it.key }
        val learned = MergeProposals.learnedSuffixes(links)
        MergeProposals.find(dao.allEntries(), links).map { found ->
            val first = byKey[found.first.key].orEmpty()
            val second = byKey[found.second.key].orEmpty()
            Proposal(found.cleanSlug, pickOf(found.first, first), pickOf(found.second, second), fichasOf(first), fichasOf(second), found.inferred,
                (first + second).filter { MergeProposals.cleanSlugWith(it.slug, learned) == found.cleanSlug }.map { it.sourceId to it.slug }.toSet())
        }
    }

    /** Una serie que el catálogo ha juntado a partir de varias fichas (fuente, slug), con su nombre y portadas. */
    class Joined(val pick: Pick, val fichas: List<Pair<String, String>>, val labels: List<String>)

    /** Las series que tienen más de una ficha: lo que se juntó solo (por slug o título) o por el usuario. Vacío sin catálogo. */
    suspend fun joinedSeries(): List<Joined> = withContext(Dispatchers.IO) {
        if (!isUsable()) return@withContext emptyList()
        val entries = dao.allEntries().associateBy { it.key }
        dao.allLinks().groupBy { it.key }.mapNotNull { (key, links) ->
            val fichas = links.map { it.sourceId to it.slug }.distinct().sortedWith(compareBy({ it.first }, { it.second }))
            val entry = entries[key]
            if (fichas.size < 2 || entry == null) null
            else Joined(pickOf(entry, links), fichas, fichas.map { (source, slug) -> fichaLabel(source, slug) })
        }.sortedBy { it.pick.name.lowercase() }
    }

    private fun fichasOf(links: List<CatalogLink>) = links.map { it.sourceId to it.slug }.distinct().sortedWith(compareBy({ it.first }, { it.second }))

    private fun fichaLabel(sourceId: String, slug: String) = "${AnimeSources.of(sourceId).name} · $slug"

    /** La serie para elegir: sus portadas salen de [links], las fichas que ya se leyeron de la base de datos. */
    private fun pickOf(entry: CatalogEntry, links: List<CatalogLink>): Pick {
        val covers = links.map { link ->
            AnimeSources.of(link.sourceId).coverUrl(link.aid.takeIf { it > 0 } ?: AnimeIds.forSlug(link.slug, link.sourceId), link.slug)
        }
        return Pick(entry.key, entry.name, listOfNotNull(UserRules.coverOfSeries(entry.key.toLongOrNull())) + covers, year = entry.year,
            sources = links.map { AnimeSources.of(it.sourceId).name }.distinct())
    }

    /** Carga de una vez los enlaces de un conjunto de resultados y forma sus tarjetas. */
    private suspend fun cardsOf(entries: List<CatalogEntry>, sources: List<String>): List<SeriesSummary> = withContext(Dispatchers.IO) {
        val links = if (entries.isEmpty()) emptyList() else dao.linksForKeys(entries.map { it.key })
        val byKey = links.groupBy { it.key }
        entries.mapNotNull { entry -> byKey[entry.key]?.let { cardOf(entry, it, sources) } }
    }

    /** Tarjeta de una serie: se abre en la primera fuente activa que la tiene. [links] ya se cargó en lote. */
    internal fun cardOf(entry: CatalogEntry, links: List<CatalogLink>, sources: List<String>): SeriesSummary? {
        val link = links.filter { it.sourceId in sources }
            // Con «x» y «x-latino» de la misma fuente gana la base, siempre la misma (el orden de la consulta no está fijado).
            .minWithOrNull(compareBy<CatalogLink>({ sources.indexOf(it.sourceId) }, { it.slug.endsWith("-latino") }, { it.slug })) ?: links.firstOrNull() ?: return null
        return SeriesSummary(
            aid = link.aid.takeIf { it > 0 } ?: AnimeIds.forSlug(link.slug, link.sourceId),
            name = entry.name,
            slug = link.slug,
            category = 1,
            source = link.sourceId,
            score = entry.score,
            votes = entry.votes,
            year = entry.year
        )
    }

    /** El aid de la ficha ([source], [slug]) que guarda el catálogo (el de la web), o el derivado del slug si no lo conoce. */
    suspend fun aidOf(source: String, slug: String): Int = withContext(Dispatchers.IO) {
        dao.keyOf(source, slug)?.let { key -> dao.links(key).firstOrNull { it.sourceId == source && it.slug == slug }?.aid }?.takeIf { it > 0 } ?: AnimeIds.forSlug(slug, source)
    }

    /** Si alguna fuente activa está recorrida y hay datos (se puede confiar en los enlaces de esas fuentes). */
    internal fun isUsable(): Boolean = AnimeSources.enabled.any { CatalogStates[it.id].checkedAt > 0 } && dao.count() > 0

    /**
     * Otras fuentes activas que tienen la misma serie que la ficha [url] de [from], con su slug: alternativa
     * cuando [from] no responde. Vacío si el catálogo no la conoce.
     */
    suspend fun alternatives(from: AnimeSource, url: String): List<Pair<AnimeSource, String>> = withContext(Dispatchers.IO) {
        if (!isUsable()) return@withContext emptyList()
        val last = slugOfUrl(url)
        val key = dao.keyOf(from.id, last) ?: dao.keyOf(from.id, last.removeSuffix("-anime")) ?: return@withContext emptyList()
        AnimeSources.enabled.filter { it.id != from.id }.mapNotNull { source -> dao.slugOf(key, source.id)?.let { source to it } }
    }

    /**
     * Sin catálogo no se sabe cómo llama otra fuente a la serie: se prueba el slug sin el sufijo de plataforma («x-anime», «x-tv»),
     * que es como la suelen llamar. Es una apuesta para pedir una URL, no una identidad: la identidad la dan los ids de serie.
     */
    private fun guessSlug(slug: String) = cleanSlug(slug)

    /**
     * Slug de la serie [fromSlug] (de la fuente [fromSource]) en la fuente [target], según el catálogo.
     * Devuelve null si [target] no la tiene, para no pedirle algo que no existe. Sin catálogo se supone el
     * mismo slug.
     */
    suspend fun slugIn(target: AnimeSource, fromSource: String, fromSlug: String): String? = withContext(Dispatchers.IO) {
        if (!isUsable()) return@withContext guessSlug(fromSlug)
        // Serie aún no recorrida (estrenos del horario): se prueba su slug sin sufijo, como sin catálogo.
        val key = dao.keyOf(fromSource, fromSlug) ?: return@withContext guessSlug(fromSlug)
        dao.slugOf(key, target.id)
    }

    /** Igual que [slugIn] cuando no se sabe de qué fuente viene el slug (recomendados). */
    suspend fun slugAny(target: AnimeSource, fromSlug: String): String? = withContext(Dispatchers.IO) {
        if (!isUsable()) return@withContext guessSlug(fromSlug)
        val key = dao.keyOfSlug(fromSlug) ?: return@withContext guessSlug(fromSlug)
        dao.slugOf(key, target.id)
    }

    /**
     * Nota en estrellas que el catálogo guarda de la serie de la ficha [source]/[slug]: la de AniList (ver [AnilistScores]), o null si no tiene
     * o la serie no está.
     */
    suspend fun ratingOf(source: String, slug: String): Double? = withContext(Dispatchers.IO) {
        if (!isUsable()) return@withContext null
        dao.keyOf(source, slug)?.let(::ratingOfKey)
    }

    private fun ratingOfKey(key: String): Double? =
        dao.entriesOf(listOf(key)).firstOrNull()?.score?.takeIf { it > 0 }
}

/** Convierte cada página de entradas usando una sola lectura de enlaces, conservando el PagingSource de Room y sus claves. */
private class CatalogCardPagingSource(
    private val entries: PagingSource<Int, CatalogEntry>,
    private val dao: CatalogDao,
    private val sources: List<String>
) : PagingSource<Int, SeriesSummary>() {
    init {
        entries.registerInvalidatedCallback { invalidate() }
        registerInvalidatedCallback { entries.invalidate() }
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, SeriesSummary> = try {
        when (val page = entries.load(params)) {
            is LoadResult.Page -> {
                val linksByKey = withContext(Dispatchers.IO) { dao.linksForKeys(page.data.map { it.key }).groupBy { it.key } }
                val cards = page.data.mapNotNull { entry -> linksByKey[entry.key]?.let { Catalog.cardOf(entry, it, sources) } }
                LoadResult.Page(cards, page.prevKey, page.nextKey, page.itemsBefore, page.itemsAfter)
            }
            is LoadResult.Error -> LoadResult.Error(page.throwable)
            is LoadResult.Invalid -> LoadResult.Invalid()
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        LoadResult.Error(error)
    }

    override fun getRefreshKey(state: PagingState<Int, SeriesSummary>): Int? =
        state.anchorPosition?.let { (it - state.config.initialLoadSize / 2).coerceAtLeast(0) }
}
