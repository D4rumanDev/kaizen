package app.kaizen.commons

import app.kaizen.source.SourceHttp
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Connection
import org.jsoup.HttpStatusException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Hace con el cliente de la app las peticiones que los extractores de los servidores de vídeo preparan con Jsoup ([jsoupCookies]). La conexión propia de Jsoup
 * (`HttpsURLConnection`) resuelve con el DNS del sistema y no pasa por el desvío de IP ni por el reintento: con un bloqueo de LaLiga fallaba en la IP bloqueada aunque las demás
 * peticiones de la app rodearan el bloqueo (visto en la Shield el 2-dic: la extracción del capítulo falló, se pausó la fuente y subió el túnel). Aquí van por [AppHttpClient.strictRouted]
 * (DNS de la app) con [DetourRetry], siempre con validación TLS estricta como la conexión de Jsoup que sustituye (el modo permisivo es solo de las fuentes). Solo de lectura (GET): la URL, las cabeceras, las cookies y el tiempo de espera son los de la conexión de Jsoup.
 */
internal object JsoupBridge {
    /** Tope del cuerpo (Jsoup cortaba en 2 MB): un servidor roto no puede llenar la memoria de la tele. */
    private const val MAX_BODY_BYTES = 8 * 1024 * 1024
    private val CONNECT_TIMEOUT = 6.seconds

    private val defaultClient: OkHttpClient by lazy { AppHttpClient.strictRouted() }

    /** Para las pruebas: un cliente sin Android (por defecto el de la app). */
    @Volatile internal var clientOverride: OkHttpClient? = null
    private val client: OkHttpClient get() = clientOverride ?: defaultClient

    /**
     * La respuesta de [connection]. Con [ignoreHttpErrors] devuelve también los códigos de error (quien llama los comprueba); sin él, un código de error lanza [HttpStatusException]
     * como el `execute()` de Jsoup.
     */
    fun execute(connection: Connection, ignoreHttpErrors: Boolean): SourceHttp.Reply {
        val jsoup = connection.request()
        val url = jsoup.url().toString()
        val request = Request.Builder().url(url).get().apply {
            // Sin `Accept-Encoding`: si el cliente de OkHttp no lo pone él mismo, no descomprime la respuesta, y una página gzip llegaba como bytes binarios («data: [ not found en
            // https://animeav1.com … 23678 caracteres» de basura, visto en la Shield el 2-dic). Con la suya, OkHttp pide gzip y lo descomprime solo.
            jsoup.headers().forEach { (name, value) -> if (!name.equals("Accept-Encoding", ignoreCase = true)) header(name, value) }
            if (jsoup.cookies().isNotEmpty()) header("Cookie", jsoup.cookies().entries.joinToString("; ") { "${it.key}=${it.value}" })
        }.build()
        RequestCounter.note(url)
        val timeout = jsoup.timeout().takeIf { it > 0 }?.milliseconds
        val call = client.newBuilder().connectTimeout(CONNECT_TIMEOUT).apply { if (timeout != null) readTimeout(timeout) }.build().newCall(request)
        call.execute().use { response ->
            val code = response.code
            if (code >= 400 && !ignoreHttpErrors) throw HttpStatusException("HTTP error fetching URL", code, url)
            val body = response.body
            val bytes = body.source().use { source -> source.request(MAX_BODY_BYTES.toLong()); source.buffer.readByteArray(minOf(source.buffer.size, MAX_BODY_BYTES.toLong())) }
            val headers = response.headers.names().associate { name -> name.lowercase() to response.headers(name).joinToString(", ") }
            return SourceHttp.Reply(code, response.request.url.toString(), bytes, body.contentType()?.charset(), headers, emptyMap())
        }
    }
}
