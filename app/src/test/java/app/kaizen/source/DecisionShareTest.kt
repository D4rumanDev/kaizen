package app.kaizen.source

import app.kaizen.commons.sync.DeviceSync
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream

/** Las decisiones del usuario que viajan entre equipos por la carpeta compartida: dos o tres equipos simulados y una carpeta en memoria, sin red. */
class DecisionShareTest {
    private class Device {
        val dao = FakeDecisionRowDao()
        val store = DecisionStore(dao) { it() }
    }

    private val folder = MemRemoteStore()
    private val a = Device()
    private val b = Device()
    private val c = Device()

    private fun rec(v: Veredicto, anime: Long = 1, fecha: Long = 100, fiable: Boolean = true, slug: String = "x") =
        DecisionRecord("animeav1", slug, anime, v, fecha, fiable, fecha)

    private fun sync(d: Device, now: Long) = runBlocking { DecisionShare.run(folder, d.store, now) }

    private fun effective(d: Device, slug: String = "x") = DecisionRules.effective(d.store.forFicha("animeav1", slug))

    @Test
    fun `un no decidido en A llega a B con su fecha original y su fiabilidad`() {
        a.store.put(listOf(rec(Veredicto.NO, fecha = 100)))
        sync(a, now = 500)
        sync(b, now = 900)
        val got = b.store.all().single()
        assertEquals(Veredicto.NO, got.veredicto)
        assertEquals(100L, got.fecha)
        assertTrue(got.fiable)
        assertEquals("la hora de vista es la de B, no la de A", 900L, got.vista)
        assertEquals(setOf(1L), effective(b).rejected)
    }

    @Test
    fun `un si decidido en A llega a B`() {
        a.store.put(listOf(rec(Veredicto.SI, anime = 7)))
        sync(a, 500); sync(b, 900)
        assertEquals(7L, effective(b).link)
    }

    @Test
    fun `deshacer en A llega a B y retira la decision`() {
        a.store.put(listOf(rec(Veredicto.NO, fecha = 100)))
        sync(a, 500); sync(b, 600)
        a.store.put(listOf(rec(Veredicto.DESHECHO, fecha = 200)))
        sync(a, 700); sync(b, 800)
        assertTrue(effective(b).rejected.isEmpty())
    }

    @Test
    fun `una decision de B mas reciente que el deshacer de A se conserva`() {
        a.store.put(listOf(rec(Veredicto.NO, fecha = 100), rec(Veredicto.DESHECHO, fecha = 200)))
        b.store.put(listOf(rec(Veredicto.NO, fecha = 300)))
        sync(a, 500); sync(b, 600); sync(a, 700)
        assertEquals(setOf(1L), effective(a).rejected)
        assertEquals(setOf(1L), effective(b).rejected)
    }

    @Test
    fun `repetir la sincronizacion sin cambios no escribe ni en la carpeta ni en local`() {
        a.store.put(listOf(rec(Veredicto.NO), rec(Veredicto.SI, anime = 2, slug = "y")))
        sync(a, 500); sync(b, 600)
        val carpeta = folder.writes
        val localA = a.dao.puts
        val localB = b.dao.puts
        sync(a, 1_000); sync(b, 1_100); sync(a, 1_200)
        assertEquals(carpeta, folder.writes)
        assertEquals(localA, a.dao.puts)
        assertEquals(localB, b.dao.puts)
    }

    @Test
    fun `reenviar una decision no cambia su fecha original`() {
        a.store.put(listOf(rec(Veredicto.NO, fecha = 100)))
        sync(a, 500); sync(b, 900); sync(c, 1_300)
        assertEquals(100L, c.store.all().single().fecha)
        assertEquals(1_300L, c.store.all().single().vista)
    }

    @Test
    fun `el fichero no lleva la hora de vista`() {
        a.store.put(listOf(rec(Veredicto.NO)))
        sync(a, 500)
        val json = GZIPInputStream(folder.files.getValue(DecisionShare.FILE).inputStream()).bufferedReader().readText()
        assertFalse(json.contains("vista"))
        assertTrue(json.contains("fecha"))
    }

    @Test
    fun `las dudas pendientes y los descartes automaticos no viajan porque nunca estan en el registro`() {
        // Solo `put` de decisiones del usuario llena el registro: lo que no se guarda ahí no sale en el fichero.
        a.store.put(listOf(rec(Veredicto.NO)))
        sync(a, 500)
        val bytes = folder.files.getValue(DecisionShare.FILE)
        assertEquals(1, DecisionShare.decode(bytes)!!.size)
    }

    @Test
    fun `un fallo de lectura no escribe nada ni toca lo local`() {
        a.store.put(listOf(rec(Veredicto.NO)))
        sync(a, 500)
        val antes = folder.files.getValue(DecisionShare.FILE).toList()
        b.store.put(listOf(rec(Veredicto.SI, anime = 9, slug = "z")))
        folder.failReads = true
        val failed = runCatching { sync(b, 600) }.isFailure
        assertTrue(failed)
        assertEquals(antes, folder.files.getValue(DecisionShare.FILE).toList())
        assertEquals(1, b.store.all().size)
    }

    @Test
    fun `un fichero corrupto no se reescribe`() {
        folder.files[DecisionShare.FILE] = "esto no es un gzip".toByteArray()
        b.store.put(listOf(rec(Veredicto.NO)))
        val result = sync(b, 600)
        assertNotNull(result.skipped)
        assertEquals("esto no es un gzip", String(folder.files.getValue(DecisionShare.FILE)))
        assertEquals(0, folder.writes)
    }

    @Test
    fun `un fichero de una version desconocida no se reescribe`() {
        folder.files[DecisionShare.FILE] = DecisionShare.encode(listOf(rec(Veredicto.NO)), at = 1, version = 99)
        val antes = folder.files.getValue(DecisionShare.FILE).toList()
        b.store.put(listOf(rec(Veredicto.SI, anime = 3, slug = "z")))
        val result = sync(b, 600)
        assertNotNull(result.skipped)
        assertEquals(antes, folder.files.getValue(DecisionShare.FILE).toList())
    }

    @Test
    fun `dos equipos que escriben a la vez convergen en la siguiente sincronizacion`() {
        a.store.put(listOf(rec(Veredicto.NO, slug = "a1", fecha = 100)))
        b.store.put(listOf(rec(Veredicto.NO, slug = "b1", fecha = 110)))
        sync(a, 500)
        // B ve la carpeta como estaba antes de que A escribiera (vacia) y escribe despues, pisando lo de A.
        folder.staleRead = emptyMap()
        sync(b, 600)
        folder.staleRead = null
        assertEquals("tras la carrera solo queda lo de B", listOf("b1"), DecisionShare.decode(folder.files.getValue(DecisionShare.FILE))!!.map { it.slug })
        sync(a, 700)
        sync(b, 800)
        assertEquals(setOf("a1", "b1"), a.store.all().map { it.slug }.toSet())
        assertEquals(setOf("a1", "b1"), b.store.all().map { it.slug }.toSet())
        assertEquals(setOf("a1", "b1"), DecisionShare.decode(folder.files.getValue(DecisionShare.FILE))!!.map { it.slug }.toSet())
    }

    @Test
    fun `un deshecho sigue deshecho tras mas de 90 dias con un equipo atrasado`() {
        val dias91 = 91L * 24 * 3600 * 1000
        a.store.put(listOf(rec(Veredicto.NO, fecha = 100), rec(Veredicto.DESHECHO, fecha = 200)))
        sync(a, 500)
        // B se queda con el «no» viejo, sin sincronizar, hasta pasados 91 días.
        b.store.put(listOf(rec(Veredicto.NO, fecha = 100)))
        sync(b, 500 + dias91)
        assertTrue(effective(b).rejected.isEmpty())
        sync(a, 600 + dias91)
        assertTrue(effective(a).rejected.isEmpty())
    }

    @Test
    fun `una decision de una ficha que el equipo no conoce se guarda sin caducar`() {
        a.store.put(listOf(rec(Veredicto.NO, slug = "ficha-que-aun-no-llega")))
        sync(a, 500)
        val semanas = 6L * 7 * 24 * 3600 * 1000
        sync(b, 900 + semanas)
        assertEquals(setOf(1L), effective(b, "ficha-que-aun-no-llega").rejected)
    }

    @Test
    fun `ningun si ni decision desaparece al sincronizar`() {
        a.store.put(listOf(rec(Veredicto.SI, anime = 5, slug = "s", fecha = 10), rec(Veredicto.NO, anime = 6, slug = "n", fecha = 10)))
        b.store.put(listOf(rec(Veredicto.NO, anime = 8, slug = "m", fecha = 20)))
        sync(a, 100); sync(b, 200); sync(a, 300); sync(b, 400)
        for (d in listOf(a, b)) assertEquals(setOf("s", "n", "m"), d.store.all().map { it.slug }.toSet())
    }

    @Test
    fun `una version anterior no lee ni borra el fichero nuevo ni lo toma por uno suyo`() {
        // Ningun filtro de nombres de la version actual (tramos de fichas, copias de estados) casa con el fichero nuevo, y como fichero de enlaces no vale.
        assertNull(AnilistShare.parse(DecisionShare.FILE))
        assertNull(DeviceSync.deviceOf(DecisionShare.FILE))
        assertFalse(DecisionShare.FILE == AnilistShare.LINKS)
        a.store.put(listOf(rec(Veredicto.NO)))
        sync(a, 500)
        assertNull(AnilistShare.decodeLinks(folder.files.getValue(DecisionShare.FILE)))
    }
}
