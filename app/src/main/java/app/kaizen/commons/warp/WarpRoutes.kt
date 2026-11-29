package app.kaizen.commons.warp

import java.math.BigInteger

/**
 * Qué direcciones lleva el túnel WARP: todo internet **menos la red local**. Con `0.0.0.0/0` entero, la NAS (`10.x`), el router y cualquier aparato de casa
 * entraban en el túnel y no llegaban (la sincronización con la NAS fallaba con el túnel subido). Aquí se resta al espacio completo lo que no debe salir:
 * el propio equipo, las redes privadas, el enlace local, la red del operador (CGNAT) y los rangos de multidifusión. La función es pura para probarla sin Android.
 */
object WarpRoutes {
    private data class Net(val base: BigInteger, val bits: Int, val total: Int) {
        val size: BigInteger get() = BigInteger.ONE.shiftLeft(total - bits)
        val last: BigInteger get() = base + size - BigInteger.ONE
        fun contains(other: Net) = other.base >= base && other.last <= last
        fun overlaps(other: Net) = base <= other.last && other.base <= last
        /** `a.b.c.d/n` o, en IPv6, ocho grupos en hexadecimal sin comprimir (`fc00:0:0:0:0:0:0:0/7`), que WireGuard acepta. */
        override fun toString() = if (total == 32) "${(0 until 4).joinToString(".") { base.shiftRight(24 - 8 * it).and(BigInteger.valueOf(255)).toString() }}/$bits"
        else "${(0 until 8).joinToString(":") { base.shiftRight(112 - 16 * it).and(BigInteger.valueOf(0xFFFF)).toString(16) }}/$bits"
    }

    private fun v4(text: String): Net {
        val (address, bits) = text.split('/')
        return Net(address.split('.').fold(BigInteger.ZERO) { acc, part -> acc.shiftLeft(8) + BigInteger.valueOf(part.toLong()) }, bits.toInt(), 32)
    }

    private fun v6(text: String): Net {
        val (address, bits) = text.split('/')
        return Net(BigInteger(1, java.net.InetAddress.getByName(address).address), bits.toInt(), 128)
    }

    private val EXCLUDED_V4 = listOf("0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/3").map(::v4)
    private val EXCLUDED_V6 = listOf("fc00::/7", "fe80::/10", "ff00::/8").map(::v6)

    /** Lo que queda de [whole] al quitar [excluded], como redes CIDR: se parte por la mitad hasta que cada trozo está entero dentro o entero fuera. */
    private fun subtract(whole: Net, excluded: List<Net>): List<Net> = when {
        excluded.none { it.overlaps(whole) } -> listOf(whole)
        excluded.any { it.contains(whole) } -> emptyList()
        else -> {
            val half = whole.size.shiftRight(1)
            subtract(Net(whole.base, whole.bits + 1, whole.total), excluded) + subtract(Net(whole.base + half, whole.bits + 1, whole.total), excluded)
        }
    }

    /** Las redes IPv4 y IPv6 que van por el túnel, en el formato de WireGuard (`a.b.c.d/n`). */
    fun allowed(): List<String> =
        (subtract(v4("0.0.0.0/0"), EXCLUDED_V4) + subtract(v6("::/0"), EXCLUDED_V6)).map { it.toString() }

    private fun parse(cidr: String): Net = if (cidr.contains(':')) v6(cidr) else v4(cidr)

    /** ¿Va [address] por el túnel? Para probarlo: dentro de alguna de las redes de [allowed] de su misma familia. */
    internal fun routed(address: String): Boolean {
        val bytes = java.net.InetAddress.getByName(address).address
        val ip = BigInteger(1, bytes)
        val total = bytes.size * 8
        return allowed().map(::parse).any { it.total == total && ip >= it.base && ip <= it.last }
    }

    /** Cuántas direcciones IPv4 llevan las redes de [allowed] (para comprobar que no sobra ni falta ninguna). */
    internal fun v4Count(): BigInteger = allowed().filter { !it.contains(':') }.fold(BigInteger.ZERO) { acc, cidr -> acc + v4(cidr).size }

    internal fun excludedV4Count(): BigInteger = EXCLUDED_V4.fold(BigInteger.ZERO) { acc, net -> acc + net.size }
}
