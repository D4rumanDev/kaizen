package app.kaizen.source

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FicheKeyTest {
    private val url = "https://jkanime.net/naruto/"

    @Test
    fun `corregir una fuente deja sin valor las fichas guardadas con la version anterior`() {
        assertNotEquals(SourceCache.ficheKey(7, url), SourceCache.ficheKey(8, url))
        assertNotEquals(SourceCache.ficheKey(8, url), SourceCache.ficheKey(8, url, complete = true))
    }

    /** La purga de fichas de otras versiones de la app conserva las que empiezan por «fiche|VERSION_CODE|». */
    @Test
    fun `la clave sigue empezando por la version de la app`() {
        assertTrue(SourceCache.ficheKey(8, url).startsWith("fiche|${app.kaizen.BuildConfig.VERSION_CODE}|"))
    }
}
