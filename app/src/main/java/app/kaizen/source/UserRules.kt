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

    /** Las decisiones vigentes de ahora (leídas del fichero). */
    fun current(): RuleSet = store.load()

    /** El texto guardado (null sin fichero): basta para saber si cambiaron desde el último reagrupado. */
    internal fun rawText(): String? = runCatching { File(App.context.filesDir, FILE).takeIf { it.isFile }?.readText() }.getOrElse { "<ilegible>" }

    private fun seriesOfFicha(ficha: Pair<String, String>): List<Pair<String, String>> {
        val id = SeriesLedger.peek(ficha.first, ficha.second) ?: return listOf(ficha)
        return SeriesLedger.seriesFichas()[id].orEmpty().ifEmpty { listOf(ficha) }
    }

    /** Anuncia un cambio de decisiones ya guardado (también el que llega por la sincronización) y reagrupa el catálogo. */
    fun changed(regroup: Boolean = true) {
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
        val members = seriesOfFicha(source to slug)
        val head = members.minOfOrNull { FichaId.of(it.first, it.second) } ?: return null
        val rules = current().active()
        return rules.firstOrNull { it.kind == Decision.Kind.PORTADA && it.a == head }?.value
    }

    /** La portada elegida para la serie con el id [seriesId] (el de su ficha menor), si la hay. */
    fun coverOfSeries(seriesId: Long): String? =
        current().active().firstOrNull { it.kind == Decision.Kind.PORTADA && it.a == seriesId }?.value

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
