package app.kaizen.commons

import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.File
import kotlin.time.Duration.Companion.seconds

/**
 * Kaizen: cliente HTTP compartido de la app (antes NoSSLOkHttpClient, que creaba un cliente
 * nuevo y sin validación TLS en cada llamada). Valida según [TlsPolicy].
 */
object AppHttpClient {
    private val appCache by lazy { Cache(File(safeContext.cacheDir, "okhttpcache"), 10 * 1024 * 1024) }

    /** Una petición sin User-Agent propio sale con el de la app (ver UserAgent), no con el «okhttp/x.y» por defecto. */
    private val userAgentInterceptor = Interceptor { chain ->
        val request = chain.request()
        chain.proceed(if (request.header("User-Agent") != null) request else request.newBuilder().header("User-Agent", UserAgent.current()).build())
    }

    private val baseLazy = lazy {
        val socketFactory = TlsPolicy.sslContext.socketFactory
        OkHttpClient.Builder()
            .connectTimeout(KaizenSettings.timeoutTime.seconds)
            .readTimeout(KaizenSettings.timeoutTime.seconds)
            .sslSocketFactory(socketFactory, TlsPolicy.trustManager)
            .hostnameVerifier(TlsPolicy.hostnameVerifier)
            .addInterceptor(userAgentInterceptor)
            .addNetworkInterceptor(ClockCheck.interceptor)
            .build()
    }
    private val base: OkHttpClient by baseLazy

    private val strictLazy = lazy { strictClient(base, KaizenSettings.timeoutTime) }

    /**
     * Sin pasar por [TlsPolicy]: validación del sistema siempre, aunque el usuario ponga «permisiva» para arreglar un servidor de vídeo. Para los
     * servicios de terceros (AniList, AniSkip), cuyas respuestas se guardan: un certificado falso no debe poder falsear enlaces ni fichas.
     */
    fun strict(): OkHttpClient = strictLazy.value

    /**
     * Cliente de validación TLS del sistema. Comparte dispatcher y pool con [shared] para que [shutdown] también lo corte; no comparte la fábrica de
     * sockets, así que una conexión abierta con la política permisiva no se reutiliza aquí.
     */
    internal fun strictClient(shared: OkHttpClient, seconds: Long): OkHttpClient {
        return OkHttpClient.Builder()
            .dispatcher(shared.dispatcher)
            .connectionPool(shared.connectionPool)
            .connectTimeout(seconds.seconds)
            .readTimeout(seconds.seconds)
            .addInterceptor(userAgentInterceptor)
            .addNetworkInterceptor(ClockCheck.interceptor)
            .build()
    }

    /** Cliente con caché en disco, para páginas y API. */
    private val cached: OkHttpClient by lazy { base.newBuilder().cache(appCache).build() }

    fun get(): OkHttpClient = cached

    /** Sin caché: para vídeo (el proxy) y descargas grandes. */
    fun streaming(): OkHttpClient = base

    /**
     * Sin caché y **resolviendo con [FallbackDns]**: el DNS de la red con el desvío de IP de Cloudflare ([BlockDetour]) cuando un operador bloquea las IP de una web (los partidos de
     * LaLiga). Es el cliente de todo lo que no son fuentes y sale a internet: vídeo del reproductor ([video]), carátulas y proxy local. Quien lo use añade [DetourRetry] **después** de
     * sus propios interceptores (HostGate), para que el reintento cuente como una sola petición.
     */
    fun routed(): OkHttpClient = routedLazy.value
    private val routedLazy = lazy { base.newBuilder().dns(FallbackDns).build() }

    /**
     * El cliente con validación TLS **siempre estricta** ([strict]) que también rodea los bloqueos: DNS de la app y reintento por otro camino. Para lo que no son fuentes ni vídeo
     * y no admite validación permisiva (AniList, AniSkip, las actualizaciones de la app). Quien lo use ajusta sus tiempos con `newBuilder()`.
     */
    fun strictRouted(): OkHttpClient = strictRoutedLazy.value
    private val strictRoutedLazy = lazy { strict().newBuilder().dns(FallbackDns).addInterceptor(DetourRetry).build() }

    /** El cliente del reproductor interno: [routed] con el reintento por otro camino (el reproductor ya pasa por HostGate en su propia capa). */
    fun video(): OkHttpClient = videoLazy.value
    private val videoLazy = lazy { routed().newBuilder().addInterceptor(DetourRetry).build() }

    /** Cancela las peticiones en curso y cierra las conexiones abiertas (comparten dispatcher y pool). */
    fun shutdown() {
        if (!baseLazy.isInitialized()) return
        base.dispatcher.cancelAll()
        // Cerrar un socket TLS escribe en la red: en el hilo principal (la salida con doble Atrás) lanza
        // NetworkOnMainThreadException con el proveedor TLS del sistema.
        Thread({ base.connectionPool.evictAll() }, "kaizen-http-shutdown").start()
    }
}
