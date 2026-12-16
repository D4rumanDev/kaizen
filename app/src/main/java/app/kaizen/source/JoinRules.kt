package app.kaizen.source

/**
 * Las reglas que limpian las uniones con AniList, en un solo sitio (puras, sin base de datos ni red). Las usan el agrupado del catálogo
 * ([Partition]) y la revisión de enlaces ([AnilistReview]); medidas con `python tools/audit/audit.py quality`.
 *  - Series partidas: dos fichas de una misma fuente con el mismo anime de AniList son la misma serie si dicen la misma temporada y formato
 *    ([shapeOf]).
 *  - Fichas sin enlace: una ficha por revisar cuyo candidato es el anime de una hermana de su serie se enlaza con él ([completions]).
 */
internal object JoinRules {
    /** Desde este parecido, un candidato que ya está enlazado en otra ficha de la serie, o que el usuario ya confirmó, se da por bueno sin volver a preguntar. */
    // Es el «probable» del matcher (una sola cifra): con otra temporada el parecido no pasa de 0,75, así que esas siguen preguntándose.
    const val CONFIRMED_FROM = AnilistMatcher.PROBABLE_FROM

    /** Parecido mínimo para enlazar la versión latina de una serie ya enlazada ([isDubOf]): su título lleva «Latino» y suele no dar año, así que no llega a [CONFIRMED_FROM]. */
    const val DUB_FROM = 0.6

    /** Si [slug] es la versión latina («…-latino») de alguna de las fichas enlazadas [linked] con el mismo anime: empieza como ella. Con «x» y «x-latino» las webs hablan de la misma serie (ver `Catalog.fichasOf`). */
    fun isDubOf(slug: String, linked: Collection<String>): Boolean =
        slug.endsWith("-latino") && linked.any { !it.endsWith("-latino") && slug.startsWith("$it-") }

    /** La temporada y el formato que dice un slug; dos slugs de una misma fuente son compatibles si dicen lo mismo. */
    fun shapeOf(slug: String): Pair<Int, String?> {
        val parts = AnilistMatcher.split(AnilistMatcher.normalize(slug.replace('-', ' ')))
        return parts.season to parts.format
    }

    /**
     * Las fichas por revisar de una serie que ya tiene fichas enlazadas ([inSeries], sus animes de AniList) cuyo candidato es uno de esos animes
     * con parecido suficiente ([CONFIRMED_FROM]): una hermana ya confirmó que ese anime es el de la serie. Cada ficha con su propio candidato;
     * las del usuario no se tocan. [acceptable] juzga la fila tal como se guardaría (ver [AnilistReview.adoptions]).
     */
    fun completions(work: SeriesWork, row: (String, String) -> AnimeFuente?, inSeries: Set<Long>, at: Long, acceptable: (AnimeFuente) -> Boolean): List<AnimeFuente> =
        work.fichas.mapNotNull { (f, s) ->
            val own = row(f, s)?.takeIf { it.estado == AnimeFuente.PENDIENTE && it.origen != AnimeFuente.USUARIO && it.anilistId in inSeries && it.puntuacion >= CONFIRMED_FROM } ?: return@mapNotNull null
            AnimeFuente(f, s, own.anilistId, AnimeFuente.APLICADO, AnimeFuente.AUTO, "mismo-id", own.puntuacion, at).takeIf(acceptable)
        }
}
