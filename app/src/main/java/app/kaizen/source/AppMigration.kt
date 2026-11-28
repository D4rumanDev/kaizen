package app.kaizen.source

import app.kaizen.App
import app.kaizen.commons.DebugLog
import app.kaizen.commons.KaizenBackup
import app.kaizen.commons.KaizenStore
import app.kaizen.commons.logError
import app.kaizen.commons.sync.SyncManager
import app.kaizen.database.CacheDB
import app.kaizen.database.UserDB
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * La migración de arranque a las uniones por ficha ([MigrationRun]) con lo real de la app: el `titles.json` antiguo, la tabla de fichas, `rules.json`,
 * la carpeta `backups/` para el informe y la marca en las preferencias. Llamar desde un hilo de fondo, con el libro de series ya cargado.
 */
internal object AppMigration {
    private const val PREFS = "kaizen_repairs"
    private const val MARKER = "uniones_formato"
    private const val TITLES = "titles.json"

    fun run(): MigrationRun.Outcome = MigrationRun.runIfNeeded(Env)

    private object Env : MigrationEnv {
        private val prefs get() = KaizenStore.prefs(PREFS)
        private val titles get() = File(App.context.filesDir, TITLES)

        private val catalogYears: Map<Pair<String, String>, Int?> by lazy {
            runCatching { CacheDB.INSTANCE.catalogDao().allLinks().associate { (it.sourceId to it.slug) to it.year } }.onFailure(::logError).getOrDefault(emptyMap())
        }
        private val links: Map<Pair<String, String>, Long> by lazy { CatalogBuilder.appliedAnilistLinks() }

        override fun marker() = prefs.getInt(MARKER, 0)

        // `commit`, no `apply`: la marca tiene que estar en disco antes de seguir.
        override fun setMarker(version: Int) { check(prefs.edit().putInt(MARKER, version).commit()) { "no se pudo guardar la marca" } }

        // Sin fichero es «sin reglas antiguas»; un fichero que existe y no se lee lanza: migrar sin sus reglas y poner la marca las perdería.
        override fun titlesText(): String? = titles.takeIf { it.isFile }?.readText()

        override fun titlesStamp(): Long = titles.takeIf { it.isFile }?.lastModified()?.takeIf { it > 0 } ?: System.currentTimeMillis()

        override val rules: RuleStore get() = UserRules.store

        override fun fichasBySeries(): Map<Long, List<Pair<String, String>>> = SeriesLedger.seriesFichas()

        override fun counts(): Pair<Int, Int> = UserDB.INSTANCE.favoriteAV1DAO().count to UserDB.INSTANCE.recordAV1DAO().count

        override fun link(fuente: String, slug: String): Long? = links[fuente to slug]

        override fun year(fuente: String, slug: String): Int? = catalogYears[fuente to slug]

        override fun apply(groups: List<List<FichaInput>>) = SeriesLedger.apply(groups)

        private val reports get() = KaizenBackup.directory.also { it.mkdirs() }

        override fun reportExists(name: String) = File(reports, name).isFile

        override fun writeReport(name: String, text: String): Boolean = runCatching {
            val target = File(reports, name)
            val temp = File(reports, "$name.tmp")
            temp.writeText(text)
            check(temp.renameTo(target)) { "no se pudo renombrar el informe" }
        }.onFailure(::logError).isSuccess

        override fun archiveTitles(): Boolean = runCatching {
            val target = File(titles.parentFile, "$TITLES.v1")
            if (!titles.renameTo(target)) { titles.copyTo(target, overwrite = true); check(titles.delete()) { "no se pudo retirar $TITLES" } }
        }.onFailure(::logError).isSuccess

        override fun afterCommit() {
            // La sincronización parte de lo de ahora y el progreso que quedara a medias se termina.
            runCatching { runBlocking { SyncManager.rebase() } }.onFailure(::logError)
            runCatching { SeriesLedger.resumePendingProgress() }.onFailure(::logError)
        }

        override fun log(line: String) { DebugLog.info("Series", line) }
    }
}
