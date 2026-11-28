package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Cada gesto del usuario escribe sus decisiones sobre fichas (§2.2 del plan); el agrupado puro las cumple. */
class UserDecisionsTest {
    private val clock = 1_800_000_000_000L

    private val a1 = "a" to "uno"
    private val a2 = "b" to "uno-b"
    private val b1 = "c" to "dos"
    private val x = "a" to "equis"

    private fun id(f: Pair<String, String>) = FichaId.of(f.first, f.second)

    private fun inputs(vararg fs: Pair<String, String>) = fs.map { FichaInput(it.first, it.second, null) }

    private fun store(dir: File = java.nio.file.Files.createTempDirectory("ud").toFile().also { it.deleteOnExit() }, now: () -> Long = { clock }) =
        RuleStore({ File(dir, "rules.json") }, now, "shield")

    /** Las series que hay «ahora»: cada ficha con las de su serie. */
    private fun decisions(store: RuleStore, series: Map<Pair<String, String>, List<Pair<String, String>>>) =
        UserDecisions(store, "shield") { f -> series[f] ?: listOf(f) }

    private val noLinks: (String, String) -> Long? = { _, _ -> null }

    private fun groupsOf(rules: RuleSet, link: (String, String) -> Long? = noLinks, vararg fs: Pair<String, String>) =
        Partition.of(inputs(*fs), link, rules).map { g -> g.map { it.fuente to it.slug }.toSet() }.toSet()

    // ---- unir -------------------------------------------------------------------------------------------------------------------

    @Test
    fun `unir une las dos series y quita las separaciones que habia entre ellas`() {
        val s = store()
        val series = mapOf(a1 to listOf(a1, a2), a2 to listOf(a1, a2), b1 to listOf(b1))
        val link: (String, String) -> Long? = { _, slug -> if (slug == "uno" || slug == "uno-b") 5L else null }
        // Antes, el usuario las habia separado.
        s.update { it.with(Decision(Decision.Kind.SEPARAR, minOf(id(a2), id(b1)), maxOf(id(a2), id(b1)), null, clock, "shield", Decision.State.SET)) }
        assertEquals(setOf(setOf(a1, a2), setOf(b1)), groupsOf(s.load(), link, a1, a2, b1))
        assertTrue(decisions(s, series).merge(a1, b1))
        assertEquals(setOf(setOf(a1, a2, b1)), groupsOf(s.load(), link, a1, a2, b1))
        val rules = s.load().active()
        assertTrue(rules.none { it.kind == Decision.Kind.SEPARAR })
        val unir = rules.single { it.kind == Decision.Kind.UNIR }
        assertEquals(setOf(minOf(id(a1), id(a2)), id(b1)), setOf(unir.a, unir.b))
    }

    @Test
    fun `unir no llena el fichero de lapidas de pares que no estaban separados`() {
        val s = store()
        val series = mapOf(a1 to listOf(a1, a2), b1 to listOf(b1, x))
        decisions(s, series).merge(a1, b1)
        assertEquals(1, s.load().active().size) // solo la union; sin lapidas inutiles
        assertEquals(1, s.load().size)
    }

    // ---- separar ----------------------------------------------------------------------------------------------------------------

    @Test
    fun `separar saca la ficha de su serie aunque el enlace de AniList las junte`() {
        val s = store()
        val series = mapOf(a1 to listOf(a1, a2, x), a2 to listOf(a1, a2, x), x to listOf(a1, a2, x))
        val link: (String, String) -> Long? = { _, _ -> 5L }
        assertEquals(1, groupsOf(RuleSet.EMPTY, link, a1, a2, x).size)
        assertTrue(decisions(s, series).separate(x, from = a1))
        assertEquals(setOf(setOf(a1, a2), setOf(x)), groupsOf(s.load(), link, a1, a2, x))
        // Una decision de separar por cada ficha que tenia la serie.
        assertEquals(2, s.load().active().count { it.kind == Decision.Kind.SEPARAR })
    }

    @Test
    fun `separar quita antes las uniones del usuario entre la ficha y esa serie`() {
        val s = store()
        val series = mapOf(a1 to listOf(a1), b1 to listOf(b1))
        decisions(s, series).merge(a1, b1)
        assertEquals(1, groupsOf(s.load(), noLinks, a1, b1).size)
        decisions(s, mapOf(a1 to listOf(a1, b1), b1 to listOf(a1, b1))).separate(b1, from = a1)
        assertEquals(setOf(setOf(a1), setOf(b1)), groupsOf(s.load(), noLinks, a1, b1))
    }

    @Test
    fun `separar todas deja las fichas sueltas entre si y fuera de la serie de la primera`() {
        val s = store()
        val all = listOf(a1, a2, x, b1)
        val series = all.associateWith { all }
        val link: (String, String) -> Long? = { _, _ -> 5L }
        assertTrue(decisions(s, series).separateAll(listOf(a1, a2, x)))
        // a1, a2 y x ya no se juntan entre si; b1 (que era de la serie de a1) tampoco con a2 ni x.
        val groups = groupsOf(s.load(), link, a1, a2, x, b1)
        assertTrue(groups.none { a1 in it && a2 in it })
        assertTrue(groups.none { a1 in it && x in it })
        assertTrue(groups.none { a2 in it && x in it })
        assertTrue(groups.none { b1 in it && a2 in it })
        assertTrue(groups.none { b1 in it && x in it })
    }

    @Test
    fun `separar con menos de dos fichas no hace nada y cuenta como guardado`() {
        val s = store()
        assertTrue(decisions(s, emptyMap()).separateAll(listOf(a1)))
        assertEquals(0, s.load().size)
    }

    // ---- portada y rehacer ------------------------------------------------------------------------------------------------------

    @Test
    fun `la portada se guarda en la ficha menor de la serie y null la quita`() {
        val s = store()
        val series = mapOf(a1 to listOf(a1, a2), a2 to listOf(a1, a2))
        val ud = decisions(s, series)
        assertTrue(ud.cover(a2, "https://x/c.jpg"))
        val cover = s.load().active().single()
        assertEquals(Decision.Kind.PORTADA, cover.kind)
        assertEquals(minOf(id(a1), id(a2)), cover.a)
        assertEquals("https://x/c.jpg", cover.value)
        assertTrue(ud.cover(a1, null))
        assertTrue(s.load().active().isEmpty())
    }

    @Test
    fun `una portada que no es https no se acepta`() {
        val s = store()
        assertFalse(decisions(s, emptyMap()).cover(a1, "http://x/c.jpg"))
        assertEquals(0, s.load().size)
    }

    @Test
    fun `rehacer uniones deja solo las separaciones y las portadas`() {
        val s = store()
        val ud = decisions(s, mapOf(a1 to listOf(a1), b1 to listOf(b1), x to listOf(x)))
        ud.merge(a1, b1)
        ud.separate(x, from = a1)
        ud.cover(a1, "https://x/c.jpg")
        assertTrue(ud.resetJoins())
        val kinds = s.load().active().map { it.kind }.toSet()
        assertEquals(setOf(Decision.Kind.SEPARAR, Decision.Kind.PORTADA), kinds)
        // Idempotente: repetir no cambia nada.
        val before = s.load()
        assertTrue(ud.resetJoins())
        assertEquals(before, s.load())
    }

    // ---- tiempo -----------------------------------------------------------------------------------------------------------------

    @Test
    fun `un gesto despues de recibir decisiones mas nuevas nunca queda por debajo de ellas`() {
        val s = store(now = { clock })
        // Llega de otro equipo una separacion con marca por delante del reloj local.
        val future = clock + 5_000
        s.update { it.with(Decision(Decision.Kind.SEPARAR, 1, 2, null, future, "bravia", Decision.State.SET)) }
        val ud = decisions(s, mapOf(a1 to listOf(a1), b1 to listOf(b1)))
        ud.merge(a1, b1)
        val unir = s.load().active().single { it.kind == Decision.Kind.UNIR }
        assertTrue(unir.at > future)
    }

    @Test
    fun `un fichero local ilegible no se pisa y el gesto devuelve false`() {
        val dir = java.nio.file.Files.createTempDirectory("ud").toFile().also { it.deleteOnExit() }
        File(dir, "rules.json").writeText("basura")
        val ud = decisions(store(dir), mapOf(a1 to listOf(a1)))
        assertFalse(ud.merge(a1, b1))
        assertEquals("basura", File(dir, "rules.json").readText())
    }

    // ---- tope de decisiones y portadas (auditoria de T017) ----

    @Test
    fun `un gesto que haria pasar el tope de decisiones que otro equipo acepta no se guarda`() {
        val s = store()
        val big = (1..150).map { "a" to "izq-$it" }
        val other = (1..150).map { "b" to "der-$it" }
        val d = decisions(s, emptyMap())
        // 150 x 150 = 22 500 separaciones: pasan de RuleStore.MAX_DECISIONS y los demas equipos rechazarian el fichero entero.
        assertEquals(0, d.splitGroups(listOf(big, other)))
        assertEquals(0, s.load().size)
        // Un gesto pequeño sigue valiendo.
        assertEquals(2, d.splitGroups(listOf(big.take(3), other.take(3))))
        assertEquals(9, s.load().size)
    }

    @Test
    fun `la portada elegida se sigue viendo cuando entra a la serie una ficha con menor id`() {
        val low = if (id(a1) < id(b1)) a1 to b1 else b1 to a1
        val covers = mapOf(id(low.second) to ("https://x/c.jpg" to 5L))
        val members = setOf(id(low.first), id(low.second))
        assertEquals("https://x/c.jpg", CoverPick.of(members, covers))
        assertEquals(null, CoverPick.of(setOf(id(low.first)), covers))
        // Si varias fichas de la serie traen portada, la mas reciente.
        val two = covers + (id(low.first) to ("https://x/nueva.jpg" to 9L))
        assertEquals("https://x/nueva.jpg", CoverPick.of(members, two))
    }}
