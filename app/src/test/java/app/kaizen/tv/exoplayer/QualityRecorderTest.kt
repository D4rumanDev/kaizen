package app.kaizen.tv.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QualityRecorderTest {
    private val watched = PlaybackSession(startupMs = 900)

    @Test fun soloCuentaConImagenYUnMinutoReproduciendo() {
        assertNull(stalledIfCounts(PlaybackSession(), playedMs = 120_000, now = 0))
        assertNull(stalledIfCounts(watched, playedMs = 59_999, now = 0))
        assertEquals(false, stalledIfCounts(watched, playedMs = 60_000, now = 0))
    }

    @Test fun conCortesSonDosRecargasODiezSegundosEsperando() {
        assertEquals(false, stalledIfCounts(watched.copy(rebuffers = 1, rebufferMs = 9_999), 60_000, now = 0))
        assertEquals(true, stalledIfCounts(watched.copy(rebuffers = 2), 60_000, now = 0))
        assertEquals(true, stalledIfCounts(watched.copy(rebuffers = 1, rebufferMs = 10_000), 60_000, now = 0))
        // Salir en plena recarga cuenta la espera en curso.
        assertEquals(true, stalledIfCounts(watched.copy(phase = PlaybackPhase.REBUFFER, phaseSince = 1_000, rebuffers = 1), 60_000, now = 11_000))
    }

    @Test fun elTiempoEnPausaNoCuentaYTomarloLoReinicia() {
        val time = PlayTime()
        time.changed(playing = true, at = 1_000)
        time.changed(playing = false, at = 31_000)
        time.changed(playing = true, at = 600_000)
        assertEquals(50_000, time.take(at = 620_000))
        assertEquals(0, time.take(at = 700_000))
    }
}
