package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** La migración de arranque: una sola vez, todo o nada en la base, con marca, informe y copia del fichero antiguo. */
class MigrationRunTest {
    private val stamp = 1_800_000_000_000L

    private val titles = """{"version":2,"covers":{"1":"https://x/uno.jpg","99":"https://x/muerta.jpg"},
        "merges":[["1","2"]],"splits":[["3","4"],["1","99"]]}"""

    private val old = mapOf(
        1L to listOf("a" to "x1", "b" to "x1"), 2L to listOf("a" to "y"), 3L to listOf("c" to "z"), 4L to listOf("c" to "w")
    )

    private class FakeEnv(dir: File, var titlesText: String?, var series: Map<Long, List<Pair<String, String>>>, val stamp: Long) : MigrationEnv {
        var markerValue = 0
        var failApply = false
        var failMarker = false
        var titlesError: Throwable? = null
        var archiveOk = true
        var applied = 0
        var archived = false
        var rebased = 0
        val reports = mutableMapOf<String, String>()
        val logs = mutableListOf<String>()
        var lastGroups: List<List<FichaInput>> = emptyList()
        override val rules = RuleStore({ File(dir, "rules.json") }, { stamp + 5 }, "shield")

        override fun marker() = markerValue
        override fun setMarker(version: Int) { check(!failMarker) { "no se pudo guardar la marca" }; markerValue = version }
        override fun titlesText() = titlesError?.let { throw it } ?: titlesText
        override fun titlesStamp() = stamp
        override fun fichasBySeries() = series
        override fun counts() = 303 to 6765
        override fun link(fuente: String, slug: String): Long? = null
        override fun year(fuente: String, slug: String): Int? = null
        override fun apply(groups: List<List<FichaInput>>): Map<Pair<String, String>, Pair<Long, Long>> {
            check(!failApply) { "la base de datos fallo" }
            applied++
            lastGroups = groups
            // La tabla pasa a los ids nuevos, como haria SeriesLedger.apply.
            series = groups.associate { g -> g.minOf { FichaId.of(it.fuente, it.slug) } to g.map { it.fuente to it.slug } }
            return emptyMap()
        }
        override fun reportExists(name: String) = name in reports
        override fun writeReport(name: String, text: String) = true.also { reports[name] = text }
        override fun archiveTitles() = archiveOk.also { if (it) { archived = true; titlesText = null } }
        override fun afterCommit() { rebased++ }
        override fun log(line: String) { logs += line }
    }

    private fun env(titlesText: String? = titles, series: Map<Long, List<Pair<String, String>>> = old) =
        FakeEnv(java.nio.file.Files.createTempDirectory("mig").toFile().also { it.deleteOnExit() }, titlesText, series, stamp)

    @Test
    fun `el exito deja las reglas, los ids, la marca, el informe y la copia del fichero antiguo`() {
        val e = env()
        val outcome = MigrationRun.runIfNeeded(e)
        assertTrue(outcome is MigrationRun.Outcome.Migrated)
        outcome as MigrationRun.Outcome.Migrated
        assertEquals(2, e.markerValue)
        assertEquals(1, e.applied)
        assertTrue(e.archived)
        assertEquals(1, e.rebased)
        assertEquals(1, e.reports.size)
        assertTrue(e.rules.load().active().isNotEmpty())
        assertEquals(2, outcome.counts.splitsLegacy)
        // Las decisiones llevan la marca del fichero antiguo, no la hora de arranque.
        assertTrue(e.rules.load().active().all { it.at == stamp })
        // El agrupado final respeta las separaciones: z y w no se juntan.
        assertTrue(e.lastGroups.none { g -> g.any { it.slug == "z" } && g.any { it.slug == "w" } })
    }

    @Test
    fun `la linea de registro resume las reglas huerfanas`() {
        val e = env()
        MigrationRun.runIfNeeded(e)
        val line = e.logs.single { it.contains("huérfanas") }
        assertTrue(line, line.contains("2 reglas huérfanas") || line.contains("2 reglas"))
        assertTrue(e.logs.any { it.contains("Migración de uniones") })
    }

    @Test
    fun `el informe lleva conteos, uniones que desaparecen y reglas huerfanas`() {
        val e = env(series = old + (5L to listOf("a" to "p", "b" to "q")))
        MigrationRun.runIfNeeded(e)
        val report = e.reports.values.single()
        assertTrue(report.contains("\"orphanRules\""))
        assertTrue(report.contains("\"dropped\""))
        assertTrue(report.contains("a:p"))
        assertTrue(report.contains("\"counts\""))
    }

    @Test
    fun `si la base falla no hay marca ni se toca el fichero antiguo, y el siguiente arranque lo termina`() {
        val e = env()
        e.failApply = true
        val first = MigrationRun.runIfNeeded(e)
        assertTrue(first is MigrationRun.Outcome.Failed)
        assertEquals(0, e.markerValue)
        assertFalse(e.archived)
        assertEquals(0, e.rebased)
        assertTrue(e.logs.any { it.contains("la base de datos fallo") })
        // Siguiente arranque, ya sin el fallo.
        e.failApply = false
        val second = MigrationRun.runIfNeeded(e)
        assertTrue(second is MigrationRun.Outcome.Migrated)
        assertEquals(2, e.markerValue)
        assertTrue(e.archived)
    }

    @Test
    fun `un segundo arranque con la marca puesta no hace nada`() {
        val e = env()
        MigrationRun.runIfNeeded(e)
        val rulesBefore = e.rules.load()
        val reports = e.reports.size
        val applied = e.applied
        val again = MigrationRun.runIfNeeded(e)
        assertEquals(MigrationRun.Outcome.Skipped, again)
        assertEquals(rulesBefore, e.rules.load())
        assertEquals(reports, e.reports.size)
        assertEquals(applied, e.applied)
        assertEquals(1, e.rebased)
    }

    @Test
    fun `si cae la marca despues de escribir la base el reintento no estropea nada`() {
        val e = env()
        e.failMarker = true
        assertTrue(MigrationRun.runIfNeeded(e) is MigrationRun.Outcome.Failed)
        val rulesAfterFirst = e.rules.load()
        val firstReport = e.reports.values.single()
        // La tabla ya tiene los ids nuevos (series reasignadas) y el fichero antiguo sigue: todo lo antiguo parece huerfano.
        e.failMarker = false
        assertTrue(MigrationRun.runIfNeeded(e) is MigrationRun.Outcome.Migrated)
        assertEquals(rulesAfterFirst, e.rules.load())
        assertEquals(2, e.markerValue)
        // El informe bueno del primer intento no se pisa.
        assertTrue(e.reports.values.contains(firstReport))
        assertEquals(2, e.reports.size)
    }

    @Test
    fun `una instalacion sin fichero antiguo ni reglas tambien se marca y migra los ids`() {
        val e = env(titlesText = null)
        val outcome = MigrationRun.runIfNeeded(e)
        assertTrue(outcome is MigrationRun.Outcome.Migrated)
        assertEquals(2, e.markerValue)
        assertEquals(1, e.applied)
        assertFalse(e.archived)
        assertTrue(e.rules.load().active().isEmpty())
    }

    @Test
    fun `un fichero de reglas local ilegible hace fallar sin marcar ni tocar la base`() {
        val dir = java.nio.file.Files.createTempDirectory("mig2").toFile().also { it.deleteOnExit() }
        File(dir, "rules.json").writeText("basura")
        val bad = FakeEnv(dir, titles, old, stamp)
        assertTrue(MigrationRun.runIfNeeded(bad) is MigrationRun.Outcome.Failed)
        assertEquals(0, bad.markerValue)
        assertEquals(0, bad.applied)
        assertEquals("basura", File(dir, "rules.json").readText())
    }
    @Test
    fun `una separacion entre dos series grandes supera el tope de los ficheros ajenos y la migracion sigue sana`() {
        // 150 x 150 fichas = 22 500 decisiones de separar (el tope de un fichero AJENO es 20 000): el fichero local tiene que poder guardarlas y releerlas.
        val left = (1..150).map { "a" to "izq-$it" }
        val right = (1..150).map { "b" to "der-$it" }
        val e = env(titlesText = """{"version":2,"splits":[["1","2"]]}""", series = mapOf(1L to left, 2L to right))
        val outcome = MigrationRun.runIfNeeded(e)
        assertTrue(outcome.toString(), outcome is MigrationRun.Outcome.Migrated)
        assertEquals(22_500, e.rules.load().size)
        assertEquals(2, e.markerValue)
        // El agrupado final respeta todas: ningun grupo mezcla un lado con el otro.
        assertTrue(e.lastGroups.none { g -> g.any { it.fuente == "a" } && g.any { it.fuente == "b" } })
    }

    @Test
    fun `si la copia del fichero antiguo falla la migracion termina igual y avisa`() {
        val e = env()
        e.archiveOk = false
        val outcome = MigrationRun.runIfNeeded(e)
        assertTrue(outcome is MigrationRun.Outcome.Migrated)
        assertEquals(2, e.markerValue)
        assertEquals(1, e.rebased)
        assertTrue(e.logs.any { it.contains("titles.json.v1") })
        assertEquals(MigrationRun.Outcome.Skipped, MigrationRun.runIfNeeded(e))
    }

    @Test
    fun `un titles json que existe y no se puede leer no se toma por sin reglas ni marca ni base y el siguiente arranque lo reintenta`() {
        val e = env()
        e.titlesError = java.io.IOException("ilegible")
        assertTrue(MigrationRun.runIfNeeded(e) is MigrationRun.Outcome.Failed)
        assertEquals(0, e.markerValue)
        assertEquals(0, e.applied)
        e.titlesError = null
        assertTrue(MigrationRun.runIfNeeded(e) is MigrationRun.Outcome.Migrated)
        assertEquals(2, e.markerValue)
    }

    @Test
    fun `con reglas antiguas y la tabla de fichas vacia no se marca ni se archiva y el siguiente arranque lo reintenta con las fichas`() {
        val e = env(series = emptyMap())
        assertTrue(MigrationRun.runIfNeeded(e) is MigrationRun.Outcome.Failed)
        assertEquals(0, e.markerValue)
        assertEquals(0, e.applied)
        assertFalse(e.archived)
        e.series = old
        assertTrue(MigrationRun.runIfNeeded(e) is MigrationRun.Outcome.Migrated)
        assertEquals(2, e.markerValue)
    }

    @Test
    fun `sin reglas antiguas y con la tabla vacia (instalacion limpia) se marca igual`() {
        val e = env(titlesText = null, series = emptyMap())
        assertTrue(MigrationRun.runIfNeeded(e) is MigrationRun.Outcome.Migrated)
        assertEquals(2, e.markerValue)
    }
}
