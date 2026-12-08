package app.kaizen.commons.sync

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Cuándo se reintenta una sincronización que falló por la red (el NAS o el servidor no responden). Un fallo suelto no debe dejar la tele desactualizada hasta mañana,
 * pero tampoco se insiste sin fin: un reintento enseguida ([QUICK]) y, si sigue sin haber conexión, dos más espaciados ([LATER]); después se espera a la siguiente
 * sincronización normal (al abrir la app o la copia diaria). Solo se reintenta lo que es de conexión ([isTransient]): un fallo de lógica no mejora esperando.
 */
object SyncRetry {
    /** El primer reintento, dentro de la misma sincronización. */
    val QUICK: Duration = 15.seconds

    /** Los reintentos diferidos, uno tras otro: cada fallo programa el siguiente. */
    val LATER: List<Duration> = listOf(30.minutes, 2.hours)

    /** ¿Es un fallo de conexión (E/S) y no de lógica? Una cancelación nunca lo es. */
    fun isTransient(e: Throwable): Boolean = e is IOException

    /** La espera del reintento diferido número [index] (0 = el primero), o null si ya no quedan. */
    fun laterDelay(index: Int): Duration? = LATER.getOrNull(index)

    /**
     * Intenta [attempt]; si falla por la red lo repite una vez tras [QUICK] ([wait]) y, si vuelve a fallar por la red, pide el primer reintento diferido ([scheduleLater]
     * con su índice). Devuelve el resultado o relanza el último fallo (quien llama lo registra). [onRetry] avisa de cada reintento para el registro.
     */
    suspend fun <T> run(attempt: suspend () -> T, wait: suspend (Duration) -> Unit, scheduleLater: (index: Int) -> Unit, onRetry: (String) -> Unit = {}): T {
        try {
            return attempt()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransient(e)) throw e
            onRetry("sin conexión, se reintenta en ${QUICK.inWholeSeconds} s")
        }
        wait(QUICK)
        try {
            return attempt()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isTransient(e) && laterDelay(0) != null) {
                scheduleLater(0)
                onRetry("sigue sin conexión, se reintenta en ${laterDelay(0)}")
            }
            throw e
        }
    }
}
