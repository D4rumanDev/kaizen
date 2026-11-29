package app.kaizen.commons

import app.kaizen.commons.warp.WarpRoutes
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo que lleva el túnel WARP: todo internet menos la red local, sin que sobre ni falte ninguna dirección. */
class WarpRoutesTest {
    @Test
    fun `la red local no va por el tunel`() {
        listOf("10.1.0.1", "10.1.0.2", "192.168.1.50", "172.16.0.1", "172.31.255.254", "100.64.0.1", "127.0.0.1", "169.254.10.10", "0.0.0.0", "224.0.0.251", "255.255.255.255", "fe80::1", "fc00::1", "fd12:3456::1", "ff02::1")
            .forEach { assertFalse("$it debe quedar fuera del túnel", WarpRoutes.routed(it)) }
    }

    @Test
    fun `internet si va por el tunel incluidos los bordes de los rangos privados`() {
        listOf("1.1.1.1", "8.8.8.8", "188.114.96.5", "104.21.43.141", "9.255.255.255", "11.0.0.0", "172.15.255.255", "172.32.0.0", "192.167.255.255", "192.169.0.0", "100.63.255.255", "100.128.0.0", "2606:4700::6810:5d72", "2a00:1450::1")
            .forEach { assertTrue("$it debe ir por el túnel", WarpRoutes.routed(it)) }
    }

    @Test
    fun `no sobra ni falta ninguna direccion IPv4`() {
        // Total 2^32 menos lo excluido: si una red se solapara o dejara un hueco, la cuenta no cuadraría.
        assertEquals(BigInteger.ONE.shiftLeft(32) - WarpRoutes.excludedV4Count(), WarpRoutes.v4Count())
    }

    @Test
    fun `las redes salen en el formato de WireGuard y sin repetirse`() {
        val allowed = WarpRoutes.allowed()
        assertEquals(allowed.size, allowed.toSet().size)
        assertTrue(allowed.all { Regex("""^[0-9a-f.:]+/\d{1,3}$""").matches(it) })
        assertTrue("el tamaño de la lista es razonable para WireGuard", allowed.size < 100)
    }
}
