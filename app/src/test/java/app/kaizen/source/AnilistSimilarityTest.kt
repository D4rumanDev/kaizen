package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `AnilistMatcher.similarity` es el mismo parecido sin los bonos y con tope 1; `score` (nivel, enlaces guardados, descarte) no cambia. */
class AnilistSimilarityTest {
    private fun candidate(vararg names: String, format: String? = "TV", year: Int? = null) =
        AnilistMatcher.Candidate(1L, format, names.getOrNull(0), names.getOrNull(1), names.getOrNull(2), emptyList(), year)

    @Test
    fun `un nombre exacto vale 1,03 con los bonos de siempre y 1 sin ellos`() {
        val c = candidate("Foo Bar")
        val title = AnilistMatcher.normalize("Foo Bar")
        assertEquals(1.03, AnilistMatcher.score(title, c), 1e-9)
        assertEquals(1.0, AnilistMatcher.similarity(title, c), 1e-9)
    }

    @Test
    fun `con el año y el formato que cuadran el emparejador llega a 1,09 y la similitud sigue en 1`() {
        val c = candidate("Foo Bar", format = "MOVIE", year = 2020)
        val title = AnilistMatcher.normalize("Foo Bar Movie 2020")
        assertTrue(AnilistMatcher.score(title, c) > 1.03)
        assertEquals(1.0, AnilistMatcher.similarity(title, c), 1e-9)
    }

    @Test
    fun `la similitud nunca pasa de 1 ni de la puntuacion y lo que resta se queda`() {
        val titles = listOf("Foo Bar", "Foo Bar 2nd Season", "Foo Bar Movie", "Fo Bar", "Otra Cosa Distinta", "Foo Bar 2019", "Foo Bar OVA", "")
        val names = listOf("Foo Bar", "Foo Bar 2nd Season", "Foo Bar Final", "Foo Baz", "Otra Cosa")
        for (t in titles) for (n in names) for (format in listOf("TV", "MOVIE", "OVA", "ONA", null)) for (year in listOf(null, 2019, 2020)) {
            val c = candidate(n, format = format, year = year)
            val title = AnilistMatcher.normalize(t)
            val similarity = AnilistMatcher.similarity(title, c)
            assertTrue("$t / $n $format $year → $similarity", similarity in 0.0..1.0)
            // Solo el tope de palabras la puede poner por encima de la puntuación: sin él nunca pasa de ella.
            val uncapped = AnilistMatcher.similarity(title, c, capped = false)
            assertTrue("$t / $n $format $year", uncapped <= maxOf(0.0, AnilistMatcher.score(title, candidate(n, format = null, year = year))) + 1e-9)
            assertTrue("$t / $n $format $year", similarity >= uncapped - 1e-9)
            // El formato no entra en la similitud (la revisión lo compara aparte): da lo mismo con cualquiera.
            assertEquals("$t / $n $format $year", AnilistMatcher.similarity(title, candidate(n, format = null, year = year)), similarity, 1e-9)
        }
        // Una temporada distinta sigue restando: «2nd season» frente a la primera no llega a 1.
        assertTrue(AnilistMatcher.similarity(AnilistMatcher.normalize("Foo Bar 2nd Season"), candidate("Foo Bar")) < 1.0)
    }

    @Test
    fun `las penalizaciones del emparejador no cambian con los bonos activados`() {
        // Una temporada distinta resta 0,25 (no hay bono): 1 − 0,25. Fijado con el comportamiento de antes del cambio (el diff solo añade el parámetro de los bonos).
        assertEquals(0.75, AnilistMatcher.score(AnilistMatcher.normalize("Foo Bar 2nd Season"), candidate("Foo Bar")), 1e-9)
        assertEquals(0.75, AnilistMatcher.similarity(AnilistMatcher.normalize("Foo Bar 2nd Season"), candidate("Foo Bar")), 1e-9)
        // Un nombre que no se parece sigue bajo el umbral de descarte (0,1) con y sin bonos.
        assertTrue(AnilistMatcher.score(AnilistMatcher.normalize("Otra Cosa Distinta"), candidate("Foo Bar")) < AnilistMatcher.DUDOSO_FROM)
    }

    private fun similarity(title: String, name: String) = AnilistMatcher.similarity(AnilistMatcher.normalize(title), candidate(name))

    @Test
    fun `con dos palabras iguales o todas las del nombre corto el titulo resta como mucho 25, menos cuantas mas coinciden`() {
        // La resta es 25 por la parte del nombre largo que no coincide.
        assertEquals(1 - 0.25 * 3 / 5, similarity("Alpha Bravo Charlie Delta Echo", "Alpha Bravo Lima Mike Oscar"), 1e-9)
        assertEquals(1 - 0.25 * 2 / 3, similarity("Frieren", "Sousou Frieren Beyond"), 1e-9)
        // «Yaibe» es «Yaiba» con una letra cambiada.
        assertEquals(1 - 0.25 * 2 / 4, similarity("Kimetsu Yaibe Alpha Bravo", "Kimetsu Yaiba Lima Mike"), 1e-9)
        // Más palabras en común, menos resta.
        assertTrue(similarity("Alpha Bravo Charlie Delta Echo", "Alpha Bravo Charlie Delta Oscar") > similarity("Alpha Bravo Charlie Delta Echo", "Alpha Bravo Lima Mike Oscar"))
        // El emparejador (nivel y enlaces) no lo ve.
        assertTrue(AnilistMatcher.score(AnilistMatcher.normalize("Frieren"), candidate("Sousou Frieren Beyond")) < 0.5)
    }

    @Test
    fun `sin palabras bastantes en comun el titulo resta sin tope`() {
        assertTrue(similarity("Otra Cosa Distinta", "Foo Bar") < 0.5)
        assertTrue(similarity("Alpha Bravo Charlie", "Alpha Lima Mike") < 0.5)
        // Las cifras y las palabras cortas solo cuentan si son iguales.
        assertTrue(similarity("Alpha 12345 Charlie", "Alpha 12346 Mike") < 0.5)
        assertTrue(similarity("Alpha Cat Charlie", "Alpha Car Mike") < 0.5)
    }

    @Test
    fun `la temporada distinta resta fuera del tope`() {
        assertEquals(1 - 0.25 * 2 / 4 - 0.25, similarity("Alpha Bravo Charlie Delta 2nd Season", "Alpha Bravo Lima Mike"), 1e-9)
    }

    @Test
    fun `el tope se enseña pero no sirve para aceptar sin preguntar`() {
        // Cinco palabras de las siete del anime (71 %) y año, episodios y estado iguales: con el tope enseña 85 %, sin él 64 % y no llega al 65 % de aceptar.
        val candidate = FichaData.ofAnilistJson(
            """{"id":9,"title":{"romaji":"Alpha Bravo Charlie Delta Echo Foxtrot Golf"},"seasonYear":2020,"episodes":12,"status":"FINISHED","genres":["Action","Comedy","Drama","Fantasy","Romance"]}"""
        )!!
        val facts = LocalFacts(true, episodes = 12, airing = false, genres = emptyList(), studio = null, format = null, mal = null, duration = null, names = emptyList(), year = 2020)
        val compared = AnilistAutoReview.judge("web" to "alpha-bravo-charlie-delta-echo", null, facts, candidate).compared
        assertEquals(1 - 0.25 * 2 / 7, compared.similarity!!, 1e-9)
        assertEquals(1 - 0.25 * 2 / 7 - 0.07, compared.overall!!, 1e-9)
        assertEquals(AnilistCompare.Auto.ASK, compared.auto)
    }

    @Test
    fun `el nombre de una ficha ya enlazada a ese anime vale como nombre suyo, con la misma regla de temporada`() {
        val anime = FichaData.ofAnilistJson("""{"id":9,"title":{"romaji":"Alpha Bravo Charlie Delta Echo Foxtrot Golf"},"seasonYear":2020,"episodes":12,"status":"FINISHED"}""")!!
        val facts = LocalFacts(true, episodes = 12, airing = false, genres = emptyList(), studio = null, format = null, mal = null, duration = null, names = emptyList(), year = 2020)
        val web = "alpha-bravo"
        val without = AnilistAutoReview.judge("web" to web, null, facts, anime).compared.similarity!!
        // Una ficha ya enlazada a ese anime que se llama como la de la web: el nombre coincide del todo.
        val withLinked = AnilistAutoReview.judge("web" to web, null, facts, anime, linked = listOf(LinkedFicha("otra", "alpha-bravo", "Alpha Bravo"))).compared.similarity!!
        assertTrue("sin $without, con $withLinked", withLinked > without)
        assertEquals(1.0, withLinked, 1e-9)
        // Otra temporada no se cuela por el nombre de la primera: sigue restando.
        val second = AnilistAutoReview.judge("web" to "alpha-bravo-2", null, facts, anime, linked = listOf(LinkedFicha("otra", "alpha-bravo", "Alpha Bravo"))).compared.similarity!!
        assertTrue("segunda temporada $second", second < 1.0)
    }

    @Test
    fun `el campo enlazadas confirma con un nombre igual o parecido y nunca es distinto`() {
        assertEquals(Match.SAME, AnilistCompare.linked("Alpha Bravo", listOf("Alpha Bravo", "Otra cosa")))
        assertEquals(Match.UNKNOWN, AnilistCompare.linked("Alpha Bravo", listOf("Zulu Yankee")))
        assertEquals(Match.UNKNOWN, AnilistCompare.linked("Alpha Bravo", emptyList()))
        // Otra temporada no confirma con el nombre de la primera.
        assertTrue(AnilistCompare.linked("Alpha Bravo 2", listOf("Alpha Bravo")) != Match.SAME)
    }

    @Test
    fun `las caratulas de referencia son la de AniList y las de las enlazadas, sin repetir y con tope`() {
        val anime = FichaData.ofAnilistJson("""{"id":9,"title":{"romaji":"Alpha"},"coverImage":{"large":"https://anilist.test/a.jpg"}}""")!!
        fun linked(i: Int, cover: String?) = LinkedFicha("animeflv", "s$i", "Serie $i", cover)
        val anchors = AnilistAutoReview.coverAnchors(anime, listOf(linked(1, "https://x/1.jpg"), linked(2, "https://anilist.test/a.jpg"), linked(3, null), linked(4, "https://x/4.jpg"), linked(5, "https://x/5.jpg"), linked(6, "https://x/6.jpg")), sourceName = { it.uppercase() })
        // AniList primero; la repetida y la que no tiene imagen no cuentan; como mucho AniList y tres más.
        assertEquals(listOf("https://anilist.test/a.jpg", "https://x/1.jpg", "https://x/4.jpg", "https://x/5.jpg"), anchors.map { it.url })
        assertEquals("AniList", anchors.first().label)
        assertEquals("ANIMEFLV · Serie 1", anchors[1].label)
        // Sin AniList ni enlazadas no hay referencia.
        assertTrue(AnilistAutoReview.coverAnchors(null, emptyList(), sourceName = { it }).isEmpty())
    }

    @Test
    fun `la version del emparejado no cambia`() {
        assertEquals(3, AnilistMatcher.VERSION)
    }
}
