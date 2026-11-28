package app.kaizen.commons

import app.kaizen.source.Decision
import app.kaizen.source.FichaId
import app.kaizen.source.Partition
import app.kaizen.source.FichaInput
import app.kaizen.source.RuleSet
import app.kaizen.source.RuleStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Copias de sincronización de versión 3: las reglas viajan como decisiones sobre fichas; lo de versiones anteriores no entra. */
class KaizenBackupV3Test {
    private val now = 1_800_000_000_000L
    private val dir = java.nio.file.Files.createTempDirectory("v3").toFile().also { it.deleteOnExit() }
    private val store = RuleStore({ File(dir, "rules.json") }, { now }, "shield")

    private val dbz = "animeav1" to "dragon-ball-z"
    private val dxd = "jkanime" to "high-school-dxd"
    private val shigatsu = "animeav1" to "shigatsu-wa-kimi-no-uso"

    private fun id(f: Pair<String, String>) = FichaId.of(f.first, f.second)

    private fun separar(a: Pair<String, String>, b: Pair<String, String>, at: Long = now) =
        Decision(Decision.Kind.SEPARAR, id(a), id(b), null, at, "otro", Decision.State.SET)

    private fun unir(a: Pair<String, String>, b: Pair<String, String>, at: Long = now) =
        Decision(Decision.Kind.UNIR, id(a), id(b), null, at, "otro", Decision.State.SET)

    private fun data(version: Int, rules: String = "", titles: String = "", groups: List<List<String>> = emptyList()) =
        KaizenBackup.Data(version, now, emptyList(), emptyList(), emptyMap(), titles, "", groups, emptyMap(), rules)

    private fun groupsOf(rules: RuleSet) = Partition.of(listOf(dbz, dxd, shigatsu).map { FichaInput(it.first, it.second, null) }, { _, _ -> 5L }, rules)
        .map { g -> g.map { it.fuente to it.slug }.toSet() }.toSet()

    // ---- lectura --------------------------------------------------------------------------------------------------------------------

    @Test
    fun `una copia de version 3 se lee con sus reglas y las versiones 1 y 4 no`() {
        val text = RuleStore.toJson(RuleSet.EMPTY.with(separar(dbz, dxd)), "bravia")
        val back = KaizenBackup.decode(KaizenBackup.encode(data(3, rules = text)))
        assertNotNull(back)
        assertEquals(3, back!!.version)
        assertEquals(text, back.rules)
        assertNull(KaizenBackup.decode("""{"version":1}"""))
        assertNull(KaizenBackup.decode("""{"version":4}"""))
    }

    @Test
    fun `las copias de version 2 se siguen leyendo y su campo de reglas queda vacio`() {
        val back = KaizenBackup.decode("""{"version":2,"titles":"{}","groups":[["animeav1:a","jkanime:a"]]}""")
        assertNotNull(back)
        assertEquals("", back!!.rules)
        assertEquals(1, back.groups.size)
    }

    // ---- reglas ---------------------------------------------------------------------------------------------------------------------

    @Test
    fun `un fichero antiguo de la NAS no cambia las decisiones, aunque traiga la union mala`() {
        store.update { it.with(separar(dbz, dxd)).with(separar(dbz, shigatsu)).with(separar(dxd, shigatsu)) }
        val before = store.load()
        val bad = data(2, titles = """{"version":2,"merges":[["1","2","3"]],"fichas":{"1":[["animeav1","dragon-ball-z"]]}}""",
            groups = listOf(listOf("animeav1:dragon-ball-z", "jkanime:high-school-dxd", "animeav1:shigatsu-wa-kimi-no-uso")))
        val outcome = RulesSync.apply(bad, store)
        assertFalse(outcome.applied)
        assertFalse(outcome.rejected)
        assertEquals(2, outcome.ignoredOlder) // un grupo y las reglas de titulos
        assertEquals("reglas ajenas de versión 2 ignoradas: 2", outcome.message(bad.version))
        assertEquals(before, store.load())
        assertEquals(3, groupsOf(store.load()).size)
    }

    @Test
    fun `un fichero antiguo sin reglas ni grupos no dice nada`() {
        val outcome = RulesSync.apply(data(2), store)
        assertEquals(0, outcome.ignoredOlder)
        assertNull(outcome.message(2))
    }

    @Test
    fun `un fichero nuevo y valido entra y se puede repetir`() {
        val remote = RuleStore.toJson(RuleSet.EMPTY.with(separar(dbz, dxd)), "bravia")
        val outcome = RulesSync.apply(data(3, rules = remote), store)
        assertTrue(outcome.applied)
        assertEquals(1, store.load().active().size)
        val once = store.load()
        repeat(5) { RulesSync.apply(data(3, rules = remote), store) }
        assertEquals(once, store.load())
    }

    @Test
    fun `una decision mas nueva del otro equipo gana a la local y una mas vieja no`() {
        store.update { it.with(separar(dbz, dxd, at = now)) }
        val older = RuleStore.toJson(RuleSet.EMPTY.with(separar(dbz, dxd, at = now - 10).copy(state = Decision.State.CLEARED)), "bravia")
        RulesSync.apply(data(3, rules = older), store)
        assertEquals(1, store.load().active().size)
        val newer = RuleStore.toJson(RuleSet.EMPTY.with(separar(dbz, dxd, at = now + 10).copy(state = Decision.State.CLEARED)), "bravia")
        RulesSync.apply(data(3, rules = newer), store)
        assertTrue(store.load().active().isEmpty())
    }

    @Test
    fun `una union nueva de otro equipo no deshace una separacion local`() {
        store.update { it.with(separar(dbz, dxd)) }
        val remote = RuleStore.toJson(RuleSet.EMPTY.with(unir(dbz, dxd, at = now + 1_000)), "bravia")
        RulesSync.apply(data(3, rules = remote), store)
        assertTrue(groupsOf(store.load()).none { dbz in it && dxd in it })
    }

    @Test
    fun `un fichero corrupto u hostil no cambia nada`() {
        store.update { it.with(separar(dbz, dxd)) }
        val before = store.load()
        val tooMany = JSONObject().put("version", 2).put("device", "x").put(
            "decisions", JSONArray(List(20_001) { JSONObject().put("k", "s").put("a", FichaId.hex(it + 1L)).put("b", FichaId.hex(it + 5L)).put("v", JSONObject.NULL).put("at", now).put("by", "x").put("s", 1) })
        ).toString()
        val future = RuleStore.toJson(RuleSet.EMPTY.with(separar(dbz, dxd, at = now + 3 * 86_400_000L)), "x")
        val bad = listOf("no es json", """{"version":2,"decisions":[{"k":"s","a":"zz","b":"yy","at":1,"by":"x","s":1}]}""", tooMany, future, """{"version":1,"decisions":[]}""")
        for (text in bad) {
            val outcome = RulesSync.apply(data(3, rules = text), store)
            assertFalse("«${text.take(30)}»", outcome.applied)
            assertTrue("«${text.take(30)}»", outcome.rejected)
            assertEquals(before, store.load())
        }
    }

    @Test
    fun `una copia de version 3 sin reglas no cambia nada y no es un rechazo`() {
        val outcome = RulesSync.apply(data(3), store)
        assertFalse(outcome.applied)
        assertFalse(outcome.rejected)
        assertEquals(0, store.load().size)
    }

    @Test
    fun `un fichero local ilegible no se pisa al recibir reglas`() {
        File(dir, "rules.json").writeText("basura")
        val remote = RuleStore.toJson(RuleSet.EMPTY.with(separar(dbz, dxd)), "bravia")
        val outcome = RulesSync.apply(data(3, rules = remote), store)
        assertFalse(outcome.applied)
        assertEquals("basura", File(dir, "rules.json").readText())
    }
}
