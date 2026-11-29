package app.kaizen.commons

import java.net.Inet4Address
import java.net.InetAddress

/**
 * Los rangos IPv4 que Cloudflare publica como suyos (https://www.cloudflare.com/ips-v4, comprobado el 29-nov-2026). Solo una IP de aquí se
 * sustituye por otra al desviar un bloqueo ([BlockDetour]): una dirección que no sea de Cloudflare nunca se elige como destino.
 */
object CloudflareRanges {
    private val CIDRS = listOf(
        "173.245.48.0/20", "103.21.244.0/22", "103.22.200.0/22", "103.31.4.0/22", "141.101.64.0/18", "108.162.192.0/18", "190.93.240.0/20",
        "188.114.96.0/20", "197.234.240.0/22", "198.41.128.0/17", "162.158.0.0/15", "104.16.0.0/13", "104.24.0.0/14", "172.64.0.0/13", "131.0.72.0/22"
    )

    /** Cada rango como (dirección base, máscara) en enteros de 32 bits. */
    private val ranges: List<Pair<Int, Int>> = CIDRS.map { cidr ->
        val (base, bits) = cidr.split('/')
        val mask = if (bits.toInt() == 0) 0 else -1 shl (32 - bits.toInt())
        toInt(base.split('.').map { it.toInt() }) and mask to mask
    }

    private fun toInt(octets: List<Int>): Int = octets.fold(0) { acc, octet -> (acc shl 8) or octet }

    /** ¿Es [address] una IPv4 de Cloudflare? Las IPv6 y todo lo demás, no. */
    fun contains(address: InetAddress): Boolean {
        if (address !is Inet4Address) return false
        val value = toInt(address.address.map { it.toInt() and 0xFF })
        return ranges.any { (base, mask) -> value and mask == base }
    }
}
