package app.kaizen.domain

import androidx.core.content.edit
import app.kaizen.App
import java.util.TimeZone

/**
 * Los intentos de conexión de cada día, **separados** en fuentes (las webs de capítulos y fichas) y servidores (los alojadores del vídeo): cuántos funcionaron
 * y cuántos fallaron cada día. De ahí salen los porcentajes de fallos (sobre el total de intentos, no solo los fallidos), los días de la semana en que más se falla
 * y qué fuentes o servidores fallan más. Un fichero de preferencias propio: clave «tipo|día|nombre», valor «aciertos;fallos». Se guardan [keepDays] días.
 */
object ConnectionStats {
    /** [SOURCE]: las webs de capítulos y fichas. [SERVER]: los alojadores del vídeo. [LINK]: los enlaces que ofrece cada fuente (lo que falla al abrir sus servidores, sea de quien sea la culpa). */
    enum class Kind(val code: String) { SOURCE("S"), SERVER("V"), LINK("L") }

    /** Los intentos de [name] ([kind]) en el día [day] (días desde 1970, en la zona del usuario). */
    data class Row(val kind: Kind, val day: Long, val name: String, val ok: Int, val fail: Int) {
        val total: Int get() = ok + fail
    }

    /** Una línea agregada (una fuente, un servidor, un día de la semana…): sus fallos sobre el total de intentos. */
    data class Total(val name: String, val fail: Int, val total: Int, val worstWeekday: Int? = null) {
        /** Fracción de intentos que fallaron (0 a 1): lo que permite comparar una fuente con otra aunque se usen distinto. */
        val failRate: Float get() = if (total > 0) fail / total.toFloat() else 0f

        /**
         * Límite inferior (Wilson, ~80 %) del porcentaje de fallos: el que se puede afirmar con los intentos que hay. Es lo que ordena:
         * 3 fallos de 3 (100 %) no pasan por delante de 90 de 100 (90 %), porque con tres intentos puede ser casualidad.
         */
        val likelyFailRate: Float get() {
            if (total == 0) return 0f
            val n = total.toDouble()
            val p = fail / n
            val z2 = WILSON_Z * WILSON_Z
            val centre = p + z2 / (2 * n)
            val margin = WILSON_Z * Math.sqrt(p * (1 - p) / n + z2 / (4 * n * n))
            return ((centre - margin) / (1 + z2 / n)).toFloat().coerceIn(0f, 1f)
        }
    }

    /** Cuántos fallos de [kind] hubo de [name] un [day] por esa [cause]. */
    data class ErrorRow(val kind: Kind, val day: Long, val cause: Cause, val name: String, val count: Int)

    /** Intentos y fallos de un día. */
    data class Day(val day: Long, val total: Int, val fail: Int)

    /** Dónde se guardan los datos (las pruebas lo cambian por uno en memoria). */
    interface Storage {
        fun all(): Map<String, String>
        fun put(key: String, value: String)
        fun remove(keys: Collection<String>)
    }

    private object PrefsStorage : Storage {
        private val prefs by lazy {
            app.kaizen.commons.KaizenStore.prefs("kaizen_connection_stats").also { current ->
                // Los contadores antiguos (sin día, con la fuente y el servidor mezclados y con el fallo de la comprobación contado dos veces) no valen para esto.
                if (!current.getBoolean(MIGRATED, false)) {
                    runCatching { App.context.deleteSharedPreferences(LEGACY_FILE) }
                    current.edit { putBoolean(MIGRATED, true) }
                }
            }
        }

        override fun all(): Map<String, String> = prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()
        override fun put(key: String, value: String) = prefs.edit { putString(key, value) }
        override fun remove(keys: Collection<String>) = prefs.edit { keys.forEach { remove(it) } }
    }

    @Volatile internal var storage: Storage = PrefsStorage

    // Lo guardado, en memoria: se lee una sola vez (y se vuelve a leer si cambia [storage], en las pruebas) en lugar de copiar todo el fichero en cada intento.
    private var cache: MutableMap<String, String>? = null
    private var cacheOf: Storage? = null

    private fun data(): MutableMap<String, String> {
        val current = storage
        val loaded = cache
        if (loaded != null && cacheOf === current) return loaded
        return current.all().toMutableMap().also { cache = it; cacheOf = current }
    }
    @Volatile internal var clock: () -> Long = System::currentTimeMillis
    @Volatile internal var zone: () -> TimeZone = { TimeZone.getDefault() }

    /**
     * Anota un intento de [name] ([kind]); si falló, [cause] dice por qué (se cuenta aparte, por día y nombre). Nunca lanza: las estadísticas
     * no pueden romper una conexión.
     */
    fun record(kind: Kind, name: String, ok: Boolean, cause: Cause? = null) {
        if (name.isBlank()) return
        // Sin red no es que la fuente o el servidor fallen: no se les carga el fallo (ensuciaría su porcentaje).
        // Sin red, sin salida o en modo sin conexión no es culpa de la fuente ni del servidor: no cuenta.
        if (!ok && (cause == Cause.NO_NETWORK || cause == Cause.NO_INTERNET || cause == Cause.OFFLINE)) return
        // Un bloqueo del operador (LaLiga) o del DNS de la red no es de la fuente ni del servidor: se anota la incidencia (para saber cuántas) pero no suma a su porcentaje de
        // fallos, que ordena los servidores y las fuentes (si no, un partido o un filtro los hundiría).
        val outside = !ok && cause in OUTSIDE_CAUSES
        runCatching {
            synchronized(this) {
                val today = dayOf(clock())
                if (!outside) write("${kind.code}$SEP$today$SEP$name", today) { saved ->
                    val (good, bad) = parse(saved)
                    if (ok) "${good + 1};$bad" else "$good;${bad + 1}"
                }
                if (!ok && cause != null) write("$ERROR$SEP$today$SEP${kind.code}$SEP${cause.code}$SEP$name", today) { saved -> ((saved?.toIntOrNull() ?: 0) + 1).toString() }
            }
        }
    }

    /** Guarda en [key] lo que dé [update] a partir de lo que había (null si nada), en disco y en memoria; la primera vez del día quita los días viejos. Con el cerrojo tomado. */
    internal fun write(key: String, today: Long, update: (String?) -> String) {
        val saved = data()[key]
        if (saved == null) prune(today)
        val updated = update(saved)
        storage.put(key, updated)
        data()[key] = updated
    }

    /**
     * Anota lo que tardó un intento que funcionó ([millis]): las veces y la suma de un día y nombre, y el más lento. Las claves «T|día|tipo|nombre» no las lee [rows] (su primer
     * campo no es un tipo) y se borran y caducan con el resto. Nunca lanza.
     */
    fun recordTime(kind: Kind, name: String, millis: Long) {
        if (name.isBlank() || millis < 0) return
        runCatching {
            synchronized(this) {
                val today = dayOf(clock())
                write("$TIME$SEP$today$SEP${kind.code}$SEP$name", today) { saved -> Timing.parse(saved).plus(millis).text() }
            }
        }
    }

    /** Lo que se guarda de los tiempos de un día y nombre: «veces;suma;máximo», en milisegundos. */
    private class Timing(val count: Int, val totalMs: Long, val maxMs: Long) {
        fun plus(millis: Long) = Timing(count + 1, totalMs + millis, maxOf(maxMs, millis))
        fun text() = "$count;$totalMs;$maxMs"

        companion object {
            /** Lo guardado; sin nada (o ilegible) empieza de cero. */
            fun parse(value: String?): Timing {
                val parts = value?.split(";")
                return Timing(parts?.getOrNull(0)?.toIntOrNull() ?: 0, parts?.getOrNull(1)?.toLongOrNull() ?: 0L, parts?.getOrNull(2)?.toLongOrNull() ?: 0L)
            }
        }
    }

    /** Los tiempos de respuesta de un día y nombre: [count] intentos que sumaron [totalMs] y el más lento tardó [maxMs]. */
    data class TimeRow(val kind: Kind, val day: Long, val name: String, val count: Int, val totalMs: Long, val maxMs: Long)

    /** Los tiempos guardados, sin los días de hace más de [keepDays]. */
    fun timeRows(): List<TimeRow> = scan(TIME, 4) { parts, day, value ->
        val kind = kindOf(parts[2]) ?: return@scan null
        val timing = Timing.parse(value).takeIf { it.count > 0 } ?: return@scan null
        TimeRow(kind, day, parts[3], timing.count, timing.totalMs, timing.maxMs)
    }

    /** El tiempo de respuesta de un nombre: la media y el más lento. */
    data class Speed(val name: String, val count: Int, val averageMs: Long, val maxMs: Long)

    /** Todo lo guardado, sin los días de hace más de [keepDays]. */
    fun rows(): List<Row> = scan(null, 3) { parts, day, value ->
        val kind = kindOf(parts[0]) ?: return@scan null
        val (good, bad) = parse(value)
        Row(kind, day, parts[2], good, bad)
    }

    /** Los fallos con su causa, sin los días de hace más de [keepDays]. */
    fun errorRows(): List<ErrorRow> = scan(ERROR, 5) { parts, day, value ->
        val kind = kindOf(parts[2]) ?: return@scan null
        val cause = Cause.entries.firstOrNull { it.code == parts[3] } ?: return@scan null
        ErrorRow(kind, day, cause, parts[4], value.toIntOrNull() ?: return@scan null)
    }

    /**
     * Lo guardado cuya clave tiene [size] campos separados por «|» (el primero es [tag], o el tipo si [tag] es null; el segundo, el día), sin los días de hace más de [keepDays],
     * convertido por [build] (null para descartar la fila). Las claves de otra forma se ignoran.
     */
    internal fun <R : Any> scan(tag: String?, size: Int, build: (parts: List<String>, day: Long, value: String) -> R?): List<R> {
        val today = dayOf(clock())
        val snapshot = synchronized(this) { data().toMap() }
        return snapshot.mapNotNull { (key, value) ->
            val parts = key.split(SEP, limit = size).takeIf { it.size == size && (tag == null || it[0] == tag) } ?: return@mapNotNull null
            val day = parts[1].toLongOrNull()?.takeIf { it > today - keepDays } ?: return@mapNotNull null
            build(parts, day, value)
        }
    }

    private fun kindOf(code: String): Kind? = Kind.entries.firstOrNull { it.code == code }

    fun reset() = synchronized(this) {
        val keys = data().keys.filter { it.contains(SEP) }
        storage.remove(keys)
        data().keys.removeAll(keys.toSet())
    }

    /** Quita los días que ya no se guardan (se llama con el cerrojo tomado). */
    private fun prune(today: Long) {
        val old = data().keys.filter { key -> key.split(SEP, limit = 3).getOrNull(1)?.toLongOrNull()?.let { it <= today - keepDays } == true }
        if (old.isNotEmpty()) {
            storage.remove(old)
            data().keys.removeAll(old.toSet())
        }
    }

    private fun parse(value: String?): Pair<Int, Int> {
        val parts = value?.split(";") ?: return 0 to 0
        return (parts.getOrNull(0)?.toIntOrNull() ?: 0) to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
    }

    /** El día natural (días desde 1970) de [time] en la zona del usuario. */
    fun dayOf(time: Long): Long = Math.floorDiv(time + zone().getOffset(time), MS_PER_DAY)

    /** Día de la semana de [day]: 0 = lunes … 6 = domingo (el 1 de enero de 1970 fue jueves). */
    fun weekdayOf(day: Long): Int = Math.floorMod(day + 3, 7L).toInt()

    val WEEKDAYS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")

    private const val SEP = "|"
    private const val ERROR = "E"
    private const val TIME = "T"
    private const val MIGRATED = "_migrated"
    private const val LEGACY_FILE = "kaizen_server_stats"
    private const val MS_PER_DAY = 86_400_000L
    private const val WILSON_Z = 1.28

    /** Días que se guardan (ajuste «Días de estadísticas»; ver [app.kaizen.commons.Tuning]). */
    @Volatile var keepDays = 90

    /** Intentos mínimos para que el porcentaje de fallos cuente. */
    const val MIN_SAMPLE = 3

    /** Intentos mínimos en un día de la semana para decir que es el peor de una fuente o un servidor. */
    const val MIN_WEEKDAY_SAMPLE = 3
}
