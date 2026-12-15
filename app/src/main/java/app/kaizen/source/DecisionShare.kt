package app.kaizen.source

import androidx.annotation.Keep
import app.kaizen.commons.sync.RemoteStore
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Las decisiones del usuario sobre las dudas de AniList viajan entre equipos por la carpeta compartida, en su propio fichero ([FILE]): un nombre que ninguna versión anterior de la
 * app lee, reescribe ni borra, y con su propia versión de formato. El de enlaces ([AnilistShare.LINKS]) no cambia.
 */
internal object DecisionShare {
    const val FILE = "kaizen-anilist-decisiones.json.gz"
    const val VERSION = 1

    /** Qué se hizo: decisiones nuevas aquí, decisiones subidas y, si no se tocó nada por no poder leer el fichero, el motivo ([skipped]). */
    class Result(val received: Int, val sent: Int, val skipped: String? = null) {
        override fun toString() = "Decisiones de AniList compartidas: $received recibidas, $sent subidas" + (skipped?.let { " (omitido: $it)" } ?: "")
    }

    /** El fichero en la carpeta compartida: solo lo que viaja (la hora de vista es de cada equipo y no se escribe). */
    @Keep
    private class Wire(
        @SerializedName("version") val version: Int,
        @SerializedName("createdAt") val createdAt: Long,
        @SerializedName("decisions") val decisions: List<Item>?
    )

    @Keep
    private class Item(
        @SerializedName("fuente") val fuente: String?,
        @SerializedName("slug") val slug: String?,
        @SerializedName("anilistId") val anilistId: Long,
        @SerializedName("veredicto") val veredicto: String?,
        @SerializedName("fecha") val fecha: Long,
        @SerializedName("fiable") val fiable: Boolean
    )

    fun encode(records: List<DecisionRecord>, at: Long, version: Int = VERSION): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).bufferedWriter(Charsets.UTF_8).use { Gson().toJson(Wire(version, at, records.map { Item(it.fuente, it.slug, it.anilistId, it.veredicto.name, it.fecha, it.fiable) }), it) }
        return out.toByteArray()
    }

    /**
     * Las decisiones del fichero, o null si no se puede leer, su versión no es la que entiende esta app o alguna fila viene dañada (un fichero así no se usa ni se reescribe).
     * La hora de vista no viaja: sale a 0 y la fija quien guarda.
     */
    fun decode(bytes: ByteArray): List<DecisionRecord>? {
        val wire = runCatching { GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(Charsets.UTF_8).use { Gson().fromJson(it, Wire::class.java) } }.getOrNull() ?: return null
        if (wire.version != VERSION) return null
        return wire.decisions?.map { item ->
            val verdict = runCatching { Veredicto.valueOf(item.veredicto.orEmpty()) }.getOrNull()
            if (item.fuente.isNullOrBlank() || item.slug.isNullOrBlank() || verdict == null || item.fecha < 0) return null
            DecisionRecord(item.fuente, item.slug, item.anilistId, verdict, item.fecha, item.fiable && item.fecha > 0, 0)
        }
    }

    private fun key(r: DecisionRecord) = listOf(r.fuente, r.slug, r.anilistId, r.veredicto)

    /**
     * Une lo de la carpeta con lo de este equipo y sube lo que le falta a la carpeta. Una excepción de lectura o escritura sale hacia quien llama (no se escribe nada); un fichero ilegible o de
     * otra versión se deja como está y se anota en [Result.skipped]. Escribe la carpeta solo si lo local trae algo que el fichero no tiene, así que repetirlo sin cambios no escribe nada.
     * Si otro equipo escribió a la vez y se perdió algo, lo que falta se vuelve a subir en la siguiente sincronización.
     */
    suspend fun run(store: RemoteStore, local: DecisionStore, now: Long): Result {
        var remote = emptyList<DecisionRecord>()
        if (store.list().any { it.substringAfterLast('/') == FILE }) {
            val bytes = store.read(FILE) ?: return Result(0, 0, "el fichero figura en la carpeta pero no se pudo leer")
            remote = decode(bytes) ?: return Result(0, 0, "fichero ilegible o de otra versión")
        }
        val before = local.all().associateBy(::key)
        local.put(remote.map { it.copy(vista = now) })
        val received = remote.count { r -> before[key(r)]?.let { r.fecha > it.fecha } ?: true }
        val have = remote.associateBy(::key)
        val mine = local.all()
        val missing = mine.count { m -> have[key(m)].let { it == null || m.fecha > it.fecha || (m.fecha == it.fecha && m.fiable && !it.fiable) } }
        if (missing > 0) store.write(FILE, encode(mine, now))
        return Result(received, missing)
    }
}
