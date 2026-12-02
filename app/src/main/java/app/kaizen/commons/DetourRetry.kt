package app.kaizen.commons

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Si una petición no llega al servidor (una IP que el operador bloquea, p. ej. en un partido de LaLiga), la repite **una vez** por otro camino: otra IP de Cloudflare o el DNS de
 * relevo ([FallbackDns.retryOtherWay]). Es el único reintento de la app: va como interceptor de aplicación **después** de HostGate (así el reintento cuenta como una sola petición)
 * en todos los clientes que salen a internet: fuentes ([app.kaizen.source.SourceHttp]), vídeo, carátulas, proxy local, extractores ([JsoupBridge]), AniList y actualizaciones
 * ([AppHttpClient.strictRouted]). Una petición con la marca [NoRelay] no se reintenta.
 */
internal object DetourRetry : Interceptor {
    /** La marca de una petición que no debe reintentarse por otro camino (`Request.Builder.tag(NoRelay::class.java, NoRelay)`): lo que el DNS de la red filtra o bloquea se respeta. */
    object NoRelay

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return try {
            chain.proceed(request)
        } catch (e: IOException) {
            // Una petición cancelada (el usuario cierra el capítulo) no es un fallo de conexión: no se reintenta; y una marcada «sin relevo», tampoco.
            if (chain.call().isCanceled() || request.tag(NoRelay::class.java) != null) throw e
            FallbackDns.retryOtherWay(request.url.host, e) { chain.proceed(request) }
        }
    }
}
