package app.kaizen.commons

import app.kaizen.commons.warp.WarpMode
import app.kaizen.commons.warp.WarpTunnel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * El diagnóstico y la reparación de la conexión con las fuentes, en un solo sitio para la pantalla «Fuentes»: por qué camino va cada una
 * ([routeOf]), qué significa un fallo ([explain]) y qué hace «Arreglar conexión» ([repair]). Los caminos, de menos a más invasivo: la red tal cual,
 * otra IP de Cloudflare ([BlockDetour]), el DNS de relevo ([FallbackDns]) y el túnel ([WarpTunnel]).
 */
object ConnectionDoctor {
    enum class Route(val label: String) {
        NETWORK("por la red"),
        DETOUR("por otra IP de Cloudflare"),
        RELAY("por el DNS de relevo"),
        WARP("por WARP")
    }

    /** El camino por el que sale ahora el tráfico a [host]; con el túnel subido va todo por él (la app entera entra en el túnel). */
    fun routeOf(host: String, warpUp: Boolean = false): Route = when {
        warpUp -> Route.WARP
        BlockDetour.isDetoured(host) || BlockDetour.isForced(host) -> Route.DETOUR
        FallbackDns.isRelayed(host) -> Route.RELAY
        else -> Route.NETWORK
    }

    /** El fallo de una comprobación ([HostGate.CheckResult.error], el nombre de la excepción) dicho para una persona; lo desconocido se deja tal cual. */
    fun explain(error: String?): String? = when (error) {
        null -> null
        "UnknownHostException" -> "tu DNS no resuelve el nombre: filtro o dominio caído"
        "SocketTimeoutException" -> "tiempo agotado"
        "ConnectException", "NoRouteToHostException" -> "no se puede conectar"
        "CertificateNotYetValidException", "CertificateExpiredException" -> "certificado fuera de fecha: revisa la hora de la tele"
        "SSLHandshakeException", "SSLPeerUnverifiedException" -> "certificado no válido"
        else -> error
    }

    /** Lo que hizo [repair]: cuántas webs se comprobaron y respondieron, cuántas estaban bloqueadas por el operador y cuántas de ellas se recuperaron. */
    data class Report(val results: Map<String, HostGate.CheckResult>, val blocked: Set<String>, val detourEnabled: Boolean, val warp: String?) {
        val responding get() = results.count { it.value.ok }
        val rescued get() = blocked.count { results[it]?.ok == true }

        fun summary(): String = buildString {
            append("$responding de ${results.size} responden")
            if (blocked.isNotEmpty()) append(" · LaLiga bloquea ${blocked.size}, recuperadas $rescued")
            // Lo que cambió en los ajustes se dice siempre: la tarjeta no avisa de antemano, el resultado sí.
            if (detourEnabled) append(" · desvío de IP activado")
            warp?.let { append(" · $it") }
        }
    }

    /**
     * Arregla la conexión con una pulsación: enciende el desvío de IP, vuelve a leer los bloqueos, comprueba [hosts] (lo que responde sale de su pausa) y,
     * si alguna sigue bloqueada y el túnel está apagado, lo pone en «solo con bloqueo». **Cambia ajustes** (desvío y modo del túnel) y [Report.summary] lo dice.
     * El desvío no toca el DNS de la red; el túnel sí: dentro de él las consultas van al DNS de relevo (mejora pendiente: que respete el de la red).
     */
    suspend fun repair(hosts: List<String>): Report = withContext(Dispatchers.IO) {
        val detourWasOff = !KaizenSettings.detourBlocks
        KaizenSettings.detourBlocks = true
        val blocked = LaLigaBlock.blockedHostsOrNull(hosts, force = true).orEmpty()
        var results = checkAll(hosts)
        var warp: String? = null
        if (blocked.any { results[it]?.ok != true } && WarpMode.of(KaizenSettings.warpMode) == WarpMode.OFF) {
            KaizenSettings.warpMode = WarpMode.ON_BLOCK.label
            warp = WarpTunnel.evaluate() ?: "túnel «solo con bloqueo» activado"
            results = checkAll(hosts)
        }
        Report(results, blocked, detourWasOff, warp)
    }

    /** Comprueba todas las webs, como mucho [PARALLEL_CHECKS] a la vez: la lista de fuentes crece y la tele no debe abrir una conexión por cada una de golpe. */
    private suspend fun checkAll(hosts: List<String>): Map<String, HostGate.CheckResult> = coroutineScope {
        val slots = Semaphore(PARALLEL_CHECKS)
        hosts.map { host -> async { host to slots.withPermit { HostGate.check("https://$host/") } } }.awaitAll().toMap()
    }

    private const val PARALLEL_CHECKS = 6
}
