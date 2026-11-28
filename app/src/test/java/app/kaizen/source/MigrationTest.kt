package app.kaizen.source

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/** El paso de las reglas antiguas (ids de serie de un equipo) a decisiones sobre fichas: función pura, sin escribir nada. */
class MigrationTest {
    private val now = 1_800_000_000_000L

    private fun fid(f: String, s: String) = FichaId.of(f, s)

    // Series antiguas: 1 = (a,x1),(b,x1) · 2 = (a,y) · 3 = (c,z) · 4 = (c,w) · 5 = (a,p),(b,q) · 9 sin fichas
    private val bySeries = mapOf(
        1L to listOf("a" to "x1", "b" to "x1"),
        2L to listOf("a" to "y"),
        3L to listOf("c" to "z"),
        4L to listOf("c" to "w"),
        5L to listOf("a" to "p", "b" to "q")
    )

    private val titles = """{"version":2,
        "covers":{"1":"https://x/uno.jpg","9":"https://x/muerta.jpg","viejo-slug":"https://x/v.jpg"},
        "merges":[["1","2"],["2","1"],["1","2"]],
        "splits":[["3","4"],["1","9"],["2","3"]]}"""

    private fun legacy(text: String = titles) = LegacyState(text, bySeries, favorites = 303, records = 6765)

    // Las dos fichas de la serie 1 comparten anime de AniList (respaldo); las de la serie 5 no.
    private val backed: (String, String) -> Long? = { _, s -> if (s == "x1") 77L else null }

    private fun plan(text: String = titles) = Migration.plan(legacy(text), backed, now)

    @Test
    fun `las uniones se cuentan sin repetidos y unen la parte dominante de cada serie`() {
        val p = plan()
        val unir = p.decisions.active().filter { it.kind == Decision.Kind.UNIR }
        // Serie 1 (sus dos fichas ya forman un grupo por AniList) y serie 2: una union entre sus fichas menores.
        assertEquals(1, unir.size)
        assertEquals(setOf(minOf(fid("a", "x1"), fid("b", "x1")), fid("a", "y")), setOf(unir.single().a, unir.single().b))
        assertEquals(1, p.counts.mergeGroups)
        assertEquals(3, p.counts.mergeGroupsRaw)
    }

    @Test
    fun `una union del usuario no trae las fichas que solo la memoria tenia dentro de la serie`() {
        // La serie 6 junta por memoria dos animes distintos (enlaces 1 y 2); el usuario la unio con la 7. Solo entra su parte dominante (3 fichas del anime 1).
        val series = bySeries + (6L to listOf("a" to "g1", "b" to "g2", "c" to "g3", "a" to "r1")) + (7L to listOf("a" to "otra"))
        val links: (String, String) -> Long? = { _, s -> if (s.startsWith("g")) 1L else if (s == "r1") 2L else if (s == "x1") 77L else null }
        val text = """{"version":2,"merges":[["6","7"]]}"""
        val p = Migration.plan(LegacyState(text, series, 0, 0), links, now)
        val unir = p.decisions.active().filter { it.kind == Decision.Kind.UNIR }.single()
        assertEquals(setOf(minOf(fid("a", "g1"), fid("b", "g2"), fid("c", "g3")), fid("a", "otra")), setOf(unir.a, unir.b))
        assertEquals(p.newSeriesIdOf["a" to "g1"], p.newSeriesIdOf["a" to "otra"])
        assertTrue(p.newSeriesIdOf["a" to "r1"] != p.newSeriesIdOf["a" to "g1"]) // Rockman no se cuela
        assertTrue(6L in p.dropped.map { it.oldSeriesId })
    }

    @Test
    fun `cada separacion de ids pasa a todas las fichas de los dos lados y se extiende al grupo unido`() {
        val p = plan()
        val separar = p.decisions.active().filter { it.kind == Decision.Kind.SEPARAR }
        // 3|4: 1 par · 2|3: el grupo {1,2} (3 fichas) con la 3 → 3 pares.
        assertEquals(4, separar.size)
        val pairs = separar.map { it.a to it.b }.toSet()
        assertTrue((minOf(fid("c", "z"), fid("c", "w")) to maxOf(fid("c", "z"), fid("c", "w"))) in pairs)
        assertEquals(3, p.counts.splitsLegacy)
    }

    @Test
    fun `la portada pasa a la ficha menor de su serie`() {
        val p = plan()
        val covers = p.decisions.active().filter { it.kind == Decision.Kind.PORTADA }
        assertEquals(1, covers.size)
        assertEquals(minOf(fid("a", "x1"), fid("b", "x1")), covers.single().a)
        assertEquals("https://x/uno.jpg", covers.single().value)
    }

    @Test
    fun `las reglas sin ficha viva van aparte y no se aplican`() {
        val p = plan()
        assertEquals(3, p.orphanRules.size) // separacion 1|9, portada 9 y portada «viejo-slug»
        assertTrue(p.orphanRules.any { it.contains("9") })
        assertTrue(p.orphanRules.any { it.contains("viejo-slug") })
        assertEquals(2, p.counts.orphanKeys) // 9 y viejo-slug
    }

    @Test
    fun `los ids nuevos son el menor id de ficha de cada grupo y lo que no se une aparece como union que desaparece`() {
        val p = plan()
        val grupo1 = listOf(fid("a", "x1"), fid("b", "x1"), fid("a", "y")).min()
        for (f in listOf("a" to "x1", "b" to "x1", "a" to "y")) assertEquals(grupo1, p.newSeriesIdOf[f])
        assertEquals(fid("c", "z"), p.newSeriesIdOf["c" to "z"])
        assertTrue(p.newSeriesIdOf.values.all { it > 0 })
        assertEquals(bySeries.values.sumOf { it.size }, p.newSeriesIdOf.size)
        // La serie 5 solo estaba unida por memoria (sin enlace ni regla): desaparece y se informa.
        assertEquals(listOf(5L), p.dropped.map { it.oldSeriesId })
        assertEquals(setOf(listOf("a" to "p"), listOf("b" to "q")), p.dropped.single().groups.toSet())
    }

    @Test
    fun `un enlace de AniList mantiene la serie unida y no se informa`() {
        val p = Migration.plan(legacy(), { f, s -> if (s == "p" || s == "q" || s == "x1") 77L else null }, now)
        assertTrue(p.dropped.isEmpty())
        assertEquals(p.newSeriesIdOf["a" to "p"], p.newSeriesIdOf["b" to "q"])
    }

    @Test
    fun `es pura y repetible, y los favoritos y vistos pasan intactos`() {
        assertEquals(plan().decisions, plan().decisions)
        assertEquals(plan().newSeriesIdOf, plan().newSeriesIdOf)
        assertEquals(303, plan().counts.favorites)
        assertEquals(6765, plan().counts.records)
    }

    @Test
    fun `un titles vacio, ilegible o de la version 1 no da decisiones`() {
        for (text in listOf("", "no es json", """{"version":1,"merges":[["a-b","c-d"]]}""", "{}")) {
            val p = plan(text)
            assertTrue("«$text»", p.decisions.active().isEmpty())
        }
    }

    @Test
    fun `una separacion dentro de un grupo unido no se escribe`() {
        val p = plan("""{"version":2,"merges":[["1","2"]],"splits":[["1","2"]]}""")
        assertTrue(p.decisions.active().none { it.kind == Decision.Kind.SEPARAR })
    }

    // ---- datos reales -------------------------------------------------------------------------------------------------------------

    @Test
    fun `caso real de la copia del 28-nov`() {
        val dirName = System.getProperty("repro.dir") ?: System.getenv("REPRO_DIR")
        assumeTrue(dirName != null)
        val dir = File(dirName!!)
        val backup = dir.listFiles { f -> f.name.startsWith("kaizen-backup-") && f.name.endsWith(".json") }?.maxByOrNull { it.name }
        assumeTrue(backup != null && File(dir, "catalog-snapshot.json.gz").isFile && File(dir, "anilist-links.json.gz").isFile)
        fun gz(f: File) = GZIPInputStream(f.inputStream()).bufferedReader().readText()
        val copy = JsonParser.parseString(backup!!.readText()).asJsonObject
        val snap = JsonParser.parseString(gz(File(dir, "catalog-snapshot.json.gz"))).asJsonObject
        val bySeriesReal = snap["map"].asJsonArray.map { it.asJsonObject }.groupBy({ it["seriesId"].asLong }, { it["sourceId"].asString to it["slug"].asString })
        val years = snap["links"].asJsonArray.map { it.asJsonObject }.associate { (it["sourceId"].asString to it["slug"].asString) to it["year"]?.takeIf { y -> !y.isJsonNull }?.asInt }
        val linked = JsonParser.parseString(gz(File(dir, "anilist-links.json.gz"))).asJsonObject["links"].asJsonArray.map { it.asJsonObject }
            .filter { it["estado"]?.asString == "aplicado" && it["anilistId"] != null }.associate { (it["fuente"].asString to it["slug"].asString) to it["anilistId"].asLong }
        val state = LegacyState(copy["titles"].asString, bySeriesReal, copy["favorites"].asJsonArray.size(), copy["records"].asJsonArray.size())
        val start = System.nanoTime()
        val p = Migration.plan(state, { f, s -> linked[f to s] }, now) { f, s -> years[f to s] }
        val seconds = (System.nanoTime() - start) / 1e9
        val c = p.counts
        println("MIGRACION $c huerfanas=${p.orphanRules.size} descartadas=${p.dropped.size} segundos=$seconds")
        fun ids(g: List<Pair<String, String>>) = g.mapNotNull { linked[it] }.toSet()
        val sharing = p.dropped.filter { d -> d.groups.indices.any { i -> (i + 1 until d.groups.size).any { j -> (ids(d.groups[i]) intersect ids(d.groups[j])).isNotEmpty() } } }
        val unlinkedOnly = p.dropped.filter { d -> d.groups.any { ids(it).isEmpty() } && d !in sharing }
        println("DROPPED categorias: comparten AniList=${sharing.size} sin enlace en alguna pieza=${unlinkedOnly.size} otros=${p.dropped.size - sharing.size - unlinkedOnly.size}")
        println("DROPPED tamanios " + p.dropped.groupingBy { it.groups.sumOf { g -> g.size } }.eachCount().toSortedMap())
        assertEquals(303, c.favorites)
        assertEquals(6765, c.records)
        assertEquals(323, c.splitsLegacy)
        assertEquals(14, c.mergeGroupsRaw)
        assertEquals(14, c.mergeGroups)
        assertEquals(31, c.coversLegacy)
        assertEquals(107, c.orphanKeys)
        assertEquals(28_280, p.newSeriesIdOf.size)
        assertTrue(p.newSeriesIdOf.values.all { it > 0 })
        // Toda separacion que se aplica se cumple en los grupos nuevos.
        val seriesOfId = p.newSeriesIdOf.entries.associate { fid(it.key.first, it.key.second) to it.value }
        for (d in p.decisions.active().filter { it.kind == Decision.Kind.SEPARAR }) {
            val fa = seriesOfId[d.a]
            val fb = seriesOfId[d.b]
            assertNotNull(fa)
            assertTrue("separacion rota", fa != fb)
        }
        assertEquals(p.decisions, Migration.plan(state, { f, s -> linked[f to s] }, now) { f, s -> years[f to s] }.decisions)
    }
}
