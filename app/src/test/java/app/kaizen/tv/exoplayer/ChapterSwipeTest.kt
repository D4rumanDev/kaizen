package app.kaizen.tv.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

/** Cuándo un deslizamiento del dedo en el reproductor cuenta como «abrir capítulos» (arriba) o «cerrarlos» (abajo). */
class ChapterSwipeTest {
    private val min = 100f

    @Test
    fun `hacia arriba y hacia abajo con recorrido suficiente cuentan`() {
        assertEquals(1, verticalSwipe(0f, -150f, min))
        assertEquals(-1, verticalSwipe(0f, 150f, min))
        assertEquals(1, verticalSwipe(30f, -100f, min)) // justo el mínimo, algo torcido
    }

    @Test
    fun `un recorrido corto no cuenta`() {
        assertEquals(0, verticalSwipe(0f, -99f, min))
        assertEquals(0, verticalSwipe(0f, 20f, min))
        assertEquals(0, verticalSwipe(0f, 0f, min))
    }

    @Test
    fun `arrastrar de lado, como en la barra de tiempo o los capitulos, no cuenta`() {
        assertEquals(0, verticalSwipe(300f, -120f, min))
        assertEquals(0, verticalSwipe(-200f, 110f, min))
        assertEquals(0, verticalSwipe(60f, -100f, min)) // más horizontal que la mitad de lo vertical
    }
}
