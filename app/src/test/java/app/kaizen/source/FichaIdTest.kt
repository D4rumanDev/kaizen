package app.kaizen.source

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * El id de ficha es igual en todos los equipos: SHA-256 de `fuente` + 0x00 + `slug`, los 8 primeros bytes, bit de signo a 0.
 * Los vectores se calcularon con una implementación independiente (Python `hashlib`), no con este código.
 */
class FichaIdTest {
    private val vectors = listOf(
        Triple("animeav1", "dragon-ball-z", "666295c8b8e65a32"),
        Triple("jkanime", "high-school-dxd", "7d12c3c5dacd82fd"),
        Triple("animeav1", "shigatsu-wa-kimi-no-uso", "2d750a9873cefb9d"),
        Triple("animeflv", "ñandú-café", "483cfd2a5076802f"), // tildes y eñe
        Triple("jkanime", "君の名は", "694512624560536b"), // caracteres no ASCII
        Triple("a", "", "7fe9aaeaa2a2d504"), // slug vacío
        Triple("", "b", "57eb35615d47f34e"), // fuente vacía
        Triple("animeav1", "a\u0001", "3a070a3a22ffbce1") // el carácter de sal también es un slug válido
    )

    @Test
    fun `los vectores fijos dan el id esperado`() {
        for ((fuente, slug, hex) in vectors) assertEquals("$fuente:$slug", hex, FichaId.hex(FichaId.of(fuente, slug)))
    }

    @Test
    fun `el id es siempre positivo y determinista`() {
        for ((fuente, slug, _) in vectors) {
            val id = FichaId.of(fuente, slug)
            assertTrue(id > 0)
            assertEquals(id, FichaId.of(fuente, slug))
        }
    }

    @Test
    fun `el separador impide que dos fichas distintas den la misma entrada`() {
        assertTrue(FichaId.of("ab", "c") != FichaId.of("a", "bc"))
    }

    @Test
    fun `no se normaliza el slug`() {
        assertTrue(FichaId.of("animeav1", "Dragon-Ball-Z") != FichaId.of("animeav1", "dragon-ball-z"))
    }

    @Test
    fun `ida y vuelta hexadecimal de 16 caracteres`() {
        for (id in listOf(1L, 255L, 0x0123456789abcdefL, Long.MAX_VALUE)) {
            val hex = FichaId.hex(id)
            assertEquals(16, hex.length)
            assertEquals(id, FichaId.parse(hex))
        }
        assertEquals("0000000000000001", FichaId.hex(1L))
    }

    @Test
    fun `parse rechaza lo que no es un id valido`() {
        for (bad in listOf("", "1", "666295c8b8e65a3", "666295c8b8e65a32f", "666295C8B8E65A32", "zzzzzzzzzzzzzzzz", "ffffffffffffffff", "8000000000000000", "0000000000000000", " 666295c8b8e65a3", "-66295c8b8e65a32"))
            assertNull("«$bad» no es un id", FichaId.parse(bad))
    }

    @Test
    fun `una colision inyectada se detecta y se resuelve igual sea cual sea el orden`() {
        val fichas = listOf("a" to "uno", "b" to "dos", "c" to "tres")
        val collide: (String, String) -> Long = { f, s -> if (s == "uno" || s == "dos") 7L else FichaId.of(f, s) }
        assertEquals(listOf(("a" to "uno") to ("b" to "dos")), FichaId.collisions(fichas, collide))
        val forward = FichaId.assign(fichas, collide)
        val backward = FichaId.assign(fichas.reversed(), collide)
        assertEquals(forward, backward)
        assertEquals(3, forward.values.toSet().size)
        assertEquals(7L, forward["a" to "uno"]) // la menor por (fuente, slug) conserva su id
        assertTrue(forward.values.all { it > 0 })
    }

    @Test
    fun `sin colisiones assign devuelve el id puro`() {
        val fichas = vectors.map { it.first to it.second }
        assertTrue(FichaId.collisions(fichas).isEmpty())
        assertEquals(fichas.associateWith { FichaId.of(it.first, it.second) }, FichaId.assign(fichas))
    }

    @Test
    fun `no hay colisiones en las fichas reales`() {
        val dirName = System.getProperty("repro.dir") ?: System.getenv("REPRO_DIR")
        assumeTrue(dirName != null)
        val snap = File(dirName!!, "catalog-snapshot.json.gz")
        assumeTrue(snap.isFile)
        val text = GZIPInputStream(snap.inputStream()).bufferedReader().readText()
        val fichas = JsonParser.parseString(text).asJsonObject["links"].asJsonArray.map { it.asJsonObject }
            .map { it["sourceId"].asString to it["slug"].asString }.distinct()
        assertTrue("faltan fichas", fichas.size > 1000)
        assertTrue(FichaId.collisions(fichas).isEmpty())
        println("FICHAID fichas=${fichas.size} colisiones=0")
    }
}
