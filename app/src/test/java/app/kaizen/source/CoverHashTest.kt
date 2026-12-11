package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La huella de una carátula ([CoverHash]) y lo que cambia en una duda cuando coincide. */
class CoverHashTest {
    /** Un «cartel» de bloques grises según [seed], del tamaño que se pida: la misma [seed] es la misma imagen a otro tamaño. */
    private fun poster(seed: Int, width: Int = 180, height: Int = 270, noise: Int = 0): Long? {
        val tones = java.util.Random(seed.toLong()).let { r -> IntArray(9 * 8) { r.nextInt(256) } }
        val noisy = java.util.Random(99)
        val pixels = IntArray(width * height) { i ->
            val grey = (tones[(i / width) * 8 / height * 9 + (i % width) * 9 / width] + if (noise == 0) 0 else noisy.nextInt(2 * noise) - noise).coerceIn(0, 255)
            0xFF shl 24 or (grey shl 16) or (grey shl 8) or grey
        }
        return CoverHash.of(pixels, width, height)
    }

    @Test
    fun `la misma imagen a otro tamaño o con ruido coincide y otra distinta no`() {
        val original = poster(1)!!
        assertTrue(CoverHash.same(original, poster(1, 90, 135)!!))
        assertTrue(CoverHash.same(original, poster(1, noise = 12)!!))
        assertFalse(CoverHash.same(original, poster(2)!!))
    }

    @Test
    fun `de una imagen mas ancha se mira el centro con la proporcion de un cartel`() {
        // La misma imagen con una franja negra a cada lado.
        val width = 270; val height = 270
        val narrow = java.util.Random(1L).let { r -> IntArray(9 * 8) { r.nextInt(256) } }
        val pixels = IntArray(width * height) { i ->
            val x = i % width - 45
            val grey = if (x < 0 || x >= 180) 0 else narrow[(i / width) * 8 / height * 9 + x * 9 / 180]
            0xFF shl 24 or (grey shl 16) or (grey shl 8) or grey
        }
        assertTrue(CoverHash.same(poster(1)!!, CoverHash.of(pixels, width, height)!!))
    }

    @Test
    fun `una imagen lisa o diminuta no prueba nada`() {
        val flat = CoverHash.of(IntArray(180 * 270) { -1 }, 180, 270)!!
        assertFalse(CoverHash.same(flat, flat))
        assertNull(CoverHash.of(IntArray(4 * 4), 4, 4))
    }

    @Test
    fun `el parecido de dos caratulas va de 100 a 0 y sin detalle no hay valor`() {
        assertEquals(100, CoverHash.similarity(0xFFFF_0000L, 0xFFFF_0000L))
        // Cuatro puntos distintos de 32 (lo que difieren dos imágenes sin relación): 87 %.
        assertEquals(87, CoverHash.similarity(0xFFFF_0000L, 0xFFFF_000FL))
        // La mitad de los puntos o más distintos: nada.
        assertEquals(0, CoverHash.similarity(0xFFFF_0000L, 0x0000_FFFFL))
        assertNull(CoverHash.similarity(-1L, -1L))
    }

    // Sin géneros, estudio ni formato: solo coinciden año y episodios.
    private val candidate = FichaData.ofAnilistJson("""{"id":9,"title":{"romaji":"Alpha Bravo"},"seasonYear":2020,"episodes":12,"status":"FINISHED"}""")!!

    private fun compare(cover: Match, title: Double = 1.0, year: Int = 2020, episodes: Int = 12) =
        AnilistCompare.compare(candidate, title, year, episodes, emptyList(), null, null, null, null, emptyList(), similarity = title, cover = cover)

    @Test
    fun `la caratula que coincide completa las coincidencias para aceptar`() {
        assertEquals(AnilistCompare.Auto.ASK, compare(Match.UNKNOWN).auto)
        assertEquals(AnilistCompare.Auto.ACCEPT, compare(Match.SAME).auto)
        // No sustituye a año ni episodios, ni sube el parecido.
        assertEquals(AnilistCompare.Auto.ASK, compare(Match.SAME, year = 2019).auto)
        assertEquals(compare(Match.UNKNOWN).overall!!, compare(Match.SAME).overall!!, 1e-9)
    }

    @Test
    fun `la caratula que coincide evita el descarte por parecido bajo`() {
        assertEquals(AnilistCompare.Auto.REJECT, compare(Match.UNKNOWN, title = 0.3).auto)
        assertEquals(AnilistCompare.Auto.ASK, compare(Match.SAME, title = 0.3).auto)
    }
}
