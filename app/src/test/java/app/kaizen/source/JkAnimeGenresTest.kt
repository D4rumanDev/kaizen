package app.kaizen.source

import app.kaizen.source.spec.SourceSpec
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class JkAnimeGenresTest {
    private val spec = SourceSpec.parse(File("src/main/assets/sources/jkanime.json").readText())

    /** Recorte de la ficha de jkanime.net del 30-12-2026: los datos van en una lista de definiciones. */
    @Test
    fun `los generos de la ficha salen de la tabla de datos y no del estudio ni del menu`() {
        val page = Jsoup.parse(
            """
            <ul><li><a href="https://jkanime.net/genero/accion/">Accion</a></li></ul>
            <dl>
              <dt class="col-5 pr-2 t-dark">Generos</dt>
              <dd class="col-7"><a href="https://jkanime.net/genero/fantasia/">Fantasia</a> <a href="https://jkanime.net/genero/romance/">Romance</a></dd>
              <dt class="col-5 pr-2 t-dark">Estudio</dt>
              <dd class="col-7"><a href="https://jkanime.net/studio/2288/">Qzil.la</a></dd>
            </dl>
            """
        )
        val genres = ConfigurableSource(spec).parseGenreLinks(page, spec.anime.genreLinks!!)
        assertEquals(listOf("Fantasia" to "fantasia", "Romance" to "romance"), genres.map { it.name to it.slug })
    }
}
