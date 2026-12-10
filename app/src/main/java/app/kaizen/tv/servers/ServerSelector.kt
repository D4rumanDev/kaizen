package app.kaizen.tv.servers

import app.kaizen.commons.KaizenSettings
import app.kaizen.domain.ConnectionStats
import app.kaizen.domain.QualityStats
import app.kaizen.domain.ServerQuality
import app.kaizen.domain.isFailing
import app.kaizen.domain.healthOrder
import app.kaizen.tv.ServerMemory
import app.kaizen.videoservers.Server
import app.kaizen.videoservers.WebServer

private val LINES = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)

/** La opción con más líneas entre las calidades de un servidor; null si ninguna las dice («HD», «Default»): se pregunta. */
internal fun bestOption(names: List<String?>): Int? =
    names.indices.mapNotNull { index -> names[index]?.let(LINES::find)?.let { index to it.groupValues[1].toInt() } }.maxByOrNull { it.second }?.first

/** Elige servidor para [anime] con lo medido de cada fuente y servidor (ver [ServerQuality]). [sourceOf] dice qué fuente ofreció cada uno. */
internal class ServerSelector(private val anime: String, private val sourceOf: (Server) -> String) {
    /** Las estadísticas leídas una sola vez para toda una decisión. */
    private class Snapshot {
        val rows = ConnectionStats.rows()
        val today = ConnectionStats.dayOf(System.currentTimeMillis())
        val summaries = ServerQuality.summaries(QualityStats.rows(), today)
        val failing: (String) -> Boolean = { ConnectionStats.isFailing(rows, ConnectionStats.Kind.SERVER, it, today) }
    }

    private fun candidates(servers: List<Server>, stats: Snapshot): List<ServerQuality.Candidate<Server>> {
        // Sin el reproductor propio no se mide nada: explorar elegiría siempre el mismo sin datos.
        val measurable = KaizenSettings.useInternalPlayer
        return ConnectionStats.healthOrder(stats.rows, ConnectionStats.Kind.SERVER, stats.today, servers, { it.name }).map {
            ServerQuality.Candidate(
                it, ServerQuality.Pair(sourceOf(it), it.name),
                explorable = measurable && it !is WebServer && !it.name.contains("mega", true), failing = stats.failing(it.name)
            )
        }
    }

    /**
     * Ordena [servers] como salen en la lista (el preferido, los que mejor se ven y los que fallan ahora al final) y devuelve el que se
     * usaría sin preguntar; null = enseñar la lista.
     */
    fun arrange(servers: MutableList<Server>): Server? {
        val stats = Snapshot()
        val candidates = candidates(servers.toList(), stats)
        val preferred = KaizenSettings.preferredServer
        val remembered = ServerMemory.preferredName(anime, stats.failing)
        val ordered = ServerQuality.order(candidates, stats.summaries, preferred, remembered)
        servers.clear()
        ordered.forEach { servers.add(it.item) }
        return ServerQuality.pick(candidates, stats.summaries, preferred, remembered)?.item
    }

    /** La pareja fuente y servidor con la que basta para no consultar las demás fuentes; null = consultarlas todas. */
    fun wanted(): ((ServerQuality.Pair) -> Boolean)? {
        KaizenSettings.preferredServer?.let { preferred -> return { it.server == preferred } }
        val stats = Snapshot()
        val best = stats.summaries.firstOrNull { it.good && !stats.failing(it.pair.server) }
        if (best != null) {
            // Si lo mejor conocido no llega a Full HD, hay que ver qué más hay.
            return if (best.height >= ServerQuality.FULL_HD) { pair -> pair == best.pair } else null
        }
        return ServerMemory.preferredName(anime, stats.failing)?.let { remembered -> { pair -> pair.server == remembered } }
    }
}
