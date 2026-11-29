package app.kaizen.source

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * Reconstruye en el PC la partición que sacaría la app con una copia de la tele de la versión 3: las decisiones del usuario son las de la copia (`rules`), las fichas y
 * sus años vienen de la fotografía del catálogo (más las fichas que solo estén en `anilist-links.json.gz`, sin año) y los enlaces con AniList son los aplicados.
 * No es una medida hecha en la tele: sustituye a `audit.py groups` mientras la copia no lleve los grupos. Escribe una carpeta con los grupos para `audit.py groups`.
 *
 * Variables: `REPRO_LINKS` (opcional: carpeta de otra copia de la que tomar los enlaces, para comparar dos equipos a igualdad de enlaces), `REPRO_COPY` (carpeta de la copia, con `catalog-snapshot.json.gz`, `anilist-links.json.gz` y `kaizen-backup-*.json` v3), `REPRO_OUT` (carpeta de salida).
 */
class PartitionDeCopiaTest {
    private fun gz(f: File) = GZIPInputStream(f.inputStream()).bufferedReader().readText()

    @Test
    fun `la particion de una copia v3 respeta cada separacion del usuario y se escribe para audit`() {
        val dir = System.getenv("REPRO_COPY")
        val outDir = System.getenv("REPRO_OUT")
        assumeTrue(dir != null && outDir != null)
        val folder = File(dir!!)
        val snap = JsonParser.parseString(gz(File(folder, "catalog-snapshot.json.gz"))).asJsonObject
        val fichas = LinkedHashMap<Pair<String, String>, FichaInput>()
        for (o in snap["links"].asJsonArray.map { it.asJsonObject }) {
            val key = o["sourceId"].asString to o["slug"].asString
            fichas.putIfAbsent(key, FichaInput(key.first, key.second, o["year"]?.takeIf { !it.isJsonNull }?.asInt))
        }
        // Las fichas que había al migrar son las del libro de la fotografía (`map`); los años solo los trae `links`.
        for (o in snap["map"].asJsonArray.map { it.asJsonObject }) fichas.putIfAbsent(o["sourceId"].asString to o["slug"].asString, FichaInput(o["sourceId"].asString, o["slug"].asString, null))
        val linkRows = JsonParser.parseString(gz(File(System.getenv("REPRO_LINKS") ?: dir, "anilist-links.json.gz"))).asJsonObject["links"].asJsonArray.map { it.asJsonObject }
        val extra = linkRows.map { it["fuente"].asString to it["slug"].asString }.filter { it !in fichas }
        val atMigration = fichas.values.toList()
        for (key in extra) fichas[key] = FichaInput(key.first, key.second, null)
        val linked = linkRows.filter { it["estado"]?.asString == "aplicado" && it["anilistId"] != null }
            .associate { (it["fuente"].asString to it["slug"].asString) to it["anilistId"].asLong }
        val backup = folder.listFiles { f -> f.name.startsWith("kaizen-backup-") && f.name.endsWith(".json") }!!.maxBy { it.name }
        val rulesText = JsonParser.parseString(backup.readText()).asJsonObject["rules"].asString
        val rules = checkNotNull(RuleStore.parse(rulesText, Long.MAX_VALUE / 2, local = true)) { "rules de la copia ilegible" }

        println("COPIA series con las ${atMigration.size} fichas de al migrar=${Partition.of(atMigration, { f, s -> linked[f to s] }, rules).size} (la tele dijo 9593)")
        val groups = Partition.of(fichas.values.toList(), { f, s -> linked[f to s] }, rules)
        val groupOf = HashMap<Long, Int>()
        groups.forEachIndexed { i, g -> g.forEach { groupOf[FichaId.of(it)] = i } }
        val broken = rules.pairs(Decision.Kind.SEPARAR).count { (a, b) -> groupOf[a] != null && groupOf[a] == groupOf[b] }
        println("COPIA fichas=${fichas.size} (${extra.size} solo en enlaces) enlaces aplicados=${linked.size} series=${groups.size} " +
            "separaciones=${rules.pairs(Decision.Kind.SEPARAR).size} uniones=${rules.pairs(Decision.Kind.UNIR).size} separaciones rotas=$broken")
        assertTrue("una separación del usuario quedó unida", broken == 0)

        val out = File(outDir!!).also { it.mkdirs() }
        val multi = groups.filter { it.size > 1 }.map { g -> g.map { "${it.fuente}:${it.slug}" } }
        File(out, "kaizen-backup-20261129-000000.json").writeText(JsonObject().apply {
            addProperty("version", 3); addProperty("createdAt", 0L); add("groups", Gson().toJsonTree(multi))
        }.toString())
        File(folder, "anilist-links.json.gz").copyTo(File(out, "anilist-links.json.gz"), overwrite = true)
        println("COPIA grupos de más de una ficha=${multi.size}; escrito ${out.path}")
    }
}
