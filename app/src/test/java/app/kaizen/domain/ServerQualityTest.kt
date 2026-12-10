package app.kaizen.domain

import app.kaizen.domain.ServerQuality.Candidate
import app.kaizen.domain.ServerQuality.Pair
import app.kaizen.domain.ServerQuality.Summary
import app.kaizen.domain.ServerQuality.order
import app.kaizen.domain.ServerQuality.pick
import app.kaizen.domain.ServerQuality.summaries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerQualityTest {
    private fun s(server: String, height: Int, stalls: Int = 0, count: Int = 2) = Summary(Pair("F", server), count, height, 5000, stalls)
    private fun c(server: String, explorable: Boolean = true, failing: Boolean = false) = Candidate(server, Pair("F", server), explorable, failing)

    @Test fun mejorResolucionSinCortesGanaAlRecordado() =
        assertEquals("B", pick(listOf(c("A"), c("B")), listOf(s("A", 720), s("B", 1080)), null, "A")!!.item)

    @Test fun aIgualResolucionGanaElRecordado() =
        assertEquals("B", pick(listOf(c("A"), c("B")), listOf(s("A", 1080), s("B", 1080)), null, "B")!!.item)

    @Test fun conCortesBajaDePuesto() =
        assertEquals(listOf("A", "N", "B"), order(listOf(c("B"), c("N"), c("A")), listOf(s("A", 1080), s("B", 1080, stalls = 1)), null, null).map { it.item })

    @Test fun elQueEstaFallandoVaAlFinalAunqueFueraBueno() =
        assertEquals(listOf("N", "A"), order(listOf(c("A", failing = true), c("N")), listOf(s("A", 1080)), null, null).map { it.item })

    @Test fun exploraSiLaMejorNoLlegaA1080() =
        assertEquals("N", pick(listOf(c("A"), c("N")), listOf(s("A", 720)), null, "A")!!.item)

    @Test fun noExploraLoNoExplorable() =
        assertEquals("A", pick(listOf(c("A"), c("W", explorable = false)), listOf(s("A", 720)), null, null)!!.item)

    @Test fun sinDatosComoHoy() {
        assertEquals("B", pick(listOf(c("A"), c("B")), emptyList(), null, "B")!!.item)
        assertNull(pick(listOf(c("A"), c("B")), emptyList(), null, null))
    }

    @Test fun elRecordadoConCortesOFallandoNoSeUsaSolo() {
        assertNull(pick(listOf(c("A"), c("B")), listOf(s("B", 1080, stalls = 2)), null, "B"))
        assertNull(pick(listOf(c("A"), c("B", failing = true)), emptyList(), null, "B"))
    }

    @Test fun elPreferidoDeAjustesManda() =
        assertEquals("A", pick(listOf(c("A"), c("B")), listOf(s("B", 1080)), "A", null)!!.item)

    @Test fun elResumenPromediaYOrdenaDeMejorAPeor() {
        val rows = listOf(
            QualityStats.Row(99, "F", "A", 1, 720, 4000, 0),
            QualityStats.Row(100, "F", "A", 1, 720, 6000, 0),
            QualityStats.Row(100, "F", "B", 2, 2160, 12000, 0),
            QualityStats.Row(100, "F", "C", 1, 2160, 9000, 1),
        )
        assertEquals(listOf("B", "A", "C"), summaries(rows, today = 100).map { it.pair.server })
        assertEquals(Summary(Pair("F", "A"), 2, 720, 5000, 0), summaries(rows, today = 100)[1])
    }

    @Test fun soloCuentanLos14Dias() =
        assertTrue(summaries(listOf(QualityStats.Row(80, "F", "A", 1, 1080, 5000, 0)), today = 100).isEmpty())
}
