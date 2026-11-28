package app.kaizen.source

import app.kaizen.commons.KaizenBackup
import app.kaizen.commons.RulesSync
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * La regresión del fallo de las uniones con datos reales y el código nuevo (la de `ReproUnionesTest` usaba el código viejo: con el fichero antiguo de
 * la NAS se movían 8 ids). Cada equipo parte de sus decisiones migradas; entran los ficheros antiguos de la NAS (no deben cambiar nada), tres «reinicios»
 * y las decisiones del otro equipo en los dos órdenes (el resultado no depende del orden).
 *
 * Variables: `REPRO_DIR` (copia de un equipo, p. ej. la Shield), `REPRO_DIR2` (copia del otro), `REPRO_NAS` (carpeta con los `kaizen-estados-*.json` de la NAS),
 * `REPRO_OUT` (donde se escribe el estado simulado de cada equipo para `audit.py groups`; por defecto `tmp_calidad/repro-<fecha>` bajo el repositorio).
 */
class ReproUnionesV3Test {
    private val now = 1_800_000_000_000L

    private class Device(val name: String, val fichas: List<FichaInput>, val linksFile: File, val bySeries: Map<Long, List<Pair<String, String>>>, val titles: String,
                         val linked: Map<Pair<String, String>, Long>, val favorites: Int, val records: Int, val backup: File)

    private fun gz(f: File) = GZIPInputStream(f.inputStream()).bufferedReader().readText()

    private fun load(name: String, dir: File): Device {
        val snap = JsonParser.parseString(gz(File(dir, "catalog-snapshot.json.gz"))).asJsonObject
        val fichas = snap["links"].asJsonArray.map { it.asJsonObject }
            .map { FichaInput(it["sourceId"].asString, it["slug"].asString, it["year"]?.takeIf { y -> !y.isJsonNull }?.asInt) }.distinctBy { it.fuente to it.slug }
        val bySeries = snap["map"].asJsonArray.map { it.asJsonObject }.groupBy({ it["seriesId"].asLong }, { it["sourceId"].asString to it["slug"].asString })
        val linksFile = File(dir, "anilist-links.json.gz")
        val linked = JsonParser.parseString(gz(linksFile)).asJsonObject["links"].asJsonArray.map { it.asJsonObject }
            .filter { it["estado"]?.asString == "aplicado" && it["anilistId"] != null }.associate { (it["fuente"].asString to it["slug"].asString) to it["anilistId"].asLong }
        val backup = dir.listFiles { f -> f.name.startsWith("kaizen-backup-") && f.name.endsWith(".json") }!!.maxBy { it.name }
        val copy = JsonParser.parseString(backup.readText()).asJsonObject
        return Device(name, fichas, linksFile, bySeries, copy["titles"].asString, linked, copy["favorites"].asJsonArray.size(), copy["records"].asJsonArray.size(), backup)
    }

    private fun idsOf(groups: List<List<FichaInput>>): Map<Pair<String, String>, Long> =
        groups.flatMap { g -> val id = g.minOf { FichaId.of(it.fuente, it.slug) }; g.map { (it.fuente to it.slug) to id } }.toMap()

    private fun moves(a: Map<Pair<String, String>, Long>, b: Map<Pair<String, String>, Long>) = a.count { (k, v) -> b[k] != v }

    private fun partition(d: Device, rules: RuleSet) = Partition.of(d.fichas, { f, s -> d.linked[f to s] }, rules)

    private fun storeFor(rules: RuleSet): RuleStore {
        val dir = java.nio.file.Files.createTempDirectory("repro3").toFile().also { it.deleteOnExit() }
        return RuleStore({ File(dir, "rules.json") }, { now }, "repro").also { check(it.update { _ -> rules }) }
    }

    private fun decisionsOf(d: Device) = Migration.plan(LegacyState(d.titles, d.bySeries, d.favorites, d.records), { f, s -> d.linked[f to s] }, now).decisions

    private fun v3(rules: RuleSet) = KaizenBackup.Data(3, now, emptyList(), emptyList(), emptyMap(), rules = RuleStore.toJson(rules, "otro"))

    @Test
    fun `con los ficheros antiguos de la NAS, los reinicios y el otro equipo no se mueve ninguna serie`() {
        val dirA = System.getProperty("repro.dir") ?: System.getenv("REPRO_DIR")
        val dirB = System.getenv("REPRO_DIR2")
        val nasDir = System.getenv("REPRO_NAS")
        assumeTrue(dirA != null && dirB != null && nasDir != null)
        val a = load("shield", File(dirA!!))
        val b = load("bravia", File(dirB!!))
        val nas = File(nasDir!!).listFiles { f -> f.name.startsWith("kaizen-estados-") && f.name.endsWith(".json") }!!.sortedBy { it.name }
        assumeTrue(nas.size >= 2)
        val nasData = nas.map { checkNotNull(KaizenBackup.decode(it.readText())) { "no se pudo leer ${it.name}" } }
        val da = decisionsOf(a)
        val db = decisionsOf(b)
        println("T016 decisiones migradas: ${a.name}=${da.active().size} ${b.name}=${db.active().size}")

        val watch = listOf("dragon-ball-z", "high-school-dxd", "shigatsu-wa-kimi-no-uso")
        val outRoot = File(System.getenv("REPRO_OUT") ?: "tmp_calidad/repro-" + java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date()))
        for ((own, other) in listOf(a to b, b to a)) {
            val ownRules = if (own === a) da else db
            val otherRules = if (own === a) db else da
            val store = storeFor(ownRules)
            val p0 = idsOf(partition(own, store.load()))

            // Tres reinicios: el mismo resultado cada vez, sin memoria.
            repeat(3) { assertEquals("reinicio en ${own.name}", 0, moves(p0, idsOf(partition(own, store.load())))) }

            // Los ficheros antiguos de la NAS, en los dos órdenes: ni reglas ni grupos entran.
            for (order in listOf(nasData, nasData.reversed())) {
                for (data in order) {
                    val outcome = RulesSync.apply(data, store)
                    assertTrue(!outcome.applied)
                }
                val moved = moves(p0, idsOf(partition(own, store.load())))
                println("T016 ${own.name}: NAS ${if (order === nasData) "en orden" else "al revés"} → $moved ids movidos (antes de esto, 8)")
                assertEquals(0, moved)
            }

            // El otro equipo con sus decisiones nuevas, en los dos órdenes: mismo resultado.
            val forward = storeFor(ownRules).also { RulesSync.apply(v3(otherRules), it) }
            val backward = storeFor(otherRules).also { RulesSync.apply(v3(ownRules), it) }
            assertEquals("el orden de llegada no debe importar", forward.load(), backward.load())
            val joint = partition(own, forward.load())
            assertEquals(joint, partition(own, backward.load()))
            for (d in forward.load().active().filter { it.kind == Decision.Kind.SEPARAR }) {
                val ga = joint.firstOrNull { g -> g.any { FichaId.of(it.fuente, it.slug) == d.a } }
                assertTrue("separación rota", ga == null || ga.none { FichaId.of(it.fuente, it.slug) == d.b })
            }

            // Las tres fichas del fallo no acaban juntas.
            val together = joint.filter { g -> g.map { it.slug }.filter { it in watch }.toSet().size > 1 }
            println("T016 ${own.name}: grupos con más de una de las tres fichas vigiladas: ${together.size}; series ${joint.size}")
            assertTrue(together.isEmpty())

            // El estado simulado, como carpeta de copia para `audit.py groups`.
            val out = File(outRoot, own.name).also { it.mkdirs() }
            val groups = joint.filter { it.size > 1 }.map { g -> g.map { "${it.fuente}:${it.slug}" } }
            val json = com.google.gson.JsonObject().apply {
                addProperty("version", 3); addProperty("createdAt", now)
                add("groups", com.google.gson.Gson().toJsonTree(groups))
            }
            File(out, "kaizen-backup-20261128-000000.json").writeText(json.toString())
            own.linksFile.copyTo(File(out, "anilist-links.json.gz"), overwrite = true)
            println("T016 ${own.name}: escrito ${out.path} (${groups.size} grupos de más de una ficha)")
        }
    }
}
