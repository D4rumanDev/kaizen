package app.kaizen.domain

/**
 * La calidad que dio cada pareja fuente + servidor al reproducir, por día. Va en el almacén de [ConnectionStats] (clave «Q|día|fuente|servidor»,
 * valor «veces;suma de altos;suma de kbps;con cortes»), así que caduca y se borra con el resto.
 */
object QualityStats {
    private const val TAG = "Q"

    data class Row(val day: Long, val source: String, val server: String, val count: Int, val sumHeight: Long, val sumKbps: Long, val stalls: Int)

    /** Anota una reproducción. Sin resolución conocida ([height] 0) o sin nombres no se guarda. Nunca lanza: no puede romper el cierre del reproductor. */
    fun record(source: String, server: String, height: Int, kbps: Long, stalled: Boolean) {
        if (source.isBlank() || server.isBlank() || height <= 0) return
        runCatching {
            synchronized(ConnectionStats) {
                val today = ConnectionStats.dayOf(ConnectionStats.clock())
                ConnectionStats.write("$TAG|$today|$source|$server", today) { saved ->
                    val old = parse(saved)
                    "${old[0] + 1};${old[1] + height};${old[2] + kbps.coerceAtLeast(0)};${old[3] + if (stalled) 1 else 0}"
                }
            }
        }
    }

    /** Todo lo guardado, sin los días de hace más de [ConnectionStats.keepDays]. */
    fun rows(): List<Row> = ConnectionStats.scan(TAG, 4) { parts, day, value ->
        val saved = parse(value).takeIf { it[0] > 0 } ?: return@scan null
        Row(day, parts[2], parts[3], saved[0].toInt(), saved[1], saved[2], saved[3].toInt())
    }

    private fun parse(value: String?): List<Long> {
        val parts = value?.split(";").orEmpty()
        return List(4) { parts.getOrNull(it)?.toLongOrNull() ?: 0L }
    }
}
