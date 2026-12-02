package app.kaizen.commons

import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Cómo se rodea un bloqueo por IP (los partidos de LaLiga) sin túnel ni DNS ajeno: Cloudflare enruta por el nombre de la web (SNI), no por la IP a la
 * que se llega, así que una web detrás de Cloudflare cuyas IP están bloqueadas responde igual por **otra IP de Cloudflare** que no lo esté (comprobado el
 * 29-nov-2026 con tres fuentes bloqueadas y cinco IP libres: HTTP 200 y el título de cada web, con el certificado validado).
 *
 * Reglas, para no saltarse nada que el usuario haya puesto:
 * - Solo actúa sobre lo que **el DNS de la red ya resolvió** ([apply] recibe esas IP): un nombre que AdGuard filtra no llega aquí.
 * - Solo sustituye IP que son de Cloudflare ([CloudflareRanges]) por otras de Cloudflare que la propia app ha visto resolver a otros nombres, nunca por
 *   direcciones de ningún servicio externo. La lista de `hayahora.futbol` solo sirve para **excluir** IP, jamás para elegir destinos.
 * - Con la validación TLS permisiva no actúa: el certificado y el nombre son lo que garantiza que la IP nueva es la web de verdad.
 * - Se puede apagar en Configuración › Servidores y red › Bloqueos.
 */
object BlockDetour {
    /** Cuánto cuenta una desviación como activa para mostrarla en «Fuentes». */
    private val SHOWN = 10.minutes

    /** Tras un fallo de conexión, cuánto se mantiene la desviación forzada de ese nombre. */
    private val FORCED = 2.minutes

    /**
     * Una IP vista hace más que esto deja de ofrecerse como alternativa. Las IP de Cloudflare cambian poco y el conjunto se guarda en disco al verlas: con 30 minutos y solo en
     * memoria, al reiniciar durante un partido no había alternativas y la web bloqueada fallaba (visto en la Shield el 2-dic, 15 s después de instalar).
     */
    private val POOL_TTL = 6.hours

    /** Una IP sustituta que no sirvió no se vuelve a ofrecer en este tiempo. */
    private val BAD = 10.minutes
    private const val MAX_POOL = 16
    private const val CANDIDATES = 3

    /** Para las pruebas (y para no tocar Android en ellas): el ajuste, la validación TLS, las IP bloqueadas ahora (null si no se sabe) y el reloj. */
    @Volatile internal var enabled: () -> Boolean = { KaizenSettings.detourBlocks }
    @Volatile internal var permissive: () -> Boolean = { TlsPolicy.isPermissive }
    @Volatile internal var blocked: () -> Set<String>? = LaLigaBlock::cachedBlocked
    @Volatile internal var clock: () -> Long = System::currentTimeMillis

    private class Use(val ips: List<InetAddress>, @Volatile var at: Long)

    /** IP de Cloudflare vistas al resolver (IP → cuándo), las candidatas a sustituir a una bloqueada. */
    private val pool = ConcurrentHashMap<String, Long>()
    private val bad = ConcurrentHashMap<String, Long>()
    private val used = ConcurrentHashMap<String, Use>()
    private val forced = ConcurrentHashMap<String, Long>()

    /** Las IP con las que conectar a [host] dado lo que el DNS de la red resolvió ([ips]): las mismas, o las no bloqueadas, o IP alternativas de Cloudflare. */
    fun apply(host: String, ips: List<InetAddress>): List<InetAddress> {
        if (!isCloudflare(ips)) return ips
        val list = blocked()
        learn(ips, list)
        if (!enabled() || permissive()) return ips
        val failed = ips.filter { list != null && it.hostAddress.orEmpty() in list }
        val force = isForced(host)
        if (failed.isEmpty() && !force) { used.remove(host); return ips }
        // Con unas IPv4 libres entre las que dio la red basta con quitar las bloqueadas (una IPv6 sola no cuenta: Cloudflare da las dos y la v4 es la bloqueada);
        // tras un fallo de conexión ninguna de las de la red sirvió.
        val keep = if (force) emptyList() else ips - failed.toSet()
        if (keep.any { it is Inet4Address }) { used.remove(host); return keep }
        val alternatives = candidates(host, ips, list)
        if (alternatives.isEmpty()) return ips
        used[host] = Use(alternatives, clock())
        DebugLog.info("Bloqueos", "$host: IP bloqueadas, se prueba con ${alternatives.size} alternativas de Cloudflare")
        return alternatives
    }

    /** Fuerza la desviación de [host] tras un fallo de conexión con las IP de la red ([network]); false si no hay alternativas o no se puede. */
    fun force(host: String, network: List<InetAddress>): Boolean {
        if (!enabled() || permissive() || !isCloudflare(network) || candidates(host, network, blocked()).isEmpty()) return false
        forced[host] = clock() + FORCED.inWholeMilliseconds
        return true
    }

    fun isForced(host: String): Boolean = (forced[host] ?: 0L) > clock()

    /** Si [ip] es una de las IP alternativas con las que se conecta ahora a [host] (el fallo de una de ellas dice algo de las alternativas; el de otra IP, no). */
    internal fun usesAlternative(host: String, ip: String): Boolean = used[host]?.ips?.any { it.hostAddress == ip } == true

    /** Si el desvío puede actuar ahora: el ajuste encendido y la validación TLS estricta. */
    fun isOn(): Boolean = enabled() && !permissive()

    /** Cuántas IP alternativas libres hay ahora para [host] cuyas IP de la red son [ips] (solo lee; para el registro de bloqueos). */
    internal fun freeAlternatives(host: String, ips: List<InetAddress>): Int = candidates(host, ips, blocked()).size

    /** ¿Se está conectando a [host] por una IP alternativa ahora? Para «Fuentes». */
    fun isDetoured(host: String): Boolean = used[host]?.let { clock() - it.at < SHOWN.inWholeMilliseconds } == true

    /** Deja de desviar [host]; si lo desviado no sirvió, esas IP alternativas se descartan un rato. */
    fun clear(host: String) {
        forced.remove(host)
        used.remove(host)?.ips?.forEach { bad[it.hostAddress.orEmpty()] = clock() + BAD.inWholeMilliseconds }
    }

    internal fun reset() {
        pool.clear(); bad.clear(); used.clear(); forced.clear(); restored = true; lastSave = 0L
        load = { KaizenStore.prefs("kaizen_laliga").getString("pool", null) }; store = { KaizenStore.prefs("kaizen_laliga").edit().putString("pool", it).apply() }
        enabled = { KaizenSettings.detourBlocks }; permissive = { TlsPolicy.isPermissive }; blocked = LaLigaBlock::cachedBlocked; clock = System::currentTimeMillis
    }

    private fun isCloudflare(ips: List<InetAddress>): Boolean = ips.filterIsInstance<Inet4Address>().let { v4 -> v4.isNotEmpty() && v4.all(CloudflareRanges::contains) }

    private fun learn(ips: List<InetAddress>, list: Set<String>?) {
        restoreOnce()
        val now = clock()
        var added = false
        ips.filterIsInstance<Inet4Address>().filter { list == null || it.hostAddress.orEmpty() !in list }.forEach { if (pool.put(it.hostAddress.orEmpty(), now) == null) added = true }
        if (pool.size > MAX_POOL) pool.entries.sortedBy { it.value }.take(pool.size - MAX_POOL).forEach { pool.remove(it.key) }
        // Una IP nueva se guarda al momento; una ya conocida solo refresca su marca de tiempo, y esa también hay que guardarla (cada [SAVE_EVERY] como mucho): si no, tras un día
        // viendo las mismas IP la guardada tendría la hora de la primera vez, caducaría al reiniciar y volvería a no haber alternativas.
        if (added || now - lastSave >= SAVE_EVERY.inWholeMilliseconds) save(now)
    }

    /** Lo guardado de otras sesiones se lee una vez, antes de la primera consulta; sin Android (las pruebas) no hay nada que leer. */
    @Volatile private var restored = false
    private fun restoreOnce() {
        if (restored) return
        restored = true
        runCatching { load()?.let(::decodePool)?.forEach { (ip, at) -> pool.merge(ip, at) { a, b -> maxOf(a, b) } } }
    }

    /** Cómo se guarda el conjunto (texto `ip:marca,ip:marca`): sustituible en las pruebas, que no tienen Android. */
    @Volatile internal var load: () -> String? = { KaizenStore.prefs("kaizen_laliga").getString("pool", null) }
    @Volatile internal var store: (String) -> Unit = { KaizenStore.prefs("kaizen_laliga").edit().putString("pool", it).apply() }
    @Volatile private var lastSave = 0L
    private val SAVE_EVERY = 10.minutes

    internal fun encodePool(pool: Map<String, Long>): String = pool.entries.joinToString(",") { "${it.key}:${it.value}" }

    /** Lo leído tolera basura: lo que no sea `ip:número` se ignora. */
    internal fun decodePool(text: String): Map<String, Long> =
        text.split(',').mapNotNull { it.split(':').takeIf { p -> p.size == 2 }?.let { p -> p[1].toLongOrNull()?.let { at -> p[0] to at } } }.toMap()

    private fun save(now: Long) {
        lastSave = now
        runCatching { store(encodePool(pool)) }
    }

    /** Hasta [CANDIDATES] IP de Cloudflare vistas hace poco que no sean de [exclude], ni estén bloqueadas ni descartadas, con el nombre de [host] puesto. */
    private fun candidates(host: String, exclude: List<InetAddress>, list: Set<String>?): List<InetAddress> {
        restoreOnce()
        val now = clock()
        val skip = exclude.mapTo(HashSet()) { it.hostAddress }
        return pool.entries.filter { now - it.value < POOL_TTL.inWholeMilliseconds }.sortedByDescending { it.value }.map { it.key }
            .filter { it !in skip && (list == null || it !in list) && (bad[it] ?: 0L) <= now }
            .take(CANDIDATES).map { ip -> InetAddress.getByAddress(host, InetAddress.getByName(ip).address) }
    }
}
