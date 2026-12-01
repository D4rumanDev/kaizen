package app.kaizen.source

import app.kaizen.domain.WatchInsights
import app.kaizen.pojos.av1.SeriesKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** La tabla única de formatos de AniList: lo que antes estaba repartido en cinco listas sale de una. */
class AnilistFormatTest {
    @Test
    fun `los siete formatos de AniList estan y cada uno tiene nombre, clase y tipo`() {
        assertEquals(setOf("TV", "TV_SHORT", "ONA", "MOVIE", "OVA", "SPECIAL", "MUSIC"), AnilistFormat.codes)
        assertEquals(AnilistFormat.codes, WebFichaSchema.FORMATS)
        AnilistFormat.codes.forEach { code ->
            assertTrue(code, AnilistFormat.label(code)!!.isNotBlank())
            assertTrue(code, AnilistFormat.group(code) != null)
        }
    }

    @Test
    fun `OVA y especial son gemelos, la musica solo de su clase y el ONA no es una serie de TV`() {
        assertTrue(AnilistFormat.same("OVA", "SPECIAL") && AnilistFormat.same("SPECIAL", "OVA") && AnilistFormat.same("TV", "TV"))
        assertFalse(AnilistFormat.same("OVA", "MUSIC"))
        assertFalse(AnilistFormat.same(null, "OVA"))
        assertEquals("corto", AnilistFormat.group("MUSIC"))
        assertEquals("serie", AnilistFormat.group("ONA"))
        assertEquals(listOf(true, true, false, false), listOf("TV", "TV_SHORT", "ONA", "MOVIE").map(AnilistFormat::isTv))
        assertEquals(listOf("OVA", "ONA", "SPECIAL"), AnilistFormat.searchIn("OVA"))
        assertTrue(AnilistFormat.searchIn("TV").isEmpty() && AnilistFormat.searchIn(null).isEmpty())
    }

    @Test
    fun `el tipo de serie y las etiquetas salen de la misma tabla`() {
        assertEquals(listOf(SeriesKind.ANIME, SeriesKind.MOVIE, SeriesKind.OVA, SeriesKind.SPECIAL, SeriesKind.SPECIAL, SeriesKind.ANIME),
            listOf("TV", "MOVIE", "OVA", "SPECIAL", "MUSIC", null).map(AnilistFormat::kind))
        assertEquals("Serie de TV", AnilistLabels.format("TV"))
        assertEquals("Serie", WatchInsights.formatName("TV"))
        assertEquals("Sin datos", WatchInsights.formatName(null))
        assertEquals("RARO", WatchInsights.formatName("RARO"))
        assertEquals(null, AnilistLabels.format(null))
    }
}
