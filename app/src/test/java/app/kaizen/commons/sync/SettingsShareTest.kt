package app.kaizen.commons.sync

import app.kaizen.commons.SettingsBackup
import app.kaizen.commons.SettingsBackup.Layout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Qué ajustes de otro equipo se aplican aquí y cuándo se considera que cambió el contenido de este. */
class SettingsShareTest {
    private fun data(at: Long, vararg settings: Pair<String, String>, menu: String = "") =
        SettingsBackup.Data("kaizen-ajustes", 1, at, settings.toMap(), Layout(menuOrder = menu))

    private fun remote(device: String, at: Long, vararg settings: Pair<String, String>) = SettingsShare.Remote(device, data(at, *settings))

    @Test fun `el contenido se compara sin la hora y sin importar el orden`() {
        assertEquals(SettingsShare.digest(data(1, "a" to "1", "b" to "2")), SettingsShare.digest(data(99, "b" to "2", "a" to "1")))
        assertNotEquals(SettingsShare.digest(data(1, "a" to "1")), SettingsShare.digest(data(1, "a" to "2")))
        assertNotEquals(SettingsShare.digest(data(1, "a" to "1", menu = "1,2")), SettingsShare.digest(data(1, "a" to "1", menu = "2,1")))
    }

    @Test fun `gana la copia mas reciente y solo si es posterior al ultimo cambio de aqui`() {
        val current = SettingsShare.digest(data(0, "aniskip" to "true"))
        val old = remote("aaaaaaaa", 100, "aniskip" to "false")
        val new = remote("bbbbbbbb", 300, "aniskip" to "false")
        assertSame(new, SettingsShare.pick(listOf(old, new), changedAt = 200, currentDigest = current, now = 1_000))
        assertNull(SettingsShare.pick(listOf(old, new), changedAt = 300, currentDigest = current, now = 1_000))
        assertNull(SettingsShare.pick(emptyList(), changedAt = 0, currentDigest = current, now = 1_000))
    }

    @Test fun `una copia con la hora adelantada no se tiene en cuenta`() {
        val current = SettingsShare.digest(data(0, "aniskip" to "true"))
        val future = remote("cccccccc", Long.MAX_VALUE, "aniskip" to "false")
        val ok = remote("dddddddd", 1_000 + SettingsShare.CLOCK_TOLERANCE.inWholeMilliseconds, "aniskip" to "false")
        assertNull(SettingsShare.pick(listOf(future), changedAt = 0, currentDigest = current, now = 1_000))
        assertSame(ok, SettingsShare.pick(listOf(future, ok), changedAt = 0, currentDigest = current, now = 1_000))
    }

    @Test fun `una copia con el mismo contenido que el de aqui no se aplica`() {
        val current = SettingsShare.digest(data(0, "aniskip" to "true"))
        assertNull(SettingsShare.pick(listOf(remote("aaaaaaaa", 500, "aniskip" to "true")), changedAt = 0, currentDigest = current, now = 1_000))
    }

    @Test fun `la hora del cambio de aqui sale de comparar con la ultima sincronizacion`() {
        assertEquals(0L, SettingsShare.localChangedAt("x", storedDigest = null, storedChangedAt = 77, now = 1000))
        assertEquals(1000L, SettingsShare.localChangedAt("nuevo", storedDigest = "viejo", storedChangedAt = 77, now = 1000))
        assertEquals(77L, SettingsShare.localChangedAt("igual", storedDigest = "igual", storedChangedAt = 77, now = 1000))
    }

    @Test fun `una copia ya aplicada no vuelve a ganar aunque su reloj vaya adelantado`() {
        val current = SettingsShare.digest(data(0, "aniskip" to "false"))
        val applied = remote("aaaaaaaa", 1_000 + 120_000L, "aniskip" to "false") // 2 min adelantada, ya aplicada
        // El usuario cambia algo ahora (contenido distinto del de la copia) y su cambio es anterior a la hora de la copia.
        val edited = SettingsShare.digest(data(0, "aniskip" to "true"))
        val floor = SettingsShare.floor(changedAt = 1_000L, seenAt = applied.data.createdAt)
        assertNull(SettingsShare.pick(listOf(applied), floor, edited, now = 1_000))
        assertSame(applied, SettingsShare.pick(listOf(applied), changedAt = 1_000L, currentDigest = edited, now = 1_000))
        assertNull(SettingsShare.pick(listOf(applied), floor, current, now = 1_000))
    }

    @Test fun `un equipo nuevo adopta lo que haya y uno con cambios propios no lo pierde`() {
        val fresh = SettingsShare.digest(data(0, "aniskip" to "true"))
        val other = remote("aaaaaaaa", 400, "aniskip" to "false")
        val freshChangedAt = SettingsShare.localChangedAt(fresh, null, 0, now = 900)
        assertSame(other, SettingsShare.pick(listOf(other), freshChangedAt, fresh, now = 1_000))
        val editedChangedAt = SettingsShare.localChangedAt("editado", "antes", 0, now = 900)
        assertNull(SettingsShare.pick(listOf(other), editedChangedAt, "editado", now = 1_000))
    }
}
