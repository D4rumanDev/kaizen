package app.kaizen.source

import android.content.Context
import app.kaizen.commons.runCatchingCoop
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** Compara la carátula de la web con la de AniList ([CoverHash]): [Match.SAME] si alguna coincide; si no, [Match.UNKNOWN] y lo que resta la que menos difiere. Sin imágenes no resta. */
internal object CoverMatch {
    /** Cuántas carátulas de las webs se miran como mucho. */
    private const val MAX_WEB = 3
    private const val WIDTH = 96
    private const val HEIGHT = 144
    private val TIMEOUT = 8.seconds

    /** El resultado de comparar: si es la misma imagen y, si no lo es, lo que resta del parecido ([CoverHash.penalty]; 0 sin imágenes que comparar). */
    class Result(val match: Match, val penalty: Double)

    suspend fun measure(context: Context, web: List<String>, anilist: String?): Result = withContext(Dispatchers.IO) {
        val wanted = anilist?.let { prints(context, it) } ?: return@withContext Result(Match.UNKNOWN, 0.0)
        var lowest: Double? = null
        for (url in web.take(MAX_WEB)) {
            val found = prints(context, url) ?: continue
            if (CoverHash.same(found, wanted)) return@withContext Result(Match.SAME, 0.0)
            val penalty = CoverHash.penalty(found, wanted) ?: continue
            lowest = minOf(lowest ?: penalty, penalty)
        }
        Result(Match.UNKNOWN, lowest ?: 0.0)
    }

    private suspend fun prints(context: Context, url: String): CoverHash.Print? = runCatchingCoop {
        val request = ImageRequest.Builder(context).data(url).size(WIDTH, HEIGHT).allowHardware(false).build()
        val result = withTimeoutOrNull(TIMEOUT) { SingletonImageLoader.get(context).execute(request) } as? SuccessResult
        val bitmap = result?.image?.toBitmap() ?: return@runCatchingCoop null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        CoverHash.prints(pixels, bitmap.width, bitmap.height)
    }.getOrNull()
}
