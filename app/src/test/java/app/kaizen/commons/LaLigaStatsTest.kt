package app.kaizen.commons

import app.kaizen.domain.isFailing
import app.kaizen.domain.ConnectionStats
import app.kaizen.domain.Cause
import app.kaizen.domain.ConnectionStats.Kind
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.TimeZone

/** Un fallo por una IP de la lista de LaLiga es del operador: ni la fuente ni el servidor lo pagan en sus estadísticas, y el reintento por otro camino es uno solo. */
class LaLigaStatsTest {
    private class MemoryStorage : ConnectionStats.Storage {
        val data = linkedMapOf<String, String>()
        override fun all(): Map<String, String> = data.toMap()
        override fun put(key: String, value: String) { data[key] = value }
        override fun remove(keys: Collection<String>) { keys.forEach { data.remove(it) } }
    }

    private val memory = MemoryStorage()
    private val originalStorage = ConnectionStats.storage
    private val blocked = setOf("188.114.96.5", "188.114.97.5")

    @Before
    fun setUp() {
        ConnectionStats.storage = memory
        ConnectionStats.zone = { TimeZone.getTimeZone("UTC") }
        // reset() deja el desvío con sus valores por defecto: primero eso y después la lista de la prueba.
        FallbackDns.reset()
        BlockDetour.blocked = { blocked }
    }

    @After
    fun tearDown() {
        ConnectionStats.storage = originalStorage
        ConnectionStats.zone = { TimeZone.getDefault() }
        FallbackDns.reset()
        FallbackDns.system = Dns.SYSTEM
    }

    private val cdnTimeout = SocketTimeoutException("failed to connect to cdn.animeav1.com/188.114.96.5 (port 443) from /198.51.100.7 (port 42930) after 8000ms")

    @Test
    fun `un fallo de conexion a una IP de la lista es de LaLiga y a una libre sigue siendo de conexion`() {
        assertEquals(Cause.LALIGA, AppErrors.classify(cdnTimeout, AppErrors.Area.SOURCE, online = true))
        assertEquals(Cause.LALIGA, AppErrors.classify(ConnectException("Failed to connect to animeav1.com/188.114.97.5:443"), AppErrors.Area.SOURCE, online = true))
        assertEquals(Cause.TIMEOUT, AppErrors.classify(SocketTimeoutException("failed to connect to x.com/104.26.15.71 (port 443) after 8000ms"), AppErrors.Area.SOURCE, online = true))
        // Sin lista en caché no se afirma un bloqueo.
        BlockDetour.blocked = { null }
        assertEquals(Cause.TIMEOUT, AppErrors.classify(cdnTimeout, AppErrors.Area.SOURCE, online = true))
        // Una lectura que se agota con una IP bloqueada en el mensaje no es un fallo de conexión.
        BlockDetour.blocked = { blocked }
        assertEquals(Cause.TIMEOUT, AppErrors.classify(SocketTimeoutException("Read timed out"), AppErrors.Area.SOURCE, online = true))
    }

    @Test
    fun `el reproductor cuenta igual y solo cambia timeout y conexion`() {
        assertEquals(Cause.LALIGA, AppErrors.withLaLiga(Cause.TIMEOUT, cdnTimeout))
        assertEquals(Cause.LALIGA, AppErrors.withLaLiga(Cause.CONNECTION, cdnTimeout))
        assertEquals(Cause.NOT_FOUND, AppErrors.withLaLiga(Cause.NOT_FOUND, cdnTimeout))
    }

    @Test
    fun `un fallo de LaLiga no suma a los fallos del servidor pero queda como incidencia`() {
        repeat(5) { ConnectionStats.record(Kind.SERVER, "Streamwish", false, Cause.LALIGA) }
        assertTrue(ConnectionStats.rows().none { it.name == "Streamwish" })
        assertEquals(5, ConnectionStats.errorRows().single { it.cause == Cause.LALIGA && it.name == "Streamwish" }.count)
        val today = ConnectionStats.dayOf(ConnectionStats.clock())
        assertFalse(ConnectionStats.isFailing(ConnectionStats.rows(), Kind.SERVER, "Streamwish", today))
        // Uno real sigue contando.
        repeat(3) { ConnectionStats.record(Kind.SERVER, "Filemoon", false, Cause.TIMEOUT) }
        assertTrue(ConnectionStats.isFailing(ConnectionStats.rows(), Kind.SERVER, "Filemoon", today))
    }

    /** Un cliente cuyo «servidor» falla [failures] veces con un fallo de conexión y después responde 200; cuenta los intentos. */
    private fun flakyClient(failures: Int, attempts: IntArray): okhttp3.OkHttpClient = okhttp3.OkHttpClient.Builder()
        .addInterceptor(DetourRetry)
        .addInterceptor { chain ->
            if (attempts[0]++ < failures) throw ConnectException("Failed to connect to animeav1.com/188.114.97.5:443")
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("ok")
                .body(okhttp3.ResponseBody.create(null, "ok")).build()
        }.build()

    private fun routeAroundBlock() {
        val network = listOf(InetAddress.getByAddress("animeav1.com", byteArrayOf(188.toByte(), 114, 96, 5)))
        FallbackDns.system = Dns { network }
        FallbackDns.resolver = { listOf(InetAddress.getByAddress("animeav1.com", byteArrayOf(9, 9, 9, 9))) }
        BlockDetour.enabled = { false }; BlockDetour.permissive = { false }
    }

    @Test
    fun `el interceptor reintenta una vez un fallo de conexion y respeta la marca de sin relevo`() {
        routeAroundBlock()
        val attempts = IntArray(1)
        val request = okhttp3.Request.Builder().url("https://animeav1.com/").build()
        flakyClient(1, attempts).newCall(request).execute().use { assertEquals(200, it.code) }
        assertEquals("un fallo y un reintento", 2, attempts[0])
        // Marcada «sin relevo»: el fallo sale sin reintentar.
        FallbackDns.reset(); BlockDetour.blocked = { blocked }; routeAroundBlock()
        attempts[0] = 0
        val noRelay = request.newBuilder().tag(DetourRetry.NoRelay::class.java, DetourRetry.NoRelay).build()
        assertTrue(runCatching { flakyClient(1, attempts).newCall(noRelay).execute() }.exceptionOrNull() is ConnectException)
        assertEquals(1, attempts[0])
    }

    @Test
    fun `el fallo de otra IP no descarta las alternativas que sirven y el de una alternativa si`() {
        val cf = { a: Int, b: Int, c: Int, d: Int -> InetAddress.getByAddress("x.example", byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte())) }
        BlockDetour.enabled = { true }; BlockDetour.permissive = { false }
        // El grupo de alternativas aprende de otro nombre de Cloudflare no bloqueado; después animeav1.com, con sus IP bloqueadas, pasa a ellas.
        BlockDetour.apply("otra.example", listOf(cf(104, 26, 15, 71)))
        val swapped = BlockDetour.apply("animeav1.com", listOf(cf(188, 114, 96, 5)))
        assertEquals("104.26.15.71", swapped.single().hostAddress)
        assertTrue(FallbackDns.isPreferred("animeav1.com"))
        // Una petición que conectó a la IP bloqueada (la lista aún sin leer, o el grupo vacío al arrancar): su fallo no dice nada de las alternativas, así que se reintenta.
        assertEquals("ok", FallbackDns.retryOtherWay("animeav1.com", ConnectException("Failed to connect to animeav1.com/188.114.96.5:443")) { "ok" })
        assertTrue("las alternativas siguen en uso", BlockDetour.isDetoured("animeav1.com"))
        // Una que falló en una alternativa sí: no se insiste y se vuelve al DNS de la red.
        val failure = ConnectException("Failed to connect to animeav1.com/104.26.15.71:443")
        assertSame(failure, runCatching { FallbackDns.retryOtherWay("animeav1.com", failure) { "no debe llegar" } }.exceptionOrNull())
        assertFalse(BlockDetour.isDetoured("animeav1.com"))
    }

    @Test
    fun `el reintento por otro camino es uno solo y solo para fallos de conexion`() {
        val network = listOf(InetAddress.getByAddress("animeav1.com", byteArrayOf(188.toByte(), 114, 96, 5)))
        FallbackDns.system = Dns { network }
        FallbackDns.resolver = { listOf(InetAddress.getByAddress("animeav1.com", byteArrayOf(9, 9, 9, 9))) }
        BlockDetour.enabled = { false }; BlockDetour.permissive = { false }
        var retries = 0
        // Lo que no es de conexión se relanza sin reintentar.
        val other = IOException("otro")
        assertSame(other, runCatching { FallbackDns.retryOtherWay("animeav1.com", other) { retries++ } }.exceptionOrNull())
        assertEquals(0, retries)
        // De conexión: se reintenta una vez y se devuelve el resultado del reintento.
        assertEquals("ok", FallbackDns.retryOtherWay("animeav1.com", cdnTimeout) { retries++; "ok" })
        assertEquals(1, retries)
        // Si el reintento también falla, sale su error con el primero anotado, y se vuelve al camino normal.
        FallbackDns.reset(); BlockDetour.enabled = { false }; BlockDetour.permissive = { false }; BlockDetour.blocked = { blocked }
        FallbackDns.system = Dns { network }
        FallbackDns.resolver = { listOf(InetAddress.getByAddress("animeav1.com", byteArrayOf(9, 9, 9, 9))) }
        val again = ConnectException("otra vez")
        val thrown = runCatching { FallbackDns.retryOtherWay<Unit>("animeav1.com", cdnTimeout) { throw again } }.exceptionOrNull()
        assertSame(again, thrown)
        assertTrue(again.suppressed.contains(cdnTimeout))
        assertFalse(FallbackDns.isPreferred("animeav1.com"))
    }
}
