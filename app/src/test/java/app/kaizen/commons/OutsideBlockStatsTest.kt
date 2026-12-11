package app.kaizen.commons

import app.kaizen.domain.Cause
import app.kaizen.domain.ConnectionStats
import app.kaizen.domain.ConnectionStats.Kind
import app.kaizen.domain.mainCause
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.TimeZone
import javax.net.ssl.SSLHandshakeException

/** Lo que causa la red o el operador (DNS que filtra, bloqueo de LaLiga) no se le carga al servidor ni a la fuente. */
class OutsideBlockStatsTest {
    private class MemoryStorage : ConnectionStats.Storage {
        val data = linkedMapOf<String, String>()
        override fun all(): Map<String, String> = data.toMap()
        override fun put(key: String, value: String) { data[key] = value }
        override fun remove(keys: Collection<String>) { keys.forEach { data.remove(it) } }
    }

    private val originalStorage = ConnectionStats.storage
    private val originalResolver = FallbackDns.resolver
    private val blockedIp = byteArrayOf(188.toByte(), 114, 96, 5)
    private val freeIp = byteArrayOf(104, 26, 15, 71)

    @Before
    fun setUp() {
        ConnectionStats.storage = MemoryStorage()
        ConnectionStats.zone = { TimeZone.getTimeZone("UTC") }
        FallbackDns.reset()
        BlockDetour.blocked = { setOf("188.114.96.5") }
        // La red solo resuelve bloqueado.example (a una IP de la lista) y libre.example; el DNS de relevo conoce además filtrado.example.
        FallbackDns.system = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = when (hostname) {
                "bloqueado.example", "www.bloqueado.example" -> listOf(InetAddress.getByAddress(hostname, blockedIp))
                "libre.example" -> listOf(InetAddress.getByAddress(hostname, freeIp))
                else -> throw UnknownHostException(hostname)
            }
        }
        FallbackDns.resolver = { host -> if (host == "filtrado.example") listOf(InetAddress.getByAddress(host, freeIp)) else emptyList() }
    }

    @After
    fun tearDown() {
        ConnectionStats.storage = originalStorage
        ConnectionStats.zone = { TimeZone.getDefault() }
        FallbackDns.reset()
        FallbackDns.system = Dns.SYSTEM
        FallbackDns.resolver = originalResolver
    }

    private fun unresolved(host: String) = UnknownHostException("Unable to resolve host \"$host\": No address associated with hostname")

    @Test
    fun `un nombre que solo falla en tu DNS es un bloqueo y uno que no existe en ninguno sigue siendo del servidor`() {
        assertEquals(Cause.DNS_FILTERED, AppErrors.connectionCause(unresolved("filtrado.example")))
        assertEquals(Cause.DNS, AppErrors.connectionCause(unresolved("muerto.example")))
        // Sin el nombre en el mensaje vale el del host que se pedía.
        assertEquals(Cause.DNS_FILTERED, AppErrors.connectionCause(UnknownHostException(), "filtrado.example"))
    }

    @Test
    fun `si el DNS de relevo no contesta no se sabe de quien es y no se le carga a nadie`() {
        FallbackDns.resolver = { null }
        assertEquals(Cause.DNS_UNKNOWN, AppErrors.connectionCause(unresolved("sinrespuesta.example")))
        FallbackDns.reset()
        FallbackDns.resolver = { throw java.io.IOException("puerto 853 cerrado") }
        assertEquals(Cause.DNS_UNKNOWN, AppErrors.connectionCause(unresolved("sinpuerto.example")))
        // Un nombre al que no se pregunta fuera (de la red de casa) se queda como estaba.
        assertEquals(Cause.DNS, AppErrors.connectionCause(unresolved("nas.local")))
        repeat(3) { ConnectionStats.record(Kind.SERVER, "Voe", false, Cause.DNS_UNKNOWN) }
        assertTrue(ConnectionStats.rows().isEmpty())
    }

    @Test
    fun `una direccion vacia del filtro es un bloqueo de DNS y el equipo propio no`() {
        assertEquals(Cause.DNS_FILTERED, AppErrors.connectionCause(ConnectException("Failed to connect to ads.example/0.0.0.0:443")))
        assertEquals(Cause.CONNECTION, AppErrors.connectionCause(ConnectException("Failed to connect to localhost/127.0.0.1:8080")))
        assertEquals(Cause.CONNECTION, AppErrors.connectionCause(ConnectException("Failed to connect to libre.example/104.26.15.71:443")))
    }

    @Test
    fun `sin IP en el error se miran las del host para saber si es LaLiga`() {
        listOf(SocketTimeoutException("timeout"), ConnectException("Connection reset"), SSLHandshakeException("handshake")).forEach {
            assertEquals(it.toString(), Cause.LALIGA, AppErrors.connectionCause(it, "bloqueado.example"))
        }
        assertEquals(Cause.TIMEOUT, AppErrors.connectionCause(SocketTimeoutException("timeout"), "libre.example"))
        assertEquals(Cause.TIMEOUT, AppErrors.connectionCause(SocketTimeoutException("timeout"), null))
        // El error que sí dice una IP libre manda sobre las del host.
        assertEquals(Cause.CONNECTION, AppErrors.connectionCause(ConnectException("Failed to connect to bloqueado.example/104.26.15.71:443"), "bloqueado.example"))
        BlockDetour.blocked = { null }
        assertEquals(Cause.TIMEOUT, AppErrors.connectionCause(SocketTimeoutException("timeout"), "bloqueado.example"))
    }

    @Test
    fun `si la app va por el DNS de relevo el fallo no se achaca a LaLiga, tampoco con www`() {
        BlockDetour.enabled = { false }; BlockDetour.permissive = { false }
        FallbackDns.resolver = { host -> listOf(InetAddress.getByAddress(host, freeIp)) }
        // La fuente se anota sin «www.», pero el relevo se apunta con el nombre que se pidió.
        listOf("bloqueado.example", "www.bloqueado.example").forEach { relayed ->
            assertTrue(FallbackDns.prefer(relayed))
            assertEquals(relayed, Cause.TIMEOUT, AppErrors.connectionCause(SocketTimeoutException("timeout"), "bloqueado.example"))
            FallbackDns.forget(relayed)
        }
        assertEquals(Cause.LALIGA, AppErrors.connectionCause(SocketTimeoutException("timeout"), "bloqueado.example"))
    }

    @Test
    fun `el bloqueo de DNS no suma a los fallos y no sale como causa principal`() {
        repeat(5) { ConnectionStats.record(Kind.SERVER, "Voe", false, Cause.DNS_FILTERED) }
        repeat(2) { ConnectionStats.record(Kind.SERVER, "Voe", false, Cause.LALIGA) }
        assertTrue(ConnectionStats.rows().isEmpty())
        ConnectionStats.record(Kind.SERVER, "Voe", false, Cause.NOT_FOUND)
        assertEquals(1, ConnectionStats.rows().single().total)
        assertEquals(Cause.NOT_FOUND, ConnectionStats.mainCause(ConnectionStats.errorRows(), Kind.SERVER, "Voe"))
    }
}
