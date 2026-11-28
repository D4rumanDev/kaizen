package app.kaizen.source

/** Una ficha del catálogo tal como la ve el agrupado: de dónde viene, su slug original y su año (si lo sabe). */
data class FichaInput(val fuente: String, val slug: String, val year: Int?)

/**
 * El agrupado en series como función pura de sus entradas: las fichas, el enlace aplicado de AniList de cada una y las decisiones del
 * usuario ([RuleSet]). No lee ningún id de serie anterior ni ningún estado guardado: mismos datos, mismos grupos, en cualquier equipo y
 * en cualquier orden de llegada.
 *
 * Las uniones se aplican como aristas en un orden fijo y cada una solo se cumple si **la unión de sus dos grupos** no contiene ningún par
 * que el usuario separó (se comprueba al fundir, no solo al elegir destino): una separación gana a cualquier unión, venga de donde venga.
 *  1. `unir` del usuario, por marca ascendente;
 *  2. misma fuente y misma base de slug («x» y «x-latino»), si los años de las fichas de esa base caben ([SeriesMatch.yearsFit]);
 *  3. mismo anime de AniList, si en cada fuente los slugs dicen la misma temporada y formato ([JoinRules.shapeOf]) y los años de los dos
 *     grupos caben juntos ([LinkEvidence.compatible]).
 */
object Partition {
    fun of(
        fichas: List<FichaInput>,
        anilistOf: (fuente: String, slug: String) -> Long?,
        rules: RuleSet,
        idOf: (FichaInput) -> Long = { FichaId.of(it.fuente, it.slug) }
    ): List<List<FichaInput>> {
        // Una ficha repetida se queda una vez, y la que se queda no depende del orden de entrada.
        val items = fichas.sortedWith(compareBy<FichaInput>({ it.fuente }, { it.slug }, { it.year == null }, { it.year })).distinctBy { it.fuente to it.slug }
            .map { it to idOf(it) }.sortedBy { it.second }
        val n = items.size
        val ficha = items.map { it.first }
        val indexOf = HashMap<Long, Int>(n * 2).also { map -> items.forEachIndexed { i, (_, id) -> map[id] = i } }
        val shape = Array(n) { JoinRules.shapeOf(ficha[it].slug) }

        val active = rules.active()
        val forbidden = HashMap<Int, MutableSet<Int>>()
        for (d in active) if (d.kind == Decision.Kind.SEPARAR) {
            val a = indexOf[d.a] ?: continue
            val b = indexOf[d.b ?: continue] ?: continue
            if (a == b) continue
            forbidden.getOrPut(a) { HashSet() }.add(b)
            forbidden.getOrPut(b) { HashSet() }.add(a)
        }

        val parent = IntArray(n) { it }
        val members = Array(n) { mutableListOf(it) }
        fun find(i: Int): Int {
            var node = i
            while (parent[node] != node) {
                parent[node] = parent[parent[node]] // mitad del camino
                node = parent[node]
            }
            return node
        }

        /** Funde los grupos de [i] y [j] si no contienen un par separado y [allowed] da el visto bueno a los dos grupos. */
        fun fuse(i: Int, j: Int, allowed: (List<Int>, List<Int>) -> Boolean = { _, _ -> true }) {
            var a = find(i)
            var b = find(j)
            if (a == b) return
            if (members[a].size < members[b].size) a = b.also { b = a }
            // a es el grupo grande, b el pequeño.
            if (members[b].any { m -> forbidden[m]?.any { find(it) == a } == true }) return
            if (!allowed(members[a], members[b])) return
            parent[b] = a
            members[a].addAll(members[b])
            members[b] = mutableListOf()
        }

        // 1. Uniones del usuario.
        for (d in active) if (d.kind == Decision.Kind.UNIR) fuse(indexOf[d.a] ?: continue, indexOf[d.b ?: continue] ?: continue)

        // 2. Misma fuente y misma base de slug.
        val baseKey = Array(n) { ficha[it].fuente to SeriesMatch.slugBase(ficha[it].slug) }
        for ((i, j) in pairsByKey(n) { baseKey[it] }) fuse(i, j) { x, y ->
            val inBase = baseKey[i]
            val xs = x.filter { baseKey[it] == inBase }
            val ys = y.filter { baseKey[it] == inBase }
            xs.all { u -> ys.all { v -> SeriesMatch.yearsFit(ficha[u].year, ficha[v].year) } }
        }

        // 3. Mismo anime de AniList.
        val anilist = arrayOfNulls<Long>(n).also { for (i in 0 until n) it[i] = anilistOf(ficha[i].fuente, ficha[i].slug) }
        for ((i, j) in pairsByKey(n, skipNull = true) { anilist[it] }) fuse(i, j) { x, y ->
            y.all { v -> x.all { u -> ficha[u].fuente != ficha[v].fuente || shape[u] == shape[v] } } &&
                LinkEvidence.compatible(x.map { ficha[it].year } + y.map { ficha[it].year })
        }

        // Los grupos, cada uno en orden de id y la lista por su menor id (los índices ya van por id).
        val result = LinkedHashMap<Int, MutableList<FichaInput>>()
        for (i in 0 until n) result.getOrPut(find(i)) { mutableListOf() }.add(ficha[i])
        return result.values.toList()
    }

    /** Todos los pares (i, j), i < j, que comparten clave, en orden por (i, j). Las claves nulas no emparejan si [skipNull]. */
    private fun <K> pairsByKey(n: Int, skipNull: Boolean = false, key: (Int) -> K): List<Pair<Int, Int>> {
        val buckets = HashMap<K, MutableList<Int>>()
        for (i in 0 until n) {
            val k = key(i)
            if (skipNull && k == null) continue
            buckets.getOrPut(k) { mutableListOf() } += i
        }
        val pairs = ArrayList<Pair<Int, Int>>()
        for (bucket in buckets.values) for (x in 0 until bucket.size) for (y in x + 1 until bucket.size) pairs += bucket[x] to bucket[y]
        return pairs.sortedWith(compareBy({ it.first }, { it.second }))
    }
}
