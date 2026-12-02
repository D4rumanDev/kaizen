package app.kaizen.commons

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.InetAddress
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * ¿Está el operador bloqueando ahora las IPs de una web por un partido de LaLiga? Los operadores bloquean por **IP** (no por DNS ni por nombre
 * de servidor) las direcciones de Cloudflare compartidas con webs pirata, así que cualquier fuente detrás de Cloudflare deja de responder mientras
 * dura el partido. `hayahora.futbol` publica, en `estado/blocked-any.txt`, una IP por línea con las que algún operador bloquea ahora mismo (el
 * fichero es de unos pocos bytes). Solo informa: la app no cambia nada por ello, pero la pantalla «Fuentes» dice «Bloqueo de LaLiga» en vez de «No responde».
 * Si el servicio no contesta o cambia de forma, no se avisa de nada.
 */
object LaLigaBlock {
    private const val URL = "https://hayahora.futbol/estado/blocked-any.txt"
    private val CACHE = 5.minutes
    private const val MAX_BYTES = 512 * 1024L

    @Volatile private var cached: Pair<Long, Set<String>>? = null

    /** Las IPs de un texto «una por línea»; lo que no parece una IP (cabeceras, HTML de error) se ignora. */
    internal fun parse(text: String): Set<String> =
        text.lineSequence().map { it.trim() }.filter { IP.matches(it) }.toSet()

    /** Las [hostIps] de una web que están en [blocked]. */
    internal fun blockedAmong(hostIps: Collection<String>, blocked: Set<String>): Set<String> = hostIps.filter { it in blocked }.toSet()

    private val IP = Regex("""^(\d{1,3}(\.\d{1,3}){3}|[0-9a-fA-F:]{2,39})$""")

    /** Hasta cuándo vale la última lectura para decidir al resolver un nombre (sin red ni esperas): pasado esto no se sabe y no se desvía nada de antemano. */
    private val STALE = 15.minutes

    /** Cuándo falló por última vez una conexión por una IP de la lista (vídeo, carátulas o fuentes), y cuándo se pidió la última evaluación del túnel por ello. */
    @Volatile private var lastFailure = 0L
    @Volatile private var lastEvaluation = 0L
    private val FAILURE_WINDOW = 3.minutes
    private val EVALUATE_EVERY = 30.seconds

    /** Anota un fallo por IP bloqueada; el túnel «solo con bloqueo» lo cuenta ([failedRecently]) y se evalúa ya, como mucho cada 30 s, en vez de esperar a la revisión de cada 5 min. */
    fun noteFailure() {
        val now = System.currentTimeMillis()
        lastFailure = now
        if (now - lastEvaluation < EVALUATE_EVERY.inWholeMilliseconds) return
        lastEvaluation = now
        if (app.kaizen.commons.warp.WarpMode.of(KaizenSettings.warpMode) != app.kaizen.commons.warp.WarpMode.ON_BLOCK) return
        AppScope.launch { runCatchingCoop { app.kaizen.commons.warp.WarpTunnel.evaluate() }.onFailure { logError(it) } }
    }

    /** Si hubo un fallo por IP bloqueada hace menos de [FAILURE_WINDOW]. */
    fun failedRecently(): Boolean = System.currentTimeMillis() - lastFailure < FAILURE_WINDOW.inWholeMilliseconds

    /**
     * Las IP bloqueadas según la última lectura, si es reciente; null si no se sabe. Sin esperas: lo usa el DNS ([BlockDetour]) en cada resolución. Con la app recién abierta, sin
     * lectura aún, vale la última lista buena guardada si tiene menos de [RESTORE_TTL] (un partido dura horas): sin ella, las primeras peticiones iban a la IP bloqueada y fallaban.
     */
    fun cachedBlocked(): Set<String>? {
        val now = System.currentTimeMillis()
        cached?.let { read -> return read.second.takeIf { now - read.first < STALE.inWholeMilliseconds } }
        return restored?.takeIf { now - it.first < RESTORE_TTL.inWholeMilliseconds }?.second
    }

    private val RESTORE_TTL = 6.hours
    private val restored: Pair<Long, Set<String>>? by lazy {
        runCatching {
            val prefs = KaizenStore.prefs("kaizen_laliga")
            val at = prefs.getLong("at", 0L)
            val ips = prefs.getString("ips", null)?.split(',')?.filter { it.isNotBlank() }?.toSet()
            if (at > 0L && ips != null) at to ips else null
        }.getOrNull()
    }

    private fun save(at: Long, ips: Set<String>) {
        runCatching { KaizenStore.prefs("kaizen_laliga").edit().putLong("at", at).putString("ips", ips.joinToString(",")).apply() }
    }

    private var watcher: kotlinx.coroutines.Job? = null

    /** Lee la lista al abrir la app y cada [CACHE] mientras algo la necesite ([isWatching]); llamarla otra vez no abre otro bucle. */
    @Synchronized fun watch() {
        if (watcher?.isActive == true) return
        watcher = AppScope.launch {
            while (true) {
                runCatchingCoop { blockedIps() }.onFailure(::logError)
                kotlinx.coroutines.delay(CACHE)
            }
        }
    }

    /** Las IPs bloqueadas ahora, o null si no se pudo saber. Se guarda 5 minutos; [force] vuelve a leerla aunque la lectura sea reciente. */
    private suspend fun blockedIps(force: Boolean = false): Set<String>? = withContext(Dispatchers.IO) {
        // Con el aviso apagado no se consulta nada, salvo que el túnel esté en «solo con bloqueo» o el desvío de IP esté encendido: lo necesitan.
        if (!isWatching()) return@withContext null
        if (!force) cached?.takeIf { System.currentTimeMillis() - it.first < CACHE.inWholeMilliseconds }?.let { return@withContext it.second }
        runCatching {
            // Validación TLS estricta del sistema aunque el usuario haya puesto «permisiva» para las fuentes: es un servicio de un tercero.
            val client = okhttp3.OkHttpClient.Builder().callTimeout(8.seconds).build()
            client.newCall(Request.Builder().url(URL).build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.source()?.let { source -> source.request(MAX_BYTES); source.buffer.readUtf8() }?.let(::parse)
            }
        }.getOrNull()?.also { val now = System.currentTimeMillis(); cached = now to it; save(now, it) }
    }

    /** ¿Se está mirando el bloqueo? Con el aviso apagado, sin desvío de IP y con el túnel fuera del modo «solo con bloqueo» no se consulta nada. */
    fun isWatching(): Boolean = KaizenSettings.laLigaWarning || KaizenSettings.detourBlocks ||
        app.kaizen.commons.warp.WarpMode.of(KaizenSettings.warpMode) == app.kaizen.commons.warp.WarpMode.ON_BLOCK

    /** De [hosts], los que hoy resuelven a alguna IP bloqueada: vacío si no hay bloqueo; null si no se pudo saber (aviso apagado, o `hayahora.futbol` no responde o está filtrado). */
    suspend fun blockedHostsOrNull(hosts: Collection<String>, force: Boolean = false): Set<String>? {
        val blocked = blockedIps(force) ?: return null
        if (blocked.isEmpty()) return emptySet()
        return withContext(Dispatchers.IO) {
            hosts.filter { host ->
                val ips = runCatching { InetAddress.getAllByName(host).mapNotNull { it.hostAddress } }.getOrDefault(emptyList())
                blockedAmong(ips, blocked).isNotEmpty()
            }.toSet()
        }
    }

    /** Como [blockedHostsOrNull], pero vacío también si no se pudo saber. */
    suspend fun blockedHosts(hosts: Collection<String>): Set<String> = blockedHostsOrNull(hosts).orEmpty()
}
