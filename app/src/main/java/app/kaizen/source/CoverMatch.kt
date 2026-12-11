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

/** Compara la carátula de la web con la de AniList ([CoverHash]): [Match.SAME] si alguna coincide; si no, o sin imágenes, [Match.UNKNOWN] (nunca resta). */
internal object CoverMatch {
    /** Cuántas carátulas de las webs se miran como mucho. */
    private const val MAX_WEB = 3
    private const val WIDTH = 96
    private const val HEIGHT = 144
    private val TIMEOUT = 8.seconds

    /** El resultado de comparar: si es la misma imagen y cuánto se parece la que más ([CoverHash.similarity]; null sin imágenes que comparar). */
    class Result(val match: Match, val similarity: Int?)

    suspend fun of(context: Context, web: List<String>, anilist: String?): Match = measure(context, web, anilist).match

    suspend fun measure(context: Context, web: List<String>, anilist: String?): Result = withContext(Dispatchers.IO) {
        val wanted = anilist?.let { hash(context, it) } ?: return@withContext Result(Match.UNKNOWN, null)
        var best: Int? = null
        for (url in web.take(MAX_WEB)) {
            val found = hash(context, url) ?: continue
            val value = CoverHash.similarity(found, wanted) ?: continue
            best = maxOf(best ?: 0, value)
            if (CoverHash.same(found, wanted)) return@withContext Result(Match.SAME, value)
        }
        Result(Match.UNKNOWN, best)
    }

    private suspend fun hash(context: Context, url: String): Long? = runCatchingCoop {
        val request = ImageRequest.Builder(context).data(url).size(WIDTH, HEIGHT).allowHardware(false).build()
        val result = withTimeoutOrNull(TIMEOUT) { SingletonImageLoader.get(context).execute(request) } as? SuccessResult
        val bitmap = result?.image?.toBitmap() ?: return@runCatchingCoop null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        CoverHash.of(pixels, bitmap.width, bitmap.height)
    }.getOrNull()
}
