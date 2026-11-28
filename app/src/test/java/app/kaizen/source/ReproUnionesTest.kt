package app.kaizen.source

import app.kaizen.pojos.av1.AiringSeries
import app.kaizen.pojos.av1.RecentEpisode
import app.kaizen.pojos.av1.Series
import app.kaizen.pojos.av1.SeriesSummary
import com.google.gson.JsonParser
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * HERRAMIENTA DE DIAGNÓSTICO (solo lectura): reproduce el reagrupado del catálogo con el código real y los datos de una copia bajada de la TV.
 * Propiedades: -Drepro.dir=carpeta de la copia, -Drepro.rules=kaizen-backup-*.json de donde salen las reglas del usuario. Sin ellas no hace nada.
 */
class ReproUnionesTest {
    private class Src(override val id: String) : AnimeSource {
        override val name = id
        override val host = "$id.test"
        override val badge = id
        override suspend fun recents(): List<RecentEpisode> = emptyList()
        override suspend fun catalogPage(status: String, cursor: String?) = CatalogPage(emptyList(), null)
        override suspend fun anime(url: String): Series? = null
        override suspend fun schedule(): Map<Int, List<AiringSeries>> = emptyMap()
        override fun animeUrl(slug: String) = ""
        override fun chapterUrl(slug: String, number: String) = ""
        override fun coverUrl(aid: Int, slug: String) = ""
        override fun thumbnailUrl(aid: Int, number: String) = ""
    }

    private fun gz(f: File) = GZIPInputStream(f.inputStream()).bufferedReader().readText()

    @Test
    fun reproduce() {
        val dirName = System.getProperty("repro.dir") ?: System.getenv("REPRO_DIR")
        assumeTrue(dirName != null)
        val dir = File(dirName!!)
        val rulesFile = File(System.getProperty("repro.rules") ?: System.getenv("REPRO_RULES") ?: "")
        val watch = (System.getenv("REPRO_WATCH") ?: "dragon-ball-z,high-school-dxd,shigatsu-wa-kimi-no-uso").split(',')
        val knownFile = System.getenv("REPRO_KNOWN") ?: "snapshot"
        val linksFile = System.getenv("REPRO_LINKS") ?: "anilist-links.json.gz"

        val snap = JsonParser.parseString(gz(File(dir, "catalog-snapshot.json.gz"))).asJsonObject
        val sources = HashMap<String, Src>()
        val items = snap["links"].asJsonArray.map { it.asJsonObject }.distinctBy { it["sourceId"].asString to it["slug"].asString }.map { l ->
            val s = sources.getOrPut(l["sourceId"].asString) { Src(l["sourceId"].asString) }
            s to SeriesSummary(l["aid"]?.asInt ?: 0, l["name"]?.asString ?: l["slug"].asString, l["slug"].asString, 1, s.id, null, 0, l["year"]?.takeIf { !it.isJsonNull }?.asInt)
        }
        val known: Map<Pair<String, String>, Long> = (if (knownFile == "snapshot") snap["map"].asJsonArray.map { it.asJsonObject }
            else JsonParser.parseString(gz(File(dir, knownFile))).asJsonObject["map"].asJsonArray.map { it.asJsonObject })
            .associate { (it["sourceId"].asString to it["slug"].asString) to it["seriesId"].asLong }
        val linked: Map<Pair<String, String>, Long> = JsonParser.parseString(gz(File(dir, linksFile))).asJsonObject["links"].asJsonArray.map { it.asJsonObject }
            .filter { it["estado"]?.asString == "aplicado" && it["anilistId"] != null }
            .associate { (it["fuente"].asString to it["slug"].asString) to it["anilistId"].asLong }
        var rules = if (rulesFile.isFile) TitleRules.parse(JsonParser.parseString(rulesFile.readText()).asJsonObject["titles"].asString) else TitleRules.EMPTY
        // Importación de las reglas de otro equipo (UserTitles.import): sus ids se traducen a los de aquí por las fichas.
        val importFile = File(System.getenv("REPRO_IMPORT") ?: "")
        if (importFile.isFile) {
            val text = JsonParser.parseString(importFile.readText()).asJsonObject["titles"].asString
            val fichas = JsonParser.parseString(text).asJsonObject["fichas"]?.asJsonObject
            val translated = TitleRules.parse(text).translateIds { key ->
                fichas?.get(key)?.asJsonArray?.mapNotNull { f -> known[f.asJsonArray[0].asString to f.asJsonArray[1].asString]?.toString() }?.distinct()
            }
            val before = rules
            rules = rules.fillFrom(translated)
            println("REPRO import: merges ${before.mergeCount()} -> ${rules.mergeCount()}, splits ${before.splitCount()} -> ${rules.splitCount()}")
        }

        val series = SeriesResolver.resolveSeries(items, rules, { s, slug -> linked[s to slug] }, { s, slug -> known[s to slug] })
        val groups = series.map { m -> m.map { (s, i) -> s.id to i.slug } }
        var next = 9_000_000L
        val assigned = SeriesIds.assign(groups, known) { next++ }
        println("REPRO items=${items.size} known=${known.size} linked=${linked.size} reglas(merges=${rules.mergeCount()}, splits=${rules.splitCount()}) series=${series.size} moves=${assigned.moves.size}")
        println("REPRO moves: " + assigned.moves.entries.take(40).joinToString { "${it.key}->${it.value}" })
        for (w in watch) {
            val g = groups.firstOrNull { grp -> grp.any { it.second == w } } ?: continue
            println("REPRO grupo de «$w»: ${g.size} fichas, ids previos=${g.mapNotNull { known[it] }.distinct()}, anilist=${g.mapNotNull { linked[it] }.distinct()}")
            println("REPRO    " + g.joinToString { "${it.first}:${it.second.take(28)}[${known[it]}/${linked[it]}]" })
        }
    }

}
