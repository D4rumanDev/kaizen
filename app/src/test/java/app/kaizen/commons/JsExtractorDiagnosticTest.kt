package app.kaizen.commons

import org.junit.Assert.assertEquals
import org.junit.Test

/** El resumen del principio de una respuesta inesperada: una línea, acotada, y «(vacía)» si no hay nada. */
class JsExtractorDiagnosticTest {
    @Test
    fun `una pagina de aviso se resume en una linea con su titulo`() {
        val page = "<!DOCTYPE html>\n<html>\n  <head>\n    <title>Just a moment...</title>\n  </head>"
        assertEquals("<!DOCTYPE html> <html> <head> <title>Just a moment...</title> </head>", JsExtractor.describeStart(page))
    }

    @Test
    fun `se corta en el maximo y una respuesta vacia se dice`() {
        assertEquals(20, JsExtractor.describeStart("x".repeat(500), max = 20).length)
        assertEquals("(vacía)", JsExtractor.describeStart("  \n\t "))
        assertEquals("(vacía)", JsExtractor.describeStart(""))
    }

    @Test
    fun `el espacio en blanco largo del principio no se come el limite`() {
        val shown = JsExtractor.describeStart("\n".repeat(1000) + "<title>Error 1020</title>")
        assertEquals("<title>Error 1020</title>", shown)
    }
}
