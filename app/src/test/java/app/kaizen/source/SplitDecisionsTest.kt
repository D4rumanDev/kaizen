package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** `SPLIT` por ADB escribe *separar* entre las partes: lo que se separa no vuelve ni con el fichero antiguo de otro equipo. */
class SplitDecisionsTest {
    private val clock = 1_800_000_000_000L
    private val dbz = "animeav1" to "dragon-ball-z"
    private val dxd = "jkanime" to "high-school-dxd"
    private val shigatsu = "animeav1" to "shigatsu-wa-kimi-no-uso"
    private val dbz2 = "jkanime" to "dragon-ball-z"
    private val all = listOf(dbz, dxd, shigatsu, dbz2)

    private fun id(f: Pair<String, String>) = FichaId.of(f.first, f.second)

    private fun store() = RuleStore({ File(dir, "rules.json") }, { clock }, "shield")

    private val dir = java.nio.file.Files.createTempDirectory("split").toFile().also { it.deleteOnExit() }

    private fun decisions(store: RuleStore) = UserDecisions(store, "shield") { f -> if (f in all) all else listOf(f) }

    private fun groups(rules: RuleSet) =
        Partition.of(all.map { FichaInput(it.first, it.second, null) }, { _, _ -> 5L }, rules).map { g -> g.map { it.fuente to it.slug }.toSet() }.toSet()

    @Test
    fun `tras splitGroups los grupos quedan separados aunque AniList los junte`() {
        val s = store()
        assertEquals(1, groups(RuleSet.EMPTY).size) // el mal enlace junta los cuatro
        val n = decisions(s).splitGroups(listOf(listOf(dbz, dbz2), listOf(dxd), listOf(shigatsu)))
        assertEquals(3, n)
        assertEquals(setOf(setOf(dbz, dbz2), setOf(dxd), setOf(shigatsu)), groups(s.load()))
    }

    @Test
    fun `un fichero antiguo con la union vieja no la devuelve`() {
        val s = store()
        // El otro equipo (antes del split) habia unido las fichas; su fichero es anterior.
        val old = RuleSet.EMPTY.with(Decision(Decision.Kind.UNIR, minOf(id(dbz), id(dxd)), maxOf(id(dbz), id(dxd)), null, clock - 10_000, "bravia", Decision.State.SET))
        s.update { it.merge(old) }
        decisions(s).splitGroups(listOf(listOf(dbz), listOf(dxd)))
        // Se vuelve a importar el mismo fichero antiguo, varias veces.
        repeat(3) { s.update { r -> r.merge(old) } }
        assertEquals(setOf(setOf(dbz), setOf(dxd)).size, groups(s.load()).filter { dbz in it || dxd in it }.size)
        assertTrue(groups(s.load()).none { dbz in it && dxd in it })
    }

    @Test
    fun `una union nueva de otro equipo tampoco puede con una separacion`() {
        val s = store()
        decisions(s).splitGroups(listOf(listOf(dbz), listOf(dxd)))
        val newer = RuleSet.EMPTY.with(Decision(Decision.Kind.UNIR, minOf(id(dbz), id(dxd)), maxOf(id(dbz), id(dxd)), null, clock + 1_000_000, "bravia", Decision.State.SET))
        s.update { it.merge(newer) }
        assertTrue(groups(s.load()).none { dbz in it && dxd in it })
    }

    @Test
    fun `con menos de dos grupos no escribe nada y devuelve cero`() {
        val s = store()
        assertEquals(0, decisions(s).splitGroups(listOf(listOf(dbz, dbz2))))
        assertEquals(0, decisions(s).splitGroups(emptyList()))
        assertEquals(0, s.load().size)
    }

    @Test
    fun `los grupos vacios se ignoran y las fichas repetidas cuentan una vez`() {
        val s = store()
        val n = decisions(s).splitGroups(listOf(listOf(dbz, dbz), emptyList(), listOf(dxd)))
        assertEquals(2, n)
        assertEquals(1, s.load().active().count { it.kind == Decision.Kind.SEPARAR })
    }

    @Test
    fun `repetir el mismo split no cambia las decisiones`() {
        val s = store()
        val ud = decisions(s)
        ud.splitGroups(listOf(listOf(dbz), listOf(dxd)))
        val first = s.load().active().map { it.copy(at = 0) }
        ud.splitGroups(listOf(listOf(dbz), listOf(dxd)))
        assertEquals(first, s.load().active().map { it.copy(at = 0) })
    }
}
