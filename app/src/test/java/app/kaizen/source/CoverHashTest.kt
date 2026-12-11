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

    /** Un cartel de 180×270 pintado punto a punto con los bloques de [seed], como [poster] pero con la huella de todos sus recortes. */
    private fun prints(seed: Int, paint: (x: Int, y: Int, tone: (Int, Int) -> Int) -> Int = { x, y, tone -> tone(x, y) }): CoverHash.Print {
        val tones = java.util.Random(seed.toLong()).let { r -> IntArray(9 * 8) { r.nextInt(256) } }
        val tone = { x: Int, y: Int -> tones[y * 8 / 270 * 9 + x * 9 / 180] }
        val pixels = IntArray(180 * 270) { i -> val grey = paint(i % 180, i / 180, tone); 0xFF shl 24 or (grey shl 16) or (grey shl 8) or grey }
        return CoverHash.prints(pixels, 180, 270)!!
    }

    @Test
    fun `se reconoce la misma imagen con otra franja de titulo abajo`() {
        val original = prints(1)
        val retitled = prints(1) { x, y, tone -> if (y >= 203) 255 - tone(x, y) else tone(x, y) }
        // Entera no se reconoce: sin la franja, sí.
        assertFalse(CoverHash.same(original.full, retitled.full))
        assertTrue(CoverHash.same(original, retitled))
        assertEquals(0.0, CoverHash.penalty(original, retitled)!!, 1e-9)
    }

    @Test
    fun `se reconoce la misma imagen metida en un marco`() {
        val original = prints(1)
        // La imagen entera, encogida dentro de un marco blanco del 8 %.
        val framed = prints(1) { x, y, tone -> if (x < 14 || x >= 166 || y < 21 || y >= 249) 255 else tone((x - 14) * 180 / 152, (y - 21) * 270 / 228) }
        assertFalse(CoverHash.same(original.full, framed.full))
        assertTrue(CoverHash.same(original, framed))
        assertTrue(CoverHash.same(framed, original))
    }

    @Test
    fun `una caratula distinta resta hasta 10 puntos y sin detalle no resta`() {
        fun plain(full: Long) = CoverHash.Print(full, null, null, null, null)
        assertEquals(0.0, CoverHash.penalty(plain(0xFFFF_0000L), plain(0xFFFF_000FL))!!, 1e-9)
        // 16 puntos distintos de 32: la mitad del máximo.
        assertEquals(0.05, CoverHash.penalty(plain(0xFFFF_0000L), plain(0xFF00_00FFL))!!, 1e-9)
        // Con la mitad de los 64 o más, el máximo y no más.
        assertEquals(0.10, CoverHash.penalty(plain(0xFFFF_0000L), plain(0x0000_FFFFL))!!, 1e-9)
        assertNull(CoverHash.penalty(plain(-1L), plain(0xFFFF_0000L)))
    }

    // Sin géneros, estudio ni formato: solo coinciden año y episodios.
    private val candidate = FichaData.ofAnilistJson("""{"id":9,"title":{"romaji":"Alpha Bravo"},"seasonYear":2020,"episodes":12,"status":"FINISHED"}""")!!

    private fun compare(cover: Match, title: Double = 1.0, year: Int = 2020, episodes: Int = 12, penalty: Double = 0.0) =
        AnilistCompare.compare(candidate, title, year, episodes, emptyList(), null, null, null, null, emptyList(), similarity = title, cover = cover, coverPenalty = penalty)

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

    @Test
    fun `la caratula distinta resta como una mas y la igual no`() {
        val different = compare(Match.UNKNOWN, penalty = 0.10)
        assertEquals(compare(Match.UNKNOWN).overall!! - 0.10, different.overall!!, 1e-9)
        assertTrue("Carátula · distinta" to "−10 %" in AnilistCompare.summary(different).deductions)
        assertEquals(compare(Match.SAME).overall!!, compare(Match.SAME, penalty = 0.10).overall!!, 1e-9)
    }

    @Test
    fun `la caratula distinta no descarta sola pero puede frenar la aceptacion`() {
        // Sin la carátula queda en el 55 %: con 10 puntos menos baja del 50 % y aun así se pregunta.
        val low = compare(Match.UNKNOWN, title = 0.58, penalty = 0.10)
        assertTrue(low.overall!! < AnilistCompare.REJECT_BELOW)
        assertEquals(AnilistCompare.Auto.ASK, low.auto)
        // Con tres coincidencias y un parecido justo, la resta la deja por debajo de lo que se acepta sin preguntar.
        fun full(penalty: Double) = AnilistCompare.compare(candidate, 0.73, 2020, 12, emptyList(), false, null, null, null, emptyList(), similarity = 0.73, coverPenalty = penalty).auto
        assertEquals(AnilistCompare.Auto.ACCEPT, full(0.0))
        assertEquals(AnilistCompare.Auto.ASK, full(0.10))
    }
}
