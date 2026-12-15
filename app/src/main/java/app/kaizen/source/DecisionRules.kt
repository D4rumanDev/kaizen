package app.kaizen.source

/** Lo que el usuario decidió sobre un anime concreto de una ficha: «sí» (es ese), «no» (no es ese) o «deshecho» (lo decidió y lo retiró). */
internal enum class Veredicto { SI, NO, DESHECHO }

/**
 * Una decisión del usuario sobre la ficha ([fuente], [slug]) y el anime [anilistId].
 *
 * [fecha] es la del momento en que se tomó y no se cambia al reenviarla. [fiable] es verdadero solo si la grabó una versión que ya guarda la fecha de decisión
 * (las anteriores guardaban la de recepción). [vista] es la hora en que este equipo la vio por primera vez: no viaja y se fija una sola vez. Una [fecha] futura no gana
 * para siempre a lo posterior: cuenta como mucho como [vista] ([efectiva]).
 */
internal data class DecisionRecord(
    val fuente: String,
    val slug: String,
    val anilistId: Long,
    val veredicto: Veredicto,
    val fecha: Long,
    val fiable: Boolean,
    val vista: Long
) {
    val efectiva: Long get() = minOf(fecha, vista)
}

/** Un anime con un «sí» y un «no» contrarios y ninguno de fecha fiable: no se puede decidir cuál vale. */
internal data class Contested(val anilistId: Long)

/**
 * Lo que vale hoy en una ficha: el anime con «sí» vigente ([link]), los animes rechazados ([rejected]) y los pares contrarios sin fecha fiable ([undecided]), que
 * vuelven a ser duda.
 */
internal data class Effective(val link: Long?, val rejected: Set<Long>, val undecided: List<Contested>)

/** Reglas puras de convergencia entre decisiones: sin reloj, sin base de datos y sin red. */
internal object DecisionRules {
    /**
     * Quién gana entre dos decisiones sobre el mismo anime: la de fecha fiable sobre la que no lo es, luego la más reciente ([DecisionRecord.efectiva]) y, a igualdad,
     * «deshecho» sobre «no» y «no» sobre «sí» (quitar y rechazar mandan sobre aceptar).
     */
    private val ORDER = compareBy<DecisionRecord>({ it.fiable }, { it.efectiva }, { it.veredicto.rank })

    private val Veredicto.rank get() = when (this) { Veredicto.SI -> 0; Veredicto.NO -> 1; Veredicto.DESHECHO -> 2 }

    /** La decisión vigente de una ficha, a partir de todas las decisiones guardadas sobre ella (las propias y las recibidas). No depende del orden de [records]. */
    fun effective(records: List<DecisionRecord>): Effective {
        val undecided = ArrayList<Contested>()
        val winners = ArrayList<DecisionRecord>()
        for ((anime, ofAnime) in records.groupBy { it.anilistId }) {
            val top = ofAnime.maxWith(ORDER)
            val si = ofAnime.filter { it.veredicto == Veredicto.SI }.maxWithOrNull(ORDER)
            val no = ofAnime.filter { it.veredicto == Veredicto.NO }.maxWithOrNull(ORDER)
            // Un «sí» y un «no» contrarios, ninguno con fecha fiable y sin un «deshecho» posterior: no hay forma de saber cuál vale, la ficha vuelve a ser duda.
            if (top.veredicto != Veredicto.DESHECHO && si != null && no != null && !si.fiable && !no.fiable) undecided += Contested(anime) else winners += top
        }
        val link = winners.filter { it.veredicto == Veredicto.SI }.maxWithOrNull(ORDER.thenByDescending { it.anilistId })?.anilistId
        val rejected = winners.filter { it.veredicto == Veredicto.NO }.mapTo(HashSet()) { it.anilistId }
        return Effective(link, rejected, undecided.sortedBy { it.anilistId })
    }
}
