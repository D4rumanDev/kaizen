package app.kaizen.source

import app.kaizen.pojos.av1.SeriesSummary

/** La entrada del catálogo de cada serie. Qué fichas forman una serie lo decide [Partition]; aquí solo se resume el grupo ya decidido. */
object SeriesResolver {
    /** Nombre real de una serie: el de la primera ficha cuyo nombre no es solo su slug con espacios. */
    private fun realName(group: List<SeriesSummary>): String =
        // Con «x» y «x-latino» unidas, el nombre de la serie sale de la ficha base si tiene nombre real.
        group.sortedBy { it.slug.endsWith("-latino") }.firstOrNull { !it.name.equals(it.slug.replace('-', ' '), ignoreCase = true) }?.name ?: group.first().name

    /** Une las fichas de una misma serie en una entrada: nombre real, nota (la de AniList de sus fichas) y año más antiguo. */
    fun entryOf(key: String, group: List<SeriesSummary>, updatedAt: Long): CatalogEntry {
        val weighted = weightedStarsOf(group)
        return CatalogEntry(
            key = key,
            name = realName(group),
            score = weighted?.first ?: group.firstNotNullOfOrNull { it.score },
            votes = weighted?.second ?: 0,
            year = group.mapNotNull { it.year }.minOrNull(),
            updatedAt = updatedAt
        )
    }
}
