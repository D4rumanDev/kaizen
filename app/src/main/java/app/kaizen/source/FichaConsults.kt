package app.kaizen.source

import app.kaizen.commons.runCatchingCoop
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Lo ya consultado de cada ficha (fuente, slug) con su hora: el selector y la fila de series unidas lo piden una y otra vez. */
internal class Memo<T : Any> {
    val values = ConcurrentHashMap<Pair<String, String>, Pair<T, Long>>()
}

/**
 * Las consultas a la ficha de una fuente, con un solo orden: fuente desactivada → null; lo reciente en la [Memo]; un fallo de hace menos de [retry] → null; y si no, la consulta
 * (como mucho [parallel] a la vez y [timeout] cada una). Un resultado se recuerda [keep]; que no responda también, para no esperar otra vez.
 */
internal class FichaConsults(
    private val active: (String) -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val keep: Duration = 10.minutes,
    private val retry: Duration = 1.minutes,
    private val timeout: Duration = 8.seconds,
    parallel: Int = 3
) {
    private val gate = Semaphore(parallel)
    // Fichas que no respondieron: no se reintentan al momento (cada fila visible volvería a esperar el tiempo máximo).
    private val failures = ConcurrentHashMap<Pair<String, String>, Long>()

    suspend fun <T : Any> of(sourceId: String, slug: String, memo: Memo<T>, load: suspend () -> T?): T? {
        if (!active(sourceId)) return null
        val key = sourceId to slug
        memo.values[key]?.let { (value, at) -> if (now() - at < keep.inWholeMilliseconds) return value }
        failures[key]?.let { if (now() - it < retry.inWholeMilliseconds) return null }
        val value = gate.withPermit { withTimeoutOrNull(timeout) { runCatchingCoop { load() }.getOrNull() } }
        if (value == null) failures[key] = now() else failures.remove(key)
        return value?.also { memo.values[key] = it to now() }
    }
}
