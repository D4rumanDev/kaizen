package app.kaizen.commons

import okhttp3.Dns
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit

/**
 * DNS de las fuentes: el de la red (el que dé el router o el servidor DNS de casa), que manda siempre sobre lo que filtra. Si el nombre se resolvió
 * pero no se consigue conectar, [prefer] busca otro camino: una IP alternativa de Cloudflare ([BlockDetour]) o, si no hay, las IP que da Quad9
 * (9.9.9.9, con bloqueo de malware y publicidad) por DNS sobre TLS (puerto 853, certificado comprobado contra `dns.quad9.net`). Durante
 * [PREFER] se resuelve así sin volver a probar el DNS de la red (que da la misma IP inalcanzable); pasado ese tiempo se vuelve al de la red.
 * Las consultas a Quad9 salen solo del relevo ([prefer], tras un fallo de conexión) y del diagnóstico ([diagnose], solo cuando la red no resuelve; no se usa
 * su respuesta para conectar), y solo con nombres de servidores de fuentes: con la red bien no se manda ninguna. Llamar [prefer] desde un hilo de fondo: puede esperar hasta [CONNECT] + [READ] por servidor de Quad9.
 */
object FallbackDns : Dns {
    /**
     * El DNS de relevo (DNS sobre TLS): el nombre de su certificado y sus dos IP (la segunda es el respaldo de la primera). De fábrica Quad9
     * (9.9.9.9); Configuración › Servidores y red permite otro ([Provider]).
     */
    enum class Provider(val label: String, val dotName: String, val servers: List<ByteArray>) {
        QUAD9("Quad9 (9.9.9.9)", "dns.quad9.net", listOf(byteArrayOf(9, 9, 9, 9), byteArrayOf(149.toByte(), 112, 112, 112))),
        CLOUDFLARE("Cloudflare (1.1.1.1)", "cloudflare-dns.com", listOf(byteArrayOf(1, 1, 1, 1), byteArrayOf(1, 0, 0, 1))),
        GOOGLE("Google (8.8.8.8)", "dns.google", listOf(byteArrayOf(8, 8, 8, 8), byteArrayOf(8, 8, 4, 4)));

        companion object {
            fun of(label: String?): Provider = entries.firstOrNull { it.label == label } ?: QUAD9
        }
    }

    @Volatile var provider: Provider = Provider.QUAD9
    private val DOT_NAME get() = provider.dotName
    private val DOT_SERVERS get() = provider.servers
    private const val DOT_PORT = 853
    private val CONNECT = 3.seconds
    private val READ = 4.seconds
    private val PREFER = 2.minutes
    private val ANSWER = 5.minutes
    private val NO_ANSWER = 30.seconds
    private const val MAX_MESSAGE_BYTES = 4096
    private const val MAX_ADDRESSES = 8
    private const val TYPE_A = 1
    private const val CLASS_IN = 1

    private val preferred = ConcurrentHashMap<String, Long>()
    private val answers = ConcurrentHashMap<String, Pair<Long, List<InetAddress>?>>()

    /** Para las pruebas: quien resuelve por Quad9 (nombre → IP; vacía si dice que no hay, null si no contesta), el DNS de la red y el reloj. */
    @Volatile internal var resolver: (String) -> List<InetAddress>? = ::queryQuad9
    @Volatile internal var system: Dns = Dns.SYSTEM
    @Volatile internal var clock: () -> Long = System::currentTimeMillis

    /**
     * Una dirección que un filtro de la red (AdGuard, Pi-hole) da en lugar de la verdadera: 0.0.0.0, el propio equipo o una IP de la red de casa (una
     * reescritura DNS o una «IP personalizada»). Ninguna es un servidor de internet, así que no se busca otro camino. Las pruebas, que simulan servidores
     * en el propio equipo, la cambian.
     */
    private val SINKHOLE: (InetAddress) -> Boolean = PrivateAddress::isPrivate
    @Volatile internal var isSinkhole: (InetAddress) -> Boolean = SINKHOLE

    /** Tope de nombres recordados: los CDN con subdominios aleatorios (Voe) los llenarían sin fin. */
    private const val MAX_NAMES = 512

    /**
     * El DNS de la red manda: lo que filtra (AdGuard) falla aquí y no se sustituye nada. Solo con lo que la red resolvió, [BlockDetour] cambia las IP de
     * Cloudflare que un operador bloquea por otras que no lo están.
     */
    override fun lookup(hostname: String): List<InetAddress> {
        val until = preferred[hostname]
        if (until != null) {
            if (clock() < until) answerFor(hostname).takeIf { it.isNotEmpty() }?.let { return it }
            else { preferred.remove(hostname); answers.remove(hostname) }
        }
        return BlockDetour.apply(hostname, system.lookup(hostname))
    }

    /** Qué pasa con un nombre que la red no resuelve, según Quad9 (solo se pregunta cuando ya ha fallado; no cambia cómo se resuelve nada). */
    enum class Diagnosis {
        /** La red lo resuelve: el fallo no es de DNS. */
        NETWORK_RESOLVES,

        /** La red no lo resuelve y Quad9 sí: lo filtra o falla el DNS configurado (p. ej. AdGuard), no el servidor del vídeo. */
        NETWORK_DNS_FAILS,

        /** Ni la red ni Quad9 lo resuelven: el nombre no existe o ya no está. */
        UNRESOLVED,

        /** La red no lo resuelve y Quad9 no contesta (puerto cerrado, sin respuesta o con error): no se puede saber. */
        RELAY_SILENT
    }

    /**
     * Distingue un fallo del DNS configurado de un fallo del servidor: compara la red con Quad9 (por TLS). Solo para diagnosticar y avisar:
     * no se usa la respuesta de Quad9 para conectar, así que no se salta el filtro de la red. Bloquea hasta lo que tarde Quad9: llamar desde un hilo de fondo.
     */
    fun diagnose(host: String): Diagnosis {
        if (runCatching { system.lookup(host) }.getOrDefault(emptyList()).isNotEmpty()) return Diagnosis.NETWORK_RESOLVES
        if (!eligible(host)) return Diagnosis.UNRESOLVED
        val answer = relayAnswer(host) ?: return Diagnosis.RELAY_SILENT
        return if (answer.isNotEmpty()) Diagnosis.NETWORK_DNS_FAILS else Diagnosis.UNRESOLVED
    }

    /** [host] ya va por un camino de relevo: IP alternativa de Cloudflare o resuelto por Quad9. */
    fun isPreferred(host: String): Boolean = isRelayed(host) || BlockDetour.isForced(host) || BlockDetour.isDetoured(host)

    /** [host] se está resolviendo por Quad9 (no por el DNS de la red). */
    fun isRelayed(host: String): Boolean = preferred[host]?.let { clock() < it } == true

    /**
     * Busca otro camino a [host] tras un fallo de conexión; false si no merece la pena reintentar. Solo se intenta si **la red sí resolvió el nombre** (si
     * no lo resuelve, o da una dirección vacía como 0.0.0.0, es un filtro de la red y se respeta). Primero una IP alternativa de Cloudflare ([BlockDetour],
     * sin consultar a nadie) y, si no hay, las IP de Quad9. Con la validación TLS permisiva no se prueba ninguno: el certificado es lo que garantiza el destino.
     */
    fun prefer(host: String): Boolean {
        if (!eligible(host) || BlockDetour.permissive()) return false
        val network = runCatching { system.lookup(host) }.getOrDefault(emptyList())
        if (network.isEmpty() || network.any(isSinkhole)) return false
        if (BlockDetour.force(host, network)) return true
        val addresses = answerFor(host)
        if (addresses.isEmpty() || addresses.all { it in network }) return false
        preferred[host] = clock() + PREFER.inWholeMilliseconds
        DebugLog.info("Bloqueos", "$host: la red resolvió pero no se conecta, se usa el DNS de relevo ${provider.label} durante ${PREFER.inWholeMinutes} min")
        return true
    }

    /** El fallo es de llegar al servidor (no de lo que responde): lo que tiene sentido probar con otras IP. */
    internal fun isConnectFailure(e: java.io.IOException): Boolean =
        e is java.net.ConnectException || e is java.net.NoRouteToHostException || e is java.net.UnknownHostException ||
            (e is java.net.SocketTimeoutException && e.message?.contains("connect", ignoreCase = true) == true)

    /**
     * Tras el fallo [e] al pedir a [host], lo vuelve a pedir **una vez** con [retry] por otro camino (IP alternativa de Cloudflare o relevo, ver [prefer]); si no
     * procede o tampoco sirve, relanza el fallo. Es la única definición del reintento: las fuentes ([app.kaizen.source.SourceHttp]), el vídeo, las carátulas y el
     * proxy local pasan por aquí ([DetourRetry]).
     */
    fun <T> retryOtherWay(host: String, e: java.io.IOException, retry: () -> T): T {
        if (!isConnectFailure(e)) throw e
        // Si ya iba por otro camino y tampoco conecta, no se insiste: se vuelve al DNS de la red. Pero solo si la conexión que falló iba **por ese camino**: otra petición (o una
        // anterior, con la lista de LaLiga aún sin leer o sin IP alternativas al arrancar) pudo conectar a la IP bloqueada, y su fallo no dice nada de las alternativas, que pueden
        // servir bien. Descartarlas por ese fallo las dejaba diez minutos sin uso y todo volvía a fallar (visto en la Shield el 2-dic).
        if (isPreferred(host)) {
            if (wentOtherWay(host, e)) { forget(host); throw e }
            return retry()
        }
        if (!prefer(host)) throw e
        try {
            return retry()
        } catch (again: java.io.IOException) {
            forget(host)
            again.addSuppressed(e)
            throw again
        }
    }

    /** La IP v4 a la que no se conectó en el fallo [e] ("failed to connect to host/IP"); null si el texto no la dice. */
    private fun failedIp(e: Throwable): String? = generateSequence(e) { it.cause }.take(6).mapNotNull { it.message }.firstNotNullOfOrNull { BlockDiagnosis.parse(it)?.second }

    /** Si la conexión que falló en [e] iba por el camino alternativo de [host] (una IP alternativa de Cloudflare o una del relevo); sin IP en el texto se supone que sí. */
    private fun wentOtherWay(host: String, e: Throwable): Boolean {
        val ip = failedIp(e) ?: return true
        return BlockDetour.usesAlternative(host, ip) || (isRelayed(host) && answers[host]?.second.orEmpty().any { it.hostAddress == ip })
    }

    /** Vuelve al camino normal para [host] (el relevo o la IP alternativa tampoco sirvieron). */
    fun forget(host: String) {
        preferred.remove(host)
        answers.remove(host)
        BlockDetour.clear(host)
    }

    /** Olvida lo aprendido (las pruebas). */
    fun reset() {
        preferred.clear()
        answers.clear()
        isSinkhole = SINKHOLE
        BlockDetour.reset()
    }

    /** Solo nombres de servidores de internet: ni IP escritas, ni nombres de la red local. */
    private fun eligible(host: String): Boolean {
        val name = host.lowercase()
        if (!name.contains('.') || name.contains(':')) return false
        if (name.all { it.isDigit() || it == '.' }) return false
        return listOf(".local", ".lan", ".internal", ".home", ".localdomain").none { name.endsWith(it) }
    }

    /** Un candado por nombre: dos hilos que preguntan lo mismo a la vez no abren dos conexiones TLS (hasta 14 s cada una); el segundo espera y lee la respuesta del primero. */
    private val inFlight = ConcurrentHashMap<String, Any>()

    /** Lo guardado de [host] si aún vale: la respuesta (null dentro si Quad9 no contestó). Lo vacío y el silencio se vuelven a preguntar antes. */
    private fun cachedAnswer(host: String): Pair<Long, List<InetAddress>?>? = answers[host]?.takeIf { (at, found) ->
        clock() - at < (if (found.isNullOrEmpty()) NO_ANSWER.inWholeMilliseconds else ANSWER.inWholeMilliseconds)
    }

    private fun answerFor(host: String): List<InetAddress> = relayAnswer(host).orEmpty()

    /** Lo que dice Quad9 de [host]: sus IP, una lista vacía si no tiene o null si no contesta. */
    private fun relayAnswer(host: String): List<InetAddress>? {
        cachedAnswer(host)?.let { return it.second }
        val lock = inFlight.computeIfAbsent(host) { Any() }
        try {
            synchronized(lock) {
                cachedAnswer(host)?.let { return it.second }
                val found = runCatching { resolver(host) }.getOrNull()
                if (answers.size >= MAX_NAMES) { val now = clock(); answers.entries.removeAll { now - it.value.first >= ANSWER.inWholeMilliseconds }; preferred.entries.removeAll { now >= it.value } }
                if (answers.size >= MAX_NAMES) answers.clear()
                if (preferred.size >= MAX_NAMES) preferred.clear()
                answers[host] = clock() to found
                return found
            }
        } finally {
            inFlight.remove(host, lock)
        }
    }

    /** Consulta el registro A de [host] a Quad9 por TLS (la 9.9.9.9 y, si no contesta, la 149.112.112.112). */
    private fun queryQuad9(host: String): List<InetAddress>? {
        val id = (System.nanoTime() and 0xFFFF).toInt()
        val query = buildQuery(host, id) ?: return emptyList()
        for (server in DOT_SERVERS) {
            val reply = runCatching { exchange(InetAddress.getByAddress(DOT_NAME, server), query) }.getOrNull() ?: continue
            return if (isAnswer(reply, id)) parseAnswer(host, reply, id) else null
        }
        return null
    }

    /** Un mensaje DNS por una conexión TLS nueva (RFC 7858: cada mensaje lleva delante su longitud en dos bytes). */
    private fun exchange(address: InetAddress, query: ByteArray): ByteArray {
        Socket().use { raw ->
            raw.connect(InetSocketAddress(address, DOT_PORT), CONNECT.toInt(DurationUnit.MILLISECONDS))
            raw.soTimeout = READ.toInt(DurationUnit.MILLISECONDS)
            // Con el nombre de Quad9 en el SNI y la comprobación de nombre activada, un certificado que no sea el suyo se rechaza.
            val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, DOT_NAME, DOT_PORT, true) as SSLSocket
            tls.use {
                tls.sslParameters = tls.sslParameters.also { it.endpointIdentificationAlgorithm = "HTTPS" }
                tls.soTimeout = READ.toInt(DurationUnit.MILLISECONDS)
                tls.startHandshake()
                val out = DataOutputStream(tls.outputStream)
                out.writeShort(query.size)
                out.write(query)
                out.flush()
                val input = DataInputStream(tls.inputStream)
                val size = input.readUnsignedShort()
                require(size in 12..MAX_MESSAGE_BYTES) { "respuesta DNS de $size bytes" }
                return ByteArray(size).also { input.readFully(it) }
            }
        }
    }

    /** La pregunta «registro A de [host]»: cabecera de 12 bytes, el nombre por etiquetas, tipo y clase. Null si el nombre no es válido. */
    internal fun buildQuery(host: String, id: Int): ByteArray? {
        val labels = host.trimEnd('.').split('.')
        if (labels.any { it.isEmpty() || it.length > 63 } || host.length > 253) return null
        val out = java.io.ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeShort(id)
            writeShort(0x0100) // consulta estándar con recursión pedida
            writeShort(1); writeShort(0); writeShort(0); writeShort(0)
            labels.forEach { label -> writeByte(label.length); write(label.toByteArray(Charsets.US_ASCII)) }
            writeByte(0)
            writeShort(TYPE_A); writeShort(CLASS_IN)
        }
        return out.toByteArray()
    }

    /** Si [message] contesta a la consulta [id]: con éxito (0) o diciendo que el nombre no existe (3, NXDOMAIN). Un error del DNS o un mensaje roto no es respuesta. */
    internal fun isAnswer(message: ByteArray, id: Int): Boolean = runCatching {
        val data = DataInputStream(message.inputStream())
        val same = data.readUnsignedShort() == id
        val flags = data.readUnsignedShort()
        same && flags and 0x8000 != 0 && (flags and 0x000F == 0 || flags and 0x000F == 3)
    }.getOrDefault(false)

    /**
     * Las IP públicas de los registros A de una respuesta DNS binaria a la consulta [id]; lo que no sea una IPv4 pública (o una
     * respuesta de otra consulta, con error o rota) se descarta.
     */
    internal fun parseAnswer(host: String, message: ByteArray, id: Int): List<InetAddress> = runCatching {
        val data = DataInputStream(message.inputStream())
        if (data.readUnsignedShort() != id) return emptyList()
        val flags = data.readUnsignedShort()
        // Debe ser una respuesta (bit 15) sin error (los 4 bits bajos: 0 = bien, 3 = el nombre no existe).
        if (flags and 0x8000 == 0 || flags and 0x000F != 0) return emptyList()
        val questions = data.readUnsignedShort()
        val answerCount = data.readUnsignedShort()
        data.skipBytes(4)
        repeat(questions) { skipName(data); data.skipBytes(4) }
        val found = ArrayList<InetAddress>()
        repeat(answerCount) {
            skipName(data)
            val type = data.readUnsignedShort()
            data.skipBytes(6) // clase y TTL
            val length = data.readUnsignedShort()
            val record = ByteArray(length).also { data.readFully(it) }
            if (type == TYPE_A && length == 4) publicIpv4(host, IntArray(4) { record[it].toInt() and 0xFF })?.let { found += it }
        }
        found.take(MAX_ADDRESSES)
    }.getOrDefault(emptyList())

    /** Salta un nombre de la respuesta: etiquetas hasta el 0, o un puntero de compresión (2 bytes). */
    private fun skipName(data: DataInputStream) {
        while (true) {
            val length = data.readUnsignedByte()
            if (length == 0) return
            if (length and 0xC0 == 0xC0) { data.readUnsignedByte(); return }
            data.skipBytes(length)
        }
    }

    /** Una IPv4 de internet: ni privada ([PrivateAddress], la misma definición que el proxy) ni de la clase E reservada (240.0.0.0/4); null si no. */
    private fun publicIpv4(host: String, octets: IntArray): InetAddress? {
        if (octets[0] >= 240) return null
        // Con el nombre puesto, TLS y los registros no necesitan una consulta inversa al DNS de la red (que es el que falla).
        return InetAddress.getByAddress(host, ByteArray(4) { octets[it].toByte() }).takeUnless(PrivateAddress::isPrivate)
    }
}
