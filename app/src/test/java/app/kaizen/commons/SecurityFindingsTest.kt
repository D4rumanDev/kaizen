package app.kaizen.commons

import app.kaizen.control.AdbSettings
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Los hallazgos de la auditoría de seguridad del 10-dic-2026 que quedaban abiertos. */
class SecurityFindingsTest {
    @Test
    fun `el repositorio y su clave no se cambian por ADB`() {
        val names = AdbSettings.all.map { it.name }
        assertFalse("repo_url" in names)
        assertFalse("repo_clave" in names)
    }

    @Test
    fun `solo el propio equipo admite trafico sin cifrar`() {
        val config = File("src/main/res/xml/network_security.xml").readText()
        val cleartext = config.substringAfter("<domain-config cleartextTrafficPermitted=\"true\">").substringBefore("</domain-config>")
        assertEquals(listOf("127.0.0.1", "localhost"), Regex("<domain [^>]*>([^<]+)</domain>").findAll(cleartext).map { it.groupValues[1] }.toList())
    }

    @Test
    fun `los enlaces de video en claro se piden cifrados`() {
        assertEquals("https://download1.mediafire.com/a.mp4", PatternUtil.secure("http://download1.mediafire.com/a.mp4"))
        assertEquals("https://x.tapecontent.net/v?u=http://y", PatternUtil.secure("https://x.tapecontent.net/v?u=http://y"))
    }

    @Test
    fun `una lista HLS enorme no se lee`() {
        assertEquals("#EXTM3U\nseg.ts", KaizenProxy.readPlaylist("#EXTM3U\nseg.ts".toResponseBody(), max = 100))
        assertNull(KaizenProxy.readPlaylist("#".repeat(101).toResponseBody(), max = 100))
    }
}
