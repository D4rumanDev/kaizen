package app.kaizen.source

import org.json.JSONArray
import org.json.JSONObject

/**
 * Lo que hace falta del equipo para pasar al formato nuevo: el `titles.json` antiguo (reglas por id de serie de ese equipo), las fichas
 * de cada serie antigua y cuántos favoritos y vistos hay (solo para el informe: esas filas ya van por ficha y no se reescriben aquí).
 */
class LegacyState(val titles: String, val fichasBySeries: Map<Long, List<Pair<String, String>>>, val favorites: Int, val records: Int)

/** Una serie antigua de varias fichas que con las reglas y enlaces actuales ya no se junta: [groups] son sus fichas repartidas en las series nuevas. */
data class DroppedUnion(val oldSeriesId: Long, val groups: List<List<Pair<String, String>>>)

data class MigrationCounts(
    val favorites: Int,
    val records: Int,
    val splitsLegacy: Int,
    val separarDecisions: Int,
    val mergeGroupsRaw: Int,
    val mergeGroups: Int,
    val unirDecisions: Int,
    val coversLegacy: Int,
    val portadaDecisions: Int,
    val orphanKeys: Int,
    val seriesBefore: Int,
    val seriesAfter: Int
)

/** El resultado de [Migration.plan]: nada se ha escrito todavía. */
class MigrationPlan(
    val decisions: RuleSet,
    /** Ficha → id de su serie nueva (el menor id de ficha de su grupo). */
    val newSeriesIdOf: Map<Pair<String, String>, Long>,
    val dropped: List<DroppedUnion>,
    /** Reglas que no se aplican porque ninguna ficha viva las respalda, una por línea legible. */
    val orphanRules: List<String>,
    val counts: MigrationCounts
)

/**
 * De las reglas antiguas (ids de serie locales) a decisiones sobre fichas, y de los ids antiguos a los nuevos. Función pura: no lee ni
 * escribe nada; quien la use hace la escritura aparte, en una sola transacción (ver el plan, T015).
 *  - cada separación de ids pasa a *separar* todas las fichas de un lado con todas las del otro (extendida al grupo unido de cada lado,
 *    como hacía `isSplit`); si las dos series estaban unidas, no se escribe;
 *  - cada grupo de unión (sin repetidos, fundidos los que comparten una serie) pasa a *unir* encadenado por la ficha menor entre las partes
 *    dominantes de sus series (la que ya forman sus fichas sin memoria): la unión del usuario no trae consigo lo que solo la memoria mezcló;
 *  - cada portada pasa a *portada* de la ficha menor de su serie;
 *  - las reglas sin ninguna ficha viva (series que ya no existen, claves del formato 1) van a [MigrationPlan.orphanRules] y no se aplican.
 */
object Migration {
    const val BY = "migracion"
    private val KEY = Regex("[a-z0-9][a-z0-9-]{0,119}")
    private const val MAX_URL = 500

    fun plan(
        legacy: LegacyState,
        links: (fuente: String, slug: String) -> Long?,
        now: Long,
        yearOf: (fuente: String, slug: String) -> Int? = { _, _ -> null }
    ): MigrationPlan {
        val rules = parseLegacy(legacy.titles)
        val alive = legacy.fichasBySeries.filterValues { it.isNotEmpty() }
        fun fichasOf(key: String): List<Pair<String, String>> = key.toLongOrNull()?.let { alive[it] }.orEmpty()
        fun smallest(fichas: Collection<Pair<String, String>>) = fichas.minBy { FichaId.of(it.first, it.second) }

        // Grupos de unión: los que comparten una clave se funden (como `TitleRules.representative`).
        val parent = HashMap<String, String>()
        // Iterativo: una cadena larga de uniones en un fichero antiguo no desborda la pila.
        fun find(k: String): String {
            var root = k
            while (true) root = parent[root]?.takeIf { it != root } ?: break
            var node = k
            while (node != root) { val next = parent.getValue(node); parent[node] = root; node = next }
            return root
        }
        for (m in rules.merges) for (k in m.drop(1)) parent[find(k)] = find(m.first())
        val components = rules.merges.flatten().distinct().groupBy(::find)
        fun groupOf(key: String): List<String> = components[find(key)] ?: listOf(key)
        fun groupFichas(key: String) = groupOf(key).flatMap(::fichasOf).distinct()

        val orphans = ArrayList<String>()
        var result = RuleSet.EMPTY
        // Las decisiones se acumulan y se funden de una vez (de una en una el conjunto se copiaría cada vez).
        val buffer = ArrayList<Decision>()
        fun add(kind: Decision.Kind, a: Pair<String, String>, b: Pair<String, String>?, value: String? = null) {
            buffer += Decision(kind, FichaId.of(a.first, a.second), b?.let { FichaId.of(it.first, it.second) }, value, now, BY, Decision.State.SET)
        }
        fun flush() { result = result.withAll(buffer); buffer.clear() }

        for ((x, y) in rules.splits) {
            val fx = groupFichas(x)
            val fy = groupFichas(y)
            when {
                fx.isEmpty() || fy.isEmpty() -> orphans += "separacion:$x|$y"
                find(x) == find(y) -> Unit // estaban unidas: la unión es más reciente que la separación
                else -> for (a in fx) for (b in fy) add(Decision.Kind.SEPARAR, a, b)
            }
        }

        for ((key, url) in rules.covers) {
            val own = fichasOf(key).ifEmpty { groupFichas(key) }
            if (own.isEmpty()) orphans += "portada:$key" else add(Decision.Kind.PORTADA, smallest(own), null, url)
        }

        // Las uniones del usuario van entre series, pero la memoria del libro antiguo pudo haber mezclado en una serie fichas de animes distintos. Unir
        // «todas las fichas de cada serie» reintroduciría esa mezcla: cada serie se representa por la parte que ya forma con sus propias fichas
        // (agrupado con las separaciones y sin uniones) y que tiene más de ellas; lo que quede fuera se informa en [MigrationPlan.dropped].
        flush()
        val all = alive.values.flatten().distinct().map { FichaInput(it.first, it.second, yearOf(it.first, it.second)) }
        val base = Partition.of(all, links, result)
        val baseGroup = HashMap<Pair<String, String>, Int>(all.size * 2).also { map -> base.forEachIndexed { i, g -> g.forEach { map[it.fuente to it.slug] = i } } }
        fun dominant(fichas: List<Pair<String, String>>): Pair<String, String> {
            val counts = fichas.groupingBy { baseGroup.getValue(it) }.eachCount()
            val best = counts.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { base[it.key].first().let { f -> FichaId.of(f.fuente, f.slug) } }).first().key
            return base[best].first().let { it.fuente to it.slug }
        }
        for (members in components.values) {
            val reps = members.filter { fichasOf(it).isNotEmpty() }.map { dominant(fichasOf(it)) }.distinct()
            if (members.count { fichasOf(it).isNotEmpty() } < 2) {
                orphans += "union:" + members.sorted().joinToString(",")
                continue
            }
            if (reps.size < 2) continue // las series del grupo ya forman una sola sin la regla
            val head = smallest(reps)
            for (other in reps) if (other != head) add(Decision.Kind.UNIR, head, other)
        }

        // Las series nuevas: el agrupado puro sobre las fichas de siempre, con las decisiones recién traducidas.
        flush()
        val groups = Partition.of(all, links, result)
        val newId = HashMap<Pair<String, String>, Long>(all.size * 2)
        val groupOf = HashMap<Pair<String, String>, Int>(all.size * 2)
        groups.forEachIndexed { index, group ->
            val id = FichaId.of(group.first().fuente, group.first().slug)
            for (f in group) {
                newId[f.fuente to f.slug] = id
                groupOf[f.fuente to f.slug] = index
            }
        }

        val dropped = alive.entries.sortedBy { it.key }.mapNotNull { (id, fichas) ->
            val byGroup = fichas.distinct().groupBy { groupOf.getValue(it) }
            if (byGroup.size < 2) null
            else DroppedUnion(id, byGroup.entries.sortedBy { it.key }.map { (_, members) -> members.sortedBy { FichaId.of(it.first, it.second) } })
        }

        val active = result.active()
        val deadKeys = rules.allKeys().count { fichasOf(it).isEmpty() }
        val counts = MigrationCounts(
            favorites = legacy.favorites,
            records = legacy.records,
            splitsLegacy = rules.splits.size,
            separarDecisions = active.count { it.kind == Decision.Kind.SEPARAR },
            mergeGroupsRaw = rules.merges.size,
            mergeGroups = components.values.count { m -> m.count { fichasOf(it).isNotEmpty() } >= 2 },
            unirDecisions = active.count { it.kind == Decision.Kind.UNIR },
            coversLegacy = rules.covers.size,
            portadaDecisions = active.count { it.kind == Decision.Kind.PORTADA },
            orphanKeys = deadKeys,
            seriesBefore = alive.size,
            seriesAfter = groups.size
        )
        return MigrationPlan(result, newId, dropped, orphans.distinct(), counts)
    }

    private class Legacy(val covers: Map<String, String>, val merges: List<List<String>>, val splits: List<Pair<String, String>>) {
        fun allKeys(): Set<String> = covers.keys + merges.flatten() + splits.flatMap { listOf(it.first, it.second) }
    }

    /** El `titles.json` de la versión 2 (claves = ids de serie); cualquier otra cosa no da reglas. Mismas comprobaciones que `TitleRules.parse`. */
    private fun parseLegacy(text: String): Legacy {
        val none = Legacy(emptyMap(), emptyList(), emptyList())
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return none
        if (json.optInt("version") != 2) return none
        fun lists(array: JSONArray?): List<List<String>> = buildList {
            array ?: return@buildList
            for (i in 0 until array.length()) {
                val inner = array.optJSONArray(i) ?: continue
                val keys = List(inner.length()) { inner.optString(it) }.filter { KEY.matches(it) }.distinct()
                if (keys.size >= 2) add(keys)
            }
        }
        val covers = buildMap {
            val obj = json.optJSONObject("covers") ?: return@buildMap
            for (key in obj.keys()) {
                val url = obj.optString(key).trim()
                if (KEY.matches(key) && url.startsWith("https://") && url.length <= MAX_URL) put(key, url)
            }
        }
        return Legacy(covers, lists(json.optJSONArray("merges")), lists(json.optJSONArray("splits")).map { it[0] to it[1] })
    }
}
