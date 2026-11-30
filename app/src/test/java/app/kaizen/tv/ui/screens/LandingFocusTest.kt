package app.kaizen.tv.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Las decisiones de foco de la pantalla principal: en una tableta el menú nunca toma el foco al arrancar y en la tele sí. */
class LandingFocusTest {
    @Test
    fun `en television el foco inicial va al menu hasta que alguien lo toma`() {
        assertEquals(InitialFocus.REQUEST_MENU, initialFocus(television = true, contentFocused = false, menuFocused = false))
        assertEquals(InitialFocus.DONE, initialFocus(television = true, contentFocused = false, menuFocused = true))
        // Si el usuario ya entró en el contenido no se le quita el foco.
        assertEquals(InitialFocus.DONE, initialFocus(television = true, contentFocused = true, menuFocused = false))
    }

    @Test
    fun `en una tableta el menu nunca se pide y si queda enfocado se suelta`() {
        assertEquals(InitialFocus.WAIT, initialFocus(television = false, contentFocused = false, menuFocused = false))
        assertEquals(InitialFocus.CLEAR_MENU, initialFocus(television = false, contentFocused = false, menuFocused = true))
        assertEquals(InitialFocus.WAIT, initialFocus(television = false, contentFocused = true, menuFocused = false))
    }

    @Test
    fun `ningun estado de una tableta pide el foco en el menu`() {
        for (content in listOf(false, true)) for (menu in listOf(false, true)) {
            assertTrue(initialFocus(false, content, menu) != InitialFocus.REQUEST_MENU)
        }
    }

    @Test
    fun `sin mando se mira poco rato y con mando hasta que carga el contenido`() {
        assertEquals(30, initialFocusTries(true))
        assertEquals(6, initialFocusTries(false))
    }

    @Test
    fun `cerrar el panel con mando vuelve al menu si no hay tarjetas o el foco esta en la tira`() {
        assertEquals(PanelCloseFocus.MENU, panelCloseFocus(touch = false, stripFocused = true, contentFocused = true))
        assertEquals(PanelCloseFocus.MENU, panelCloseFocus(touch = false, stripFocused = false, contentFocused = false))
        assertEquals(PanelCloseFocus.NONE, panelCloseFocus(touch = false, stripFocused = false, contentFocused = true))
    }

    @Test
    fun `cerrar el panel con el dedo nunca lleva el foco al menu`() {
        assertEquals(PanelCloseFocus.CLEAR, panelCloseFocus(touch = true, stripFocused = true, contentFocused = false))
        assertEquals(PanelCloseFocus.NONE, panelCloseFocus(touch = true, stripFocused = false, contentFocused = false))
        for (strip in listOf(false, true)) for (content in listOf(false, true)) {
            assertTrue(panelCloseFocus(true, strip, content) != PanelCloseFocus.MENU)
        }
    }

    @Test
    fun `atras cierra primero el panel, luego abre el menu y al final sale`() {
        assertEquals(BackAction.CLOSE_PANEL, backAction(sidePanelOpen = true, contentFocused = true))
        assertEquals(BackAction.CLOSE_PANEL, backAction(sidePanelOpen = true, contentFocused = false))
        assertEquals(BackAction.FOCUS_MENU, backAction(sidePanelOpen = false, contentFocused = true))
        assertEquals(BackAction.LEAVE, backAction(sidePanelOpen = false, contentFocused = false))
    }
}
