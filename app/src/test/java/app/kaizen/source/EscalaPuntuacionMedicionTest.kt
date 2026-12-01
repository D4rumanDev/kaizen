package app.kaizen.source

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.util.Base64
import java.util.zip.GZIPInputStream
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Medición (solo lectura, no es una prueba de comportamiento): cuánto cambiaría la puntuación del emparejado con una escala que empieza en 1 y solo resta
 * (sin los bonos de +0,03 por temporada, año y formato). Parte de los enlaces de una copia de la tele y de las fichas de AniList exportadas con
 * `node tools/tv.js export-fichas`; recalcula cada enlace con el emparejador real y comprueba antes que reproduce la puntuación guardada.
 *
 * Variables: `REPRO_LINKS_FILE` (anilist-links.json.gz de una copia), `REPRO_FICHAS` (fichas-anilist-*.jsonl.gz) y `REPRO_OUT` (carpeta de salida).
 * Sin ellas la prueba se omite. Las constantes de penalización son copia de las privadas de `AnilistMatcher`: si cambian allí, esta medición lo dirá
 * (la comprobación de reproducción fallaría).
 */
class EscalaPuntuacionMedicionTest {
    private fun gz(f: File) = GZIPInputStream(f.inputStream()).use { String(it.readBytes(), Charsets.UTF_8) }

    private fun candidates(f: File): Map<Long, AnilistMatcher.Candidate> {
        val out = HashMap<Long, AnilistMatcher.Candidate>()
        gz(f).lineSequence().drop(1).filter { it.startsWith("{") }.forEach { line ->
            val row = JsonParser.parseString(line).asJsonObject
            if (!row.has("json") || row.get("json").isJsonNull) return@forEach
            val id = row.get("anilistId")?.takeIf { !it.isJsonNull }?.asLong ?: return@forEach
            val media = JsonParser.parseString(gz2(row.get("json").asString)).asJsonObject
            val title = media.get("title")?.takeIf { it.isJsonObject }?.asJsonObject
            fun s(o: JsonObject?, k: String) = o?.get(k)?.takeIf { !it.isJsonNull }?.asString
            val year = media.get("seasonYear")?.takeIf { !it.isJsonNull }?.asInt
                ?: media.get("startDate")?.takeIf { it.isJsonObject }?.asJsonObject?.get("year")?.takeIf { !it.isJsonNull }?.asInt
            val syn = media.get("synonyms")?.takeIf { it.isJsonArray }?.asJsonArray.orEmpty().mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString }
            out[id] = AnilistMatcher.Candidate(id, s(media, "format"), s(title, "romaji"), s(title, "english"), s(title, "native"), syn, year)
        }
        return out
    }

    private fun gz2(b64: String): String = GZIPInputStream(Base64.getDecoder().decode(b64).inputStream()).use { String(it.readBytes(), Charsets.UTF_8) }

    /** La puntuación de [AnilistMatcher] reescrita con [bonus] para temporada, año y formato (0 = escala que solo resta). */
    private fun score(title: String, c: AnilistMatcher.Candidate, bonus: Double): Double {
        val want = AnilistMatcher.split(title)
        var best: Double? = null
        for (name in c.names) {
            val parts = AnilistMatcher.split(AnilistMatcher.normalize(name))
            var sim = AnilistMatcher.wordSimilarity(want.words, parts.words)
            sim += if (parts.season == want.season) bonus else -0.25
            val candidateYear = parts.year ?: c.year
            if (want.year != null && candidateYear != null) sim += if (kotlin.math.abs(candidateYear - want.year!!) <= 1) bonus else -0.4
            if (want.format != null) {
                sim += when (AnilistCompare.format(want.format, c.format)) {
                    Match.SAME -> bonus
                    Match.CLOSE -> if (want.format == "ONA") -0.15 else bonus
                    Match.UNKNOWN -> 0.0
                    Match.DIFFERENT -> -0.15
                }
            }
            if (best == null || sim > best) best = sim
        }
        return best ?: 0.0
    }

    @Test
    fun `mide la escala que solo resta frente a la actual`() {
        val linksFile = System.getenv("REPRO_LINKS_FILE"); val fichasFile = System.getenv("REPRO_FICHAS"); val outDir = System.getenv("REPRO_OUT")
        assumeTrue(linksFile != null && fichasFile != null && outDir != null)
        val cands = candidates(File(fichasFile!!))
        val links = JsonParser.parseString(gz(File(linksFile!!))).asJsonObject["links"].asJsonArray.map { it.asJsonObject }
        println("MEDIDA fichas de AniList=${cands.size} enlaces=${links.size}")

        val rows = StringBuilder("fuente;slug;anilistId;nivel;estado;origen;guardada;actual;sinBonos;titulo\n")
        var compared = 0; var reproduced = 0; var selfOk = 0; var noCandidate = 0; var noScore = 0
        val byLevel = HashMap<String, MutableList<Triple<Double, Double, Double>>>()
        for (l in links) {
            val id = l.get("anilistId")?.takeIf { !it.isJsonNull }?.asLong
            val stored = l.get("puntuacion")?.takeIf { !it.isJsonNull }?.asDouble
            if (id == null) continue
            val c = cands[id]; if (c == null) { noCandidate++; continue }
            if (stored == null) { noScore++; continue }
            val slug = l.get("slug").asString
            val title = AnilistLinkCheck.slugTitle(slug)
            val now = AnilistMatcher.score(title, c)
            val mine = score(title, c, 0.03)
            val without = score(title, c, 0.0)
            compared++
            if (kotlin.math.abs(now - stored) < 0.0051) reproduced++
            if (kotlin.math.abs(now - mine) < 1e-9) selfOk++
            val level = l.get("nivel").asString
            byLevel.getOrPut(level) { ArrayList() }.add(Triple(stored, now, without))
            rows.append("${l.get("fuente").asString};$slug;$id;$level;${l.get("estado").asString};${l.get("origen").asString};$stored;${"%.3f".format(now)};${"%.3f".format(without)};${c.romaji ?: c.english ?: ""}\n".replace(',', '.'))
        }
        println("MEDIDA enlaces con ficha y puntuacion=$compared sin ficha de AniList=$noCandidate sin puntuacion=$noScore")
        println("MEDIDA reproduce la puntuacion guardada (±0,005): $reproduced de $compared; reescritura propia igual al emparejador: $selfOk de $compared")
        File(outDir!!).mkdirs()
        File(outDir, "escala-puntuacion.csv").writeText(rows.toString(), Charsets.UTF_8)

        fun bucket(x: Double) = when { x >= 1.0 - 1e-9 -> "1,00"; x >= 0.97 -> "0,97-0,99"; x >= 0.95 -> "0,95-0,96"; x >= 0.85 -> "0,85-0,94"; x >= 0.1 -> "0,10-0,84"; else -> "<0,10" }
        for ((level, list) in byLevel.toSortedMap()) {
            val now = list.groupingBy { bucket(it.second) }.eachCount().toSortedMap()
            val sin = list.groupingBy { bucket(it.third) }.eachCount().toSortedMap()
            println("MEDIDA nivel=$level total=${list.size} actual=$now sinBonos=$sin")
        }
    }
}
