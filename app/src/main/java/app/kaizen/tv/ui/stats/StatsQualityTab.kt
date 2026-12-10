package app.kaizen.tv.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kaizen.domain.ConnectionStats
import app.kaizen.domain.QualityStats
import app.kaizen.domain.ServerQuality
import app.kaizen.tv.ui.*
import app.kaizen.tv.ui.theme.*

/** De mejor a peor: por pareja, por fuente (juntando sus servidores) y por servidor (juntando sus fuentes). */
private class QualityReport(rows: List<QualityStats.Row>, private val today: Long) {
    private fun summaries(rows: List<QualityStats.Row>) = ServerQuality.summaries(rows, today, days = ConnectionStats.keepDays)

    val pairs = summaries(rows).map { "${it.pair.source} · ${it.pair.server}" to it }
    val sources = summaries(rows.map { it.copy(server = "") }).map { it.pair.source to it }
    val servers = summaries(rows.map { it.copy(source = "") }).map { it.pair.server to it }
}

/** «Calidad»: cómo se ha visto cada fuente y servidor. */
@Composable
internal fun QualityTab() {
    val report = rememberLoadable { QualityReport(QualityStats.rows(), ConnectionStats.dayOf(System.currentTimeMillis())) }
    val data = when (report) {
        Loadable.Loading -> return StatsLoading()
        is Loadable.Failed -> return StatsFailed(report.error)
        is Loadable.Ready -> report.value
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ContentPaddingHorizontal, end = ContentPaddingHorizontal, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Block("Cómo se cuenta") {
                Note("Al cerrar un capítulo visto al menos un minuto se anotan la resolución, la velocidad y si hubo cortes. Se guardan ${ConnectionStats.keepDays} días; " +
                    "para elegir servidor solo se miran los últimos ${ServerQuality.CHOICE_DAYS}. Cada lista enseña como mucho $RANKED_SHOWN.")
            }
        }
        if (data.pairs.isEmpty()) {
            item { Block("De mejor a peor") { Note("Aún no hay datos: se anotan al ver al menos un minuto de un capítulo.") } }
        } else {
            item { Ranking("De mejor a peor", data.pairs) }
            item { Ranking("Por fuente", data.sources) }
            item { Ranking("Por servidor", data.servers) }
        }
    }
}

@Composable
private fun Ranking(title: String, lines: List<Pair<String, ServerQuality.Summary>>) {
    Block(title) {
        lines.take(RANKED_SHOWN).forEach { (label, summary) ->
            Bar(
                label, summary.height / ServerQuality.FULL_HD.toFloat(),
                "${summary.height}p · ${"%.1f".format(summary.kbps / 1000.0)} Mbps · cortes ${summary.stalls} de ${summary.count}",
                if (summary.good) Accent else FailureRed, valueWidth = 260.dp, labelWidth = 220.dp
            )
        }
    }
}
