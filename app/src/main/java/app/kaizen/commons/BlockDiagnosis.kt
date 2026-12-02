package app.kaizen.commons

import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

/**
 * Qué pasó con una conexión que falló por la IP: una línea «Bloqueos» en el registro de depuración por cada servidor y parte de la app (fuentes, reproductor, carátulas) cada [QUIET].
 * Sirve para ver, con un fallo real de un partido de LaLiga, **por qué camino** salió la petición (el desvío de IP solo actúa en las que pasan por el DNS de la app) y si había con qué
 * rodearlo. No cambia nada del comportamiento: solo lee lo que ya se sabe (la lista de `hayahora` en caché, el desvío, el túnel), sin red ni consultas.
 */
internal object BlockDiagnosis {
    private val QUIET = 2.minutes
    private const val MAX_KEYS = 200
    private val FAILED = Regex("""(?i)failed to connect to ([A-Za-z0-9._-]+)/(\d{1,3}(?:\.\d{1,3}){3})""")
    private val last = ConcurrentHashMap<String, Long>()

    /** El servidor y la IP v4 de un fallo de conexión; null si el detalle no es de esa forma. */
    internal fun parse(detail: String): Pair<String, String>? = FAILED.find(detail)?.let { it.groupValues[1] to it.groupValues[2] }

    /** Lo que se sabía de la IP en el momento del fallo. [listed]: null si la lista de LaLiga no estaba en caché. */
    internal class Facts(
        val cloudflare: Boolean, val listed: Boolean?, val detourOn: Boolean, val detoured: Boolean, val freeAlternatives: Int, val warpMode: String, val warpUp: Boolean
    )

    /** La línea del registro; una sola definición, para probarla sin Android. */
    internal fun describe(host: String, ip: String, origin: String, facts: Facts): String {
        fun yn(value: Boolean) = if (value) "sí" else "no"
        val listed = when (facts.listed) { null -> "lista desconocida"; true -> "SÍ en la lista de LaLiga"; false -> "no está en la lista de LaLiga" }
        val verdict = when {
            facts.listed == true && !facts.cloudflare -> "bloqueada y no es de Cloudflare: el desvío no puede rodearla"
            facts.listed == true && !facts.detourOn -> "bloqueada y el desvío está apagado"
            facts.listed == true && facts.freeAlternatives == 0 -> "bloqueada y sin IP alternativas libres"
            facts.listed == true && !facts.detoured -> "bloqueada con ${facts.freeAlternatives} alternativas libres, pero esta conexión NO pasó por el desvío"
            facts.listed == true -> "bloqueada, pasó por el desvío y aun así falló"
            facts.listed == null -> "sin lista no se sabe si es un bloqueo"
            else -> "no figura como bloqueada: fallo de otra causa"
        }
        return "$host ($origin) falló por la IP $ip: $listed; Cloudflare ${yn(facts.cloudflare)}; desvío ${if (facts.detourOn) "activado" else "apagado"}, " +
            "usado ${yn(facts.detoured)}, alternativas libres ${facts.freeAlternatives}; túnel ${facts.warpMode} (${if (facts.warpUp) "subido" else "bajado"}) → $verdict"
    }

    /** Anota el fallo de conexión de [detail] si es por una IP y no se ha anotado ya hace poco; nunca lanza. [origin] es la parte de la app y el recurso que lo pidió. */
    fun note(origin: String, detail: String) {
        runCatching {
            val (host, ip) = parse(detail) ?: return
            val now = System.currentTimeMillis()
            val key = "$origin|$host"
            if (now - (last[key] ?: 0L) < QUIET.inWholeMilliseconds) return
            if (last.size > MAX_KEYS) last.clear()
            last[key] = now
            val address = InetAddress.getByName(ip)
            val list = BlockDetour.blocked()
            val facts = Facts(
                cloudflare = address is Inet4Address && CloudflareRanges.contains(address), listed = list?.let { ip in it },
                detourOn = BlockDetour.isOn(), detoured = BlockDetour.isDetoured(host) || BlockDetour.isForced(host),
                freeAlternatives = BlockDetour.freeAlternatives(host, listOf(address)),
                warpMode = app.kaizen.commons.warp.WarpMode.of(KaizenSettings.warpMode).label, warpUp = app.kaizen.commons.warp.WarpTunnel.isUp()
            )
            DebugLog.info("Bloqueos", describe(host, ip, origin, facts))
        }
    }
}
