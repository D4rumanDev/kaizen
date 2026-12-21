package app.kaizen.source

import app.kaizen.commons.DebugLog
import app.kaizen.commons.logError
import app.kaizen.commons.runCatchingCoop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lo que dicen las webs de una serie dudosa, juntado de las fichas que respondieron. Lo usan la pantalla de revisión ([app.kaizen.tv.settings.PendingTab]) y
 * [AnilistAutoRunner] (ADB): los dos juzgan con el mismo código, no con dos copias.
 */
internal class LocalFacts(
    /** Ya respondieron (o fallaron) todas las fichas consultadas. */
    val done: Boolean,
    val episodes: Int?, val airing: Boolean?, val genres: Collection<String>, val studio: String?, val format: String?,
    val mal: Long?, val duration: Int?, val names: List<String>, val year: Int?
) {
    companion object {
        fun of(local: Catalog.Pick?, done: Boolean, facts: List<Catalog.SourceFacts>) = LocalFacts(
            done = done,
            episodes = facts.mapNotNull { it.episodes }.maxOrNull(),
            airing = facts.takeIf { it.isNotEmpty() }?.any { it.airing },
            genres = GenreNames.anilistSet(facts.flatMap { it.genres }),
            studio = facts.firstNotNullOfOrNull { it.studio },
            format = facts.firstNotNullOfOrNull { it.formato },
            mal = facts.firstNotNullOfOrNull { it.idMal },
            // Las webs que no dan la duración la dejan vacía: sin dato no se compara.
            duration = facts.firstNotNullOfOrNull { it.duration },
            names = facts.flatMap { it.names }.distinct(),
            // El año del catálogo y, si no lo trae, el de las fichas (el más antiguo).
            year = local?.year ?: facts.mapNotNull { it.year }.minOrNull()
        )
    }
}

/** Una ficha que ya está enlazada al anime que se propone, con el nombre con que se la conoce (el del catálogo o, sin él, el de su slug) y su carátula si la tiene. */
internal class LinkedFicha(val source: String, val slug: String, val name: String, val cover: String? = null)

/** Una carátula de referencia con la que se compara la de la web (y que la pantalla deja ver): la de AniList o la de una ficha ya enlazada; [label] dice de quién es. */
internal class CoverAnchor(val label: String, val url: String)

/** El juicio sobre una serie dudosa y su candidato de AniList. */
internal class Judgement(
    val localName: String, val titleScore: Double?, val compared: AnilistCompare.Compared,
    /** El nombre de la serie frente a los de las fichas ya enlazadas a ese anime ([AnilistCompare.linked]). */
    val linked: Match,
    /** El candidato ya no se parece al título (se guardó con un matcher anterior): se descarta sin más. */
    val discard: Boolean,
    /** Qué hacer sin preguntar; null mientras falten datos (la serie del catálogo o las fichas de las webs). */
    val verdict: AnilistCompare.Auto?
)

/** Qué se hace con una serie dudosa tras juzgarla. */
internal enum class AutoOutcome {
    ACCEPT, DISCARD, ASK, NO_DATA;

    companion object {
        /** Del juicio a la decisión: un candidato que ya no se parece al título o un rechazo claro se descarta; una aceptación clara se acepta; lo demás lo decide una persona. */
        fun of(discard: Boolean, verdict: AnilistCompare.Auto?): AutoOutcome = when {
            discard || verdict == AnilistCompare.Auto.REJECT -> DISCARD
            verdict == AnilistCompare.Auto.ACCEPT -> ACCEPT
            else -> ASK
        }

        /** Ejecuta [outcome]: solo con [apply] escribe (acepta o descarta); sin él, la prueba solo cuenta. Devuelve [outcome]. */
        suspend fun resolve(outcome: AutoOutcome, apply: Boolean, accept: suspend () -> Unit, discard: suspend () -> Unit): AutoOutcome {
            if (apply) when (outcome) {
                ACCEPT -> accept()
                DISCARD -> discard()
                else -> Unit
            }
            return outcome
        }
    }
}

internal object AnilistAutoReview {
    /** Cuántas fichas de una serie se consultan como mucho para juntar sus datos. */
    private const val MAX_FACTS = 4

    /**
     * Lo que dicen las fichas de las webs de [series]: solo las webs activas (una desactivada no se consulta) y a lo sumo [MAX_FACTS], las que no responden se omiten. Único
     * sitio donde se juntan: la pantalla de dudas y el barrido por ADB comparan con los mismos datos.
     */
    suspend fun collectFacts(series: PendingSeries): List<Catalog.SourceFacts> {
        val active = AnimeSources.selected.map { it.id }.toSet()
        return coroutineScope {
            series.fichas.filter { (source, _) -> source in active }.take(MAX_FACTS).map { (source, slug) -> async { runCatchingCoop { Catalog.facts(source, slug) }.getOrNull() } }.awaitAll()
        }.filterNotNull()
    }

    /** Las fichas ya enlazadas al anime que propone [series] (de otras series, de fuentes activas) con su nombre: se enseñan y sus nombres cuentan como nombres del anime. Único sitio donde se juntan. */
    suspend fun collectLinked(series: PendingSeries): List<LinkedFicha> = withContext(Dispatchers.IO) {
        val fichas = AnilistReviewRepository.linkedTo(series)
        val picks = Catalog.picksOfFichas(fichas)
        fichas.map { (source, slug) ->
            val pick = picks[source to slug]
            LinkedFicha(source, slug, pick?.name?.takeIf { it.isNotBlank() } ?: titleFromSlug(slug),
                pick?.covers?.firstOrNull() ?: AnimeSources.of(source).coverUrl(AnimeIds.forSlug(slug, source), slug))
        }
    }

    /** Cuántas carátulas de fichas enlazadas se usan como referencia como mucho (cada una es una imagen que bajar). */
    private const val MAX_LINKED_COVERS = 3

    /** Las carátulas de referencia: primero la de AniList y después las de las fichas ya enlazadas (sin repetir imagen). Las compara [measureCover] y las pasa la pantalla con el mando. */
    fun coverAnchors(candidate: FichaData?, linked: List<LinkedFicha>, sourceName: (String) -> String = { AnimeSources.of(it).name }): List<CoverAnchor> =
        (listOfNotNull(candidate?.portada?.let { CoverAnchor("AniList", it) }) + linked.mapNotNull { f -> f.cover?.let { CoverAnchor("${sourceName(f.source)} · ${f.name}", it) } })
            .distinctBy { it.url }.take(1 + MAX_LINKED_COVERS)

    /** La carátula de la web (la del catálogo o, sin ella, la de las propias fichas) frente a la del candidato: el mismo cálculo en la pantalla y en el barrido. */
    suspend fun measureCover(local: Catalog.Pick?, fichas: List<Pair<String, String>>, anchors: List<CoverAnchor>): CoverMatch.Result =
        CoverMatch.measure(app.kaizen.App.context, local?.covers ?: Catalog.coversOfFichas(fichas), anchors.map { it.url })

    /**
     * El veredicto de [compared]. Con la serie en el catálogo, el que dice la comparación. Sin ella (su nombre sale del slug y no hay carátula guardada) solo se acepta lo perfecto:
     * parecido 100 % con año y episodios iguales (lo exige [AnilistCompare.auto]); se descarta solo con el rechazo de la comparación y al menos dos datos duros distintos
     * (año, episodios, formato, id MAL): con el nombre sacado del slug un solo dato en contra no basta.
     */
    fun verdictOf(inCatalog: Boolean, compared: AnilistCompare.Compared): AnilistCompare.Auto? {
        val auto = compared.auto ?: return null
        if (inCatalog) return auto
        return when {
            auto == AnilistCompare.Auto.ACCEPT && (compared.overall ?: 0.0) >= 1.0 - 1e-9 -> auto
            auto == AnilistCompare.Auto.REJECT && AnilistCompare.hardDifferences(compared.year, compared.episodes, compared.format, compared.mal) >= 2 -> auto
            else -> AnilistCompare.Auto.ASK
        }
    }

    /** Único sitio donde se compara una serie dudosa con su candidato; la pantalla pinta el resultado y ADB lo aplica. */
    fun judge(first: Pair<String, String>, local: Catalog.Pick?, facts: LocalFacts, candidate: FichaData?, cover: Match = Match.UNKNOWN, coverPenalty: Double = 0.0, linked: List<LinkedFicha> = emptyList()): Judgement {
        val localName = local?.name ?: titleFromSlug(first.second)
        // Los nombres de las fichas ya enlazadas a ese anime valen como nombres suyos (con el mismo matcher: la temporada que no cuadra sigue restando).
        val linkedNames = linked.map { it.name }
        val titleScore = AnilistCompare.titleScore(localName, candidate, linkedNames)
        val discard = local != null && candidate != null && titleScore != null && titleScore < AnilistMatcher.DUDOSO_FROM
        val compared = AnilistCompare.compare(candidate, titleScore, facts.year, facts.episodes, facts.genres, facts.airing, facts.studio, facts.format ?: AnilistCompare.titleFormat(localName), facts.mal, facts.names, facts.duration, AnilistCompare.titleSimilarity(localName, candidate, extraNames = linkedNames), AnilistCompare.titleSimilarity(localName, candidate, capped = false, extraNames = linkedNames), cover, coverPenalty)
        return Judgement(localName, titleScore, compared, AnilistCompare.linked(localName, linkedNames), discard, if (facts.done) verdictOf(local != null, compared) else null)
    }
}

/** Ejecuta dos lecturas independientes en el mismo ciclo de vida; ambas se cancelan si falla la otra. */
internal suspend fun <A, B> parallelPair(first: suspend () -> A, second: suspend () -> B): Pair<A, B> = coroutineScope {
    val firstTask = async { first() }
    val secondTask = async { second() }
    firstTask.await() to secondTask.await()
}

/**
 * Recorre las series dudosas con AniList sin pantalla (acción ADB `ANILIST_AUTO`) y resuelve las claras con el mismo juicio que la revisión:
 * acepta las que lo piden ([AnilistCompare.Auto.ACCEPT]), descarta las que no ([AnilistCompare.Auto.REJECT] o un candidato que ya no se parece al título) y
 * deja para una persona las demás. **Por defecto solo cuenta** (no escribe enlaces ni decisiones; solo la caché de respuestas de las webs, como la pantalla); con `apply` hace antes una
 * copia, guarda los enlaces y, al acabar, reagrupa el catálogo.
 * Una serie a la vez, con el ritmo de AniList y de las webs: tarda lo que tarde la pantalla en recorrerlas, pero sin nadie delante.
 */
internal object AnilistAutoRunner {
    data class Progress(
        val running: Boolean = false, val apply: Boolean = false, val total: Int = 0, val done: Int = 0,
        val accepted: Int = 0, val discarded: Int = 0, val ask: Int = 0, val noData: Int = 0, val startedAt: Long = 0L, val finishedAt: Long = 0L
    ) {
        /** Cuenta una serie más con su resultado (null: falló al evaluarla, cuenta como sin datos). */
        fun counted(outcome: AutoOutcome?) = copy(
            done = done + 1,
            accepted = accepted + if (outcome == AutoOutcome.ACCEPT) 1 else 0,
            discarded = discarded + if (outcome == AutoOutcome.DISCARD) 1 else 0,
            ask = ask + if (outcome == AutoOutcome.ASK) 1 else 0,
            noData = noData + if (outcome == null || outcome == AutoOutcome.NO_DATA) 1 else 0
        )

        val line: String
            get() = "estado=${if (running) "en curso" else if (finishedAt > 0) "terminado" else "parado"} modo=${if (apply) "aplicando" else "prueba (no escribe)"} " +
                "total=$total hechas=$done aceptarian=$accepted descartarian=$discarded preguntarian=$ask sin_datos=$noData"
    }

    private val SWEEP_BACKUP_EVERY = kotlin.time.Duration.parse("24h")

    @Volatile var progress = Progress()
        private set

    @Synchronized fun start(apply: Boolean, limit: Int): Boolean {
        if (progress.running) return false
        progress = Progress(running = true, apply = apply, startedAt = System.currentTimeMillis())
        app.kaizen.commons.AppScope.launch(Dispatchers.IO + app.kaizen.commons.RequestCounter.Background) { run(apply, limit, backup = apply) }
        return true
    }

    /**
     * El mismo juicio que la pantalla de dudas, hecho por el emparejado de fondo tras cada pasada: acepta y descarta las claras y deja las dudosas para una persona, así la cola
     * que se enseña es la real. Hace una copia previa como mucho una vez al día (en la pantalla, que escribe lo mismo, no se hace). Sin efecto si ya hay una revisión en marcha.
     * Se detiene en cuanto [canRun] da false; [onStep] recibe (hechas, total). Devuelve false si ya había otra revisión en marcha (no hace nada). Reagrupa el catálogo al acabar si aceptó alguna.
     */
    suspend fun sweep(canRun: () -> Boolean, onStep: (Int, Int) -> Unit): Boolean {
        synchronized(this) {
            if (progress.running) return false
            progress = Progress(running = true, apply = true, startedAt = System.currentTimeMillis())
        }
        // Una copia como «Crear copia» como mucho al día: lo que acepta o descarta el barrido sin nadie delante se puede deshacer con ella.
        // La marca de «ya hay copia de hoy» la pone [run] solo cuando la copia se hizo: si falla, el próximo barrido lo vuelve a intentar.
        val backup = System.currentTimeMillis() - app.kaizen.commons.KaizenSettings.anilistSweepBackupAt >= SWEEP_BACKUP_EVERY.inWholeMilliseconds
        run(apply = true, limit = Int.MAX_VALUE, backup = backup, canRun = canRun, onStep = onStep)
        return true
    }

    private suspend fun run(apply: Boolean, limit: Int, backup: Boolean, canRun: () -> Boolean = { true }, onStep: (Int, Int) -> Unit = { _, _ -> }) {
        try {
            // Aplicar escribe enlaces y reagrupa el catálogo: antes, una copia nueva (la misma que «Crear copia»). Primero la copia (antes incluso de las adopciones de pending): si falla, no se escribe nada.
            if (backup) {
                val (file, summary) = app.kaizen.commons.KaizenBackup.export()
                DebugLog.info("AniList", "Copia antes de aplicar: ${file.name} ($summary)")
                app.kaizen.commons.KaizenSettings.anilistSweepBackupAt = System.currentTimeMillis()
            }
            // La prueba no escribe nada: ni siquiera enlaza las de un anime ya confirmado, que sí hace la pantalla al abrirse.
            val pending = AnilistReviewRepository.pending(adopt = apply).take(limit)
            progress = progress.copy(total = pending.size)
            DebugLog.info("AniList", "Revisión por ADB (${if (apply) "aplicando" else "prueba"}): ${pending.size} series dudosas")
            for (series in pending) {
                if (!canRun()) break
                val outcome = runCatchingCoop { evaluate(series, apply) }.onFailure(::logError).getOrNull()
                progress = progress.counted(outcome)
                onStep(progress.done, pending.size)
            }
            DebugLog.info("AniList", "Revisión por ADB terminada: ${progress.line}")
            // Como al cerrar la pantalla: los enlaces nuevos pueden unir series de distintas fuentes.
            if (apply && progress.accepted > 0) runCatchingCoop { CatalogBuilder.regroup() }.onFailure(::logError)
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            logError(e)
            DebugLog.info("AniList", "Revisión por ADB fallida: ${e.javaClass.simpleName}")
        } finally {
            progress = progress.copy(running = false, finishedAt = System.currentTimeMillis())
        }
    }

    private suspend fun evaluate(series: PendingSeries, apply: Boolean): AutoOutcome {
        val first = series.fichas.first()
        // La lectura local y las fichas web son independientes. Las fichas web conservan su propio semáforo (FichaConsults).
        val (local, facts) = parallelPair(
            first = { withContext(Dispatchers.IO) { Catalog.pickOfFicha(first.first, first.second) } },
            second = { AnilistAutoReview.collectFacts(series) }
        )
        // Sin ninguna ficha de las webs no hay con qué comparar (la red cayó o las webs no respondieron): en la pantalla decide una persona, aquí no se decide solo.
        if (facts.isEmpty()) return AutoOutcome.NO_DATA
        // AniList y los enlaces ya aplicados son independientes también. No se adelanta la llamada a AniList hasta saber que hay datos web.
        val (raw, linked) = parallelPair(
            first = { AnilistReview.candidate(series.anilistId) },
            second = { AnilistAutoReview.collectLinked(series) }
        )
        raw ?: return AutoOutcome.NO_DATA
        val candidate = FichaData.ofAnilistJson(raw.json)
        val cover = AnilistAutoReview.measureCover(local, series.fichas, AnilistAutoReview.coverAnchors(candidate, linked))
        val judgement = AnilistAutoReview.judge(first, local, LocalFacts.of(local, true, facts), candidate, cover.match, cover.penalty, linked)
        val at = System.currentTimeMillis()
        // El detalle de cada decisión, para medir reglas nuevas con las series reales (el registro es de la TV y no sale de ella).
        val c = judgement.compared
        fun pct(value: Double?) = "%.0f".format((value ?: 0.0) * 100)
        DebugLog.info("AniList", "Detalle ${first.second} → #${series.anilistId}: título ${pct(judgement.titleScore)} % (sin bonos ${pct(c.similarity)} %) parecido ${pct(c.overall)} % año ${c.year.name} episodios ${c.episodes.name} formato ${c.format.name} estado ${c.status.name} estudio ${c.studio.name} géneros ${c.genres.name} mal ${c.mal.name} nombre ${if (c.sharedName != null) "SI" else "NO"} duración ${c.duration.name} carátula ${c.cover.name} resta ${pct(cover.penalty)} % veredicto ${judgement.verdict?.name ?: "-"} descarta ${judgement.discard}")
        // Con un «no» vigente la guardia degradaría lo aceptado a duda y volvería a salir: se pregunta en vez de darla por resuelta.
        val outcome = AutoOutcome.of(judgement.discard, judgement.verdict).let { if (it == AutoOutcome.ACCEPT && !withContext(Dispatchers.IO) { AnilistReviewRepository.canAutoApply(series) }) AutoOutcome.ASK else it }
        return AutoOutcome.resolve(
            outcome, apply,
            accept = { withContext(Dispatchers.IO) { AnilistReviewRepository.accept(series, judgement.titleScore ?: 0.0, raw, at) } },
            discard = { withContext(Dispatchers.IO) { AnilistReviewRepository.discard(series, at) } }
        ).also { if (it != AutoOutcome.ASK && apply) DebugLog.info("AniList", "Dudosa resuelta sola por ADB (${it.name}): ${first.second} → #${series.anilistId}") }
    }
}
