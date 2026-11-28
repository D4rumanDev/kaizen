package app.kaizen.source

import app.kaizen.App
import app.kaizen.commons.AppScope
import app.kaizen.commons.logError
import app.kaizen.commons.runCatchingCoop
import app.kaizen.commons.sync.SyncManager
import app.kaizen.tv.ui.KaizenToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Las decisiones del usuario sobre las series de esta instalación: un único [RuleStore] (`rules.json`, en el almacenamiento de la app) y los gestos
 * ([UserDecisions]) que lo escriben. Todo gesto pasa por [edit]: se guarda en segundo plano, avisa si no pudo y, si guardó, reagrupa el catálogo
 * (sin vaciarlo) y avisa a las pantallas por [changes].
 */
object UserRules {
    private const val FILE = "rules.json"

    val store: RuleStore by lazy { RuleStore({ File(App.context.filesDir, FILE) }, System::currentTimeMillis, SyncManager.deviceId) }

    val decisions: UserDecisions by lazy { UserDecisions(store, SyncManager.deviceId, ::seriesOfFicha) }

    private val _changes = MutableStateFlow(0)

    /** Cambia con cada gesto guardado (para refrescar lo que dependa de las decisiones). */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Lo leído del fichero y lo que se deriva de ello (portadas); se rehace cuando alguien llama a [changed]. Las pantallas lo piden en cada tarjeta. */
    private class Cache(val rules: RuleSet, val covers: Map<Long, String>, val separated: Map<Long, Set<Long>>)

    @Volatile
    private var cache: Cache? = null

    private fun cached(): Cache = cache ?: synchronized(this) {
        cache ?: (store.loadOrNull() ?: RuleSet.EMPTY).let { rules ->
            val active = rules.active()
            val apart = HashMap<Long, MutableSet<Long>>()
            for (d in active) if (d.kind == Decision.Kind.SEPARAR && d.b != null) { apart.getOrPut(d.a) { HashSet() } += d.b; apart.getOrPut(d.b) { HashSet() } += d.a }
            Cache(rules, active.filter { it.kind == Decision.Kind.PORTADA && it.value != null }.associate { it.a to it.value!! }, apart)
        }.also { cache = it }
    }

    /** Las decisiones vigentes (de la memoria si nada cambió). */
    fun current(): RuleSet = cached().rules

    /**
     * Las decisiones leídas del fichero ahora mismo, para agrupar el catálogo. Si `rules.json` existe y no se puede leer (ni su copia) lanza: agrupar sin las
     * separaciones del usuario las desharía, así que no se reagrupa hasta poder leerlas.
     */
    fun fresh(): RuleSet {
        val rules = checkNotNull(store.loadOrNull()) { "rules.json ilegible: no se reagrupa sin las decisiones del usuario" }
        cache = null
        return rules
    }

    /** El texto guardado (null sin fichero): basta para saber si cambiaron desde el último reagrupado. */
    internal fun rawText(): String? = runCatching { File(App.context.filesDir, FILE).takeIf { it.isFile }?.readText() }.getOrElse { "<ilegible>" }

    private fun seriesOfFicha(ficha: Pair<String, String>): List<Pair<String, String>> {
        val id = SeriesLedger.peek(ficha.first, ficha.second) ?: return listOf(ficha)
        return SeriesLedger.seriesFichas()[id].orEmpty().ifEmpty { listOf(ficha) }
    }

    /** Anuncia un cambio de decisiones ya guardado (también el que llega por la sincronización) y reagrupa el catálogo. */
    fun changed(regroup: Boolean = true) {
        cache = null
        _changes.value = _changes.value + 1
        if (regroup) AppScope.launch(Dispatchers.IO) { runCatchingCoop { CatalogBuilder.regroup() }.onFailure(::logError) }
    }

    /** Hace [gesture] en segundo plano; si no guarda (false) o falla, avisa con [failMessage]. */
    fun edit(failMessage: String, gesture: (UserDecisions) -> Boolean) {
        AppScope.launch(Dispatchers.IO) {
            runCatchingCoop { SeriesLedger.ensureLoaded(); gesture(decisions) }
                .onSuccess { saved -> if (saved) changed() else KaizenToast.toast(failMessage) }
                .onFailure { logError(it); KaizenToast.toast(failMessage) }
        }
    }

    /** Une la serie de la ficha [a] con la de la ficha [b]. */
    fun merge(a: Pair<String, String>, b: Pair<String, String>) = edit("No se pudo guardar la unión") { it.merge(a, b) }

    /**
     * Une la serie de [a] con otra que se nombra por el id de serie del catálogo ([otherKey], si lo trae) o, si no (viene de buscar en las fuentes), por una de
     * sus fichas ([otherFuente], [otherSlug]).
     */
    fun mergeWith(a: Pair<String, String>, otherKey: String, otherFuente: String?, otherSlug: String?) = edit("No se pudo guardar la unión") { decisions ->
        val fromKey = otherKey.takeIf { it.isNotEmpty() }?.let { key -> SeriesLedger.fichasOfKeys(listOf(key)).minWithOrNull(compareBy({ it.first }, { it.second })) }
        val other = fromKey ?: if (!otherFuente.isNullOrEmpty() && !otherSlug.isNullOrEmpty()) otherFuente to otherSlug else null
        other != null && decisions.merge(a, other)
    }

    /** Separa la ficha [x] de la serie de [from]. */
    fun separate(x: Pair<String, String>, from: Pair<String, String>) = edit("No se pudo guardar la separación") { it.separate(x, from) }

    /** Separa varias fichas de una serie (la primera se queda). */
    fun separateAll(fichas: List<Pair<String, String>>) {
        if (fichas.size < 2) return
        edit("No se pudo guardar la separación") { it.separateAll(fichas) }
    }

    /** La portada elegida para la serie de [f]; null la quita. */
    fun cover(f: Pair<String, String>, url: String?) = edit("No se pudo guardar el cambio") { it.cover(f, url) }

    /** La portada que el usuario eligió para la serie de [f], si la hay; no toca la base de datos. */
    fun coverOf(source: String, slug: String): String? {
        if (cached().covers.isEmpty()) return null
        return coverOfSeries(SeriesLedger.peek(source, slug) ?: FichaId.of(source, slug))
    }

    /** La portada elegida para la serie con el id [seriesId] (el de su ficha menor), si la hay. */
    fun coverOfSeries(seriesId: Long?): String? = seriesId?.let { cached().covers[it] }

    /** ¿Alguna decisión *separar* une una ficha de la serie [a] con una de la serie [b] (ids de serie)? Solo lee la memoria. */
    fun separated(a: Long, b: Long): Boolean {
        val apart = cached().separated
        if (apart.isEmpty() || a == b) return false
        fun fichaIds(series: Long) = SeriesLedger.fichasOfKeys(listOf(series.toString())).map { FichaId.of(it.first, it.second) }
        val other = fichaIds(b).toHashSet()
        return fichaIds(a).any { x -> apart[x]?.any { it in other } == true }
    }

    /** Cuántas uniones y separaciones hizo el usuario (para el menú del catálogo). */
    fun counts(): Pair<Int, Int> = current().active().let { rules ->
        rules.count { it.kind == Decision.Kind.UNIR } to rules.count { it.kind == Decision.Kind.SEPARAR }
    }

    /**
     * Rehace las uniones desde cero: quita las que hiciste y reagrupa; las separaciones y las portadas se conservan. Al terminar llama a [onDone]
     * con si quedó guardado.
     */
    fun resetJoins(onDone: (Boolean) -> Unit) {
        AppScope.launch(Dispatchers.IO) {
            val done = runCatchingCoop { decisions.resetJoins() }.onFailure(::logError).getOrDefault(false)
            if (done) {
                BestCovers.clear()
                changed()
            }
            onDone(done)
        }
    }
}
