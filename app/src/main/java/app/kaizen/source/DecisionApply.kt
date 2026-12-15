package app.kaizen.source

/**
 * Aplica a los enlaces con AniList lo que dicen las decisiones del usuario (las propias y las recibidas de otros equipos), ficha a ficha, según
 * [DecisionRules.effective]. Solo toca los enlaces cuando el interruptor local `decisionsApply` está encendido; apagado, [run] calcula y cuenta lo previsto sin escribir.
 *
 * - «Sí» vigente a X: la ficha queda enlazada con X como decisión del usuario (aunque hubiera un enlace automático a X o a otro anime).
 * - «No» vigente a X sobre una ficha enlazada con X: se quita el enlace y la ficha queda «rechazado» (sin anime); si el emparejado propone otro, saldrá como duda.
 * - «Deshecho» de un «sí» del usuario a X: la ficha vuelve a ser duda de X. Un enlace automático no se toca: nadie lo decidió.
 * - Par «sí»/«no» contrarios sin fecha fiable (ver [Effective.undecided]): se quita el enlace y vuelve a ser duda; no se pisa ninguna decisión.
 * - Una ficha que este equipo aún no tiene no se toca: la decisión queda guardada y se aplica cuando llegue (cada pasada recalcula).
 */
internal object DecisionApply {
    /** Un cambio previsto: lo que había ([before], para saltarlo si cambió desde el plan) y lo que queda ([after]). */
    data class Change(val before: AnimeFuente?, val after: AnimeFuente)

    /** Lo que se cambiaría, sin haber escrito nada. */
    data class Plan(val changes: List<Change>) {
        /** Si algún enlace se aplica o se quita, las series de distintas fuentes se unen o se separan y hay que reagrupar el catálogo. */
        val regroups: Boolean get() = changes.any { it.before?.estado == AnimeFuente.APLICADO || it.after.estado == AnimeFuente.APLICADO }
    }

    data class Result(val planned: Int, val applied: Int, val skipped: Int, val regroup: Boolean)

    /** Calcula los cambios que pide cada ficha con decisiones; no escribe. [at] es la fecha que llevan las filas que se escriben. */
    fun plan(decisions: DecisionStore, links: AnimeFuenteDao, exists: (String, String) -> Boolean, at: Long): Plan {
        val changes = decisions.all().groupBy { it.fuente to it.slug }.mapNotNull { (key, records) ->
            val (fuente, slug) = key
            if (!exists(fuente, slug)) return@mapNotNull null
            val current = links.get(fuente, slug)
            wanted(fuente, slug, records, current, at)?.let { Change(current, it) }
        }
        return Plan(changes)
    }

    /** Aplica el plan: dentro de una transacción relee cada fila y salta la que cambió desde que se planeó. */
    fun execute(plan: Plan, links: AnimeFuenteDao, inTransaction: (() -> Unit) -> Unit): Result {
        var applied = 0
        var skipped = 0
        inTransaction {
            applied = 0; skipped = 0
            plan.changes.forEach { c ->
                if (links.get(c.after.fuente, c.after.slug) != c.before) skipped++ else { links.put(listOf(c.after)); applied++ }
            }
        }
        return Result(plan.changes.size, applied, skipped, applied > 0 && plan.regroups)
    }

    /** Una pasada: planea siempre y escribe solo con [enabled]. */
    fun run(decisions: DecisionStore, links: AnimeFuenteDao, exists: (String, String) -> Boolean, inTransaction: (() -> Unit) -> Unit, enabled: Boolean, at: Long): Result {
        val plan = plan(decisions, links, exists, at)
        return if (enabled) execute(plan, links, inTransaction) else Result(plan.changes.size, 0, 0, false)
    }

    /** Enciende el interruptor, solo con la copia verificada confirmada; sin ella lanza y no cambia nada. */
    fun enable(backupConfirmed: Boolean, set: (Boolean) -> Unit) {
        require(backupConfirmed) { "Falta confirmar la copia verificada: no se enciende la aplicación de decisiones" }
        set(true)
    }

    /** La fila que debería tener la ficha, o null si ya la tiene. */
    private fun wanted(fuente: String, slug: String, records: List<DecisionRecord>, current: AnimeFuente?, at: Long): AnimeFuente? {
        val effective = DecisionRules.effective(records)
        val applied = current?.takeIf { it.estado == AnimeFuente.APLICADO }
        // Lo que el usuario no puede decidir con fechas fiables vuelve a ser duda.
        effective.undecided.firstOrNull { it.anilistId == applied?.anilistId }?.let { return doubt(fuente, slug, it.anilistId, "contrario", at) }
        effective.link?.let { link ->
            val alreadyDecided = applied?.anilistId == link && applied.origen == AnimeFuente.USUARIO
            return if (alreadyDecided) null else AnimeFuente(fuente, slug, link, AnimeFuente.APLICADO, AnimeFuente.USUARIO, "manual", 1.0, at)
        }
        val id = current?.anilistId ?: return null
        if (id in effective.rejected && current.estado != AnimeFuente.SIN_RESULTADO) return AnimeFuente(fuente, slug, null, AnimeFuente.SIN_RESULTADO, AnimeFuente.AUTO, "rechazado", 0.0, at)
        // Un «deshecho» vigente sobre el anime que enlazó el usuario: vuelve a ser duda. Lo automático no se toca.
        if (applied?.origen == AnimeFuente.USUARIO && isUndone(records, id)) return doubt(fuente, slug, id, "deshecho", at)
        return null
    }

    /** Si la última palabra sobre [anilistId] es un «deshecho» (no hay «sí» ni «no» vigente ni par sin decidir). */
    private fun isUndone(records: List<DecisionRecord>, anilistId: Long): Boolean {
        val ofAnime = records.filter { it.anilistId == anilistId }
        if (ofAnime.isEmpty()) return false
        val e = DecisionRules.effective(ofAnime)
        return e.link == null && e.rejected.isEmpty() && e.undecided.isEmpty()
    }

    private fun doubt(fuente: String, slug: String, anilistId: Long, nivel: String, at: Long) =
        AnimeFuente(fuente, slug, anilistId, AnimeFuente.PENDIENTE, AnimeFuente.AUTO, nivel, AnilistMatcher.DUDOSO_FROM, at)
}
