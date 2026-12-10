package app.kaizen.domain

import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QualityStatsTest {
    private class MemoryStorage : ConnectionStats.Storage {
        val data = linkedMapOf<String, String>()
        override fun all(): Map<String, String> = data.toMap()
        override fun put(key: String, value: String) { data[key] = value }
        override fun remove(keys: Collection<String>) { keys.forEach { data.remove(it) } }
    }

    private val original = ConnectionStats.storage
    private val memory = MemoryStorage()

    @Before
    fun setUp() {
        ConnectionStats.storage = memory
        ConnectionStats.zone = { TimeZone.getTimeZone("UTC") }
        ConnectionStats.clock = { 100 * 86_400_000L }
    }

    @After
    fun tearDown() {
        ConnectionStats.storage = original
        ConnectionStats.clock = System::currentTimeMillis
        ConnectionStats.zone = { TimeZone.getDefault() }
    }

    @Test fun dosReproduccionesDelMismoParSeSuman() {
        QualityStats.record("F", "A", 1080, 8000, stalled = false)
        QualityStats.record("F", "A", 720, 4000, stalled = true)
        assertEquals(listOf(QualityStats.Row(100, "F", "A", 2, 1800, 12000, 1)), QualityStats.rows())
    }

    @Test fun sinResolucionOSinNombreNoSeGuarda() {
        QualityStats.record("F", "A", 0, 8000, stalled = false)
        QualityStats.record("", "A", 1080, 8000, stalled = false)
        QualityStats.record("F", "", 1080, 8000, stalled = false)
        assertTrue(QualityStats.rows().isEmpty())
    }

    @Test fun noSeMezclaConLosIntentosYSeBorraConEllos() {
        QualityStats.record("F", "A", 1080, 8000, stalled = false)
        assertTrue(ConnectionStats.rows().isEmpty())
        ConnectionStats.reset()
        assertTrue(QualityStats.rows().isEmpty())
    }
}
