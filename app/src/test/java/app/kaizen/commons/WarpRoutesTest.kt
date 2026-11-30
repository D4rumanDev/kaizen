package app.kaizen.commons

import app.kaizen.commons.warp.WarpRoutes
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo que lleva el túnel WARP: todo internet menos la red local, sin que sobre ni falte ninguna dirección. */
class WarpRoutesTest {
    // Cálculo propio del test, a partir solo del texto de `allowed()`: no reutiliza el código de WarpRoutes, así que no se comprueba contra sí mismo.
    private fun cidr(text: String): Triple<BigInteger, Int, Int> {
        val (address, bits) = text.split('/')
        val bytes = java.net.InetAddress.getByName(address).address
        return Triple(BigInteger(1, bytes), bits.toInt(), bytes.size * 8)
    }

    /** ¿Va [address] por el túnel? Dentro de alguna de las redes de `allowed()` de su misma familia. */
    private fun routed(address: String): Boolean {
        val bytes = java.net.InetAddress.getByName(address).address
        val ip = BigInteger(1, bytes)
        val total = bytes.size * 8
        return WarpRoutes.allowed().map(::cidr).any { (base, bits, size) -> size == total && ip.shiftRight(total - bits) == base.shiftRight(total - bits) }
    }

    /** Las redes IPv4 que deben quedar fuera del túnel (la red local y lo reservado), escritas aquí a mano a propósito. */
    // Solo los prefijos, en este orden: «esta red», red privada de clase A, CGNAT, bucle local, enlace local, red privada de clase B, red privada de clase C y multicast con reservado.
    private val excludedV4Prefixes = listOf(8, 8, 10, 8, 16, 12, 16, 3)

    /** Cuántas direcciones IPv4 suman redes con esos [prefixes]. */
    private fun v4Size(prefixes: List<Int>): BigInteger = prefixes.fold(BigInteger.ZERO) { acc, bits -> acc + BigInteger.ONE.shiftLeft(32 - bits) }

    @Test
    fun `la red local no va por el tunel`() {
        listOf("10.1.0.1", "10.1.0.2", "192.168.1.50", "172.16.0.1", "172.31.255.254", "100.64.0.1", "127.0.0.1", "169.254.10.10", "0.0.0.0", "224.0.0.251", "255.255.255.255", "fe80::1", "fc00::1", "fd12:3456::1", "ff02::1")
            .forEach { assertFalse("$it debe quedar fuera del túnel", routed(it)) }
    }

    @Test
    fun `internet si va por el tunel incluidos los bordes de los rangos privados`() {
        listOf("1.1.1.1", "8.8.8.8", "188.114.96.5", "104.21.43.141", "9.255.255.255", "11.0.0.0", "172.15.255.255", "172.32.0.0", "192.167.255.255", "192.169.0.0", "100.63.255.255", "100.128.0.0", "2606:4700::6810:5d72", "2a00:1450::1")
            .forEach { assertTrue("$it debe ir por el túnel", routed(it)) }
    }

    @Test
    fun `no sobra ni falta ninguna direccion IPv4`() {
        // Total 2^32 menos lo excluido: si una red se solapara o dejara un hueco, la cuenta no cuadraría.
        val allowedPrefixes = WarpRoutes.allowed().filter { !it.contains(':') }.map { cidr(it).second }
        assertEquals(BigInteger.ONE.shiftLeft(32) - v4Size(excludedV4Prefixes), v4Size(allowedPrefixes))
    }

    @Test
    fun `las redes salen en el formato de WireGuard y sin repetirse`() {
        val allowed = WarpRoutes.allowed()
        assertEquals(allowed.size, allowed.toSet().size)
        assertTrue(allowed.all { Regex("""^[0-9a-f.:]+/\d{1,3}$""").matches(it) })
        assertTrue("el tamaño de la lista es razonable para WireGuard", allowed.size < 100)
    }
}
