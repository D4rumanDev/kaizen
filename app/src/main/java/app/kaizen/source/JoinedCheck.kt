package app.kaizen.source

/**
 * Qué series unidas merecen mirarse: las que juntan fichas con títulos que no se parecen (una mezcla de dos series). Así se revisan unas
 * decenas, ordenadas de más a menos sospechosa, en vez de miles.
 */
internal object JoinedCheck {
    /** Por debajo de este parecido entre las fichas de una serie, la serie es sospechosa. */
    const val MIN_COHESION = 0.4

    /**
     * El parecido de la serie consigo misma: de cada ficha, lo que más se parece a otra, y de esas la que menos (una ficha ajena baja todo).
     * Si todas las fichas están enlazadas al mismo anime de AniList ([linked]) cuentan como de acuerdo (1,0).
     */
    fun cohesion(fichas: List<Pair<String, String>>, linked: Map<Pair<String, String>, Long>): Double {
        if (fichas.size < 2) return 1.0
        val ids = fichas.map { linked[it] }
        if (ids.all { it != null } && ids.toSet().size == 1) return 1.0
        val words = fichas.map { (_, slug) -> AnilistMatcher.split(AnilistLinkCheck.slugTitle(slug)).words.toSet() }
        if (words.any { it.isEmpty() }) return 1.0
        // El mismo parecido que el emparejado: palabras compartidas o letras pegadas («hackgu-trilogy», «hack-gu-trilogy» y «hackgutrilogy» son el mismo título).
        return words.indices.minOf { i -> words.indices.filter { it != i }.maxOf { j -> AnilistMatcher.wordSimilarity(words[i], words[j]) } }
    }
}
