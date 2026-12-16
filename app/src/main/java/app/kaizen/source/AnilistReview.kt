package app.kaizen.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Una serie local cuyo mejor candidato de AniList es dudoso: espera a que el usuario diga si es ese anime. */
internal class PendingSeries(val fichas: List<Pair<String, String>>, val anilistId: Long, val nivel: String, val score: Double, val priority: Int)

/**
 * Revisión de los emparejados dudosos de AniList (ver `docs/wiki/emparejado-anilist.md`): lista las series con candidato dudoso, pide a AniList
 * el candidato para que el usuario lo compare y guarda su decisión. Lo que decide el usuario se escribe con `origen = usuario`: ningún trabajo
 * automático lo vuelve a tocar.
 */
internal object AnilistReview {
    /** Las series sin enlace aplicado y con un candidato dudoso (el de mayor puntuación), con favoritos y vistos primero y las más parecidas antes. */
    fun pending(series: Collection<SeriesWork>, rejected: (String, String) -> Set<Long> = { _, _ -> emptySet() }, row: (String, String) -> AnimeFuente?): List<PendingSeries> =
        series.mapNotNull { work ->
            val rows = rowsOf(work, row)
            if (rows.any { it.estado == AnimeFuente.APLICADO }) return@mapNotNull null
            // Los que ya se guardaron con un parecido tan bajo (antes todo lo no descartado era dudoso) no se preguntan.
            // Un anime que el usuario ya rechazó en alguna ficha de la serie no se vuelve a preguntar; otro distinto sí.
            val refused = work.fichas.flatMapTo(HashSet()) { (f, s) -> rejected(f, s) }
            val best = rows.filter { it.estado == AnimeFuente.PENDIENTE && it.anilistId != null && it.anilistId !in refused && it.puntuacion >= AnilistMatcher.DUDOSO_FROM }
                .maxByOrNull { it.puntuacion } ?: return@mapNotNull null
            val anilistId = best.anilistId ?: return@mapNotNull null
            PendingSeries(work.fichas, anilistId, best.nivel, best.puntuacion, work.priority)
        }.sortedWith(compareByDescending<PendingSeries> { it.priority }.thenByDescending { it.score })

    /**
     * Las series sin enlace cuyo candidato es un anime que ya está enlazado ([applied], por decisión del usuario o del emparejado): es el
     * mismo anime en otra ficha, así que se enlazan con él (origen auto, nivel «mismo-id»). Devuelve las filas a guardar; no toca lo del usuario.
     *
     * Una serie que ya tiene alguna ficha enlazada no se adopta entera: solo se completan sus fichas por revisar cuyo candidato es uno de los
     * animes que enlazan sus hermanas ([JoinRules.completions]).
     *
     * [appliedSlugs]: las fichas ya enlazadas de cada anime; la versión latina de una de ellas se enlaza con menos parecido ([JoinRules.DUB_FROM]).
     * [acceptable] juzga la fila tal como se guardaría: si el comprobador de enlaces la quitaría después (una película enlazada a una serie de TV,
     * un anime que no se parece a la ficha), no se adopta, para no enlazar y desenlazar en cada arranque.
     */
    fun adoptions(series: Collection<SeriesWork>, row: (String, String) -> AnimeFuente?, applied: Set<Long>, at: Long, appliedSlugs: Map<Long, Set<String>> = emptyMap(), acceptable: (AnimeFuente) -> Boolean = { true }): List<AnimeFuente> =
        series.flatMap { work ->
            val rows = rowsOf(work, row)
            val inSeries = rows.filter { it.estado == AnimeFuente.APLICADO }.mapNotNull { it.anilistId }.toSet()
            if (inSeries.isNotEmpty()) return@flatMap JoinRules.completions(work, row, inSeries, at, acceptable)
            // El mejor candidato de la serie, como en [pending]: solo se adopta si ese ya está enlazado y es lo bastante parecido.
            val best = rows.filter { it.estado == AnimeFuente.PENDIENTE && it.anilistId != null }.maxByOrNull { it.puntuacion }
                ?.takeIf { it.anilistId in applied && (it.puntuacion >= JoinRules.CONFIRMED_FROM || it.puntuacion >= JoinRules.DUB_FROM && JoinRules.isDubOf(it.slug, appliedSlugs[it.anilistId].orEmpty())) } ?: return@flatMap emptyList()
            notDecidedByUser(work.fichas, row).map { (f, s) -> AnimeFuente(f, s, best.anilistId, AnimeFuente.APLICADO, AnimeFuente.AUTO, "mismo-id", best.puntuacion, at) }
        }

    /** Las filas guardadas de las fichas de la serie (las que no tienen fila no salen). */
    private fun rowsOf(work: SeriesWork, row: (String, String) -> AnimeFuente?): List<AnimeFuente> = work.fichas.mapNotNull { (f, s) -> row(f, s) }

    /** Las fichas [fichas] cuya fila no es una decisión del usuario: lo que decidió el usuario no lo toca ningún trabajo automático. */
    private fun notDecidedByUser(fichas: List<Pair<String, String>>, row: (String, String) -> AnimeFuente?): List<Pair<String, String>> =
        fichas.filter { (f, s) -> row(f, s)?.origen != AnimeFuente.USUARIO }

    /** El anime candidato tal como lo da AniList (una petición, con el ritmo de [AnilistHttp]); null si no lo da. */
    suspend fun candidate(anilistId: Long): AnilistFichaRaw? = candidate(
        anilistId,
        // Room no se toca desde el hilo principal (la pantalla llama desde ahí).
        stored = { id -> withContext(Dispatchers.IO) { runCatching { app.kaizen.database.CatalogDB.INSTANCE.animeFichaDao().get(id) }.getOrNull() } },
        fetch = { AnilistClient(AnilistHttp::post).fichas(listOf(it)).firstOrNull() },
        save = { raw, at -> withContext(Dispatchers.IO) { runCatching { app.kaizen.database.CatalogDB.INSTANCE.animeFichaDao().let { dao -> dao.put(listOf(raw.toFicha(at, dao.get(raw.id)?.es))) } }.onFailure { app.kaizen.commons.logError(it) } } }
    )

    /**
     * El orden de búsqueda de [candidate]: la memoria, el catálogo ([stored]: la ficha ya descargada, si es de la consulta de hoy) y, solo si no está, AniList ([fetch]); lo pedido se guarda
     * en el catálogo ([save]) para no pedirlo otra vez, ni aquí ni en otra pasada.
     */
    internal suspend fun candidate(anilistId: Long, stored: suspend (Long) -> AnimeFicha?, fetch: suspend (Long) -> AnilistFichaRaw?, save: suspend (AnilistFichaRaw, Long) -> Unit, now: () -> Long = System::currentTimeMillis): AnilistFichaRaw? {
        candidates[anilistId]?.let { return it }
        // Solo vale la ficha de la consulta de hoy, no más vieja que el plazo del emparejado y que se lea (una guardada corrupta se vuelve a pedir).
        val found = stored(anilistId)?.takeIf { it.consulta == AnilistClient.FICHA_VERSION && it.descargada >= now() - AnilistSync.FICHA_TTL.inWholeMilliseconds }
            ?.let { runCatching { AnilistClient.rawOf(it.jsonText()) }.getOrNull() }
            ?: fetch(anilistId)?.also { save(it, now()) }
        return found?.also {
            // Pocas a la vez: son las de la serie que se mira y las que se adelantan (ver [prefetch]).
            if (candidates.size >= MAX_CANDIDATES) candidates.clear()
            candidates[anilistId] = it
        }
    }

    private val candidates = java.util.concurrent.ConcurrentHashMap<Long, AnilistFichaRaw>()
    private const val MAX_CANDIDATES = 12

    /** Descarga con antelación el candidato de AniList de las próximas series, para que al decidir la siguiente salga sin esperar a la red. */
    suspend fun prefetch(anilistIds: List<Long>) {
        for (id in anilistIds) app.kaizen.commons.runCatchingCoop { candidate(id) }
    }

    /**
     * Guarda la decisión del usuario para todas las fichas de la serie y la anota en el registro [decisions] (el que viaja entre equipos).
     * «Sí» ([same]): enlaza con el candidato (y guarda su ficha ya, si se descargó para compararlo) como `origen = usuario`. «No»: la ficha
     * queda sin enlace como «rechazado» automático (el rechazo vive en el registro, ligado a ese anime, no en una fila de usuario sin anime).
     * Devuelve lo que había antes en cada ficha, para poder deshacerlo con [undo].
     */
    fun decide(series: PendingSeries, same: Boolean, fuentes: AnimeFuenteDao, fichas: AnimeFichaDao, raw: AnilistFichaRaw?, at: Long, decisions: DecisionStore): List<AnimeFuente?> {
        val before = series.fichas.map { (fuente, slug) -> fuentes.get(fuente, slug) }
        // El registro va antes que las filas: la guardia de [fuentes] ya tiene que ver esta decisión.
        record(series, if (same) Veredicto.SI else Veredicto.NO, at, decisions)
        fuentes.put(series.fichas.map { (fuente, slug) ->
            if (same) AnimeFuente(fuente, slug, series.anilistId, AnimeFuente.APLICADO, AnimeFuente.USUARIO, "manual", 1.0, at)
            else AnimeFuente(fuente, slug, null, AnimeFuente.SIN_RESULTADO, AnimeFuente.AUTO, "rechazado", 0.0, at)
        })
        if (same && raw != null) fichas.put(listOf(raw.toFicha(at, fichas.get(raw.id)?.es)))
        return before
    }

    /**
     * Da por buena una serie sin preguntar (ver [AnilistCompare.auto]): enlaza todas sus fichas con el candidato como decisión automática
     * (origen auto, nivel «datos») y guarda la ficha de AniList. No toca lo que decidió el usuario.
     */
    fun accept(series: PendingSeries, score: Double, fuentes: AnimeFuenteDao, fichas: AnimeFichaDao, raw: AnilistFichaRaw, at: Long) {
        fuentes.put(notDecidedByUser(series.fichas, fuentes::get).map { (fuente, slug) -> AnimeFuente(fuente, slug, series.anilistId, AnimeFuente.APLICADO, AnimeFuente.AUTO, "datos", score, at) })
        fichas.put(listOf(raw.toFicha(at, fichas.get(raw.id)?.es)))
    }

    /** Guarda como «sin resultado» (origen auto, lo puede volver a mirar el emparejado) una serie cuyo candidato ya no pasa el corte del matcher. */
    fun discard(series: PendingSeries, fuentes: AnimeFuenteDao, at: Long) {
        fuentes.put(notDecidedByUser(series.fichas, fuentes::get).map { (fuente, slug) -> AnimeFuente(fuente, slug, null, AnimeFuente.SIN_RESULTADO, AnimeFuente.AUTO, "descartado", 0.0, at) })
    }

    /** Anota [veredicto] sobre el anime de la serie para cada una de sus fichas; lo que decide el usuario ahora es fiable y se ve en el momento. */
    private fun record(series: PendingSeries, veredicto: Veredicto, at: Long, decisions: DecisionStore) {
        decisions.put(series.fichas.map { (fuente, slug) -> DecisionRecord(fuente, slug, series.anilistId, veredicto, at, fiable = true, vista = at) })
    }

    /**
     * Deshace [decide]: cada ficha vuelve a lo que tenía ([before]); la que no tenía fila vuelve a quedar como candidato dudoso. En el
     * registro queda «deshecho» sobre ese anime, para que el deshacer también viaje a los demás equipos.
     */
    fun undo(series: PendingSeries, before: List<AnimeFuente?>, fuentes: AnimeFuenteDao, at: Long, decisions: DecisionStore) {
        // Primero el «deshecho»: si no, la guardia seguiría viendo el «no» y descartaría la duda que se restaura.
        record(series, Veredicto.DESHECHO, at, decisions)
        fuentes.put(series.fichas.mapIndexed { i, (fuente, slug) ->
            before.getOrNull(i) ?: AnimeFuente(fuente, slug, series.anilistId, AnimeFuente.PENDIENTE, AnimeFuente.AUTO, series.nivel, series.score, at)
        })
    }
}
