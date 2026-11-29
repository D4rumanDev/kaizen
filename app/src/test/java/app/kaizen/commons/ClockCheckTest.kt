package app.kaizen.commons

import app.kaizen.tv.ui.SourcesHealth
import app.kaizen.tv.ui.networkSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLHandshakeException
import kotlin.time.Duration.Companion.hours

/** Paso 0 de la red: la hora de la tele frente a la de los servidores, y los certificados fuera de fecha. */
class ClockCheckTest {
    private val now = 1_795_975_407_000L // 29-nov-2026 18:03:27 GMT

    /** La cabecera `Date` de un servidor cuyo reloj va [offsetSeconds] segundos por detrás del de la tele. */
    private fun header(offsetSeconds: Long) =
        java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(java.time.Instant.ofEpochMilli(now - offsetSeconds * 1000).atZone(java.time.ZoneOffset.UTC))

    private fun note(offsetSeconds: Long, vararg hosts: String) = hosts.forEach { ClockCheck.note(header(offsetSeconds), it) }

    @Before fun setUp() { ClockCheck.reset(); ClockCheck.clock = { now } }
    @After fun tearDown() = ClockCheck.reset()

    @Test
    fun `con una sola web no acusa a la hora`() {
        repeat(5) { note(7200, "a.example") }
        assertEquals(ClockCheck.State.UNKNOWN, ClockCheck.status().state)
        assertEquals("", ClockCheck.describe())
    }

    @Test
    fun `una diferencia pequena es hora correcta`() {
        note(2, "a.example", "b.example")
        assertEquals(ClockCheck.State.OK, ClockCheck.status().state)
        assertEquals("hora correcta", ClockCheck.describe())
    }

    @Test
    fun `una tele adelantada o atrasada mas de cinco minutos se dice con cuanto`() {
        note(2 * 3600 + 12 * 60, "a.example", "b.example", "c.example")
        val ahead = ClockCheck.status()
        assertEquals(ClockCheck.State.SKEWED, ahead.state)
        assertTrue("2 h 12 min" in ClockCheck.describe(ahead) && "adelantada" in ClockCheck.describe(ahead))
        ClockCheck.reset(); ClockCheck.clock = { now }
        note(-45 * 60, "a.example", "b.example")
        assertTrue("45 min atrasada" in ClockCheck.describe())
    }

    @Test
    fun `una web con la hora rara no basta porque se usa la mediana entre webs`() {
        note(2, "a.example", "b.example", "c.example", "d.example")
        note(5 * 3600, "raro.example")
        assertEquals(ClockCheck.State.OK, ClockCheck.status().state)
        // Muchas respuestas de la misma web cuentan una sola vez.
        ClockCheck.reset(); ClockCheck.clock = { now }
        note(2, "a.example", "b.example")
        repeat(10) { note(5 * 3600, "raro.example") }
        assertEquals(ClockCheck.State.OK, ClockCheck.status().state)
    }

    @Test
    fun `con dos webs que discrepan no se acusa a la hora, ni adelantada ni atrasada`() {
        note(2, "a.example")
        note(5 * 3600, "raro.example")
        assertEquals(ClockCheck.State.OK, ClockCheck.status().state)
        ClockCheck.reset(); ClockCheck.clock = { now }
        note(2, "a.example")
        note(-5 * 3600, "raro.example")
        assertEquals(ClockCheck.State.OK, ClockCheck.status().state)
    }

    @Test
    fun `una cabecera ilegible se ignora`() {
        repeat(5) { ClockCheck.note("ayer por la tarde", "a.example"); ClockCheck.note(null, "b.example") }
        assertEquals(ClockCheck.State.UNKNOWN, ClockCheck.status().state)
    }

    @Test
    fun `un certificado fuera de fecha avisa de la hora durante una hora`() {
        ClockCheck.noteFailure(SSLHandshakeException("fallo").apply { initCause(CertificateNotYetValidException("NotBefore")) })
        assertEquals(ClockCheck.State.CERTIFICATE, ClockCheck.status().state)
        ClockCheck.clock = { now + 61 * 60_000L }
        assertEquals(ClockCheck.State.UNKNOWN, ClockCheck.status().state)
        ClockCheck.reset(); ClockCheck.clock = { now }
        ClockCheck.noteFailure(CertificateExpiredException("caducado"))
        assertEquals(ClockCheck.State.CERTIFICATE, ClockCheck.status().state)
        // Otros fallos de TLS no acusan a la hora.
        ClockCheck.reset(); ClockCheck.clock = { now }
        ClockCheck.noteFailure(SSLHandshakeException("sin confianza"))
        assertEquals(ClockCheck.State.UNKNOWN, ClockCheck.status().state)
    }

    @Test
    fun `un certificado caducado de un servidor no acusa a la hora si las cabeceras dicen que va bien`() {
        note(2, "a.example", "b.example")
        ClockCheck.noteFailure(CertificateExpiredException("caducado de verdad"))
        assertEquals(ClockCheck.State.OK, ClockCheck.status().state)
    }

    @Test
    fun `la tarjeta de Internet dice como esta conectada y avisa si la hora esta mal`() {
        val ok = networkSummary(NetworkState.Mode.ONLINE, "Ethernet", ClockCheck.Status(ClockCheck.State.OK))
        assertEquals(SourcesHealth.OK to "Con conexión · Ethernet · hora correcta", ok)
        val bad = networkSummary(NetworkState.Mode.ONLINE, "Wi-Fi", ClockCheck.Status(ClockCheck.State.SKEWED, 1.hours))
        assertEquals(SourcesHealth.PARTIAL, bad.first)
        assertTrue("1 h 0 min adelantada" in bad.second)
        assertEquals("Con conexión", networkSummary(NetworkState.Mode.ONLINE).second)
    }
}
