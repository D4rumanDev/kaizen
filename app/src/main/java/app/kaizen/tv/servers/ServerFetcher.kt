package app.kaizen.tv.servers

import androidx.activity.ComponentActivity
import app.kaizen.commons.iterator
import app.kaizen.commons.roundedString
import app.kaizen.domain.ConnectionStats
import app.kaizen.domain.ServerQuality
import app.kaizen.domain.healthOrder
import app.kaizen.pojos.av1.Record
import app.kaizen.source.AnimeAv1
import app.kaizen.source.AnimeSource
import app.kaizen.source.AnimeSources
import app.kaizen.videoservers.Server
import app.kaizen.videoservers.WebServer

/** Consulta las fuentes en busca de los servidores de un capítulo y guarda de cuál salió cada uno. */
internal class ServerFetcher(
    private val activity: ComponentActivity,
    private val record: Record,
    private val cancelled: () -> Boolean
) {
    /** Servidores ya encontrados (fuente, servidor, etiqueta de la fuente). */
    private val found = mutableListOf<Triple<AnimeSource, Server, String?>>()
    /** Fuentes que aún no se han consultado. */
    @Volatile private var pendingSources: List<AnimeSource> = emptyList()
    private val seenUrls = mutableSetOf<String>()

    /** Etiquetas mostradas por servidor cuando el mismo alojador viene de varias fuentes (progreso y avisos: llevan la fuente). */
    private val serverLabels = mutableMapOf<Server, String>()

    /** Texto del servidor en la lista, que ya va bajo el encabezado de su fuente: el nombre y, si la fuente lo etiqueta, el idioma. */
    private val listLabels = mutableMapOf<Server, String>()

    /** Fuente que ofreció cada servidor (la lista sale agrupada por ella y las estadísticas de fallos la usan). */
    private val serverSources = mutableMapOf<Server, String>()

    /** Fuente de los servidores cuando no se anota otra (animeav1 los trae todos de su página). */
    var defaultSourceName = ""

    val hasPending: Boolean get() = pendingSources.isNotEmpty()
    val isEmpty: Boolean get() = found.isEmpty()

    fun sourceOf(server: Server): String = serverSources[server] ?: defaultSourceName

    /** El nombre de [server] en el progreso y los avisos. */
    fun label(server: Server): String = serverLabels[server] ?: server.name

    /** El texto de [server] en la lista de «Selecciona servidor». */
    fun listLabel(server: Server): String = listLabels[server] ?: server.name

    /** El encabezado bajo el que sale [server] en la lista. */
    fun group(server: Server): String? = serverSources[server]

    /**
     * Servidores del capítulo en todas las fuentes activas que no son animeav1: la de [source] (la del capítulo) primero, por si el
     * servidor recordado solo lo ofrece otra, y las demás por salud (estadísticas de conexión): una fuente que falla ahora va al final.
     */
    suspend fun fetchFrom(source: AnimeSource, wanted: ((ServerQuality.Pair) -> Boolean)?) {
        val sources = AnimeSources.enabled.filter { it.id != AnimeAv1.ID }.ifEmpty { listOf(source) }
        pendingSources = ConnectionStats.healthOrder(ConnectionStats.Kind.SOURCE, sources, { it.name }, { it.id == source.id })
        fetchPending(wanted)
    }

    /**
     * Consulta las fuentes pendientes de una en una. Con [wanted] (la pareja fuente y servidor que basta) se para en cuanto aparece: el resto se consulta solo si ese intento falla. Una fuente que no responde no impide usar las demás; solo si
     * ninguna da nada se propaga el error.
     */
    suspend fun fetchPending(wanted: ((ServerQuality.Pair) -> Boolean)?) {
        val number = record.number.roundedString()
        var lastError: Exception? = null
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            while (pendingSources.isNotEmpty() && !cancelled()) {
                val src = pendingSources.first()
                pendingSources = pendingSources.drop(1)
                try {
                    src.servers(src.chapterUrl(record.slug, number))
                        .filter { seenUrls.add(it.url) }
                        .forEach { link -> Server.check(activity, link.url)?.takeIf(::hasExtractor)?.let { found += Triple(src, it, link.label) } }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
                if (wanted != null && found.any { wanted(ServerQuality.Pair(it.first.name, it.second.name)) }) break
            }
        }
        if (found.isEmpty()) lastError?.let { throw it }
    }

    /** Lo que se ve en la fase «Servidores»: cuántos y de qué fuentes (y si quedan fuentes sin consultar por haber bastado lo encontrado). */
    fun summary(): String {
        val names = found.map { it.first.name }.distinct().joinToString(" · ")
        return "${found.size} en $names" + if (pendingSources.isNotEmpty()) " · sin esperar al resto" else ""
    }

    /** Pone las etiquetas y devuelve la lista de servidores encontrados. */
    fun applyFound(): MutableList<Server> {
        val nameCount = found.groupingBy { it.second.name }.eachCount()
        serverLabels.clear()
        listLabels.clear()
        serverSources.clear()
        found.forEach { (src, server, tag) ->
            serverSources[server] = src.name
            if (!tag.isNullOrBlank()) listLabels[server] = "${server.name} · $tag"
            when {
                // Las fuentes que etiquetan sus servidores (idioma) lo muestran siempre.
                !tag.isNullOrBlank() -> serverLabels[server] = "${server.name} · $tag"
                (nameCount[server.name] ?: 0) > 1 -> serverLabels[server] = "${server.name} · ${src.name}"
            }
        }
        return found.map { it.second }.toMutableList()
    }

    /**
     * Servidores de una lista de animeav1 (SUB o DUB) sin repetir y solo los que se reproducen en la TV, por nombre. El mismo vídeo de
     * MP4Upload o PDrain puede venir con dos URL; 1Fichier no se reproduce en TV. Los que no se reconocen no se ofrecen (sin extractor).
     */
    fun fromEntries(entries: List<org.json.JSONArray>): List<Server> {
        val into = mutableListOf<Server>()
        for (array in entries) for (entry in array) {
            val name = entry.getString("server")
            val url = entry.getString("url")
            if (name == "1Fichier") continue
            if (name == "MP4Upload" && into.any { it.baseLink.contains(url.substringAfterLast("/")) }) continue
            if (name == "PDrain" && into.any { it.baseLink.substringBeforeLast("?").contains(url.substringBeforeLast("?")) }) continue
            if (into.any { it.baseLink.substringAfterLast("/") == url.substringAfterLast("/") }) continue
            Server.check(activity, url)?.let(into::add)
        }
        return into.filter(::hasExtractor).sortedBy { it.name }
    }

    /** Un servidor sin extractor que lo reproduzca en la TV (los que solo abrían el navegador, 1Fichier, Mega) no se ofrece: se oculta. */
    private fun hasExtractor(server: Server) = server !is WebServer && server.canStream && !server.name.contains("mega", true)
}
