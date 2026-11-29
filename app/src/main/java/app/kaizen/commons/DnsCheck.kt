package app.kaizen.commons

import java.net.InetAddress

/**
 * Paso 3 de la red: ¿resuelve el DNS de casa (AdGuard, el router) los nombres de las fuentes? Solo mira lo que el DNS de la red contesta, sin preguntar a ningún
 * otro: un nombre que no resuelve, o que se resuelve a `0.0.0.0` o a una dirección de la red de casa, es un filtro o un dominio que ya no existe.
 */
object DnsCheck {
    /** De [hosts], los que el DNS de la red no resuelve o filtra. [lookup] es el DNS de la red (las pruebas ponen uno falso). */
    fun failing(hosts: Collection<String>, lookup: (String) -> List<InetAddress> = { FallbackDns.system.lookup(it) }): List<String> =
        hosts.filter { host ->
            val addresses = runCatching { lookup(host) }.getOrDefault(emptyList())
            addresses.isEmpty() || addresses.any(PrivateAddress::isPrivate)
        }
}
