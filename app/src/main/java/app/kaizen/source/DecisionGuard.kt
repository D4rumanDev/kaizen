package app.kaizen.source

/**
 * Guardia única de las escrituras automáticas de enlaces con AniList: pasa por ella todo lo que `AnimeFuenteStore` guarda con origen
 * automático (emparejado, adopciones, semilla, restauración de copias, enlaces recibidos…), sin que cada escritor tenga que saberlo.
 * Lo que decide el usuario (origen usuario) no pasa por ella.
 *
 * - Un anime que el usuario rechazó para esa ficha no se guarda: la fila queda «sin resultado» automática, nivel «rechazado» (como la que deja un «no»),
 *   para que la ficha no quede sin fila y el emparejado no la vuelva a buscar en cada pasada.
 * - Un enlace aplicado a una ficha con algún «no» vigente, o «por decidir» sin decisión vigente, se degrada a duda: sale en la revisión y no se aplica solo.
 *   Si el anime es el que el usuario ya confirmó para esa ficha, pasa tal cual.
 */
internal class DecisionGuard(private val decisions: DecisionStore) {
    /** Las filas tal como pueden guardarse (una por fila de entrada, en el mismo orden); lee las decisiones una sola vez por ficha. */
    fun filterAll(rows: List<AnimeFuente>): List<AnimeFuente> {
        val seen = HashMap<Pair<String, String>, Verdict>()
        return rows.map { row ->
            if (row.origen != AnimeFuente.AUTO) return@map row
            val v = seen.getOrPut(row.fuente to row.slug) { verdict(row.fuente, row.slug) }
            when {
                row.anilistId != null && row.anilistId in v.rejected -> row.copy(anilistId = null, estado = AnimeFuente.SIN_RESULTADO, nivel = "rechazado", puntuacion = 0.0)
                row.estado == AnimeFuente.APLICADO && row.anilistId != v.link && (v.blocksApply || row.anilistId in v.undecided) -> row.copy(estado = AnimeFuente.PENDIENTE)
                else -> row
            }
        }
    }

    /** Si un enlace automático de la ficha con [anilistId] se degradaría a duda al guardarlo (ver [filterAll]): darlo por resuelto sin preguntar no serviría, volvería a salir. */
    fun degrades(fuente: String, slug: String, anilistId: Long): Boolean {
        val v = verdict(fuente, slug)
        return anilistId in v.rejected || (anilistId != v.link && (v.blocksApply || anilistId in v.undecided))
    }

    /** Los animes que el usuario rechazó para esta ficha (los que [AnilistReview.pending] no vuelve a preguntar). */
    fun rejected(fuente: String, slug: String): Set<Long> = DecisionRules.effective(decisions.forFicha(fuente, slug)).rejected

    /** [undecided]: animes con un «sí» y un «no» contrarios sin fecha fiable; no se aplican solos (si no, [DecisionApply] los volvería a degradar en cada sincronización). */
    private class Verdict(val link: Long?, val rejected: Set<Long>, val blocksApply: Boolean, val undecided: Set<Long>)

    private fun verdict(fuente: String, slug: String): Verdict {
        val e = DecisionRules.effective(decisions.forFicha(fuente, slug))
        // «Por decidir» solo cuenta mientras no haya decisión vigente: al decidir (sí o no) la marca deja de pesar, y si se deshace vuelve sola.
        val blocks = e.rejected.isNotEmpty() || (e.link == null && decisions.needsDecision(fuente, slug))
        return Verdict(e.link, e.rejected, blocks, e.undecided.mapTo(HashSet()) { it.anilistId })
    }
}
