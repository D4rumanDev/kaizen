package app.kaizen.commons

import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress

/** El desvío de bloqueos: solo sobre lo que la red resolvió, solo IP de Cloudflare, nunca con TLS permisivo y sin tocar lo que no está bloqueado. */
class BlockDetourTest {
    private var now = 1_000_000L
    private var blockedNow: Set<String>? = setOf("188.114.96.5", "188.114.97.5")
    private fun ip(a: Int, b: Int, c: Int, d: Int) = InetAddress.getByAddress(byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte()))
    private fun ip(host: String, a: Int, b: Int, c: Int, d: Int) = InetAddress.getByAddress(host, byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte()))
    private val blockedIps = listOf(ip(188, 114, 96, 5), ip(188, 114, 97, 5))
    private val free = ip(104, 21, 43, 141)

    @Before
    fun setUp() {
        BlockDetour.reset()
        BlockDetour.enabled = { true }
        BlockDetour.permissive = { false }
        BlockDetour.blocked = { blockedNow }
        BlockDetour.clock = { now }
        // La app ya ha visto resolver otra web de Cloudflare con una IP libre.
        BlockDetour.apply("verani.me", listOf(free))
    }

    @After
    fun tearDown() = BlockDetour.reset()

    @Test
    fun `reconoce los rangos de Cloudflare y solo IPv4`() {
        assertTrue(CloudflareRanges.contains(ip(188, 114, 96, 5)))
        assertTrue(CloudflareRanges.contains(ip(104, 21, 43, 141)))
        assertTrue(CloudflareRanges.contains(ip(172, 67, 180, 52)))
        assertFalse(CloudflareRanges.contains(ip(104, 32, 0, 1)))
        assertFalse(CloudflareRanges.contains(ip(8, 8, 8, 8)))
        assertFalse(CloudflareRanges.contains(ip(0, 0, 0, 0)))
        assertFalse(CloudflareRanges.contains(InetAddress.getByName("2606:4700::6810:5d72")))
    }

    @Test
    fun `si todas las IP estan bloqueadas se usa otra de Cloudflare con el nombre de la web`() {
        val result = BlockDetour.apply("animeav1.com", blockedIps)
        assertEquals(listOf("104.21.43.141"), result.map { it.hostAddress })
        assertEquals("animeav1.com", result.single().hostName)
        assertTrue(BlockDetour.isDetoured("animeav1.com"))
    }

    @Test
    fun `si queda alguna IP libre entre las de la red solo se quitan las bloqueadas`() {
        val mixed = listOf(ip(188, 114, 96, 5), ip(188, 114, 98, 7))
        assertEquals(listOf("188.114.98.7"), BlockDetour.apply("animeav1.com", mixed).map { it.hostAddress })
        assertFalse(BlockDetour.isDetoured("animeav1.com"))
    }

    @Test
    fun `sin bloqueo o sin saber si lo hay no toca nada`() {
        blockedNow = emptySet()
        assertEquals(blockedIps, BlockDetour.apply("animeav1.com", blockedIps))
        blockedNow = null
        assertEquals(blockedIps, BlockDetour.apply("animeav1.com", blockedIps))
    }

    @Test
    fun `no sustituye lo que no es de Cloudflare ni lo que la red no resolvio`() {
        val other = listOf(ip(93, 184, 216, 34))
        blockedNow = setOf("93.184.216.34")
        assertEquals(other, BlockDetour.apply("example.com", other))
        assertTrue(BlockDetour.apply("filtrado.example", emptyList()).isEmpty())
        // 0.0.0.0 es lo que contesta un filtro de la red: se deja tal cual.
        val sink = listOf(ip(0, 0, 0, 0))
        assertEquals(sink, BlockDetour.apply("filtrado.example", sink))
    }

    @Test
    fun `apagado o con TLS permisivo no actua`() {
        BlockDetour.enabled = { false }
        assertEquals(blockedIps, BlockDetour.apply("animeav1.com", blockedIps))
        BlockDetour.enabled = { true }
        BlockDetour.permissive = { true }
        assertEquals(blockedIps, BlockDetour.apply("animeav1.com", blockedIps))
        assertFalse(BlockDetour.force("animeav1.com", blockedIps))
    }

    @Test
    fun `una IP bloqueada nunca se elige como alternativa`() {
        BlockDetour.apply("otra.example", listOf(ip(188, 114, 97, 5)))
        blockedNow = setOf("188.114.96.5", "188.114.97.5", "104.21.43.141")
        // Con la lista conocida y todas las candidatas bloqueadas no hay a dónde ir.
        assertEquals(blockedIps, BlockDetour.apply("animeav1.com", blockedIps))
    }

    @Test
    fun `tras un fallo de conexion con la lista desconocida se fuerza una IP alternativa`() {
        blockedNow = null
        val network = listOf(ip(188, 114, 96, 5))
        assertTrue(BlockDetour.force("animeav1.com", network))
        assertTrue(BlockDetour.isForced("animeav1.com"))
        assertEquals(listOf("104.21.43.141"), BlockDetour.apply("animeav1.com", network).map { it.hostAddress })
        // Pasado el plazo vuelve a la red.
        now += 3 * 60_000L
        assertFalse(BlockDetour.isForced("animeav1.com"))
        assertEquals(network, BlockDetour.apply("animeav1.com", network))
    }

    @Test
    fun `la IP alternativa que no sirvio se descarta un rato`() {
        blockedNow = null
        val network = listOf(ip(188, 114, 96, 5))
        BlockDetour.force("animeav1.com", network)
        BlockDetour.apply("animeav1.com", network)
        BlockDetour.clear("animeav1.com")
        assertFalse(BlockDetour.force("animeav1.com", network))
        now += 11 * 60_000L
        assertTrue(BlockDetour.force("animeav1.com", network))
    }

    @Test
    fun `por el DNS de las fuentes un nombre filtrado sigue fallando y el bloqueado se desvia`() {
        FallbackDns.system = Dns { host -> if (host == "filtrado.example") throw java.net.UnknownHostException(host) else blockedIps }
        try {
            assertTrue(runCatching { FallbackDns.lookup("filtrado.example") }.exceptionOrNull() is java.net.UnknownHostException)
            assertEquals(listOf("104.21.43.141"), FallbackDns.lookup("animeav1.com").map { it.hostAddress })
        } finally {
            FallbackDns.system = Dns.SYSTEM
        }
    }

    @Test
    fun `una IPv6 sola entre las de la red no evita el desvio`() {
        val mixed = listOf(ip(188, 114, 96, 5), InetAddress.getByName("2606:4700::6810:5d72"))
        assertEquals(listOf("104.21.43.141"), BlockDetour.apply("animeav1.com", mixed).map { it.hostAddress })
    }

    @Test
    fun `tras un desvio automatico que no sirve no se repite con las mismas IP y la alternativa se descarta`() {
        BlockDetour.apply("animeav1.com", blockedIps)
        assertTrue(FallbackDns.isPreferred("animeav1.com"))
        FallbackDns.forget("animeav1.com")
        assertEquals(blockedIps, BlockDetour.apply("animeav1.com", blockedIps))
    }

    @Test
    fun `una IP vista hace mucho ya no se ofrece como alternativa`() {
        now += 6 * 3_600_000L + 60_000L
        assertEquals(blockedIps, BlockDetour.apply("animeav1.com", blockedIps))
    }

    @Test
    fun `una IP vista hace unas horas sigue valiendo (el reinicio de la app no la pierde)`() {
        now += 31 * 60_000L
        assertTrue(BlockDetour.apply("animeav1.com", blockedIps) != blockedIps)
    }

    @Test
    fun `la marca de una IP ya conocida tambien se guarda, si no caduca al reiniciar`() {
        val saved = mutableListOf<String>()
        BlockDetour.store = { saved += it }
        BlockDetour.apply("verani.me", listOf(free))
        assertTrue("hace menos de diez minutos no se vuelve a guardar", saved.isEmpty())
        now += 11 * 60_000L
        BlockDetour.apply("verani.me", listOf(free))
        assertEquals(1, saved.size)
        assertEquals(now, BlockDetour.decodePool(saved.single())["104.21.43.141"])
    }

    @Test
    fun `lo guardado se lee igual y la basura se ignora`() {
        val pool = mapOf("104.21.43.141" to 123L, "172.67.180.52" to 456L)
        assertEquals(pool, BlockDetour.decodePool(BlockDetour.encodePool(pool)))
        assertEquals(mapOf("1.2.3.4" to 5L), BlockDetour.decodePool("1.2.3.4:5,basura,6.7.8.9:x,::,"))
        assertEquals(emptyMap<String, Long>(), BlockDetour.decodePool(""))
    }

    @Test
    fun `el informe de arreglar conexion dice lo que cambio en los ajustes`() {
        val ok = HostGate.CheckResult(true, 200, 300, null)
        val bad = HostGate.CheckResult(false, null, 6000, "SocketTimeoutException")
        val report = ConnectionDoctor.Report(mapOf("a.example" to ok, "b.example" to ok, "c.example" to bad), setOf("a.example", "c.example"), detourEnabled = true, warp = "túnel «solo con bloqueo» activado")
        assertEquals("2 de 3 responden · LaLiga bloquea 2, recuperadas 1 · desvío de IP activado · túnel «solo con bloqueo» activado", report.summary())
        assertEquals("1 de 1 responden", ConnectionDoctor.Report(mapOf("a.example" to ok), emptySet(), detourEnabled = false, warp = null).summary())
    }

    @Test
    fun `el camino de cada web se dice con una sola funcion`() {
        assertEquals(ConnectionDoctor.Route.NETWORK, ConnectionDoctor.routeOf("verani.me"))
        BlockDetour.apply("animeav1.com", blockedIps)
        assertEquals(ConnectionDoctor.Route.DETOUR, ConnectionDoctor.routeOf("animeav1.com"))
        assertEquals(ConnectionDoctor.Route.WARP, ConnectionDoctor.routeOf("animeav1.com", warpUp = true))
        assertEquals("tiempo agotado", ConnectionDoctor.explain("SocketTimeoutException"))
        assertTrue("DNS" in ConnectionDoctor.explain("UnknownHostException").orEmpty())
        assertEquals("otra", ConnectionDoctor.explain("otra"))
    }
}
