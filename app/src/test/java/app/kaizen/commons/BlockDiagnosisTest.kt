package app.kaizen.commons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La línea «Bloqueos» que dice por qué camino salió una conexión que falló por la IP. */
class BlockDiagnosisTest {
    private fun facts(
        cloudflare: Boolean = true, listed: Boolean? = true, detourOn: Boolean = true, detoured: Boolean = false, free: Int = 3
    ) = BlockDiagnosis.Facts(cloudflare, listed, detourOn, detoured, free, "Solo con bloqueo de LaLiga", false)

    @Test
    fun `lee el servidor y la IP de los dos textos de fallo de conexion`() {
        assertEquals("player.zilla-networks.com" to "188.114.96.5", BlockDiagnosis.parse("SocketTimeoutException: failed to connect to player.zilla-networks.com/188.114.96.5 (port 443) from /198.51.100.7 after 8000ms"))
        assertEquals("cdn.animeav1.com" to "188.114.97.5", BlockDiagnosis.parse("ConnectException: Failed to connect to cdn.animeav1.com/188.114.97.5:443"))
        assertNull(BlockDiagnosis.parse("UnknownHostException: Unable to resolve host \"byselapuix.com\""))
        assertNull(BlockDiagnosis.parse("SocketTimeoutException: Timed out waiting for 10000 ms"))
    }

    @Test
    fun `dice si la IP estaba en la lista y si la conexion paso por el desvio`() {
        val noDetour = BlockDiagnosis.describe("cdn.animeav1.com", "188.114.96.5", "Carátulas", facts())
        assertTrue(noDetour, "SÍ en la lista de LaLiga" in noDetour && "NO pasó por el desvío" in noDetour && "alternativas libres 3" in noDetour)
        assertTrue("pasó por el desvío y aun así falló" in BlockDiagnosis.describe("h", "1.2.3.4", "o", facts(detoured = true)))
        assertTrue("sin IP alternativas libres" in BlockDiagnosis.describe("h", "1.2.3.4", "o", facts(free = 0)))
        assertTrue("desvío está apagado" in BlockDiagnosis.describe("h", "1.2.3.4", "o", facts(detourOn = false)))
        assertTrue("no es de Cloudflare" in BlockDiagnosis.describe("h", "1.2.3.4", "o", facts(cloudflare = false)))
    }

    @Test
    fun `sin lista o con la IP libre no afirma que sea un bloqueo`() {
        assertTrue("sin lista no se sabe" in BlockDiagnosis.describe("h", "1.2.3.4", "o", facts(listed = null)))
        assertTrue("fallo de otra causa" in BlockDiagnosis.describe("h", "1.2.3.4", "o", facts(listed = false)))
    }
}
