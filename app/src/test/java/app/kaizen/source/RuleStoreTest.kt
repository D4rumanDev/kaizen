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
    fun `un fichero remoto malo no se lee y no toca lo guardado, y uno bueno se funde`() {
        // Los dos pasos que da RulesSync.apply: leer el fichero ajeno (parseRemote) y fundirlo (update + merge).
        val dir = tempDir()
        val store = store(dir)
        store.update { it.with(d(Decision.Kind.SEPARAR, 1, 2, now)) }
        val before = File(dir, "rules.json").readText()
        assertNull(store.parseRemote(file(listOf(dec(a = "no")))))
        assertEquals(before, File(dir, "rules.json").readText())
        val good = store.parseRemote(file(listOf(dec(a = "0000000000000003", b = "0000000000000004"))))!!
        assertTrue(store.update { it.merge(good) })
        assertEquals(2, store.load().active().size)
        assertNull(store.parseRemote(file(listOf(dec()), version = 1)))
    }

    @Test
    fun `un fichero local ilegible no se toma por sin reglas ni se pisa`() {
        val dir = tempDir()
        File(dir, "rules.json").writeText("basura")
        val store = store(dir)
        assertFalse(store.update { it.with(d(Decision.Kind.SEPARAR, 1, 2, now)) })
        assertEquals("basura", File(dir, "rules.json").readText())
    }
    @Test
    fun `loadOrNull distingue un fichero ilegible de que no haya reglas`() {
        val dir = tempDir()
        val store = store(dir)
        assertEquals(RuleSet.EMPTY, store.loadOrNull())
        File(dir, "rules.json").writeText("basura")
        assertEquals(null, store.loadOrNull())
        // La copia anterior buena sí se lee.
        val good = tempDir()
        val other = store(good)
        assertTrue(other.update { it.with(d(Decision.Kind.SEPARAR, 1, 2, now)) })
        assertEquals(1, other.loadOrNull()?.active()?.size)
    }

    // ---- endurecimiento tras la auditoria -----------------------------------------------------------------------------------------

    @Test
    fun `pairs y separations solo cuentan las parejas vigentes del tipo pedido y van normalizadas`() {
        val rules = RuleSet.EMPTY.withAll(listOf(
            d(Decision.Kind.SEPARAR, 9L, 3L, 1), // llega con a > b: se guarda como (3, 9)
            d(Decision.Kind.SEPARAR, 5L, 6L, 1, state = Decision.State.CLEARED), // lápida: no cuenta
            d(Decision.Kind.UNIR, 1L, 2L, 2),
            d(Decision.Kind.PORTADA, 7L, null, 3, value = "https://x/y.jpg")
        ))
        assertEquals(listOf(3L to 9L), rules.pairs(Decision.Kind.SEPARAR))
        assertEquals(listOf(1L to 2L), rules.pairs(Decision.Kind.UNIR))
        assertTrue(rules.pairs(Decision.Kind.PORTADA).isEmpty())
        assertEquals(mapOf(3L to setOf(9L), 9L to setOf(3L)), rules.separations())
    }

    private fun many(n: Int, at: Long = now) = RuleSet.EMPTY.withAll((0 until n).map { Decision(Decision.Kind.SEPARAR, 1L + it, 1_000_000L + it, null, at, "x", Decision.State.SET) })

    @Test
    fun `el fichero local puede pasar del tope de los ficheros ajenos y se sigue leyendo`() {
        val dir = tempDir()
        val store = store(dir)
        // 20 001 decisiones propias (por ejemplo tras fundir dos equipos): el fichero local sigue siendo legible y modificable.
        assertTrue(store.update { many(RuleStore.MAX_DECISIONS + 1) })
        assertEquals(RuleStore.MAX_DECISIONS + 1, store(dir).load().size)
        assertTrue(store(dir).update { it.with(d(Decision.Kind.UNIR, 1, 2, now)) })
        assertEquals(RuleStore.MAX_DECISIONS + 2, store(dir).load().size)
        // Pero un fichero AJENO con mas del tope sigue rechazandose.
        assertNull(RuleStore.parse(RuleStore.toJson(many(RuleStore.MAX_DECISIONS + 1), "otro"), now))
    }

    @Test
    fun `una actualizacion que pasaria del tope local no se escribe ni estropea lo guardado`() {
        val dir = tempDir()
        val store = store(dir)
        store.update { many(3) }
        val before = File(dir, "rules.json").readText()
        assertFalse(store.update { it.merge(many(RuleStore.MAX_LOCAL + 1)) })
        assertEquals(before, File(dir, "rules.json").readText())
        assertEquals(3, store.load().size)
    }

    @Test
    fun `un fichero local ilegible se recupera de la copia anterior y la siguiente escritura lo arregla`() {
        val dir = tempDir()
        val store = store(dir)
        store.update { it.with(d(Decision.Kind.SEPARAR, 1, 2, now)) }
        store.update { it.with(d(Decision.Kind.SEPARAR, 3, 4, now)) } // ahora hay copia (.bak) con la primera
        File(dir, "rules.json").writeText("basura") // la TV se desenchufo a medias
        assertEquals(1, store(dir).load().active().size)
        assertTrue(store(dir).update { it.with(d(Decision.Kind.UNIR, 5, 6, now)) })
        assertEquals(2, store(dir).load().active().size)
        assertTrue(File(dir, "rules.json").readText().startsWith("{"))
    }

    @Test
    fun `una union de una ficha consigo misma no se acepta ni inutiliza el fichero`() {
        val s = set(d(Decision.Kind.UNIR, 7, 7, 1), d(Decision.Kind.SEPARAR, 8, 8, 1))
        assertEquals(0, s.size)
        val dir = tempDir()
        val store = store(dir)
        assertTrue(store.update { it.with(d(Decision.Kind.UNIR, 9, 9, now)).with(d(Decision.Kind.SEPARAR, 1, 2, now)) })
        assertEquals(1, store(dir).load().size)
    }

    @Test
    fun `la marca no desborda con una decision en el limite`() {
        val s = set(d(Decision.Kind.SEPARAR, 1, 2, at = Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, s.stamp(now))
    }

    @Test
    fun `un texto enorme se rechaza antes de leerlo`() {
        assertNull(RuleStore.parse(" ".repeat(RuleStore.MAX_REMOTE_TEXT + 1), now))
    }

    @Test
    fun `dos almacenes sobre el mismo fichero no pierden cambios al escribir a la vez`() {
        val dir = tempDir()
        val a = store(dir)
        val b = store(dir)
        val threads = (0 until 2).map { t ->
            Thread { repeat(40) { i -> (if (t == 0) a else b).update { it.with(d(Decision.Kind.SEPARAR, 1L + i + 100L * t, 5_000L + i + 100L * t, now)) } } }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(80, store(dir).load().size)
    }

    @Test
    fun `construir con muchas decisiones es lineal`() {
        val start = System.nanoTime()
        val s = many(20_000)
        val text = RuleStore.toJson(s, "x")
        assertEquals(20_000, RuleStore.parse(text, now)!!.size)
        val seconds = (System.nanoTime() - start) / 1e9
        assertTrue("tardo $seconds s", seconds < 5)
    }
    @Test
    fun `la lapida de una portada, sin direccion, se escribe y se vuelve a leer sin perder las demas decisiones`() {
        val dir = tempDir()
        val store = store(dir)
        assertTrue(store.update { it.with(d(Decision.Kind.SEPARAR, 1, 2, now)).with(d(Decision.Kind.PORTADA, 7, null, now, value = "https://x/c.jpg")) })
        assertTrue(store.update { it.with(d(Decision.Kind.PORTADA, 7, null, now + 1, state = Decision.State.CLEARED)) })
        val back = store(dir).load()
        assertEquals(1, back.active().size)
        assertEquals(Decision.Kind.SEPARAR, back.active().single().kind)
        assertEquals(2, back.size) // la separacion vigente y la lapida de la portada
        // Una portada VIGENTE sin direccion sigue siendo un fichero invalido.
        val bad = JSONObject().put("version", 2).put("device", "x").put("decisions", JSONArray(listOf(
            JSONObject().put("k", "p").put("a", "0000000000000007").put("b", JSONObject.NULL).put("v", JSONObject.NULL).put("at", now).put("by", "x").put("s", 1)))).toString()
        assertNull(RuleStore.parse(bad, now))
    }
}
