package app.kaizen.tv.servers

import app.kaizen.commons.AppErrors
import app.kaizen.domain.ConnectionStats
import app.kaizen.domain.Cause
import app.kaizen.videoservers.Server

/** Anota en las estadísticas cada intento de extracción de un servidor. [sourceOf] dice qué fuente ofreció el enlace. */
internal class ServerAttempts(private val sourceOf: (Server) -> String) {
    /** Servidores cuya comprobación se cortó por tiempo y ya se anotó como fallo; si la extracción acaba después, no se repite. */
    private val timedOut = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Server, Boolean>()))

    /**
     * Las estadísticas cuentan cada extracción real una sola vez: el propio servidor avisa al terminar ([Server.onAttempt]), ya
     * sea al comprobarlo en la lista o al elegirlo (antes se contaba el fallo de la comprobación y otra vez al elegirlo, y los
     * éxitos de la comprobación no se contaban, con lo que el porcentaje de fallos salía inflado).
     */
    fun track(server: Server) {
        if (server.onAttempt == null) server.onAttempt = { ok, cause, millis ->
            // Si la comprobación ya lo dio por cortado por el tiempo, esa extracción ya está anotada: no se cuenta otra vez al terminar.
            if (timedOut.remove(server)) Unit else {
                record(server, ok, cause)
                // El tiempo solo de las que dieron vídeo: un fallo rápido (un nombre que no resuelve) bajaría la media de un servidor que no funciona.
                if (ok) ConnectionStats.recordTime(ConnectionStats.Kind.SERVER, server.name, millis)
            }
        }
    }

    /** La comprobación dejó fuera a [server]: si la cortó el tiempo, no llegó a terminar y nadie lo ha anotado (si terminó, ya lo hizo [Server.onAttempt]). */
    fun droppedByCheck(server: Server) {
        if (server.attempted) return
        timedOut += server
        // Un corte por tiempo también puede ser un bloqueo de LaLiga: se mira antes de cargárselo al servidor.
        record(server, false, AppErrors.connectionCause(java.net.SocketTimeoutException(), server.webHost(server.baseLink)) ?: Cause.TIMEOUT)
    }

    /** Un intento nuevo debe anotarse: la marca de un corte anterior ya no vale. */
    fun newAttempt(server: Server) {
        timedOut.remove(server)
    }

    /**
     * Anota un intento de [server]: contra el propio servidor (todas las fuentes juntas) y contra la fuente que lo ofreció («enlaces de la fuente»):
     * si una fuente ofrece enlaces que no abren, se ve en ella aunque el servidor en sí funcione para otras.
     */
    private fun record(server: Server, ok: Boolean, cause: Cause?) {
        ConnectionStats.record(ConnectionStats.Kind.SERVER, server.name, ok, cause)
        sourceOf(server).takeIf { it.isNotBlank() }?.let { ConnectionStats.record(ConnectionStats.Kind.LINK, it, ok, cause) }
    }
}
