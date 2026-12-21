package app.kaizen.source

import android.content.Context
import app.kaizen.commons.runCatchingCoop
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.LinkedHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Compara la carátula de la web con las de referencia (la de AniList y las de las fichas ya enlazadas a ese anime, [CoverAnchor]) con [CoverHash]: [Match.SAME] si alguna de la web coincide con
 * alguna de referencia; si no, [Match.UNKNOWN] y lo que resta el par que menos difiere. Sin imágenes no resta.
 */
internal object CoverMatch {
    /** Cuántas carátulas de las webs se miran como mucho. */
    private const val MAX_WEB = 3
    private const val WIDTH = 96
    private const val HEIGHT = 144
    private val TIMEOUT = 8.seconds
    /** Límite para la comparación completa; evita sumar el timeout de cada imagen en una red lenta. */
    private val TOTAL_TIMEOUT = 15.seconds
    private const val PRINT_CACHE_SIZE = 256
    private val imageGate = Semaphore(3)
    private val printCache = object : LinkedHashMap<String, CoverHash.Print>(PRINT_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CoverHash.Print>?): Boolean = size > PRINT_CACHE_SIZE
    }

    /** El resultado de comparar: si es la misma imagen y, si no lo es, lo que resta del parecido ([CoverHash.penalty]; 0 sin imágenes que comparar). */
    class Result(val match: Match, val penalty: Double)

    suspend fun measure(context: Context, web: List<String>, anchors: List<String>): Result = withContext(Dispatchers.IO) {
        compareUrls(web.take(MAX_WEB), anchors, TOTAL_TIMEOUT) { url -> prints(context, url) }
    }

    /** Carga imágenes con concurrencia acotada y compara todas las combinaciones; separado para poder probar timeout y criterio sin Android. */
    internal suspend fun compareUrls(
        web: List<String>, anchors: List<String>, timeout: Duration,
        load: suspend (String) -> CoverHash.Print?
    ): Result = withTimeoutOrNull(timeout) {
        suspend fun loadAll(urls: List<String>): List<CoverHash.Print> = coroutineScope {
            urls.distinct().map { url -> async { imageGate.withPermit { load(url) } } }.awaitAll().filterNotNull()
        }

        val wanted = loadAll(anchors)
        if (wanted.isEmpty()) return@withTimeoutOrNull Result(Match.UNKNOWN, 0.0)
        val found = loadAll(web)
        compare(wanted, found)
    } ?: Result(Match.UNKNOWN, 0.0)

    /** Resultado puro de comparar las huellas ya cargadas. */
    internal fun compare(wanted: List<CoverHash.Print>, found: List<CoverHash.Print>): Result {
        var lowest: Double? = null
        for (webPrint in found) {
            if (wanted.any { CoverHash.same(webPrint, it) }) return Result(Match.SAME, 0.0)
            val penalty = wanted.mapNotNull { CoverHash.penalty(webPrint, it) }.minOrNull() ?: continue
            lowest = minOf(lowest ?: penalty, penalty)
        }
        return Result(Match.UNKNOWN, lowest ?: 0.0)
    }

    private suspend fun prints(context: Context, url: String): CoverHash.Print? {
        synchronized(printCache) { printCache[url] }?.let { return it }
        val print = runCatchingCoop {
            val request = ImageRequest.Builder(context).data(url).size(WIDTH, HEIGHT).allowHardware(false).build()
            val result = withTimeoutOrNull(TIMEOUT) { SingletonImageLoader.get(context).execute(request) } as? SuccessResult
            val bitmap = result?.image?.toBitmap() ?: return@runCatchingCoop null
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            CoverHash.prints(pixels, bitmap.width, bitmap.height)
        }.getOrNull()
        if (print != null) synchronized(printCache) { printCache[url] = print }
        return print
    }
}
