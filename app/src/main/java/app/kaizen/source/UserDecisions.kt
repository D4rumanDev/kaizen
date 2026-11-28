package app.kaizen.source

/**
 * Los gestos del usuario sobre las series (unir, separar, portada, rehacer uniones) escritos como decisiones sobre fichas ([RuleStore]).
 * Cada gesto es una sola escritura atómica con una marca que no es anterior a ninguna decisión ya vista, así que un fichero antiguo de
 * otro equipo nunca puede deshacerlo. Devuelven si quedó guardado (false: no se pudo leer o escribir `rules.json`, y nada cambia).
 *
 * [seriesOf] da las fichas de la serie que tiene hoy una ficha (ella incluida); las decisiones se escriben sobre todas sus fichas, no
 * sobre un id de serie, porque lo que viaja entre equipos son fichas.
 */
class UserDecisions(private val store: RuleStore, private val by: String, private val seriesOf: (Pair<String, String>) -> List<Pair<String, String>>) {
    private fun id(f: Pair<String, String>) = FichaId.of(f.first, f.second)

    private fun fichas(f: Pair<String, String>) = (seriesOf(f) + f).distinct()

    private fun smallest(fichas: Collection<Pair<String, String>>) = fichas.minBy(::id)

    private fun pair(a: Long, b: Long) = minOf(a, b) to maxOf(a, b)

    /** Las parejas de fichas con una decisión vigente de [kind]. */
    private fun activePairs(rules: RuleSet, kind: Decision.Kind): Set<Pair<Long, Long>> =
        rules.active().filter { it.kind == kind }.mapNotNullTo(HashSet()) { d -> d.b?.let { pair(d.a, it) } }

    private fun decide(kind: Decision.Kind, a: Long, b: Long?, at: Long, state: Decision.State = Decision.State.SET, value: String? = null) =
        Decision(kind, a, b, value, at, by, state)

    /** Une la serie de [a] con la de [b]: *unir* entre sus fichas menores y *quitar separar* en los pares entre las dos series que estaban separados. */
    fun merge(a: Pair<String, String>, b: Pair<String, String>): Boolean = store.update { rules ->
        val fa = fichas(a)
        val fb = fichas(b)
        if (fa.toSet() == fb.toSet()) return@update rules
        val at = store.stampOf(rules)
        val separated = activePairs(rules, Decision.Kind.SEPARAR)
        val out = ArrayList<Decision>()
        for (x in fa) for (y in fb) if (pair(id(x), id(y)) in separated) out += decide(Decision.Kind.SEPARAR, id(x), id(y), at, Decision.State.CLEARED)
        out += decide(Decision.Kind.UNIR, id(smallest(fa)), id(smallest(fb)), at)
        rules.withAll(out)
    }

    /** Separa la ficha [x] de la serie de [from]: *separar* con cada ficha de esa serie y *quitar unir* en los pares que el usuario había unido. */
    fun separate(x: Pair<String, String>, from: Pair<String, String>): Boolean = store.update { rules ->
        val at = store.stampOf(rules)
        rules.withAll(separateFrom(activePairs(rules, Decision.Kind.UNIR), x, fichas(from), at))
    }

    /**
     * Separa varias fichas de una serie ([fichas], la primera es la que se queda): cada una de las demás se separa de la serie de la primera y
     * ningún par de ellas se vuelve a juntar solo. Menos de dos fichas: no hace nada.
     */
    fun separateAll(fichas: List<Pair<String, String>>): Boolean {
        val list = fichas.distinct()
        if (list.size < 2) return true
        return store.update { rules ->
            val at = store.stampOf(rules)
            val joined = activePairs(rules, Decision.Kind.UNIR)
            val rest = list.drop(1)
            val fromFirst = fichas(list.first())
            val out = ArrayList<Decision>()
            for (o in rest) out += separateFrom(joined, o, fromFirst, at)
            for (i in rest.indices) for (j in i + 1 until rest.size) out += separateFrom(joined, rest[i], listOf(rest[j]), at)
            if (overflows(rules, out)) rules else rules.withAll(out)
        }
    }

    /**
     * `SPLIT` por ADB: cada grupo de [groups] queda separado de todos los demás (*separar* entre las fichas de cada par de grupos, *quitar unir*
     * donde el usuario las había unido). Devuelve cuántos grupos (sin vacíos ni fichas repetidas) separó; 0 si hay menos de dos o no se pudo guardar.
     */
    fun splitGroups(groups: List<List<Pair<String, String>>>): Int {
        val parts = groups.map { it.distinct() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return 0
        var refused = false
        val saved = store.update { rules ->
            val at = store.stampOf(rules)
            val joined = activePairs(rules, Decision.Kind.UNIR)
            val out = ArrayList<Decision>()
            for (i in parts.indices) for (j in i + 1 until parts.size) for (x in parts[i]) out += separateFrom(joined, x, parts[j], at)
            if (overflows(rules, out)) { refused = true; rules } else rules.withAll(out)
        }
        return if (saved && !refused) parts.size else 0
    }

    /** La portada de la serie de [f]: se guarda en su ficha menor; null la quita. Una URL que no sea https o sea larga no se acepta (false). */
    fun cover(f: Pair<String, String>, url: String?): Boolean {
        val clean = url?.trim()
        if (clean != null && (!clean.startsWith("https://") || clean.length > RuleStore.MAX_VALUE)) return false
        return store.update { rules ->
            val members = fichas(f)
            val head = id(smallest(members))
            val at = store.stampOf(rules)
            // Una portada que otra ficha de la serie hubiera recibido cuando la serie era otra deja de valer.
            val stale = rules.active().filter { it.kind == Decision.Kind.PORTADA && it.a != head && members.any { m -> id(m) == it.a } }
            val out = stale.map { decide(Decision.Kind.PORTADA, it.a, null, at, Decision.State.CLEARED) } +
                if (clean == null) decide(Decision.Kind.PORTADA, head, null, at, Decision.State.CLEARED)
                else decide(Decision.Kind.PORTADA, head, null, at, value = clean)
            rules.withAll(out)
        }
    }

    /** Rehace las uniones desde cero: lápida de todas las del usuario; las separaciones y las portadas se conservan. */
    fun resetJoins(): Boolean = store.update { rules ->
        val joins = rules.active().filter { it.kind == Decision.Kind.UNIR }
        if (joins.isEmpty()) return@update rules
        val at = store.stampOf(rules)
        rules.withAll(joins.map { decide(Decision.Kind.UNIR, it.a, it.b, at, Decision.State.CLEARED) })
    }

    /**
     * ¿Pasaría el conjunto del tope de decisiones que otro equipo acepta en un fichero ([RuleStore.MAX_DECISIONS])? Separar dos grupos grandes escribe un par por ficha:
     * si no cabe, el gesto no se guarda (el fichero que subiríamos lo rechazarían entero y las decisiones dejarían de sincronizar sin avisar).
     */
    private fun overflows(rules: RuleSet, out: List<Decision>) = rules.size + out.size > RuleStore.MAX_DECISIONS

    /** *Separar* [x] de cada ficha de [others] (menos él) y *quitar unir* en los pares de [joined] (los que el usuario tenía unidos). */
    private fun separateFrom(joined: Set<Pair<Long, Long>>, x: Pair<String, String>, others: List<Pair<String, String>>, at: Long): List<Decision> {
        val out = ArrayList<Decision>()
        for (s in others) {
            if (s == x) continue
            out += decide(Decision.Kind.SEPARAR, id(x), id(s), at)
            if (pair(id(x), id(s)) in joined) out += decide(Decision.Kind.UNIR, id(x), id(s), at, Decision.State.CLEARED)
        }
        return out
    }
}
