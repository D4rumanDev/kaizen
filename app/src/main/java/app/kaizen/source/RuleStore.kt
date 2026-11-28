package app.kaizen.source

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.time.Duration.Companion.days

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
    fun with(decision: Decision): RuleSet = merge(RuleSet(mapOf(decision.normalized().let { it.key to it })))

    fun merge(other: RuleSet): RuleSet {
        if (other.byKey.isEmpty()) return this
        val out = HashMap(byKey)
        for ((key, incoming) in other.byKey) {
            val current = out[key]
            if (current == null || beats(incoming, current)) out[key] = incoming
        }
        return RuleSet(out)
    }

    /** Las decisiones vigentes, en orden fijo: marca, tipo (separar antes que unir), y fichas. */
    fun active(): List<Decision> = all().filter { it.state == Decision.State.SET }

    /** Vigentes y lápidas, en orden fijo (el de escribir el fichero). */
    internal fun all(): List<Decision> =
        byKey.values.sortedWith(compareBy<Decision>({ it.at }, { it.kind.ordinal }, { it.a }, { it.b ?: 0L }))

    /** La marca para una decisión nueva: nunca anterior a una ya vista (regla de Lamport), aunque el reloj local vaya atrasado. */
    fun stamp(now: Long): Long = maxOf(now, (byKey.values.maxOfOrNull { it.at } ?: Long.MIN_VALUE) + 1)

    val size: Int get() = byKey.size

    override fun equals(other: Any?) = other is RuleSet && other.byKey == byKey

    override fun hashCode() = byKey.hashCode()

    override fun toString() = "RuleSet(${all().size})"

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
    private val lock = Any()

    /** Lo guardado; sin fichero, vacío. Un fichero ilegible también da vacío aquí, pero [update] no lo pisa. */
    fun load(): RuleSet = loadOrNull() ?: RuleSet.EMPTY

    /** La marca de una decisión nueva sobre [rules]. */
    fun stampOf(rules: RuleSet): Long = rules.stamp(clock())

    /** Aplica [change] a lo guardado y lo escribe de forma atómica. False si no se pudo leer lo guardado o escribir (nada cambia). */
    fun update(change: (RuleSet) -> RuleSet): Boolean = synchronized(lock) {
        val current = loadOrNull() ?: return false // no se pisa lo que no se ha podido leer
        val next = change(current)
        if (next == current && file().isFile) return true
        write(toJson(next, device))
    }

    /** Funde el fichero de otro equipo. False (sin tocar nada) si no pasa la validación. */
    fun mergeRemote(text: String): Boolean {
        val remote = parseRemote(text) ?: return false
        return update { it.merge(remote) }
    }

    /** Las decisiones de un fichero de otro equipo con el reloj de aquí, o null si no cumple el contrato (ver [parse]). */
    fun parseRemote(text: String): RuleSet? = parse(text, clock())

    private fun loadOrNull(): RuleSet? {
        val f = file()
        if (!f.isFile) return RuleSet.EMPTY
        return runCatching { parse(f.readText(), clock(), local = true) }.getOrNull()
    }

    private fun write(text: String): Boolean = runCatching {
        val target = file()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(text)
        if (!temp.renameTo(target)) {
            target.delete()
            check(temp.renameTo(target)) { "no se pudo guardar ${target.name}" }
        }
    }.isSuccess

    companion object {
        const val VERSION = 2
        const val MAX_DECISIONS = 20_000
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
         * Las decisiones de [text], o null si no cumple el contrato (versión distinta de 2, más de [MAX_DECISIONS], id que no sea
         * un hexadecimal de 16 de una ficha válida, valor fuera de tope o portada que no sea https, marca negativa o, si no es [local],
         * a más de un día por delante de [now]). Un solo defecto rechaza el fichero entero.
         */
        fun parse(text: String, now: Long, local: Boolean = false): RuleSet? = runCatching {
            val json = JSONObject(text)
            if ((json.opt("version") as? Number)?.let { it is Int || it is Long } != true || json.getInt("version") != VERSION) return null
            val array = json.optJSONArray("decisions") ?: return null
            if (array.length() > MAX_DECISIONS) return null
            var rules = RuleSet.EMPTY
            for (i in 0 until array.length()) rules = rules.with(decision(array.optJSONObject(i) ?: return null, now, local) ?: return null)
            rules
        }.getOrNull()

        private fun decision(o: JSONObject, now: Long, local: Boolean): Decision? {
            val kind = Decision.Kind.values().firstOrNull { it.code == o.opt("k") } ?: return null
            val a = (o.opt("a") as? String)?.let(FichaId::parse) ?: return null
            val value = o.opt("v")
            val b: Long?
            if (kind == Decision.Kind.PORTADA) {
                if (!o.isNull("b")) return null
                b = null
                val url = value as? String ?: return null
                if (url.length > MAX_VALUE || !url.startsWith("https://")) return null
            } else {
                b = (o.opt("b") as? String)?.let(FichaId::parse) ?: return null
                if (b == a || !o.isNull("v")) return null
            }
            val at = o.opt("at").let { if (it is Int || it is Long) (it as Number).toLong() else return null }
            if (at < 0 || (!local && at > now + FUTURE_MARGIN.inWholeMilliseconds)) return null
            val by = o.opt("by") as? String ?: return null
            if (by.length > MAX_BY) return null
            val state = Decision.State.values().firstOrNull { it.code == o.opt("s") } ?: return null
            return Decision(kind, a, b, value as? String, at, by, state)
        }
    }
}
