package app.kaizen.source

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Lo que la migración de arranque necesita del equipo; en la app lo da el entorno real, en las pruebas un fake. */
internal interface MigrationEnv {
    /** La versión del formato de uniones que ya se migró (0 = ninguna). */
    fun marker(): Int
    fun setMarker(version: Int)

    /** El `titles.json` antiguo (null si no hay) y su fecha de modificación: las decisiones migradas llevan esa marca, no la hora de arranque. */
    fun titlesText(): String?
    fun titlesStamp(): Long

    val rules: RuleStore
    fun fichasBySeries(): Map<Long, List<Pair<String, String>>>
    fun counts(): Pair<Int, Int>
    fun link(fuente: String, slug: String): Long?
    fun year(fuente: String, slug: String): Int?

    /** Escribe los ids de serie nuevos en la tabla de fichas en una sola transacción ([SeriesLedger.apply]). */
    fun apply(groups: List<List<FichaInput>>): Map<Pair<String, String>, Pair<Long, Long>>
    fun reportExists(name: String): Boolean
    fun writeReport(name: String, text: String): Boolean

    /** Deja el fichero antiguo como `titles.json.v1`. */
    fun archiveTitles(): Boolean

    /** Tras confirmar: lo que depende de los ids (la sincronización parte de lo de ahora). */
    fun afterCommit()
    fun log(line: String)
}

/**
 * La migración al formato de uniones por ficha, una sola vez por equipo. Orden (cada paso es idempotente, y la marca va al final de lo que importa):
 *  1. plan puro ([Migration.plan]) con el `titles.json` antiguo y la tabla de fichas de ahora;
 *  2. informe en `backups/` (si ya hay uno de un intento anterior no se pisa: el reintento ve las series ya migradas y todo lo antiguo le parece huérfano);
 *  3. las decisiones a `rules.json` (fusión idempotente, con la marca del fichero antiguo);
 *  4. el agrupado puro con las decisiones y los ids nuevos a la tabla, filas del usuario y progreso incluidos ([SeriesLedger.apply]);
 *  5. la marca, la copia `titles.json.v1` y [MigrationEnv.afterCommit].
 * Si algo falla antes de la marca, la app sigue con lo que haya y lo registra; el siguiente arranque lo reintenta.
 */
internal object MigrationRun {
    const val FORMAT = 2

    sealed class Outcome {
        class Migrated(val counts: MigrationCounts, val summary: String) : Outcome()
        object Skipped : Outcome()
        class Failed(val reason: String) : Outcome()
    }

    fun runIfNeeded(env: MigrationEnv): Outcome {
        if (env.marker() >= FORMAT) return Outcome.Skipped
        return try {
            migrate(env)
        } catch (e: Exception) {
            val reason = e.message ?: e.javaClass.simpleName
            env.log("Migración de uniones: falló antes de la marca, se reintentará en el próximo arranque: $reason")
            Outcome.Failed(reason)
        }
    }

    private fun migrate(env: MigrationEnv): Outcome {
        val stamp = env.titlesStamp()
        val (favorites, records) = env.counts()
        val series = env.fichasBySeries()
        val titles = env.titlesText()
        // Con reglas antiguas y sin fichas (libro o tabla aún sin cargar) todas las reglas parecerían huérfanas: poner la marca las perdería. Se reintenta con las fichas.
        check(titles == null || series.isNotEmpty()) { "hay reglas antiguas pero la tabla de fichas está vacía" }
        val plan = Migration.plan(LegacyState(titles.orEmpty(), series, favorites, records), env::link, stamp, env::year)

        val name = reportName(stamp, env)
        check(env.writeReport(name, report(plan, name))) { "no se pudo escribir el informe $name" }

        // Un fichero de reglas local ilegible no se pisa: `update` devuelve false y se para aquí.
        check(env.rules.update { it.merge(plan.decisions) }) { "no se pudo guardar rules.json" }
        // Lo escrito se vuelve a leer: si algo no quedó (un fichero que no se puede releer), no se sigue con el agrupado a ciegas.
        check(env.rules.load().let { it.merge(plan.decisions) == it }) { "rules.json no contiene las decisiones migradas" }

        val fichas = series.values.flatten().distinct().map { FichaInput(it.first, it.second, env.year(it.first, it.second)) }
        val groups = Partition.of(fichas, env::link, env.rules.load())
        env.apply(groups)

        env.setMarker(FORMAT)
        // La marca ya está puesta: lo que depende de los ids nuevos se hace aunque la copia del fichero antiguo falle (eso es solo un aviso).
        env.afterCommit()
        if (env.titlesText() != null && !env.archiveTitles()) env.log("Migración de uniones: no se pudo guardar titles.json.v1; el fichero antiguo se queda donde estaba")

        val c = plan.counts
        val summary = "Migración de uniones: ${c.seriesBefore} series antes, ${c.seriesAfter} después; ${c.separarDecisions} separaciones, ${c.unirDecisions} uniones y ${c.portadaDecisions} portadas; " +
            "${plan.orphanRules.size} reglas huérfanas sin ficha viva (${c.orphanKeys} claves) que no se aplican; ${plan.dropped.size} series antiguas ya no se juntan (ver el informe $name)"
        env.log(summary)
        return Outcome.Migrated(c, summary)
    }

    private fun reportName(stamp: Long, env: MigrationEnv): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(stamp))
        val base = "migracion-uniones-$day"
        return if (env.reportExists("$base.json")) "$base-reintento.json" else "$base.json"
    }

    private fun report(plan: MigrationPlan, name: String): String {
        val c = plan.counts
        fun f(p: Pair<String, String>) = "${p.first}:${p.second}"
        return JSONObject()
            .put("report", name)
            .put("counts", JSONObject()
                .put("favorites", c.favorites).put("records", c.records).put("splitsLegacy", c.splitsLegacy).put("separarDecisions", c.separarDecisions)
                .put("mergeGroupsRaw", c.mergeGroupsRaw).put("mergeGroups", c.mergeGroups).put("unirDecisions", c.unirDecisions)
                .put("coversLegacy", c.coversLegacy).put("portadaDecisions", c.portadaDecisions).put("orphanKeys", c.orphanKeys)
                .put("seriesBefore", c.seriesBefore).put("seriesAfter", c.seriesAfter))
            .put("orphanRules", JSONArray(plan.orphanRules))
            .put("dropped", JSONArray(plan.dropped.map { d -> JSONObject().put("oldSeriesId", d.oldSeriesId).put("groups", JSONArray(d.groups.map { g -> JSONArray(g.map(::f)) })) }))
            .toString(1)
    }
}
