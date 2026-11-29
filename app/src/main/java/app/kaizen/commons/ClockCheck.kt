package app.kaizen.commons

import okhttp3.Interceptor
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/**
 * Paso 0 de la red: ¿está bien la fecha y la hora de la tele? Con la hora mal todos los certificados fallan («aún no es válido» o «caducado») y parece que
 * las fuentes están caídas, cuando el fallo es del reloj. Se detecta de dos formas, sin consultar a nadie por esto: la cabecera `Date` de cualquier respuesta
 * real de la red (no las de la caché) y los fallos de certificado por fecha ([noteFailure]).
 */
object ClockCheck {
    enum class State { UNKNOWN, OK, SKEWED, CERTIFICATE }

    /** [skew] es lo que el reloj de la tele va por delante (+) o por detrás (−) del servidor; cero si no se sabe. */
    data class Status(val state: State, val skew: Duration = Duration.ZERO)

    /** Hasta esta diferencia se considera la hora correcta (los relojes de los servidores y los retrasos de la red no son exactos). */
    private val TOLERANCE = 5.minutes

    /** Cuánto cuenta un fallo de certificado por fecha como señal de hora mala. */
    private val CERT_FRESH = 1.hours
    /** Se necesitan al menos dos webs distintas: una sola con la cabecera `Date` rara no puede acusar a la hora de la tele. */
    private const val MIN_HOSTS = 2
    private const val MAX_HOSTS = 8

    @Volatile internal var clock: () -> Long = System::currentTimeMillis
    /** Lo que difiere el reloj de la tele del de cada web (la última medida de cada una): una muestra por web, no por petición. */
    private val byHost = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var certificateAt = 0L

    /** Anota la cabecera `Date` de una respuesta de la red (formato HTTP). Una cabecera que no se entiende se ignora. */
    fun note(dateHeader: String?, host: String) {
        val server = dateHeader?.let { runCatching { java.time.ZonedDateTime.parse(it.trim(), java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull() } ?: return
        if (byHost.size >= MAX_HOSTS && !byHost.containsKey(host)) byHost.keys.firstOrNull()?.let(byHost::remove)
        byHost[host] = clock() - server
    }

    /** Olvida lo medido y los fallos de certificado (tras arreglar la hora, lo anterior ya no vale): el estado vuelve a «sin medir» hasta que lleguen respuestas nuevas. */
    fun forget() { byHost.clear(); certificateAt = 0L }

    /** Un fallo de conexión: si su causa es un certificado fuera de fecha, se anota como señal de que la hora de la tele está mal. */
    fun noteFailure(error: Throwable) {
        generateSequence(error) { it.cause }.take(8).forEach {
            if (it is CertificateNotYetValidException || it is CertificateExpiredException) { certificateAt = clock(); return }
        }
    }

    /**
     * Lo que se sabe ahora. Con pocas webs medidas no se acusa a la hora; entre varias se usa la mediana. Un certificado fuera de fecha solo cuenta si las
     * cabeceras `Date` no dicen que la hora está bien: un servidor con el certificado caducado de verdad no es culpa del reloj de la tele.
     */
    fun status(): Status {
        // Mediana por distancia a cero y, si hay un número par, la inferior: con dos webs discordantes manda la que dice que la hora está bien.
        val values = byHost.values.sortedBy { abs(it) }
        val median = values.takeIf { it.size >= MIN_HOSTS }?.let { it[(it.size - 1) / 2] }
        val clockLooksRight = median != null && abs(median) <= TOLERANCE.inWholeMilliseconds
        if (clock() - certificateAt < CERT_FRESH.inWholeMilliseconds && !clockLooksRight) return Status(State.CERTIFICATE)
        if (median == null) return Status(State.UNKNOWN)
        return if (clockLooksRight) Status(State.OK, median.milliseconds) else Status(State.SKEWED, median.milliseconds)
    }

    /** Una frase corta para la tarjeta del paso «Hora»: «Hora correcta», «Va 2 h 12 min adelantada»; vacía si no se sabe. */
    fun brief(status: Status = status()): String = when (status.state) {
        State.UNKNOWN -> ""
        State.OK -> "Hora correcta"
        State.SKEWED -> "Va ${span(status.skew.absoluteValue)} ${if (status.skew.isPositive()) "adelantada" else "atrasada"} · pulsa para abrir los ajustes"
        State.CERTIFICATE -> "Certificado fuera de fecha · pulsa para abrir los ajustes"
    }

    /** El texto de la tarjeta «Internet»: vacío si no hay nada que decir de la hora. */
    fun describe(status: Status = status()): String = when (status.state) {
        State.UNKNOWN -> ""
        State.OK -> "hora correcta"
        State.SKEWED -> "la hora de la tele va ${span(status.skew.absoluteValue)} ${if (status.skew.isPositive()) "adelantada" else "atrasada"}: revísala en Ajustes de Android"
        State.CERTIFICATE -> "certificado fuera de fecha: revisa la hora de la tele"
    }

    /** Un salto largo dicho corto: «3 h 12 min», «45 min». */
    private fun span(time: Duration): String {
        val minutes = time.inWholeMinutes
        return when {
            minutes < 60 -> "$minutes min"
            minutes < 48 * 60 -> "${minutes / 60} h ${minutes % 60} min"
            else -> "${minutes / (24 * 60)} días"
        }
    }

    /** Anota el `Date` de cada respuesta que llega de la red (no de la caché: la fecha de una respuesta guardada es vieja y falsearía la medida). */
    val interceptor = Interceptor { chain -> chain.proceed(chain.request()).also { note(it.header("Date"), chain.request().url.host) } }

    internal fun reset() { byHost.clear(); certificateAt = 0L; clock = System::currentTimeMillis }
}
