package app.kaizen.tv.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cuándo se desplaza el título de una tarjeta: solo con el foco y con las animaciones encendidas. */
class CardMarqueeTest {
    @Test
    fun `con el foco y las animaciones encendidas se desplaza`() {
        assertTrue(marqueeActive(focused = true, animationScale = 1f))
        assertTrue(marqueeActive(focused = true, animationScale = 0.5f))
    }

    @Test
    fun `sin foco no se desplaza`() {
        assertFalse(marqueeActive(focused = false, animationScale = 1f))
    }

    @Test
    fun `con las animaciones desactivadas no se desplaza ni con foco`() {
        assertFalse(marqueeActive(focused = true, animationScale = 0f))
        assertFalse(marqueeActive(focused = true, animationScale = -1f))
    }
}
