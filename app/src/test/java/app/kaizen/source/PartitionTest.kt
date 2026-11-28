package app.kaizen.source

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import java.util.zip.GZIPInputStream

/** El agrupado como función pura de (fichas, enlaces de AniList, decisiones): sin ids previos, sin orden de llegada, sin memoria. */
class PartitionTest {
    private fun f(fuente: String, slug: String, year: Int? = null) = FichaInput(fuente, slug, year)

    private fun id(x: FichaInput) = FichaId.of(x.fuente, x.slug)

    private fun unir(a: FichaInput, b: FichaInput, at: Long = 1) = Decision(Decision.Kind.UNIR, id(a), id(b), null, at, "x", Decision.State.SET)

    private fun separar(a: FichaInput, b: FichaInput, at: Long = 1) = Decision(Decision.Kind.SEPARAR, id(a), id(b), null, at, "x", Decision.State.SET)

    private fun rules(vararg ds: Decision) = ds.fold(RuleSet.EMPTY) { acc, d -> acc.with(d) }

    private fun names(groups: List<List<FichaInput>>) = groups.map { g -> g.map { "${it.fuente}:${it.slug}" } }.sortedBy { it.first() }

    private fun split(groups: List<List<FichaInput>>, a: FichaInput, b: FichaInput) = groups.none { g -> a in g && b in g }

    private val none: (String, String) -> Long? = { _, _ -> null }

    // ---- las reglas automaticas, con las condiciones de hoy -----------------------------------------------------------------------

    @Test
    fun `x y x-latino de una misma fuente son una serie si los anios caben`() {
        val groups = Partition.of(listOf(f("a", "x", 2010), f("a", "x-latino", 2010), f("a", "y", 2010)), none, RuleSet.EMPTY)
        assertEquals(listOf(listOf("a:x", "a:x-latino").sorted(), listOf("a:y")).sortedBy { it.first() }, names(groups).map { it.sorted() })
    }

    @Test
    fun `x y x-latino con anios incompatibles no se unen`() {
        val groups = Partition.of(listOf(f("a", "x", 2000), f("a", "x-latino", 2020)), none, RuleSet.EMPTY)
        assertEquals(2, groups.size)
    }

    @Test
    fun `el mismo anime de AniList une fichas de fuentes distintas`() {
        val groups = Partition.of(listOf(f("a", "uno", 2010), f("b", "otro", 2010), f("c", "ajeno", 2010)), { _, s -> if (s != "ajeno") 5L else 6L }, RuleSet.EMPTY)
        assertEquals(2, groups.size)
        assertTrue(groups.any { g -> g.map { it.slug }.toSet() == setOf("uno", "otro") })
    }

    @Test
    fun `el mismo anime con anios que no caben no une`() {
        assertEquals(2, Partition.of(listOf(f("a", "uno", 2000), f("b", "otro", 2020)), { _, _ -> 5L }, RuleSet.EMPTY).size)
    }

    @Test
    fun `en una misma fuente solo une si dicen la misma temporada y formato`() {
        val same = Partition.of(listOf(f("a", "air"), f("a", "air-tv")), { _, _ -> 5L }, RuleSet.EMPTY)
        assertEquals(1, same.size)
        val ova = Partition.of(listOf(f("a", "x"), f("a", "x-ova")), { _, _ -> 5L }, RuleSet.EMPTY)
        assertEquals(2, ova.size)
        val season = Partition.of(listOf(f("a", "x"), f("a", "x-2")), { _, _ -> 5L }, RuleSet.EMPTY)
        assertEquals(2, season.size)
    }

    @Test
    fun `sin enlace ni regla las fichas quedan solas aunque se llamen igual en otra fuente`() {
        assertEquals(2, Partition.of(listOf(f("a", "mismo"), f("b", "mismo")), none, RuleSet.EMPTY).size)
    }

    // ---- las decisiones del usuario -----------------------------------------------------------------------------------------------

    @Test
    fun `una union del usuario junta fichas sin enlace`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        assertEquals(1, Partition.of(listOf(a, b), none, rules(unir(a, b))).size)
    }

    @Test
    fun `separar gana a la union del usuario, al enlace de AniList y al sufijo latino`() {
        val a = f("a", "x")
        val b = f("a", "x-latino")
        val c = f("b", "otro")
        val all = listOf(a, b, c)
        val link: (String, String) -> Long? = { _, _ -> 5L }
        assertTrue(split(Partition.of(all, none, rules(separar(a, b))), a, b)) // sufijo latino
        assertTrue(split(Partition.of(all, link, rules(separar(a, c))), a, c)) // AniList
        assertTrue(split(Partition.of(all, none, rules(unir(a, c, at = 1), separar(a, c, at = 2))), a, c)) // union explicita
    }

    @Test
    fun `separar se respeta al fundir grupos aunque la cadena de uniones lo intente`() {
        val a = f("a", "a")
        val b = f("b", "b")
        val c = f("c", "c")
        // a~b y b~c por el usuario; a y c separados: nunca los tres juntos, y el resultado no depende del orden.
        val groups = Partition.of(listOf(a, b, c), none, rules(unir(a, b), unir(b, c), separar(a, c)))
        assertTrue(split(groups, a, c))
        assertEquals(groups, Partition.of(listOf(c, b, a), none, rules(separar(a, c), unir(b, c), unir(a, b))))
    }

    @Test
    fun `las decisiones sobre fichas que no existen aqui no hacen nada`() {
        val a = f("a", "uno")
        val ghost = f("z", "fantasma")
        val groups = Partition.of(listOf(a), none, rules(unir(a, ghost), separar(a, ghost)))
        assertEquals(listOf(listOf(a)), groups)
    }

    @Test
    fun `una decision quitada no cuenta`() {
        val a = f("a", "uno")
        val b = f("b", "dos")
        val cleared = rules(unir(a, b, at = 1), unir(a, b, at = 2).copy(state = Decision.State.CLEARED))
        assertEquals(2, Partition.of(listOf(a, b), none, cleared).size)
    }

    // ---- propiedades --------------------------------------------------------------------------------------------------------------

    private fun world(r: Random, size: Int): Triple<List<FichaInput>, (String, String) -> Long?, RuleSet> {
        val sources = listOf("a", "b", "c")
        val fichas = (0 until size).map { f(sources[r.nextInt(3)], "s${r.nextInt(size)}${listOf("", "-latino", "-2", "-ova")[r.nextInt(4)]}", listOf(null, 2010, 2011, 2020)[r.nextInt(4)]) }.distinctBy { it.fuente to it.slug }
        val links = fichas.associate { (it.fuente to it.slug) to (if (r.nextInt(3) == 0) null else 1L + r.nextInt(size / 2 + 1)) }
        var rs = RuleSet.EMPTY
        repeat(size / 3) {
            val x = fichas[r.nextInt(fichas.size)]
            val y = fichas[r.nextInt(fichas.size)]
            if (x != y) rs = rs.with(if (r.nextBoolean()) unir(x, y, 1L + r.nextInt(9)) else separar(x, y, 1L + r.nextInt(9)))
        }
        return Triple(fichas, { s, t -> links[s to t] }, rs)
    }

    @Test
    fun `el resultado no depende del orden de entrada ni del orden de las decisiones, y separar siempre se cumple`() {
        val r = Random(20261128L)
        repeat(300) {
            val (fichas, anilist, rs) = world(r, 12 + r.nextInt(30))
            val base = Partition.of(fichas, anilist, rs)
            val shuffled = Partition.of(fichas.shuffled(r), anilist, rs)
            assertEquals(base, shuffled)
            // Las decisiones llegan en otro orden (se funden en otro orden): mismo conjunto, mismo resultado.
            val reordered = rs.active().shuffled(r).fold(RuleSet.EMPTY) { acc, d -> acc.with(d) }
            assertEquals(base, Partition.of(fichas.shuffled(r), anilist, reordered))
            for (d in rs.active().filter { it.kind == Decision.Kind.SEPARAR }) {
                val a = fichas.firstOrNull { id(it) == d.a } ?: continue
                val b = fichas.firstOrNull { id(it) == d.b } ?: continue
                assertTrue("separar roto", split(base, a, b))
            }
            assertEquals(fichas.size, base.sumOf { it.size }) // cada ficha en un solo grupo
        }
    }

    @Test
    fun `la salida va ordenada por id de ficha y los grupos por su menor id`() {
        val r = Random(7L)
        val (fichas, anilist, rs) = world(r, 40)
        val groups = Partition.of(fichas, anilist, rs)
        for (g in groups) assertEquals(g.map(::id).sorted(), g.map(::id))
        assertEquals(groups.map { id(it.first()) }.sorted(), groups.map { id(it.first()) })
    }

    @Test
    fun `dos equipos con otro orden y otra carga dan los mismos grupos`() {
        val r = Random(99L)
        val (fichas, anilist, rs) = world(r, 60)
        val shield = Partition.of(fichas, anilist, rs)
        // Entre medias, otro calculo con otras reglas: no deja memoria.
        Partition.of(fichas.take(10), { _, _ -> 1L }, RuleSet.EMPTY)
        val bravia = Partition.of(fichas.reversed(), anilist, rs)
        assertEquals(shield, bravia)
    }

    // ---- humo ---------------------------------------------------------------------------------------------------------------------

    @Test
    fun `humo con 28280 fichas sinteticas en menos de 10 segundos`() {
        val r = Random(1L)
        val sources = listOf("a", "b", "c", "d")
        val fichas = (0 until 28_280).map { f(sources[it % 4], "serie-${it / 3}-${it % 4}", 2000 + (it / 3) % 20) }
        val links = HashMap<Pair<String, String>, Long>()
        for (x in fichas) if (r.nextInt(4) != 0) links[x.fuente to x.slug] = (x.slug.substringAfter("serie-").substringBefore('-').toLong() / 2)
        val rs = (0 until 300).fold(RuleSet.EMPTY) { acc, i -> acc.with(separar(fichas[i * 7], fichas[i * 7 + 3])) }
        val start = System.nanoTime()
        val groups = Partition.of(fichas, { s, t -> links[s to t] }, rs)
        val seconds = (System.nanoTime() - start) / 1e9
        println("PARTITION humo fichas=${fichas.size} grupos=${groups.size} segundos=$seconds")
        assertEquals(fichas.size, groups.sumOf { it.size })
        assertTrue("tardo $seconds s", seconds < 10)
    }

    @Test
    fun `con las fichas reales no hay cadenas absurdas ni se rompe una separacion`() {
        val dirName = System.getProperty("repro.dir") ?: System.getenv("REPRO_DIR")
        assumeTrue(dirName != null)
        val dir = File(dirName!!)
        val snapFile = File(dir, "catalog-snapshot.json.gz")
        val linksFile = File(dir, "anilist-links.json.gz")
        assumeTrue(snapFile.isFile && linksFile.isFile)
        fun text(x: File) = GZIPInputStream(x.inputStream()).bufferedReader().readText()
        val snap = JsonParser.parseString(text(snapFile)).asJsonObject["links"].asJsonArray.map { it.asJsonObject }
        val fichas = snap.map { f(it["sourceId"].asString, it["slug"].asString, it["year"]?.takeIf { y -> !y.isJsonNull }?.asInt) }.distinctBy { it.fuente to it.slug }
        val linked = JsonParser.parseString(text(linksFile)).asJsonObject["links"].asJsonArray.map { it.asJsonObject }
            .filter { it["estado"]?.asString == "aplicado" && it["anilistId"] != null }.associate { (it["fuente"].asString to it["slug"].asString) to it["anilistId"].asLong }
        val start = System.nanoTime()
        val groups = Partition.of(fichas, { s, t -> linked[s to t] }, RuleSet.EMPTY)
        val seconds = (System.nanoTime() - start) / 1e9
        val biggest = groups.maxOf { it.size }
        println("PARTITION real fichas=${fichas.size} grupos=${groups.size} mayor=$biggest segundos=$seconds")
        assertEquals(fichas.size, groups.sumOf { it.size })
        assertFalse("grupo gigante: $biggest", biggest > 40)
    }
}
