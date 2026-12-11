package app.kaizen.tv.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** La página de «Configuración › Ayuda» (`assets/ayuda.html`): un apartado por tarjeta y sin nada que cargar de fuera. */
class HelpPageTest {
    private val page = File("src/main/assets/ayuda.html").readText()

    @Test
    fun `hay un apartado por cada tarjeta de Configuracion y por los servicios externos`() {
        listOf("Reproductor", "Pantalla", "Biblioteca", "Fuentes y red", "Datos y caché", "Copia de seguridad", "Estadísticas", "Acerca de", "Depuración", "Qué sale de tu tele")
            .forEach { assertTrue(it, "<h2>$it</h2>" in page) }
        // Los terceros a los que la app puede llamar, además de las webs de las fuentes.
        listOf("AniList", "Animeoteca", "api.aniskip.com", "hayahora.futbol", "Quad9", "Cloudflare", "GitHub", "YouTube")
            .forEach { assertTrue(it, it in page) }
    }

    @Test
    fun `no carga nada de fuera ni ejecuta codigo`() {
        listOf("<script", "<link", "<img", "<iframe", "href=", "src=", "@import", "url(").forEach { assertFalse(it, it in page) }
    }
}
