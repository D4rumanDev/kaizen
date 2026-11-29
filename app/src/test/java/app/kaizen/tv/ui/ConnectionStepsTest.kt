package app.kaizen.tv.ui

import app.kaizen.bypass.BypassStatus
import app.kaizen.commons.ClockCheck
import app.kaizen.commons.DnsCheck
import app.kaizen.commons.NetworkState
import app.kaizen.commons.warp.WarpMode
import app.kaizen.commons.warp.WarpTunnel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.time.Duration.Companion.hours

/** La ruta de la conexión de «Fuentes»: seis pasos, el primero que falla se ve, y los que dependen de él esperan. */
class ConnectionStepsTest {
    private fun input(
        clock: ClockCheck.Status = ClockCheck.Status(ClockCheck.State.OK),
        network: NetworkState.Mode = NetworkState.Mode.ONLINE,
        transport: String? = "Ethernet",
        dnsFailing: List<String>? = emptyList(),
        blocked: Set<String>? = emptySet(),
        watching: Boolean = true,
        rescued: Int = 0,
        measured: Int = 0,
        warp: WarpTunnel.Snapshot? = WarpTunnel.Snapshot(WarpMode.OFF, consent = true, account = true, up = false)
    ) = ChainInput(clock, network, transport, dnsFailing, blocked, watching, rescued, measured, BypassStatus.Snapshot(), warp)

    private fun health(steps: List<StepState>) = steps.map { it.health }
    private fun step(steps: List<StepState>, id: StepId) = steps.first { it.id == id }

    @Test
    fun `todo bien da seis pasos en verde menos el tunel apagado y ninguno falla`() {
        val steps = buildSteps(input())
        assertEquals(StepId.entries, steps.map { it.id })
        assertNull(firstFailing(steps))
        assertEquals(SourcesHealth.OK, step(steps, StepId.CLOCK).health)
        assertEquals("Hora correcta", step(steps, StepId.CLOCK).text)
        assertTrue("Ethernet" in step(steps, StepId.NETWORK).text)
        assertEquals(SourcesHealth.OK, step(steps, StepId.BLOCKS).health)
        val summary = summarize(steps, "Ethernet")
        assertEquals("Conexión correcta · Ethernet", summary.headline)
        assertTrue(summary.problems.isEmpty())
    }

    @Test
    fun `con la hora mal falla el paso uno y Cloudflare espera`() {
        val steps = buildSteps(input(clock = ClockCheck.Status(ClockCheck.State.SKEWED, 2.hours)))
        assertEquals(StepId.CLOCK, firstFailing(steps)?.id)
        assertEquals(SourcesHealth.WAITING, step(steps, StepId.CLOUDFLARE).health)
        // El DNS y los bloqueos no dependen de la hora: se siguen midiendo.
        assertEquals(SourcesHealth.OK, step(steps, StepId.DNS).health)
        val summary = summarize(steps, "Ethernet")
        assertEquals("Hay un problema con la conexión", summary.headline)
        // Solo sale lo que falla, con cómo arreglarlo fuera de la app; Cloudflare, que espera, no se lista.
        assertEquals(1, summary.problems.size)
        assertEquals("Hora: va 2 h 0 min adelantada. Ajústala en Ajustes de Android › Fecha y hora", summary.problems.single().second)
    }

    @Test
    fun `sin conexion esperan DNS bloqueos y Cloudflare y falla la conexion`() {
        val steps = buildSteps(input(network = NetworkState.Mode.NO_INTERNET, transport = null))
        assertEquals(StepId.NETWORK, firstFailing(steps)?.id)
        listOf(StepId.DNS, StepId.BLOCKS, StepId.CLOUDFLARE).forEach { assertEquals(it.name, SourcesHealth.WAITING, step(steps, it).health) }
        // El túnel se puede cambiar de modo aunque no haya red.
        assertEquals(SourcesHealth.CHECKING, step(steps, StepId.WARP).health)
    }

    @Test
    fun `un DNS que filtra es un aviso con el dominio y no para la ruta`() {
        val steps = buildSteps(input(dnsFailing = listOf("animeflv.net", "mixdrop.ps")))
        val dns = step(steps, StepId.DNS)
        assertEquals(SourcesHealth.PARTIAL, dns.health)
        assertTrue("animeflv.net" in dns.text && "1 más" in dns.text)
        assertNull(firstFailing(steps))
        assertEquals(SourcesHealth.CHECKING, step(buildSteps(input(dnsFailing = null)), StepId.DNS).health)
    }

    @Test
    fun `tres fuentes bloqueadas rescatadas por otro camino son un aviso y no un fallo`() {
        val blocked = setOf("a.example", "b.example", "c.example")
        val rescued = step(buildSteps(input(blocked = blocked, rescued = 3, measured = 3)), StepId.BLOCKS)
        assertEquals(SourcesHealth.PARTIAL, rescued.health)
        assertTrue("3 bloqueadas" in rescued.text && "otro camino" in rescued.text)
        // Sin medir todas, se invita a comprobarlas; medidas y sin respuesta, es un fallo.
        assertTrue("pulsa" in step(buildSteps(input(blocked = blocked, rescued = 1, measured = 1)), StepId.BLOCKS).text)
        val failing = buildSteps(input(blocked = blocked, rescued = 1, measured = 3))
        assertEquals(SourcesHealth.DOWN, step(failing, StepId.BLOCKS).health)
        assertEquals("2 de 3 bloqueadas sin respuesta", step(failing, StepId.BLOCKS).text)
        assertEquals(StepId.BLOCKS, firstFailing(failing)?.id)
    }

    @Test
    fun `la lista de bloqueos que no se pudo leer o apagada no es un fallo`() {
        assertEquals(SourcesHealth.CHECKING, step(buildSteps(input(blocked = null)), StepId.BLOCKS).health)
        assertTrue("hayahora" in step(buildSteps(input(blocked = null)), StepId.BLOCKS).text)
        assertEquals(SourcesHealth.CHECKING, step(buildSteps(input(watching = false)), StepId.BLOCKS).health)
    }

    @Test
    fun `el resumen enseña una linea si todo va y solo los problemas si no`() {
        val rescued = summarize(buildSteps(input(blocked = setOf("a", "b"), rescued = 2, measured = 2)), "Wi-Fi")
        assertEquals("Conexión funcionando, con avisos", rescued.headline)
        assertEquals(listOf(StepId.BLOCKS), rescued.problems.map { it.first.id })
        assertTrue("pulsa" !in rescued.problems.single().second)
        val offline = summarize(buildSteps(input(network = NetworkState.Mode.NO_INTERNET, transport = null)), null)
        assertEquals("Hay un problema con la conexión", offline.headline)
        // Los pasos que esperan a la conexión no se listan: el problema es uno solo.
        assertEquals(listOf(StepId.NETWORK), offline.problems.map { it.first.id })
        val dns = summarize(buildSteps(input(dnsFailing = listOf("animeflv.net"))), "Ethernet")
        assertEquals("Conexión funcionando, con avisos", dns.headline)
        assertTrue(dns.problems.single().second.startsWith("DNS de casa: No resuelve animeflv.net"))
        // WARP apagado o en espera no es un problema.
        assertTrue(summarize(buildSteps(input(warp = WarpTunnel.Snapshot(WarpMode.ON_BLOCK, true, true, false))), null).problems.isEmpty())
    }

    @Test
    fun `el texto de cada paso no pasa de noventa caracteres, dos lineas de tarjeta`() {
        // No mide la pantalla: pone un tope a la longitud (dos líneas de ~45 caracteres a 14 sp); más allá se corta con puntos suspensivos.
        val modes = WarpMode.entries.flatMap { mode -> listOf(true, false).flatMap { consent -> listOf(true, false).flatMap { account -> listOf(true, false).map { up -> WarpTunnel.Snapshot(mode, consent, account, up) } } } }
        val inputs = modes.map { input(warp = it) } + listOf(
            input(clock = ClockCheck.Status(ClockCheck.State.SKEWED, 50.hours), dnsFailing = listOf("un-dominio-largo.example.com", "otro.example.com"), blocked = setOf("a", "b", "c"), measured = 3),
            input(clock = ClockCheck.Status(ClockCheck.State.CERTIFICATE), network = NetworkState.Mode.OFFLINE_MANUAL, watching = false),
            input(blocked = null), input(blocked = setOf("a", "b"), rescued = 2, measured = 2)
        )
        inputs.flatMap { buildSteps(it) }.forEach { assertTrue("${it.id}: «${it.text}» (${it.text.length})", it.text.length <= 90) }
    }

    @Test
    fun `la sonda del DNS de casa detecta nombres sin resolver y filtros`() {
        val ok = InetAddress.getByAddress(byteArrayOf(104, 21, 43, 141.toByte()))
        val lookup = { host: String ->
            when (host) {
                "bien.example" -> listOf(ok)
                "sumidero.example" -> listOf(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)))
                "casa.example" -> listOf(InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 50)))
                else -> throw UnknownHostException(host)
            }
        }
        assertEquals(listOf("sumidero.example", "casa.example", "muerto.example"), DnsCheck.failing(listOf("bien.example", "sumidero.example", "casa.example", "muerto.example"), lookup))
        assertTrue(DnsCheck.failing(listOf("bien.example"), lookup).isEmpty())
    }
}
