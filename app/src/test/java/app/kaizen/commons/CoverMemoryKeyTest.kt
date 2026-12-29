package app.kaizen.commons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** La clave en memoria de las portadas: la copia desenfocada (modo parental) y la nítida no pueden compartirla. */
class CoverMemoryKeyTest {
    private val url = "https://example.org/cover.jpg"

    @Test fun `sin transformaciones la clave es la direccion`() {
        assertEquals(url, coverMemoryKey(url, emptyList()))
    }

    @Test fun `la desenfocada no comparte hueco con la nitida ni con otra intensidad`() {
        val soft = coverMemoryKey(url, listOf(SensitiveBlur.of(0).cacheKey))
        val strong = coverMemoryKey(url, listOf(SensitiveBlur.of(2).cacheKey))
        assertNotEquals(url, soft)
        assertNotEquals(soft, strong)
    }
}
