@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.kaizen.tv.settings

import app.kaizen.R
import app.kaizen.commons.appString
import app.kaizen.tv.ui.components.*

import app.kaizen.tv.ui.theme.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import app.kaizen.commons.AppScope
import app.kaizen.commons.DebugLog
import app.kaizen.commons.logError
import app.kaizen.commons.runCatchingCoop
import app.kaizen.source.AnilistAutoReview
import app.kaizen.source.AnilistSyncRunner
import app.kaizen.commons.KaizenSettings
import app.kaizen.source.AnilistCompare
import app.kaizen.source.CoverAnchor
import app.kaizen.source.LinkedFicha
import app.kaizen.source.LocalFacts
import app.kaizen.source.FichaData
import app.kaizen.source.AnilistFichaRaw
import app.kaizen.source.AnilistLabels
import app.kaizen.source.AnilistReviewRepository
import app.kaizen.source.AnilistReview
import app.kaizen.source.AnimeSources
import app.kaizen.source.AnimeFuente
import app.kaizen.source.Catalog
import app.kaizen.source.CoverMatch
import app.kaizen.source.CatalogBuilder
import app.kaizen.source.Match
import app.kaizen.source.PendingSeries
import app.kaizen.source.ReviewNav
import app.kaizen.tv.ui.CenterMessage
import app.kaizen.tv.ui.Cover
import app.kaizen.tv.ui.rememberAutoFocus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt


/** Lo que enseña la pantalla de dudosas, un solo valor: cargando, error de lectura, sin más series o una pregunta. */
internal sealed interface ReviewScreen {
    data object Loading : ReviewScreen
    data object Failed : ReviewScreen
    /** [empty]: no había ninguna dudosa (si no, ya se vieron todas). */
    data class Finished(val empty: Boolean) : ReviewScreen
    data class Asking(val series: PendingSeries, val index: Int, val total: Int) : ReviewScreen
}

/** El estado de la pantalla a partir de lo leído ([loaded]: null mientras carga) y de la serie por la que se va ([index]). */
internal fun reviewScreenOf(loaded: Result<List<PendingSeries>>?, index: Int): ReviewScreen {
    val list = loaded?.getOrElse { return ReviewScreen.Failed } ?: return ReviewScreen.Loading
    val series = list.getOrNull(index) ?: return ReviewScreen.Finished(empty = list.isEmpty())
    return ReviewScreen.Asking(series, index, list.size)
}

/**
 * Todo el estado de la pantalla de dudosas como flujos: lo leído ([loaded]), el avance ([nav]) y lo que se enseña ([screen], derivado de los dos).
 * Vive en la composición pero no depende de ella: lo actualizan las tareas de fondo y la interfaz solo lo observa.
 */
internal class ReviewSession(scope: CoroutineScope, load: suspend () -> Result<List<PendingSeries>>) {
    private val _loaded = MutableStateFlow<Result<List<PendingSeries>>?>(null)
    private val _nav = MutableStateFlow(ReviewNav())
    val loaded: StateFlow<Result<List<PendingSeries>>?> = _loaded.asStateFlow()
    val nav: StateFlow<ReviewNav> = _nav.asStateFlow()
    val screen: StateFlow<ReviewScreen> = combine(_loaded, _nav) { read, at -> reviewScreenOf(read, at.index) }
        .stateIn(scope, SharingStarted.Eagerly, ReviewScreen.Loading)

    init { scope.launch { _loaded.value = load() } }

    fun update(change: (ReviewNav) -> ReviewNav) = _nav.update(change)

    private val writing = Mutex()

    /** Espera a que acabe lo que se esté resolviendo solo: al salir, el catálogo se reagrupa con ese enlace ya guardado. */
    suspend fun awaitWrites() = writing.withLock {}

    /** Una pulsación doble, o dos tareas a la vez, no deben decidir (y saltar) dos series: solo una toma el candado (atómico). */
    fun claim(): Boolean {
        while (true) {
            val current = _nav.value
            val taken = current.claim() ?: return false
            if (_nav.compareAndSet(current, taken)) return true
        }
    }

    /**
     * Resuelve sola la serie [index]: toma el candado, escribe y avanza. Una vez empezado no se cancela: si el efecto que lo pidió se reinicia (cambió el veredicto) o
     * sale de la pantalla a media escritura, el candado quedaría tomado y ningún botón respondería. No hace nada con otra escritura en curso ni si [index] ya no es la serie a
     * la vista (dos efectos de la misma serie antes de redibujar la saltarían).
     */
    suspend fun resolveAlone(index: Int, write: suspend () -> Unit) {
        if (nav.value.index != index || !claim()) return
        withContext(NonCancellable) {
            try { writing.withLock { write() } } finally { update { it.resolved() } }
        }
    }

    /** Quita la última decisión del avance y devuelve cuál era (null si no hay); quien llama deshace lo escrito y confirma con [update] y `undone`. */
    fun takeUndo(): ReviewNav.Decision? {
        while (true) {
            val current = _nav.value
            val (taken, last) = current.undo() ?: return null
            if (_nav.compareAndSet(current, taken)) return last
        }
    }
}

/** Cuántas series por delante se adelantan en segundo plano. */
private const val PREFETCH_AHEAD = 2

/**
 * «AniList: dudosas»: una a una, los datos de la serie de tus fuentes y los del anime que AniList propone, en paralelo y coloreados según
 * coincidan (título, año, episodios); tú dices si es el mismo. Se puede deshacer la última decisión.
 */
@Composable
internal fun PendingTab(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    // Todo el avance (serie actual, hasta dónde se ha llegado, «Anterior», «Deshacer» y el candado de escritura) es un valor, ver [ReviewNav], dentro de un flujo.
    val session = remember { ReviewSession(scope) { runCatchingCoop { AnilistReviewRepository.pending() }.onFailure(::logError) } }
    val nav by session.nav.collectAsStateWithLifecycle()
    val screen by session.screen.collectAsStateWithLifecycle()
    val loaded by session.loaded.collectAsStateWithLifecycle()
    val list = loaded?.getOrNull()
    // Los enlaces nuevos pueden unir series de distintas fuentes: al salir, el catálogo se reagrupa con ellos.
    var autoApplied by remember { mutableStateOf(0) }
    DisposableEffect(Unit) { onDispose { if (session.nav.value.canUndo || autoApplied > 0) AppScope.launch(Dispatchers.IO) { session.awaitWrites(); runCatchingCoop { CatalogBuilder.regroup() }.onFailure(::logError) } } }

    // Mientras se mira una serie se piden ya (una a una, con el ritmo de AniList) el candidato y los datos de las dos siguientes: decidir no espera a la red.
    LaunchedEffect(list, nav.index) {
        val ahead = list?.drop(nav.index + 1)?.take(PREFETCH_AHEAD).orEmpty()
        if (ahead.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            AnilistReview.prefetch(ahead.map { it.anilistId })
            val active = AnimeSources.selected.map { it.id }.toSet()
            ahead.forEach { next -> next.fichas.filter { (source, _) -> source in active }.take(4).forEach { (source, slug) -> runCatchingCoop { Catalog.facts(source, slug) } } }
        }
    }

    fun undo() {
        val last = session.takeUndo() ?: return
        scope.launch(Dispatchers.IO) {
            runCatchingCoop { AnilistReviewRepository.undo(last.series, last.before) }.onFailure(::logError)
            session.update { it.undone(last) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        MatchStatusBar()
        Box(Modifier.weight(1f)) { ReviewContent(screen, nav, session, ::undo, onClose, onAutoStarted = { autoApplied++ }) }
    }
}

/** El emparejado en segundo plano, a la vista de quien revisa las dudas: lo que hace ahora (solo se lee; se lanza solo cada 12 horas). */
@Composable
private fun MatchStatusBar() {
    val activity by AnilistSyncRunner.activity.collectAsStateWithLifecycle()
    Text(MatchStatus.text(KaizenSettings.anilistSync, activity), color = White70, fontSize = Text14, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ReviewContent(screen: ReviewScreen, nav: ReviewNav, session: ReviewSession, undo: () -> Unit, onClose: () -> Unit, onAutoStarted: () -> Unit) {
    when (val shown = screen) {
        ReviewScreen.Failed -> ReviewFinished("No se pudieron leer las series (mira el registro de depuración).", onClose)
        ReviewScreen.Loading -> CenterMessage("Buscando las series dudosas…")
        is ReviewScreen.Finished -> ReviewFinished(if (shown.empty) "No hay series dudosas con AniList." else "No hay más series dudosas.", onClose, canUndo = nav.canUndo, onUndo = undo)
        is ReviewScreen.Asking -> key(shown.index) {
            PendingView(shown.series, shown.index, shown.total, canUndo = nav.canUndo, onUndo = undo, onClose = onClose,
                onPrevious = if (nav.passed.isEmpty()) null else ({ session.update { it.back() ?: it } }),
                claim = session::claim,
                // Decidir o saltar una serie a la que se ha vuelto lleva de nuevo hasta donde se estaba; lo que se resuelve solo, también.
                onDone = { before -> session.update { it.done(shown.series, before) } },
                resolveAlone = { write -> session.resolveAlone(shown.index, write) },
                onAutoStarted = onAutoStarted)
        }
    }
}

@Composable
private fun PendingView(series: PendingSeries, index: Int, total: Int, canUndo: Boolean, onUndo: () -> Unit, onClose: () -> Unit, onPrevious: (() -> Unit)?, claim: () -> Boolean, onDone: (List<AnimeFuente?>?) -> Unit, resolveAlone: suspend (suspend () -> Unit) -> Unit, onAutoStarted: () -> Unit) {
    val focus = rememberAutoFocus()
    val scope = rememberCoroutineScope()
    val first = series.fichas.first()
    // null = aún no se ha mirado en el catálogo; Result con null = no está (su veredicto es más estricto, ver AnilistAutoReview.verdictOf).
    val localLooked by produceState<Result<Catalog.Pick?>?>(null, first) { value = runCatchingCoop { Catalog.pickOfFicha(first.first, first.second) } }
    val local = localLooked?.getOrNull()
    // La carátula de la propia ficha, para una serie que no está en el catálogo (se pide en segundo plano: toca la base de ids).
    val fallbackCovers by produceState<List<String>>(emptyList(), series.fichas) { value = runCatchingCoop { Catalog.coversOfFichas(series.fichas) }.getOrDefault(emptyList()) }
    // Lo que dice la ficha de cada fuente (una puede ir con retraso o no responder): se juntan los datos de las que respondan, con el mismo código que el barrido por ADB.
    val facts by produceState<Pair<Boolean, List<Catalog.SourceFacts>>>(false to emptyList(), series.fichas) {
        value = true to AnilistAutoReview.collectFacts(series)
    }
    // Lo que dicen las webs, juntado en un solo sitio (LocalFacts) que comparten esta pantalla y la revisión por ADB.
    val lf = LocalFacts.of(local, facts.first && localLooked != null, facts.second)
    // Una petición a AniList por serie que se mira (con el ritmo de AniList): el candidato no está descargado hasta que se decide.
    val asked by produceState<Result<AnilistFichaRaw?>?>(null, series.anilistId) { value = runCatchingCoop { AnilistReview.candidate(series.anilistId) }.onFailure(::logError) }
    val raw = asked?.getOrNull()
    val candidate: FichaData? = remember(raw) { raw?.let { FichaData.ofAnilistJson(it.json) } }
    fun decide(same: Boolean) {
        if (!claim()) return
        scope.launch(Dispatchers.IO) {
            val before = runCatchingCoop {
                AnilistReviewRepository.decide(series, same, raw)
            }.onFailure(::logError).getOrNull()
            withContext(Dispatchers.Main) { onDone(before) }
        }
    }

    // Las fichas que ya son ese anime en otras series: se enseñan y sus nombres cuentan como nombres del anime. Hasta que cargan no se resuelve nada solo (cambian el parecido).
    val linkedLoaded by produceState<List<LinkedFicha>?>(null, series) { value = runCatchingCoop { AnilistAutoReview.collectLinked(series) }.onFailure(::logError).getOrDefault(emptyList()) }
    val linked = linkedLoaded.orEmpty()
    // La carátula se compara aparte (hay que bajar las imágenes); se guarda con su candidato para no usar la de la serie anterior.
    // Con las carátulas de las fichas ya enlazadas como referencia, además de la de AniList (y se pueden ir viendo con el mando en la de la derecha).
    val anchors = remember(candidate, linkedLoaded) { AnilistAutoReview.coverAnchors(candidate, linkedLoaded.orEmpty()) }
    // Solo con los datos definitivos: una comparada antes de mirar el catálogo daría un veredicto provisional, que se aplicaría solo.
    val coverFound by produceState<Pair<FichaData, CoverMatch.Result>?>(null, localLooked, candidate, linkedLoaded) {
        val anime = candidate ?: return@produceState
        if (localLooked == null || linkedLoaded == null) return@produceState
        value = anime to AnilistAutoReview.measureCover(local, series.fichas, anchors)
    }
    val coverResult = coverFound?.takeIf { it.first === candidate }?.second
    val cover = coverResult?.match
    // Todas las comparaciones y la decisión se calculan en un solo sitio (AnilistAutoReview.judge); aquí solo se pintan.
    val judgement = AnilistAutoReview.judge(first, local, lf, candidate, cover ?: Match.UNKNOWN, coverResult?.penalty ?: 0.0, linked)
    val localName = judgement.localName
    val titleScore = judgement.titleScore
    // Un candidato que con el matcher de ahora ya no se parece al título (se guardó con uno anterior) no se pregunta: se descarta y se sigue.
    LaunchedEffect(candidate, local, linkedLoaded) {
        // Con el nombre de la serie ya cargado: antes se compararía con el del slug.
        if (judgement.discard && linkedLoaded != null) {
            resolveAlone { withContext(Dispatchers.IO) { runCatchingCoop { AnilistReviewRepository.discard(series) }.onFailure(::logError) } }
        }
    }
    val compared = judgement.compared
    // Con todos los datos delante: si es clarísimo que es el mismo anime (o que no) se resuelve sin preguntar y se sigue.
    // Sin la carátula comparada todavía no se resuelve: podría evitar un descarte o frenar una aceptación.
    val verdict = judgement.verdict.takeIf { cover != null && linkedLoaded != null }
    // Un parecido que se aceptaría solo pero la guardia no deja aplicar (un «No» o un «por decidir» guardado): se dice por qué se pregunta.
    val heldBack by produceState(false, series, verdict) {
        value = verdict == AnilistCompare.Auto.ACCEPT && withContext(Dispatchers.IO) { runCatchingCoop { !AnilistReviewRepository.canAutoApply(series) }.getOrDefault(false) }
    }
    LaunchedEffect(verdict) {
        if (verdict == null || verdict == AnilistCompare.Auto.ASK) return@LaunchedEffect
        if (verdict == AnilistCompare.Auto.ACCEPT && raw == null) return@LaunchedEffect
        // Con un «no» vigente la guardia degradaría lo aceptado a duda y volvería a salir en cada apertura: se pregunta.
        if (verdict == AnilistCompare.Auto.ACCEPT && !withContext(Dispatchers.IO) { runCatchingCoop { AnilistReviewRepository.canAutoApply(series) }.getOrDefault(true) }) return@LaunchedEffect
        resolveAlone {
            // Antes de escribir: si el diálogo se cierra a medias, el catálogo se reagrupa igualmente.
            if (verdict == AnilistCompare.Auto.ACCEPT) onAutoStarted()
            DebugLog.info("AniList", "Dudosa resuelta sola (${verdict.name}): ${series.fichas.first().second} → #${series.anilistId} título ${"%.0f".format((titleScore ?: 0.0) * 100)} % año ${compared.year.name} episodios ${compared.episodes.name}")
            withContext(Dispatchers.IO) {
                runCatchingCoop {
                    val at = System.currentTimeMillis()
                    if (verdict == AnilistCompare.Auto.ACCEPT && raw != null) AnilistReviewRepository.accept(series, titleScore ?: 0.0, raw, at)
                    else AnilistReviewRepository.discard(series, at)
                }.onFailure(::logError)
            }
        }
    }
    val loading = asked == null
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("¿Es el mismo anime?  ·  quedan ${total - index}", color = Color.White, fontSize = Text20, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Legend(MatchLegend)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(COMPARE_GAP)) {
            Cover(local?.covers ?: fallbackCovers, Modifier.size(PreviewPosterWidth, PreviewPosterHeight).clip(PreviewPosterShape))
            // Filas apretadas: con el título en dos líneas, diez filas a 8 dp de separación no caben en el alto de la TV y los botones tapaban las últimas (Estado, Estudio, Géneros).
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // La cabecera dice de qué web (o webs) es lo que se compara y con qué anime de AniList; el slug no se enseña (sale del título) ni hace falta una fila de «Fuente».
                ComparisonTable(series, localName, lf, candidate, compared, loading, noAnswer = asked != null && raw == null, linked = linked, linkedMatch = judgement.linked)
            }
            CoverCycle(anchors, Modifier.size(PreviewPosterWidth, PreviewPosterHeight))
        }
        // El parecido y lo que resta se calculan en un solo sitio (AnilistCompare.compare); aquí solo se escriben, encima de los botones.
        ResemblanceBlock(AnilistCompare.summary(compared), sameCover = compared.cover == Match.SAME, heldBack = heldBack, noAnswer = asked != null && raw == null, settled = lf.done && cover != null)
        // Aire sobre los botones: pegados al marcador parecían parte de él.
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Saltar primero y con el foco: un OK sin querer no decide nada. Saltar no se deshace (no cambia nada).
            if (onPrevious != null) KaizenButton("Anterior", onClick = onPrevious)
            KaizenButton("Saltar", onClick = { if (claim()) onDone(null) }, modifier = Modifier.focusRequester(focus))
            KaizenButton("Coinciden", onClick = { decide(true) })
            KaizenButton("Diferentes", onClick = { decide(false) })
            if (canUndo) KaizenButton("Deshacer", onClick = onUndo)
        }
    }
}

/** Los nombres de las fichas ya enlazadas, cada uno con las webs que lo usan: «Nombre (AnimeAV1, AnimeFLV) · Otro nombre (JKAnime)»; «—» sin ninguna. */
private fun linkedText(linked: List<LinkedFicha>): String =
    linked.groupBy { it.name }.entries.joinToString(" · ") { (name, fichas) -> "$name (${fichas.map { AnimeSources.of(it.source).name }.distinct().joinToString(", ")})" }.ifEmpty { "—" }

/**
 * Las filas que comparan lo que dice la web con lo que dice AniList (título, año, episodios, formato…). Solo pinta: lo que se compara ([compared]) y los datos de la web
 * ([facts]) llegan hechos. [noAnswer]: AniList no respondió para esta serie.
 */
@Composable
private fun ComparisonTable(series: PendingSeries, localName: String, facts: LocalFacts, candidate: FichaData?, compared: AnilistCompare.Compared, loading: Boolean, noAnswer: Boolean, linked: List<LinkedFicha>, linkedMatch: Match) {
    val lf = facts
    val episodes = lf.done to lf.episodes
    val aired = compared.aired
    val localAiring = lf.airing
    val localGenres = lf.genres
    val localStudio = lf.studio
    val localMal = lf.mal
    val localDuration = lf.duration
    val localNames = lf.names
    val localYear = lf.year
    CompareRow("", series.fichas.map { (source, _) -> AnimeSources.of(source).name }.distinct().joinToString(", ").ifEmpty { "En tus fuentes" }, "AniList #${series.anilistId}", Match.UNKNOWN, header = true)
    CompareRow("Título", localName, if (loading) "…" else (candidate?.romaji ?: candidate?.english ?: candidate?.native ?: "—"), AnilistCompare.title(localName, candidate), lines = 4)
    CompareRow("Año", localYear?.toString() ?: "—", candidate?.anio?.toString() ?: if (loading) "…" else "—", compared.year)
    CompareRow(
        "Episodios", if (!episodes.first) "…" else episodes.second?.toString() ?: "—",
        when {
            loading -> "…"
            aired != null && candidate?.episodios != null && aired != candidate.episodios -> "$aired emitidos de ${candidate.episodios}"
            else -> aired?.toString() ?: "—"
        },
        compared.episodes
    )
    // Si la web no da el formato se usa el que dice el título («… OVA», «… Movie»), marcado para que se vea de dónde sale.
    CompareRow("Formato", AnilistLabels.format(lf.format) ?: AnilistLabels.format(AnilistCompare.titleFormat(localName))?.let { "$it (del título)" } ?: "—", AnilistLabels.format(candidate?.formato) ?: "—", compared.format)
    // La duración solo se enseña si se pudo comparar (fichas de un episodio y la web la da): en una serie larga no aporta y no gasta una fila.
    if (compared.duration != Match.UNKNOWN) CompareRow("Duración", "$localDuration min", "${candidate?.duracion} min", compared.duration)
    // El id de MyAnimeList solo se enseña si hay dos y no coinciden (si coinciden ya está dicho y no aporta; sin uno de los dos, no hay nada que comparar).
    if (compared.mal == Match.DIFFERENT) CompareRow("Id MAL", "#$localMal", "#${candidate?.idMal}", Match.DIFFERENT)
    CompareRow("Estado", localAiring?.let { if (it) "En emisión" else "Finalizada" } ?: "—", AnilistLabels.status(candidate?.estado) ?: "—", compared.status)
    CompareRow("Estudio", localStudio ?: "—", candidate?.estudio ?: "—", compared.studio)
    // Otros nombres de la web (inglés, sinónimos…): si alguno es uno de AniList lo confirma y cuenta como coincidencia; si no hay ninguno, no resta.
    if (localNames.isNotEmpty()) CompareRow("Otros nombres", localNames.take(2).joinToString(" · "), compared.sharedName ?: candidate?.nombres?.filter { it != candidate.romaji }?.take(2)?.joinToString(" · ")?.ifEmpty { null } ?: if (loading) "…" else "—",
        if (compared.sharedName != null) Match.SAME else Match.UNKNOWN, lines = 2)
    CompareRow("Géneros", localGenres.joinToString(", ").ifEmpty { "—" }, candidate?.generos?.take(5)?.joinToString(", ")?.ifEmpty { null } ?: "—", compared.genres, lines = 2)
    // Las fichas que ya son ese anime en otras series (nombre y fuentes): sirve para ver de un vistazo si esta sería un duplicado.
    CompareRow("Enlazadas", if (linked.isEmpty()) "—" else "Sin enlazar", linkedText(linked), linkedMatch, lines = 3)
    if (noAnswer) Text(appString(R.string.ui_anilist_sin_respuesta_saltar), color = StatusWarn, fontSize = Text14)
}

/** Alto del marcador cerrado: una sola línea (nota, barra y resumen), para que la tabla de arriba tenga todo el resto. */
private val RESEMBLANCE_HEIGHT = 48.dp
/** Alto de las fichas de resta cuando el marcador se despliega. */
private val DEDUCTIONS_HEIGHT = 70.dp
/** Hueco entre la carátula y la tabla. */
private val COMPARE_GAP = 20.dp

/**
 * El marcador, compacto: la nota del parecido, su barra y un resumen en una sola línea. Al ponerte encima con el mando (foco) se despliega hacia arriba, sobre la tabla, con una ficha
 * por cada cosa que resta; al salir vuelve a cerrarse. El color sigue los umbrales de resolver sin preguntar, sin pasar de ámbar si el año o los episodios quedaron sin comparar; sin AniList
 * ([noAnswer]) o con las webs o la carátula aún sin comparar ([settled] false) va sin color. [heldBack]: se aceptaría sola pero hay un «No» o un «por decidir» guardado.
 */
@Composable
private fun ResemblanceBlock(summary: AnilistCompare.Summary, sameCover: Boolean, heldBack: Boolean, noAnswer: Boolean, settled: Boolean) {
    val good = (AnilistCompare.ACCEPT_FROM * 100).roundToInt()
    val percent = summary.percent?.takeIf { settled && !noAnswer }
    val colors = percent?.let { scoreColors(if (summary.partial) minOf(it, good - 1) else it, good, (AnilistCompare.REJECT_BELOW * 100).roundToInt()) }
    val (background, text) = colors ?: (White20 to Color.White)
    val shown = summary.percent?.takeIf { !noAnswer }
    FoldPanel(
        expanded = {
            Row(Modifier.fillMaxWidth().height(DEDUCTIONS_HEIGHT).padding(start = 12.dp, end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val chip = Modifier.weight(1f).fillMaxHeight()
                // Sin restas queda una sola ficha que lo dice: el panel no se queda hueco.
                if (summary.deductions.isEmpty()) DeductionChip(if (noAnswer) "Sin dato" else if (shown == null) "…" else "Sin restas", null, "", missing = true, chip)
                for ((name, amount) in summary.deductions) {
                    DeductionChip(name.substringBefore(" · "), amount, name.substringAfter(" · ", ""), missing = name in summary.noData, chip)
                }
            }
        }
    ) {
        Text("Parecido", color = Color.White, fontSize = Text14, fontWeight = FontWeight.Bold)
        Chip(if (noAnswer) "—" else summary.parecido, background, text, FontWeight.Bold, fontSize = Text20, lineHeight = Text24)
        CardProgressBar((shown ?: 0) / 100f, Modifier.weight(1f).clip(ShapeSm), height = 6.dp, color = colors?.first ?: White20)
        // Lo que no coincide sale como una resta (al desplegar); que sea la misma imagen se dice aquí.
        val restas = summary.deductions.size
        // Si se aceptaría solo pero hay un «No» o un «por decidir» guardado, se dice: decide una persona.
        if (heldBack) Text("Tienes un «No» o «por decidir» guardado: decide tú", color = StatusWarn, fontSize = Text14, maxLines = 1)
        Text(
            if (sameCover) "Carátula igual" else if (restas == 0) "Sin restas" else if (restas == 1) "1 resta" else "$restas restas",
            color = if (sameCover) StatusOk else White70, fontSize = Text14, maxLines = 1
        )
    }
}

/**
 * La carátula de la derecha: la de AniList y, si hay, las de las fichas ya enlazadas a ese anime (las mismas con las que se compara). Con varias, se enfoca con el mando y OK pasa a la siguiente;
 * debajo dice de quién es y cuál es de cuántas. Con una sola no recibe el foco.
 */
@Composable
private fun CoverCycle(anchors: List<CoverAnchor>, modifier: Modifier) {
    var index by remember(anchors) { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val current = anchors.getOrNull(index)
    val cycling = anchors.size > 1
    Box(
        modifier.onFocusChanged { focused = it.isFocused }.then(if (cycling) Modifier.clickable { index = (index + 1) % anchors.size } else Modifier)
            .then(if (focused) Modifier.border(2.dp, Highlight, PreviewPosterShape) else Modifier)
    ) {
        Cover(listOfNotNull(current?.url), Modifier.fillMaxSize().clip(PreviewPosterShape))
        if (cycling && current != null) {
            Text(
                "${current.label}  ·  ${index + 1}/${anchors.size}", color = Color.White, fontSize = Text14, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

/**
 * Un panel de una línea que, al ponerte encima con el mando (foco), se despliega hacia arriba con [expanded] sobre lo de encima, sin mover los botones ni encoger la tabla; al salir vuelve
 * a cerrarse. [summary] es la línea que siempre se ve.
 */
@Composable
private fun FoldPanel(expanded: @Composable () -> Unit, summary: @Composable RowScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().height(RESEMBLANCE_HEIGHT)) {
        // Crece hacia arriba (alto sin límite, anclado abajo) para no mover los botones ni encoger la tabla.
        Column(
            Modifier.fillMaxWidth().align(Alignment.BottomStart).wrapContentHeight(align = Alignment.Bottom, unbounded = true)
                .onFocusChanged { open = it.hasFocus }.focusable()
                .then(if (open) Modifier.border(2.dp, Highlight, ShapeMd) else Modifier).panelSurface()
        ) {
            if (open) expanded()
            Row(Modifier.fillMaxWidth().height(RESEMBLANCE_HEIGHT).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, content = summary)
        }
    }
}

/**
 * La ficha de una resta: qué dato es, cuánto resta (en gris si es por falta de dato, como en la leyenda) y por qué. La línea del motivo se reserva aunque esté vacía
 * ([reason] en el título), para que los números de todas las fichas queden a la misma altura.
 */
@Composable
private fun DeductionChip(label: String, amount: String?, reason: String, missing: Boolean, modifier: Modifier) {
    Column(modifier.clip(ShapeMd).background(White10).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(label, color = White80, fontSize = Text14, lineHeight = DeductionLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (amount == null) return@Column
        Text(amount, color = if (missing) White50 else StatusDown, fontSize = Text20, lineHeight = Text24, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Text(reason, color = White50, fontSize = Text14, lineHeight = DeductionLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Una fila de la comparación: el dato, el de tus fuentes y el de AniList, con el color de [match] (verde, ámbar, rojo; gris sin dato). */
@Composable
private fun CompareRow(label: String, local: String, remote: String, match: Match, header: Boolean = false, lines: Int = 1) {
    val color = when {
        header -> Highlight
        match == Match.SAME -> StatusOk
        match == Match.CLOSE -> StatusWarn
        match == Match.DIFFERENT -> StatusDown
        else -> White70
    }
    val weight = if (header) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
        // Una línea por fila salvo el título (cuatro), los otros nombres y los géneros (dos): un título cortado con «…» deja dudas. La etiqueta con ancho propio.
        Text(label, color = White70, fontSize = Text16, maxLines = 1, softWrap = false, modifier = Modifier.width(128.dp))
        for (value in listOf(local, remote)) {
            Text(value, color = color, fontSize = Text15, lineHeight = if (lines > 1) Text18 else TextUnit.Unspecified, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ReviewFinished(message: String, onClose: () -> Unit, canUndo: Boolean = false, onUndo: () -> Unit = {}) {
    val focus = rememberAutoFocus()
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(message, color = Color.White, fontSize = Text17)
        Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KaizenButton("Cerrar", onClick = onClose, modifier = Modifier.focusRequester(focus))
            if (canUndo) KaizenButton("Deshacer", onClick = onUndo)
        }
    }
}
