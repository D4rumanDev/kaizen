package app.kaizen.source

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds

/**
 * Una decisión del usuario sobre fichas (no sobre ids de serie, que son de cada equipo): unir dos fichas, separarlas o elegir portada.
 * `a` y `b` son ids de ficha ([FichaId]); en UNIR y SEPARAR el par va normalizado (`a < b`); en PORTADA `b` es null y `value` la URL https.
 * Quitar una decisión no la borra: la deja como [State.CLEARED] (lápida) con su marca, para que un fichero antiguo no la devuelva.
 */
data class Decision(val kind: Kind, val a: Long, val b: Long?, val value: String?, val at: Long, val by: String, val state: State) {
    enum class Kind(val code: String) { SEPARAR("s"), UNIR("u"), PORTADA("p") } // el orden es el de prioridad al listar

    enum class State(val code: Int) { CLEARED(0), SET(1) }

    internal data class Key(val kind: Kind, val a: Long, val b: Long)

    internal val key: Key get() = Key(kind, a, b ?: 0L)

    internal fun normalized(): Decision = if (kind != Kind.PORTADA && b != null && b < a) copy(a = b, b = a) else this
}

/**
 * El conjunto de decisiones (vigentes y lápidas). La fusión es conmutativa, asociativa e idempotente: por clave `(tipo, a, b)` gana la
 * marca más alta; con la misma marca, la vigente a la lápida, y después el equipo y el valor, para que el resultado nunca dependa del orden.
 */
class RuleSet private constructor(private val byKey: Map<Decision.Key, Decision>) {
    fun with(decision: Decision): RuleSet = withAll(listOf(decision))

    /**
     * Estas decisiones fundidas con las de ahora, copiando el conjunto una sola vez (en un bucle, `with` de una en una sería cuadrático). Una unión o una
     * separación de una ficha consigo misma no es una decisión y se ignora: escrita, inutilizaría el fichero (la lectura la rechaza).
     */
    fun withAll(decisions: Iterable<Decision>): RuleSet {
        val out = HashMap(byKey)
        for (raw in decisions) {
            val d = raw.normalized()
            if (d.kind != Decision.Kind.PORTADA && d.a == d.b) continue
            offer(out, d)
        }
        return RuleSet(out)
    }

    fun merge(other: RuleSet): RuleSet {
        if (other.byKey.isEmpty()) return this
        val out = HashMap(byKey)
        for (incoming in other.byKey.values) offer(out, incoming)
        return RuleSet(out)
    }

    /** Las decisiones vigentes, en orden fijo: marca, tipo (separar antes que unir), y fichas. */
    fun active(): List<Decision> = all().filter { it.state == Decision.State.SET }

    /** Las parejas de fichas (`a < b`) con una decisión vigente de [kind] (unir o separar), en el orden de [active]. */
    fun pairs(kind: Decision.Kind): List<Pair<Long, Long>> = active().mapNotNull { d -> d.b?.takeIf { d.kind == kind }?.let { d.a to it } }

    /** Con qué fichas tiene cada una una decisión *separar* vigente (en los dos sentidos). */
    fun separations(): Map<Long, Set<Long>> {
        val apart = HashMap<Long, MutableSet<Long>>()
        for ((x, y) in pairs(Decision.Kind.SEPARAR)) {
            apart.getOrPut(x) { HashSet() } += y
            apart.getOrPut(y) { HashSet() } += x
        }
        return apart
    }

    /** Vigentes y lápidas, en orden fijo (el de escribir el fichero). */
    internal fun all(): List<Decision> =
        byKey.values.sortedWith(compareBy<Decision>({ it.at }, { it.kind.ordinal }, { it.a }, { it.b ?: 0L }))

    /** La marca para una decisión nueva: nunca anterior a una ya vista (regla de Lamport), aunque el reloj local vaya atrasado. */
    fun stamp(now: Long): Long {
        val highest = byKey.values.maxOfOrNull { it.at } ?: return now
        // Una marca en el límite no desborda a negativo (el fichero la rechazaría): se queda en el límite.
        return maxOf(now, if (highest == Long.MAX_VALUE) highest else highest + 1)
    }

    val size: Int get() = byKey.size

    override fun equals(other: Any?) = other is RuleSet && other.byKey == byKey

    override fun hashCode() = byKey.hashCode()

    override fun toString() = "RuleSet(${all().size})"

    /** Deja [d] en [out] si no había decisión con su clave o si le gana a la que había. */
    private fun offer(out: MutableMap<Decision.Key, Decision>, d: Decision) {
        val current = out[d.key]
        if (current == null || beats(d, current)) out[d.key] = d
    }

    private fun beats(x: Decision, y: Decision): Boolean {
        if (x.at != y.at) return x.at > y.at
        if (x.state != y.state) return x.state == Decision.State.SET
        if (x.by != y.by) return x.by > y.by
        return (x.value ?: "") > (y.value ?: "")
    }

    companion object {
        val EMPTY = RuleSet(emptyMap())
    }
}

/**
 * Las decisiones guardadas en `rules.json` y su formato de intercambio (versión 2): ids de ficha en 16 hexadecimales, nunca números.
 * Lo que llega de otro equipo se valida entero ([parse]) y se rechaza completo y sin efecto si algo no cuadra.
 */
class RuleStore(private val file: () -> File, private val clock: () -> Long, private val device: String) {
    /** Lo guardado; sin fichero, vacío. Un fichero ilegible también da vacío aquí (si no hay copia), pero [update] no lo pisa. */
    fun load(): RuleSet = synchronized(LOCK) { state()?.first ?: RuleSet.EMPTY }

    /** Como [load] pero null si el fichero existe y no se puede leer (ni su copia): ilegible no es lo mismo que sin reglas, y agrupar sin las separaciones del usuario las desharía. */
    fun loadOrNull(): RuleSet? = synchronized(LOCK) { state()?.first }

    /** La marca de una decisión nueva sobre [rules]. */
    fun stampOf(rules: RuleSet): Long = rules.stamp(clock())

    /**
     * Aplica [change] a lo guardado y lo escribe de forma atómica (con `fsync`, y dejando antes la versión anterior como `.bak`). False si no se pudo
     * leer lo guardado (ni de la copia), si el resultado pasaría de [MAX_LOCAL] decisiones o si no se pudo escribir: nada cambia. Un solo cerrojo para todos
     * los almacenes del proceso: dos gestos o una sincronización a la vez no se pisan.
     */
    fun update(change: (RuleSet) -> RuleSet): Boolean = synchronized(LOCK) {
        val (current, fromMain) = state() ?: return false // no se pisa lo que no se ha podido leer
        val next = change(current)
        if (next == current && file().isFile && fromMain) return true
        if (next.size > MAX_LOCAL) return false
        write(toJson(next, device), keepBackup = fromMain)
    }

    /** Funde el fichero de otro equipo. False (sin tocar nada) si no pasa la validación. */
    fun mergeRemote(text: String): Boolean {
        val remote = parseRemote(text) ?: return false
        return update { it.merge(remote) }
    }

    /** Las decisiones de un fichero de otro equipo con el reloj de aquí, o null si no cumple el contrato (ver [parse]). */
    fun parseRemote(text: String): RuleSet? = parse(text, clock())

    /** Lo guardado y si salió del fichero principal (false: salió de la copia `.bak` porque el principal no se pudo leer); null si ninguno se puede leer. */
    private fun state(): Pair<RuleSet, Boolean>? {
        val f = file()
        if (!f.isFile && !backup(f).isFile) return RuleSet.EMPTY to true
        if (f.isFile) runCatching { parse(f.readText(), clock(), local = true) }.getOrNull()?.let { return it to true }
        return runCatching { parse(backup(f).readText(), clock(), local = true) }.getOrNull()?.let { it to false }
    }

    private fun backup(target: File) = File(target.parentFile, "${target.name}.bak")

    private fun write(text: String, keepBackup: Boolean): Boolean = runCatching {
        val target = file()
        val temp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(temp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync() // sin esto, una TV que se desenchufa deja un fichero vacío tras el renombrado
        }
        // La versión anterior (que se leyó bien) queda como copia: si el principal se estropea, se recupera de ella.
        if (keepBackup && target.isFile) runCatching { Files.copy(target.toPath(), backup(target).toPath(), StandardCopyOption.REPLACE_EXISTING) }
        moveWithRetries(temp, target)
    }.isSuccess

    /** Renombra [temp] sobre [target] de una vez si el sistema lo permite. Un lector externo (antivirus, indexador) puede tener el destino abierto un instante y hacer fallar el renombrado: se reintenta unas veces antes de rendirse. */
    private fun moveWithRetries(temp: File, target: File) {
        for (attempt in 1..MOVE_ATTEMPTS) {
            try {
                try {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                return
            } catch (e: IOException) {
                if (attempt == MOVE_ATTEMPTS) throw e
                Thread.sleep(MOVE_WAIT.inWholeMilliseconds)
            }
        }
    }

    companion object {
        const val VERSION = 2
        private const val MOVE_ATTEMPTS = 5
        private val MOVE_WAIT = 20.milliseconds
        /** Tope de un fichero AJENO (el contrato de la spec); el local puede llegar a [MAX_LOCAL] sumando lo de varios equipos. */
        const val MAX_DECISIONS = 20_000
        const val MAX_LOCAL = 200_000
        const val MAX_REMOTE_TEXT = 8_000_000
        const val MAX_LOCAL_TEXT = 64_000_000
        private val LOCK = Any()
        const val MAX_VALUE = 400
        const val MAX_BY = 64
        val FUTURE_MARGIN = 1.days

        fun toJson(rules: RuleSet, device: String): String {
            val array = JSONArray()
            for (d in rules.all()) array.put(
                JSONObject().put("k", d.kind.code).put("a", FichaId.hex(d.a)).put("b", d.b?.let(FichaId::hex) ?: JSONObject.NULL)
                    .put("v", d.value ?: JSONObject.NULL).put("at", d.at).put("by", d.by).put("s", d.state.code)
            )
            return JSONObject().put("version", VERSION).put("device", device).put("decisions", array).toString()
        }

        /**
         * Las decisiones de [text], o null si no cumple el contrato (versión distinta de 2, más de [MAX_DECISIONS] (o [MAX_LOCAL] si es [local]), id que no sea
         * un hexadecimal de 16 de una ficha válida, valor fuera de tope o portada que no sea https, marca negativa o, si no es [local],
         * a más de un día por delante de [now]). Un solo defecto rechaza el fichero entero.
         */
        fun parse(text: String, now: Long, local: Boolean = false): RuleSet? = runCatching {
            if (text.length > if (local) MAX_LOCAL_TEXT else MAX_REMOTE_TEXT) return null
            val json = JSONObject(text)
            if ((json.opt("version") as? Number)?.let { it is Int || it is Long } != true || json.getInt("version") != VERSION) return null
            val array = json.optJSONArray("decisions") ?: return null
            if (array.length() > if (local) MAX_LOCAL else MAX_DECISIONS) return null
            RuleSet.EMPTY.withAll(List(array.length()) { decision(array.optJSONObject(it) ?: return null, now, local) ?: return null })
        }.getOrNull()

        private fun decision(o: JSONObject, now: Long, local: Boolean): Decision? {
            val kind = Decision.Kind.values().firstOrNull { it.code == o.opt("k") } ?: return null
            val a = (o.opt("a") as? String)?.let(FichaId::parse) ?: return null
            val value = o.opt("v")
            val state = Decision.State.values().firstOrNull { it.code == o.opt("s") } ?: return null
            val b: Long?
            if (kind == Decision.Kind.PORTADA) {
                if (!o.isNull("b")) return null
                b = null
                // Una portada vigente lleva su dirección https; la lápida de una portada quitada puede no llevarla (se escribe sin ella).
                if (!(state == Decision.State.CLEARED && o.isNull("v"))) {
                    val url = value as? String ?: return null
                    if (url.length > MAX_VALUE || !url.startsWith("https://")) return null
                }
            } else {
                b = (o.opt("b") as? String)?.let(FichaId::parse) ?: return null
                if (b == a || !o.isNull("v")) return null
            }
            val at = o.opt("at").let { if (it is Int || it is Long) (it as Number).toLong() else return null }
            if (at < 0 || (!local && at > now + FUTURE_MARGIN.inWholeMilliseconds)) return null
            val by = o.opt("by") as? String ?: return null
            if (by.length > MAX_BY) return null
            return Decision(kind, a, b, value as? String, at, by, state)
        }
    }
}
