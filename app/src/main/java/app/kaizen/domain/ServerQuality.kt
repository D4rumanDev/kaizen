package app.kaizen.domain

/** Ordena los servidores de un capítulo por la calidad medida ([QualityStats]) y decide cuál usar solo. Funciones puras. */
object ServerQuality {
    /** Días que cuentan para elegir: pocos, para seguir los cambios de la red. */
    const val CHOICE_DAYS = 14

    /** Alto a partir del cual no se buscan servidores mejores. */
    const val FULL_HD = 1080

    data class Pair(val source: String, val server: String)

    /** Lo medido de una pareja: alto y velocidad medios y en cuántas de las [count] reproducciones hubo cortes. */
    data class Summary(val pair: Pair, val count: Int, val height: Int, val kbps: Long, val stalls: Int) {
        /** «Va bien»: cortes en menos de la mitad. */
        val good: Boolean get() = stalls * 2 < count
    }

    /** Un servidor que se puede elegir. [explorable]: merece probarlo sin datos (se podrá medir). [failing]: está fallando ahora. */
    data class Candidate<T>(val item: T, val pair: Pair, val explorable: Boolean, val failing: Boolean)

    /** Lo medido en los últimos [days] días, de mejor a peor: las que van bien primero, por alto y después por velocidad. */
    fun summaries(rows: List<QualityStats.Row>, today: Long, days: Int = CHOICE_DAYS): List<Summary> =
        rows.filter { it.day > today - days }.groupBy { Pair(it.source, it.server) }.map { (pair, group) ->
            val count = group.sumOf { it.count }
            Summary(pair, count, (group.sumOf { it.sumHeight } / count).toInt(), group.sumOf { it.sumKbps } / count, group.sumOf { it.stalls })
        }.sortedWith(compareByDescending<Summary> { it.good }.thenByDescending { it.height }.thenByDescending { it.kbps })

    private const val EXPLORE = 0
    private const val GOOD = 1
    private const val UNKNOWN = 2
    private const val STALLING = 3
    private const val FAILING = 4

    /**
     * Estable ([candidates] llega en orden de salud): el [preferred] de Ajustes, las que van bien (a igual alto, el [remembered] y la más rápida),
     * las que no tienen datos (el [remembered] primero), las que tienen cortes y las que fallan ahora. Si la mejor que va bien no llega a
     * [FULL_HD], las sin datos explorables van delante: si no, nunca se descubriría una mejor.
     */
    fun <T> order(candidates: List<Candidate<T>>, summaries: List<Summary>, preferred: String?, remembered: String?): List<Candidate<T>> {
        val byPair = summaries.associateBy { it.pair }
        val best = candidates.filterNot { it.failing }.mapNotNull { byPair[it.pair]?.takeIf(Summary::good) }.maxOfOrNull { it.height }
        val explore = best != null && best < FULL_HD
        fun group(candidate: Candidate<T>): Int {
            val summary = byPair[candidate.pair]
            return when {
                candidate.failing -> FAILING
                summary == null -> if (explore && candidate.explorable) EXPLORE else UNKNOWN
                summary.good -> GOOD
                else -> STALLING
            }
        }
        fun good(candidate: Candidate<T>) = byPair[candidate.pair]?.takeIf { group(candidate) == GOOD }
        return candidates.sortedWith(
            compareBy<Candidate<T>>({ if (it.pair.server == preferred) 0 else 1 }, { group(it) })
                .thenByDescending { good(it)?.height ?: 0 }
                .thenBy { if (group(it) <= UNKNOWN && it.pair.server == remembered) 0 else 1 }
                .thenByDescending { good(it)?.kbps ?: 0L }
        )
    }

    /**
     * Cuál usar sin preguntar; null = enseñar la lista. El [preferred] si está; si alguna va bien, el primero de [order]; si ninguna,
     * el [remembered] salvo que tenga cortes o esté fallando (sin datos, es lo que se hacía antes de medir).
     */
    fun <T> pick(candidates: List<Candidate<T>>, summaries: List<Summary>, preferred: String?, remembered: String?): Candidate<T>? {
        val ordered = order(candidates, summaries, preferred, remembered)
        ordered.firstOrNull { it.pair.server == preferred }?.let { return it }
        val byPair = summaries.associateBy { it.pair }
        if (ordered.any { !it.failing && byPair[it.pair]?.good == true }) return ordered.first()
        return ordered.firstOrNull { it.pair.server == remembered && !it.failing && byPair[it.pair] == null }
    }
}
