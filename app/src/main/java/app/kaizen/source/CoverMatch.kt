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

    suspend fun of(context: Context, web: List<String>, anilist: String?): Match = withContext(Dispatchers.IO) {
        val wanted = anilist?.let { hash(context, it) } ?: return@withContext Match.UNKNOWN
        val found = web.take(MAX_WEB).any { url -> hash(context, url)?.let { CoverHash.same(it, wanted) } == true }
        if (found) Match.SAME else Match.UNKNOWN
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
