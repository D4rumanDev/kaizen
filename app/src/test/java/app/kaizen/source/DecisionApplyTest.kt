package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Aplicar a los enlaces lo que dicen las decisiones recibidas (AC1, AC2, AC5, AC11, AC13, AC18, AC22, AC25), solo con el interruptor encendido. */
class DecisionApplyTest {
    private val decisions = DecisionStore(FakeDecisionRowDao()) { it() }
    private val links = MemFuenteDao()
    private val tx: (() -> Unit) -> Unit = { it() }

    private fun dec(v: Veredicto, id: Long, fecha: Long = 10L, fiable: Boolean = true, s: String = "uno") = DecisionRecord("a", s, id, v, fecha, fiable, fecha)
    private fun row(id: Long?, estado: String, origen: String, s: String = "uno", nivel: String = "seguro") = AnimeFuente("a", s, id, estado, origen, nivel, 0.9, 5L)
    private fun run(enabled: Boolean = true, exists: (String, String) -> Boolean = { _, _ -> true }) = DecisionApply.run(decisions, links, exists, tx, enabled, at = 100L)
    private fun now(s: String = "uno") = links.rows["a" to s]

    @Test
    fun `plan y recuento no escriben nada`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.AUTO))); links.puts = 0
        decisions.put(listOf(dec(Veredicto.NO, 7)))
        val putsBefore = (decisions.all().size)
        val plan = DecisionApply.plan(decisions, links, { _, _ -> true }, 100L)
        assertEquals(1, plan.changes.size)
        assertEquals(0, links.puts)
        assertEquals(AnimeFuente.APLICADO, now()?.estado)
        assertEquals(putsBefore, decisions.all().size)
    }

    @Test
    fun `con el interruptor apagado no cambia ningun enlace pero cuenta lo previsto`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.AUTO))); links.puts = 0
        decisions.put(listOf(dec(Veredicto.NO, 7)))
        val r = run(enabled = false)
        assertEquals(1, r.planned); assertEquals(0, r.applied); assertEquals(0, links.puts)
        assertEquals(AnimeFuente.APLICADO, now()?.estado)
    }

    @Test
    fun `un no recibido quita el enlace aplicado y deja rechazado`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.AUTO)))
        decisions.put(listOf(dec(Veredicto.NO, 7)))
        val r = run()
        assertEquals(1, r.applied); assertTrue(r.regroup)
        val n = now()!!
        assertEquals(AnimeFuente.SIN_RESULTADO, n.estado); assertEquals(AnimeFuente.AUTO, n.origen); assertEquals("rechazado", n.nivel); assertNull(n.anilistId)
    }

    @Test
    fun `un si recibido sobre un automatico al mismo anime consta como usuario`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.AUTO)))
        decisions.put(listOf(dec(Veredicto.SI, 7)))
        run()
        assertEquals(AnimeFuente.USUARIO, now()?.origen); assertEquals(AnimeFuente.APLICADO, now()?.estado); assertEquals(7L, now()?.anilistId)
    }

    @Test
    fun `un si recibido sobre otro anime manda el del usuario`() {
        links.put(listOf(row(8, AnimeFuente.APLICADO, AnimeFuente.AUTO)))
        decisions.put(listOf(dec(Veredicto.SI, 7)))
        run()
        assertEquals(7L, now()?.anilistId); assertEquals(AnimeFuente.USUARIO, now()?.origen)
    }

    @Test
    fun `un si ya aplicado como usuario no cambia nada y repetir no escribe`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.USUARIO))); links.puts = 0
        decisions.put(listOf(dec(Veredicto.SI, 7)))
        val r = run()
        assertEquals(0, r.planned); assertEquals(0, links.puts); assertFalse(r.regroup)
    }

    @Test
    fun `un deshecho sobre un si del usuario deja la ficha como duda de ese anime`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.USUARIO)))
        decisions.put(listOf(dec(Veredicto.SI, 7, 10L), dec(Veredicto.DESHECHO, 7, 20L)))
        run()
        val n = now()!!
        assertEquals(AnimeFuente.PENDIENTE, n.estado); assertEquals(AnimeFuente.AUTO, n.origen); assertEquals("deshecho", n.nivel); assertEquals(7L, n.anilistId)
        assertTrue(n.puntuacion >= AnilistMatcher.DUDOSO_FROM)
    }

    @Test
    fun `un deshecho no quita un enlace automatico que nadie decidio`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.AUTO)))
        decisions.put(listOf(dec(Veredicto.NO, 7, 10L), dec(Veredicto.DESHECHO, 7, 20L)))
        assertEquals(0, run().planned)
        assertEquals(AnimeFuente.APLICADO, now()?.estado)
    }

    @Test
    fun `una ficha ausente no se toca y se aplica cuando llega`() {
        decisions.put(listOf(dec(Veredicto.SI, 7)))
        assertEquals(0, run(exists = { _, _ -> false }).planned)
        assertTrue(links.rows.isEmpty())
        run(exists = { _, _ -> true })
        assertEquals(7L, now()?.anilistId)
    }

    @Test
    fun `un par contrario sin fecha fiable quita el enlace y deja la ficha como duda`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.USUARIO)))
        decisions.put(listOf(dec(Veredicto.SI, 7, 10L, fiable = false), dec(Veredicto.NO, 7, 12L, fiable = false)))
        run()
        val n = now()!!
        assertEquals(AnimeFuente.PENDIENTE, n.estado); assertEquals(AnimeFuente.AUTO, n.origen); assertEquals("contrario", n.nivel); assertEquals(7L, n.anilistId)
    }

    @Test
    fun `una fila cambiada desde el plan se salta`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.AUTO)))
        decisions.put(listOf(dec(Veredicto.NO, 7)))
        val plan = DecisionApply.plan(decisions, links, { _, _ -> true }, 100L)
        links.put(listOf(row(9, AnimeFuente.APLICADO, AnimeFuente.USUARIO)))
        val r = DecisionApply.execute(plan, links, tx)
        assertEquals(1, r.skipped); assertEquals(0, r.applied)
        assertEquals(9L, now()?.anilistId)
    }

    @Test
    fun `una interrupcion a mitad y repetir deja lo mismo sin duplicar`() {
        listOf("uno", "dos", "tres").forEach { links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.AUTO, it))) }
        decisions.put(listOf("uno", "dos", "tres").map { dec(Veredicto.NO, 7, s = it) })
        links.puts = 0; links.failOnPut = 2
        assertThrows(java.io.IOException::class.java) { run() }
        links.failOnPut = null
        val second = run()
        assertEquals(2, second.applied)
        assertEquals(3, links.rows.size)
        assertTrue(links.rows.values.all { it.estado == AnimeFuente.SIN_RESULTADO })
        assertEquals(0, run().planned)
    }

    @Test
    fun `enable sin copia confirmada lanza y no enciende nada`() {
        var value: Boolean? = null
        assertThrows(IllegalArgumentException::class.java) { DecisionApply.enable(false) { value = it } }
        assertNull(value)
        DecisionApply.enable(true) { value = it }
        assertEquals(true, value)
    }

    @Test
    fun `repetir tras un contrario o un deshecho no cambia nada mas`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.USUARIO), row(8, AnimeFuente.APLICADO, AnimeFuente.USUARIO, "dos")))
        decisions.put(listOf(
            dec(Veredicto.SI, 7, 10L, fiable = false), dec(Veredicto.NO, 7, 12L, fiable = false),
            dec(Veredicto.SI, 8, 10L, s = "dos"), dec(Veredicto.DESHECHO, 8, 20L, s = "dos")))
        assertEquals(2, run().applied)
        links.puts = 0
        val again = run()
        assertEquals(0, again.planned); assertEquals(0, links.puts); assertFalse(again.regroup)
    }

    @Test
    fun `un si ganador a otro anime sobre un par sin decidir termina aplicado`() {
        links.put(listOf(row(7, AnimeFuente.APLICADO, AnimeFuente.USUARIO)))
        decisions.put(listOf(dec(Veredicto.SI, 7, 10L, fiable = false), dec(Veredicto.NO, 7, 12L, fiable = false), dec(Veredicto.SI, 9, 30L)))
        run(); run()
        assertEquals(9L, now()?.anilistId); assertEquals(AnimeFuente.APLICADO, now()?.estado)
        assertEquals(0, run().planned)
    }
}
