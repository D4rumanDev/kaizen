package app.kaizen.source

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.time.Duration.Companion.days

/** Las decisiones del usuario sobre fichas (unir, separar, portada) con tiempo y lápida: la fusión no depende del orden ni de repetir. */
class RuleStoreTest {
    private val now = 1_800_000_000_000L
    private val day = 1.days.inWholeMilliseconds

    private fun d(kind: Decision.Kind, a: Long, b: Long?, at: Long, by: String = "x", state: Decision.State = Decision.State.SET, value: String? = null) =
        Decision(kind, a, b, value, at, by, state)

    private fun set(vararg ds: Decision) = ds.fold(RuleSet.EMPTY) { acc, x -> acc.with(x) }

    // ---- fusión -------------------------------------------------------------------------------------------------------------------

    private fun random(r: Random): RuleSet {
        var s = RuleSet.EMPTY
        repeat(r.nextInt(6)) {
            val kind = Decision.Kind.values()[r.nextInt(3)]
            val a = 1L + r.nextInt(4)
            val b = if (kind == Decision.Kind.PORTADA) null else 1L + r.nextInt(4)
            if (b == a) return@repeat
            val value = if (kind == Decision.Kind.PORTADA) "https://x/${r.nextInt(3)}.jpg" else null
            s = s.with(d(kind, a, b, 1L + r.nextInt(5), listOf("x", "y")[r.nextInt(2)], Decision.State.values()[r.nextInt(2)], value))
        }
        return s
    }

    @Test
    fun `merge es conmutativa, asociativa e idempotente en 10000 conjuntos aleatorios`() {
        val r = Random(20261128L)
        repeat(10_000) {
            val a = random(r)
            val b = random(r)
            val c = random(r)
            assertEquals(a.merge(b), b.merge(a))
            assertEquals(a.merge(b).merge(c), a.merge(b.merge(c)))
            assertEquals(a, a.merge(a))
            assertEquals(a.merge(b), a.merge(b).merge(b))
        }
    }

    @Test
    fun `gana la decision mas reciente de la misma clave`() {
        val old = set(d(Decision.Kind.SEPARAR, 1, 2, at = 5))
        val newer = set(d(Decision.Kind.SEPARAR, 2, 1, at = 9, state = Decision.State.CLEARED))
        assertTrue(old.merge(newer).active().isEmpty())
        assertTrue(newer.merge(old).active().isEmpty())
    }

    @Test
    fun `una lapida mas antigua no deshace una decision posterior`() {
        val cleared = set(d(Decision.Kind.SEPARAR, 1, 2, at = 3, state = Decision.State.CLEARED))
        val later = set(d(Decision.Kind.SEPARAR, 1, 2, at = 8))
        assertEquals(1, cleared.merge(later).active().size)
    }

    @Test
    fun `el par se normaliza y la clave no depende del orden de a y b`() {
        val s = set(d(Decision.Kind.UNIR, 9, 3, at = 1))
        val only = s.active().single()
        assertEquals(3L, only.a)
        assertEquals(9L, only.b)
    }

    @Test
    fun `en empate manda separar sobre unir sobre quitar`() {
        // Misma marca: el SET gana al CLEARED de la misma clave, y el resultado no depende del orden.
        val set = set(d(Decision.Kind.UNIR, 1, 2, at = 4))
        val cleared = set(d(Decision.Kind.UNIR, 1, 2, at = 4, state = Decision.State.CLEARED))
        assertEquals(1, set.merge(cleared).active().size)
        assertEquals(1, cleared.merge(set).active().size)
        // Entre claves distintas con la misma marca ambas siguen vigentes; separar se lista antes (la partición lo usa para vetar).
        val both = set(d(Decision.Kind.UNIR, 1, 2, at = 4), d(Decision.Kind.SEPARAR, 1, 2, at = 4))
        assertEquals(listOf(Decision.Kind.SEPARAR, Decision.Kind.UNIR), both.active().map { it.kind })
    }

    @Test
    fun `dos decisiones distintas con la misma marca y equipo se resuelven siempre igual`() {
        val p1 = set(d(Decision.Kind.PORTADA, 1, null, at = 4, value = "https://x/a.jpg"))
        val p2 = set(d(Decision.Kind.PORTADA, 1, null, at = 4, value = "https://x/b.jpg"))
        assertEquals(p1.merge(p2), p2.merge(p1))
    }

    @Test
    fun `la marca de Lamport nunca es anterior a una decision ya vista`() {
        val s = set(d(Decision.Kind.UNIR, 1, 2, at = now + 5_000))
        assertEquals(now + 5_001, s.stamp(now))
        assertEquals(now + 9, RuleSet.EMPTY.stamp(now + 9))
        assertEquals(now + 5_001, set(d(Decision.Kind.UNIR, 1, 2, at = now + 5_000, state = Decision.State.CLEARED)).stamp(now))
    }

    // ---- JSON ---------------------------------------------------------------------------------------------------------------------

    @Test
    fun `el JSON lleva los ids en hexadecimal y vuelve igual`() {
        val big = FichaId.of("animeav1", "dragon-ball-z")
        val s = set(
            d(Decision.Kind.SEPARAR, big, 7L, at = 11, by = "shield"),
            d(Decision.Kind.PORTADA, 7L, null, at = 12, value = "https://x/c.jpg"),
            d(Decision.Kind.UNIR, 7L, 8L, at = 13, state = Decision.State.CLEARED)
        )
        val text = RuleStore.toJson(s, "shield")
        val json = JSONObject(text)
        assertEquals(2, json.getInt("version"))
        assertEquals("shield", json.getString("device"))
        val first = json.getJSONArray("decisions").getJSONObject(0)
        assertTrue(first.get("a") is String && first.getString("a").length == 16)
        assertEquals(s, RuleStore.parse(text, now))
        assertEquals(text, RuleStore.toJson(RuleStore.parse(text, now)!!, "shield")) // texto estable
    }

    // ---- ficheros ajenos ----------------------------------------------------------------------------------------------------------

    private fun file(decisions: List<JSONObject>, version: Int = 2) =
        JSONObject().put("version", version).put("device", "otro").put("decisions", JSONArray(decisions)).toString()

    private fun dec(k: String = "s", a: String = "0000000000000001", b: String? = "0000000000000002", v: String? = null, at: Long = now, by: String = "otro", s: Int = 1) =
        JSONObject().put("k", k).put("a", a).put("b", b ?: JSONObject.NULL).put("v", v ?: JSONObject.NULL).put("at", at).put("by", by).put("s", s)

    @Test
    fun `un fichero valido se acepta`() {
        val s = RuleStore.parse(file(listOf(dec(), dec(k = "p", b = null, v = "https://x/a.jpg"))), now)
        assertNotNull(s)
        assertEquals(2, s!!.active().size)
    }

    @Test
    fun `los ficheros corruptos u hostiles se rechazan enteros`() {
        val bad = mapOf(
            "version 1" to file(listOf(dec()), version = 1),
            "version desconocida" to file(listOf(dec()), version = 9),
            "sin version" to """{"decisions":[]}""",
            "no es JSON" to "esto no es json",
            "vacio" to "",
            "mas de 20000 decisiones" to file(List(20_001) { dec(a = FichaId.hex(it + 1L), b = FichaId.hex(it + 5L)) }),
            "valor de mas de 400" to file(listOf(dec(k = "p", b = null, v = "https://x/" + "a".repeat(400)))),
            "portada no https" to file(listOf(dec(k = "p", b = null, v = "http://x/a.jpg"))),
            "portada sin valor" to file(listOf(dec(k = "p", b = null, v = null))),
            "valor en una union" to file(listOf(dec(v = "https://x/a.jpg"))),
            "id no hexadecimal" to file(listOf(dec(a = "zzzzzzzzzzzzzzzz"))),
            "id corto" to file(listOf(dec(a = "01"))),
            "id con mayusculas" to file(listOf(dec(a = "00000000000000AB"))),
            "id con bit de signo" to file(listOf(dec(a = "ffffffffffffffff"))),
            "id cero" to file(listOf(dec(a = "0000000000000000"))),
            "id como numero" to file(listOf(dec().put("a", 1))),
            "union de una ficha consigo misma" to file(listOf(dec(a = "0000000000000001", b = "0000000000000001"))),
            "union sin segunda ficha" to file(listOf(dec(b = null))),
            "tipo desconocido" to file(listOf(dec(k = "z"))),
            "estado desconocido" to file(listOf(dec(s = 2))),
            "marca a mas de un dia en el futuro" to file(listOf(dec(at = now + day + 1))),
            "marca negativa" to file(listOf(dec(at = -1))),
            "equipo enorme" to file(listOf(dec(by = "q".repeat(65)))),
            "una buena y una mala" to file(listOf(dec(), dec(a = "no")))
        )
        for ((name, text) in bad) assertNull("«$name» debe rechazarse", RuleStore.parse(text, now))
    }

    @Test
    fun `una marca dentro del dia de margen se acepta`() {
        assertNotNull(RuleStore.parse(file(listOf(dec(at = now + day))), now))
    }

    // ---- almacen en disco ---------------------------------------------------------------------------------------------------------

    private fun store(dir: File, clock: () -> Long = { now }) = RuleStore({ File(dir, "rules.json") }, clock, "shield")

    private fun tempDir() = java.nio.file.Files.createTempDirectory("rules").toFile().also { it.deleteOnExit() }

    @Test
    fun `update guarda de forma atomica y load lo lee`() {
        val dir = tempDir()
        val store = store(dir)
        assertTrue(store.load().active().isEmpty())
        assertTrue(store.update { it.with(d(Decision.Kind.SEPARAR, 1, 2, store.stampOf(it))) })
        assertEquals(1, store(dir).load().active().size) // otra instancia lee lo guardado
        assertFalse(File(dir, "rules.json.tmp").exists())
    }

    @Test
    fun `mergeRemote rechaza un fichero malo sin tocar lo guardado y funde uno bueno`() {
        val dir = tempDir()
        val store = store(dir)
        store.update { it.with(d(Decision.Kind.SEPARAR, 1, 2, now)) }
        val before = File(dir, "rules.json").readText()
        assertFalse(store.mergeRemote(file(listOf(dec(a = "no")))))
        assertEquals(before, File(dir, "rules.json").readText())
        assertTrue(store.mergeRemote(file(listOf(dec(a = "0000000000000003", b = "0000000000000004")))))
        assertEquals(2, store.load().active().size)
        assertFalse(store.mergeRemote(file(listOf(dec()), version = 1)))
    }

    @Test
    fun `un fichero local ilegible no se toma por sin reglas ni se pisa`() {
        val dir = tempDir()
        File(dir, "rules.json").writeText("basura")
        val store = store(dir)
        assertFalse(store.update { it.with(d(Decision.Kind.SEPARAR, 1, 2, now)) })
        assertEquals("basura", File(dir, "rules.json").readText())
    }
}
