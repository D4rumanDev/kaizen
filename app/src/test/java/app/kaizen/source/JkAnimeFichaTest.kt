package app.kaizen.source

import app.kaizen.source.spec.HtmlNode
import app.kaizen.source.spec.SourceSpec
import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class JkAnimeFichaTest {
    private val spec = SourceSpec.parse(File("src/main/assets/sources/jkanime.json").readText())

    /** Recorte de la ficha de jkanime.net del 31-12-2026: datos en una lista de definiciones, nota y sinopsis aparte. */
    private val page = """
        <html><head><title>Kimi no Na wa. - anime Kimi no Na wa. online JkAnime</title><meta name="description" content="Resumen cortado"></head><body>
        <span class="anime-score-value t-dark">8.00</span>
        <dl class="row anime-meta-list">
          <dt>Tipo</dt><dd>Pelicula</dd>
          <dt>Generos</dt><dd><a href="https://jkanime.net/genero/romance/">Romance</a></dd>
          <dt>Estudio</dt><dd> <a href="https://jkanime.net/studio/5/">CoMix Wave Films</a></dd>
          <dt>Año</dt><dd>2016</dd>
          <dt>Temporada</dt><dd><a href="https://jkanime.net/temporada/verano-2016">Verano 2016</a></dd>
          <dt>Idiomas</dt><dd> <a href="1">Japones</a>, </dd>
          <dt>Episodios</dt> <dd>1</dd>
          <dt>Duracion</dt> <dd>1 hr. 46 min.</dd>
          <dt> Emitido </dt> <dd> Viernes, 26 de Agosto de 2016</dd>
          <dt>Estado</dt> <dd><div class="enemision finished">Concluido</div></dd>
          <dt>Calidad</dt> <dd>1080p</dd>
        </dl>
        <p class="anime-synopsis mb-4 t-dark" rel="sinopsis">La historia completa de Mitsuha y Taki.</p>
        </body></html>
    """

    private fun ficha(html: String): JSONObject = WebFichaSchema.build(spec.ficha!!, HtmlNode(Jsoup.parse(html)), emptyList(), "jkanime", "x", "https://jkanime.net/x/")!!

    @Test
    fun `los datos de la ficha salen de la tabla de datos`() {
        val media = ficha(page)
        assertEquals("MOVIE", media.getString("format"))
        assertEquals("FINISHED", media.getString("status"))
        assertEquals(1, media.getInt("episodes"))
        // «1 hr. 46 min.» no se puede sumar: sin dato antes que 46.
        assertEquals(true, media.isNull("duration"))
        assertEquals("SUMMER", media.getString("season"))
        assertEquals(2016, media.getInt("seasonYear"))
        assertEquals(8, media.getJSONObject("startDate").getInt("month"))
        assertEquals("CoMix Wave Films", media.getJSONArray("studios").getString(0))
        assertEquals("La historia completa de Mitsuha y Taki.", media.getJSONObject("description").getString("es"))
        assertEquals(4.0, media.getJSONObject("web").getDouble("score"), 0.001)
        assertEquals("1080p", media.getJSONObject("web").getString("quality"))
        assertEquals("Japones", media.getJSONObject("web").getJSONArray("audio").getString(0))
    }

    @Test
    fun `una serie en emision sin temporada toma el anno y sin nota no puntua`() {
        val media = ficha(page.replace(">8.00<", ">0<").replace("Concluido</div>", "En emision</div>").replace(Regex("<dt>Temporada</dt><dd>.*?</dd>"), "").replace("1 hr. 46 min.", "23 min. por episodio"))
        assertEquals("RELEASING", media.getString("status"))
        assertEquals(2016, media.getInt("seasonYear"))
        assertEquals(23, media.getInt("duration"))
        assertEquals(true, media.getJSONObject("web").isNull("score"))
    }
}
