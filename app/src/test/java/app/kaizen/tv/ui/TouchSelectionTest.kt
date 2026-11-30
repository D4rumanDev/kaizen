package app.kaizen.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Qué hace un toque en una tarjeta de capítulo: seleccionarla (tableta) o activarla. */
class TouchSelectionTest {
    @Test
    fun `en tableta el primer toque selecciona y el segundo activa`() {
        assertEquals(TapAction.SELECT, tapAction(television = false, hasFicha = true, selected = false))
        assertEquals(TapAction.ACTIVATE, tapAction(television = false, hasFicha = true, selected = true))
    }

    @Test
    fun `en la tele OK activa a la primera`() {
        assertEquals(TapAction.ACTIVATE, tapAction(television = true, hasFicha = true, selected = false))
    }

    @Test
    fun `una tarjeta sin ficha se activa siempre`() {
        assertEquals(TapAction.ACTIVATE, tapAction(television = false, hasFicha = false, selected = false))
    }
}
